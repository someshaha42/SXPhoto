#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

SHA_FILE="signing/release-signing.sha256"
PROPS_FILE="signing/release-signing.properties"

if [[ ! -f "$SHA_FILE" ]]; then
  echo "ERROR: Expected fingerprint file not found: $SHA_FILE" >&2
  exit 1
fi

EXPECTED_ALIAS="$(grep -E '^KEY_ALIAS=' "$SHA_FILE" | head -n1 | cut -d'=' -f2- | tr -d '[:space:]')"
EXPECTED_SHA256="$(grep -E '^SHA256=' "$SHA_FILE" | head -n1 | cut -d'=' -f2- | tr -d '[:space:]' | tr '[:lower:]' '[:upper:]')"

if [[ -z "$EXPECTED_ALIAS" || -z "$EXPECTED_SHA256" ]]; then
  echo "ERROR: Invalid $SHA_FILE (missing KEY_ALIAS or SHA256)." >&2
  exit 1
fi

PRIMARY_KEYSTORE="${KEYSTORE_PATH:-}"
STORE_PASS="${STORE_PASSWORD:-}"

if [[ -f "$PROPS_FILE" ]]; then
  if [[ -z "$PRIMARY_KEYSTORE" ]]; then
    PRIMARY_KEYSTORE="$(grep -E '^KEYSTORE_PATH=' "$PROPS_FILE" | head -n1 | cut -d'=' -f2- | tr -d '\r')"
  fi
  if [[ -z "$STORE_PASS" ]]; then
    STORE_PASS="$(grep -E '^STORE_PASSWORD=' "$PROPS_FILE" | head -n1 | cut -d'=' -f2- | tr -d '\r')"
  fi
fi

PRIMARY_KEYSTORE="${PRIMARY_KEYSTORE:-my-upload-key.jks}"
BACKUP_KEYSTORE="${BACKUP_KEYSTORE_PATH:-signing/backups/my-upload-key.backup.jks}"

if [[ ! -f "$PRIMARY_KEYSTORE" ]]; then
  echo "ERROR: Primary permanent keystore missing: $PRIMARY_KEYSTORE" >&2
  exit 1
fi
if [[ ! -f "$BACKUP_KEYSTORE" ]]; then
  echo "ERROR: Backup keystore missing: $BACKUP_KEYSTORE" >&2
  exit 1
fi
if [[ -z "$STORE_PASS" ]]; then
  echo "ERROR: STORE_PASSWORD is not configured (set env var or $PROPS_FILE)." >&2
  exit 1
fi

extract_sha256() {
  local ks_file="$1"
  local out
  out="$(keytool -list -v -keystore "$ks_file" -alias "$EXPECTED_ALIAS" -storepass "$STORE_PASS" 2>/dev/null)" || {
    echo "ERROR: Failed to read keystore or alias '$EXPECTED_ALIAS' in $ks_file" >&2
    return 1
  }
  printf '%s\n' "$out" | awk -F'SHA256:' '/SHA256:/ {gsub(/[[:space:]]/, "", $2); print toupper($2); exit}'
}

PRIMARY_SHA256="$(extract_sha256 "$PRIMARY_KEYSTORE")"
BACKUP_SHA256="$(extract_sha256 "$BACKUP_KEYSTORE")"

if [[ "$PRIMARY_SHA256" != "$EXPECTED_SHA256" ]]; then
  echo "ERROR: Primary keystore SHA-256 mismatch! Expected $EXPECTED_SHA256, got $PRIMARY_SHA256" >&2
  exit 1
fi
if [[ "$BACKUP_SHA256" != "$EXPECTED_SHA256" ]]; then
  echo "ERROR: Backup keystore SHA-256 mismatch! Expected $EXPECTED_SHA256, got $BACKUP_SHA256" >&2
  exit 1
fi

echo "[Backup-Check] Primary keystore verified: $PRIMARY_KEYSTORE"
echo "[Backup-Check] Backup keystore verified:  $BACKUP_KEYSTORE"
echo "[Backup-Check] Alias '$EXPECTED_ALIAS' SHA-256 match confirmed: $EXPECTED_SHA256"
