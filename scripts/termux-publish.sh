#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
TAG="${1:-v1.5.0}"

if ! command -v git >/dev/null 2>&1 || ! command -v gh >/dev/null 2>&1 || ! command -v zip >/dev/null 2>&1; then
  echo "Missing tools. In Termux run: pkg update && pkg install git gh zip"
  exit 1
fi

if ! gh auth status >/dev/null 2>&1; then
  echo "GitHub login is required. This opens GitHub's device/browser authentication flow."
  gh auth login
fi

echo "GitHub repository (OWNER/REPO, e.g. yourname/shirowa):"
read -r REPO
if [[ ! "$REPO" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]]; then
  echo "Invalid repository name. Expected OWNER/REPO."
  exit 1
fi

echo "Repository visibility: [p]ublic or [r] private?"
read -r VISIBILITY
case "${VISIBILITY,,}" in
  p|public) VIS_FLAG="--public" ;;
  r|private) VIS_FLAG="--private" ;;
  *) echo "Choose p or r."; exit 1 ;;
esac

if [[ ! -d .git ]]; then
  git init
fi

git add -A
if ! git diff --cached --quiet; then
  git -c user.name="$(gh api user --jq .login)" \
      -c user.email="$(gh api user --jq '.id | tostring')+$(gh api user --jq .login)@users.noreply.github.com" \
      commit -m "Shirowa ${TAG}: backup/export and settings polish"
else
  echo "No new source changes to commit."
fi

git branch -M main
if ! git remote get-url origin >/dev/null 2>&1; then
  if gh repo view "$REPO" >/dev/null 2>&1; then
    git remote add origin "https://github.com/${REPO}.git"
    git fetch origin
    if git ls-remote --heads origin main | grep -q main; then
      git pull --rebase origin main
    fi
    git push -u origin main
  else
    gh repo create "$REPO" "$VIS_FLAG" --source=. --remote=origin --push
  fi
else
  REMOTE_URL="$(git remote get-url origin)"
  EXPECTED_HTTPS="https://github.com/${REPO}.git"
  EXPECTED_SSH="git@github.com:${REPO}.git"
  if [[ "$REMOTE_URL" != "$EXPECTED_HTTPS" && "$REMOTE_URL" != "$EXPECTED_SSH" ]]; then
    echo "Configured origin ($REMOTE_URL) does not match the selected repository ($REPO)."
    exit 1
  fi
  echo "Using existing origin: $REMOTE_URL"
  git push -u origin main
fi

mkdir -p dist
SOURCE_ZIP="$ROOT/dist/shirowa-source-${TAG}.zip"
rm -f "$SOURCE_ZIP"
zip -qr "$SOURCE_ZIP" . \
  -x './.git/*' './.gradle/*' './**/build/*' './local.properties' './dist/*' './.idea/*'

if git ls-remote --tags origin "refs/tags/${TAG}" | grep -q "refs/tags/${TAG}$"; then
  git fetch origin "refs/tags/${TAG}:refs/tags/${TAG}"
  if [[ "$(git rev-parse "$TAG")" != "$(git rev-parse HEAD)" ]]; then
    echo "Remote tag ${TAG} already points to a different commit. Refusing to overwrite it."
    exit 1
  fi
else
  git tag "$TAG"
  git push origin "$TAG"
fi

ASSETS=("$SOURCE_ZIP")
APK="$ROOT/app/build/outputs/apk/release/app-release.apk"
if [[ -f "$APK" ]]; then
  ASSETS+=("$APK")
else
  echo "No release APK found; publishing source ZIP only (no APK is being fabricated)."
fi

if gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then
  gh release upload "$TAG" "${ASSETS[@]}" --repo "$REPO" --clobber
  gh release edit "$TAG" --repo "$REPO" --title "Shirowa ${TAG}" --notes-file RELEASE_NOTES.md
else
  gh release create "$TAG" "${ASSETS[@]}" --repo "$REPO" \
    --title "Shirowa ${TAG}" --notes-file RELEASE_NOTES.md
fi

echo
echo "Published: https://github.com/${REPO}/releases/tag/${TAG}"
