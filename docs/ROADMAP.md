# DocumentFlow — Roadmap

> Cada fase termina com software funcionando, testes verdes e documentação atualizada. Uma fase só começa depois da anterior validada.

## Antes da Fase 0

- [x] D1 a D3 aprovadas em 14/12/2026
- [x] D4 a D9 adotadas como recomendadas ao iniciar a Fase 0, em 14/12/2026

## Fase 0 — Fundação

- [x] Repositório Git e GitHub, `.gitignore`, README
- [x] Esqueleto Spring Boot com Maven Wrapper e os pacotes dos módulos
- [x] `compose.yaml` (PostgreSQL, RabbitMQ), `Dockerfile`, profiles e `.env.example`
- [x] Flyway com usuários de migração e de aplicação separados, com teste provando que a aplicação não altera a estrutura
- [x] `ProblemDetail`, logs JSON, `correlationId`, Actuator, OpenAPI
- [x] CI no GitHub Actions; teste de fronteiras entre módulos; Testcontainers funcionando
- [x] Compatibilidade confirmada com o Boot 4.2.0: Spring Modulith 2.2.0, Testcontainers 2.0.5, springdoc-openapi 3.3.0
- [x] Confirmar o comportamento do `@TenantId` quando não há tenant definido (relay, agendador, `iam`). Feito na Fase 1: sem organização no contexto, nada é lido e a gravação é recusada

**Pronto quando:** clone limpo + `./mvnw verify` passa; `docker compose --profile full up` responde em `/actuator/health`. Os dois passaram em 14/12/2026, localmente e no GitHub Actions a partir de um clone limpo.

## Fase 1 — Acesso e organizações

- [x] Cadastro, login, refresh com rotação, logout, limite de tentativas
- [x] Perfis, convites, gestão de membros, troca de organização
- [x] Contexto de tenant e `@TenantId`; empresas com validação de CNPJ alfanumérico
- [x] Auditoria básica

**Pronto quando:** a matriz de perfis e o isolamento entre duas organizações estão cobertos por testes. Passou em 14/12/2026, localmente e no GitHub Actions (78 testes): `RoleMatrixIT` cruza os 4 perfis com os endpoints protegidos e verifica que todo endpoint declara quem pode chamá-lo; `TenantIsolationIT` tenta ler e alterar, pelo id, dados de outra organização e recebe 404.

## Fase 2 — Documentos

- [x] Upload com as validações de segurança, `FileStorage` local, SHA-256
- [x] Estados, histórico, listagem, download

**Pronto quando:** arquivos hostis (tipo falso, grande demais, nome malicioso) são recusados em teste. Documentos ficam em `QUEUED` até a próxima fase. Passou em 14/12/2026, localmente e no GitHub Actions (154 testes): `FileInspectorTest`, `FileNamesTest`, `DocumentIT` e `UploadOverHttpIT` (este com servidor HTTP real).

## Fase 3 — Pipeline assíncrono

- [x] `processing_job`, relay, RabbitMQ, posse do job
- [x] Limpeza periódica de arquivos órfãos (aplicação caiu entre gravar o arquivo e confirmar o registro) e de temporários do upload
- [x] Classificação de falhas, tentativas, recuperação, reprocessamento
- [x] Métricas de fila; passo provisório de importação (só confere que o arquivo está íntegro)

**Pronto quando:** testes derrubam o broker e o worker no meio do processamento e nenhum job se perde nem é aplicado duas vezes. Passou em 15/12/2026, localmente e no GitHub Actions (170 testes): `PipelineIT`, com RabbitMQ e PostgreSQL reais.

## Fase 4 — NF-e XML

- [x] Parser seguro, validações, normalização, CNPJ alfanumérico
- [x] Fornecedores automáticos, notas, itens, parcelas, reenvios e cancelamento
- [x] Fixtures sintéticas

**Pronto quando:** XMLs válidos viram registros corretos; inválidos viram `REJECTED` com motivo; XXE é bloqueado. Passou localmente em 19/12/2026, em Java 21 e 25 (359 testes): `NfeParserTest` e `NfeCancellationParserTest` cobrem os motivos de rejeição e os ataques clássicos de XML; `InvoiceImportIT` importa notas, reenvios e cancelamentos em qualquer ordem e ao mesmo tempo. Os testes de unidade cobrem 99% das linhas dos parsers (o RNF-12 pede 80%).

## Fase 5 — Pedidos e pagamentos

- [x] Importação CSV com relatório de erros e modelos para download
- [x] Vinculação automática e manual; de-para de itens

**Pronto quando:** reimportar o mesmo arquivo ou pedido não duplica nada e preserva vínculos manuais. Passou localmente em 19/12/2026, em Java 25 (486 testes): `LinkingIT` reprocessa o mesmo documento, reenvia o mesmo conteúdo em outro arquivo e muda um preço, e confere que ids, vínculos manuais e vínculos desfeitos continuam iguais.

## Fase 6 — Motor de conferência

- [x] `ValidationRule` e o catálogo de regras, em TDD (17 regras; `DANFE_WITHOUT_XML` é da Fase 7)
- [x] Configuração por organização; fingerprint, reabertura e encerramento
- [x] Tratamento de divergências; conferência sob demanda e agendada
- [x] Decidir se a comparação de preço considera o desconto do item (`vDesc`): considera, e a leitura da NF-e passou a extraí-lo
- [x] Cobertura mínima do RNF-12 exigida no CI, com JaCoCo

**Pronto quando:** o cenário sintético com divergências plantadas é detectado por completo, sem falsos positivos. **Este é o primeiro momento em que o produto entrega valor de ponta a ponta.** Passou localmente em 20/12/2026, em Java 25 (573 testes, nas duas ordens): `ReconciliationIT` planta pelo menos uma divergência de cada uma das 17 regras no meio de registros corretos e compara o resultado inteiro, sem sobra nem falta. Confirmado no GitHub Actions, em Java 21.

## Fase 7 — Relatórios e DANFE (fecha o MVP)

- [x] Resumo e exportação CSV protegida contra injeção de fórmula
- [x] Chave de acesso em PDF com texto; regra `DANFE_WITHOUT_XML`
- [x] Limite de 50 páginas e tempo limite de parsing do PDF (no upload só o tamanho e o tipo são conferidos)
- [x] README com arquitetura, demonstração e dados de exemplo

**Pronto quando:** os [critérios de sucesso do MVP](PRODUCT.md#54-critérios-de-sucesso-do-mvp) estão atendidos.

**Resultado (20/12/2026):** `verify` verde nas duas ordens no JDK 25 (343 testes de unidade e 305 de integração). `samples/demo.sh` num ambiente novo, com a imagem em Java 21, apontou as seis divergências da tabela do README; `DANFE_WITHOUT_XML`, que só dispara no dia seguinte, é coberta por `DanfeIT`. A V10 foi aplicada sobre uma cópia do volume existente (versão 6 para 10, documentos preservados). Para o ambiente completo, o comando é `docker compose --profile full up`; o `docker compose up` simples sobe só a infraestrutura. Confirmada no GitHub Actions (Java 21) no commit `d975348`.

## Fase 8 — Endurecimento (antes de dados reais)

Destino decidido em 20/12/2026: **demonstração pública de portfólio, só com dados inventados**. Cada item abaixo é uma parte separada, nesta ordem.

- [x] Row-Level Security
- [x] ClamAV, revisão de segurança, varredura de dependências e imagem
- [x] Teste de carga contra os RNFs
- [x] Backup e restauração testados; retenção e LGPD
- [x] Configuração de produção com TLS e Swagger desligado por padrão, ensaiada nesta máquina
- A API não vai para um servidor por enquanto (decisão de 21/12/2026, na Fase 9)

**Row-Level Security (20/12/2026):** migração V11. `verify` verde nas duas ordens no JDK 25 (343 testes de unidade e 310 de integração). A V11 foi aplicada sobre uma cópia do volume existente (versão 6 para 11, dados preservados) e a demo passou por cima, com a imagem em Java 21. Confirmado no GitHub Actions (Java 21) no commit `8940b71`.

**Segurança (20/12/2026):** teto de memória na leitura do PDF, ClamAV, Trivy e Dependabot no CI. A imagem passou na varredura sem falha alta ou crítica com correção, depois de atualizar o sistema e retirar o `pebble` da imagem base. A revisão foi feita por quem escreveu o código (cabeçalhos, actuator, limite de tentativas atrás do proxy, Swagger, cadastro): não é uma auditoria independente.

**Carga (20/12/2026),** com `scripts/load_test.py` num computador de desenvolvimento, e não no servidor de destino:

| Requisito | Medido (p95) | Meta |
|---|---|---|
| RNF-04 envio de até 1 MB, 10 ao mesmo tempo | 100 a 215 ms | 500 ms |
| RNF-05 nota processada, a 2 por segundo | 2,2 s (conferência: 6 s) | 30 s |
| RNF-06 listagens com 100 mil notas | até 44 ms | 300 ms |

Com 100 mil notas e cerca de 100 mil divergências abertas numa organização, a conferência completa levou 30 s, a aplicação chegou a 1,8 GB de memória e o resumo (`/reports/summary`, sem meta nos requisitos) a 2,9 s, porque soma tudo em memória. É o primeiro ponto a mexer se o volume crescer: num servidor de 4 GB a JVM usa por padrão no máximo cerca de 1 GB de heap, e esse volume não foi testado assim.

**Backup, exclusão e deploy (20/12/2026):** ensaiados nesta máquina com `compose.prod.yaml`, HTTPS e antivírus de verdade: backup, restauração sobre volumes apagados, exclusão de uma organização e limpeza da demonstração.

**Suíte e CI:** `verify` verde nas duas ordens no JDK 25 (354 testes de unidade e 317 de integração). Confirmado no GitHub Actions (Java 21), com a varredura da imagem, no commit `8af3889`.

**Se um dia a API for para um servidor:** o passo a passo está em [OPERATIONS](OPERATIONS.md), com uma conta só de leitura, dados de exemplo recriados a cada limpeza (`scripts/reset-demo.sh`) e o cadastro fechado. A configuração nunca rodou fora desta máquina. Antes de dados reais, ainda: prazo de guarda fiscal confirmado com um contador, aviso de privacidade, encarregado e disco cifrado.

## Fase 9 — Telas

- [x] Sessão do navegador em cookie `HttpOnly`
- [x] Login, painel, divergências e documentos, em React e TypeScript (`web/`)
- [x] Perfil só de leitura sem botões que alteram dados; uso no celular
- [x] Testes das telas e build no CI
- [x] Versão das telas que funciona sem servidor, com respostas gravadas da API
- [x] Publicar essa versão na Vercel: <https://document-flow-three.vercel.app>

**Pronto quando:** um visitante abre a demonstração pelo navegador, sem instalar nada.

**Resultado (21/12/2026):** `verify` verde nas duas ordens no JDK 25 (354 testes de unidade e 324 de integração) e 35 testes das telas no Node 26. Conferido no navegador contra a aplicação de verdade, como dono e como visitante: entrar, sair, recarregar, token vencido, quatro janelas ao mesmo tempo, reconhecer, descartar, conferir, enviar arquivos e baixar as planilhas. Confirmado no GitHub Actions (Java 21 e Node 24) no commit `6526bb4`. Falta conferir num celular de verdade e no Safari.

**Fica para depois:** troca de organização, cadastro, membros e convites e configuração das regras continuam só na API. O painel junta pedido, nota e pagamento no navegador, com várias consultas pequenas e só para os dez casos mais graves; se o volume crescer, isso vira um endpoint.

**Demonstração sem servidor (decidido em 21/12/2026):** só as telas vão para a Vercel, com o que a API respondeu aos arquivos de `samples/`. A página avisa que não tem servidor. O visitante só consulta e baixa planilhas; enviar arquivos e conferir de novo continuam só na versão local. Os 43 testes das telas passam, e o build foi conferido no navegador com os cabeçalhos do `vercel.json`: nenhuma chamada à rede para a API. No ar desde 21/12/2026, a partir do commit `e72cdb9`, com o GitHub Actions verde; conferida no endereço público sem login.

**Página de apresentação (22/12/2026):** o endereço público passou a abrir na apresentação do projeto, com as telas em `/app/` e sem a tela de entrada. A abertura é uma cena 3D controlada pela rolagem, feita no Blender (`landing/film`), e a pessoa pode procurar os quatro erros do exemplo antes de ver a resposta. As telas ganharam as mesmas cores.

**Abertura refeita (29/12/2026):** a animação em 3D saiu da abertura e deu lugar à tela do sistema, com o nome gigante atrás. Com a rolagem, o pedido, a nota e os pagamentos entram na tela, cada um vira a sua coluna, e os R$ 500,00 a mais aparecem. As fotos das telas são reais, tiradas com os dados de exemplo.

**Tela de divergências revista (25/12/2026):** o detalhe acompanha a rolagem e, no celular, lista e detalhe viram duas telas. A divergência aberta não troca quando chega outra, a justificativa sobrevive a um conflito e uma decisão pode ser revista. Entrou o filtro por gravidade. Trocar de organização remonta as telas: antes, uma lista aberta continuava com os dados da anterior. Conferido no navegador contra a aplicação de verdade no Docker: reconhecer, rever, trocar a decisão, dois conflitos com outra sessão, filtro e troca de organização. A lista longa, o celular e a falha da API foram conferidos com respostas simuladas.

**Acabamento das telas (25/12/2026):** o painel abre as divergências de um caso só. O detalhe mostra quem decidiu e baixa os arquivos originais. Os documentos ganharam filtros e página no endereço, e um rejeitado pode ser processado de novo. Uma organização nova vê por onde começar, em vez de "0 divergências". Conferido no navegador contra a aplicação de verdade no Docker, em 1280 e 320 px. Decidir várias divergências de uma vez ficou de fora de propósito: cada descarte pede a sua justificativa. Com isso, a crítica das telas (50 achados) está tratada, menos a decisão em lote.

**Correção de vínculos pela tela (25/12/2026):** o detalhe da divergência liga a nota a um pedido, o item da nota a um item de pedido e o pagamento a uma nota. Também desliga uma nota do pedido errado e um pagamento da nota errada. Quem liga pode desfazer na hora, e a tela acompanha a conferência que cada mudança pede. Conferido no navegador contra a aplicação de verdade no Docker, com notas inventadas. Continuam só na API: dividir um pagamento entre várias notas, trocar o item de pedido já ligado a um item de nota e o de-para de códigos. Ligar um item também confirma a ligação da nota com o pedido dele; desfazer o item não volta essa confirmação, que é da API.

**Se a API for para um servidor:** o navegador precisa ver as telas e `/api` no mesmo endereço (um proxy ou uma regra de encaminhamento). Atrás de outro proxy, como o da Vercel, conferir se o limite de login por IP ainda enxerga o endereço do visitante e se arquivos de 10 MB passam.

## Pós-MVP (priorizar com usuários reais)

| Candidato | Gatilho |
|---|---|
| Adaptador S3 | Deploy em nuvem ou segunda instância |
| XLSX; mapeamento de colunas do CSV | Usuários não conseguem gerar o modelo |
| NFS-e | Clientes compram serviços |
| Extração de PDF / OCR com revisão humana | Volume relevante sem XML |
| Integração SEFAZ (certificado A1) | Necessidade de status e download automáticos |
| Webhooks, e-mail, integração com ERP | Demanda de integração |
| Acesso por empresa/filial | Organizações que precisam segregar equipes |
| Redis | Segunda instância ou lentidão medida |
