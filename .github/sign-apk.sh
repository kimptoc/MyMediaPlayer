#!/usr/bin/env bash
# Usage: sign-apk.sh <input.apk> <output.apk>
# Re-signs a debug APK with the key in SIGNING_KEYSTORE_BASE64, so that each download can update
# the installed app without uninstalling it. The key is a base64-encoded Android debug keystore,
# which always has the alias and password below: only the file itself is secret.
set -euo pipefail

input=$1 output=$2
alias=androiddebugkey
export KEYSTORE_PASSWORD=android

keystore="$(mktemp)"
trap 'rm -f "$keystore"' EXIT
if ! printf '%s' "$SIGNING_KEYSTORE_BASE64" | base64 --decode --ignore-garbage > "$keystore" ||
  ! keytool -list -keystore "$keystore" -storepass:env KEYSTORE_PASSWORD -alias "$alias" > /dev/null; then
  echo "::error::The SIGNING_KEYSTORE_BASE64 secret isn't a base64-encoded Android debug keystore. See the README."
  exit 1
fi

apksigner="$(find "$ANDROID_HOME/build-tools" -name apksigner -type f | sort -V | tail -n 1)"
"$apksigner" sign --ks "$keystore" --ks-key-alias "$alias" \
  --ks-pass env:KEYSTORE_PASSWORD --key-pass env:KEYSTORE_PASSWORD \
  --v4-signing-enabled false --out "$output" "$input"
"$apksigner" verify --print-certs "$output"
