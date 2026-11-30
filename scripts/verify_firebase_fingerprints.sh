#!/usr/bin/env bash
set -euo pipefail

# Sathi Chat — Firebase Keystore Fingerprint & google-services.json Verifier
# Matches signingConfigs in app/build.gradle.kts and app/google-services.json.

PROJECT_ID="${FIREBASE_PROJECT_ID:-gen-lang-client-0838229723}"
PACKAGE_NAME="${ANDROID_PACKAGE_NAME:-com.aistudio.sathichat.xkpzqm}"
FIREBASE_APP_ID="${FIREBASE_ANDROID_APP_ID:-1:639318823150:android:9b8d3406c5d276493d63ff}"
GOOGLE_SERVICES_JSON="${GOOGLE_SERVICES_JSON:-app/google-services.json}"

DEBUG_KEYSTORE="${DEBUG_KEYSTORE:-debug.keystore}"
DEBUG_ALIAS="${DEBUG_ALIAS:-androiddebugkey}"
DEBUG_STORE_PASS="${DEBUG_STORE_PASS:-android}"
DEBUG_KEY_PASS="${DEBUG_KEY_PASS:-android}"

RELEASE_KEYSTORE="${KEYSTORE_PATH:-my-upload-key.jks}"
RELEASE_ALIAS="${RELEASE_KEY_ALIAS:-upload}"
RELEASE_STORE_PASS="${STORE_PASSWORD:-}"
RELEASE_KEY_PASS="${KEY_PASSWORD:-}"

SYNC_MODE=0
OFFLINE_MODE=0

usage() {
  cat <<EOF
Usage: $(basename "$0") [--sync] [--offline]

Verifies that Debug and Release keystore SHA-1 and SHA-256 fingerprints match:
  1. Firebase Console Android App ($PACKAGE_NAME / $FIREBASE_APP_ID)
  2. $GOOGLE_SERVICES_JSON certificate_hash entries (SHA-1)

Options:
  --sync     Register missing Debug/Release SHA-1 and SHA-256 hashes in Firebase
             and re-download $GOOGLE_SERVICES_JSON via Firebase CLI.
  --offline  Skip Firebase Console API calls; check local keystores vs $GOOGLE_SERVICES_JSON only.
  -h, --help Show this help message.

Environment variables (aligned with app/build.gradle.kts):
  KEYSTORE_PATH   Path to release keystore (default: my-upload-key.jks)
  STORE_PASSWORD  Release keystore password
  KEY_PASSWORD    Release key password (defaults to STORE_PASSWORD if omitted)
  RELEASE_KEY_ALIAS Release key alias (default: upload)
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --sync)
      SYNC_MODE=1
      shift
      ;;
    --offline)
      OFFLINE_MODE=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 2
      ;;
  esac
done

require_cmd() {
  if ! command -v "$1" >/dev/null 2>&1; then
    echo "Error: required command '$1' not found in PATH." >&2
    exit 1
  fi
}

require_cmd keytool
require_cmd python3

normalize_hash() {
  echo "$1" | tr -d ':' | tr -d '[:space:]' | tr '[:upper:]' '[:lower:]'
}

extract_fingerprints() {
  local keystore="$1"
  local alias="$2"
  local store_pass="$3"
  local key_pass="$4"

  local output
  if [[ -n "$key_pass" ]]; then
    output="$(keytool -list -v -keystore "$keystore" -alias "$alias" -storepass "$store_pass" -keypass "$key_pass" 2>&1)"
  else
    output="$(keytool -list -v -keystore "$keystore" -alias "$alias" -storepass "$store_pass" 2>&1)"
  fi

  local sha1 sha256
  sha1="$(echo "$output" | awk '/SHA1:|SHA-1:/ {print $NF; exit}')"
  sha256="$(echo "$output" | awk '/SHA256:|SHA-256:/ {print $NF; exit}')"

  if [[ -z "$sha1" || -z "$sha256" ]]; then
    echo "Error: Failed to extract SHA-1 / SHA-256 from '$keystore' (alias '$alias')." >&2
    echo "$output" >&2
    return 1
  fi

  echo "${sha1}|${sha256}"
}

echo "=== Sathi Chat Fingerprint Audit ==="
echo "Firebase Project : $PROJECT_ID"
echo "Android Package  : $PACKAGE_NAME"
echo "Firebase App ID  : $FIREBASE_APP_ID"
echo "Config File      : $GOOGLE_SERVICES_JSON"
echo

# 1. Debug keystore
if [[ ! -f "$DEBUG_KEYSTORE" && -f "debug.keystore.base64" ]]; then
  echo "Decoding debug.keystore from debug.keystore.base64..."
  base64 -d debug.keystore.base64 > "$DEBUG_KEYSTORE"
fi

DEBUG_SHA1=""
DEBUG_SHA256=""
if [[ -f "$DEBUG_KEYSTORE" ]]; then
  IFS='|' read -r DEBUG_SHA1 DEBUG_SHA256 <<< "$(extract_fingerprints "$DEBUG_KEYSTORE" "$DEBUG_ALIAS" "$DEBUG_STORE_PASS" "$DEBUG_KEY_PASS")"
  echo "[Debug Keystore: $DEBUG_KEYSTORE | alias: $DEBUG_ALIAS]"
  echo "  SHA-1  : $DEBUG_SHA1"
  echo "  SHA-256: $DEBUG_SHA256"
else
  echo "[Debug Keystore] NOT FOUND ($DEBUG_KEYSTORE)"
fi
echo

# 2. Release keystore
RELEASE_SHA1=""
RELEASE_SHA256=""
if [[ -f "$RELEASE_KEYSTORE" ]]; then
  if [[ -z "$RELEASE_STORE_PASS" && -t 0 ]]; then
    read -r -s -p "Enter release keystore password for $RELEASE_KEYSTORE: " RELEASE_STORE_PASS
    echo
  fi
  if [[ -z "$RELEASE_KEY_PASS" ]]; then
    RELEASE_KEY_PASS="$RELEASE_STORE_PASS"
  fi
  if [[ -z "$RELEASE_STORE_PASS" ]]; then
    echo "[Release Keystore: $RELEASE_KEYSTORE] Found, but STORE_PASSWORD is not set; skipping extraction."
  else
    IFS='|' read -r RELEASE_SHA1 RELEASE_SHA256 <<< "$(extract_fingerprints "$RELEASE_KEYSTORE" "$RELEASE_ALIAS" "$RELEASE_STORE_PASS" "$RELEASE_KEY_PASS")"
    echo "[Release Keystore: $RELEASE_KEYSTORE | alias: $RELEASE_ALIAS]"
    echo "  SHA-1  : $RELEASE_SHA1"
    echo "  SHA-256: $RELEASE_SHA256"
  fi
else
  echo "[Release Keystore] Not present at '$RELEASE_KEYSTORE' (set KEYSTORE_PATH / STORE_PASSWORD / KEY_PASSWORD to verify release signing key)."
fi
echo

# 3. Inspect app/google-services.json
if [[ ! -f "$GOOGLE_SERVICES_JSON" ]]; then
  echo "Error: $GOOGLE_SERVICES_JSON not found." >&2
  exit 1
fi

GS_HASHES="$(python3 - "$GOOGLE_SERVICES_JSON" "$PACKAGE_NAME" "$FIREBASE_APP_ID" <<'PY'
import json, sys

path, pkg, app_id = sys.argv[1:4]
with open(path, "r", encoding="utf-8") as f:
    data = json.load(f)

hashes = []
matched_client = False
for client in data.get("client", []):
    ci = client.get("client_info", {})
    aci = ci.get("android_client_info", {})
    if aci.get("package_name") == pkg or ci.get("mobilesdk_app_id") == app_id:
        matched_client = True
        for oauth in client.get("oauth_client", []):
            if oauth.get("client_type") == 1:
                h = oauth.get("android_info", {}).get("certificate_hash", "")
                if h:
                    hashes.append(h.lower())

if not matched_client:
    print(f"MISSING_CLIENT", file=sys.stderr)
    sys.exit(1)

print("\n".join(sorted(set(hashes))))
PY
)"

echo "[$GOOGLE_SERVICES_JSON certificate_hash entries for $PACKAGE_NAME (SHA-1 only)]"
if [[ -z "$GS_HASHES" ]]; then
  echo "  (none)"
else
  while IFS= read -r h; do
    echo "  $h"
  done <<< "$GS_HASHES"
fi
echo

MISSING_LOCAL=0

check_in_gs() {
  local label="$1"
  local sha1="$2"
  if [[ -z "$sha1" ]]; then
    return 0
  fi
  local norm
  norm="$(normalize_hash "$sha1")"
  if echo "$GS_HASHES" | grep -qx "$norm"; then
    echo "  OK   $label SHA-1 ($norm) is present in $GOOGLE_SERVICES_JSON"
  else
    echo "  MISS $label SHA-1 ($norm) is MISSING from $GOOGLE_SERVICES_JSON"
    MISSING_LOCAL=1
  fi
}

echo "[Local Keystore vs $GOOGLE_SERVICES_JSON Check]"
check_in_gs "Debug" "$DEBUG_SHA1"
check_in_gs "Release" "$RELEASE_SHA1"
echo

# 4. Firebase Console verification / sync
if [[ "$OFFLINE_MODE" -eq 1 ]]; then
  echo "Offline mode requested; skipping Firebase Console check."
  exit "$MISSING_LOCAL"
fi

if ! command -v firebase >/dev/null 2>&1; then
  echo "Firebase CLI ('firebase') not found. Install firebase-tools and run 'firebase login' to verify SHA-256 and Console entries."
  exit "$MISSING_LOCAL"
fi

echo "[Firebase Console Check ($PROJECT_ID / $FIREBASE_APP_ID)]"
CONSOLE_OUTPUT=""
if ! CONSOLE_OUTPUT="$(firebase apps:android:sha:list "$FIREBASE_APP_ID" --project "$PROJECT_ID" 2>&1)"; then
  echo "Could not query Firebase Console (ensure 'firebase login' has access to project '$PROJECT_ID'):"
  echo "$CONSOLE_OUTPUT"
  exit 1
fi

echo "$CONSOLE_OUTPUT"
echo

CONSOLE_HASHES="$(echo "$CONSOLE_OUTPUT" | grep -Eo '[0-9a-fA-F]{40}|[0-9a-fA-F]{64}|([0-9a-fA-F]{2}:){19}[0-9a-fA-F]{2}|([0-9a-fA-F]{2}:){31}[0-9a-fA-F]{2}' | tr -d ':' | tr '[:upper:]' '[:lower:]' | sort -u || true)"

MISSING_CONSOLE_HASHES=()
check_in_console() {
  local label="$1"
  local kind="$2"
  local raw="$3"
  if [[ -z "$raw" ]]; then
    return 0
  fi
  local norm
  norm="$(normalize_hash "$raw")"
  if echo "$CONSOLE_HASHES" | grep -qx "$norm"; then
    echo "  OK   $label $kind ($raw) is registered in Firebase Console"
  else
    echo "  MISS $label $kind ($raw) is NOT registered in Firebase Console"
    MISSING_CONSOLE_HASHES+=("$norm")
  fi
}

check_in_console "Debug" "SHA-1" "$DEBUG_SHA1"
check_in_console "Debug" "SHA-256" "$DEBUG_SHA256"
check_in_console "Release" "SHA-1" "$RELEASE_SHA1"
check_in_console "Release" "SHA-256" "$RELEASE_SHA256"
echo

if [[ "$SYNC_MODE" -eq 1 ]]; then
  if [[ "${#MISSING_CONSOLE_HASHES[@]}" -gt 0 ]]; then
    for h in "${MISSING_CONSOLE_HASHES[@]}"; do
      echo "Registering missing hash in Firebase Console: $h"
      firebase apps:android:sha:create "$FIREBASE_APP_ID" "$h" --project "$PROJECT_ID"
    done
  fi
  echo "Refreshing $GOOGLE_SERVICES_JSON from Firebase Console..."
  firebase apps:sdkconfig ANDROID "$FIREBASE_APP_ID" --project "$PROJECT_ID" -o "$GOOGLE_SERVICES_JSON"
  echo "Updated $GOOGLE_SERVICES_JSON successfully. Re-running offline verification..."
  exec "$0" --offline
fi

if [[ "${#MISSING_CONSOLE_HASHES[@]}" -gt 0 || "$MISSING_LOCAL" -ne 0 ]]; then
  echo "Mismatch detected. Re-run with '--sync' after 'firebase login' to register missing fingerprints and update $GOOGLE_SERVICES_JSON."
  exit 1
fi

echo "All checked Debug/Release fingerprints match Firebase Console and $GOOGLE_SERVICES_JSON."
