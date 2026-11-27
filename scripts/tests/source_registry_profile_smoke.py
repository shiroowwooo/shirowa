#!/usr/bin/env python3
"""Static smoke checks for the source capability registry patch."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
provider = (ROOT / "app/src/main/java/app/shirowa/data/SourceProvider.kt").read_text()
directory = (ROOT / "app/src/main/java/app/shirowa/data/SourceDirectory.kt").read_text()
browse = (ROOT / "app/src/main/java/app/shirowa/ui/SourceBrowseScreen.kt").read_text()
registry = (ROOT / "app/src/main/java/app/shirowa/data/HtmlTemplateProvider.kt").read_text()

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
assert 'safePages.isNotEmpty()' in browse
assert 'SourceVerificationStage.NATIVE_READER' in browse
assert 'files.isNotEmpty()' in browse
print("Source registry capability profile smoke checks passed.")
