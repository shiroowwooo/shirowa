#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
command -v kotlinc >/dev/null 2>&1 || { echo "kotlinc is required."; exit 2; }
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc -nowarn \
  "$ROOT/app/src/main/java/app/shirowa/storage/LibraryBackupPolicy.kt" \
  "$ROOT/app/src/main/java/app/shirowa/storage/LibraryBackupService.kt" \
  "$ROOT/app/src/main/java/app/shirowa/prefs/ReaderPreferences.kt" \
  $(find "$ROOT/scripts/tests/backup-stubs" -name '*.kt' -print) \
  "$ROOT/scripts/tests/LibraryBackupServiceSmoke.kt" \
  -d "$TMP/classes"
kotlin -classpath "$TMP/classes" app.shirowa.storage.LibraryBackupServiceSmokeKt
