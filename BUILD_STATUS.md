# v1.5.0 verification record

## Source and environment
- Base: actual `shirowa-android-v1.4.0.zip` found in `/mnt/data/work` and ZIP listing/integrity checked before extraction.
- Working copy: `/mnt/data/work/shirowa-v140-inspect`; this run did not access the user's Termux checkout, Android device, GitHub repository, or connected accounts.
- Environment: OpenJDK 21.0.12.1 and Kotlin compiler/runtime available; Gradle, Android SDK, and ADB unavailable.
- Package remains `app.shirowa`; Room schema remains version 5.


## v1.5.0 implementation
- Added portable page-inclusive library ZIP backup and restore through Android SAF `CreateDocument`/`OpenDocument` launchers.
- Backup manifest preserves library title metadata, chapter metadata, page order, saved page index, favorites, reading-history timestamps, cover URLs, and reader settings. All chapter pages are streamed into ZIP entries; active download URL queues and `.part` files are omitted.
- Restore requires the manifest as the first entry, validates the version/count/size bounds and exact expected page-entry names, rejects duplicate/unexpected/missing entries, and streams pages into newly generated app-private title/chapter folders.
- Restore regenerates IDs, maps reading-progress chapter IDs to restored chapters, validates decoded image pages, and merges entries without replacing existing IDs. Completed downloaded chapters are restored as normal library chapters; the WorkManager queue is not restored.
- Added bounds: 200 titles, 5,000 chapters, 10,000 pages total, 500 pages/chapter, 100 MB/page, 1 GB page data, and 2 MB manifest.
- Failed restore before the Room commit cleans newly created directories. Settings application is reported separately if DataStore fails after the database commit.
- Added reader-settings reset with confirmation. Defaults restore vertical reading, fit-width, keep-awake, and zero page spacing without clearing library/progress.
- Added backup policy tests, a stubbed SAF/service round-trip with restore-failure cleanup, DataStore settings apply/reset checks, and Room DAO/entity/repository source compilation against test stubs.
- Bumped versionCode to 15/versionName 1.5.0 and updated documentation, scripts, workflow defaults, and release notes.


## Commands and results
- `bash scripts/test-source-smoke.sh`: passed. Existing source suites: ArchiveEntrySafety 11, ArchiveImportPolicy 43, ZIP extractor 15, DownloadCheckpoint 10, ImageDecodePolicy 11, ChapterFileStore 9, StorageUsage 11, DownloadStorageLifecycle 7, LibraryBackupPolicy 25, ReaderImagePolicy 6, TallImageTilePlan 19, WebpAnimationPolicy 6, ReaderProgress 10 (**183 checks**); backup-service round-trip/recovery/settings test (**25 checks**) passed; Room DAO/entity/repository source compile against stubs passed.
- `bash scripts/test-library-backup.sh`: passed independently — 25 round-trip, failure-recovery, and settings checks; stub image validation.
- `bash scripts/test-room-source.sh`: passed — DAO/entity/repository source compile against Room stubs; no Room runtime.
- `python3 scripts/tests/migration_3_4_smoke.py`: passed.
- `python3 scripts/tests/migration_4_5_smoke.py`: passed — 7 checks.
- `bash scripts/test-archive-safety.sh`: passed — 11 checks.
- Shell syntax (`bash -n scripts/*.sh`): passed.
- Android manifest XML parse: passed.
- Source ZIP integrity (`unzip -t`): passed.
- `gradle :app:assembleDebug --no-daemon`: unavailable; Gradle not installed (exit 127).


## Not verified
- Android Gradle compilation, Compose UI, real SAF document pickers, Android Bitmap decoding/image validation, actual Room transactions, DataStore on Android, or device backup/restore behavior.
- Backup export/restore on large real libraries, Android storage-space failures, and cross-version/AVIF restore compatibility.
- Existing CBZ/CBR import, webtoon tiling, download/WorkManager, Coil, and network behavior on a physical device.
- No APK, Git push, tag, or GitHub release created.
