# Building Spotyme 2.0

Spotyme 2.0 is a native Android application using AndroidX Media3.

## Requirements
- JDK 17
- Android SDK Platform 36
- Android Build Tools 36.0.0

## Build
```bash
./gradlew --no-daemon clean assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

For Play distribution builds:
```bash
./gradlew --no-daemon assembleRelease bundleRelease
```

Online discovery uses the iTunes Search API for catalog metadata and short previews. Lyrics lookup uses LRCLIB. Online previews are not saved into the device library. The app does not download full copyrighted tracks.
