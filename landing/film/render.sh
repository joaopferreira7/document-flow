#!/usr/bin/env bash
# Filme completo, do papel ao WebP: render.sh <pasta de trabalho>. Precisa de Blender 5, FFmpeg, Chrome e placa NVIDIA.
set -euo pipefail; cd "$(dirname "$0")"
W="$1"; B="${BLENDER:-/c/Program Files/Blender Foundation/Blender 5.3/blender.exe}"; C="${CHROME:-/c/Program Files/Google/Chrome/Application/chrome.exe}"
HERE="$(pwd -W 2>/dev/null || pwd)"; mkdir -p "$W/tex"
for p in pedido nota pagamento carimbo; do
  "$C" --headless=new --disable-gpu --hide-scrollbars --user-data-dir="$W/chrome" --default-background-color=00000000 --virtual-time-budget=2000 \
    --window-size=1600,$([ $p = carimbo ] && echo 700 || echo 2000) --screenshot="$W/tex/$p.png" "file:///$HERE/papers.html#$p" 2>/dev/null
done
for s in wide tall; do
  "$B" -b --python scene.py -- "$W/tex" "$W/full-$s" $s 0-173 96 100 > "$W/full-$s.log" 2>&1
  "$B" -b --python scene.py -- "$W/tex" "$W/full-$s" $s 999 192 100 >> "$W/full-$s.log" 2>&1
  out=../site/assets/film/$s; mkdir -p "$out"; rm -f "$out"/*.webp
  ls "$W/full-$s"/*.png | xargs -P 8 -I{} sh -c 'ffmpeg -v error -y -i "$1" -c:v libwebp -quality 74 -compression_level 6 -preset picture "$2/$(basename "$1" .png).webp"' _ {} "$out"
done
du -sh ../site/assets/film/*
