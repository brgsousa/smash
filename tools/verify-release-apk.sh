#!/usr/bin/env bash
# O certificado é público. A keystore e as senhas são privadas.
set -euo pipefail
APK="${1:?Uso: verify-release-apk.sh APK [apksigner]}"
APKSIGNER="${2:-apksigner}"
EXPECTED=8780a9af07b6035c44f46fd8e1650580edad44bf99da96804630aa66c5928cf8
REPORT="$(LC_ALL=C "$APKSIGNER" verify --verbose --print-certs "$APK")"
CERT="$(printf '%s\n' "$REPORT" | awk -F ': ' '/Signer #1 certificate SHA-256 digest:/{print tolower($2)}')"
COUNT="$(printf '%s\n' "$REPORT" | awk -F ': ' '/Number of signers:/{print $2}')"
[[ "$CERT" == "$EXPECTED" && "$COUNT" == 1 ]] || {
  echo "APK recusado: não possui o certificado oficial único do Smash." >&2
  exit 1
}
echo "APK verificado: assinatura oficial do Smash."
