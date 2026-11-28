# Shirowa source registry capability profiles (updated patch)

## Registry model

Each `SourceEntry` has an explicit `SourceImplementationStatus`, a set of independent `SourceCapability` flags, and a `readingVerified` gate. The UI no longer infers functionality from `SourceMode` alone.

- `DEDICATED_API`: a source-specific API adapter is present.
- `TESTED_NATIVE_PARSER`: reserved for parsers with source-specific test evidence.
- `PARSER_UNVERIFIED`: a generic parser implementation exists, but this site has not been individually validated.
- `CATALOG_ONLY`: metadata/catalog classification; no chapter reader.
- `UNAVAILABLE`: no active native integration.

Capabilities are independent: `CATALOG` does not imply `SEARCH`, `CHAPTER_LIST` does not imply page extraction, and page extraction does not imply reading is enabled. Chapter reading and unified chapter search require `readingVerified` plus the corresponding capability flags.

## Current directory classification

- MangaDex and Asura Scans are dedicated API adapters. Both reader capabilities remain gated until each source's chapter/page flow is verified on-device.
- MyAnimeList Manga, Kitsu, AniList Manga, MangaUpdates, Anime-Planet, and Novel Updates are classified as catalog/metadata-only entries. This patch does not claim a native chapter reader or a working catalog API for these entries.
- Community and scanlation entries using the shared Madara/Themesia-style HTML provider are marked `PARSER_UNVERIFIED`. They can be tried for catalog search and on-demand native page extraction where a provider is registered. Chapter pages are downloaded and rendered by Shirowa's native reader; they cannot participate in unified chapter search until individually verified and promoted.
- Official publisher/platform entries remain unavailable until a documented, permitted integration is implemented.
- Custom HTTPS sources use the same unverified parser status and are not reading-enabled by default.

## UI and failure handling

The Sources UI shows a status label and capability summary per entry, with filters for reading, catalog-only, experimental, and API classifications. Search toggles are only shown when a native search provider is actually registered. Chapter selection routes to native extraction only when the adapter is safe/available; otherwise the chapter URL is opened in the embedded source reader. Native page URLs must be HTTPS and the downloader must return at least one local file before the existing reader is opened. If that path fails, the chapter falls back to the embedded reader with a visible explanation.

HTTP errors, empty responses, missing chapters/pages, invalid IDs, and failed downloads are surfaced as UI messages rather than creating an empty reader chapter. The existing Room-backed Library and built-in reader route are retained.

## Verification limits

This patch was edited from the uploaded v1.6.1 patch archive, which is a partial overlay rather than a complete Android project. Static consistency checks can be performed here, but an Android Gradle build and device/runtime source tests must be run in the user's complete Termux project. No source is labeled `TESTED_NATIVE_PARSER` without evidence. MangaDex and Asura Scans are not marked reading-verified until the user confirms each live chapter/page flow on-device.

## Applying this overlay

Back up the project first, then extract this ZIP into the Shirowa project root and allow the listed files to overwrite their matching paths. This archive is a source overlay, not a complete Android project. After applying it, run `gradle :app:assembleDebug` in the complete project, then run `python3 scripts/tests/source_registry_profile_smoke.py`. Do not publish a release until the Android build and device checks pass.
