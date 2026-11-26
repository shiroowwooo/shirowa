# Shirowa native source integration (v1.6.1 patch)

## What changed

- Removed the directory's external-browser launch path. Source selection and search stay in Compose screens.
- Added normalized `MangaItem`, `ChapterItem`, and `PageItem` models and a `SourceProvider` contract.
- Kept MangaDex as a native REST API provider and added a reusable OkHttp + Jsoup HTML provider for common Madara and Themesia/MangaStream-derived selectors.
- Replaced the source browse flow with native source selection, unified search, result cards, manga details, chapter lists, and an Add to Library action.
- Chapter selection extracts page image URLs, downloads permitted public images into Shirowa's private storage, stores a Room `ChapterEntity`, then opens the existing built-in reader with the saved chapter ID.
- Added source ID, remote manga ID, and source URL columns to the Library entity with a Room 5→6 migration; included these fields in portable library backups while retaining compatibility with format v1 backups.
- Added optional Referer support to the page downloader for ordinary public image endpoints that validate their source page.

## Adapter coverage and limits

The directory contains 100 entries: 30 official publisher/platform entries, 35 community entries, and 35 scanlation/group entries. MangaDex has a dedicated API adapter. The 70 community/scanlation entries are wired to the reusable Madara/Themesia-style parser; that is a template adapter, not a claim that all 70 sites have been individually validated. A site can still fail if it uses a different theme, client-side-only rendering, Cloudflare challenges, login, or a changed selector set.

The 30 official platforms are deliberately marked unavailable until a documented public API or permitted integration is implemented. Shirowa must not bypass subscriptions, DRM, authentication, or access controls. No source opens its website in a WebView or external browser.

## Validation performed on this patch

- ZIP integrity of the input source snapshot passed.
- `scripts/test-source-smoke.sh` passed, including the existing policy suites, backup smoke suite, Room source/stub compile, and the new 5→6 migration smoke test.
- Migration 3→4, 4→5, and 5→6 smoke tests passed individually.
- Shell syntax checks passed.
- Source scan found no `WebView`, `Intent.ACTION_VIEW`, or `startActivity(...)` references in active `app/src/main` sources.

An Android Gradle build and on-device source/runtime tests were **not** run in this environment because no Gradle executable or Android SDK is available here. Build and test the patch on the Termux project before publishing it.
