# Shirowa

Native Android manhwa reader · package `app.shirowa` · version `0.3.0`.

## Stack
- Kotlin, Jetpack Compose, Material 3
- Room for library, imported chapters, and per-chapter reading position
- DataStore for reader preferences
- Coil for rendering extracted page images
- Junrar 8.1.2 for CBR archive extraction
- Android Storage Access Framework for user-selected local archives

## Features
- Import `.cbz` and `.cbr` archives into app-private storage.
- Extract image pages with archive path validation and page/size limits.
- Read chapters in continuous vertical or horizontal layouts.
- Save the visible page index and last-read chapter in Room.
- Persist vertical/horizontal mode, fit-to-width, and keep-screen-awake settings in DataStore.
- Download a chapter for offline reading from user-supplied direct HTTPS image URLs.
- Downloaded chapters are saved in app-private storage and registered in the same chapter database used by the reader.
- Sequential downloads report progress, support cancellation, and remove partial files after failure/cancellation.

## Offline chapter downloads
1. Open a title's detail page.
2. Tap **Download**.
3. Enter a chapter name.
4. Paste one direct image URL per line. URLs must use HTTPS and return image content.
5. Tap **Download pages** and wait for completion. The chapter then appears in the title's chapter list and can be read without a network connection.

Limits: 500 pages per chapter, 100 MB per page. Downloads are stored in Shirowa's private app storage. They are removed if the app is uninstalled or its app data is cleared. This version does not yet have a persistent background download queue or pause/resume after process death.

Only download material you are authorized to access. Source-provider adapters must respect provider terms, access controls, and rate limits. Shirowa does not bypass logins, paywalls, DRM, or other restrictions.

## Open and run
1. Install Android Studio, Android SDK 35, and JDK 17.
2. Open this folder in Android Studio and allow Gradle sync.
3. Run the `app` configuration on Android 8.0+.

A Gradle wrapper is not included in this source archive. Android Studio can be used to sync/build with a configured Gradle distribution. Junrar is resolved from Maven Central.

## Publish from Termux
Install Termux packages:

```sh
pkg update
pkg install git gh zip
```

Copy/extract this project into Termux storage, `cd` into the `shirowa` folder, then run:

```sh
bash scripts/termux-publish.sh
```

The script authenticates with GitHub CLI, asks for `OWNER/REPO` and public/private visibility, commits and pushes the source, tags `v0.3.0`, creates a GitHub Release, and uploads a source ZIP. It uploads `app/build/outputs/apk/release/app-release.apk` only if you have already built that file. It does not create or claim an APK otherwise.

To make a release APK, open the project in Android Studio, configure a proper release signing key in your local build configuration, build the `release` variant, and then rerun the script. Never commit signing keys, passwords, or `local.properties`.

## Verification status
- Source files and release script: generated in this workspace.
- Shell script syntax and source ZIP integrity: checked before delivery.
- Android/Gradle build and physical-device tests: not run; this environment has no Gradle executable or Android SDK.

## Remaining work
- Add a persistent WorkManager download queue with retry, pause/resume, and notifications.
- Connect authorized source-provider adapters to chapter discovery and downloading.
- Add download storage management (delete/retry) and backup/restore.
- Verify CBR extraction and downloads on Android devices.
