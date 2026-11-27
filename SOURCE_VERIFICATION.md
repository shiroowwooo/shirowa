# Shirowa source verification workflow (v1.6.3)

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

Unverified HTML sources remain searchable and can show title/chapter metadata where their parser succeeds, but chapter opening is not enabled unless the adapter also enforces a safe-content filter. The MangaDex adapter sends the API's `contentRating[]=safe` filter and can be trialed. Generic HTML templates cannot reliably prove that an individual title or chapter is safe, so they are not automatically opened or promoted. Catalog-only and unavailable integrations remain non-readable.

This is intentional: a successful HTTP response or a generic CSS selector match is not enough to claim a source is safe or compatible.

## Current adapter notes

- MangaDex: dedicated API adapter. Search is restricted to the API's `safe` content rating. Details, paginated chapter feed, and At-Home page manifest are parsed by the native adapter. It remains unverified on a fresh install until a complete in-app chapter download and reader handoff passes.
- Community/group HTML adapters: shared Madara/Themesia selector family with additional common card, chapter, lazy-image and `srcset` fallbacks. These remain unverified individually; a generic parser does not establish that every host uses the same template.
- Asura Scans: registry URL updated to `https://asurascans.com/` based on its current public site. The redesigned site is not promoted because its actual native selectors and page extraction have not been tested in Shirowa.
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
