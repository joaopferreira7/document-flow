# Brief da página

## Abertura (29/12/2026)

Ideia escolhida pelo João: **a tela puxa os papéis**. Substitui a animação em 3D; o jogo, a fila e o resto continuam.

| Cena | O que vê | Sem ler, entende |
|---|---|---|
| Primeira tela | Nome gigante, a tela de uma organização nova ("Comece pelos documentos") e os três papéis na frente | Papéis vão para dentro de um sistema |
| Os papéis entram | Cada papel voa, encolhe e vira o valor da sua coluna; o fundo ganha a cor dele e o valor aparece gigante | Três documentos, três valores diferentes |
| **O erro (pico)** | R$ 1.500,00 é circulado, o fundo fica vermelho e a tela mostra as 4 divergências | Algo está errado, e o sistema achou |
| A tela pousa | A mesma tela abre a divergência e segue até a seção seguinte | O erro tem nome e valor |
| Jogo | Os papéis saem da tela e se espalham na mesa. No celular eles já estão no lugar | Agora é a sua vez |

Regras: as fotos são das telas de verdade (`landing/telas/capturar.mjs`), só com valores do exemplo. Vermelho só para o erro. O fundo que muda de cor é a marca desta página. Sem JavaScript ou com movimento reduzido, a mesma história aparece parada e na ordem.

## A metade depois do jogo

Alcance: tudo que vem depois do jogo dos quatro erros em `landing/site/`. O jogo, a paleta e a fonte ficam como estão. As telas em `/app` não entram.

## As sete respostas

1. **O que é e para quem.** Apresentação do DocumentFlow, projeto de portfólio de back-end. Quem visita: recrutadores e quem contrata back-end. (Já estava em `design-package.md`.)
2. **Vibe.** Escritório, papel carbono, carimbo, cor chapada, humor seco. Referências de fora: talão de três vias, impressora matricial, quadro de força. (Derivado do visual atual, a validar.)
3. **Caminho.** Entende o erro (abertura e jogo) → vê o caminho do arquivo → tenta quebrar o sistema → descobre que foi uma escolha → confere que está pronto → abre o projeto. (Proposta, a validar.)
4. **O que precisa acreditar no final.** "Este dev pensa no que pode dar errado e protege contra isso." (Escolha do João.)
5. **Energia e pico.** O pico é derrubar a fila. (Escolha do João.)
6. **O que nenhuma outra página faz.** O visitante puxa o plugue da fila na hora que quiser, e os papéis não se perdem. (Proposta, a validar.)
7. **Materiais.** Textos atuais, `carimbo.webp`, vídeo de 27 s, fonte Archivo, imagem final em 3D. Nenhuma imagem nova.

## Jornada

| # | Cena | O que vê | O que sente | O que passa a acreditar | Energia |
|---|---|---|---|---|---|
| 0 | Abertura e jogo | A tela puxa os papéis, quatro erros | Curiosidade | O problema é real | alta |
| 1 | Formulário contínuo | A rolagem imprime os cinco passos, linha por linha, como numa matricial. O vídeo de 27 s fica no fim desta folha, onde já está | Calma, ordem | O caminho é simples de seguir | média |
| 2 | **Derrube a fila (pico)** | Notas entram e ficam no banco; pela fila passa só um aviso com o id. O plugue sai, os avisos param, as notas continuam chegando e sendo guardadas; o plugue volta e todas terminam processadas | Tensão, depois alívio | Ele pensou na falha antes de ela acontecer | máxima |
| 3 | Decisões | A alternativa aparece escrita e a rolagem risca de vermelho; a escolha fica | Clareza | Nada ali foi por acaso | baixa |
| 4 | Fases | A folha rosa com as onze fases é destacada do talão inteira, num gesto só, já com os vistos | Satisfação | Ele termina o que começa | média |
| 5 | Perguntas | Texto parado, abre e fecha | Descanso | Não há nada escondido | mínima |
| 6 | Fechamento (já existe) | "O projeto está aberto. Pode conferir." | Vontade de abrir | | resolvida |

## O pico

Cena presa de cerca de cinco telas, com o banco no centro. Quatro notas chegam com a rolagem, e **o papel nunca sai do banco**: um aviso pequeno, só com o id, vai pela fila até quem processa, e então a nota ganha a marca de processada. A primeira passa com tudo ligado, para mostrar o normal. O plugue sai, a tela escurece do azul para o tinta; as três seguintes são aceitas e guardadas, mas nenhum aviso parte. O plugue volta, os avisos saem e as três terminam processadas.

A cena é baseada no teste `PipelineIT.nothingIsLostWhileTheBrokerIsDown`: ele para o RabbitMQ, envia três notas, confere que ficaram guardadas e que todas terminam processadas quando a fila volta. O teste não garante a ordem entre elas, então a página não promete ordem. A cena termina com o nome do teste e o link para o código. Nada de número inventado.

O `carimbo.webp` diz "não confere" e não serve aqui: a marca de processada é texto.

## Movimento-assinatura: o plugue é seu

O plugue sai sozinho com a rolagem, mas o visitante pode arrancar ou religar quando quiser, com mouse, dedo ou teclado. A cena é sempre calculada a partir da rolagem e do momento em que o plugue saiu e voltou, então rolar para trás também funciona. Se ninguém religar, ela religa sozinha antes do fim. O clique responde na hora, mesmo sem rolar.

## Limites

- A política de segurança da Vercel bloqueia script dentro do HTML: o código da cena fica num arquivo próprio.
- Sem JavaScript e com movimento reduzido, todo o conteúdo aparece parado e na ordem.
- Textos atuais ficam. Texto novo só o da cena da fila.
