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
cover_policy = (ROOT / "app/src/main/java/app/shirowa/data/CoverImagePolicy.kt").read_text()
cover_ui = (ROOT / "app/src/main/java/app/shirowa/ui/CoverImage.kt").read_text()
main_activity = (ROOT / "app/src/main/java/app/shirowa/MainActivity.kt").read_text()
downloader = (ROOT / "app/src/main/java/app/shirowa/importer/OfflinePageDownloader.kt").read_text()
mangadex = (ROOT / "app/src/main/java/app/shirowa/data/MangaDexProvider.kt").read_text()
asura = (ROOT / "app/src/main/java/app/shirowa/data/AsuraComicsProvider.kt").read_text()
recommendations = (ROOT / "app/src/main/java/app/shirowa/data/SourceRecommendationPolicy.kt").read_text()
repository = (ROOT / "app/src/main/java/app/shirowa/data/SourceRecommendationRepository.kt").read_text()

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
assert 'SourceReaderPolicy.Mode.NATIVE' in browse
assert 'onOpenWebChapter' not in browse
assert 'WebReaderTarget' not in browse
assert 'No native chapter-page adapter' in browse
assert 'enum class Mode { NATIVE, NONE }' in reader_policy
assert 'SourceCapability.CHAPTER_PAGES !in entry.capabilities' in reader_policy
assert not (ROOT / "app/src/main/java/app/shirowa/ui/SourceWebViewScreen.kt").exists()
assert 'WebView' not in main_activity
assert 'SourceWebViewScreen' not in main_activity
assert 'MangaCover' in main_activity
assert 'pages.map { it.referer }' in downloader
assert 'contentRating[]=safe' in mangadex
assert '$api/series/$slug/chapters/$chapterSlug' in asura

# Every adapter supplies a popular feed; the repository guarantees a non-empty result.
assert 'suspend fun recommended()' in provider
for adapter in (mangadex, asura, registry):
    assert 'override suspend fun recommended()' in adapter
assert 'curatedFor' in recommendations
assert 'sourceSearchUrl' in recommendations
assert 'SourceRecommendationCache' in recommendations
assert 'withTimeoutOrNull' in repository
assert 'RecommendationOrigin.CURATED' in repository
assert 'Recommended Manhwa' in browse
assert 'PullToRefreshBox' in browse
assert 'RecommendationSkeleton' in browse
assert 'SourceRecommendationCache' in browse
assert 'isCuratedFallback' in browse
assert 'MangaCover(' in browse
assert 'SourceIcon(' in browse
assert 'setHeader("Referer", it)' in cover_ui
assert 'memoryCachePolicy(CachePolicy.ENABLED)' in cover_ui
assert 'diskCachePolicy(CachePolicy.ENABLED)' in cover_ui
assert 'sourceIconCandidates' in cover_policy
assert 'favicon.ico' in cover_policy
print("Source registry capability profile smoke checks passed.")
