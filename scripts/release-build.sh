#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

BUMP_VERSION=false
if [[ "${1:-}" == "--bump-version" ]]; then
  BUMP_VERSION=true
fi

VERSION_FILE="version.properties"
if [[ ! -f "$VERSION_FILE" ]]; then
  echo "ERROR: Centralized version file not found: $VERSION_FILE" >&2
  exit 1
fi

if [[ "$BUMP_VERSION" == "true" ]]; then
  CURRENT_CODE="$(grep -E '^VERSION_CODE=' "$VERSION_FILE" | head -n1 | cut -d'=' -f2- | tr -d '[:space:]')"
  CURRENT_NAME="$(grep -E '^VERSION_NAME=' "$VERSION_FILE" | head -n1 | cut -d'=' -f2- | tr -d '[:space:]')"
  if ! [[ "$CURRENT_CODE" =~ ^[0-9]+$ ]] || [[ "$CURRENT_CODE" -lt 1 ]]; then
    echo "ERROR: Invalid VERSION_CODE in $VERSION_FILE: '$CURRENT_CODE'" >&2
    exit 1
  fi
  NEXT_CODE=$((CURRENT_CODE + 1))
  cat > "$VERSION_FILE" <<EOF
# Single source of truth for PixelForge application versioning.
# Increment VERSION_CODE monotonically (+1) for every new distributable release.
VERSION_CODE=$NEXT_CODE
VERSION_NAME=$CURRENT_NAME
EOF
  echo "[Release-Build] Incremented VERSION_CODE: $CURRENT_CODE -> $NEXT_CODE (VERSION_NAME=$CURRENT_NAME)"
fi

VERSION_CODE="$(grep -E '^VERSION_CODE=' "$VERSION_FILE" | head -n1 | cut -d'=' -f2- | tr -d '[:space:]')"
VERSION_NAME="$(grep -E '^VERSION_NAME=' "$VERSION_FILE" | head -n1 | cut -d'=' -f2- | tr -d '[:space:]')"

echo "============================================================"
echo " PixelForge Personal Release Build Workflow"
echo " Version: $VERSION_NAME ($VERSION_CODE)"
echo " Task:    :app:assembleRelease"
echo "============================================================"

echo "[1/3] Verifying permanent release keystore & backup..."
bash scripts/verify-keystore-backup.sh

echo "[2/3] Running centralized Gradle Release build & signature checks..."
gradle :app:assembleRelease --no-daemon --console=plain

APK_PATH="app/build/outputs/apk/release/app-release.apk"
if [[ ! -f "$APK_PATH" ]]; then
  echo "ERROR: Build finished but Release APK was not found at $APK_PATH" >&2
  exit 1
fi

echo "[3/3] Release build & signature verification SUCCEEDED!"
ls -lh "$APK_PATH"
echo "Output APK: $REPO_ROOT/$APK_PATH"
