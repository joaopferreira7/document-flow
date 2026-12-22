#!/usr/bin/env bash
# Prova rápida: preview.sh <pasta de trabalho> <wide|tall> <quadros>
set -euo pipefail; cd "$(dirname "$0")"
B="${BLENDER:-/c/Program Files/Blender Foundation/Blender 5.3/blender.exe}"; O="$1/p-$2"; rm -rf "$O"
"$B" -b --python scene.py -- "$1/tex" "$O" "$2" "$3" 48 50 > "$1/p-$2.log" 2>&1; ! grep -E 'Traceback|Error:' "$1/p-$2.log"
(cd "$O"; for f in *.png; do echo "file '$f'"; done > l.txt; n=$([ "$2" = tall ] && echo 6x2 || echo 3x4); w=$([ "$2" = tall ] && echo 320 || echo 640)
ffmpeg -v error -y -f concat -i l.txt -vf "scale=$w:-1,tile=$n" -frames:v 1 "../p-$2.png")
