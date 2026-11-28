#!/usr/bin/env python3
"""Static smoke checks for the source capability registry patch."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
provider = (ROOT / "app/src/main/java/app/shirowa/data/SourceProvider.kt").read_text()
directory = (ROOT / "app/src/main/java/app/shirowa/data/SourceDirectory.kt").read_text()
browse = (ROOT / "app/src/main/java/app/shirowa/ui/SourceBrowseScreen.kt").read_text()
registry = (ROOT / "app/src/main/java/app/shirowa/data/HtmlTemplateProvider.kt").read_text()
reader_policy = (ROOT / "app/src/main/java/app/shirowa/data/SourceReaderPolicy.kt").read_text()
web_view = (ROOT / "app/src/main/java/app/shirowa/ui/SourceWebViewScreen.kt").read_text()
main_activity = (ROOT / "app/src/main/java/app/shirowa/MainActivity.kt").read_text()
downloader = (ROOT / "app/src/main/java/app/shirowa/importer/OfflinePageDownloader.kt").read_text()
mangadex = (ROOT / "app/src/main/java/app/shirowa/data/MangaDexProvider.kt").read_text()
asura = (ROOT / "app/src/main/java/app/shirowa/data/AsuraComicsProvider.kt").read_text()

assert "enum class SourceCapability" in provider
assert "enum class SourceImplementationStatus" in provider
assert "readingVerified &&" in provider
assert "SourceCapability.UNIFIED_CHAPTER_SEARCH in capabilities" in provider
assert "SourceCapability.CHAPTER_PAGES in capabilities" in provider
assert len(re.findall(r'\bofficial\(', directory)) - 1 == 30
assert directory.count('community("') == 34
assert directory.count('group("') == 35
assert 'SourceImplementationStatus.CATALOG_ONLY' in directory
assert '"MyAnimeList Manga", "Kitsu"' in directory
assert 'readingVerified = false' in directory
assert 'it.mode == SourceMode.NATIVE_PARSER && it.canSearch' in registry
assert 'entry.canReadChapters' in browse
assert 'entry.canAttemptReading' in browse
assert 'entry.statusLabel' in browse
assert 'capabilityFilter' in browse
assert 'pageItems.isNotEmpty()' in browse
assert 'SourceVerificationStage.NATIVE_READER' in browse
assert 'files.isNotEmpty()' in browse
assert 'SourceReaderPolicy.Mode.WEB_VIEW' in browse
assert 'onOpenWebChapter' in browse
assert 'SourceReaderPolicy.inAppUrl(entry.url, entry.url)' in browse
assert 'WebReaderTarget(entry.name, entry.url, entry.url, entry.name)' in browse
assert 'enum class Mode { NATIVE, WEB_VIEW, NONE }' in reader_policy
assert 'WebViewClient' in web_view and 'MIXED_CONTENT_NEVER_ALLOW' in web_view
assert 'shouldOverrideUrlLoading' in web_view
assert 'SourceWebViewScreen' in main_activity
assert 'pages.map { it.referer }' in downloader
assert 'contentRating[]=safe' in mangadex
assert '$api/series/$slug/chapters/$chapterSlug' in asura
print("Source registry capability profile smoke checks passed.")
