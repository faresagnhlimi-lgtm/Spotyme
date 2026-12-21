# Spotyme Privacy Policy

**Draft for review — publish at a public URL and replace the support-contact placeholder before release.**

Last updated: 21 December 2026

## Overview

Spotyme is an Android music player. It does not require an account and this build does not include advertising or an analytics SDK. Some optional features use third-party online services.

## Information accessed on your device

With your permission, Spotyme reads audio files and metadata exposed by Android MediaStore, including track title, artist, duration, and content URI, so it can display and play your local music. If you choose files through the Android document picker, the app reads the files you select.

## Information stored locally

Favorites, playlist membership, playback preferences, and last-played information are stored in the app's local storage. Imported audio selected through the file picker may be stored in the app's local browser database so it remains available in the library. This build disables Android automatic app-data backup.

## Third-party online services

If you use online song search, Spotyme sends the search text to the Apple iTunes Search API and may display short preview clips returned by that service. If you request online lyrics, Spotyme sends the track title and artist query to LRCLIB. These providers may process request metadata such as IP address under their own privacy policies. Spotyme does not operate those services and does not control their data practices.

Local playback and local library browsing do not require these online search features. Network access is used for the optional online catalog/lyrics features.

## Permissions

- **Audio access:** needed to discover and play music stored on your device.
- **Notifications:** requested on supported Android versions to show playback controls.
- **Display over other apps:** optional; requested only when you enable the floating mini-player.
- **Foreground media playback:** supports persistent playback notification and media controls.
- **Internet:** used for optional online song search, previews, and lyrics lookup.

You can deny optional permissions. Without audio access, device-library scanning is unavailable. Without overlay access, the floating player cannot appear over other apps. Without internet, local music remains available but online lookup features do not.

## Data sharing and deletion

Spotyme does not send your local favorites or playlist database to a Spotyme server in this build. Search terms and track title/artist queries are sent to the third-party services described above when you use those features. You can clear the app's storage in Android settings or uninstall the app to remove locally stored app data. Data already received by third-party providers is subject to their policies.

## Children

Spotyme is a general-purpose music player and does not knowingly collect account information from children. There is no account-registration feature in this build.

## Contact

Replace this placeholder with the publisher's support email or contact page before publication.

## Changes

This policy must be updated if the app adds accounts, analytics, advertising, cloud sync, crash reporting, or other data collection. This draft is informational and should be reviewed against the final build and applicable laws before publication.
