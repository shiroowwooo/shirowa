# Shirowa v1.9.0

## Native in-app chapter reader and refreshed covers
- Removed the embedded `WebView` source screen and every route that opened a source, title, or chapter in it. Chapter URLs are still restricted to HTTPS on the configured source host, but are consumed by native adapters only.
- Chapters now fetch page image lists through each adapter's native parser (MangaDex At-Home manifest with full/data-saver fallback, Asura public API, shared HTML lazy-image/script fallback), then download images with per-page referers and browser-like headers into Shirowa's native reader.
- Chapter rows are enabled only for adapters with `CHAPTER_LIST` and `CHAPTER_PAGES` capability. Failures are reported in Browse; there is no external browser or web-page fallback.
- Curated/catalog-only cards open native title details instead of a browser page. Unverified HTML adapters can be tried on demand but are never auto-promoted.
- Added a shared cover policy: MangaDex thumbnails retry at 512/256 px, source favicons supply directory avatars, and all cover requests carry browser-like `User-Agent`, `Accept`, `Accept-Language`, and source `Referer` headers with memory/disk caching and letter fallbacks. Relative HTML card covers now resolve against the title URL.

## Verification boundary
- JVM smoke checks cover native reader routing, URL safety, cover URL normalization, all 99 curated source feeds, and the static registry profile. Android compilation and on-device chapter verification remain separate gates; no source is promoted by this release.

---

# Shirowa v1.8.0

## Recommended Manhwa on every source
- Selecting any source now opens a **Recommended Manhwa** landing feed immediately instead of an empty search box. The feed tries the adapter's own popular/trending endpoint first, then a canonical popular-title search, then a curated per-source list. Every registered source therefore opens with clickable cards.
- Added loading skeletons, source-level error/retry messaging, a Refresh action, and pull-to-refresh. Feeds are cached in memory for 10 minutes so switching sources back and forth does not repeat network work.
- Cover images are loaded with browser-like `User-Agent`, `Accept`, `Accept-Language`, and source `Referer` headers to avoid CDN 403s. The visible source of each feed (live / search fallback / curated) is labelled rather than disguised as live data.
- Recommended cards with a native adapter open title details and chapter lists inside Browse. Chapters keep the existing native-first, in-app `WebView` fallback routing. Curated cards and sources without an adapter open the source's own page inside the embedded reader, never an external browser.

## Source-by-source changes
| Source / family | Change in v1.8.0 |
| --- | --- |
| MangaDex | Live popular feed from `order[followedCount]=desc`, still `contentRating[]=safe`, with title/cover/chapter-count metadata. API requests keep the non-browser client UA (browser UA triggers the MangaDex edge challenge) and now include browser referer/language headers. |
| Asura Scans | Live popular ranking from `api.asurascans.com/api/series?sort=popular`, including cover, rating, status, genres, and latest chapter number. API list requests already carry browser UA, origin, and referer. |
| All other HTML-template community/scanlation sources | Attempt common popular/trending paths with browser headers; if none parse in time, run a canonical search, then show curated cards that open the source in the in-app reader. Per-host native reading remains unverified. |
| Catalog-only community sites and official publisher/platform entries | No invented native adapter. Curated Recommended Manhwa cards point at each site's own search page and open inside Shirowa's embedded reader. |

## Verification boundary
- JVM policy/cache smoke checks cover all 99 configured sources, URL safety, fallback flags, deduplication, and TTL behaviour. Static registry checks confirm every adapter implements `recommended()`.
- Live popular endpoints were probed for MangaDex and Asura Scans. Generic hosts were not individually verified on-device; curated fallback guarantees a non-empty feed regardless. No source status was promoted by this change.

---

# Shirowa v1.7.0

## In-app chapter opening for every source
- Added a hardened embedded `WebView` reader. Native extraction still runs first for safe adapters, but any missing/unverified/blocked native path now falls back to the source's own chapter page inside Shirowa instead of a dead end.
- Navigation stays in-app and is restricted to HTTPS URLs on the configured source host; external schemes, downloads, file/content URLs, invalid certificates, and non-HTTPS redirects are rejected with a visible error.
- Source home pages can also be opened in the embedded reader from the directory and from a title with no parsed chapters, so a source whose parser misses chapter links is still reachable in-app.
- Page downloads now use the per-page referer supplied by the adapter and browser-like image headers. `srcset` selection picks the largest declared image instead of the last one.
- Search failures are surfaced with the source name and reason instead of collapsing into a generic empty result.

## Source-by-source changes
| Source / family | Change in v1.7.0 |
| --- | --- |
| MangaDex | Restored `contentRating[]=safe` on the chapter feed (search already had it). Native API path remains first choice; WebView fallback covers API/page-host failures. No source status is auto-promoted. |
| Asura Scans | Replaced the JS-rendered HTML template with a dedicated public JSON API adapter (`api.asurascans.com`) for search, details, chapters, and page images. Mature genres are filtered; premium/locked/early-access chapters produce a clear message and fall back to the in-app reader. |
| Reaper Scans, Flame Comics, Luminous Scans, Void Scans, Reset Scans, Leviatan Scans, Alpha Scans, Immortal Updates, Night Scans, Zero Scans, Realm Scans, Asura Light, MangaLife, KunManga, Harimanga, ManhuaPlus, ManhuaUS, ManhuaScan, ManhwaClan, Manhwa18, Webtoon.xyz, Toonily, MangaSY, MangaRaw, Rawkuma, Korean Webtoons, Scanlation Wiki, Bored Corona Kids, Gourmet Scans, Cursed Speech, Dragon Tea, Trinitia Scans, SushiScan, Kun Manga Groups | Shared HTML parser stays unverified for native reading. Parsed chapter links now open in the embedded WebView instead of being locked; source home pages are reachable in-app if chapter parsing fails. |
| MangaPark, MangaFire, MangaReader, MangaBuddy, MangaKakalot, MangaSee, Bato.to, Comick, MangaKatana, MangaNato, MangaReader.to, MangaOwl, MangaHere, KissManga, MangaTown, MangaFreak, MangaStream, MangaHub, MangaTX, MangaGo, MangaOni, MangaGeko, MangaPill, MangaZip, MangaDex Forums, MangaCola, MangaHihi (generic community HTML entries) | Same WebView chapter fallback and source-home fallback. No per-host compatibility is claimed without end-to-end verification. |
| Custom HTTPS sources | Added through the directory; native parser stays gated, while any returned chapter URL opens in the embedded reader. |
| MyAnimeList Manga, Kitsu, AniList Manga, MangaUpdates, Anime-Planet, Novel Updates | Still catalog/metadata-only for native integration. Their public sites can be opened in the embedded reader from the directory, but no chapter adapter is invented. |
| All official publisher/platform entries (WEBTOON, MANGA Plus, VIZ, K MANGA, and the rest) | Still marked unavailable for native integration. No login, purchase, DRM, or access-control bypass is attempted; their public site can be browsed in-app only if the user chooses it from the directory. |

## Verification boundary
- JVM source-policy, parser, registry, backup, storage, reader, and migration smoke suites pass locally.
- Android Gradle compilation and device verification remain unavailable in this environment. No source is marked end-to-end verified by this change, and no APK, push, tag, or GitHub release was created.

---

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
