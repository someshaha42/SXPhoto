#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

MODE="${1:-help}"
PROPS_FILE="signing/release-signing.properties"

bash scripts/verify-keystore-backup.sh

if [[ ! -f "$PROPS_FILE" ]]; then
  echo "ERROR: Local credentials file not found: $PROPS_FILE" >&2
  exit 1
fi

KEYSTORE_PATH="$(grep -E '^KEYSTORE_PATH=' "$PROPS_FILE" | head -n1 | cut -d'=' -f2- | tr -d '\r')"
STORE_PASSWORD="$(grep -E '^STORE_PASSWORD=' "$PROPS_FILE" | head -n1 | cut -d'=' -f2- | tr -d '\r')"
KEY_PASSWORD="$(grep -E '^KEY_PASSWORD=' "$PROPS_FILE" | head -n1 | cut -d'=' -f2- | tr -d '\r')"
KEYSTORE_PATH="${KEYSTORE_PATH:-my-upload-key.jks}"

if [[ ! -f "$KEYSTORE_PATH" || -z "$STORE_PASSWORD" || -z "$KEY_PASSWORD" ]]; then
  echo "ERROR: Incomplete keystore or credentials in $PROPS_FILE" >&2
  exit 1
fi

B64_OUT="signing/my-upload-key.jks.b64"
base64 -w 0 "$KEYSTORE_PATH" > "$B64_OUT" 2>/dev/null || base64 "$KEYSTORE_PATH" | tr -d '\r\n' > "$B64_OUT"
chmod 600 "$B64_OUT"

TMP_DECODED="$(mktemp)"
trap 'rm -f "$TMP_DECODED"' EXIT
tr -d '[:space:]' < "$B64_OUT" | base64 -d > "$TMP_DECODED"
if ! cmp -s "$KEYSTORE_PATH" "$TMP_DECODED"; then
  echo "ERROR: Base64 round-trip verification failed for $KEYSTORE_PATH" >&2
  exit 1
fi

if [[ "$MODE" == "--gh" ]]; then
  if ! command -v gh >/dev/null 2>&1; then
    echo "ERROR: GitHub CLI (gh) is not installed." >&2
    exit 1
  fi
  gh auth status >/dev/null
  gh secret set RELEASE_KEYSTORE_BASE64 < "$B64_OUT"
  printf '%s' "$STORE_PASSWORD" | gh secret set RELEASE_STORE_PASSWORD
  printf '%s' "$KEY_PASSWORD" | gh secret set RELEASE_KEY_PASSWORD
  echo "[GitHub-Secrets] Uploaded RELEASE_KEYSTORE_BASE64, RELEASE_STORE_PASSWORD, and RELEASE_KEY_PASSWORD via gh CLI."
  exit 0
fi

echo "[GitHub-Secrets] Verified base64 keystore export (gitignored): $B64_OUT"
echo "[GitHub-Secrets] Add these 3 Repository Secrets in GitHub (Settings -> Secrets and variables -> Actions):"
echo "  1. RELEASE_KEYSTORE_BASE64 -> contents of signing/my-upload-key.jks.b64"
echo "  2. RELEASE_STORE_PASSWORD  -> STORE_PASSWORD from signing/release-signing.properties"
echo "  3. RELEASE_KEY_PASSWORD    -> KEY_PASSWORD from signing/release-signing.properties"
