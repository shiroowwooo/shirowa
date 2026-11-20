#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
command -v kotlinc >/dev/null 2>&1 || { echo "kotlinc is required."; exit 2; }
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc \
  "$ROOT/scripts/tests/room-stubs/androidx/room/Annotations.kt" \
  "$ROOT/scripts/tests/backup-stubs/kotlinx/coroutines/flow/Flow.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/LibraryItem.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/ChapterEntity.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/DownloadEntity.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/LibraryDao.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/ChapterDao.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/DownloadDao.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/ShirowaDatabase.kt" \
  "$ROOT/app/src/main/java/app/shirowa/data/LibraryRepository.kt" \
  -d "$TMP/classes"
echo "Room DAO/entity/repository source compile against test stubs: passed (runtime not exercised)"
