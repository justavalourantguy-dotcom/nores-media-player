package com.nores;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ErrorCodes {

    public static final String ERR_101 = "ERR-101"; // Unsupported media codec or corrupted file
    public static final String ERR_201 = "ERR-201"; // Python 3.10+ not found on PC/Mac
    public static final String ERR_202 = "ERR-202"; // FFmpeg auto-download failed
    public static final String ERR_203 = "ERR-203"; // Demucs AI engine install failed
    public static final String ERR_301 = "ERR-301"; // FFmpeg could not decode input media
    public static final String ERR_302 = "ERR-302"; // Demucs AI separation process failed
    public static final String ERR_303 = "ERR-303"; // FFmpeg WAV-to-MP3 stem conversion failed
    public static final String ERR_304 = "ERR-304"; // FFmpeg Fast Split layer generation failed
    public static final String ERR_305 = "ERR-305"; // Custom stem mix WAV rendering failed
    public static final String ERR_306 = "ERR-306"; // Exporting stem files to folder failed
    public static final String ERR_401 = "ERR-401"; // Update check failed (offline or HTTP error)
    public static final String ERR_402 = "ERR-402"; // Update installer download failed
    public static final String ERR_403 = "ERR-403"; // Failed to launch downloaded update installer
    public static final String ERR_501 = "ERR-501"; // Duplicate filename already exists in folder
    public static final String ERR_502 = "ERR-502"; // OS denied file rename (locked or permission error)

    private static final Map<String, String> DESCRIPTIONS = new LinkedHashMap<>();

    static {
        DESCRIPTIONS.put(ERR_101, "Playback Codec Error — The audio/video file uses an unsupported codec or is corrupted.");
        DESCRIPTIONS.put(ERR_201, "Missing Python 3 — Python 3.10+ is not installed on this device (required once for Demucs AI stems).");
        DESCRIPTIONS.put(ERR_202, "FFmpeg Download Failed — Could not download FFmpeg automatically (check internet or firewall).");
        DESCRIPTIONS.put(ERR_203, "Demucs AI Install Failed — Could not install Demucs AI (check internet connection; Fast Split still works).");
        DESCRIPTIONS.put(ERR_301, "Media Decode Error — FFmpeg could not read or decode the selected track.");
        DESCRIPTIONS.put(ERR_302, "Demucs AI Engine Error — The AI stem separation process stopped unexpectedly.");
        DESCRIPTIONS.put(ERR_303, "Stem Conversion Error — FFmpeg failed converting separated WAV stems to MP3.");
        DESCRIPTIONS.put(ERR_304, "Fast Split Error — FFmpeg failed while generating one of the 4 acoustic layers.");
        DESCRIPTIONS.put(ERR_305, "Mix Export Error — FFmpeg failed while rendering your custom .wav mix.");
        DESCRIPTIONS.put(ERR_306, "File Copy Error — Could not save the 4 stem files to the chosen folder.");
        DESCRIPTIONS.put(ERR_401, "Update Check Failed — Could not reach GitHub to check for updates (offline or HTTP error).");
        DESCRIPTIONS.put(ERR_402, "Update Download Failed — Could not download the new installer file.");
        DESCRIPTIONS.put(ERR_403, "Installer Launch Failed — Downloaded the update, but Windows/macOS blocked or failed to open it.");
        DESCRIPTIONS.put(ERR_501, "Duplicate File Name — Another file with that exact name already exists in the same folder.");
        DESCRIPTIONS.put(ERR_502, "File Rename Denied — The file is currently locked by another app or lacks folder permissions.");
    }

    private ErrorCodes() {}

    public static String format(String code, String detail) {
        return "[" + code + "] " + detail;
    }

    public static String buildReferenceGuide() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : DESCRIPTIONS.entrySet()) {
            sb.append("• [").append(entry.getKey()).append("]  ")
                    .append(entry.getValue()).append("\n\n");
        }
        return sb.toString().trim();
    }
}
