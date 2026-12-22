# DocumentFlow

[![CI](https://github.com/joaopferreira7/document-flow/actions/workflows/ci.yml/badge.svg)](https://github.com/joaopferreira7/document-flow/actions/workflows/ci.yml)

Back-end que confere nota fiscal, pedido de compra e pagamento e aponta o que não bate: preço acima do pedido, CNPJ trocado, nota paga duas vezes.

Projeto pessoal de portfólio, em Java 21 e Spring Boot 4.2, construído em fases com critério de pronto.

[![Pedido, nota fiscal e pagamento sobre a mesa, com o preço errado circulado e o carimbo "não confere"](landing/site/assets/og.jpg)](https://document-flow-three.vercel.app)

**[Conhecer o projeto](https://document-flow-three.vercel.app)** e **[abrir a demonstração](https://document-flow-three.vercel.app/app/)**: as telas com dados inventados, sem cadastro. Ela não tem servidor; mostra respostas gravadas da API.

**[Ver o vídeo de 27 segundos](landing/site/assets/documentflow.mp4)**: uma nota de R$ 1.000,00 com R$ 1.500,00 pagos, do arquivo à divergência.

## Estado atual

**MVP (Fases 0 a 7), endurecimento (Fase 8) e telas (Fase 9) concluídos.** O XML de uma NF-e vira nota, itens, parcelas e fornecedor; pedidos de compra e pagamentos entram por CSV; o DANFE em PDF é ligado à nota pela chave de acesso; o sistema vincula tudo, 18 regras apontam o que não bate, com o valor esperado e o encontrado, e o resultado sai como resumo ou planilha. Há Row-Level Security, antivírus, teste de carga, backup com restauração e a configuração de produção com HTTPS. As telas em React ([web/](web)) cobrem o painel, as divergências e os documentos. A API roda localmente e não está publicada num servidor. Detalhes em [docs/ROADMAP.md](docs/ROADMAP.md).

## Demonstração

Com o Docker rodando, um comando sobe o banco, a fila e a aplicação:

```bash
docker compose --profile full up --build
```

Em outro terminal (no Windows, o Git Bash), o script cadastra uma organização, envia os arquivos de [samples/](samples), confere e mostra o resultado:

```bash
bash samples/demo.sh
```

Os dados são inventados e trazem problemas de propósito:

| Plantado nos arquivos | O sistema aponta |
|---|---|
| O pedido tem o parafuso a R$ 0,30; a nota cobra R$ 0,35 | `UNIT_PRICE_MISMATCH`, `ORDER_TOTAL_EXCEEDED` |
| Duas transferências iguais, no mesmo dia, para a mesma nota | `PAYMENT_DUPLICATE` |
| Somados, os pagamentos passam do valor da nota | `PAYMENT_AMOUNT_MISMATCH` |
| Um pagamento de uma nota que não existe | `PAYMENT_WITHOUT_INVOICE` |
| Um pedido com a entrega vencida e sem nota | `ORDER_NOT_INVOICED` |
| Um DANFE sem o XML (nota 1043) | `DANFE_WITHOUT_XML`, na conferência do dia seguinte |

O script termina com o resumo por gravidade, regra, fornecedor e mês e grava `samples/divergencias.csv`.

### Telas

Com a aplicação no ar em `localhost:8080` e o Node 24 ou mais novo:

```bash
cd web
npm ci
npm run dev
```

Abra `http://localhost:5173` e entre com o e-mail que o script mostrou e a senha padrão dele (`uma-senha-de-demonstracao`). O botão "Abrir a demonstração" só aparece com a conta de visitante configurada em `web/.env.local` (modelo em [web/.env.example](web/.env.example)).

Para ver a versão que funciona sem a API, com respostas gravadas: `npm run build:demo && npx vite preview`. A página de apresentação abre na raiz e as telas, em `/app/`. Ela é só de leitura, e [docs/OPERATIONS.md](docs/OPERATIONS.md) explica como publicar e regravar.

## Arquitetura

Monólito modular em Spring Boot. O envio só guarda o arquivo; ler e conferir ficam para um worker, com o banco como fonte da verdade e a fila levando apenas o id do trabalho.

```mermaid
flowchart LR
    T[Telas em React] -->|REST + JWT| API
    U[Cliente da API] -->|REST + JWT| API
    API -->|arquivo| FS[(Disco)]
    API -->|documento e job| DB[(PostgreSQL)]
    DB --> R[Relay] -->|id do job| Q[RabbitMQ] --> W[Worker]
    W -->|lê| FS
    W -->|registros, vínculos e divergências| DB
    DB --> REL[Resumo e CSV]
```

| Módulo | Faz |
|---|---|
| `iam`, `registry` | Usuários, organizações, empresas, fornecedores e de-para de itens |
| `document`, `ingestion`, `processing` | Upload, leitura de XML, CSV e PDF, fila e tentativas |
| `records`, `reconciliation` | Notas, pedidos, pagamentos, vínculos, regras e divergências |
| `reporting` | Resumo e exportação |

Um módulo só usa a raiz do pacote do outro, e um teste falha se isso for quebrado. As decisões e as alternativas recusadas estão em [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

O que já existe:

- Cadastro de organização com o primeiro usuário (OWNER) e a primeira empresa; login com JWT RS256 de 15 min e refresh token opaco rotacionado a cada uso. Se um refresh token já trocado reaparece, a sessão inteira é derrubada
- Quatro perfis (OWNER, ADMIN, ANALYST, VIEWER), convites de uso único, troca de organização para quem participa de mais de uma
- Isolamento entre organizações com `@TenantId` do Hibernate, Row-Level Security e FKs compostas no banco; recurso de outra organização responde 404. Testes tentam o vazamento de propósito
- CNPJ alfanumérico (válido desde julho de 2026) validado pelo dígito verificador
- Senhas com Argon2id, bloqueio temporário de conta e limite por IP; trilha de auditoria que a aplicação só consegue inserir
- Upload tratado como entrada hostil: tipo detectado pelo conteúdo, XML sem DTD, limite por tipo, nome com caminho recusado, o mesmo arquivo não entra duas vezes; download sempre como anexo
- Leitura da NF-e que confere a chave de acesso com os dados da nota, a soma dos itens e a autorização da SEFAZ. Devolução, nota de entrada ou nota para um CNPJ não cadastrado são rejeitadas, com o motivo campo a campo; nota de homologação, também, fora do perfil `local`
- A mesma nota em dois arquivos não duplica nem sobrescreve: o segundo fica registrado, com a marca de que o conteúdo confere ou não. Há testes que importam a nota e o cancelamento ao mesmo tempo de propósito
- CSV de pedidos e pagamentos com modelo para download; uma linha inválida rejeita o arquivo, com a linha e a coluna de cada problema. Reimportar não duplica nada
- Vinculação automática (número do pedido e do item, GTIN, de-para de códigos, chave de acesso) e manual. O que o usuário criou ou desfez não é alterado por uma nova importação
- Conferência depois de cada importação, sob demanda e todo dia: CNPJ trocado, preço e quantidade acima do pedido, nota repetida, pagamento em duplicidade, duplicata vencida, documento ausente. Cada organização liga, desliga e ajusta a gravidade e a tolerância das regras
- Divergências que não se repetem a cada execução, encerram sozinhas quando corrigidas e reabrem se os valores mudam; reconhecer ou descartar (com justificativa) fica no histórico
- Cobertura mínima de 80% das linhas de parsers, regras e domínio exigida no build, com JaCoCo
- Histórico de estados do documento, listagem com filtros e paginação
- Fila com o banco como fonte da verdade: nada se perde com o broker fora do ar, e um resultado atrasado de um worker que perdeu o job é descartado. Há testes que derrubam o RabbitMQ e travam um worker de propósito
- Do DANFE em PDF sai só a chave de acesso, com limite de 50 páginas e de tempo de leitura; PDF protegido, digitalizado, sem chave ou com chaves de várias notas é rejeitado com o motivo. A nota cujo XML não chega vira divergência
- Resumo das divergências e exportação em CSV para planilha, protegida contra injeção de fórmula: nome de fornecedor ou referência que comece com `=` não é executado
- Monólito modular com os pacotes de cada módulo e um teste que falha se um módulo usar o interior de outro (Spring Modulith)
- PostgreSQL 18 com Flyway e **dois usuários**: o Flyway altera a estrutura; a aplicação só lê e escreve dados. Um teste prova que a aplicação não consegue criar tabela
- Erros em ProblemDetail (RFC 9457), com `X-Correlation-Id` em toda resposta e nos logs
- API fechada por padrão: além de health, info e documentação, só cadastro, login, refresh, logout e aceite de convite são públicos. Um teste falha se algum endpoint esquecer de declarar quem pode chamá-lo
- Logs em JSON no perfil `prod`; OpenAPI em `/swagger-ui.html`
- Testes de integração com Testcontainers, rodando no GitHub Actions a cada push

## Como rodar

Pré-requisitos: Docker e JDK 21 ou mais novo. O Maven não precisa estar instalado.

```bash
# testes de unidade e de integração (o Docker precisa estar rodando)
./mvnw verify

# tudo em containers
docker compose --profile full up --build
curl http://localhost:8080/actuator/health

# desenvolvimento: infraestrutura no Docker, aplicação pela IDE ou pelo Maven
docker compose up -d
./mvnw spring-boot:run
```

No Windows, use `mvnw.cmd` no lugar de `./mvnw`.

Primeiros passos na API (a lista completa está em `/swagger-ui.html`):

```bash
# cadastra a organização, o primeiro usuário e a primeira empresa; já devolve os tokens
curl -X POST localhost:8080/api/v1/auth/register -H 'Content-Type: application/json' -d '{
  "organizationName": "Comercial Exemplo", "fullName": "Ana Souza",
  "email": "ana@exemplo.com.br", "password": "uma-senha-longa",
  "company": {"taxId": "12.ABC.345/01DE-35", "legalName": "Comercial Exemplo Ltda"}}'

# com o accessToken da resposta
curl localhost:8080/api/v1/companies -H "Authorization: Bearer $ACCESS_TOKEN"

# envia uma NF-e de exemplo, com dados inventados, emitida para a empresa cadastrada acima
curl localhost:8080/api/v1/documents -H "Authorization: Bearer $ACCESS_TOKEN" \
  -F file=@src/test/resources/fixtures/nfe/nota.xml

# em instantes a nota aparece; itens e parcelas estão em /invoices/{id}
curl localhost:8080/api/v1/invoices -H "Authorization: Bearer $ACCESS_TOKEN"

# o pedido e os pagamentos dessa nota, também inventados; os modelos vazios saem em /csv-templates/{tipo}
curl localhost:8080/api/v1/documents -H "Authorization: Bearer $ACCESS_TOKEN" \
  -F type=PURCHASE_ORDER_CSV -F file=@src/test/resources/fixtures/csv/pedidos.csv
curl localhost:8080/api/v1/documents -H "Authorization: Bearer $ACCESS_TOKEN" \
  -F type=PAYMENT_CSV -F file=@src/test/resources/fixtures/csv/pagamentos.csv

# o DANFE dessa nota: a chave lida no PDF liga os dois arquivos
curl localhost:8080/api/v1/documents -H "Authorization: Bearer $ACCESS_TOKEN" -F file=@samples/danfe.pdf
curl "localhost:8080/api/v1/documents?accessKey=35260912345678000195550010000010421202609103" \
  -H "Authorization: Bearer $ACCESS_TOKEN"

# os vínculos que o sistema fez: nota e pedido, item a item, e os pagamentos
curl localhost:8080/api/v1/links/invoice-orders -H "Authorization: Bearer $ACCESS_TOKEN"
curl localhost:8080/api/v1/links/invoice-items -H "Authorization: Bearer $ACCESS_TOKEN"
curl localhost:8080/api/v1/links/payments -H "Authorization: Bearer $ACCESS_TOKEN"

# o que não bate agora (os exemplos acima conferem, então a lista vem vazia; sem o filtro aparecem
# as divergências que já se resolveram, como a duplicata vencida antes de o pagamento chegar)
curl "localhost:8080/api/v1/findings?status=OPEN" -H "Authorization: Bearer $ACCESS_TOKEN"

# o XML de cancelamento muda a nota para CANCELLED. Ela já estava paga (CANCELLED_INVOICE_PAID) e o
# pedido, com a entrega vencida, fica sem nota (ORDER_NOT_INVOICED)
curl localhost:8080/api/v1/documents -H "Authorization: Bearer $ACCESS_TOKEN" \
  -F file=@src/test/resources/fixtures/nfe/cancelamento.xml

# resumo e planilha das pendentes; aceitam status, severity, ruleCode, companyId, supplierId, from e to
curl localhost:8080/api/v1/reports/summary -H "Authorization: Bearer $ACCESS_TOKEN"
curl "localhost:8080/api/v1/reports/findings.csv?severity=CRITICAL" -H "Authorization: Bearer $ACCESS_TOKEN" -o divergencias.csv

# tratar uma divergência: a versão é a que veio na consulta
curl -X POST localhost:8080/api/v1/findings/$FINDING_ID/dismiss -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H 'Content-Type: application/json' -d '{"version": 0, "comment": "conferido com o fornecedor"}'

# ajustar uma regra e conferir de novo
curl -X PUT localhost:8080/api/v1/rules/UNIT_PRICE_MISMATCH -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H 'Content-Type: application/json' -d '{"enabled": true, "parameters": {"percent": 1}}'
curl -X POST localhost:8080/api/v1/reconciliation-runs -H "Authorization: Bearer $ACCESS_TOKEN"

# se um documento for rejeitado: por que foi e, corrigida a causa, processar de novo
curl localhost:8080/api/v1/documents/$DOCUMENT_ID/issues -H "Authorization: Bearer $ACCESS_TOKEN"
curl -X POST localhost:8080/api/v1/documents/$DOCUMENT_ID/reprocess -H "Authorization: Bearer $ACCESS_TOKEN"
```

Sem chaves JWT no `.env`, o compose gera um par na memória a cada início (os tokens deixam de valer quando a aplicação reinicia). Em produção, defina `JWT_PRIVATE_KEY` e `JWT_PUBLIC_KEY`; o `.env.example` mostra como gerar.

## Documentação

| Documento | Conteúdo |
|---|---|
| [PRODUCT](docs/PRODUCT.md) | Problema, usuários, escopo do MVP e o que fica de fora |
| [REQUIREMENTS](docs/REQUIREMENTS.md) | Requisitos funcionais e não funcionais |
| [ARCHITECTURE](docs/ARCHITECTURE.md) | Decisões e alternativas, módulos, fluxo, segurança, testes |
| [DATABASE](docs/DATABASE.md) | Modelo de dados e regras de integridade |
| [ROADMAP](docs/ROADMAP.md) | Fases e critérios de pronto |
| [OPERATIONS](docs/OPERATIONS.md) | Publicar, backup, restauração, retenção e exclusão |
