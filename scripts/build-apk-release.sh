#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
TAG="${1:-v1.5.0}"

for cmd in git gh; do
  command -v "$cmd" >/dev/null 2>&1 || {
    echo "Missing $cmd. Install with: pkg install git gh"
    exit 1
  }
done

if ! gh auth status >/dev/null 2>&1; then
  echo "GitHub authentication required."
  gh auth login
fi

if ! git remote get-url origin >/dev/null 2>&1; then
  echo "No origin remote configured. Add your GitHub remote first."
  exit 1
fi

REPO="$(gh repo view --json nameWithOwner --jq .nameWithOwner)"
if ! git rev-parse -q --verify "refs/tags/${TAG}" >/dev/null; then
  echo "Local tag ${TAG} not found. Available tags:"
  git tag --list
  exit 1
fi

mkdir -p .github/workflows
git add .github/workflows/android-apk.yml scripts/build-apk-release.sh
if ! git diff --cached --quiet; then
  GH_LOGIN="$(gh api user --jq .login)"
  GH_ID="$(gh api user --jq .id)"
  git -c user.name="$GH_LOGIN" \
      -c user.email="${GH_ID}+${GH_LOGIN}@users.noreply.github.com" \
      commit -m "ci: build and attach installable Android debug APK"
fi

echo "Pushing workflow to ${REPO}..."
git push origin HEAD:main

OLD_RUN="$(gh run list --repo "$REPO" --workflow android-apk.yml --limit 1 --json databaseId --jq '.[0].databaseId // empty' 2>/dev/null || true)"
echo "Starting GitHub Actions build for ${TAG}..."
gh workflow run android-apk.yml --repo "$REPO" --ref main -f "tag=${TAG}"

RUN_ID=""
for _ in $(seq 1 30); do
  CANDIDATE="$(gh run list --repo "$REPO" --workflow android-apk.yml --limit 1 --json databaseId --jq '.[0].databaseId // empty' 2>/dev/null || true)"
  if [[ -n "$CANDIDATE" && "$CANDIDATE" != "$OLD_RUN" ]]; then
    RUN_ID="$CANDIDATE"
    break
  fi
  sleep 2
done

if [[ -z "$RUN_ID" ]]; then
  echo "Workflow was dispatched, but its run ID did not appear in time. Check: gh run list --repo ${REPO}"
  exit 1
fi

echo "Watching build run ${RUN_ID}..."
gh run watch "$RUN_ID" --repo "$REPO" --exit-status

echo
echo "APK release asset should now be available at:"
echo "https://github.com/${REPO}/releases/tag/${TAG}"
echo "Asset name: Shirowa-${TAG}-debug.apk"
