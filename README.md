# spotyme — Android music player

Features:
- Local audio library in the WebView interface.
- Android media notification and lock-screen transport controls.
- Optional floating mini-player (requires Android "Display over other apps" permission).
- Synchronized lyrics from timestamped .lrc files.
- Custom spotyme launcher icon.

## Build
Pushes to main build a debug APK with GitHub Actions. Open the Actions tab, select the latest successful "Build spotyme APK" run, then download the `spotyme-debug-apk` artifact.

Requirements: JDK 17, Android SDK Platform 35, Gradle 8.9.
