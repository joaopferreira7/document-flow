#!/usr/bin/env bash
# As três cenas em 3D do vídeo: cenas.sh <pasta de trabalho>. Precisa de Blender 5, FFmpeg e placa NVIDIA.
# Usa as texturas de <pasta>/tex, feitas por ../film/render.sh. Quadros parados são renderizados uma vez só.
set -euo pipefail; cd "$(dirname "$0")"
W="$1"; B="${BLENDER:-/c/Program Files/Blender Foundation/Blender 5.3/blender.exe}"
"$B" -b --python ../film/scene.py -- "$W/tex" "$W/vid" video 0-82,184-352,576-632,666-706 56 100 > "$W/vid.log" 2>&1
clip() { # nome, primeiro quadro, último quadro da cena, último do clipe; um quadro que falta repete o anterior
  local last=$2 f; : > "$W/$1.txt"
  for f in $(seq "$2" "$4"); do
    [ "$f" -le "$3" ] && [ -f "$W/vid/$(printf %03d "$f").png" ] && last=$f
    echo "file 'vid/$(printf %03d "$last").png'" >> "$W/$1.txt"
  done
  ffmpeg -v error -y -r 30 -f concat -safe 0 -i "$W/$1.txt" -vf "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p" \
    -c:v libx264 -preset slow -crf 19 -g 15 -colorspace bt709 -color_primaries bt709 -color_trc bt709 -movflags +faststart "assets/$1.mp4"
}
clip papeis 0 352 359; clip carimbo 576 632 683; clip final 666 706 809
