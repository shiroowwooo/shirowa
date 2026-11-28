# Shirowa

Native Android manhwa reader · package `app.shirowa` · version `1.5.0`.

## Stack
- Kotlin, Jetpack Compose, Material 3
- Room for library, chapters, reading progress, and persistent download queue
- DataStore for reader preferences
- Coil for ordinary/animated page images, plus Android BitmapRegionDecoder for tall-page strips
- Junrar 8.1.2 for CBR archive extraction
- WorkManager for network-constrained background downloads and retries
- Android Storage Access Framework for user-selected local archives

## Features
- Import `.cbz` and `.cbr` archives into app-private storage.
- Add further CBZ/CBR archives as chapters under an existing library title.
- Validate archive member paths, compressed archive size, extracted page size, total extraction size, page count, image dimensions, and sampled pixel decoding. ZIP and RAR scans are capped at 20,000 entries; imports are capped at 500 image pages. ZIP size metadata is checked against bytes extracted, and RAR extraction uses a capped output stream to prevent over-writing its page/aggregate budget. Page filenames are reduced to sanitized, bounded leaf names so nested or unusual archive paths never become output paths.
- Read chapters in continuous vertical or horizontal layouts. Tall JPEG, PNG, and WebP pages in vertical mode are split into 1536-pixel source strips and region-decoded at a power-of-two sample size close to the display width, with a four-million-decoded-pixel ceiling per strip. Only strips intersecting the visible app window are decoded; their bitmaps are recycled when they leave view. Short pages, GIF pages, and animated WebP pages continue through Coil, preserving animated GIF playback. Local Coil page requests disable memory/disk caching; standard-decoder retry creates a fresh request.
- Open a chosen chapter directly from title details and navigate chapters in natural numeric order.
- Use the reader chapter picker to jump directly to any imported chapter; each entry shows its saved page and completion percentage.
- Scrub to a page with the reader progress slider, jump to the first or last page, and move to adjacent chapters from the reader footer.
- Resume from title details with a clear Continue action; chapter rows show the last-read marker and saved progress.
- Restore the last-read chapter by its stable database ID and visible page when reopening a title or switching chapters.
- Keep a timestamped reading history, sorted newest-first; each visible-page change updates the saved chapter/page and last-read time atomically.
- Show each chapter's saved page position in the title detail list, and clear matching history when its chapter is deleted.
- Persist vertical/horizontal mode, fit-to-width, keep-screen-awake, and page spacing (0–24 dp) settings in DataStore.
- Export and restore a portable ZIP backup through Android's document picker. Backups include library metadata, chapter images, saved page positions, favorites, reading history, and reader settings; restore adds copies with regenerated IDs instead of replacing existing entries.
- Reset reader settings to their defaults without touching library content or reading progress.
- Show a read-only storage summary for imported library files, downloaded chapter files, and incomplete `.part` download files; symbolic links are excluded.
- Queue user-supplied HTTPS page URLs for background downloads.
- Continue queued downloads through WorkManager after the app process is recreated.
- Show foreground notifications and per-page progress while a chapter downloads.
- Pause and resume downloads. Completed, validated page files are retained; only an interrupted `.part` file is discarded.
- Retry failed tasks from their first missing page, rather than downloading verified pages again. Resumed progress is initialized from already validated page files instead of briefly resetting to zero.
- Delete individual chapters from a title or the Downloads tab, including their app-private page files.
- Register completed downloads as normal chapters so they are available offline.

## Local archive import
1. Open **Library** and choose **Import** to create a title from a CBZ/CBR archive.
2. Open the title and choose **Add chapter** to add another archive under that title.
3. Choose **Read** beside a chapter, or use **Continue** on the title details page to resume the last-read chapter.
4. Use the chapter's delete icon to remove its Room row and its stored page directory.

Import limits: 1 GB compressed archive, 20,000 archive entries, 500 pages, 100 MB per page, 1 GB total extracted page data, and 50 million decoded pixels per page. AVIF import is enabled only on Android 12+ because platform image decoding is required. CBR support depends on Junrar; encrypted, solid, damaged, and unusual RAR variants have not been exhaustively tested. Import failures remove the incomplete chapter/title storage directory; errors caused by malformed or unsupported archives should be retried with a freshly exported archive or CBZ when possible.

## Offline chapter downloads
1. Open a title's detail page and tap **Download**.
2. Enter a chapter name.
3. Paste direct HTTPS image URLs, one per line.
4. Tap **Add to downloads**. The task appears in the Downloads tab and runs in the background when network constraints are met.
5. Use **Pause** to stop the worker while retaining validated pages. Use **Resume** to continue from the first missing or invalid page.
6. Open the completed chapter from the title's chapter list. Pages are stored in app-private storage.

Download limits: 500 pages per chapter, 100 MB per page, 1 GB per chapter. Downloaded files are removed if app data is cleared or the app is uninstalled. WorkManager retries transient network failures; validated completed pages are reused on retry. A page interrupted while it is being written is stored as `.part` and removed before the next attempt. The app does not yet support byte-range resume within one partially transferred image.

Only download material you are authorized to access. Shirowa does not bypass logins, paywalls, DRM, or other restrictions. Any future source-provider adapter must respect provider terms, access controls, and rate limits.

## Open and run
1. Install Android Studio, Android SDK 35, and JDK 17.
2. Open this folder in Android Studio and allow Gradle sync.
3. Run the `app` configuration on Android 8.0+.

A Gradle wrapper is not included. The GitHub Actions workflow uses Gradle 8.11.1 and JDK 17.

## Tall webtoon rendering
- In vertical mode, tall JPEG/PNG/WebP pages (height greater than 3072 source pixels) are laid out as 1536-pixel strips. Each visible strip is decoded with `BitmapRegionDecoder`, sampled to the available display width, and recycled after it leaves the visible window.
- Fit-to-width uses the available content width; disabling it keeps images at their natural density-scaled width when smaller than the screen.
- GIF and short pages remain on Coil. Tall formats other than JPEG/PNG/WebP show a warning before offering the full-image standard decoder, because that path can use substantially more memory.
- This is a source implementation. Actual Android decoder compatibility, visual seams, scrolling behavior, and memory use still require emulator/device verification.

## Library backup and restore
- From Settings, choose **Export backup ZIP** and select a destination with Android's document picker.
- The ZIP contains a versioned manifest, library metadata, chapter page images, page positions, favorites, history timestamps, and reader preferences. Completed downloaded chapters are included because they are stored as chapter pages.
- Active download queue tasks, their URL lists, and incomplete `.part` files are not included.
- Restore opens a ZIP, validates its manifest and image pages, creates new local title/chapter IDs, and merges copies into the library. Re-restoring the same backup creates additional copies; existing titles are not replaced.
- Backup/restore bounds: 200 titles, 5,000 chapters, 10,000 pages total, 500 pages per chapter, 100 MB per page, 1 GB total page data, and 2 MB manifest. Backups are not encrypted; save them somewhere private.
- Reader settings can be reset from Settings without changing library data.

## Source-only smoke tests
If the Kotlin compiler and runner (`kotlinc` and `kotlin`) are installed, run:


```sh
bash scripts/test-source-smoke.sh
bash scripts/test-library-backup.sh
bash scripts/test-room-source.sh
python3 scripts/tests/migration_3_4_smoke.py
python3 scripts/tests/migration_4_5_smoke.py
```

This compiles and runs JVM-only checks for archive-entry path safety/natural ordering, bounded archive import policies and stream writes, actual JDK ZIP page extraction (ordering, filtering, filename sanitization, failure cleanup, entry/page caps), download checkpoint rules, sampled image decode sizing, guarded chapter-file deletion, private-storage usage accounting, reader image cache/retry policy, tall-image tile planning, animated-WebP header detection, bounded reader-progress calculations, and backup path/count/size policy. The backup service round-trip smoke test uses stub Android SAF, repository, and image validation; it verifies ZIP page entries, restore ID remapping, progress/settings restoration, and cleanup on missing pages, but it does not execute Android image decoding or Room transactions. The reader policy test does not exercise Coil itself. These tests do not verify Junrar CBR extraction, Android image validation/decoding, WorkManager, Coil rendering/cache behavior, Android `BitmapRegionDecoder`, Compose tile visibility/recycling, SAF on-device, or live network transfers. The Room migrations 3→4 and 4→5 are separately smoke-tested with Python SQLite.

## Publish source and build an APK from Termux
Install tools:

```sh
pkg update
pkg install git gh zip unzip
termux-setup-storage
```

Authenticate with GitHub CLI once:

```sh
gh auth login
```

Only run the release command after you have built and tested this source on your device and explicitly confirmed that it works. The script pushes the source, creates or updates a Git tag/release, then dispatches `.github/workflows/android-apk.yml`; do not run it before that confirmation.

```sh
bash scripts/termux-release.sh v1.5.0
```

GitHub Actions checks out the exact tag, builds `:app:assembleDebug`, verifies the APK exists, and uploads `Shirowa-v1.5.0-debug.apk` to that release.

The APK produced by this workflow is debug-signed and intended for testing/installing. A production-signed release requires a user-managed signing key and secure CI secrets; do not commit keystores, passwords, or `local.properties`.

## v1.4.0 offline storage lifecycle

The download worker prunes abandoned temporary response files (`.part`) older than 24 hours before starting/resuming a download. Cleanup is restricted to the app-private `downloads/` directory, skips symlinks, and never removes completed page files. This is a conservative recovery pass, not a general storage cleanup or cache eviction policy.

## Verification status for v1.5.0 source changes
- Archive-entry path safety and natural ordering JVM smoke test: compiled and run.
- Archive-import policy JVM smoke test: compiled and run; checks CBZ/CBR extension filtering, image extension/AVIF gating, safe output leaf names, UTF-8 filename bounds, entry/page caps, ZIP/RAR size metadata, aggregate budget, actual-vs-declared size checks, bounded copying, and capped RAR output streams.
- Download checkpoint/reuse and byte-limit JVM smoke test: compiled and run.
- Image decode sample-size policy JVM smoke test: compiled and run.
- Chapter storage deletion guard JVM smoke test: compiled and run.
- Storage usage scanner JVM smoke test: compiled and run; counts library/download bytes and excludes symbolic links.
- Reader image request policy JVM smoke test: compiled and run; verifies local-page cache policy and retry-key uniqueness, but not Coil runtime behavior.
- Tall-image tile plan JVM smoke test: compiled and run; verifies contiguous source regions, last-tile boundaries, pixel/tile safety limits, power-of-two sample sizing, and display aspect calculations. This does not execute Android BitmapRegionDecoder or Compose visibility/recycling behavior.
- Reader progress JVM smoke test: compiled and run; verifies empty chapters, one-based labels, percentages, and clamping of invalid stored page indices. It does not execute Compose controls or Room persistence.
- Backup policy JVM smoke test: passed; validates ZIP entry names, storage-root/symlink safety, manifest/count bounds, and bounded copying.
- Backup service round-trip smoke test: passed with stub SAF, repository, and image validator; verifies ZIP manifest/pages, restore IDs, progress mapping, reader settings, and partial-restore cleanup. This is not a real Android image decoder/Room/SAF test.
- ReaderPreferences source compiled and settings apply/reset were exercised against a DataStore stub.
- Room DAO/entity/repository source compiled against Room test stubs; Room runtime/transactions were not exercised.
- Room migration 3→4 and 4→5 SQLite smoke tests: passed; migration 4→5 preserves both ID-backed and legacy chapter-name history.
- Shell scripts: syntax checked with `bash -n`.
- Android manifest XML and project ZIP: checked before delivery.
- Full Android Gradle build, actual CBZ/CBR archive extraction and image decoding, Room migration on device, actual Android BitmapRegionDecoder page decoding, animated GIF playback, Coil cache behavior, Compose tile visibility/recycling, reader error/retry UI, WorkManager pause/resume, notifications, live network downloads, and physical-device tests: not run in this environment because no Gradle executable, Android SDK, or ADB is installed.

## Source verification (v1.6.3)

See [SOURCE_VERIFICATION.md](SOURCE_VERIFICATION.md) for the evidence-based source audit workflow. Source status is promoted only after successful in-app endpoint, search, details, chapter, page, image-fetch, and native-reader checks. Generic HTML adapters remain unverified until individually validated.

## In-app chapter reading

Chapters are now opened directly inside Shirowa's native reader. There is no WebView and no external-browser path:

- Registered adapters (MangaDex, the Asura Scans public JSON API, and the shared HTML template) extract page image URLs natively, then download them with per-page referers and browser-like headers into the built-in image reader.
- A chapter is tappable only when its source has both chapter-list and chapter-page capability and resolves to an HTTPS URL on the configured source host. Otherwise Shirowa shows a clear "no native adapter" message.
- Curated/catalog-only cards open native title details, not a browser. Unverified HTML adapters can be tried on demand but are never auto-promoted without a complete verified session.
- Source avatars use each site's own favicon and manhwa covers use source-aware headers with retry candidates and letter placeholders. Cover images are cached in memory and on disk by Coil.

## Workspace Memory (standalone developer tooling)

Shirowa is an Android manga reader; it has no AI agent loop or tool-calling runtime. The Workspace Memory system below is therefore a **standalone local-first tool** that gives MCP-capable external clients (Claude Desktop, Cursor, IDE agents) a shared project brain. It does not modify the Android app, its dependencies, or its version code, and it does not inject prompts into an in-app agent (none exists).

### Storage format

Memory lives in a project-configured directory (default `.ai-memory/`) as structured Markdown with YAML frontmatter, so it is readable and editable by hand:

- `MEMORY.md` — durable architecture notes, conventions, and user preferences.
- `SESSION_LOG.md` — compressed session summaries.
- `DECISIONS.md` — tracked technical choices, bug fixes, and timestamps.
- `CODEBASE_MAP.md` — generated file tree, key symbols, entry points, and recent git diffs.
- `config.json` — optional bounded settings.

Each entry has a stable `id`, `kind`, tags, created/updated timestamps, and a content fingerprint used for deduplication. Writes are atomic (temp file + `os.replace`). The directory is excluded from Git by default.

### Setup

Requirements: Python 3.10+ (standard library only — no pip packages, no model download, no network calls).

```sh
python3 -m tools.workspace_memory init
```

### Architecture

- `tools/workspace_memory/store.py` — `memory_read`, `memory_write`, `memory_update`, `memory_search`, `memory_forget` over Markdown files.
- `tools/workspace_memory/retrieval.py` — hybrid retrieval: BM25-style keyword scoring plus a deterministic local hashed embedding (word features + character trigrams). An `EmbeddingProvider` protocol lets you plug in a real embedding backend later.
- `tools/workspace_memory/context.py` — budget-aware context block assembly (never exceeds `context_budget_chars`).
- `tools/workspace_memory/reflection.py` — post-task reflection that extracts explicitly marked facts, preferences, conventions, decisions, bug fixes, and session summaries, skipping duplicates.
- `tools/workspace_memory/codebase_map.py` — bounded repo map with auto-refresh (`map_max_age_seconds`).
- `tools/workspace_memory/suggestions.py` — 2–3 deterministic, actionable follow-ups based on the task, mapped files, and recorded decisions.
- `tools/workspace_memory/mcp.py` — MCP stdio bridge using line-delimited JSON-RPC 2.0 (`initialize`, `tools/list`, `tools/call`, `ping`).

The semantic component is an **approximation**, not a neural embedding: it is private, reproducible, and offline. No context is automatically injected anywhere; an external agent calls `memory_search` / `context` or reads `.ai-memory/MEMORY.md` itself.

### Configuration

Default `.ai-memory/config.json` values (all optional and bounded):

```json
{
  "context_budget_chars": 2200,
  "top_k": 5,
  "embedding_dim": 96,
  "max_entry_chars": 700,
  "map_max_files": 700,
  "map_max_age_seconds": 3600
}
```

Override the directory with `--dir` or `AI_MEMORY_DIR`. `AI_MEMORY_DIR` wins over the default; explicit `--dir` wins over both.

### Usage examples

```sh
python3 -m tools.workspace_memory write \
  --kind decision \
  --title "Room owns local library state" \
  --body "Library, chapters, progress, and downloads stay in Room; app-private files hold page images." \
  --tags android,room

python3 -m tools.workspace_memory read --file MEMORY
python3 -m tools.workspace_memory search "how is reading progress stored"
python3 -m tools.workspace_memory context "archive import limits" --max-chars 1200
python3 -m tools.workspace_memory update --id mem-xxxxxxxxxx --body "Updated decision text."
python3 -m tools.workspace_memory forget --id mem-xxxxxxxxxx

printf '%s\n' \
  '[fact] Tall webtoon pages are split into 1536-pixel strips' \
  '[preference] Keep downloads in app-private storage' \
  '[bug-fix] Fixed retry resetting progress to zero' \
  | python3 -m tools.workspace_memory reflect --input - --session "Reviewed archive limits and reader progress."

python3 -m tools.workspace_memory map --refresh
python3 -m tools.workspace_memory suggest "Fix a crash in ArchiveImporter parsing"
```

`reflect` also accepts label prefixes such as `Remember:`, `Prefer:`, `Decision:`, `Fixed:`, and `Convention:` on plain lines.

### MCP client setup

Claude Desktop / Cursor stdio configuration (use absolute paths):

```json
{
  "mcpServers": {
    "shirowa-memory": {
      "command": "/absolute/path/to/shirowa/scripts/workspace-memory-mcp.sh",
      "env": { "AI_MEMORY_DIR": "/absolute/path/to/shirowa/.ai-memory" }
    }
  }
}
```

The server exposes `memory_read`, `memory_write`, `memory_update`, `memory_search`, `memory_forget`, `codebase_map`, and `suggest_next_steps`. To test it manually:

```sh
printf '%s\n' \
  '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05"}}' \
  '{"jsonrpc":"2.0","id":2,"method":"tools/list"}' \
  | python3 -m tools.workspace_memory serve
```

### Tests

```sh
bash scripts/test-workspace-memory.sh
```

This runs a Python syntax check plus 18 unit/integration smoke tests covering persistence across store instances, atomic rewrites, exact/near-duplicate deduplication, reflection extraction, hybrid retrieval ranking and fuzzy matching, context budgets, codebase map generation/refresh staleness, proactive suggestions, CLI round trips, and the MCP stdio handshake/tool calls. It does not exercise Android, Gradle, or on-device behavior.

This repository has no `LICENSE` file; the tool follows the repository's existing source-only distribution posture and adds no new dependency or license claim.
