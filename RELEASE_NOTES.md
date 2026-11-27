# Shirowa v1.6.3

## Native source verification and guarded reading
- Added persisted per-source verification stages for endpoint, search, details, chapter list, page extraction, image download, and native-reader handoff.
- Sources are promoted only after every stage passes through real in-app use; failures remain visible with a last-checked timestamp and latest note.
- Added guarded experimental reading only for adapters that enforce a safe-content filter. MangaDex searches explicitly request the `safe` content rating; generic HTML sources remain catalog/search-only until a safe filter and source-specific reader behavior can be confirmed.
- Added MangaDex title-details parsing and bounded chapter-feed pagination, plus stricter page URL validation.
- Expanded generic HTML card, chapter, lazy-image and `srcset` selector fallbacks without claiming individual host compatibility.
- Updated the Asura Scans directory URL to its current public domain; it remains unverified until its redesigned site is tested in-app.
- Preserved existing library persistence and native reader handoff. Removed unsupported promotion based only on parser presence.
- Added source verification policy smoke tests and `SOURCE_VERIFICATION.md`.

## Verification boundary
- JVM source-capability and verification-policy smoke tests pass.
- Full Android Gradle compilation and on-device source/page-image testing have not been run in this environment. No source is pre-marked as end-to-end verified.

---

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

## Shirowa v1.6.4 (versionCode 19)
- Improved generic native HTML chapter extraction with additional selectors, data-attribute fallbacks, URL normalization, and safe host checks.
- Improved lazy-loaded page image extraction, srcset support, and script-embedded image URL fallback.
- Added bounded HTTP retry handling for rate limits and transient server errors, plus stronger headers and referer propagation.
- Added a clear empty-chapter state and isolated details/chapter loading failures.
- Added JVM source parsing smoke tests.
- Source verification remains evidence-based; no untested source is promoted automatically.
