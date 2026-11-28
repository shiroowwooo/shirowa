# Shirowa source verification workflow (v1.7.0)

## Verification is evidence-based

A parser existing in the registry is not proof that a site can be read. Shirowa records real outcomes as the user searches, opens a title, loads its chapter list, extracts page URLs, downloads page images, and hands the chapter to the native reader.

A source is promoted to `TESTED_NATIVE_PARSER` (or retains `DEDICATED_API` for an API adapter) only after all seven stages have passed:

1. `ENDPOINT` — a source request returned a successful response.
2. `SEARCH` — at least one usable manga result was parsed.
3. `DETAILS` — a non-empty title detail was loaded.
4. `CHAPTERS` — at least one chapter was parsed.
5. `PAGES` — at least one valid HTTPS page URL was extracted.
6. `IMAGE_FETCH` — at least one page image was downloaded successfully.
7. `NATIVE_READER` — the chapter was handed to Shirowa's built-in reader.

A failed stage is persisted as failed and prevents promotion. The Browse source card displays the last checked time and latest verification note. Verification is incremental; a later successful attempt can replace a failed stage.

## Reading access and safety

Unverified HTML sources remain searchable and can show title/chapter metadata where their parser succeeds. Native page extraction/download is still only attempted for adapters with a safe-content filter (MangaDex and the Asura Scans API adapter, both filtered to safe titles). Generic HTML templates cannot reliably prove that an individual title or chapter is safe, so they are never promoted to native reading; instead their chapter links can be rendered by Shirowa's embedded WebView, restricted to the configured source host. Catalog-only and unavailable integrations with no chapter URL remain non-readable.

A WebView fallback is not verification evidence: it records `NATIVE_READER` as failed with a "WebView fallback" note. This is intentional: a successful HTTP response or a generic CSS selector match is not enough to claim a source is safe or compatible.

## Current adapter notes

- MangaDex: dedicated API adapter. Search and the chapter feed are restricted to the API's `safe` content rating. Details, paginated chapter feed, and At-Home page manifest are parsed by the native adapter. It remains unverified on a fresh install until a complete in-app chapter download and reader handoff passes.
- Community/group HTML adapters: shared Madara/Themesia selector family with additional common card, chapter, lazy-image and `srcset` fallbacks. These remain unverified individually; a generic parser does not establish that every host uses the same template. Their chapters open in the embedded source reader instead of a locked native reader.
- Asura Scans: dedicated JSON API adapter (`api.asurascans.com`) replaces the JS-rendered HTML template. Search/details/chapters/page manifests use the site's public endpoints, mature genres are filtered, and gated chapters are reported instead of bypassed. Native reading still requires an in-app end-to-end verification pass.
- Official publisher services: no integration is invented where no permitted native API is registered.

## Regression expectations

Before publishing a release, run:

```bash
bash scripts/test-source-smoke.sh
python3 scripts/tests/source_registry_profile_smoke.py
```

Then build and test on Android:

```bash
gradle :app:assembleDebug
```

Manually verify a safe MangaDex search result, details, chapter list, image download, reader open, reading progress, and library persistence. Do not mark a source verified by editing a status flag manually.

## v1.6.4 chapter-fetch resilience update

- Generic HTML parsing now tries additional search, chapter-list, and reader-image selectors, including lazy-loaded image attributes and script-embedded image URLs.
- Chapter links are normalized against the manga URL, restricted to HTTPS and the source host (including its subdomains), deduplicated, and sorted safely.
- HTTP fetching uses bounded timeouts, browser-like request headers, referer propagation, connection retry, and bounded handling for HTTP 429/5xx responses with `Retry-After` support.
- An empty chapter response is represented as an empty list; Browse displays `No chapters available yet.` instead of treating an empty list as a parser exception.
- Details and chapter loading are isolated so a details failure does not automatically prevent chapter lookup; malformed chapter entries are filtered before rendering.
- Added JVM smoke checks for HTTPS URL normalization, chapter-number parsing, srcset selection, and chapter-label detection.

**Verification boundary:** a shared parser improves compatibility but does not prove that every listed host uses the same template. No source is automatically promoted by this update. Each source still needs a real endpoint/search/details/chapter/page/image/native-reader pass. Official/catalog-only sources remain unavailable for chapter reading unless a documented, permitted reader integration exists. Generic sources without a reliable safe-content classification remain blocked from native chapter extraction.

## Chapter-opening refactor

- Added an embedded, hardened `WebView` source reader. It keeps navigation in-app, allows only HTTPS links on the configured source host, disables file/content access and mixed content, and reports HTTP/SSL/load failures instead of silently rendering a blank chapter.
- Native extraction is attempted first for adapters with a safe-content filter. Any failure (unsupported template, no page URLs, blocked image host, gated chapter) falls back automatically to the in-app source reader, so a chapter link is never a dead end.
- Unverified/custom HTML sources now open their chapters in the embedded source reader directly; they still never enter native extraction or get promoted.
- Page downloads use the per-page referer reported by the adapter and browser-like image headers, rather than one chapter-wide referer. `srcset` selection now chooses the largest declared candidate instead of the last one.
- Added the Asura Scans public JSON API adapter because the redesigned site is client-rendered and cannot be parsed with server HTML selectors.
- Restored the MangaDex chapter-feed `contentRating[]=safe` filter and made search failures visible instead of collapsing them into a generic "no results" message.
- Added JVM smoke coverage for reader routing/URL policy and out-of-order `srcset` candidates.
