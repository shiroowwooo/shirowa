#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
TAG="${1:-v1.5.0}"

for cmd in git gh zip; do
  command -v "$cmd" >/dev/null 2>&1 || {
    echo "Missing $cmd. In Termux run: pkg install git gh zip"
    exit 1
  }
done

# Publish the source and create the immutable tag/release first.
bash scripts/termux-publish.sh "$TAG"

# The workflow checks out that exact tag, builds the debug APK, then attaches it
# to the release created above. No APK is uploaded unless the build succeeds.
bash scripts/build-apk-release.sh "$TAG"
