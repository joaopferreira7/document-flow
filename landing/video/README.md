# Vídeo do DocumentFlow

27 segundos, 1920×1080, 30 quadros por segundo. O `index.html` é o vídeo inteiro: o HyperFrames abre essa página e grava quadro a quadro.

```bash
npm run dev      # prévia no navegador
npm run check    # confere textos, tempos e sobreposições
npm run render   # gera o MP4
```

Defina `HYPERFRAMES_NO_TELEMETRY=1` para não enviar dados de uso.

- Os números vêm de `samples/`: nota 1042, pedido PC-2026-0042 e três pagamentos.
- As cenas em 3D eram as da abertura antiga da página, com o tempo do vídeo (`pose_video` em `../film/scene.py`). O resultado são três clipes: `assets/papeis.mp4`, `assets/carimbo.mp4` e `assets/final.mp4`.
- As telas repetem a marcação e o CSS de `web/`. Se a tela mudar, atualize aqui.
- A trilha foi sintetizada por código, sem áudio de terceiros. `trilha.json` guarda os tempos e volumes de cada som; o carimbo bate em 20,03 s.
- O arquivo final fica em `landing/site/assets/documentflow.mp4`. O original sem compressão extra fica em `landing/review/`, fora do git.

## Refazer as cenas em 3D

1. `../film/render.sh PASTA` gera as texturas dos papéis em `PASTA/tex` (e refaz também a imagem do fechamento da página).
2. `./cenas.sh PASTA` renderiza as cenas e escreve os três clipes.

Se mudar um tempo em `pose_video`, mude também em `index.html` e em `trilha.json`.
