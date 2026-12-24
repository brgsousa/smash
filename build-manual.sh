#!/usr/bin/env bash
# S.M.A.S.H. - build manual sem Gradle; release sempre com o certificado oficial.
# SMASH_DEBUG_BUILD=1 gera somente uma variante local, incompatível com o release.
set -euo pipefail
cd "$(dirname "$0")"

# Impressão digital pública do certificado da versão 2.0 publicada.
EXPECTED_CERT=8780a9af07b6035c44f46fd8e1650580edad44bf99da96804630aa66c5928cf8
DEBUG="${SMASH_DEBUG_BUILD:-0}"
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
if [[ "$DEBUG" == 1 ]]; then
  echo "Build de depuração: não é compatível com atualizações do release." >&2
else
  export SMASH_KEYSTORE="${SMASH_KEYSTORE:-$HOME/chaves/smash-signing-key.p12}"
  export SMASH_KEY_ALIAS="${SMASH_KEY_ALIAS:-smash}"
  [[ -f "$SMASH_KEYSTORE" ]] || { echo "Chave oficial ausente. Configure SMASH_KEYSTORE; nenhuma chave substituta será gerada." >&2; exit 1; }
  if [[ -z "${SMASH_STORE_PASS:-}" ]]; then
    if [[ -t 0 ]]; then read -rs -p "Senha da chave oficial: " SMASH_STORE_PASS; echo
    else echo "Defina SMASH_STORE_PASS em um ambiente seguro." >&2; exit 1; fi
  fi
  export SMASH_STORE_PASS
  export SMASH_KEY_PASS="${SMASH_KEY_PASS:-$SMASH_STORE_PASS}"
  CERT="$(keytool -exportcert -keystore "$SMASH_KEYSTORE" -alias "$SMASH_KEY_ALIAS" \
    -storepass:env SMASH_STORE_PASS | sha256sum | awk '{print $1}')"
  [[ "$CERT" == "$EXPECTED_CERT" ]] || { echo "Certificado incompatível com o release oficial do Smash. Build cancelado." >&2; exit 1; }
  echo "Certificado oficial confirmado."
fi
if [[ "${1:-}" == --check-key ]]; then
  [[ "$DEBUG" != 1 ]] || exit 1
  exit 0
fi

SRC=app/src/main/java/com/bruno/smash/Game.java
VERSION=$(sed -n 's/.*String VERSION = "\([^"]*\)".*/\1/p' "$SRC")
CODE=$(sed -n 's/.*int VERSION_CODE = \([0-9]*\);/\1/p' "$SRC")
[[ "$VERSION" =~ ^[0-9]+(\.[0-9]+)+$ && "$CODE" =~ ^[0-9]+$ ]] || { echo "Versão inválida." >&2; exit 1; }
grep -Eq "versionCode[[:space:]]+$CODE([[:space:]]|$)" app/build.gradle || { echo "versionCode do Gradle incompatível." >&2; exit 1; }
GRADLE_VERSION=$(sed -n "s/.*versionName '\([^']*\)'.*/\1/p" app/build.gradle)
[[ "$GRADLE_VERSION" == "$VERSION" ]] || { echo "versionName do Gradle incompatível." >&2; exit 1; }

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
if [[ -z "${ANDROID_HOME:-}${ANDROID_SDK_ROOT:-}" && ! -d "$SDK" ]]; then SDK="$HOME/android-sdk"; fi
BT="$SDK/build-tools/${ANDROID_BUILD_TOOLS_VERSION:-34.0.0}"
PLAT="$SDK/platforms/android-34/android.jar"
for tool in java javac keytool zip "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner"; do
  command -v "$tool" >/dev/null || { echo "Ferramenta ausente: $tool" >&2; exit 1; }
done
[[ -f "$PLAT" ]] || { echo "Plataforma Android ausente: $PLAT" >&2; exit 1; }

rm -rf build/manual
mkdir -p build/manual/compiled build/manual/gen build/manual/classes build/manual/dex

sed 's/<manifest /<manifest package="com.bruno.smash" /' app/src/main/AndroidManifest.xml > build/manual/AndroidManifest.xml
"$BT/aapt2" compile --dir app/src/main/res -o build/manual/compiled.zip
"$BT/aapt2" link -o build/manual/app-unsigned.apk -I "$PLAT" \
  --manifest build/manual/AndroidManifest.xml build/manual/compiled.zip \
  --auto-add-overlay --java build/manual/gen \
  --version-code "$CODE" --version-name "$VERSION" --min-sdk-version 24 --target-sdk-version 34
javac -encoding UTF-8 --release 11 -cp "$PLAT" -d build/manual/classes \
  build/manual/gen/com/bruno/smash/R.java \
  app/src/main/java/com/bruno/smash/*.java
"$BT/d8" --lib "$PLAT" --min-api 24 --output build/manual/dex \
  $(find build/manual/classes -name "*.class")
cp build/manual/app-unsigned.apk build/manual/app.apk
(cd build/manual/dex && zip -q ../app.apk classes.dex)
"$BT/zipalign" -f 4 build/manual/app.apk build/manual/app-aligned.apk

if [[ "$DEBUG" == 1 ]]; then
  mkdir -p ~/.android
  if [[ ! -f ~/.android/debug.keystore ]]; then
    keytool -genkeypair -keystore ~/.android/debug.keystore -alias androiddebugkey \
      -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android \
      -dname "CN=Android Debug,O=Android,C=US"
  fi
  "$BT/apksigner" sign --ks ~/.android/debug.keystore --ks-pass pass:android \
    --key-pass pass:android --out build/manual/app-signed.apk build/manual/app-aligned.apk
  OUT="smash-v$VERSION-debug.apk"
  "$BT/apksigner" verify build/manual/app-signed.apk
else
  "$BT/apksigner" sign --ks "$SMASH_KEYSTORE" --ks-key-alias "$SMASH_KEY_ALIAS" \
    --ks-pass env:SMASH_STORE_PASS --key-pass env:SMASH_KEY_PASS \
    --out build/manual/app-signed.apk build/manual/app-aligned.apk
  OUT="smash-v$VERSION.apk"
  bash tools/verify-release-apk.sh build/manual/app-signed.apk "$BT/apksigner"
fi
cp build/manual/app-signed.apk "$OUT"
echo "OK: $OUT"
