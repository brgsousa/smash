#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir "$tmp/classes"
sed 's/static final boolean DESKTOP = true;/static final boolean DESKTOP = false;/' desktop/Platform.java > "$tmp/Platform.java"
src=app/src/main/java/com/bruno/smash
mapfile -t desktop < <(find desktop -maxdepth 1 -name '*.java' ! -name Platform.java)
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$tmp/classes" "$tmp/Platform.java" "${desktop[@]}" desktop/graphics/*.java "$src"/{Game,Net,NetworkDiagnostic,Nickname,Score,MainActivity,ArenaScene,ArenaModels}.java tools/{DesktopRegression,TouchCountdownRegression}.java
java -Djava.awt.headless=true -cp "$tmp/classes:app/src/main/res" com.bruno.smash.TouchCountdownRegression
