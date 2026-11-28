#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
command -v kotlinc >/dev/null 2>&1 || {
  echo "kotlinc is required for source smoke tests."
  exit 2
}
command -v kotlin >/dev/null 2>&1 || {
  echo "kotlin is required to run source smoke tests."
  exit 2
}
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
CLASSES="$TMP/classes"
mkdir -p "$CLASSES"

# Compile the JVM-only policies and smoke tests once; separate compiler startups are expensive.
kotlinc \
  "$ROOT/app/src/main/java/app/shirowa/importer/ArchiveEntrySafety.kt" \
  "$ROOT/app/src/main/java/app/shirowa/importer/ArchiveImportPolicy.kt" \
  "$ROOT/app/src/main/java/app/shirowa/importer/ZipPageExtractor.kt" \
  "$ROOT/app/src/main/java/app/shirowa/downloads/DownloadCheckpoint.kt" \
  "$ROOT/app/src/main/java/app/shirowa/importer/ImageDecodePolicy.kt" \
  "$ROOT/scripts/tests/ChapterEntityTestStub.kt" \
  "$ROOT/app/src/main/java/app/shirowa/storage/ChapterFileStore.kt" \
  "$ROOT/app/src/main/java/app/shirowa/storage/StorageUsage.kt" \
  "$ROOT/app/src/main/java/app/shirowa/storage/DownloadStorageLifecycle.kt" \
  "$ROOT/app/src/main/java/app/shirowa/storage/LibraryBackupPolicy.kt" \
  "$ROOT/app/src/main/java/app/shirowa/reader/ReaderImagePolicy.kt" \
  "$ROOT/app/src/main/java/app/shirowa/reader/TallImageTilePlan.kt" \
  "$ROOT/app/src/main/java/app/shirowa/reader/WebpAnimationPolicy.kt" \
  "$ROOT/app/src/main/java/app/shirowa/reader/ReaderProgress.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/SourceProvider.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/SourceDirectory.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/SourceParsing.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/SourceReaderPolicy.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/SourceRecommendationPolicy.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/CoverImagePolicy.kt" \
  "$ROOT/scripts/tests/SourceParsingSmoke.kt" \
  "$ROOT/scripts/tests/CoverImagePolicySmoke.kt" \
  "$ROOT/scripts/tests/SourceRecommendationSmoke.kt" \
  "$ROOT/scripts/tests/SourceReaderPolicySmoke.kt" \
  "$ROOT/scripts/tests/SourceVerificationPolicySmoke.kt" \
  "$ROOT/scripts/tests/ArchiveEntrySafetySmoke.kt" \
  "$ROOT/scripts/tests/ArchiveImportPolicySmoke.kt" \
  "$ROOT/scripts/tests/ZipPageExtractorSmoke.kt" \
  "$ROOT/scripts/tests/DownloadCheckpointSmoke.kt" \
  "$ROOT/scripts/tests/ImageDecodePolicySmoke.kt" \
  "$ROOT/scripts/tests/ChapterFileStoreSmoke.kt" \
  "$ROOT/scripts/tests/StorageUsageSmoke.kt" \
  "$ROOT/scripts/tests/DownloadStorageLifecycleSmoke.kt" \
  "$ROOT/scripts/tests/LibraryBackupPolicySmoke.kt" \
  "$ROOT/scripts/tests/ReaderImagePolicySmoke.kt" \
  "$ROOT/scripts/tests/TallImageTilePlanSmoke.kt" \
  "$ROOT/scripts/tests/WebpAnimationPolicySmoke.kt" \
  "$ROOT/scripts/tests/ReaderProgressSmoke.kt" \
  -d "$CLASSES"

kotlin -classpath "$CLASSES" app.shirowa.importer.ArchiveEntrySafetySmokeKt
kotlin -classpath "$CLASSES" app.shirowa.importer.ArchiveImportPolicySmokeKt
kotlin -classpath "$CLASSES" app.shirowa.importer.ZipPageExtractorSmokeKt
kotlin -classpath "$CLASSES" app.shirowa.downloads.DownloadCheckpointSmokeKt
kotlin -classpath "$CLASSES" app.shirowa.importer.ImageDecodePolicySmokeKt
kotlin -classpath "$CLASSES" app.shirowa.storage.ChapterFileStoreSmokeKt
kotlin -classpath "$CLASSES" app.shirowa.storage.StorageUsageSmokeKt
kotlin -classpath "$CLASSES" app.shirowa.storage.DownloadStorageLifecycleSmokeKt
kotlin -classpath "$CLASSES" app.shirowa.storage.LibraryBackupPolicySmokeKt
kotlin -classpath "$CLASSES" app.shirowa.reader.ReaderImagePolicySmokeKt
kotlin -classpath "$CLASSES" app.shirowa.reader.TallImageTilePlanSmokeKt
kotlin -classpath "$CLASSES" app.shirowa.reader.WebpAnimationPolicySmokeKt
kotlin -classpath "$CLASSES" app.shirowa.reader.ReaderProgressSmokeKt
kotlin -classpath "$CLASSES" app.shirowa.data.SourceVerificationPolicySmokeKt
kotlin -classpath "$CLASSES" app.shirowa.data.SourceParsingSmokeKt
kotlin -classpath "$CLASSES" app.shirowa.data.SourceReaderPolicySmokeKt
kotlin -classpath "$CLASSES" app.shirowa.data.CoverImagePolicySmokeKt
kotlin -classpath "$CLASSES" app.shirowa.data.SourceRecommendationSmokeKt

bash "$ROOT/scripts/test-library-backup.sh"
bash "$ROOT/scripts/test-room-source.sh"
python3 "$ROOT/scripts/tests/migration_5_6_smoke.py"
python3 "$ROOT/scripts/tests/source_registry_profile_smoke.py"
