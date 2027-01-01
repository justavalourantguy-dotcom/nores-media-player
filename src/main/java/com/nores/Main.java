package com.nores;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

@SuppressWarnings({"unchecked", "rawtypes"})
public class Main extends Application {

    private static final Path STATE_FILE = Paths.get(System.getProperty("user.home"), ".nores_player_state.dat");
    private static final String APP_VERSION = "1.0.0";
    private static final String UPDATE_INFO_URL = "https://githubusercontent.com";
    private static final Path STEMS_ROOT = Paths.get(System.getProperty("user.home"), ".nores_stems");

    private static final boolean IS_WINDOWS = System.getProperty("os.name", "").toLowerCase().contains("win");
    private static final Path AI_ENV_DIR = Paths.get(System.getProperty("user.home"), ".nores_ai_env");
    private static final Path DEMUCS_EXE = IS_WINDOWS
            ? AI_ENV_DIR.resolve("Scripts").resolve("demucs.exe")
            : AI_ENV_DIR.resolve("bin").resolve("demucs");
    private static final Path MANAGED_FFMPEG_EXE = AI_ENV_DIR.resolve(IS_WINDOWS ? "ffmpeg.exe" : "ffmpeg");

    private volatile boolean isToolsInstalling = false;

    private static class AppState implements Serializable {
        @Serial
        private static final long serialVersionUID = 2L;

        List queuePaths = new ArrayList();
        Map playlistPaths = new LinkedHashMap();
        String defaultMediaDirectory = "";
        String themeName = "SLATE";
        String playbackModeName = "FOLLOW_PATTERN";
        double playbackSpeed = 1.0;
        double currentVolume = 0.8;
        boolean autoSkipErrors = true;
        boolean inlineRenameMode = true;

        String keyPlayPause = "SPACE";
        String keyTabQueue = "Q";
        String keyTabPlaylists = "P";
        String keyTabStems = "S";
        String keyTabSettings = "ESCAPE";
        String keyPrevTrack = "UP";
        String keyNextTrack = "DOWN";
        String keyFullWindow = "F11";
        String keyRewind = "LEFT";
        String keyFastForward = "RIGHT";
        double rewindTapSeconds = 10.0;
        double forwardTapSeconds = 5.0;
        double forwardHoldSpeed = 2.0;
    }

    private enum PlaybackMode {
        FOLLOW_PATTERN("➡️", "Follow Pattern (In Order)"),
        RANDOM("🔀", "Random (Shuffle)"),
        REPEAT("🔂", "Repeat (Loop Track)");

        final String icon;
        final String label;
        PlaybackMode(String icon, String label) {
            this.icon = icon;
            this.label = label;
        }
    }

    private enum AppTheme {
        SLATE("Midnight Slate (Dark)", "#0F172A", "#1E293B", "#334155", "#F8FAFC", "#94A3B8", "#38BDF8"),
        LIGHT("Clean Daylight (Light)", "#F1F5F9", "#FFFFFF", "#E2E8F0", "#0F172A", "#64748B", "#2563EB"),
        WARM("Warm Studio (Sepia)", "#F5F2EB", "#FDFBF7", "#E6E0D4", "#292524", "#78716C", "#D97706");

        final String displayName;
        final String bgOuter;
        final String bgCard;
        final String bgControl;
        final String textPrimary;
        final String textMuted;
        final String accent;

        AppTheme(String displayName, String bgOuter, String bgCard, String bgControl,
                 String textPrimary, String textMuted, String accent) {
            this.displayName = displayName;
            this.bgOuter = bgOuter;
            this.bgCard = bgCard;
            this.bgControl = bgControl;
            this.textPrimary = textPrimary;
            this.textMuted = textMuted;
            this.accent = accent;
        }
    }

    private final ObservableList activeQueue = FXCollections.observableArrayList();
    private int currentIndex = -1;
    private MediaPlayer activePlayer;
    private PlaybackMode playbackMode = PlaybackMode.FOLLOW_PATTERN;
    private AppTheme currentTheme = AppTheme.SLATE;
    private double playbackSpeed = 1.0;
    private double currentVolume = 0.8;
    private boolean autoSkipErrors = true;
    private boolean inlineRenameMode = true;
    private boolean isSeeking = false;
    private String defaultMediaDirectory = "";
    private final Random randomGenerator = new Random();

    private File renamingTargetFile = null;
    private boolean renamingInQueue = false;

    private KeyCode keyPlayPause = KeyCode.SPACE;
    private KeyCode keyTabQueue = KeyCode.Q;
    private KeyCode keyTabPlaylists = KeyCode.P;
    private KeyCode keyTabStems = KeyCode.S;
    private KeyCode keyTabSettings = KeyCode.ESCAPE;
    private KeyCode keyPrevTrack = KeyCode.UP;
    private KeyCode keyNextTrack = KeyCode.DOWN;
    private KeyCode keyFullWindow = KeyCode.F11;
    private KeyCode keyRewind = KeyCode.LEFT;
    private KeyCode keyFastForward = KeyCode.RIGHT;
    private double rewindTapSeconds = 10.0;
    private double forwardTapSeconds = 5.0;
    private double forwardHoldSpeed = 2.0;

    private String listeningShortcutId = null;
    private final List shortcutBindButtons = new ArrayList();

    private boolean isRewindKeyDown = false;
    private boolean isRewindHolding = false;
    private Timeline rewindHoldDelayTimer;
    private Timeline rewindScrubTimer;

    private boolean isForwardKeyDown = false;
    private boolean isForwardHolding = false;
    private Timeline forwardHoldDelayTimer;

    private boolean queueDeleteMode = false;
    private final Set selectedQueueIndices = new HashSet();

    private final Map savedPlaylists = new LinkedHashMap();

    private StackPane queueContainer;
    private Pane videoOverlayLayer;
    private VBox videoFloatingCard;
    private HBox videoTitleBar;
    private Label videoOverlayTitleLabel;
    private StackPane videoSurface;
    private MediaView activeMediaView;
    private Button showVideoBtn;
    private Button videoExpandBtn;
    private Button videoHideBtn;
    private Label videoResizeHandle;
    private Timeline videoSingleClickTimer;
    private boolean isVideoFullWindow = false;
    private boolean isVideoUserHidden = false;
    private double savedVideoX = -1;
    private double savedVideoY = -1;
    private double savedVideoWidth = 320;
    private double savedVideoHeight = 212;
    private double dragAnchorX = 0;
    private double dragAnchorY = 0;
    private double resizeStartX = 0;
    private double resizeStartY = 0;
    private double resizeStartW = 0;
    private double resizeStartH = 0;

    private File stemSourceFile;
    private MediaPlayer stemOriginalPlayer;
    private final List currentStemFiles = new ArrayList();
    private final List stemPlayers = new ArrayList();
    private final List stemSliders = new ArrayList();
    private final List stemMuteBtns = new ArrayList();
    private final List stemSoloBtns = new ArrayList();
    private final List stemNameLabels = new ArrayList();
    private Slider stemSeekSlider;
    private Label stemTimeLabel;
    private Button stemPlayPauseBtn;
    private ToggleButton playOriginalToggleBtn;
    private Button exportAllStemsBtn;
    private Button exportMixBtn;
    private Label stemGlobalStatusLabel;
    private boolean isStemSeeking = false;

    private Stage mainStage;
    private BorderPane rootLayout;
    private HBox topBar;
    private HBox updateBannerBar;
    private Label updateBannerLabel;
    private Button updateBannerNowBtn;
    private Button updateBannerLaterBtn;
    private VBox queuePage;
    private VBox playlistPage;
    private VBox stemPage;
    private ScrollPane settingsPage;
    private HBox bottomBar;
    private int activeTabIndex = 0;

    private Label brandTitleLabel;
    private Label versionBadgeLabel;
    private Button navQueueBtn;
    private Button navPlaylistsBtn;
    private Button navStemsBtn;
    private Button navSettingsBtn;
    private Button openFileBtn;
    private Button openFolderBtn;

    private ListView queueListView;
    private ListView editorListView;

    private StackPane coverBox;
    private Label artIconLabel;
    private Label trackTitleLabel;
    private Label trackSubtitleLabel;
    private Button modeBtn;
    private Button prevBtn;
    private Button playPauseBtn;
    private Button nextBtn;
    private Label currentTimeLabel;
    private Label totalTimeLabel;
    private Slider progressSlider;
    private ComboBox speedBox;
    private Button muteBtn;
    private Slider volumeSlider;

    @Override
    public void start(Stage primaryStage) {
        this.mainStage = primaryStage;
        loadAppState();

        rootLayout = new BorderPane();

        queueContainer = buildQueuePage();
        playlistPage = buildPlaylistCreatorPage(primaryStage);
        stemPage = buildStemStudioPage(primaryStage);
        settingsPage = buildSettingsPage(primaryStage);
        topBar = buildTopNavBar(primaryStage);
        bottomBar = buildBottomPlaybar();

        updateBannerLabel = new Label("There's a new update.");
        updateBannerLabel.setStyle("-fx-text-fill: white; -fx-font-weight: bold; -fx-font-size: 13px;");
        updateBannerNowBtn = new Button("Update Now");
        updateBannerLaterBtn = new Button("Update Later");
        Region bannerSpacer = new Region();
        HBox.setHgrow(bannerSpacer, Priority.ALWAYS);
        updateBannerBar = new HBox(12, updateBannerLabel, bannerSpacer, updateBannerNowBtn, updateBannerLaterBtn);
        updateBannerBar.setPadding(new Insets(10, 18, 10, 18));
        updateBannerBar.setAlignment(Pos.CENTER_LEFT);
        updateBannerBar.setStyle("-fx-background-color: #2563EB;");
        updateBannerBar.setVisible(false);
        updateBannerBar.setManaged(false);
        VBox topSection = new VBox(topBar, updateBannerBar);
        if (!activeQueue.isEmpty()) {
            File first = (File) activeQueue.get(0);
            trackTitleLabel.setText(stripExtension(first.getName()));
            trackSubtitleLabel.setText(activeQueue.size() + " saved track(s) — Double-click to play");
        }
        rootLayout.setTop(topSection);
        rootLayout.setCenter(queueContainer);
        rootLayout.setBottom(bottomBar);
        applyTheme();
        Image windowLogo = createLogoImage();
        if (windowLogo != null) {
            primaryStage.getIcons().add(windowLogo);
        }
        Scene scene = new Scene(rootLayout, 980, 650);
        installGlobalShortcuts(scene);
        primaryStage.setFullScreenExitHint("");
        primaryStage.setFullScreenExitKeyCombination(KeyCombination.NO_MATCH);
        primaryStage.fullScreenProperty().addListener((obs, oldVal, newVal) -> {
            Platform.runLater(this::layoutVideoFloatingCard);
        });
        primaryStage.setTitle("Nores Media Player");
        primaryStage.setScene(scene);
        primaryStage.setOnCloseRequest(e -> {
            stopAndDisposeStems();
            saveAppState();
        });
        primaryStage.show();
        ensureMediaToolsInstalledAsync(false);
        checkForUpdatesAsync(true, null, null);
    }
    private void toggleFullWindow() {
        if (mainStage == null) return;
        mainStage.setFullScreen(!mainStage.isFullScreen());
        Platform.runLater(this::layoutVideoFloatingCard);
    }
    private void seekRelativeSeconds(double deltaSec) {
        if (activeTabIndex == 2 && !stemPlayers.isEmpty() && stemPlayers.get(0) instanceof MediaPlayer lead) {
            Duration total = lead.getTotalDuration();
            double maxSec = (total != null && !total.isUnknown()) ? total.toSeconds() : Double.MAX_VALUE;
            double targetSec = Math.max(0, Math.min(maxSec, lead.getCurrentTime().toSeconds() + deltaSec));
            for (Object obj : stemPlayers) {
                if (obj instanceof MediaPlayer mp) mp.seek(Duration.seconds(targetSec));
            }
            if (stemOriginalPlayer != null) stemOriginalPlayer.seek(Duration.seconds(targetSec));
            return;
        }
        if (activePlayer != null) {
            Duration total = activePlayer.getTotalDuration();
            double maxSec = (total != null && !total.isUnknown()) ? total.toSeconds() : Double.MAX_VALUE;
            double targetSec = Math.max(0, Math.min(maxSec, activePlayer.getCurrentTime().toSeconds() + deltaSec));
            activePlayer.seek(Duration.seconds(targetSec));
        }
    }
    private void applyCurrentRateToPlayers(double rate) {
        if (activePlayer != null) activePlayer.setRate(rate);
        for (Object obj : stemPlayers) {
            if (obj instanceof MediaPlayer mp) mp.setRate(rate);
        }
        if (stemOriginalPlayer != null) stemOriginalPlayer.setRate(rate);
    }
    private void stopRewindHold() {
        if (rewindHoldDelayTimer != null) { rewindHoldDelayTimer.stop(); rewindHoldDelayTimer = null; }
        if (rewindScrubTimer != null) { rewindScrubTimer.stop(); rewindScrubTimer = null; }
        isRewindKeyDown = false;
        isRewindHolding = false;
    }
    private void stopForwardHold() {
        if (forwardHoldDelayTimer != null) { forwardHoldDelayTimer.stop(); forwardHoldDelayTimer = null; }
        if (isForwardHolding) applyCurrentRateToPlayers(playbackSpeed);
        isForwardKeyDown = false;
        isForwardHolding = false;
    }
    private void installGlobalShortcuts(Scene scene) {
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (listeningShortcutId != null) return;
            Node focusOwner = scene.getFocusOwner();
            if (focusOwner instanceof TextInputControl) return;
            KeyCode code = event.getCode();
            if (code == null) return;
            if (code == keyRewind) {
                if (!isRewindKeyDown) {
                    isRewindKeyDown = true;
                    isRewindHolding = false;
                    rewindHoldDelayTimer = new Timeline(new KeyFrame(Duration.millis(250), ev -> {
                        isRewindHolding = true;
                        rewindScrubTimer = new Timeline(new KeyFrame(Duration.millis(80), tick -> seekRelativeSeconds(-0.35)));
                        rewindScrubTimer.setCycleCount(Timeline.INDEFINITE);
                        rewindScrubTimer.play();
                    }));
                    rewindHoldDelayTimer.setCycleCount(1);
                    rewindHoldDelayTimer.play();
                }
                event.consume();
            } else if (code == keyFastForward) {
                if (!isForwardKeyDown) {
                    isForwardKeyDown = true;
                    isForwardHolding = false;
                    forwardHoldDelayTimer = new Timeline(new KeyFrame(Duration.millis(250), ev -> {
                        isForwardHolding = true;
                        applyCurrentRateToPlayers(forwardHoldSpeed);
                    }));
                    forwardHoldDelayTimer.setCycleCount(1);
                    forwardHoldDelayTimer.play();
                }
                event.consume();
            } else if (code == keyFullWindow) {
                toggleFullWindow();
                event.consume();
            } else if (code == keyPlayPause) {
                if (activeTabIndex == 2 && !stemPlayers.isEmpty()) toggleStemPlayback();
                else togglePauseResume();
                event.consume();
            } else if (code == keyTabQueue) { switchTab(0); event.consume(); }
            else if (code == keyTabPlaylists) { switchTab(1); event.consume(); }
            else if (code == keyTabStems) { switchTab(2); event.consume(); }
            else if (code == keyTabSettings) { switchTab(3); event.consume(); }
            else if (activeTabIndex == 0 && code == keyPrevTrack) { playPrevious(); event.consume(); }
            else if (activeTabIndex == 0 && code == keyNextTrack) { playNext(true); event.consume(); }
        });
        scene.addEventFilter(KeyEvent.KEY_RELEASED, event -> {
            KeyCode code = event.getCode();
            if (code == null) return;
            if (code == keyRewind && isRewindKeyDown) {
                boolean wasHolding = isRewindHolding;
                stopRewindHold();
                if (!wasHolding) seekRelativeSeconds(-rewindTapSeconds);
                event.consume();
            } else if (code == keyFastForward && isForwardKeyDown) {
                boolean wasHolding = isForwardHolding;
                stopForwardHold();
                if (!wasHolding) seekRelativeSeconds(forwardTapSeconds);
                event.consume();
            }
        });
    }
    private String formatKeyName(KeyCode code) {
        if (code == null) return "None";
        return switch (code) {
            case SPACE -> "Space Bar";
            case ESCAPE -> "Esc";
            case UP -> "Up Arrow";
            case DOWN -> "Down Arrow";
            case LEFT -> "Left Arrow";
            case RIGHT -> "Right Arrow";
            default -> code.getName();
        };
    }
    private KeyCode parseKeyCode(String name, KeyCode fallback) {
        if (name == null || name.isBlank()) return fallback;
        try { return KeyCode.valueOf(name); }
        catch (Exception ignored) { return fallback; }
    }
    private Image createLogoImage() {
        try {
            Image embedded = LogoData.get();
            if (embedded != null && !embedded.isError()) return embedded;
            for (String path : new String[]{"/com/nores/logo.png", "/logo.png"}) {
                InputStream s = Main.class.getResourceAsStream(path);
                if (s != null) return new Image(s);
            }
        } catch (Exception ignored) {}
        return null;
    }
    private boolean isFfmpegReady() {
        if (Files.exists(MANAGED_FFMPEG_EXE)) return true;
        String resolved = resolveFfmpegExecutable();
        if (!"ffmpeg".equals(resolved) && new File(resolved).exists()) return true;
        try {
            Process p = new ProcessBuilder("ffmpeg", "-version").redirectErrorStream(true).start();
            consumeStream(p);
            return p.waitFor() == 0;
        } catch (Exception ignored) { return false; }
    }
    private boolean isDemucsReady() {
        return Files.exists(DEMUCS_EXE);
    }
    private void ensureMediaToolsInstalledAsync(boolean triggeredByUser) {
        boolean hasFfmpeg = isFfmpegReady();
        boolean hasDemucs = isDemucsReady();
        if (hasFfmpeg && hasDemucs) return;
        if (isToolsInstalling) {
            if (triggeredByUser && stemGlobalStatusLabel != null) {
                stemGlobalStatusLabel.setText("⏳ Auto-downloading FFmpeg & AI Stem Engine in background—please wait...");
            }
            return;
        }
        isToolsInstalling = true;
        Thread setupThread = new Thread(() -> {
            try {
                Files.createDirectories(AI_ENV_DIR);
                Path binDir = AI_ENV_DIR.resolve(IS_WINDOWS ? "Scripts" : "bin");
                Path pipExe = binDir.resolve(IS_WINDOWS ? "pip.exe" : "pip");
                Path pythonExe = binDir.resolve(IS_WINDOWS ? "python.exe" : "python");
                if (!isFfmpegReady()) {
                    Platform.runLater(() -> {
                        String msg = "⏳ Missing FFmpeg detected — auto-downloading FFmpeg in background...";
                        if (activePlayer == null) trackSubtitleLabel.setText(msg);
                        if (stemGlobalStatusLabel != null) stemGlobalStatusLabel.setText(msg);
                    });
                    boolean installedFfmpeg = false;
                    if (IS_WINDOWS) {
                        try {
                            String psCmd = "$ProgressPreference = 'SilentlyContinue'; "
                                    + "$zip = '" + AI_ENV_DIR.resolve("ffmpeg.zip").toAbsolutePath() + "'; "
                                    + "$ext = '" + AI_ENV_DIR.resolve("ffmpeg_tmp").toAbsolutePath() + "'; "
                                    + "Invoke-WebRequest -Uri 'github.com' -OutFile $zip -UseBasicParsing; "
                                    + "Expand-Archive -Path $zip -DestinationPath $ext -Force; "
                                    + "$exe = Get-ChildItem -Path $ext -Filter 'ffmpeg.exe' -Recurse | Select-Object -First 1; "
                                    + "if ($exe) { Copy-Item $exe.FullName '" + MANAGED_FFMPEG_EXE.toAbsolutePath() + "' -Force }; "
                                    + "Remove-Item $zip -Force -ErrorAction SilentlyContinue; "
                                    + "Remove-Item $ext -Recurse -Force -ErrorAction SilentlyContinue;";
                            Process ps = new ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", psCmd)
                                    .redirectErrorStream(true).start();
                            consumeStream(ps);
                            ps.waitFor();
                            installedFfmpeg = Files.exists(MANAGED_FFMPEG_EXE);
                        } catch (Exception ignored) {}
                    }
                    if (!installedFfmpeg) {
                        ensurePythonVenvExists();
                        Process pPip = new ProcessBuilder(pipExe.toAbsolutePath().toString(), "install", "--quiet", "imageio-ffmpeg")
                                .redirectErrorStream(true).start();
                        consumeStream(pPip);
                        pPip.waitFor();
                        String pyCopy = "import shutil, os, imageio_ffmpeg; dst = r'" + MANAGED_FFMPEG_EXE.toAbsolutePath()
                                + "'; shutil.copyfile(imageio_ffmpeg.get_ffmpeg_exe(), dst); os.chmod(dst, 0o755)";
                        Process pCopy = new ProcessBuilder(pythonExe.toAbsolutePath().toString(), "-c", pyCopy)
                                .redirectErrorStream(true).start();
                        consumeStream(pCopy);
                        pCopy.waitFor();
                        installedFfmpeg = Files.exists(MANAGED_FFMPEG_EXE);
                    }
                    if (!installedFfmpeg) {
                        throw new RuntimeException("Could not auto-download FFmpeg. Check internet connection and try again.");
                    }
                }
                if (!isDemucsReady()) {
                    Platform.runLater(() -> {
                        String msg = "⏳ FFmpeg ready! Auto-downloading AI Stem Engine (Demucs) in background...";
                        if (activePlayer == null) trackSubtitleLabel.setText(msg);
                        if (stemGlobalStatusLabel != null) stemGlobalStatusLabel.setText(msg);
                    });
                    ensurePythonVenvExists();
                    Process p2 = new ProcessBuilder(pipExe.toAbsolutePath().toString(), "install", "--quiet", "demucs", "soundfile")
                            .redirectErrorStream(true).start();
                    consumeStream(p2);
                    if (p2.waitFor() != 0) {
                        throw new RuntimeException("Failed to download Demucs (check internet connection). Fast Split (FFmpeg) is ready!");
                    }
                    Process p3 = new ProcessBuilder(
                            pythonExe.toAbsolutePath().toString(), "-c",
                            "from demucs.pretrained import get_model; get_model('htdemucs')"
                    ).redirectErrorStream(true).start();
                    consumeStream(p3);
                    p3.waitFor();
                }
                Platform.runLater(() -> {
                    String msg = "✅ FFmpeg & AI Stem Engine ready (100% offline capable)";
                    if (activePlayer == null) trackSubtitleLabel.setText(msg);
                    if (stemGlobalStatusLabel != null) stemGlobalStatusLabel.setText(msg);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    String msg = "⚠️ Auto-Setup: " + ex.getMessage();
                    if (activePlayer == null) trackSubtitleLabel.setText(msg);
                    if (stemGlobalStatusLabel != null) stemGlobalStatusLabel.setText(msg);
                });
            } finally {
                isToolsInstalling = false;
            }
        });
        setupThread.setDaemon(true);
        setupThread.start();
    }
    private void ensurePythonVenvExists() throws Exception {
        Path binDir = AI_ENV_DIR.resolve(IS_WINDOWS ? "Scripts" : "bin");
        if (Files.exists(binDir.resolve(IS_WINDOWS ? "python.exe" : "python"))) return;
        String pyCmd = IS_WINDOWS ? "python" : "python3";
        Process p1 = new ProcessBuilder(pyCmd, "-m", "venv", AI_ENV_DIR.toAbsolutePath().toString())
                .redirectErrorStream(true).start();
        consumeStream(p1);
        if (p1.waitFor() != 0) {
            throw new RuntimeException("Python 3 not found on PC/Mac. Install Python 3.10+ once to enable AI stems.");
        }
    }
    private void checkForUpdatesAsync(boolean silentIfLatest, Button triggerBtn, Label statusLbl) {
        if (triggerBtn != null) triggerBtn.setDisable(true);
        if (statusLbl != null) statusLbl.setText("⏳ Checking for updates...");
        Thread t = new Thread(() -> {
            try {
                URL url = URI.create(UPDATE_INFO_URL).toURL();
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                String json;
                try (InputStream in = conn.getInputStream()) {
                    json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
                String latestVersion = extractJsonField(json, "version");
                String notes = extractJsonField(json, "notes");
                boolean isMac = System.getProperty("os.name", "").toLowerCase().contains("mac");
                String downloadUrl = extractJsonField(json, isMac ? "macUrl" : "windowsUrl");
                boolean hasNewer = !latestVersion.isEmpty() && compareVersions(latestVersion, APP_VERSION) > 0;
                Platform.runLater(() -> {
                    if (triggerBtn != null) triggerBtn.setDisable(false);
                    if (hasNewer && !downloadUrl.isEmpty()) {
                        if (statusLbl != null) statusLbl.setText("✨ New version available: v" + latestVersion);
                        showUpdatePrompt(latestVersion, notes, downloadUrl, statusLbl);
                    } else if (!silentIfLatest) {
                        if (statusLbl != null) statusLbl.setText("✅ You're on the latest version (v" + APP_VERSION + ")");
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (triggerBtn != null) triggerBtn.setDisable(false);
                    if (!silentIfLatest && statusLbl != null) {
                        statusLbl.setText("⚠️ Could not check updates (offline or repo URL unreachable).");
                    }
                });
            }
        });
        t.setDaemon(true);
        t.start();
    }
    private void showUpdatePrompt(String newVersion, String notes, String downloadUrl, Label statusLbl) {
        updateBannerLabel.setText("There's a new update. (v" + newVersion + (notes.isEmpty() ? "" : " — " + notes) + ")");
        updateBannerNowBtn.setStyle("-fx-background-color: white; -fx-text-fill: #0F172A; -fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 5 12; -fx-cursor: hand;");
        updateBannerLaterBtn.setStyle("-fx-background-color: rgba(0,0,0,0.25); -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 5 12; -fx-cursor: hand;");
        updateBannerNowBtn.setOnAction(e -> {
            updateBannerNowBtn.setDisable(true);
            updateBannerLaterBtn.setDisable(true);
            updateBannerLabel.setText("⏳ Downloading v" + newVersion + " installer...");
            downloadAndLaunchInstaller(newVersion, downloadUrl, statusLbl);
        });
        updateBannerLaterBtn.setOnAction(e -> {
            updateBannerBar.setVisible(false);
            updateBannerBar.setManaged(false);
            if (statusLbl != null) statusLbl.setText("⏳ Update v" + newVersion + " postponed");
        });
        updateBannerBar.setVisible(true);
        updateBannerBar.setManaged(true);
    }
    private void downloadAndLaunchInstaller(String newVersion, String downloadUrl, Label statusLbl) {
        if (statusLbl != null) statusLbl.setText("⏳ Downloading v" + newVersion + " installer...");
        trackSubtitleLabel.setText("⏳ Downloading Nores v" + newVersion + " update...");
        Thread dlThread = new Thread(() -> {
            try {
                boolean isMac = System.getProperty("os.name", "").toLowerCase().contains("mac");
                String ext = isMac ? ".dmg" : ".exe";
                Path installerPath = Paths.get(System.getProperty("java.io.tmpdir"), "NoresMediaPlayer-" + newVersion + ext);
                URL url = URI.create(downloadUrl).toURL();
                try (InputStream in = url.openStream()) {
                    Files.copy(in, installerPath, StandardCopyOption.REPLACE_EXISTING);
                }
                Platform.runLater(() -> {
                    try {
                        saveAppState();
                        if (isMac) {
                            new ProcessBuilder("open", installerPath.toAbsolutePath().toString()).start();
                        } else {
                            new ProcessBuilder(installerPath.toAbsolutePath().toString()).start();
                        }
                        Platform.exit();
                    } catch (Exception launchEx) {
                        if (statusLbl != null) statusLbl.setText("❌ Downloaded, but failed to launch: " + launchEx.getMessage());
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (statusLbl != null) statusLbl.setText("❌ Update download failed: " + ex.getMessage());
                });
            }
        });
        dlThread.setDaemon(true);
        dlThread.start();
    }
    private String extractJsonField(String json, String key) {
        String quote = String.valueOf((char) 34);
        String search = quote + key + quote;
        int idx = json.indexOf(search);
        if (idx < 0) return "";
        int colon = json.indexOf(':', idx + search.length());
        if (colon < 0) return "";
        int firstQuote = json.indexOf(34, colon + 1);
        if (firstQuote < 0) return "";
        int secondQuote = json.indexOf(34, firstQuote + 1);
        if (secondQuote < 0) return "";
        return json.substring(firstQuote + 1, secondQuote).trim();
    }
    private int compareVersions(String v1, String v2) {
        String[] p1 = v1.replaceAll("[^0-9.]", "").split("[.]");
        String[] p2 = v2.replaceAll("[^0-9.]", "").split("[.]");
        int len = Math.max(p1.length, p2.length);
        for (int i = 0; i < len; i++) {
            int n1 = i < p1.length && !p1[i].isEmpty() ? Integer.parseInt(p1[i]) : 0;
            int n2 = i < p2.length && !p2[i].isEmpty() ? Integer.parseInt(p2[i]) : 0;
            if (n1 != n2) return Integer.compare(n1, n2);
        }
        return 0;
    }
    private void consumeStream(Process p) throws IOException {
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            while (br.readLine() != null) {}
        }
    }
    private String sanitizeFolderName(String raw) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-') sb.append(c);
            else sb.append('_');
        }
        String res = sb.toString();
        return res.isEmpty() ? "track" : res;
    }
    private void saveAppState() {
        AppState state = new AppState();
        for (Object item : activeQueue) {
            if (item instanceof File f) state.queuePaths.add(f.getAbsolutePath());
        }
        for (Object entryObj : savedPlaylists.entrySet()) {
            Map.Entry entry = (Map.Entry) entryObj;
            List paths = new ArrayList();
            ObservableList list = (ObservableList) entry.getValue();
            for (Object item : list) {
                if (item instanceof File f) paths.add(f.getAbsolutePath());
            }
            state.playlistPaths.put(entry.getKey().toString(), paths);
        }
        state.defaultMediaDirectory = defaultMediaDirectory;
        state.themeName = currentTheme.name();
        state.playbackModeName = playbackMode.name();
        state.playbackSpeed = playbackSpeed;
        state.currentVolume = currentVolume;
        state.autoSkipErrors = autoSkipErrors;
        state.inlineRenameMode = inlineRenameMode;
        state.keyPlayPause = keyPlayPause.name();
        state.keyTabQueue = keyTabQueue.name();
        state.keyTabPlaylists = keyTabPlaylists.name();
        state.keyTabStems = keyTabStems.name();
        state.keyTabSettings = keyTabSettings.name();
        state.keyPrevTrack = keyPrevTrack.name();
        state.keyNextTrack = keyNextTrack.name();
        state.keyFullWindow = keyFullWindow.name();
        state.keyRewind = keyRewind.name();
        state.keyFastForward = keyFastForward.name();
        state.rewindTapSeconds = rewindTapSeconds;
        state.forwardTapSeconds = forwardTapSeconds;
        state.forwardHoldSpeed = forwardHoldSpeed;
        try (ObjectOutputStream out = new ObjectOutputStream(Files.newOutputStream(STATE_FILE))) {
            out.writeObject(state);
        } catch (IOException ex) {
            System.err.println("Failed to save Nores state: " + ex.getMessage());
        }
    }
    private void loadAppState() {
        if (!Files.exists(STATE_FILE)) return;
        try (ObjectInputStream in = new ObjectInputStream(Files.newInputStream(STATE_FILE))) {
            Object obj = in.readObject();
            if (!(obj instanceof AppState state)) return;
            activeQueue.clear();
            for (Object pathObj : state.queuePaths) {
                File f = new File(pathObj.toString());
                if (f.exists() && f.isFile()) activeQueue.add(f);
            }
            savedPlaylists.clear();
            for (Object entryObj : state.playlistPaths.entrySet()) {
                Map.Entry entry = (Map.Entry) entryObj;
                ObservableList tracks = FXCollections.observableArrayList();
                List rawPaths = (List) entry.getValue();
                for (Object pathObj : rawPaths) {
                    File f = new File(pathObj.toString());
                    if (f.exists() && f.isFile()) tracks.add(f);
                }
                savedPlaylists.put(entry.getKey().toString(), tracks);
            }
            defaultMediaDirectory = state.defaultMediaDirectory != null ? state.defaultMediaDirectory : "";
            playbackSpeed = state.playbackSpeed;
            currentVolume = state.currentVolume;
            autoSkipErrors = state.autoSkipErrors;
            inlineRenameMode = state.inlineRenameMode;
            keyPlayPause = parseKeyCode(state.keyPlayPause, KeyCode.SPACE);
            keyTabQueue = parseKeyCode(state.keyTabQueue, KeyCode.Q);
            keyTabPlaylists = parseKeyCode(state.keyTabPlaylists, KeyCode.P);
            keyTabStems = parseKeyCode(state.keyTabStems, KeyCode.S);
            keyTabSettings = parseKeyCode(state.keyTabSettings, KeyCode.ESCAPE);
            keyPrevTrack = parseKeyCode(state.keyPrevTrack, KeyCode.UP);
            keyNextTrack = parseKeyCode(state.keyNextTrack, KeyCode.DOWN);
            keyFullWindow = parseKeyCode(state.keyFullWindow, KeyCode.F11);
            keyRewind = parseKeyCode(state.keyRewind, KeyCode.LEFT);
            keyFastForward = parseKeyCode(state.keyFastForward, KeyCode.RIGHT);
            rewindTapSeconds = state.rewindTapSeconds > 0 ? state.rewindTapSeconds : 10.0;
            forwardTapSeconds = state.forwardTapSeconds > 0 ? state.forwardTapSeconds : 5.0;
            forwardHoldSpeed = state.forwardHoldSpeed > 0 ? state.forwardHoldSpeed : 2.0;
            try { currentTheme = AppTheme.valueOf(state.themeName); } catch (Exception ignored) { currentTheme = AppTheme.SLATE; }
            try { playbackMode = PlaybackMode.valueOf(state.playbackModeName); } catch (Exception ignored) { playbackMode = PlaybackMode.FOLLOW_PATTERN; }
        } catch (Exception ex) {
            System.err.println("Failed to load Nores state: " + ex.getMessage());
        }
    }
    private HBox buildTopNavBar(Stage stage) {
        HBox brandBox = new HBox(8);
        brandBox.setAlignment(Pos.CENTER_LEFT);
        brandBox.setPadding(new Insets(0, 10, 0, 0));
        Image navLogo = createLogoImage();
        if (navLogo != null) {
            ImageView logoView = new ImageView(navLogo);
            logoView.setFitWidth(28);
            logoView.setFitHeight(28);
            logoView.setPreserveRatio(true);
            brandBox.getChildren().add(logoView);
        }
        brandTitleLabel = new Label("Nores");
        brandTitleLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");
        versionBadgeLabel = new Label("v" + APP_VERSION);
        versionBadgeLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-opacity: 0.75; -fx-padding: 3 0 0 0;");
        brandBox.getChildren().addAll(brandTitleLabel, versionBadgeLabel);
        navQueueBtn = new Button("Queue");
        navPlaylistsBtn = new Button("Playlists");
        navStemsBtn = new Button("🎛 Stems");
        navSettingsBtn = new Button("Settings");
        navQueueBtn.setOnAction(e -> switchTab(0));
        navPlaylistsBtn.setOnAction(e -> switchTab(1));
        navStemsBtn.setOnAction(e -> switchTab(2));
        navSettingsBtn.setOnAction(e -> switchTab(3));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        openFileBtn = new Button("+ Open File(s)");
        openFolderBtn = new Button("+ Open Folder");
        openFileBtn.setOnAction(e -> {
            List files = createMediaFileChooser().showOpenMultipleDialog(stage);
            if (files != null && !files.isEmpty()) {
                enqueueFiles(files);
                saveAppState();
                switchTab(0);
            }
        });
        openFolderBtn.setOnAction(e -> {
            DirectoryChooser chooser = createMediaDirectoryChooser("Choose Media Folder");
            File folder = chooser.showDialog(stage);
            if (folder != null) {
                File[] files = folder.listFiles((dir, name) -> isSupportedMedia(name));
                if (files != null && files.length > 0) {
                    Arrays.sort(files);
                    loadAndPlayQueue(Arrays.asList(files));
                    saveAppState();
                    switchTab(0);
                }
            }
        });
        HBox bar = new HBox(10, brandBox, navQueueBtn, navPlaylistsBtn, navStemsBtn, navSettingsBtn, spacer, openFileBtn, openFolderBtn);
        bar.setPadding(new Insets(14, 18, 14, 18));
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }
    private void switchTab(int index) {
        listeningShortcutId = null;
        renamingTargetFile = null;
        activeTabIndex = index;
        if (index == 0) rootLayout.setCenter(queueContainer);
        else if (index == 1) rootLayout.setCenter(playlistPage);
        else if (index == 2) rootLayout.setCenter(stemPage);
        else rootLayout.setCenter(settingsPage);
        updateNavButtonStyles();
    }
    private VBox buildStemStudioPage(Stage stage) {
        Label header = new Label("Stem Layer Studio");
        header.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");
        stemGlobalStatusLabel = new Label("Split any song into 4 isolated layers (Demucs AI or FFmpeg), mix live, or export files.");
        stemGlobalStatusLabel.setStyle("-fx-font-size: 12px; -fx-opacity: 0.75;");
        Label selectedTrackLabel = new Label("Target Track: None (uses current queue track or pick a file)");
        selectedTrackLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold;");
        Button pickTrackBtn = new Button("Select Track...");
        Button useCurrentBtn = new Button("Use Current Queue Track");
        Button splitAiBtn = new Button("🧠 Split with Demucs AI");
        Button splitFfmpegBtn = new Button("⚡ Fast Split (FFmpeg)");
        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(22, 22);
        spinner.setVisible(false);

        pickTrackBtn.setOnAction(e -> {
            ContextMenu sourceMenu = new ContextMenu();

            MenuItem browseComputerItem = new MenuItem("📂 Browse from Computer...");
            browseComputerItem.setOnAction(ev -> {
                File chosen = createMediaFileChooser().showOpenDialog(stage);
                if (chosen != null) {
                    stemSourceFile = chosen;
                    selectedTrackLabel.setText("Target Track: " + chosen.getName());
                    stemGlobalStatusLabel.setText("Ready to split: " + chosen.getName());
                }
            });

            MenuItem chooseInAppItem = new MenuItem("🎵 Choose from Queue / Playlists...");
            chooseInAppItem.setOnAction(ev -> showInAppStemTrackPicker(stage, selectedTrackLabel));

            sourceMenu.getItems().addAll(browseComputerItem, chooseInAppItem);
            sourceMenu.show(pickTrackBtn, Side.BOTTOM, 0, 4);
        });

        useCurrentBtn.setOnAction(e -> {
            if (currentIndex >= 0 && currentIndex < activeQueue.size()) {
                stemSourceFile = (File) activeQueue.get(currentIndex);
                selectedTrackLabel.setText("Target Track: " + stemSourceFile.getName());
                stemGlobalStatusLabel.setText("Ready to split: " + stemSourceFile.getName());
            } else if (!activeQueue.isEmpty()) {
                stemSourceFile = (File) activeQueue.get(0);
                selectedTrackLabel.setText("Target Track: " + stemSourceFile.getName());
                stemGlobalStatusLabel.setText("Ready to split: " + stemSourceFile.getName());
            } else {
                stemGlobalStatusLabel.setText("No track in queue—click 'Select Track...' first!");
            }
        });
        HBox actionRow = new HBox(10, pickTrackBtn, useCurrentBtn, splitAiBtn, splitFfmpegBtn, spinner);
        actionRow.setAlignment(Pos.CENTER_LEFT);
        VBox mixerBox = new VBox(10);
        stemNameLabels.clear();
        stemMuteBtns.clear();
        stemSoloBtns.clear();
        stemSliders.clear();
        List defaultNames = Arrays.asList(
                "Layer 1: Vocals / Center",
                "Layer 2: Drums / Highs",
                "Layer 3: Bass / Sub",
                "Layer 4: Other / Wide Stereo"
        );
        for (int i = 0; i < 4; i++) {
            Label nameLbl = new Label(defaultNames.get(i).toString());
            nameLbl.setPrefWidth(210);
            nameLbl.setStyle("-fx-font-weight: bold; -fx-font-size: 13px;");
            stemNameLabels.add(nameLbl);
            ToggleButton muteBtnLayer = new ToggleButton("M");
            muteBtnLayer.setTooltip(new Tooltip("Mute Layer"));
            stemMuteBtns.add(muteBtnLayer);
            ToggleButton soloBtnLayer = new ToggleButton("S");
            soloBtnLayer.setTooltip(new Tooltip("Solo Layer"));
            stemSoloBtns.add(soloBtnLayer);
            muteBtnLayer.setOnAction(e -> {
                if (muteBtnLayer.isSelected()) soloBtnLayer.setSelected(false);
                updateStemVolumes();
            });
            soloBtnLayer.setOnAction(e -> {
                if (soloBtnLayer.isSelected()) muteBtnLayer.setSelected(false);
                updateStemVolumes();
            });
            Slider sliderLayer = new Slider(0, 1, 0.85);
            HBox.setHgrow(sliderLayer, Priority.ALWAYS);
            sliderLayer.valueProperty().addListener((obs, oldV, newV) -> updateStemVolumes());
            stemSliders.add(sliderLayer);
            HBox row = new HBox(10, nameLbl, muteBtnLayer, soloBtnLayer, sliderLayer);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(6, 10, 6, 10));
            mixerBox.getChildren().add(row);
        }
        stemPlayPauseBtn = new Button("▶ Play Stems");
        stemPlayPauseBtn.setDisable(true);
        stemPlayPauseBtn.setOnAction(e -> toggleStemPlayback());
        playOriginalToggleBtn = new ToggleButton("🎧 Original");
        playOriginalToggleBtn.setTooltip(new Tooltip("Switch between Original Track and 4-Layer Stem Mix"));
        playOriginalToggleBtn.setDisable(true);
        playOriginalToggleBtn.setOnAction(e -> updateStemVolumes());
        Button stemRestartBtn = new Button("⏮ Restart");
        stemRestartBtn.setOnAction(e -> {
            for (Object obj : stemPlayers) {
                if (obj instanceof MediaPlayer mp) mp.seek(Duration.ZERO);
            }
            if (stemOriginalPlayer != null) stemOriginalPlayer.seek(Duration.ZERO);
        });
        stemSeekSlider = new Slider(0, 100, 0);
        HBox.setHgrow(stemSeekSlider, Priority.ALWAYS);
        stemSeekSlider.setOnMousePressed(e -> isStemSeeking = true);
        stemSeekSlider.setOnMouseReleased(e -> {
            if (!stemPlayers.isEmpty() && stemPlayers.get(0) instanceof MediaPlayer lead && lead.getTotalDuration() != null) {
                double targetSec = (stemSeekSlider.getValue() / 100.0) * lead.getTotalDuration().toSeconds();
                for (Object obj : stemPlayers) {
                    if (obj instanceof MediaPlayer mp) mp.seek(Duration.seconds(targetSec));
                }
                if (stemOriginalPlayer != null) stemOriginalPlayer.seek(Duration.seconds(targetSec));
            }
            isStemSeeking = false;
        });
        stemTimeLabel = new Label("0:00 / 0:00");
        stemTimeLabel.setStyle("-fx-font-size: 12px;");
        HBox stemTransport = new HBox(12, stemPlayPauseBtn, playOriginalToggleBtn, stemRestartBtn, stemSeekSlider, stemTimeLabel);
        stemTransport.setAlignment(Pos.CENTER_LEFT);
        exportAllStemsBtn = new Button("💾 Save All 4 Stems...");
        exportAllStemsBtn.setDisable(true);
        exportAllStemsBtn.setOnAction(e -> exportAllStems(stage));
        exportMixBtn = new Button("💾 Save Current Mix (.wav)...");
        exportMixBtn.setDisable(true);
        exportMixBtn.setOnAction(e -> exportCustomMix(stage));
        HBox exportRow = new HBox(10, exportAllStemsBtn, exportMixBtn);
        exportRow.setAlignment(Pos.CENTER_LEFT);
        splitAiBtn.setOnAction(e -> runStemSeparation(true, stemGlobalStatusLabel, selectedTrackLabel, spinner, splitAiBtn, splitFfmpegBtn));
        splitFfmpegBtn.setOnAction(e -> runStemSeparation(false, stemGlobalStatusLabel, selectedTrackLabel, spinner, splitAiBtn, splitFfmpegBtn));
        VBox box = new VBox(12, header, stemGlobalStatusLabel, selectedTrackLabel, actionRow, new Separator(), mixerBox, new Separator(), stemTransport, exportRow);
        box.setPadding(new Insets(18));
        BorderPane.setMargin(box, new Insets(0, 14, 0, 14));
        return box;
    }

    private void showInAppStemTrackPicker(Stage ownerStage, Label selectedTrackLabel) {
        Dialog<File> dialog = new Dialog<>();
        dialog.initOwner(ownerStage);
        dialog.setTitle("Select Track from Nores");
        dialog.setHeaderText("Choose a track from your Queue or Saved Playlists:");

        ButtonType selectBtnType = new ButtonType("Select Track", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(selectBtnType, ButtonType.CANCEL);

        ComboBox<String> sourceSelector = new ComboBox<>();
        sourceSelector.getItems().add("Active Queue (" + activeQueue.size() + ")");
        for (Object key : savedPlaylists.keySet()) {
            ObservableList list = (ObservableList) savedPlaylists.get(key);
            sourceSelector.getItems().add("Playlist: " + key + " (" + (list != null ? list.size() : 0) + ")");
        }
        sourceSelector.getSelectionModel().selectFirst();
        sourceSelector.setMaxWidth(Double.MAX_VALUE);

        ListView<File> trackList = new ListView<>();
        trackList.setPrefSize(420, 260);
        trackList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(File item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    String icon = isVideoFile(item.getName()) ? "🎬  " : "🎵  ";
                    setText((getIndex() + 1) + ".  " + icon + item.getName());
                }
            }
        });

        Runnable populateList = () -> {
            int idx = sourceSelector.getSelectionModel().getSelectedIndex();
            trackList.getItems().clear();
            if (idx == 0) {
                for (Object obj : activeQueue) {
                    if (obj instanceof File f) trackList.getItems().add(f);
                }
            } else if (idx > 0) {
                List keys = new ArrayList(savedPlaylists.keySet());
                if (idx - 1 < keys.size()) {
                    ObservableList pl = (ObservableList) savedPlaylists.get(keys.get(idx - 1));
                    if (pl != null) {
                        for (Object obj : pl) {
                            if (obj instanceof File f) trackList.getItems().add(f);
                        }
                    }
                }
            }
            if (!trackList.getItems().isEmpty()) {
                trackList.getSelectionModel().selectFirst();
            }
        };
        sourceSelector.setOnAction(ev -> populateList.run());
        populateList.run();
        Node okButton = dialog.getDialogPane().lookupButton(selectBtnType);
        okButton.setDisable(trackList.getSelectionModel().getSelectedItem() == null);
        trackList.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
            okButton.setDisable(newV == null);
        });
        trackList.setOnMouseClicked(ev -> {
            if (ev.getClickCount() == 2 && trackList.getSelectionModel().getSelectedItem() != null) {
                dialog.setResult(trackList.getSelectionModel().getSelectedItem());
                dialog.close();
            }
        });
        VBox content = new VBox(10, new Label("Source:"), sourceSelector, new Label("Tracks:"), trackList);
        content.setPadding(new Insets(12));
        dialog.getDialogPane().setContent(content);
        dialog.setResultConverter(btn -> btn == selectBtnType ? trackList.getSelectionModel().getSelectedItem() : null);
        Optional<File> chosen = dialog.showAndWait();
        chosen.ifPresent(file -> {
            stemSourceFile = file;
            selectedTrackLabel.setText("Target Track: " + file.getName());
            stemGlobalStatusLabel.setText("Ready to split: " + file.getName());
        });
    }
    private void runStemSeparation(boolean useDemucs, Label statusLabel, Label selectedTrackLabel,
                                   ProgressIndicator spinner, Button btn1, Button btn2) {
        if (!isFfmpegReady() || (useDemucs && !isDemucsReady())) {
            ensureMediaToolsInstalledAsync(true);
            statusLabel.setText("⏳ Missing tools detected — auto-downloading FFmpeg" + (useDemucs ? " & Demucs AI" : "") + " in background! Try again once ready.");
            return;
        }
        if (stemSourceFile == null) {
            if (currentIndex >= 0 && currentIndex < activeQueue.size()) {
                stemSourceFile = (File) activeQueue.get(currentIndex);
            } else if (!activeQueue.isEmpty()) {
                stemSourceFile = (File) activeQueue.get(0);
            } else {
                statusLabel.setText("Please select a track first!");
                return;
            }
            selectedTrackLabel.setText("Target Track: " + stemSourceFile.getName());
        }
        if (activePlayer != null && activePlayer.getStatus() == MediaPlayer.Status.PLAYING) {
            activePlayer.pause();
            playPauseBtn.setText("▶");
        }
        File target = stemSourceFile;
        String safeBase = sanitizeFolderName(stripExtension(target.getName()));
        Path outDir = STEMS_ROOT.resolve((useDemucs ? "ai_clean_" : "ff_clean_") + safeBase);
        btn1.setDisable(true);
        btn2.setDisable(true);
        spinner.setVisible(true);
        statusLabel.setText(useDemucs
                ? "Running Demucs AI separation (takes ~15–45s)..."
                : "Splitting into 4 acoustic layers with FFmpeg...");
        Thread worker = new Thread(() -> {
            try {
                Files.createDirectories(outDir);
                List layers = new ArrayList();
                List labels;
                String ffmpegExe = resolveFfmpegExecutable();
                File cleanOriginalMp3 = outDir.resolve("original_clean.mp3").toFile();
                if (!cleanOriginalMp3.exists()) {
                    Process origConv = new ProcessBuilder(
                            ffmpegExe, "-y", "-i", target.getAbsolutePath(),
                            "-ar", "44100", "-ac", "2", "-b:a", "192k", cleanOriginalMp3.getAbsolutePath()
                    ).redirectErrorStream(true).start();
                    consumeStream(origConv);
                }
                if (useDemucs) {
                    labels = Arrays.asList("🎤 Vocals", "🥁 Drums", "🎸 Bass", "🎹 Other");
                    File readyVocals = outDir.resolve("vocals.mp3").toFile();
                    if (!readyVocals.exists()) {
                        File cleanInputWav = outDir.resolve("source_clean.wav").toFile();
                        Process prep = new ProcessBuilder(
                                ffmpegExe, "-y", "-i", target.getAbsolutePath(),
                                "-ar", "44100", "-ac", "2", cleanInputWav.getAbsolutePath()
                        ).redirectErrorStream(true).start();
                        consumeStream(prep);
                        if (prep.waitFor() != 0 || !cleanInputWav.exists()) {
                            throw new RuntimeException("FFmpeg could not read input file: " + target.getName());
                        }
                        String demucsCmd = Files.exists(DEMUCS_EXE) ? DEMUCS_EXE.toAbsolutePath().toString() : "demucs";
                        ProcessBuilder pb = new ProcessBuilder(
                                demucsCmd, "-n", "htdemucs", "-o", outDir.toAbsolutePath().toString(), cleanInputWav.getAbsolutePath()
                        );
                        pb.redirectErrorStream(true);
                        Process proc = pb.start();
                        StringBuilder fullLog = new StringBuilder();
                        String lastErrorLine = "";
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                            String line;
                            while ((line = br.readLine()) != null) {
                                fullLog.append(line).append("\n");
                                if (!line.isBlank()) lastErrorLine = line;
                            }
                        }
                        Files.writeString(STEMS_ROOT.resolve("demucs_last.log"), fullLog.toString());
                        int exit = proc.waitFor();
                        if (exit != 0) {
                            throw new RuntimeException("Demucs error (" + exit + "): " + lastErrorLine);
                        }
                        File songFolder = outDir.resolve("htdemucs").resolve("source_clean").toFile();
                        if (!songFolder.exists()) {
                            File[] subDirs = outDir.resolve("htdemucs").toFile().listFiles(File::isDirectory);
                            if (subDirs != null && subDirs.length > 0) songFolder = subDirs[0];
                        }
                        List stemNames = Arrays.asList("vocals", "drums", "bass", "other");
                        for (int i = 0; i < stemNames.size(); i++) {
                            String sName = stemNames.get(i).toString();
                            File wavIn = new File(songFolder, sName + ".wav");
                            File mp3Out = outDir.resolve(sName + ".mp3").toFile();
                            Process conv = new ProcessBuilder(
                                    ffmpegExe, "-y", "-i", wavIn.getAbsolutePath(), "-b:a", "192k", mp3Out.getAbsolutePath()
                            ).redirectErrorStream(true).start();
                            consumeStream(conv);
                            if (conv.waitFor() != 0) {
                                throw new RuntimeException("FFmpeg failed converting " + sName + ".wav");
                            }
                        }
                    }
                    layers.add(outDir.resolve("vocals.mp3").toFile());
                    layers.add(outDir.resolve("drums.mp3").toFile());
                    layers.add(outDir.resolve("bass.mp3").toFile());
                    layers.add(outDir.resolve("other.mp3").toFile());
                } else {
                    labels = Arrays.asList("🎤 Center / Vocals", "✨ Highs / Air", "🔊 Sub & Bass", "🌌 Wide Stereo");
                    layers.add(outDir.resolve("vocals_center.mp3").toFile());
                    layers.add(outDir.resolve("highs_air.mp3").toFile());
                    layers.add(outDir.resolve("bass_sub.mp3").toFile());
                    layers.add(outDir.resolve("wide_stereo.mp3").toFile());
                    List filters = Arrays.asList(
                            "pan=mono|c0=0.5c0+0.5c1,bandpass=f=1500:w=3200",
                            "highpass=f=4000",
                            "lowpass=f=250",
                            "pan=mono|c0=0.5c0-0.5c1"
                    );
                    for (int i = 0; i < 4; i++) {
                        File outLayer = (File) layers.get(i);
                        if (!outLayer.exists()) {
                            ProcessBuilder pb = new ProcessBuilder(
                                    ffmpegExe, "-y", "-i", target.getAbsolutePath(),
                                    "-af", filters.get(i).toString(), "-b:a", "192k", outLayer.getAbsolutePath()
                            );
                            pb.redirectErrorStream(true);
                            Process p = pb.start();
                            consumeStream(p);
                            if (p.waitFor() != 0) {
                                throw new RuntimeException("FFmpeg failed while generating layer " + (i + 1));
                            }
                        }
                    }
                }
                Platform.runLater(() -> {
                    spinner.setVisible(false);
                    btn1.setDisable(false);
                    btn2.setDisable(false);
                    for (int i = 0; i < 4; i++) {
                        ((Label) stemNameLabels.get(i)).setText(labels.get(i).toString());
                        ((ToggleButton) stemMuteBtns.get(i)).setSelected(false);
                        ((ToggleButton) stemSoloBtns.get(i)).setSelected(false);
                        ((Slider) stemSliders.get(i)).setValue(0.85);
                    }
                    if (playOriginalToggleBtn != null) playOriginalToggleBtn.setSelected(false);
                    loadStemPlayers(layers, cleanOriginalMp3.exists() ? cleanOriginalMp3 : target);
                    statusLabel.setText("✅ Playing 4 separated layers for: " + target.getName());
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    spinner.setVisible(false);
                    btn1.setDisable(false);
                    btn2.setDisable(false);
                    statusLabel.setText("❌ " + ex.getMessage());
                });
            }
        });
        worker.setDaemon(true);
        worker.start();
    }
    private String resolveFfmpegExecutable() {
        if (Files.exists(MANAGED_FFMPEG_EXE)) {
            return MANAGED_FFMPEG_EXE.toAbsolutePath().toString();
        }
        String localName = IS_WINDOWS ? "ffmpeg.exe" : "ffmpeg";
        File local = new File(localName);
        if (local.exists()) return local.getAbsolutePath();
        String cmd = ProcessHandle.current().info().command().orElse("");
        if (!cmd.isEmpty()) {
            File exeDir = new File(cmd).getParentFile();
            if (exeDir != null) {
                File f1 = new File(exeDir, localName);
                if (f1.exists()) return f1.getAbsolutePath();
                File f2 = new File(exeDir, "app/" + localName);
                if (f2.exists()) return f2.getAbsolutePath();
            }
        }
        return "ffmpeg";
    }
    private void loadStemPlayers(List files, File originalFile) {
        stopAndDisposeStems();
        currentStemFiles.clear();
        currentStemFiles.addAll(files);
        for (int i = 0; i < files.size(); i++) {
            File f = (File) files.get(i);
            if (f != null && f.exists()) {
                Media m = new Media(f.toURI().toString());
                MediaPlayer mp = new MediaPlayer(m);
                mp.setRate(playbackSpeed);
                stemPlayers.add(mp);
            }
        }
        if (originalFile != null && originalFile.exists()) {
            Media origMedia = new Media(originalFile.toURI().toString());
            stemOriginalPlayer = new MediaPlayer(origMedia);
            stemOriginalPlayer.setRate(playbackSpeed);
        }
        updateStemVolumes();
        if (!stemPlayers.isEmpty() && stemPlayers.get(0) instanceof MediaPlayer lead) {
            lead.currentTimeProperty().addListener((obs, oldT, newT) -> {
                if (!isStemSeeking && lead.getTotalDuration() != null) {
                    double total = lead.getTotalDuration().toSeconds();
                    if (total > 0) {
                        stemSeekSlider.setValue((newT.toSeconds() / total) * 100.0);
                    }
                    stemTimeLabel.setText(formatDuration(newT) + " / " + formatDuration(lead.getTotalDuration()));
                }
            });
            lead.setOnEndOfMedia(() -> {
                for (Object obj : stemPlayers) {
                    if (obj instanceof MediaPlayer mp) {
                        mp.pause();
                        mp.seek(Duration.ZERO);
                    }
                }
                if (stemOriginalPlayer != null) {
                    stemOriginalPlayer.pause();
                    stemOriginalPlayer.seek(Duration.ZERO);
                }
                stemPlayPauseBtn.setText("▶ Play Stems");
            });
            final boolean[] startedOnce = {false};
            lead.setOnReady(() -> {
                if (!startedOnce[0]) {
                    startedOnce[0] = true;
                    updateStemVolumes();
                    for (Object obj : stemPlayers) {
                        if (obj instanceof MediaPlayer mp) mp.play();
                    }
                    if (stemOriginalPlayer != null) stemOriginalPlayer.play();
                }
            });
        }
        stemPlayPauseBtn.setDisable(false);
        if (playOriginalToggleBtn != null) playOriginalToggleBtn.setDisable(false);
        if (exportAllStemsBtn != null) exportAllStemsBtn.setDisable(false);
        if (exportMixBtn != null) exportMixBtn.setDisable(false);
        stemPlayPauseBtn.setText("⏸ Pause Stems");
    }
    private void toggleStemPlayback() {
        if (stemPlayers.isEmpty()) return;
        MediaPlayer lead = (MediaPlayer) stemPlayers.get(0);
        boolean playing = lead.getStatus() == MediaPlayer.Status.PLAYING;
        if (!playing) updateStemVolumes();
        for (Object obj : stemPlayers) {
            if (obj instanceof MediaPlayer mp) {
                if (playing) mp.pause();
                else mp.play();
            }
        }
        if (stemOriginalPlayer != null) {
            if (playing) stemOriginalPlayer.pause();
            else stemOriginalPlayer.play();
        }
        stemPlayPauseBtn.setText(playing ? "▶ Play Stems" : "⏸ Pause Stems");
    }
    private void updateStemVolumes() {
        boolean playOriginal = playOriginalToggleBtn != null && playOriginalToggleBtn.isSelected();
        if (playOriginalToggleBtn != null) {
            playOriginalToggleBtn.setStyle(playOriginal
                    ? "-fx-background-color: " + currentTheme.accent + "; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 6; -fx-cursor: hand;"
                    : "-fx-background-color: " + currentTheme.bgControl + "; -fx-text-fill: " + currentTheme.textPrimary + "; -fx-background-radius: 6; -fx-cursor: hand;");
        }
        if (stemOriginalPlayer != null) stemOriginalPlayer.setVolume(playOriginal ? 0.85 : 0.0);
        boolean anySolo = false;
        for (Object obj : stemSoloBtns) {
            if (obj instanceof ToggleButton sb && sb.isSelected()) {
                anySolo = true;
                break;
            }
        }
        for (int i = 0; i < stemMuteBtns.size(); i++) {
            ToggleButton mb = (ToggleButton) stemMuteBtns.get(i);
            ToggleButton sb = (ToggleButton) stemSoloBtns.get(i);
            boolean muted = mb.isSelected();
            boolean soloed = sb.isSelected();
            mb.setStyle(muted
                    ? "-fx-background-color: #EF4444; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 6; -fx-cursor: hand;"
                    : "-fx-background-color: " + currentTheme.bgControl + "; -fx-text-fill: " + currentTheme.textPrimary + "; -fx-background-radius: 6; -fx-cursor: hand;");
            sb.setStyle(soloed
                    ? "-fx-background-color: " + currentTheme.accent + "; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 6; -fx-cursor: hand;"
                    : "-fx-background-color: " + currentTheme.bgControl + "; -fx-text-fill: " + currentTheme.textPrimary + "; -fx-background-radius: 6; -fx-cursor: hand;");
            if (i < stemPlayers.size() && stemPlayers.get(i) instanceof MediaPlayer mp) {
                if (playOriginal || muted || (anySolo && !soloed)) mp.setVolume(0);
                else mp.setVolume(((Slider) stemSliders.get(i)).getValue());
            }
        }
    }
    private void stopAndDisposeStems() {
        for (Object obj : stemPlayers) {
            if (obj instanceof MediaPlayer mp) {
                mp.stop();
                mp.dispose();
            }
        }
        stemPlayers.clear();
        if (stemOriginalPlayer != null) {
            stemOriginalPlayer.stop();
            stemOriginalPlayer.dispose();
            stemOriginalPlayer = null;
        }
        if (stemPlayPauseBtn != null) {
            stemPlayPauseBtn.setText("▶ Play Stems");
            stemPlayPauseBtn.setDisable(true);
        }
        if (playOriginalToggleBtn != null) {
            playOriginalToggleBtn.setSelected(false);
            playOriginalToggleBtn.setDisable(true);
        }
        if (exportAllStemsBtn != null) exportAllStemsBtn.setDisable(true);
        if (exportMixBtn != null) exportMixBtn.setDisable(true);
    }
    private void exportAllStems(Stage stage) {
        if (currentStemFiles.isEmpty()) return;
        DirectoryChooser chooser = createMediaDirectoryChooser("Choose Folder to Save All 4 Stems");
        File destFolder = chooser.showDialog(stage);
        if (destFolder == null) return;
        try {
            String base = stripExtension(stemSourceFile.getName());
            int copied = 0;
            for (Object obj : currentStemFiles) {
                if (obj instanceof File stem && stem.exists()) {
                    Path targetPath = destFolder.toPath().resolve(base + "_" + stem.getName());
                    Files.copy(stem.toPath(), targetPath, StandardCopyOption.REPLACE_EXISTING);
                    copied++;
                }
            }
            stemGlobalStatusLabel.setText("✅ Saved " + copied + " stem files to: " + destFolder.getAbsolutePath());
        } catch (Exception ex) {
            stemGlobalStatusLabel.setText("❌ Export failed: " + ex.getMessage());
        }
    }
    private void exportCustomMix(Stage stage) {
        if (currentStemFiles.size() < 4) return;
        if (!isFfmpegReady()) {
            ensureMediaToolsInstalledAsync(true);
            stemGlobalStatusLabel.setText("⏳ Downloading FFmpeg in background—please wait a moment before exporting...");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save Custom Stem Mix");
        chooser.setInitialFileName(stripExtension(stemSourceFile.getName()) + "_mix.wav");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("WAV Audio (.wav)", "*.wav"));
        File outFile = chooser.showSaveDialog(stage);
        if (outFile == null) return;
        boolean anySolo = false;
        for (Object obj : stemSoloBtns) {
            if (obj instanceof ToggleButton sb && sb.isSelected()) {
                anySolo = true;
                break;
            }
        }
        List gains = new ArrayList();
        for (int i = 0; i < 4; i++) {
            boolean muted = ((ToggleButton) stemMuteBtns.get(i)).isSelected();
            boolean soloed = ((ToggleButton) stemSoloBtns.get(i)).isSelected();
            double g = (muted || (anySolo && !soloed)) ? 0.0 : ((Slider) stemSliders.get(i)).getValue();
            gains.add(g);
        }
        File f0 = (File) currentStemFiles.get(0);
        File f1 = (File) currentStemFiles.get(1);
        File f2 = (File) currentStemFiles.get(2);
        File f3 = (File) currentStemFiles.get(3);
        stemGlobalStatusLabel.setText("⏳ Rendering custom mix...");
        Thread mixWorker = new Thread(() -> {
            try {
                String ffmpegExe = resolveFfmpegExecutable();
                String filter = String.format(Locale.US,
                        "[0:a]volume=%.3f[a0];[1:a]volume=%.3f[a1];[2:a]volume=%.3f[a2];[3:a]volume=%.3f[a3];[a0][a1][a2][a3]amix=inputs=4:duration=longest:normalize=0",
                        gains.get(0), gains.get(1), gains.get(2), gains.get(3));
                ProcessBuilder pb = new ProcessBuilder(
                        ffmpegExe, "-y",
                        "-i", f0.getAbsolutePath(),
                        "-i", f1.getAbsolutePath(),
                        "-i", f2.getAbsolutePath(),
                        "-i", f3.getAbsolutePath(),
                        "-filter_complex", filter,
                        outFile.getAbsolutePath()
                );
                pb.redirectErrorStream(true);
                Process p = pb.start();
                consumeStream(p);
                int exit = p.waitFor();
                Platform.runLater(() -> {
                    if (exit == 0) stemGlobalStatusLabel.setText("✅ Saved custom mix to: " + outFile.getAbsolutePath());
                    else stemGlobalStatusLabel.setText("❌ FFmpeg mix export failed (code " + exit + ")");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> stemGlobalStatusLabel.setText("❌ Mix export error: " + ex.getMessage()));
            }
        });
        mixWorker.setDaemon(true);
        mixWorker.start();
    }
    private StackPane buildQueuePage() {
        Label header = new Label("Play Queue");
        header.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");
        Label sub = new Label("Supports audio & video — Double-click to play • Right-click to rename • Drag & drop files here");
        sub.setStyle("-fx-font-size: 12px; -fx-opacity: 0.75;");
        showVideoBtn = new Button("🎬 Show Video");
        showVideoBtn.setVisible(false);
        showVideoBtn.setManaged(false);
        showVideoBtn.setOnAction(e -> {
            isVideoUserHidden = false;
            updateVideoOverlayVisibility();
        });
        Button queueDeleteBtn = new Button("Delete");
        queueDeleteBtn.setOnAction(e -> {
            if (!queueDeleteMode) {
                if (activeQueue.isEmpty()) return;
                queueDeleteMode = true;
                selectedQueueIndices.clear();
                queueDeleteBtn.setText("Delete All");
                queueListView.refresh();
            } else {
                if (!selectedQueueIndices.isEmpty()) {
                    File currentlyPlayingFile = (currentIndex >= 0 && currentIndex < activeQueue.size())
                            ? (File) activeQueue.get(currentIndex)
                            : null;
                    boolean wasPlayingDeleted = selectedQueueIndices.contains(currentIndex);
                    List sortedDesc = new ArrayList(selectedQueueIndices);
                    sortedDesc.sort(Collections.reverseOrder());
                    for (Object idxObj : sortedDesc) {
                        int idx = ((Integer) idxObj).intValue();
                        if (idx >= 0 && idx < activeQueue.size()) activeQueue.remove(idx);
                    }
                    if (activeQueue.isEmpty()) {
                        if (activePlayer != null) {
                            activePlayer.stop();
                            activePlayer.dispose();
                            activePlayer = null;
                        }
                        if (activeMediaView != null) activeMediaView.setMediaPlayer(null);
                        isVideoUserHidden = false;
                        isVideoFullWindow = false;
                        updateVideoOverlayVisibility();
                        currentIndex = -1;
                        trackTitleLabel.setText("No Track Selected");
                        trackSubtitleLabel.setText("Queue is empty");
                        playPauseBtn.setText("▶");
                        progressSlider.setValue(0);
                        currentTimeLabel.setText("0:00");
                        totalTimeLabel.setText("0:00");
                    } else if (wasPlayingDeleted) {
                        int firstRemoved = (Integer) Collections.min(selectedQueueIndices);
                        int nextIdx = Math.min(firstRemoved, activeQueue.size() - 1);
                        playTrack(nextIdx);
                    } else if (currentlyPlayingFile != null) {
                        currentIndex = activeQueue.indexOf(currentlyPlayingFile);
                        if (currentIndex >= 0) {
                            File currentFile = (File) activeQueue.get(currentIndex);
                            boolean isVideo = isVideoFile(currentFile.getName());
                            trackSubtitleLabel.setText((isVideo ? "Video • " : "Audio • ") + (currentIndex + 1) + " of " + activeQueue.size());
                        }
                    } else {
                        trackSubtitleLabel.setText(activeQueue.size() + " saved track(s) — Double-click to play");
                    }
                    saveAppState();
                }
                selectedQueueIndices.clear();
                queueDeleteMode = false;
                queueDeleteBtn.setText("Delete");
                queueListView.refresh();
            }
        });
        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        HBox headerRow = new HBox(10, header, headerSpacer, showVideoBtn, queueDeleteBtn);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        queueListView = new ListView(activeQueue);
        queueListView.setCellFactory(lv -> createQueueCell());
        queueListView.setOnMouseClicked(e -> {
            if (!queueDeleteMode && e.getClickCount() == 2) {
                int selected = queueListView.getSelectionModel().getSelectedIndex();
                if (selected >= 0) playTrack(selected);
            }
        });
        VBox.setVgrow(queueListView, Priority.ALWAYS);
        queuePage = new VBox(10, headerRow, sub, queueListView);
        queuePage.setPadding(new Insets(18));
        videoOverlayLayer = new Pane();
        videoOverlayLayer.setPickOnBounds(false);
        videoOverlayTitleLabel = new Label("🎬 Video");
        videoOverlayTitleLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold;");
        videoOverlayTitleLabel.setMaxWidth(190);
        Region titleSpacer = new Region();
        HBox.setHgrow(titleSpacer, Priority.ALWAYS);
        videoExpandBtn = new Button("⛶");
        videoExpandBtn.setTooltip(new Tooltip("Toggle Full Window / Mini Player"));
        videoExpandBtn.setOnAction(e -> {
            isVideoFullWindow = !isVideoFullWindow;
            videoExpandBtn.setText(isVideoFullWindow ? "🗗" : "⛶");
            layoutVideoFloatingCard();
        });
        videoHideBtn = new Button("✕");
        videoHideBtn.setTooltip(new Tooltip("Hide Video Display"));
        videoHideBtn.setOnAction(e -> {
            isVideoUserHidden = true;
            isVideoFullWindow = false;
            if (videoExpandBtn != null) videoExpandBtn.setText("⛶");
            updateVideoOverlayVisibility();
        });
        videoTitleBar = new HBox(6, videoOverlayTitleLabel, titleSpacer, videoExpandBtn, videoHideBtn);
        videoTitleBar.setAlignment(Pos.CENTER_LEFT);
        videoTitleBar.setPadding(new Insets(6, 8, 6, 10));
        videoTitleBar.setCursor(Cursor.MOVE);
        videoTitleBar.setOnMousePressed(e -> {
            if (isVideoFullWindow) return;
            dragAnchorX = e.getSceneX() - videoFloatingCard.getLayoutX();
            dragAnchorY = e.getSceneY() - videoFloatingCard.getLayoutY();
        });
        videoTitleBar.setOnMouseDragged(e -> {
            if (isVideoFullWindow) return;
            double maxX = Math.max(0, videoOverlayLayer.getWidth() - videoFloatingCard.getWidth());
            double maxY = Math.max(0, videoOverlayLayer.getHeight() - videoFloatingCard.getHeight());
            double newX = Math.max(0, Math.min(maxX, e.getSceneX() - dragAnchorX));
            double newY = Math.max(0, Math.min(maxY, e.getSceneY() - dragAnchorY));
            videoFloatingCard.setLayoutX(newX);
            videoFloatingCard.setLayoutY(newY);
            savedVideoX = newX;
            savedVideoY = newY;
        });
        activeMediaView = new MediaView();
        activeMediaView.setPreserveRatio(true);
        videoResizeHandle = new Label("◢");
        videoResizeHandle.setStyle("-fx-text-fill: rgba(255,255,255,0.85); -fx-font-size: 13px; -fx-padding: 2 5;");
        videoResizeHandle.setCursor(Cursor.SE_RESIZE);
        StackPane.setAlignment(videoResizeHandle, Pos.BOTTOM_RIGHT);
        videoResizeHandle.setOnMousePressed(e -> {
            if (isVideoFullWindow) return;
            resizeStartX = e.getSceneX();
            resizeStartY = e.getSceneY();
            resizeStartW = videoFloatingCard.getPrefWidth();
            resizeStartH = videoFloatingCard.getPrefHeight();
            e.consume();
        });
        videoResizeHandle.setOnMouseDragged(e -> {
            if (isVideoFullWindow) return;
            double dx = e.getSceneX() - resizeStartX;
            double dy = e.getSceneY() - resizeStartY;
            double maxW = Math.max(220, videoOverlayLayer.getWidth() - videoFloatingCard.getLayoutX());
            double maxH = Math.max(150, videoOverlayLayer.getHeight() - videoFloatingCard.getLayoutY());
            double newW = Math.max(220, Math.min(maxW, resizeStartW + dx));
            double newH = Math.max(150, Math.min(maxH, resizeStartH + dy));
            savedVideoWidth = newW;
            savedVideoHeight = newH;
            videoFloatingCard.setPrefSize(newW, newH);
            videoFloatingCard.setMinSize(newW, newH);
            videoFloatingCard.setMaxSize(newW, newH);
            e.consume();
        });
        videoSurface = new StackPane(activeMediaView, videoResizeHandle);
        videoSurface.setStyle("-fx-background-color: #000000; -fx-background-radius: 0 0 10 10;");
        videoSurface.setMinSize(0, 0);
        VBox.setVgrow(videoSurface, Priority.ALWAYS);
        activeMediaView.fitWidthProperty().bind(videoSurface.widthProperty());
        activeMediaView.fitHeightProperty().bind(videoSurface.heightProperty());
        videoSurface.setOnMouseClicked(e -> {
            if (e.getClickCount() == 1) {
                if (videoSingleClickTimer != null) videoSingleClickTimer.stop();
                videoSingleClickTimer = new Timeline(new KeyFrame(Duration.millis(220), ev -> togglePauseResume()));
                videoSingleClickTimer.setCycleCount(1);
                videoSingleClickTimer.play();
            } else if (e.getClickCount() == 2) {
                if (videoSingleClickTimer != null) videoSingleClickTimer.stop();
                isVideoFullWindow = !isVideoFullWindow;
                videoExpandBtn.setText(isVideoFullWindow ? "🗗" : "⛶");
                layoutVideoFloatingCard();
            }
        });
        videoFloatingCard = new VBox(videoTitleBar, videoSurface);
        videoFloatingCard.setPrefSize(savedVideoWidth, savedVideoHeight);
        videoFloatingCard.setVisible(false);
        videoFloatingCard.setManaged(false);
        videoOverlayLayer.getChildren().add(videoFloatingCard);
        videoOverlayLayer.widthProperty().addListener((obs, o, n) -> layoutVideoFloatingCard());
        videoOverlayLayer.heightProperty().addListener((obs, o, n) -> layoutVideoFloatingCard());
        StackPane container = new StackPane(queuePage, videoOverlayLayer);
        container.setOnDragOver(event -> {
            Dragboard db = event.getDragboard();
            if (db.hasFiles()) {
                event.acceptTransferModes(TransferMode.COPY);
                queuePage.setStyle("-fx-background-color: " + currentTheme.bgCard + "; -fx-background-radius: 10; -fx-border-color: " + currentTheme.accent + "; -fx-border-width: 2; -fx-border-radius: 10;");
            }
            event.consume();
        });
        container.setOnDragExited(event -> {
            queuePage.setStyle("-fx-background-color: " + currentTheme.bgCard + "; -fx-background-radius: 10;");
            event.consume();
        });
        container.setOnDragDropped(event -> {
            Dragboard db = event.getDragboard();
            boolean success = false;
            if (db.hasFiles()) {
                List droppedMedia = new ArrayList<>();
                for (Object itemObj : db.getFiles()) {
                    if (!(itemObj instanceof File item)) continue;
                    if (item.isDirectory()) {
                        File[] folderFiles = item.listFiles((dir, name) -> isSupportedMedia(name));
                        if (folderFiles != null && folderFiles.length > 0) {
                            Arrays.sort(folderFiles);
                            droppedMedia.addAll(Arrays.asList(folderFiles));
                        }
                    } else if (item.isFile() && isSupportedMedia(item.getName())) {
                        droppedMedia.add(item);
                    }
                }
                if (!droppedMedia.isEmpty()) {
                    enqueueFiles(droppedMedia);
                    saveAppState();
                    success = true;
                }
            }
            queuePage.setStyle("-fx-background-color: " + currentTheme.bgCard + "; -fx-background-radius: 10;");
            event.setDropCompleted(success);
            event.consume();
        });
        BorderPane.setMargin(container, new Insets(0, 14, 0, 14));
        return container;
    }
    private void layoutVideoFloatingCard() {
        if (videoOverlayLayer == null || videoFloatingCard == null || !videoFloatingCard.isVisible()) return;
        double areaW = videoOverlayLayer.getWidth();
        double areaH = videoOverlayLayer.getHeight();
        if (areaW <= 0 || areaH <= 0) return;
        if (isVideoFullWindow) {
            videoFloatingCard.setLayoutX(0);
            videoFloatingCard.setLayoutY(0);
            videoFloatingCard.setPrefSize(areaW, areaH);
            videoFloatingCard.setMinSize(areaW, areaH);
            videoFloatingCard.setMaxSize(areaW, areaH);
            if (videoResizeHandle != null) videoResizeHandle.setVisible(false);
        } else {
            double w = Math.min(savedVideoWidth, areaW - 24);
            double h = Math.min(savedVideoHeight, areaH - 24);
            w = Math.max(220, w);
            h = Math.max(150, h);
            videoFloatingCard.setPrefSize(w, h);
            videoFloatingCard.setMinSize(w, h);
            videoFloatingCard.setMaxSize(w, h);
            double x = (savedVideoX < 0) ? (areaW - w - 18) : Math.max(0, Math.min(areaW - w, savedVideoX));
            double y = (savedVideoY < 0) ? (areaH - h - 18) : Math.max(0, Math.min(areaH - h, savedVideoY));
            videoFloatingCard.setLayoutX(x);
            videoFloatingCard.setLayoutY(y);
            if (videoResizeHandle != null) videoResizeHandle.setVisible(true);
        }
    }
    private void updateVideoOverlayVisibility() {
        boolean hasVideo = false;
        if (activePlayer != null && currentIndex >= 0 && currentIndex < activeQueue.size()) {
            File currentFile = (File) activeQueue.get(currentIndex);
            hasVideo = isVideoFile(currentFile.getName());
            if (hasVideo && videoOverlayTitleLabel != null) {
                videoOverlayTitleLabel.setText("🎬 " + stripExtension(currentFile.getName()));
            }
        }
        if (videoFloatingCard != null) {
            boolean showCard = hasVideo && !isVideoUserHidden;
            videoFloatingCard.setVisible(showCard);
            videoFloatingCard.setManaged(showCard);
            if (showCard) Platform.runLater(this::layoutVideoFloatingCard);
        }
        if (showVideoBtn != null) {
            boolean showRestorePill = hasVideo && isVideoUserHidden;
            showVideoBtn.setVisible(showRestorePill);
            showVideoBtn.setManaged(showRestorePill);
        }
    }
    private VBox buildPlaylistCreatorPage(Stage stage) {
        Label header = new Label("Playlist Studio");
        header.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");
        Label statusLabel = new Label("Create a playlist name first, then add audio or video files (Right-click any song to rename).");
        statusLabel.setStyle("-fx-font-size: 12px; -fx-opacity: 0.75;");
        TextField nameInput = new TextField();
        nameInput.setPromptText("Enter new playlist name...");
        nameInput.setPrefWidth(190);
        Button createBtn = new Button("Create");
        ComboBox playlistSelector = new ComboBox();
        playlistSelector.setPromptText("Select playlist...");
        playlistSelector.setPrefWidth(180);
        Button deletePlaylistBtn = new Button("🗑 Delete Playlist");
        editorListView = new ListView();
        editorListView.setCellFactory(lv -> createMediaCell(false));
        VBox.setVgrow(editorListView, Priority.ALWAYS);
        if (!savedPlaylists.isEmpty()) {
            playlistSelector.getItems().addAll(savedPlaylists.keySet());
            String firstPlaylist = savedPlaylists.keySet().iterator().next().toString();
            playlistSelector.getSelectionModel().select(firstPlaylist);
            editorListView.setItems((ObservableList) savedPlaylists.get(firstPlaylist));
            statusLabel.setText("Loaded saved playlist: " + firstPlaylist);
        }
        Runnable createPlaylistAction = () -> {
            String name = nameInput.getText().trim();
            if (name.isEmpty()) {
                statusLabel.setText("Please type a playlist name before clicking Create.");
                return;
            }
            if (savedPlaylists.containsKey(name)) {
                playlistSelector.setValue(name);
                editorListView.setItems((ObservableList) savedPlaylists.get(name));
                statusLabel.setText("Switched to existing playlist: " + name);
                return;
            }
            ObservableList list = FXCollections.observableArrayList();
            savedPlaylists.put(name, list);
            playlistSelector.getItems().add(name);
            playlistSelector.getSelectionModel().select(name);
            editorListView.setItems(list);
            nameInput.clear();
            saveAppState();
            statusLabel.setText("Created playlist: " + name + ". Click '+ Add Audio/Video' to add tracks!");
        };
        createBtn.setOnAction(e -> createPlaylistAction.run());
        nameInput.setOnAction(e -> createPlaylistAction.run());
        playlistSelector.setOnAction(e -> {
            Object sel = playlistSelector.getValue();
            if (sel != null && savedPlaylists.containsKey(sel.toString())) {
                editorListView.setItems((ObservableList) savedPlaylists.get(sel.toString()));
                statusLabel.setText("Editing playlist: " + sel);
            }
        });
        deletePlaylistBtn.setOnAction(e -> {
            Object sel = playlistSelector.getValue();
            if (sel == null) {
                statusLabel.setText("Select a playlist to delete first!");
                return;
            }
            String targetName = sel.toString();
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Delete playlist '" + targetName + "'?",
                    ButtonType.YES, ButtonType.NO);
            confirm.setHeaderText(null);
            confirm.setTitle("Delete Playlist");
            Optional result = confirm.showAndWait();
            if (result.isPresent() && result.get() == ButtonType.YES) {
                savedPlaylists.remove(targetName);
                playlistSelector.getItems().remove(targetName);
                if (!playlistSelector.getItems().isEmpty()) {
                    String nextName = playlistSelector.getItems().get(0).toString();
                    playlistSelector.getSelectionModel().select(nextName);
                    editorListView.setItems((ObservableList) savedPlaylists.get(nextName));
                    statusLabel.setText("Deleted '" + targetName + "'. Switched to: " + nextName);
                } else {
                    playlistSelector.setValue(null);
                    editorListView.setItems(FXCollections.observableArrayList());
                    statusLabel.setText("Deleted playlist: " + targetName);
                }
                saveAppState();
            }
        });
        Button addFilesBtn = new Button("+ Add Audio/Video");
        Button upBtn = new Button("↑ Move Up");
        Button downBtn = new Button("↓ Move Down");
        Button shufflePatternBtn = new Button("🔀 Shuffle Pattern");
        Button removeBtn = new Button("✕ Remove Song");
        Button playNowBtn = new Button("▶ Play Playlist");
        addFilesBtn.setOnAction(e -> {
            Object sel = playlistSelector.getValue();
            if (sel == null) {
                statusLabel.setText("Create or select a playlist first!");
                return;
            }
            List files = createMediaFileChooser().showOpenMultipleDialog(stage);
            if (files != null && !files.isEmpty()) {
                ObservableList target = (ObservableList) savedPlaylists.get(sel.toString());
                target.addAll(files);
                editorListView.setItems(target);
                editorListView.refresh();
                saveAppState();
                statusLabel.setText("Added " + files.size() + " file(s) to " + sel + ".");
            }
        });
        upBtn.setOnAction(e -> {
            ObservableList list = editorListView.getItems();
            int idx = editorListView.getSelectionModel().getSelectedIndex();
            if (list != null && idx > 0) {
                Collections.swap(list, idx, idx - 1);
                editorListView.getSelectionModel().select(idx - 1);
                saveAppState();
            }
        });
        downBtn.setOnAction(e -> {
            ObservableList list = editorListView.getItems();
            int idx = editorListView.getSelectionModel().getSelectedIndex();
            if (list != null && idx >= 0 && idx < list.size() - 1) {
                Collections.swap(list, idx, idx + 1);
                editorListView.getSelectionModel().select(idx + 1);
                saveAppState();
            }
        });
        shufflePatternBtn.setOnAction(e -> {
            ObservableList list = editorListView.getItems();
            if (list != null && list.size() > 1) {
                FXCollections.shuffle(list);
                saveAppState();
            }
        });
        removeBtn.setOnAction(e -> {
            ObservableList list = editorListView.getItems();
            int idx = editorListView.getSelectionModel().getSelectedIndex();
            if (list != null && idx >= 0) {
                list.remove(idx);
                saveAppState();
                statusLabel.setText("Removed selected song from playlist.");
            }
        });
        playNowBtn.setOnAction(e -> {
            Object sel = playlistSelector.getValue();
            if (sel != null) {
                ObservableList tracks = (ObservableList) savedPlaylists.get(sel.toString());
                if (tracks != null && !tracks.isEmpty()) {
                    loadAndPlayQueue(new ArrayList(tracks));
                    saveAppState();
                    switchTab(0);
                } else {
                    statusLabel.setText("This playlist is empty—add some files first!");
                }
            }
        });
        HBox topRow = new HBox(10, nameInput, createBtn, playlistSelector, deletePlaylistBtn, playNowBtn);
        topRow.setAlignment(Pos.CENTER_LEFT);
        HBox toolsRow = new HBox(8, addFilesBtn, upBtn, downBtn, shufflePatternBtn, removeBtn);
        toolsRow.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(12, header, statusLabel, topRow, toolsRow, editorListView);
        box.setPadding(new Insets(18));
        BorderPane.setMargin(box, new Insets(0, 14, 0, 14));
        return box;
    }
    private ScrollPane buildSettingsPage(Stage stage) {
        Label header = new Label("Settings");
        header.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");
        Label folderLabel = new Label("Default Media Folder:");
        folderLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");
        TextField folderPathInput = new TextField(defaultMediaDirectory);
        folderPathInput.setPromptText("Paste folder path or click Browse...");
        folderPathInput.setPrefWidth(320);
        folderPathInput.textProperty().addListener((obs, oldVal, newVal) -> {
            defaultMediaDirectory = newVal == null ? "" : newVal.trim();
            saveAppState();
        });
        Button browseFolderBtn = new Button("Browse...");
        browseFolderBtn.setOnAction(e -> {
            DirectoryChooser chooser = createMediaDirectoryChooser("Select Default Media Folder");
            File chosen = chooser.showDialog(stage);
            if (chosen != null) {
                defaultMediaDirectory = chosen.getAbsolutePath();
                folderPathInput.setText(defaultMediaDirectory);
                saveAppState();
            }
        });
        Button clearFolderBtn = new Button("Clear");
        clearFolderBtn.setOnAction(e -> {
            defaultMediaDirectory = "";
            folderPathInput.clear();
            saveAppState();
        });
        Label themeLabel = new Label("Appearance Theme:");
        themeLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");
        ComboBox themeSelector = new ComboBox();
        for (AppTheme t : AppTheme.values()) themeSelector.getItems().add(t.displayName);
        themeSelector.setValue(currentTheme.displayName);
        themeSelector.setPrefWidth(240);
        themeSelector.setOnAction(e -> {
            Object val = themeSelector.getValue();
            if (val == null) return;
            String chosen = val.toString();
            for (AppTheme t : AppTheme.values()) {
                if (t.displayName.equals(chosen)) {
                    currentTheme = t;
                    applyTheme();
                    saveAppState();
                    break;
                }
            }
        });
        Label defaultSpeedLabel = new Label("Default Playback Speed:");
        defaultSpeedLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");
        ComboBox defaultSpeedBox = new ComboBox(
                FXCollections.observableArrayList(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)
        );
        defaultSpeedBox.setValue(playbackSpeed);
        defaultSpeedBox.setOnAction(e -> {
            Object val = defaultSpeedBox.getValue();
            if (val instanceof Number num) {
                playbackSpeed = num.doubleValue();
                if (speedBox != null) speedBox.setValue(playbackSpeed);
                if (activePlayer != null && !isForwardHolding) activePlayer.setRate(playbackSpeed);
                saveAppState();
            }
        });
        Label defaultModeLabel = new Label("Playback Mode:");
        defaultModeLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");
        ComboBox modeSelector = new ComboBox();
        for (PlaybackMode pm : PlaybackMode.values()) modeSelector.getItems().add(pm.label);
        modeSelector.setValue(playbackMode.label);
        modeSelector.setOnAction(e -> {
            Object val = modeSelector.getValue();
            if (val == null) return;
            String chosen = val.toString();
            for (PlaybackMode pm : PlaybackMode.values()) {
                if (pm.label.equals(chosen)) {
                    playbackMode = pm;
                    updateModeButtonStyle();
                    saveAppState();
                    break;
                }
            }
        });
        CheckBox autoSkipCheck = new CheckBox("Automatically skip video/audio files with unsupported codecs");
        autoSkipCheck.setSelected(autoSkipErrors);
        autoSkipCheck.setOnAction(e -> {
            autoSkipErrors = autoSkipCheck.isSelected();
            saveAppState();
        });
        CheckBox inlineRenameCheck = new CheckBox("Use inline Windows-style file renaming (uncheck for popup dialog)");
        inlineRenameCheck.setSelected(inlineRenameMode);
        inlineRenameCheck.setOnAction(e -> {
            inlineRenameMode = inlineRenameCheck.isSelected();
            saveAppState();
        });
        Button shortcutToggleBtn = new Button("▶  Shortcut Keys");
        shortcutToggleBtn.setStyle("-fx-font-weight: bold; -fx-font-size: 14px; -fx-background-color: transparent; -fx-padding: 4 0; -fx-cursor: hand;");
        Label shortcutHintLabel = new Label("Click any key button and press a new key to rebind:");
        shortcutHintLabel.setStyle("-fx-font-size: 12px; -fx-opacity: 0.75;");
        shortcutBindButtons.clear();
        Button btnPlayPauseKey = createShortcutBindButton("PLAY_PAUSE", () -> keyPlayPause, code -> keyPlayPause = code, shortcutHintLabel);
        Button btnQueueKey = createShortcutBindButton("TAB_QUEUE", () -> keyTabQueue, code -> keyTabQueue = code, shortcutHintLabel);
        Button btnPlaylistsKey = createShortcutBindButton("TAB_PLAYLISTS", () -> keyTabPlaylists, code -> keyTabPlaylists = code, shortcutHintLabel);
        Button btnStemsKey = createShortcutBindButton("TAB_STEMS", () -> keyTabStems, code -> keyTabStems = code, shortcutHintLabel);
        Button btnSettingsKey = createShortcutBindButton("TAB_SETTINGS", () -> keyTabSettings, code -> keyTabSettings = code, shortcutHintLabel);
        Button btnPrevKey = createShortcutBindButton("PREV_TRACK", () -> keyPrevTrack, code -> keyPrevTrack = code, shortcutHintLabel);
        Button btnNextKey = createShortcutBindButton("NEXT_TRACK", () -> keyNextTrack, code -> keyNextTrack = code, shortcutHintLabel);
        Button btnFullWindowKey = createShortcutBindButton("FULL_WINDOW", () -> keyFullWindow, code -> keyFullWindow = code, shortcutHintLabel);
        Button btnRewindKey = createShortcutBindButton("REWIND", () -> keyRewind, code -> keyRewind = code, shortcutHintLabel);
        Button btnForwardKey = createShortcutBindButton("FAST_FORWARD", () -> keyFastForward, code -> keyFastForward = code, shortcutHintLabel);
        TextField rewindSecInput = new TextField(formatCleanNumber(rewindTapSeconds));
        rewindSecInput.setPrefWidth(64);
        rewindSecInput.setPromptText("10");
        rewindSecInput.textProperty().addListener((obs, oldV, newV) -> {
            try {
                double val = Double.parseDouble(newV.trim());
                if (val > 0 && val <= 600) {
                    rewindTapSeconds = val;
                    saveAppState();
                }
            } catch (Exception ignored) {}
        });
        Label rewindUnitLbl = new Label("sec tap (Hold = scrub back)");
        rewindUnitLbl.setStyle("-fx-font-size: 12px; -fx-opacity: 0.75;");
        HBox rewindExtraBox = new HBox(8, rewindSecInput, rewindUnitLbl);
        rewindExtraBox.setAlignment(Pos.CENTER_LEFT);
        TextField forwardSecInput = new TextField(formatCleanNumber(forwardTapSeconds));
        forwardSecInput.setPrefWidth(64);
        forwardSecInput.setPromptText("5");
        forwardSecInput.textProperty().addListener((obs, oldV, newV) -> {
            try {
                double val = Double.parseDouble(newV.trim());
                if (val > 0 && val <= 600) {
                    forwardTapSeconds = val;
                    saveAppState();
                }
            } catch (Exception ignored) {}
        });
        Label forwardUnitLbl = new Label("sec tap   |   Hold speed:");
        forwardUnitLbl.setStyle("-fx-font-size: 12px; -fx-opacity: 0.75;");
        ComboBox holdSpeedBox = new ComboBox(
                FXCollections.observableArrayList(1.25, 1.5, 1.75, 2.0, 2.5, 3.0)
        );
        holdSpeedBox.setValue(forwardHoldSpeed);
        styleThemedComboBox(holdSpeedBox, true);
        holdSpeedBox.setOnAction(e -> {
            Object val = holdSpeedBox.getValue();
            if (val instanceof Number num) {
                forwardHoldSpeed = num.doubleValue();
                saveAppState();
            }
        });
        HBox forwardExtraBox = new HBox(8, forwardSecInput, forwardUnitLbl, holdSpeedBox);
        forwardExtraBox.setAlignment(Pos.CENTER_LEFT);
        Button resetShortcutsBtn = new Button("Reset Defaults");
        resetShortcutsBtn.setOnAction(e -> {
            listeningShortcutId = null;
            keyPlayPause = KeyCode.SPACE;
            keyTabQueue = KeyCode.Q;
            keyTabPlaylists = KeyCode.P;
            keyTabStems = KeyCode.S;
            keyTabSettings = KeyCode.ESCAPE;
            keyPrevTrack = KeyCode.UP;
            keyNextTrack = KeyCode.DOWN;
            keyFullWindow = KeyCode.F11;
            keyRewind = KeyCode.LEFT;
            keyFastForward = KeyCode.RIGHT;
            rewindTapSeconds = 10.0;
            forwardTapSeconds = 5.0;
            forwardHoldSpeed = 2.0;
            btnPlayPauseKey.setText(formatKeyName(keyPlayPause));
            btnQueueKey.setText(formatKeyName(keyTabQueue));
            btnPlaylistsKey.setText(formatKeyName(keyTabPlaylists));
            btnStemsKey.setText(formatKeyName(
                    keyTabStems));
            btnSettingsKey.setText(formatKeyName(keyTabSettings));
            btnPrevKey.setText(formatKeyName(keyPrevTrack));
            btnNextKey.setText(formatKeyName(keyNextTrack));
            btnFullWindowKey.setText(formatKeyName(keyFullWindow));
            btnRewindKey.setText(formatKeyName(keyRewind));
            btnForwardKey.setText(formatKeyName(keyFastForward));
            rewindSecInput.setText(formatCleanNumber(rewindTapSeconds));
            forwardSecInput.setText(formatCleanNumber(forwardTapSeconds));
            holdSpeedBox.setValue(forwardHoldSpeed);
            for (Object obj : shortcutBindButtons) {
                if (obj instanceof Button b) styleShortcutBindButton(b, false);
            }
            shortcutHintLabel.setText("Shortcuts, seek times, and hold speed reset to defaults.");
            saveAppState();
        });
        GridPane shortcutGrid = new GridPane();
        shortcutGrid.setHgap(16);
        shortcutGrid.setVgap(10);
        shortcutGrid.setPadding(new Insets(8, 0, 4, 16));
        addShortcutRow(shortcutGrid, 0, "Pause / Unpause", btnPlayPauseKey, null);
        addShortcutRow(shortcutGrid, 1, "Switch to Queue", btnQueueKey, null);
        addShortcutRow(shortcutGrid, 2, "Switch to Playlists", btnPlaylistsKey, null);
        addShortcutRow(shortcutGrid, 3, "Switch to Stems", btnStemsKey, null);
        addShortcutRow(shortcutGrid, 4, "Switch to Settings", btnSettingsKey, null);
        addShortcutRow(shortcutGrid, 5, "Previous Track (Queue)", btnPrevKey, null);
        addShortcutRow(shortcutGrid, 6, "Next Track (Queue)", btnNextKey, null);
        addShortcutRow(shortcutGrid, 7, "Full Window", btnFullWindowKey, null);
        addShortcutRow(shortcutGrid, 8, "Rewind", btnRewindKey, rewindExtraBox);
        addShortcutRow(shortcutGrid, 9, "Skip Ahead", btnForwardKey, forwardExtraBox);
        HBox shortcutFooter = new HBox(12, shortcutHintLabel, resetShortcutsBtn);
        shortcutFooter.setAlignment(Pos.CENTER_LEFT);
        shortcutFooter.setPadding(new Insets(4, 0, 0, 16));
        VBox shortcutDrawer = new VBox(8, shortcutGrid, shortcutFooter);
        shortcutDrawer.setVisible(false);
        shortcutDrawer.setManaged(false);
        shortcutToggleBtn.setOnAction(e -> {
            boolean willOpen = !shortcutDrawer.isVisible();
            listeningShortcutId = null;
            shortcutDrawer.setVisible(willOpen);
            shortcutDrawer.setManaged(willOpen);
            shortcutToggleBtn.setText((willOpen ? "▼  Shortcut Keys" : "▶  Shortcut Keys"));
            applyTheme();
        });
        VBox shortcutSection = new VBox(6, shortcutToggleBtn, shortcutDrawer);
        Button clearQueueBtn = new Button("Clear Current Play Queue");
        clearQueueBtn.setOnAction(e -> {
            if (activePlayer != null) {
                activePlayer.stop();
                activePlayer.dispose();
                activePlayer = null;
            }
            if (activeMediaView != null) activeMediaView.setMediaPlayer(null);
            isVideoUserHidden = false;
            isVideoFullWindow = false;
            updateVideoOverlayVisibility();
            activeQueue.clear();
            selectedQueueIndices.clear();
            currentIndex = -1;
            trackTitleLabel.setText("No Track Selected");
            trackSubtitleLabel.setText("Queue cleared");
            playPauseBtn.setText("▶");
            progressSlider.setValue(0);
            currentTimeLabel.setText("0:00");
            totalTimeLabel.setText("0:00");
            saveAppState();
        });
        Label aboutVersionLabel = new Label("Nores Media Player • Version " + APP_VERSION);
        aboutVersionLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold;");
        Button checkUpdatesBtn = new Button("🔄 Check for Updates");
        Label updateStatusLabel = new Label("Up to date");
        updateStatusLabel.setStyle("-fx-font-size: 12px; -fx-opacity: 0.75;");
        checkUpdatesBtn.setOnAction(e -> checkForUpdatesAsync(false, checkUpdatesBtn, updateStatusLabel));
        HBox updateRow = new HBox(12, aboutVersionLabel, checkUpdatesBtn, updateStatusLabel);
        updateRow.setAlignment(Pos.CENTER_LEFT);
        HBox folderRow = new HBox(10, folderLabel, folderPathInput, browseFolderBtn, clearFolderBtn);
        folderRow.setAlignment(Pos.CENTER_LEFT);
        HBox row1 = new HBox(15, themeLabel, themeSelector);
        row1.setAlignment(Pos.CENTER_LEFT);
        HBox row2 = new HBox(15, defaultSpeedLabel, defaultSpeedBox);
        row2.setAlignment(Pos.CENTER_LEFT);
        HBox row3 = new HBox(15, defaultModeLabel, modeSelector);
        row3.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(16,
                header,
                new Separator(),
                folderRow,
                row1,
                row2,
                row3,
                autoSkipCheck,
                inlineRenameCheck,
                new Separator(),
                shortcutSection,
                new Separator(),
                clearQueueBtn,
                new Separator(),
                updateRow
        );
        box.setPadding(new Insets(22));
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setStyle("-fx-background: transparent; -fx-background-color: transparent;");
        BorderPane.setMargin(scroll, new Insets(0, 14, 0, 14));
        return scroll;
    }
    private String formatCleanNumber(double val) {
        if (val == Math.floor(val)) return String.valueOf((int) val);
        return String.valueOf(val);
    }
    private void addShortcutRow(GridPane grid, int rowIdx, String actionName, Button keyBtn, Node extraControl) {
        Label lbl = new Label(actionName + ":");
        lbl.setStyle("-fx-font-size: 13px;");
        lbl.setMinWidth(175);
        grid.add(lbl, 0, rowIdx);
        grid.add(keyBtn, 1, rowIdx);
        if (extraControl != null) grid.add(extraControl, 2, rowIdx);
    }
    private interface KeyCodeSupplier { KeyCode get(); }
    private interface KeyCodeConsumer { void accept(KeyCode code); }
    private void styleShortcutBindButton(Button btn, boolean listening) {
        if (btn == null) return;
        if (listening) {
            btn.setStyle("-fx-background-color: " + currentTheme.accent + "; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 6; -fx-border-color: " + currentTheme.accent + "; -fx-border-width: 1.2; -fx-border-radius: 6; -fx-padding: 5 12; -fx-cursor: hand;");
        } else {
            btn.setStyle("-fx-background-color: " + currentTheme.bgControl + "; -fx-text-fill: " + currentTheme.textPrimary + "; -fx-font-weight: bold; -fx-background-radius: 6; -fx-border-color: " + currentTheme.textMuted + "; -fx-border-width: 1; -fx-border-radius: 6; -fx-padding: 5 12; -fx-cursor: hand;");
        }
    }
    private Button createShortcutBindButton(String id, KeyCodeSupplier getter, KeyCodeConsumer setter, Label statusHint) {
        Button btn = new Button(formatKeyName(getter.get()));
        btn.setMinWidth(130);
        styleShortcutBindButton(btn, false);
        shortcutBindButtons.add(btn);
        btn.setOnAction(e -> {
            if (id.equals(listeningShortcutId)) {
                listeningShortcutId = null;
                btn.setText(formatKeyName(getter.get()));
                styleShortcutBindButton(btn, false);
                statusHint.setText("Canceled rebinding.");
                return;
            }
            for (Object obj : shortcutBindButtons) {
                if (obj instanceof Button other) styleShortcutBindButton(other, false);
            }
            listeningShortcutId = id;
            btn.setText("Press any key...");
            styleShortcutBindButton(btn, true);
            statusHint.setText("Press the key you want to assign (or click again to cancel)...");
            btn.requestFocus();
        });
        btn.setOnKeyPressed(e -> {
            if (!id.equals(listeningShortcutId)) return;
            KeyCode pressed = e.getCode();
            if (pressed != null && pressed != KeyCode.UNDEFINED) {
                setter.accept(pressed);
                listeningShortcutId = null;
                btn.setText(formatKeyName(pressed));
                styleShortcutBindButton(btn, false);
                statusHint.setText("✅ Bound to: " + formatKeyName(pressed));
                saveAppState();
            }
            e.consume();
        });
        btn.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused && id.equals(listeningShortcutId)) {
                listeningShortcutId = null;
                btn.setText(formatKeyName(getter.get()));
                styleShortcutBindButton(btn, false);
            }
        });
        return btn;
    }
    private HBox buildBottomPlaybar() {
        coverBox = new StackPane();
        coverBox.setPrefSize(50, 50);
        coverBox.setMinSize(50, 50);
        artIconLabel = new Label("🎵");
        artIconLabel.setStyle("-fx-font-size: 20px;");
        coverBox.getChildren().add(artIconLabel);
        trackTitleLabel = new Label("No Track Selected");
        trackTitleLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold;");
        trackTitleLabel.setMaxWidth(210);
        trackSubtitleLabel = new Label("Open a file or folder to begin");
        trackSubtitleLabel.setStyle("-fx-font-size: 11px;");
        trackSubtitleLabel.setMaxWidth(210);
        VBox infoBox = new VBox(3, trackTitleLabel, trackSubtitleLabel);
        infoBox.setAlignment(Pos.CENTER_LEFT);
        HBox leftSection = new HBox(12, coverBox, infoBox);
        leftSection.setAlignment(Pos.CENTER_LEFT);
        leftSection.setPrefWidth(280);
        modeBtn = new Button(playbackMode.icon);
        modeBtn.setOnAction(e -> {
            ContextMenu modeMenu = new ContextMenu();
            for (PlaybackMode pm : PlaybackMode.values()) {
                String checkPrefix = (pm == playbackMode) ? "✓ " : "    ";
                MenuItem item = new MenuItem(checkPrefix + pm.icon + "  " + pm.label);
                item.setOnAction(ev -> {
                    playbackMode = pm;
                    updateModeButtonStyle();
                    saveAppState();
                });
                modeMenu.getItems().add(item);
            }
            modeMenu.show(modeBtn, Side.TOP, 0, -4);
        });
        prevBtn = new Button("⏮");
        prevBtn.setOnAction(e -> playPrevious());
        playPauseBtn = new Button("▶");
        playPauseBtn.setMinSize(38, 38);
        playPauseBtn.setMaxSize(38, 38);
        playPauseBtn.setOnAction(e -> togglePauseResume());
        nextBtn = new Button("⏭");
        nextBtn.setOnAction(e -> playNext(true));
        HBox transportRow = new HBox(18, modeBtn, prevBtn, playPauseBtn, nextBtn);
        transportRow.setAlignment(Pos.CENTER);
        currentTimeLabel = new Label("0:00");
        currentTimeLabel.setStyle("-fx-font-size: 11px;");
        totalTimeLabel = new Label("0:00");
        totalTimeLabel.setStyle("-fx-font-size: 11px;");
        progressSlider = new Slider(0, 100, 0);
        HBox.setHgrow(progressSlider, Priority.ALWAYS);
        progressSlider.setOnMousePressed(e -> isSeeking = true);
        progressSlider.setOnMouseReleased(e -> {
            if (activePlayer != null && activePlayer.getTotalDuration() != null) {
                double seekSec = (progressSlider.getValue() / 100.0) * activePlayer.getTotalDuration().toSeconds();
                activePlayer.seek(Duration.seconds(seekSec));
            }
            isSeeking = false;
        });
        HBox progressRow = new HBox(8, currentTimeLabel, progressSlider, totalTimeLabel);
        progressRow.setAlignment(Pos.CENTER);
        VBox centerSection = new VBox(6, transportRow, progressRow);
        centerSection.setAlignment(Pos.CENTER);
        HBox.setHgrow(centerSection, Priority.ALWAYS);
        speedBox = new ComboBox(
                FXCollections.observableArrayList(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)
        );
        speedBox.setValue(playbackSpeed);
        speedBox.setOnAction(e -> {
            Object val = speedBox.getValue();
            if (val instanceof Number num) {
                playbackSpeed = num.doubleValue();
                if (activePlayer != null && !isForwardHolding) activePlayer.setRate(playbackSpeed);
                saveAppState();
            }
        });
        muteBtn = new Button(currentVolume == 0 ? "🔇" : "🔊");
        volumeSlider = new Slider(0, 1, currentVolume);
        volumeSlider.setPrefWidth(90);
        volumeSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            currentVolume = newVal.doubleValue();
            if (activePlayer != null) activePlayer.setVolume(currentVolume);
            muteBtn.setText(currentVolume == 0 ? "🔇" : "🔊");
        });
        volumeSlider.setOnMouseReleased(e -> saveAppState());
        muteBtn.setOnAction(e -> {
            volumeSlider.setValue(volumeSlider.getValue() > 0 ? 0 : 0.8);
            saveAppState();
        });
        HBox rightSection = new HBox(10, speedBox, muteBtn, volumeSlider);
        rightSection.setAlignment(Pos.CENTER_RIGHT);
        rightSection.setPrefWidth(280);
        HBox bar = new HBox(15, leftSection, centerSection, rightSection);
        bar.setPadding(new Insets(12, 18, 12, 18));
        bar.setAlignment(Pos.CENTER);
        return bar;
    }
    private void applyTheme() {
        AppTheme t = currentTheme;
        rootLayout.setStyle("-fx-background-color: " + t.bgOuter + "; -fx-font-family: 'Segoe UI', sans-serif;");
        topBar.setStyle("-fx-background-color: " + t.bgOuter + ";");
        if (updateBannerBar != null) {
            updateBannerBar.setStyle("-fx-background-color: " + t.accent + ";");
        }
        bottomBar.setStyle("-fx-background-color: " + t.bgOuter + ";");
        if (brandTitleLabel != null) {
            brandTitleLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: " + t.accent + ";");
        }
        if (versionBadgeLabel != null) {
            versionBadgeLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: " + t.textMuted + "; -fx-padding: 3 0 0 0;");
        }
        String cardStyle = "-fx-background-color: " + t.bgCard + "; -fx-background-radius: 10;";
        queuePage.setStyle(cardStyle);
        playlistPage.setStyle(cardStyle);
        stemPage.setStyle(cardStyle);
        settingsPage.setStyle("-fx-background: " + t.bgCard + "; -fx-background-color: " + t.bgCard + "; -fx-background-radius: 10;");
        if (settingsPage.getContent() instanceof VBox settingsBox) {
            settingsBox.setStyle(cardStyle);
            applyTextColorRecursively(settingsBox, t.textPrimary, t.textMuted);
        }
        for (Object obj : shortcutBindButtons) {
            if (obj instanceof Button b) styleShortcutBindButton(b, false);
        }
        if (videoFloatingCard != null) {
            videoFloatingCard.setStyle("-fx-background-color: " + t.bgControl + "; -fx-background-radius: 10; -fx-border-color: " + t.accent + "; -fx-border-width: 1.5; -fx-border-radius: 10; -fx-effect: dropshadow(three-pass-box, rgba(0,0,0,0.45), 14, 0, 0, 4);");
        }
        if (videoTitleBar != null) {
            videoTitleBar.setStyle("-fx-background-color: " + t.bgControl + "; -fx-background-radius: 9 9 0 0;");
        }
        if (videoOverlayTitleLabel != null) {
            videoOverlayTitleLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " + t.textPrimary + ";");
        }
        String miniVideoBtnStyle = "-fx-background-color: transparent; -fx-text-fill: " + t.textPrimary + "; -fx-font-size: 12px; -fx-padding: 2 6; -fx-cursor: hand;";
        if (videoExpandBtn != null) videoExpandBtn.setStyle(miniVideoBtnStyle);
        if (videoHideBtn != null) videoHideBtn.setStyle(miniVideoBtnStyle);
        if (showVideoBtn != null) {
            showVideoBtn.setStyle("-fx-background-color: " + t.accent + "; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 14; -fx-padding: 5 12; -fx-cursor: hand;");
        }
        String listStyle = "-fx-background-color: " + t.bgCard + "; -fx-control-inner-background: " + t.bgCard + "; -fx-border-color: transparent;";
        queueListView.setStyle(listStyle);
        editorListView.setStyle(listStyle);
        coverBox.setStyle("-fx-background-color: " + t.bgControl + "; -fx-background-radius: 8;");
        trackTitleLabel.setStyle("-fx-text-fill: " + t.textPrimary + "; -fx-font-size: 13px; -fx-font-weight: bold;");
        trackSubtitleLabel.setStyle("-fx-text-fill: " + t.textMuted + "; -fx-font-size: 11px;");
        currentTimeLabel.setStyle("-fx-text-fill: " + t.textMuted + "; -fx-font-size: 11px;");
        totalTimeLabel.setStyle("-fx-text-fill: " + t.textMuted + "; -fx-font-size: 11px;");
        playPauseBtn.setStyle("-fx-background-color: " + t.accent + "; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-background-radius: 50; -fx-cursor: hand;");
        progressSlider.setStyle("-fx-accent: " + t.accent + "; -fx-cursor: hand;");
        volumeSlider.setStyle("-fx-accent: " + t.accent + "; -fx-cursor: hand;");
        String iconStyle = "-fx-background-color: transparent; -fx-text-fill: " + t.textPrimary + "; -fx-font-size: 16px; -fx-cursor: hand;";
        prevBtn.setStyle(iconStyle);
        nextBtn.setStyle(iconStyle);
        muteBtn.setStyle(iconStyle);
        updateModeButtonStyle();
        String actionPill = "-fx-background-color: " + t.bgControl + "; -fx-text-fill: " + t.textPrimary + "; -fx-background-radius: 18; -fx-padding: 6 14; -fx-cursor: hand;";
        openFileBtn.setStyle(actionPill);
        openFolderBtn.setStyle(actionPill);
        styleThemedComboBox(speedBox, true);
        applyTextColorRecursively(queuePage, t.textPrimary, t.textMuted);
        applyTextColorRecursively(playlistPage, t.textPrimary, t.textMuted);
        applyTextColorRecursively(stemPage, t.textPrimary, t.textMuted);
        updateStemVolumes();
        updateNavButtonStyles();
        if (queueListView != null) queueListView.refresh();
        if (editorListView != null) editorListView.refresh();
    }
    private void applyTextColorRecursively(Parent parent, String primaryColor, String mutedColor) {
        for (Node node : parent.getChildrenUnmodifiable()) {
            if (node instanceof ComboBox box) {
                boolean appendX = box.getValue() instanceof Number;
                styleThemedComboBox(box, appendX);
                continue;
            }
            if (node instanceof Button btn && btn.getText() != null && btn.getText().contains("Shortcut Keys")) {
                btn.setStyle("-fx-font-weight: bold; -fx-font-size: 14px; -fx-background-color: transparent; -fx-text-fill: " + currentTheme.accent + "; -fx-padding: 4 0; -fx-cursor: hand;");
                continue;
            }
            if (node instanceof Labeled labeled && !(node instanceof Button) && !(node instanceof ToggleButton)) {
                String currentStyle = labeled.getStyle() == null ? "" : labeled.getStyle();
                String colorToUse = currentStyle.contains("0.75") ? mutedColor : primaryColor;
                labeled.setStyle(currentStyle + "; -fx-text-fill: " + colorToUse + ";");
            } else if (node instanceof TextInputControl input) {
                input.setStyle("-fx-background-color: " + currentTheme.bgControl + "; -fx-text-fill: " + primaryColor + "; -fx-prompt-text-fill: " + mutedColor + "; -fx-background-radius: 6; -fx-padding: 6 10;");
            }
            if (node instanceof Parent childParent) {
                applyTextColorRecursively(childParent, primaryColor, mutedColor);
            }
        }
    }
    private void styleThemedComboBox(ComboBox box, boolean appendX) {
        AppTheme t = currentTheme;
        box.setStyle("-fx-background-color: " + t.bgControl + "; -fx-mark-color: " + t.textPrimary + "; -fx-background-radius: 6;");
        box.setButtonCell(new ListCell() {
            @Override
            protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : (appendX ? item + "x" : item.toString()));
                setStyle("-fx-text-fill: " + t.textPrimary + "; -fx-background-color: transparent;");
            }
        });
        box.setCellFactory(lv -> new ListCell() {
            @Override
            protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : (appendX ? item + "x" : item.toString()));
                setStyle("-fx-text-fill: " + t.textPrimary + "; -fx-background-color: " + t.bgCard + "; -fx-padding: 6 10;");
            }
        });
    }
    private void updateNavButtonStyles() {
        AppTheme t = currentTheme;
        List navs = Arrays.asList(navQueueBtn, navPlaylistsBtn, navStemsBtn, navSettingsBtn);
        for (int i = 0; i < navs.size(); i++) {
            Button btn = (Button) navs.get(i);
            if (i == activeTabIndex) {
                btn.setStyle("-fx-background-color: " + t.accent + "; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 18; -fx-padding: 6 16; -fx-cursor: hand;");
            } else {
                btn.setStyle("-fx-background-color: " + t.bgControl + "; -fx-text-fill: " + t.textPrimary + "; -fx-background-radius: 18; -fx-padding: 6 16; -fx-cursor: hand;");
            }
        }
    }
    private void updateModeButtonStyle() {
        if (modeBtn == null) return;
        String color = (playbackMode == PlaybackMode.FOLLOW_PATTERN) ? currentTheme.textPrimary : currentTheme.accent;
        modeBtn.setText(playbackMode.icon);
        modeBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + color + "; -fx-font-size: 16px; -fx-cursor: hand;");
        modeBtn.setTooltip(new Tooltip("Playback Mode: " + playbackMode.label));
    }
    private void enqueueFiles(List files) {
        boolean wasEmpty = activeQueue.isEmpty();
        activeQueue.addAll(files);
        if (wasEmpty || activePlayer == null || currentIndex < 0) {
            playTrack(0);
        } else {
            File currentFile = (File) activeQueue.get(currentIndex);
            boolean isVideo = isVideoFile(currentFile.getName());
            trackSubtitleLabel.setText((isVideo ? "Video • " : "Audio • ") + (currentIndex + 1) + " of " + activeQueue.size());
        }
    }
    private void loadAndPlayQueue(List files) {
        activeQueue.setAll(files);
        playTrack(0);
    }
    private void playTrack(int index) {
        if (index < 0 || index >= activeQueue.size()) return;
        stopRewindHold();
        stopForwardHold();
        if (activePlayer != null) {
            activePlayer.stop();
            activePlayer.dispose();
        }
        currentIndex = index;
        queueListView.getSelectionModel().select(currentIndex);
        queueListView.refresh();
        File file = (File) activeQueue.get(currentIndex);
        String name = file.getName();
        boolean isVideo = isVideoFile(name);
        artIconLabel.setText(isVideo ? "🎬" : "🎵");
        trackTitleLabel.setText(stripExtension(name));
        trackSubtitleLabel.setText((isVideo ? "Video • " : "Audio • ") + (currentIndex + 1) + " of " + activeQueue.size());
        Media media = new Media(file.toURI().toString());
        activePlayer = new MediaPlayer(media);
        activePlayer.setRate(playbackSpeed);
        activePlayer.setVolume(currentVolume);
        if (activeMediaView != null) {
            activeMediaView.setMediaPlayer(isVideo ? activePlayer : null);
        }
        updateVideoOverlayVisibility();
        activePlayer.setOnReady(() -> {
            totalTimeLabel.setText(formatDuration(activePlayer.getTotalDuration()));
            progressSlider.setValue(0);
            if (isVideo) layoutVideoFloatingCard();
        });
        activePlayer.currentTimeProperty().addListener((obs, oldTime, newTime) -> {
            if (!isSeeking && activePlayer.getTotalDuration() != null) {
                double totalSec = activePlayer.getTotalDuration().toSeconds();
                if (totalSec > 0) progressSlider.setValue((newTime.toSeconds() / totalSec) * 100.0);
                currentTimeLabel.setText(formatDuration(newTime));
            }
        });
        activePlayer.setOnEndOfMedia(() -> {
            if (playbackMode == PlaybackMode.REPEAT) {
                activePlayer.seek(Duration.ZERO);
                activePlayer.play();
            } else {
                playNext(false);
            }
        });
        activePlayer.setOnError(() -> {
            System.err.println("Media Error on " + name + ": " + activePlayer.getError());
            trackSubtitleLabel.setText("Unsupported codec in " + name);
            if (autoSkipErrors) playNext(false);
            else playPauseBtn.setText("▶");
        });
        playPauseBtn.setText("⏸");
        activePlayer.play();
    }
    private void togglePauseResume() {
        if (activePlayer == null) {
            if (!activeQueue.isEmpty()) playTrack(0);
            return;
        }
        if (activePlayer.getStatus() == MediaPlayer.Status.PLAYING) {
            activePlayer.pause();
            playPauseBtn.setText("▶");
        } else {
            activePlayer.play();
            playPauseBtn.setText("⏸");
        }
    }
    private void playNext(boolean manualClick) {
        if (activeQueue.isEmpty()) return;
        if (playbackMode == PlaybackMode.RANDOM) {
            if (activeQueue.size() == 1) {
                playTrack(0);
            } else {
                int nextIdx = currentIndex;
                while (nextIdx == currentIndex) {
                    nextIdx = randomGenerator.nextInt(activeQueue.size());
                }
                playTrack(nextIdx);
            }
            return;
        }
        if (currentIndex + 1 < activeQueue.size()) {
            playTrack(currentIndex + 1);
        } else if (manualClick) {
            playTrack(0);
        } else {
            playPauseBtn.setText("▶");
            trackSubtitleLabel.setText("Queue finished");
        }
    }
    private void playPrevious() {
        if (activeQueue.isEmpty()) return;
        if (activePlayer != null && activePlayer.getCurrentTime().toSeconds() > 3.0) {
            activePlayer.seek(Duration.ZERO);
        } else if (playbackMode == PlaybackMode.RANDOM && activeQueue.size() > 1) {
            int prevIdx = currentIndex;
            while (prevIdx == currentIndex) {
                prevIdx = randomGenerator.nextInt(activeQueue.size());
            }
            playTrack(prevIdx);
        } else if (currentIndex - 1 >= 0) {
            playTrack(currentIndex - 1);
        } else {
            playTrack(activeQueue.size() - 1);
        }
    }
    private FileChooser createMediaFileChooser() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Select Audio or Video File(s)");
        applyInitialDirectory(chooser);
        return chooser;
    }
    private DirectoryChooser createMediaDirectoryChooser(String title) {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(title);
        if (!defaultMediaDirectory.isEmpty()) {
            File dir = new File(defaultMediaDirectory);
            if (dir.exists() && dir.isDirectory()) chooser.setInitialDirectory(dir);
        }
        return chooser;
    }
    private void applyInitialDirectory(FileChooser chooser) {
        if (!defaultMediaDirectory.isEmpty()) {
            File dir = new File(defaultMediaDirectory);
            if (dir.exists() && dir.isDirectory()) chooser.setInitialDirectory(dir);
        }
    }
    private boolean isVideoFile(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".mov")
                || lower.endsWith(".avi") || lower.endsWith(".webm") || lower.endsWith(".flv")
                || lower.endsWith(".wmv") || lower.endsWith(".m4v") || lower.endsWith(".ts")
                || lower.endsWith(".mpg") || lower.endsWith(".mpeg") || lower.endsWith(".3gp");
    }
    private boolean isSupportedMedia(String name) {
        String lower = name.toLowerCase();
        return isVideoFile(lower) || lower.endsWith(".mp3") || lower.endsWith(".m4a")
                || lower.endsWith(".wav") || lower.endsWith(".aac") || lower.endsWith(".flac");
    }
    private void startRenameFile(File targetFile, boolean fromQueue) {
        if (targetFile == null || !targetFile.exists()) return;
        if (inlineRenameMode) {
            renamingTargetFile = targetFile;
            renamingInQueue = fromQueue;
            if (fromQueue && queueListView != null) queueListView.refresh();
            if (!fromQueue && editorListView != null) editorListView.refresh();
            return;
        }
        String oldFullName = targetFile.getName();
        int dotIdx = oldFullName.lastIndexOf('.');
        String oldBaseName = (dotIdx > 0) ? oldFullName.substring(0, dotIdx) : oldFullName;
        TextInputDialog dialog = new TextInputDialog(oldBaseName);
        dialog.setTitle("Rename File");
        dialog.setHeaderText("Rename '" + oldFullName + "'");
        dialog.setContentText("New name:");
        Optional<String> result = dialog.showAndWait();
        result.ifPresent(newName -> commitRenameFile(targetFile, newName));
    }
    private void commitRenameFile(File targetFile, String rawNewName) {
        renamingTargetFile = null;
        if (targetFile == null || !targetFile.exists() || rawNewName == null) {
            if (queueListView != null) queueListView.refresh();
            if (editorListView != null) editorListView.refresh();
            return;
        }
        String oldFullName = targetFile.getName();
        int dotIdx = oldFullName.lastIndexOf('.');
        String oldBaseName = (dotIdx > 0) ? oldFullName.substring(0, dotIdx) : oldFullName;
        String extension = (dotIdx > 0) ? oldFullName.substring(dotIdx) : "";
        String cleanInput = rawNewName.trim();
        if (cleanInput.isEmpty() || cleanInput.equals(oldBaseName)) {
            if (queueListView != null) queueListView.refresh();
            if (editorListView != null) editorListView.refresh();
            return;
        }
        StringBuilder sanitized = new StringBuilder();
        for (int i = 0; i < cleanInput.length(); i++) {
            char c = cleanInput.charAt(i);
            boolean isInvalid = (c == 92 || c == 47 || c == 58 || c == 42 || c == 63 || c == 34 || c == 60 || c == 62 || c == 124);
            sanitized.append(isInvalid ? '_' : c);
        }
        cleanInput = sanitized.toString();
        String newFullName = cleanInput.endsWith(extension) ? cleanInput : (cleanInput + extension);
        Path newPath = targetFile.toPath().resolveSibling(newFullName);
        if (Files.exists(newPath)) {
            if (queueListView != null) queueListView.refresh();
            if (editorListView != null) editorListView.refresh();
            Alert alert = new Alert(Alert.AlertType.WARNING, "A file named '" + newFullName + "' already exists in that folder.");
            alert.setHeaderText(null);
            alert.showAndWait();
            return;
        }
        boolean wasCurrentTrack = (currentIndex >= 0 && currentIndex < activeQueue.size()
                && activeQueue.get(currentIndex).equals(targetFile));
        boolean wasPlaying = false;
        Duration resumePosition = Duration.ZERO;
        if (wasCurrentTrack && activePlayer != null) {
            wasPlaying = (activePlayer.getStatus() == MediaPlayer.Status.PLAYING);
            resumePosition = activePlayer.getCurrentTime();
            activePlayer.stop();
            activePlayer.dispose();
            activePlayer = null;
        }
        try {
            Path movedPath = Files.move(targetFile.toPath(), newPath);
            File renamedFile = movedPath.toFile();
            for (int i = 0; i < activeQueue.size(); i++) {
                if (activeQueue.get(i).equals(targetFile)) {
                    activeQueue.set(i, renamedFile);
                }
            }
            for (Object val : savedPlaylists.values()) {
                if (val instanceof ObservableList list) {
                    for (int i = 0; i < list.size(); i++) {
                        if (list.get(i).equals(targetFile)) {
                            list.set(i, renamedFile);
                        }
                    }
                }
            }
            if (stemSourceFile != null && stemSourceFile.equals(targetFile)) {
                stemSourceFile = renamedFile;
            }
            if (queueListView != null) queueListView.refresh();
            if (editorListView != null) editorListView.refresh();
            saveAppState();
            if (wasCurrentTrack) {
                playTrack(currentIndex);
                if (activePlayer != null) {
                    final Duration targetSeek = resumePosition;
                    final boolean shouldPlay = wasPlaying;
                    activePlayer.setOnReady(() -> {
                        totalTimeLabel.setText(formatDuration(activePlayer.getTotalDuration()));
                        activePlayer.seek(targetSeek);
                        if (!shouldPlay) {
                            activePlayer.pause();
                            playPauseBtn.setText("▶");
                        }
                    });
                }
            }
        } catch (IOException ex) {
            if (queueListView != null) queueListView.refresh();
            if (editorListView != null) editorListView.refresh();
            Alert err = new Alert(Alert.AlertType.ERROR, "Could not rename file:\n" + ex.getMessage());
            err.setHeaderText(null);
            err.showAndWait();
        }
    }
    private HBox buildInlineRenameGraphic(File file, int idx, String icon) {
        String fullName = file.getName();
        int dotIdx = fullName.lastIndexOf('.');
        String baseName = (dotIdx > 0) ? fullName.substring(0, dotIdx) : fullName;
        String ext = (dotIdx > 0) ? fullName.substring(dotIdx) : "";
        Label prefixLbl = new Label((idx + 1) + ".  " + icon);
        prefixLbl.setStyle("-fx-text-fill: " + currentTheme.textPrimary + "; -fx-font-weight: bold;");
        TextField renameField = new TextField(baseName);
        renameField.setPrefWidth(360);
        renameField.setStyle("-fx-background-color: " + currentTheme.bgOuter + "; -fx-text-fill: " + currentTheme.textPrimary
                + "; -fx-border-color: " + currentTheme.accent + "; -fx-border-width: 1.5; -fx-border-radius: 4; -fx-background-radius: 4; -fx-padding: 3 8;");
        Label extLbl = new Label(ext);
        extLbl.setStyle("-fx-text-fill: " + currentTheme.textMuted + ";");
        final boolean[] finished = {false};
        Runnable submit = () -> {
            if (finished[0]) return;
            finished[0] = true;
            commitRenameFile(file, renameField.getText());
        };
        Runnable cancel = () -> {
            if (finished[0]) return;
            finished[0] = true;
            renamingTargetFile = null;
            if (queueListView != null) queueListView.refresh();
            if (editorListView != null) editorListView.refresh();
        };
        renameField.setOnAction(e -> submit.run());
        renameField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                cancel.run();
                e.consume();
            }
        });
        renameField.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (wasFocused && !isFocused) {
                submit.run();
            }
        });
        Platform.runLater(() -> {
            renameField.requestFocus();
            renameField.selectAll();
        });
        HBox box = new HBox(6, prefixLbl, renameField, extLbl);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }
    private ListCell createQueueCell() {
        return new ListCell() {
            @Override
            protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || !(item instanceof File file)) {
                    setText(null);
                    setGraphic(null);
                    setContextMenu(null);
                    setStyle("-fx-background-color: transparent;");
                } else {
                    int idx = getIndex();
                    boolean isCurrent = (idx == currentIndex);
                    String icon = isVideoFile(file.getName()) ? "🎬  " : "🎵  ";
                    if (renamingTargetFile != null && renamingTargetFile.equals(file) && renamingInQueue) {
                        setText(null);
                        setGraphic(buildInlineRenameGraphic(file, idx, icon));
                        setContextMenu(null);
                        setStyle("-fx-background-color: " + currentTheme.bgControl + "; -fx-padding: 6 8; -fx-background-radius: 6;");
                        return;
                    }
                    String labelText = (idx + 1) + ".  " + icon + file.getName();
                    if (queueDeleteMode) {
                        setText(null);
                        CheckBox cb = new CheckBox(labelText);
                        cb.setSelected(selectedQueueIndices.contains(idx));
                        cb.setStyle("-fx-text-fill: " + (isCurrent ? currentTheme.accent : currentTheme.textPrimary) + ";"
                                + (isCurrent ? " -fx-font-weight: bold;" : ""));
                        cb.setOnAction(ev -> {
                            if (cb.isSelected()) selectedQueueIndices.add(idx);
                            else selectedQueueIndices.remove(idx);
                        });
                        setGraphic(cb);
                    } else {
                        setGraphic(null);
                        setText(labelText);
                    }
                    ContextMenu menu = new ContextMenu();
                    MenuItem renameItem = new MenuItem("✏️ Rename File...");
                    renameItem.setOnAction(ev -> startRenameFile(file, true));
                    menu.getItems().add(renameItem);
                    setContextMenu(menu);
                    if (isCurrent) {
                        setStyle("-fx-background-color: " + currentTheme.bgControl + "; -fx-text-fill: " + currentTheme.accent + "; -fx-font-weight: bold; -fx-padding: 8; -fx-background-radius: 6;");
                    } else {
                        setStyle("-fx-background-color: transparent; -fx-text-fill: " + currentTheme.textPrimary + "; -fx-padding: 8;");
                    }
                }
            }
        };
    }
    private ListCell createMediaCell(boolean highlightPlaying) {
        return new ListCell() {
            @Override
            protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || !(item instanceof File file)) {
                    setText(null);
                    setGraphic(null);
                    setContextMenu(null);
                    setStyle("-fx-background-color: transparent;");
                } else {
                    String icon = isVideoFile(file.getName()) ? "🎬  " : "🎵  ";
                    if (renamingTargetFile != null && renamingTargetFile.equals(file) && !renamingInQueue) {
                        setText(null);
                        setGraphic(buildInlineRenameGraphic(file, getIndex(), icon));
                        setContextMenu(null);
                        setStyle("-fx-background-color: " + currentTheme.bgControl + "; -fx-padding: 6 8; -fx-background-radius: 6;");
                        return;
                    }
                    setGraphic(null);
                    boolean isCurrent = highlightPlaying && getIndex() == currentIndex;
                    setText((getIndex() + 1) + ".  " + icon + file.getName());
                    ContextMenu menu = new ContextMenu();
                    MenuItem renameItem = new MenuItem("✏️ Rename File...");
                    renameItem.setOnAction(ev -> startRenameFile(file, false));
                    menu.getItems().add(renameItem);
                    setContextMenu(menu);
                    if (isCurrent) {
                        setStyle("-fx-background-color: " + currentTheme.bgControl + "; -fx-text-fill: " + currentTheme.accent + "; -fx-font-weight: bold; -fx-padding: 8; -fx-background-radius: 6;");
                    } else {
                        setStyle("-fx-background-color: transparent; -fx-text-fill: " + currentTheme.textPrimary + "; -fx-padding: 8;");
                    }
                }
            }
        };
    }
    private String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return (dot > 0) ? fileName.substring(0, dot) : fileName;
    }
    private String formatDuration(Duration d) {
        if (d == null || d.isUnknown()) return "0:00";
        int totalSeconds = (int) Math.floor(d.toSeconds());
        return String.format("%d:%02d", totalSeconds / 60, totalSeconds % 60);
    }
    public static void main(String[] args) {
        launch(args);
    }
}