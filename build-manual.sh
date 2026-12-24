#!/bin/bash
# S.M.A.S.H. - build manual sem Gradle (usa apenas o Android SDK local).
# Uso: ./build-manual.sh
# Saida: smash-v1.9.apk (assinado com a chave debug padrao)
set -e
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
if [[ -z "$ANDROID_HOME$ANDROID_SDK_ROOT" && ! -d "$SDK" ]]; then SDK="$HOME/android-sdk"; fi
BT="$SDK/build-tools/${ANDROID_BUILD_TOOLS_VERSION:-34.0.0}"
PLAT="$SDK/platforms/android-34/android.jar"
if [[ -n "$JAVA_HOME" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
for tool in java javac keytool zip "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner"; do
  command -v "$tool" >/dev/null || { echo "Ferramenta ausente: $tool" >&2; exit 1; }
done
[[ -f "$PLAT" ]] || { echo "Plataforma Android ausente: $PLAT" >&2; exit 1; }

rm -rf build/manual
mkdir -p build/manual/compiled build/manual/gen build/manual/classes build/manual/dex

# Sem Gradle, o aapt2 precisa do pacote no manifesto intermediário.
sed 's/<manifest /<manifest package="com.bruno.smash" /' app/src/main/AndroidManifest.xml > build/manual/AndroidManifest.xml

"$BT/aapt2" compile --dir app/src/main/res -o build/manual/compiled.zip
"$BT/aapt2" link -o build/manual/app-unsigned.apk -I "$PLAT" \
  --manifest build/manual/AndroidManifest.xml build/manual/compiled.zip \
  --auto-add-overlay --java build/manual/gen \
  --version-code 10 --version-name 1.9 --min-sdk-version 24 --target-sdk-version 34

javac -encoding UTF-8 --release 11 -cp "$PLAT" -d build/manual/classes \
  build/manual/gen/com/bruno/smash/R.java \
  app/src/main/java/com/bruno/smash/*.java

"$BT/d8" --lib "$PLAT" --min-api 24 --output build/manual/dex \
  $(find build/manual/classes -name "*.class")

cp build/manual/app-unsigned.apk build/manual/app.apk
(cd build/manual/dex && zip -q ../app.apk classes.dex)
"$BT/zipalign" -f 4 build/manual/app.apk build/manual/app-aligned.apk

mkdir -p ~/.android
if [ ! -f ~/.android/debug.keystore ]; then
  keytool -genkeypair -keystore ~/.android/debug.keystore -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android \
    -dname "CN=Android Debug,O=Android,C=US"
fi
"$BT/apksigner" sign --ks ~/.android/debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out build/manual/app-signed.apk build/manual/app-aligned.apk

"$BT/apksigner" verify build/manual/app-signed.apk
cp build/manual/app-signed.apk smash-v1.9.apk
echo "OK: $(ls -lh smash-v1.9.apk | awk '{print $5, $9}')"
echo "Assinatura verificada."
