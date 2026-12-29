#!/usr/bin/env bash
# Compilação cruzada no Linux. Não requer Android SDK.
set -euo pipefail
cd "$(dirname "$0")"
src=app/src/main/java/com/bruno/smash
res=app/src/main/res
version=$(sed -n 's/.*String VERSION = "\([^"]*\)".*/\1/p' "$src/Game.java")
out=build/windows
pkg="$out/SMASH"
mkdir -p "$out"
rm -rf "$out/classes"
javac --release 17 -encoding UTF-8 -d "$out/classes" desktop/*.java desktop/graphics/*.java \
    "$src"/{Game,Net,NetworkDiagnostic,Nickname,Score,MainActivity,ArenaScene,ArenaModels}.java
mkdir -p "$pkg"
bash tools/preparar_trilhas.sh "$out/audio/raw"
jar --create --file "$pkg/smash.jar" --main-class com.bruno.smash.Platform \
    -C "$out/classes" . -C "$res" drawable-nodpi -C "$out/audio" raw
if [[ "${1:-}" == --jar ]]; then exit 0; fi

# Zulu OpenJDK x64 com os arquivos de licença originais.
jre=zulu17.70.201-ca-jre17.0.21.1-win_x64
sha=7ac4b62ed405c724dfd5731442f77a655d0bfc8dd3e92921702292280aa75f55
if [[ ! -f "$out/jre.zip" ]]; then
    curl -fL "https://cdn.azul.com/zulu/bin/$jre.zip" -o "$out/download.zip"
    mv "$out/download.zip" "$out/jre.zip"
fi
echo "$sha  $out/jre.zip" | sha256sum -c -
unzip -qo "$out/jre.zip" -d "$out"
rm -rf "$pkg/runtime"
mv "$out/$jre" "$pkg/runtime"
python3 -c 'from PIL import Image; Image.open("app/src/main/res/drawable-nodpi/ic_launcher.png").save("build/windows/smash.ico")'
echo '1 ICON "build/windows/smash.ico"' > "$out/icon.rc"
x86_64-w64-mingw32-windres "$out/icon.rc" -O coff -o "$out/icon.o"
x86_64-w64-mingw32-gcc -Os -s -municode -mwindows desktop/launcher.c "$out/icon.o" -o "$pkg/SMASH.exe"
cp desktop/LEIA-ME.txt "$pkg/"
archive="smash-v$version-windows-x64.zip"
(cd "$out"; rm -f "$archive"; zip -qr -1 "$archive" SMASH)
mv "$out/$archive" .
echo "OK: $archive"
