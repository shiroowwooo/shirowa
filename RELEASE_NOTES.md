# Shirowa v1.5.0

## Backup/export and settings polish
- Added portable ZIP backup export and restore through Android's document picker.
- Backup includes library metadata, chapter page images, favorites, reading history, saved chapter/page progress, and reader settings.
- Restore validates the manifest and expected ZIP entries, bounds page sizes/counts, validates decoded images, writes into app-private storage, regenerates title/chapter IDs, and merges copies without replacing existing library entries.
- Completed downloaded chapters are included through their chapter records and page files. Active download task URLs, incomplete `.part` files, and queue state are not backed up.
- Added a reader-settings reset action with confirmation; it does not clear the library or progress.
- Added JVM-only backup policy tests and a stubbed SAF/service round-trip smoke test.


## Project metadata
- Bumped Android version code to 15 and version name to `1.5.0`.
- Preserved package `app.shirowa`, Room schema version 5, and existing Compose/Room/DataStore/WorkManager architecture.
- No APK, Git push, tag, or GitHub release was created.


## Verification boundary
- JVM policy tests, stubbed ZIP backup/restore round-trip and cleanup checks, migration tests, archive safety, shell syntax, manifest XML, and ZIP integrity are run in this environment.
- Android Gradle compilation, real Bitmap image validation, Room transactions, SAF integration, Compose UI, device restore behavior, and physical-device tests remain unverified because Gradle, Android SDK, and ADB are unavailable.
