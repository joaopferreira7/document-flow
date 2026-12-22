# Vídeo do DocumentFlow

27 segundos, 1920×1080, 30 quadros por segundo. O `index.html` é o vídeo inteiro: o HyperFrames abre essa página e grava quadro a quadro.

```bash
npm run dev      # prévia no navegador
npm run check    # confere textos, tempos e sobreposições
npm run render   # gera o MP4
```

Defina `HYPERFRAMES_NO_TELEMETRY=1` para não enviar dados de uso.

- Os números vêm de `samples/`: nota 1042, pedido PC-2026-0042 e três pagamentos. Os 18 códigos vêm de `RuleCode.java`.
- As telas repetem a marcação e o CSS de `web/`. Se a tela mudar, atualize aqui.
- A abertura é uma nota em 3D feita no Blender 5.3 (`assets/abertura.webm`, com fundo transparente). Ela para com o total sobre o "R$ 1.000,00" do título.
- A trilha foi sintetizada por código, sem áudio de terceiros. `trilha.json` guarda os tempos e volumes de cada som.
- O arquivo final fica em `landing/site/assets/documentflow.mp4`. O original sem compressão extra fica em `landing/review/`, fora do git.

## Refazer a abertura

1. `python abertura/gerar-nota.py` escreve `nota.html` e `verso.html`, as duas faces do papel.
2. Capture as duas em 1000×1414 com escala 5, como `nota.png` e `verso.png`, em uma pasta de trabalho.
3. `blender -b -P abertura/cena.py -- PASTA` monta a cena e grava `abertura.blend`.
4. `blender -b PASTA/abertura.blend -a` renderiza os 90 quadros em `PASTA/q`.
5. `ffmpeg -framerate 30 -i PASTA/q/%04d.png -vf "scale=out_color_matrix=bt709:out_range=tv,format=yuva420p" -c:v libvpx-vp9 -crf 14 -b:v 0 -colorspace bt709 -color_primaries bt709 -color_trc bt709 assets/abertura.webm`

Se o título ou o total da nota mudarem de lugar, meça de novo `CENTER` em `cena.py`.
