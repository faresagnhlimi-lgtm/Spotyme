# Spotyme — Android music player

Spotyme is an Android local-music player with an HTML/CSS/JavaScript interface hosted in an Android WebView and a native Android media-session service.

## Features in this branch

- Local audio library discovery through Android MediaStore.
- Import audio files using the Android document picker.
- Playback UI with seek, shuffle, repeat, playback speed, and favorites.
- User-created playlists and recently played state stored locally.
- Optional movable floating mini-player (requires the user to grant Android's display-over-other-apps permission).
- Android playback notification and lock-screen transport controls.
- Timestamped LRC lyrics support and online lyrics lookup.
- Online song search and short preview playback through the Apple iTunes Search API.
- Neon-green/dark Spotyme visual identity.

## Build requirements

- JDK 17
- Gradle 8.11.1
- Android SDK Platform 36 and Build Tools 36.0.0
- Android Gradle Plugin 8.9.1

The GitHub Actions workflow builds an installable **debug APK**, an unsigned release APK, and an Android App Bundle (`.aab`). If the upload-key secrets are configured, the release APK and bundle are signed. Without those secrets, release outputs remain unsigned and are not ready for store upload.

## Get the test APK

1. Open the repository's **Actions** tab.
2. Open the latest successful **Spotyme Android CI** run.
3. Download the artifact named `spotyme-android-<commit>`.
4. Install `app-debug.apk` on an Android test device. This is a debug/test build, not the public store release.

## Release signing (owner-managed)

Configure these GitHub Actions repository secrets only after creating and securely backing up an upload keystore:

- `ANDROID_KEYSTORE_BASE64` — base64-encoded keystore file.
- `SPOTYME_KEY_ALIAS` — key alias.
- `SPOTYME_KEYSTORE_PASSWORD` — keystore password.
- `SPOTYME_KEY_PASSWORD` — key password.

Never commit the keystore, passwords, or signing credentials to the repository. Keep a secure offline backup: losing the upload key can complicate future updates.

## Privacy and network use

The app reads local audio metadata after permission is granted. It also uses the internet for online song search/preview results (Apple iTunes Search API) and lyrics lookup (LRCLIB). Search terms and track title/artist queries are sent to those providers; their own privacy terms apply. Favorites, playlists, and last-played state are stored locally. The optional floating player requires a separate Android overlay permission and is not enabled automatically.

Publish the reviewed privacy policy at a public URL and replace its support-contact placeholder before a store submission.

## Important release note

A successful CI build is not equivalent to a commercial launch. Test the signed release on real devices (including background playback, notification controls, overlay permission, audio focus, Bluetooth/headset buttons, file access, and Android 16 edge-to-edge behavior) before publishing. This app currently routes audio playback through WebView while the native service exposes media-session controls; a future fully native ExoPlayer playback engine would improve resilience if Android reclaims the WebView activity.
