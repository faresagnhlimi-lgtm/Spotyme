# spotyme — Android project

A lightweight Android WebView music player based on the supplied spotyme UI.

## Build
This project includes a GitHub Actions workflow at `.github/workflows/build-apk.yml`.
After the project is pushed to a GitHub repository, the workflow builds `app-debug.apk`
and uploads it as an Actions artifact. It can also be started manually from the Actions tab.

Local build requirements:
- JDK 17
- Android SDK Platform 35
- Gradle 8.9

Command: `gradle assembleDebug`

The APK output is `app/build/outputs/apk/debug/app-debug.apk`.
