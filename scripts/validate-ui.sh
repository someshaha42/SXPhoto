#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

BASELINE_FILE="protection/ui-baseline.commit"
MANIFEST_FILE="protection/protected-ui-files.txt"
SHA_FILE="protection/ui-baseline.sha256"

if [[ ! -f "$BASELINE_FILE" || ! -f "$MANIFEST_FILE" || ! -f "$SHA_FILE" ]]; then
  echo "ERROR: Missing protection metadata files under protection/"
  exit 1
fi

BASELINE_COMMIT="$(tr -d '[:space:]' < "$BASELINE_FILE")"
if [[ ! "$BASELINE_COMMIT" =~ ^[0-9a-f]{40}$ ]]; then
  echo "ERROR: Invalid commit SHA in $BASELINE_FILE: $BASELINE_COMMIT"
  exit 1
fi

echo "[UI-Guard] Checking zero-Java and zero-XML-UI policy..."
JAVA_FILES="$(find app/src -type f -name '*.java')"
if [[ -n "$JAVA_FILES" ]]; then
  echo "ERROR: Prohibited .java source files found:"
  echo "$JAVA_FILES"
  exit 1
fi

PROHIBITED_XML="$(find app/src -type f -name '*.xml' \
  ! -path 'app/src/main/AndroidManifest.xml' \
  ! -path 'app/src/main/res/values/strings.xml' \
  ! -path 'app/src/main/res/xml/*' \
  ! -path 'app/src/main/res/drawable/ic_launcher_*.xml' \
  ! -path 'app/src/main/res/mipmap-anydpi-v26/ic_launcher*.xml')"
if [[ -n "$PROHIBITED_XML" ]]; then
  echo "ERROR: Prohibited UI/layout/anim/values XML files found:"
  echo "$PROHIBITED_XML"
  exit 1
fi

PROTECTED_UI_PATHS=(
  "app/src/main/java/com/example/MainActivity.kt"
  "app/src/main/java/com/example/ui"
  "app/src/main/res/drawable"
  "app/src/main/res/drawable-xhdpi"
  "app/src/main/res/mipmap-anydpi-v26"
  "app/src/main/res/mipmap-hdpi"
  "app/src/main/res/mipmap-mdpi"
  "app/src/main/res/mipmap-xhdpi"
  "app/src/main/res/mipmap-xxhdpi"
  "app/src/main/res/mipmap-xxxhdpi"
)

echo "[UI-Guard] Checking protected UI file inventory..."
MANIFEST_FILES="$(grep -vE '^(#|$)' "$MANIFEST_FILE" | grep -vx "$SHA_FILE" | sort)"
SHA_ALL_FILES="$(awk '{print $2}' "$SHA_FILE" | sort)"
if [[ "$MANIFEST_FILES" != "$SHA_ALL_FILES" ]]; then
  echo "ERROR: Manifest ($MANIFEST_FILE) and checksum inventory ($SHA_FILE) mismatch:"
  diff -u <(printf '%s\n' "$MANIFEST_FILES") <(printf '%s\n' "$SHA_ALL_FILES") || true
  exit 1
fi

EXPECTED_FILES="$(awk '{print $2}' "$SHA_FILE" | grep -vE '^(app/src/main/AndroidManifest\.xml|app/src/main/res/values/strings\.xml|AGENTS\.md|protection/.*|scripts/.*|\.github/.*)$' | sort)"
ACTUAL_FILES="$(find "${PROTECTED_UI_PATHS[@]}" -type f | sort)"
if [[ "$EXPECTED_FILES" != "$ACTUAL_FILES" ]]; then
  echo "ERROR: Protected UI file inventory mismatch (added, renamed, or missing files):"
  diff -u <(printf '%s\n' "$EXPECTED_FILES") <(printf '%s\n' "$ACTUAL_FILES") || true
  exit 1
fi

GIT_CMD=(git -c "safe.directory=$REPO_ROOT")
if "${GIT_CMD[@]}" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  if "${GIT_CMD[@]}" rev-parse --verify HEAD >/dev/null 2>&1; then
    echo "[UI-Guard] Checking Git working tree and index cleanliness for protected UI paths..."
    CHANGED_WORKTREE="$("${GIT_CMD[@]}" diff --name-only HEAD -- "${PROTECTED_UI_PATHS[@]}")"
    if [[ -n "$CHANGED_WORKTREE" ]]; then
      echo "ERROR: Uncommitted modifications detected in protected UI files:"
      echo "$CHANGED_WORKTREE"
      exit 1
    fi
    CHANGED_CACHED="$("${GIT_CMD[@]}" diff --cached --name-only -- "${PROTECTED_UI_PATHS[@]}")"
    if [[ -n "$CHANGED_CACHED" ]]; then
      echo "ERROR: Staged uncommitted modifications detected in protected UI files:"
      echo "$CHANGED_CACHED"
      exit 1
    fi
  fi

  UNTRACKED_UI="$("${GIT_CMD[@]}" ls-files --others --exclude-standard -- "${PROTECTED_UI_PATHS[@]}")"
  if [[ -n "$UNTRACKED_UI" ]]; then
    echo "ERROR: Untracked files detected inside protected UI paths:"
    echo "$UNTRACKED_UI"
    exit 1
  fi
else
  echo "[UI-Guard] No .git directory found (ZIP export); verifying via strict manifest & SHA-256..."
fi

echo "[UI-Guard] Verifying SHA-256 checksums..."
if ! sha256sum -c "$SHA_FILE" --quiet; then
  echo "ERROR: SHA-256 checksum verification failed for protected UI files!"
  sha256sum -c "$SHA_FILE" || true
  exit 1
fi

echo "[UI-Guard] All UI protection checks passed (baseline anchor: $BASELINE_COMMIT)."
