# nores-media-player
#official github website for Nores Media Player.

If you are a Apple/Mac Book user, when you are opening the app, your system might shows up a message saying that "Nores Media Player cannot be opened because Apple cannot check it for malicious software". Don't worry, this is not a virus, you just have to go to System Settings, and then click into Privacy & Security, scroll down and you can see a message like "Nores Media Player was blocked from use because it is not from an identified developer", or something like this. Click on open anyway, enter your Mac passwords, and click open.
# Guarantee: this is not a virus.

If you are a Windows user, when it says "Windows protected your PC", just click on the more info on the button right, and run anyway.

Here are the error codes information:

Nores Media Player — Error Code Reference & Troubleshooting Guide: 
[ERR-101] Playback Codec Error means the audio or video file uses an unsupported codec or is corrupted; fix this by converting the file to standard .mp4 (H.264/AAC) or .mp3, or enable auto-skip in Settings. 

[ERR-201] Missing Python 3 means Python 3.10+ is not installed on your PC or Mac (required once for Demucs AI stem separation); fix this by installing Python 3.10+ from python.org (making sure to check "Add Python to PATH" on Windows) and restarting Nores. 

[ERR-202] FFmpeg Download Failed means Nores could not automatically download FFmpeg in the background; fix this by checking your internet connection, temporarily allowing Nores through your firewall/antivirus, and restarting the app. 

[ERR-203] Demucs AI Install Failed means the AI stem package could not finish downloading; fix this by verifying your internet connection and disk space (note that Fast Split with FFmpeg still works offline without Demucs). 

[ERR-301] Media Decode Error means FFmpeg could not read the selected file; fix this by ensuring the file has not been moved, renamed outside the app, or corrupted. 

[ERR-302] Demucs AI Engine Error means the AI separation process stopped unexpectedly (often due to low RAM or a corrupted cache); fix this by closing heavy background apps and trying again, or using Fast Split. 

[ERR-303] Stem Conversion Error and [ERR-304] Fast Split Error mean FFmpeg failed while encoding one of the 4 stem layers; fix this by checking that your drive has free storage space and the source track plays normally. 

[ERR-305] Custom Mix Export Error.

[ERR-306] File Copy Error mean Nores could not save your exported stem files; fix this by choosing a standard unlocked folder like Desktop, Music, or Downloads. 

[ERR-401] Update Check Failed means Nores could not reach GitHub to check for updates; fix this by checking your Wi-Fi/internet connection and clicking Check for Updates in Settings again. 

[ERR-402] Update Download Failed means the new installer download was interrupted; fix this by retrying the update on a stable connection or downloading the latest installer directly from the GitHub Releases page. 

[ERR-403] Installer Launch Failed means the update downloaded to your temp folder, but Windows SmartScreen or macOS Gatekeeper blocked it; fix this by opening your temp/downloads folder and running the installer manually (click "More info → Run anyway" on Windows, or Right-click → Open on Mac). 

[ERR-501] Duplicate File Name means another file with that exact name already exists in the same folder; fix this by typing a different name. 

[ERR-502] File Rename Denied means Windows or macOS blocked renaming the file; fix this by closing any other media player or editor using that file, or moving the file out of a read-only system folder.
