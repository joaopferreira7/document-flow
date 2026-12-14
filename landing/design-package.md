# Pacote de design: landing page do DocumentFlow

> **Revisão de 14/12/2026 (pedido do usuário):** paleta mais clara e azul (fundo #0A1A3D, painel #12295E, vidro #6CCBFF), destaque trocado de coral para âmbar #FFB13D, fonte trocada de Unbounded e IBM Plex para Geist e Geist Mono. No hero, as placas mostram linhas de documento e deixam rastro de luz, raios de luz vêm do alto, e o final virou três documentos de frente (Pedido PC-4471, Nota 8.812, Pagamento TED-0932) ligados por fios de luz. Um feixe passa conferindo e a linha do preço acende em âmbar. Os valores antigos citados abaixo valem só como histórico.

> Nível 1, **animado em código** (desvio da skill: sem créditos para o vídeo do Higgsfield). A imagem inicial do ChatGPT abre o hero e se dissolve enquanto placas de vidro desenhadas em canvas caem e se alinham com a rolagem. Público: recrutadores e pessoas que contratam back-end.
> Idioma do site: português. Todo texto entre aspas abaixo vai para o site **exatamente como está**.
> Pastas: site publicado em `landing/site/`; vídeos brutos e revisão em `landing/review/` (nunca publicados).

## 1. Premissa da marca

A palavra é **conferir**. Nota fiscal, pedido e pagamento chegam soltos e cada um diz uma coisa; o DocumentFlow coloca tudo lado a lado e mostra o que não bate. O vídeo mostra isso sem palavras: placas de vidro caem em desordem e terminam alinhadas numa pilha só. A página inteira repete a ideia: coisas soltas que se encaixam, e uma divergência que acende em coral. Para o recrutador, a mesma palavra vale para o projeto: as decisões estão à vista, prontas para serem conferidas.

## 2. Paleta (direção; valores finais tirados do vídeo aprovado)

```css
:root{
  --canvas:#0B1020;        /* índigo quase tinta, nunca preto puro */
  --panel:#121A33;         /* cartões e superfícies */
  --accent:#FF6B4A;        /* coral: botão principal e a divergência encontrada */
  --accent-hover:#FF8466;
  --accent-muted:#FF6B4A33;
  --glass:#5CC8FF;         /* ciano do vidro: linhas, brilhos, partículas */
  --text-secondary:#9AA7C7;
  --text-primary:#EEF3FF;  /* branco gelo */
}
```

O coral aparece só no botão principal, no foco do teclado e na divergência. Em mais nenhum lugar.

## 3. Fontes

- **Títulos:** Unbounded 600 e 700.
- **Texto:** IBM Plex Sans 400 e 500.
- **Rótulos e detalhes técnicos:** IBM Plex Mono 400.

## 4. Mapa das faixas do vídeo (pontos de partida, validados pelo teste de rolagem)

Hero de cerca de 400vh. As placas descem pelo centro-direita; os textos ficam no terço esquerdo.

| Faixa | Intervalo | O que o vídeo mostra | Texto (exato) | Entrada |
|---|---|---|---|---|
| 1 | 0,00 a 0,24 | Placas caindo em desordem | "Nota, pedido, pagamento." / "Cada um conta uma história." | Dispersão: letras chegam de pontos aleatórios, como as placas soltas (abre já montada no carregamento) |
| 2 | 0,28 a 0,56 | As placas perdem velocidade | "Alguém confere tudo isso à mão." / "Linha por linha. Todo mês." | Descida: palavras caem devagar até o lugar |
| 3 | 0,60 a 0,82 | As placas giram e se alinham | "O DocumentFlow lê, compara e aponta o que não bate." | Alinhamento em grade: letras deslizam para a posição, em ordem de leitura |
| 4 | 0,86 a 1,00 | A pilha assenta, imóvel | Título: "Conferência automática de documentos fiscais." Subtítulo: "Um projeto de back-end em Java 21 e Spring Boot, do planejamento ao deploy." Botões: "Ver no GitHub" e "Como funciona" | Palavras sobem em ordem, depois o subtítulo, depois os botões |

## 5. Hero estático (celular e movimento reduzido)

- Título: "Conferência automática de documentos fiscais."
- Subtítulo: "Nota fiscal, pedido e pagamento comparados sem ninguém abrir uma planilha. Um projeto de back-end em Java e Spring Boot."
- Botão: "Ver no GitHub"

Imagem: o quadro final do vídeo (a pilha alinhada).

## 6. Seções abaixo do vídeo

Todas levam ao mesmo botão: **Ver no GitHub**. Não há formulário: o objetivo é abrir o repositório.

### 6.1 O problema
- Rótulo: "O PROBLEMA"
- Título: "Pagar duas vezes a mesma nota acontece."
- Texto: "Em contas a pagar, três documentos precisam concordar: o pedido de compra, a nota fiscal e o pagamento. Quando alguém confere isso à mão, passam preço errado, CNPJ trocado e nota repetida."
- Três cartões:
  - "Pedido" / "O que a empresa aprovou comprar."
  - "Nota fiscal" / "O que o fornecedor cobrou."
  - "Pagamento" / "O que saiu do caixa."

### 6.2 Como funciona (o momento interativo)
- Rótulo: "COMO FUNCIONA"
- Título: "Do arquivo à divergência, sem fila na mesa de ninguém."
- Cinco etapas, cada uma com um ícone SVG desenhado à mão:
  1. "Envio" / "XML da NF-e, CSV de pedidos e pagamentos, PDF do DANFE."
  2. "Fila" / "O arquivo entra numa fila e a resposta volta na hora."
  3. "Leitura" / "Os dados são extraídos, validados e padronizados."
  4. "Conferência" / "Dezoito regras planejadas comparam nota, pedido e pagamento."
  5. "Divergências" / "Cada problema chega com gravidade e com a prova."
- Interação: botão "Segure para conferir". Enquanto a pessoa segura, linhas de luz ligam os cartões de pedido, nota e pagamento. Ao completar, acende em coral: "Preço unitário 4,2% acima do pedido." e o rótulo "UNIT_PRICE_MISMATCH · ALTA". Se soltar antes, as linhas voltam devagar. Com movimento reduzido, o estado final aparece direto.

### 6.3 Decisões de arquitetura
- Rótulo: "DECISÕES"
- Título: "Cada escolha tem um porquê escrito."
- Quatro cartões, mesma estrutura (escolhi / em vez de / porque):
  - "Monólito modular" / "em vez de microsserviços" / "Um time, um deploy, fronteiras entre módulos verificadas por teste. Microsserviços aqui seriam só custo."
  - "Spring Boot 4.2" / "em vez do 3.5" / "O 3.5 parou de receber correções gratuitas em junho de 2026. Projeto novo começa em versão com suporte."
  - "Fila com o banco como fonte da verdade" / "em vez de publicar direto no RabbitMQ" / "Salvar e publicar não cabem numa transação só. O banco guarda o job; a fila só avisa. Nenhum documento se perde."
  - "CNPJ como texto" / "em vez de número" / "Desde julho de 2026 o CNPJ pode ter letras. Uma coluna numérica já nasceria quebrada."
- Link de texto: "Ler a documentação completa"

### 6.4 Stack
- Rótulo: "STACK"
- Título: "Ferramentas que o mercado usa."
- Lista em fonte mono: "Java 21 · Spring Boot 4.2 · Spring Security · PostgreSQL 18 · Flyway · RabbitMQ · Docker Compose · JUnit · Testcontainers · OpenAPI"

### 6.5 Onde o projeto está
- Rótulo: "ROADMAP"
- Título: "Feito em fases, com critério de pronto."
- Texto: "Cada fase termina com software funcionando e testes passando. Esta página mostra a fase atual, sem maquiagem."
- Linha do tempo com 9 marcos: "Planejamento", "Fundação", "Acesso", "Documentos", "Fila", "NF-e", "Pedidos e pagamentos", "Conferência", "Relatórios". O marco atual brilha; os seguintes ficam apagados. (Atualizar a cada fase concluída.)

### 6.6 Perguntas
- Título: "Perguntas que você talvez faça."
- "Por que não microsserviços?" / "Porque nada aqui precisa escalar separado ainda. O monólito é dividido em módulos com fronteiras testadas, então separar depois é possível."
- "Tem testes de verdade?" / "Vai ter, desde a primeira fase. Regras e estados nascem com teste antes do código, e os testes de integração sobem PostgreSQL e RabbitMQ reais com Testcontainers."
- "Como um cliente não vê os dados de outro?" / "O identificador da organização vem só do token, o Hibernate filtra as consultas e o banco recusa referência cruzada. O plano inclui testes que tentam o vazamento de propósito."
- "Isso vai rodar na minha máquina?" / "Vai. A Fundação entrega um comando, docker compose up, que sobe o ambiente inteiro."

### 6.7 Chamada final
- Título: "O projeto está aberto. Pode conferir."
- Botão: "Ver no GitHub"
- Link secundário: "Falar comigo no LinkedIn"

### 6.8 Rodapé
"DocumentFlow é um projeto pessoal de portfólio. Não tem clientes reais. A imagem de abertura foi gerada por IA."

**Desvio do padrão, dito em voz alta:** não há depoimentos. Um projeto sem usuários não tem depoimentos, e inventar um derrubaria a confiança que o site quer construir.

## 7. Camada vetorial

- **Elemento assinatura:** um fio de luz ciano que atravessa a página de seção em seção, desenhado pela rolagem, e que se divide para ligar os três cartões do problema e os três do momento interativo. Sem ele, as seções viram blocos soltos; com ele, a página inteira é uma conferência.
- Ícones das cinco etapas, desenhados em SVG com traço de 1,5px.
- Partículas de luz muito discretas no fundo de cada seção.
- Fundo fixo: névoa índigo que se move devagar (ciclo de 90 segundos) com grão fino.
- Com movimento reduzido: fio já desenhado, partículas paradas, interação no estado final.

## 8. Lista de engenharia

Vídeo carregado como Blob com anel de carregamento; tempo exibido suavizado por lerp normalizado por dt; seeks com trava contra sobreposição; escrita no DOM só quando muda; faixas medidas em rolagem e validadas pelo teste de rolagem; sistema de legibilidade em quatro camadas; as cinco condições do hero estático ligadas a ouvintes de mudança; página completa sem o vídeo; piso de qualidade; e o padrão de página inteira animada. Tudo conforme `scrub-pipeline.md` da skill.

## 9. Trava do texto

Todo texto acima vai para o site exatamente como está. Antes de qualquer pessoa ver a página, ela passa na revisão: zero travessões, zero palavras genéricas, e a varredura de vícios de texto de IA. As construções repetidas de propósito ("Linha por linha. Todo mês.") são escolhas da marca e ficam.
