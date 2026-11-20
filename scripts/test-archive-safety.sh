#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
command -v kotlinc >/dev/null 2>&1 || {
  echo "kotlinc is required for this source-only smoke test."
  exit 2
}
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc \
  "$ROOT/app/src/main/java/app/shirowa/importer/ArchiveEntrySafety.kt" \
  "$ROOT/scripts/tests/ArchiveEntrySafetySmoke.kt" \
  -include-runtime -d "$TMP/archive-safety-smoke.jar"
java -jar "$TMP/archive-safety-smoke.jar"
