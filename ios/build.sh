#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
core=app/src/main/java/com/bruno/smash
sources=("$core"/{Game,Score,Net,NetworkDiagnostic,Nickname,MainActivity,ArenaScene}.java desktop/graphics/{Color,Shader}.java
    ios/src/android/{graphics,view}/*.java ios/src/com/bruno/smash/*.java)
work=build/ios
mkdir -p "$work"
javac --release 11 -encoding UTF-8 -d "$work/check" "${sources[@]}"
javac --release 11 -encoding UTF-8 -cp "$work/check" -d "$work/check" ios/tests/IosPathRegression.java
java -cp "$work/check" android.graphics.IosPathRegression
if [[ ${1:-} == --check ]]; then exit 0; fi
dist="$PWD/build/j2objc/dist"
out=$(mktemp -d "$PWD/$work/build.XXXXXX")
app="$out/Payload/SMASH.app"
mkdir -p "$app" "$out/src"
"$dist/j2objc" -encoding UTF-8 -use-arc -d "$out/src" "${sources[@]}"
sdk=$(xcrun --sdk iphoneos --show-sdk-path)
xcrun --sdk iphoneos clang -isysroot "$sdk" -arch arm64 -miphoneos-version-min=16.0 \
    -fobjc-arc -include UIKit/UIKit.h -include AVFoundation/AVFoundation.h -I"$out/src" -I"$dist/include" -L"$dist/lib/iphone" -L"$dist/lib" ios/main.m \
    "$out"/src/{android/graphics,android/view,com/bruno/smash}/*.m \
    -ljre_emul -liconv -lz -lc++ -framework Security -framework Foundation \
    -framework UIKit -framework CoreGraphics -framework QuartzCore -framework AVFoundation \
    -o "$app/SMASH"
cp app/src/main/res/drawable-nodpi/*.png "$app/"
bash tools/preparar_trilhas.sh "$app"
version=$(sed -n 's/.*String VERSION = "\([^"]*\)".*/\1/p' "$core/Game.java")
code=$(sed -n 's/.*int VERSION_CODE = \([0-9]*\);/\1/p' "$core/Game.java")
python3 ios/metadata.py "$app" "$version" "$code"
plutil -lint "$app/Info.plist"
(cd "$out" && zip -qr "smash-v$version.ipa" Payload)
mv "$out/smash-v$version.ipa" "$work/"
