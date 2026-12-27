#!/usr/bin/env bash
# Desktop/iOS usam PCM nativo; APK usa diretamente os Vorbis compactos.
# Sem FFmpeg a compilação continua com a trilha legada, sem Internet.
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ $# != 1 ]]; then echo "Uso: preparar_trilhas.sh DIRETORIO_DESTINO" >&2; exit 1; fi
dest="$1"
mkdir -p "$dest"
# Remove somente saídas de conversão conhecidas, para não usar faixas antigas.
for n in 1 2 3; do rm -f "$dest/musica_$n.wav"; done
cp app/src/main/res/raw/*.wav "$dest/"
if ! command -v ffmpeg >/dev/null 2>&1; then
    echo "FFmpeg ausente: usando somente trilha legada no desktop/iOS." >&2
    exit 0
fi
for n in 1 2 3; do
    src="app/src/main/res/raw/musica_$n.ogg"
    if [[ -f "$src" ]]; then
        ffmpeg -hide_banner -loglevel error -y -i "$src" -ar 22050 -ac 2 -c:a pcm_s16le "$dest/musica_$n.wav"
    fi
done
