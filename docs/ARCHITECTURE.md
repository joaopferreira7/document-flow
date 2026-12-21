# DocumentFlow — Arquitetura

> Status: **D1–D3 aprovadas em 14/12/2026**; D4–D9 adotadas como recomendadas ao iniciar a Fase 0. Versões e prazos externos conferidos em 14/12/2026.
> Banco de dados em [DATABASE](DATABASE.md).

## 1. Decisões que precisam da sua validação

As três primeiras mudam o que foi pedido ou o custo do projeto e foram **aprovadas** (✅) como recomendadas.

| # | Decisão | Recomendação | Alternativa |
|---|---|---|---|
| **D1** ✅ | Versão do Spring Boot | **4.2.x** | 3.5.x, como pedido, já sem correções gratuitas |
| **D2** ✅ | RabbitMQ no MVP | **Sim**, apenas como transporte; o banco é a fonte da verdade | Só PostgreSQL (`SKIP LOCKED`) |
| **D3** ✅ | Escopo de PDF | **Só a chave de acesso** de PDF com texto | Extração completa e OCR |
| D4 | Java | 21 (como pedido) | 25, também LTS e já instalado na sua máquina |
| D5 | Multi-tenancy | Esquema compartilhado + `@TenantId` + FKs compostas; RLS como segunda barreira | Esquema ou banco por cliente |
| D6 | Autenticação | Implementada com Spring Security | Keycloak |
| D7 | Redis | **Fora do MVP** | Incluir desde o início |
| D8 | Armazenamento | Disco local atrás de uma interface; S3 depois | S3-compatível desde o início |
| D9 | Associação usuário ↔ empresa | O membro da organização acessa todos os CNPJs dela | Restringir usuários a CNPJs específicos já no MVP |

### D1 — Spring Boot 4.2 em vez de 3
- **Contexto:** o suporte *open source* do Spring Boot 3.5, última linha 3.x, [terminou em 30/06/2026](https://www.osseva.io/eol/spring-boot-3-5). A 4.2.0 [saiu em novembro de 2026](https://spring.io/blog/2026/11/19/spring-boot-4-2-0-available-now/).
- **Por quê:** começar um projeto novo em uma versão sem correções de segurança é dívida desde o primeiro commit, e pesa mal em um portfólio.
- **Custo:** Spring Framework 7, Spring Security 7, Hibernate 7, Jackson 3 e **JUnit 6 no lugar do JUnit 5 pedido** (mesma API Jupiter; o [Boot 4 já se baseia no JUnit 6](https://docs.spring.io/spring-boot/4.2-SNAPSHOT/reference/testing/index.html)). Muitos tutoriais ainda mostram APIs da 3.x.
- **Bibliotecas:** springdoc-openapi 3.3.x para a 4.2 ([tabela oficial](https://springdoc.org/faq.html)). Testcontainers e Spring Modulith nas versões compatíveis, a confirmar na Fase 0.

### D2 — RabbitMQ
- **Honestamente:** no volume do MVP, uma tabela de jobs no PostgreSQL com `FOR UPDATE SKIP LOCKED` resolveria.
- **Por que incluir mesmo assim:** entrega imediata sem *polling* agressivo, contrapressão, escala independente de workers, e integração com mensageria é um objetivo declarado do projeto.
- **Proteção contra erro comum:** salvar no banco e publicar na fila são duas operações sem transação comum. Publicar direto no controller perde mensagens. Por isso a tabela `processing_job` funciona como *outbox* e a mensagem carrega só o `jobId` (seção 8).
- **Se quiser cortar:** basta trocar o transporte; o resto do desenho não muda.

### D3 — PDF
PDF não tem estrutura semântica: extrair itens e valores de layouts variados é o ponto onde projetos assim costumam atolar. Na NF-e, o XML é o documento com validade fiscal; o DANFE é só sua representação impressa. A chave de acesso tem dígito verificador, então sua extração é confiável.

### D4 — Java 21 ou 25
21 é o que foi pedido e é o mais citado em vagas. O JDK 25 instalado compila para 21 (`--release 21`); os testes em CI e a imagem Docker usam 21. Trocar para 25 é uma linha no `pom.xml`, se preferir.

### D5 — Multi-tenancy
- Esquema ou banco por cliente multiplica migrações e conexões sem benefício neste estágio.
- O risco do esquema compartilhado é **um filtro esquecido vazar dados**. Mitigações em camadas na seção 9.3.

### D6 — Autenticação própria
Keycloak é a escolha de muitas empresas e entrega SSO e MFA prontos, mas adiciona um serviço pesado e tira do projeto a demonstração de segurança. Usamos componentes padrão do Spring Security (sem filtro JWT artesanal) e mantemos o sistema como *resource server*, o que permite trocar para um provedor externo depois.

### D7 — Redis
Não há necessidade comprovada: não existe sessão no servidor, o banco é local e o limite de tentativas de login cabe em memória em uma instância. **Gatilho para incluir:** segunda instância da API (rate limit compartilhado) ou consultas de resumo comprovadamente lentas.

### D8 — Armazenamento
O repositório da edição comunitária do MinIO, escolha usual para S3 local, [foi arquivado em 2026](https://github.com/minio/minio). A aplicação depende apenas de uma interface `FileStorage`; o adaptador S3 (AWS S3, Cloudflare R2, SeaweedFS ou Garage) entra quando houver mais de uma instância ou deploy em nuvem.

## 2. Visão geral

**Monólito modular**: um repositório, um artefato, módulos com fronteiras verificadas. Microsserviços exigiriam transações distribuídas entre ingestão e conferência sem nenhum ganho atual.

```mermaid
flowchart LR
    C[Cliente REST] -->|HTTPS + JWT| API
    subgraph APP["DocumentFlow - mesma imagem"]
        API[API REST]
        REL[Relay de jobs]
        W[Workers]
    end
    API --> DB[(PostgreSQL)]
    API --> FS[(Arquivos)]
    REL --> DB
    REL -->|jobId| MQ[[RabbitMQ]]
    MQ --> W
    W --> DB
    W --> FS
```

API e workers são o mesmo artefato. A propriedade `documentflow.worker.enabled` permite separá-los em instâncias diferentes sem mudar código.

## 3. Stack

| Camada | Escolha |
|---|---|
| Linguagem / build | Java 21, Maven via **Maven Wrapper** |
| Framework | Spring Boot 4.2.x: Web MVC, Security 7, OAuth2 Resource Server, Data JPA, Validation, AMQP, Actuator |
| Banco | PostgreSQL 18, Flyway. A 19 saiu há poucas semanas; adotar depois de algumas versões corretivas |
| Mensageria | RabbitMQ 4 |
| Modularidade | Spring Modulith (verificação de fronteiras e eventos internos) |
| Parsing | StAX (XML), Apache Commons CSV, Apache PDFBox (licença Apache 2.0; iText é AGPL), Apache Tika core 4 (detecção de tipo) |
| Documentação | springdoc-openapi 3.3.x |
| Testes | JUnit 6 (Jupiter, gerenciado pelo Boot; ver D1), Mockito, AssertJ, Testcontainers, Awaitility |
| Threads | Virtual threads habilitadas na API |
| Telas (`web/`) | React 19, TypeScript, Vite, TanStack Query, React Router; Vitest e Testing Library |

## 4. Módulos

| Módulo | Responsabilidade | Depende de |
|---|---|---|
| `iam` | Usuários, organizações, membros, convites, tokens | `registry` |
| `registry` | Empresas, fornecedores, de-para de itens | — |
| `document` | Upload, armazenamento, ciclo de vida do arquivo | `registry` |
| `records` | Notas, pedidos, pagamentos | `registry` |
| `processing` | Jobs, relay, fila, tentativas, recuperação; define a interface `JobHandler` | — |
| `ingestion` | Parsers e orquestração da importação (um `JobHandler`) | `processing`, `document`, `records`, `registry` |
| `reconciliation` | Vínculos, regras, divergências (outro `JobHandler`) | `processing`, `records`, `registry`, `document` |
| `reporting` | Resumos e exportações (somente leitura) | `reconciliation`, `records`, `registry` |
| `audit` | Trilha de auditoria | — |
| `shared` | Contexto de tenant, erros, CNPJ, CPF e chave de acesso, leitura segura de XML, segurança comum | — |

Todos podem usar `shared` e `audit`. Não há ciclos: `processing` não conhece ingestão nem conferência, só chama o `JobHandler` do tipo do job. Quando um módulo precisa avisar outro que está "acima" dele, publica um **evento** (`DocumentUploaded`, `DocumentReprocessRequested`, `RecordsImported`, `ItemCodeChanged`) tratado na mesma transação.

## 5. Estrutura de pacotes

Organização **por funcionalidade** e, dentro dela, por camada. Pacotes globais `controller/service/repository` fazem todo o código enxergar todo o resto.

```
document-flow/
├── pom.xml
├── mvnw, mvnw.cmd
├── compose.yaml
├── Dockerfile
├── docs/
└── src/
    ├── main/
    │   ├── java/com/documentflow/
    │   │   ├── DocumentFlowApplication.java
    │   │   ├── shared/            (tenant, error, security, taxid, xml, web, persistence, logging, config)
    │   │   ├── iam/
    │   │   ├── registry/
    │   │   ├── document/
    │   │   │   ├── DocumentUploaded.java      ← API pública do módulo na raiz
    │   │   │   ├── DocumentProcessing.java
    │   │   │   ├── web/           (controllers, DTOs de request/response)
    │   │   │   ├── application/   (casos de uso, transações)
    │   │   │   ├── domain/        (entidades, enums, regras de estado)
    │   │   │   ├── persistence/   (repositórios Spring Data)
    │   │   │   └── storage/       (FileStorage e adaptadores)
    │   │   ├── records/
    │   │   ├── processing/        (job, relay, consumidor, recuperação)
    │   │   ├── ingestion/
    │   │   │   └── parser/        (nfe, csv, pdf)
    │   │   ├── reconciliation/
    │   │   │   ├── matching/
    │   │   │   └── rules/
    │   │   ├── reporting/
    │   │   └── audit/
    │   └── resources/
    │       ├── application.yaml (+ -local, -prod)
    │       └── db/migration/
    └── test/
        ├── java/...               (espelha main)
        └── resources/fixtures/    (XML, CSV e PDF sintéticos)
```

Convenções:
- Controllers não contêm regra de negócio nem acessam repositórios.
- Entidades JPA não saem pela API; DTOs são `record`s.
- `@Transactional` fica em `application`.
- Interfaces só onde há mais de uma implementação ou fronteira real (`FileStorage`, `DocumentParser`, `ValidationRule`, `JobTransport`).

## 6. Extensibilidade: parsers e regras

```java
interface DocumentParser {
    DocumentType type();
    String version();                         // fica gravada no documento
    ParseResult parse(InputStream content);   // dados normalizados ou lista de problemas
}

interface ValidationRule {
    RuleCode code();
    List<FindingCandidate> evaluate(ReconciliationContext context, RuleSettings settings);
}
```

As regras são **código Java testável**, com parâmetros no banco. Um motor de regras (Drools) ou uma linguagem própria seria complexidade sem demanda: ninguém pediu para escrever regras novas.

## 7. Fluxo de processamento de documentos

```mermaid
sequenceDiagram
    actor U as Usuário
    participant API
    participant FS as Arquivos
    participant DB
    participant R as Relay
    participant Q as RabbitMQ
    participant W as Worker

    U->>API: POST /api/v1/documents
    API->>API: valida tamanho, tipo real e hash
    API->>FS: grava arquivo com chave gerada
    API->>DB: documento QUEUED + job PENDING (1 transação)
    API-->>U: 202 Accepted
    R->>DB: busca jobs vencidos (SKIP LOCKED)
    R->>Q: publica jobId (com publisher confirm)
    Q->>W: entrega
    W->>DB: assume o job (PENDING para RUNNING)
    W->>FS: lê o arquivo
    W->>W: parse, validação e normalização
    W->>DB: grava registros + job SUCCEEDED + job de vinculação
    R->>Q: publica job de vinculação
    Q->>W: entrega
    W->>DB: vincula + pede a conferência (job sem documento)
    R->>Q: publica job de conferência
    Q->>W: entrega
    W->>DB: aplica as regras e grava as divergências
```

### Etapas
1. **Recebimento:** grava numa área temporária calculando o SHA-256, valida e só então move para o lugar definitivo, sem sobrescrever. Se a transação falhar, o arquivo é apagado na hora; órfãos de uma queda da aplicação ficam para a limpeza periódica (Fase 3).
2. **Classificação:** feita já no recebimento, para o documento nascer com tipo. XML pelo elemento raiz (`nfeProc`, `procEventoNFe`), lido com DTD desligada e sem percorrer o resto; CSV pelo tipo informado; PDF como DANFE. O processamento lê o arquivo inteiro e confere tudo de novo.
3. **Extração:** o parser lê o arquivo fora de transação, depois de conferido o SHA-256.
4. **Validação:** escopo, campos obrigatórios, dígitos verificadores, soma dos itens × total, NF autorizada, ambiente de produção (homologação só é aceita no perfil `local`). Detalhes em [Leitura da NF-e](#leitura-da-nf-e).
5. **Normalização:** ver [DATABASE §5](DATABASE.md#5-normalização).
6. **Persistência:** *upsert* pela chave de negócio, preservando os IDs de itens para não perder vínculos manuais.
7. **Conferência:** vinculação do que o documento trouxe e depois as regras, cada uma no seu job do tipo `RECONCILIATION`.
8. **Resultado:** divergências criadas, atualizadas ou encerradas.

### Leitura da NF-e

- **Só o que interessa, numa passada.** O parser declara os campos que quer e pula o resto sem ocupar memória. Um campo novo no leiaute não quebra a leitura.
- **Quatro conferências, nesta ordem:** o XML é legível; a nota está no escopo; os campos estão preenchidos; os dados concordam entre si. A que falhar encerra a leitura. Nos campos, todos os problemas aparecem de uma vez, em `GET /documents/{id}/issues`; o `statusReason` do documento traz só o resumo.
- **Fora do escopo é `REJECTED` com motivo próprio:** outro modelo (NFC-e), devolução, complementar, ajuste, nota de entrada (nela quem emite é o comprador, e não há fornecedor para conferir), homologação, nota não autorizada, destinatário sem CNPJ e eventos que não são cancelamento, como a carta de correção.
- **A chave de acesso é remontada** com os campos da nota e comparada com a do arquivo e a do protocolo. A soma dos itens tem de ser exatamente o total dos produtos, como a SEFAZ exige; brinde e serviço não entram nela.
- **A nota tem de ser para uma empresa ativa da organização.** Se não for, o motivo diz qual CNPJ falta. Cadastrada ou reativada a empresa, basta reprocessar.
- **A primeira versão vence.** Outro arquivo com a mesma chave nunca altera a nota: fica em `invoice_source`, com a marca de que o conteúdo confere ou não. Só o documento de origem atualiza os dados ao ser reprocessado.
- **A ordem de chegada não muda o resultado.** O cancelamento pode vir antes, depois ou junto com a nota. O que depende de outro documento é decidido sob um *advisory lock* por chave de acesso. Há testes que seguram a primeira transação aberta até a segunda esperar por ela.
- **Reprocessar nunca apaga o que foi importado.** Se o documento passar a ser rejeitado (a empresa foi desativada, por exemplo), a nota continua como estava.
- **Fornecedores nascem na importação,** por CNPJ ou CPF. Vale o nome da nota emitida mais recentemente, seja qual for a ordem em que elas são importadas.
- **Quando um parser mudar,** `document.extractor_version` diz quais documentos foram lidos pela versão antiga. Reprocesse primeiro o documento de origem e depois os reenvios, porque a comparação é com o que está gravado. As NF-e processadas antes da Fase 4 estão nesse caso: continuam `PROCESSED`, sem nota, até um OWNER ou ADMIN reprocessá-las.

### Leitura do DANFE

- **Só a chave de acesso.** O documento fiscal é o XML; o DANFE é a impressão dele. Do texto do PDF sai a chave de 44 posições, corrida ou em grupos de 4, conferida pelo dígito verificador, pelo mês e pelo modelo 55.
- **Sem adivinhação.** PDF sem texto (digitalizado), sem chave ou com chaves de mais de uma nota é `REJECTED` com o motivo. Uma nota que cite a chave de outra no rodapé cai no último caso, e o DANFE dela não é lido.
- **Ligação com a nota** pela chave, em qualquer ordem de chegada: o documento do PDF ganha a chave e, quando o XML existe, a empresa. A gravação dos dois passa pela mesma trava por chave de acesso, para que não deixem de se ver ao mesmo tempo. `GET /documents?accessKey=` traz os arquivos de uma nota.
- **Limites:** 50 páginas e 20 s de leitura (`documentflow.ingestion.pdf-timeout`). O prazo é conferido dentro da leitura, a cada página e a cada operador, porque o PDFBox ignora a interrupção da thread; para um travamento antes disso, quem chamou desiste de esperar, e o número de leituras presas é limitado. Tudo o que o conteúdo causa vira `REJECTED`, sem novas tentativas.
- Os PDFs processados antes da Fase 7 estão sem chave, até um OWNER ou ADMIN reprocessá-los.

### Estados do documento

```mermaid
stateDiagram-v2
    [*] --> QUEUED
    QUEUED --> PROCESSING
    PROCESSING --> PROCESSED
    PROCESSING --> QUEUED: falha transitória
    PROCESSING --> REJECTED: conteúdo inválido
    PROCESSING --> FAILED: tentativas esgotadas
    REJECTED --> QUEUED: reprocessar
    FAILED --> QUEUED: reprocessar
    PROCESSED --> QUEUED: reprocessar (ADMIN)
```

### Vinculação

**Item da nota → item do pedido**, nesta ordem, parando no primeiro acerto:
1. `xPed` + `nItemPed` do XML;
2. GTIN/EAN dentro do pedido citado;
3. de-para `código do fornecedor → código interno`;
4. sem acerto: `ITEM_NOT_IN_ORDER`, resolvível manualmente.

O número do pedido é procurado entre os pedidos da empresa da nota, qualquer que seja o fornecedor; o `xPed` do cabeçalho vale para o item sem o seu. Um item que cita um pedido existente só se vincula a ele, e mais de um candidato no mesmo critério deixa o item sem vínculo. Os passos 2 e 3 precisam de um pedido já associado à nota (pelo `xPed` ou manualmente). **Nota sem nenhuma referência** fica em `INVOICE_WITHOUT_ORDER` até o usuário associá-la a um pedido; a partir daí os itens são casados por GTIN e de-para. Sugerir o pedido automaticamente fica para o pós-MVP.

Muitos fornecedores não preenchem `xPed`/`nItemPed`, então o de-para e o vínculo manual não são opcionais. **Sem casamento aproximado por descrição no MVP:** falso vínculo é pior que vínculo ausente.

**Pagamento → nota:** pela chave de acesso; sem chave informada, por número da nota + CNPJ do fornecedor, sempre na mesma empresa. Uma chave que não está no sistema não cai para o número. Com o mesmo número em mais de uma série, vale a única não cancelada, se houver só uma. Valor e data parecidos não criam vínculo automático. O vínculo automático aloca o valor inteiro do pagamento.

**Quando os vínculos são revistos:** a cada importação (job `RECONCILIATION`, que alcança o que o documento trouxe e o que já esperava por ele), então a ordem de chegada não importa; e na hora, ao mudar o de-para ou um vínculo manual. Um *advisory lock* por organização serializa tudo isso.

**A decisão do usuário prevalece:**
- vínculo criado à mão não é trocado nem apagado pelo automático; vínculo desfeito fica marcado e não volta;
- ligar um item de nota a um item de pedido substitui o vínculo que o item tinha e liga também a nota ao pedido;
- desfazer o vínculo de uma nota com um pedido desfaz os de item entre os dois;
- ligar um pagamento à mão tira o vínculo automático dele. O limite (a soma alocada não passa do valor do pagamento) é conferido ao vincular; se um novo CSV reduzir o valor depois, o vínculo feito à mão continua como estava, e a conferência aponta o excesso (`PAYMENT_AMOUNT_MISMATCH` no pagamento).

### Conferência

- **Olha a organização inteira.** Cada execução lê todos os registros e vínculos e aplica as regras ativas. Assim, o que não foi achado agora deixou de ocorrer, sem controle de quais registros foram afetados. O custo cresce com o histórico; medir com volume é da Fase 8.
- **Quando roda:** depois de cada importação, depois de uma decisão do usuário sobre vínculo ou de-para, sob demanda (`POST /reconciliation-runs`) e todo dia às 06:00 de São Paulo, por causa das regras que dependem de prazo. Mudar a configuração de uma regra não dispara nada: vale da próxima execução, e o usuário pode pedi-la.
- **Os pedidos se juntam.** Há no máximo uma execução esperando por organização (índice único parcial). Cada pedido tem o seu job: o primeiro que puder executar faz o trabalho e os outros não acham o que fazer. Se o job de conferência desistir, a execução vira `FAILED` e o próximo pedido cria outra.
- **Espera a vinculação.** Entre importar e vincular, o registro existe sem os vínculos; conferir aí abriria divergências falsas que se fechariam sozinhas. Enquanto algum documento espera a primeira tentativa de vinculação, a execução fica pendente, e o job de vinculação pede outra ao terminar. Vinculação que já falhou uma vez não segura ninguém.
- **Uma trava só:** o *advisory lock* por organização dos vínculos também serializa a conferência e o tratamento de divergências.
- **As regras são funções puras** sobre uma foto dos registros (`ReconciliationContext`), sem banco. "Hoje" é o dia em São Paulo.

### Idempotência das divergências
Cada divergência tem uma *fingerprint* (regra + chaves de negócio envolvidas) e um hash dos valores comparados. A gravidade não entra em nenhum dos dois.

| Situação na reconferência | Efeito |
|---|---|
| Fingerprint nova | Cria `OPEN` |
| Existe, não está `RESOLVED` e os valores são iguais | Mantém o status (inclusive `DISMISSED`) |
| Existe e os valores mudaram | Atualiza e volta a `OPEN` |
| Estava `RESOLVED` e voltou a ocorrer | Reabre, mesmo com os valores de antes |
| `OPEN` ou `ACKNOWLEDGED` e não reproduzida | `RESOLVED` automaticamente |
| `DISMISSED` e não reproduzida | Continua `DISMISSED` |
| A regra foi desativada | Conta como não reproduzida |

Cada mudança de situação fica em `finding_event`, que a aplicação só consegue inserir.

## 8. Processamento assíncrono

- **Fonte da verdade:** tabela `processing_job`. A fila só avisa que há trabalho; a mensagem é o id do job.
- **Criação:** `document` publica `DocumentUploaded` ou `DocumentReprocessRequested` e `ingestion` cria o job na mesma transação.
- **Desfecho:** cada posse tem um identificador próprio; o resultado só é gravado por quem ainda é dono, na mesma transação que encerra o job. É isso que impede a aplicação em dobro quando um worker lento volta depois da recuperação.
- **Tempos:** relay a cada 2 s; reaviso após 5 min sem posse; job preso após 5 min. Todos configuráveis em `documentflow.processing.*`.
- **Filas:** `documentflow.jobs` e `documentflow.jobs.dead`, duráveis e do tipo *quorum*. O aviso só conta como entregue com *publisher confirm*.
- **Métricas:** `documentflow.jobs{status}` e `documentflow.jobs.oldest.pending.age`, no Micrometer (ainda não expostas por HTTP).
- **Importação:** relê o arquivo, confere tamanho e SHA-256 e chama o parser do tipo. Os CSV processados antes da Fase 5 e os PDF de antes da Fase 7 foram só conferidos como íntegros, até um OWNER ou ADMIN reprocessá-los.
- **Vinculação:** quem grava registros publica `RecordsImported`, e `reconciliation` cria o job na mesma transação. A falha dele não muda a situação do documento; reprocessá-lo vincula de novo.
- **Conferência:** o mesmo tipo de job, sem documento. O `JobWorker` aceita um handler por tipo, e o de `reconciliation` faz as duas coisas.
- **Limpeza:** a cada hora, apaga arquivos sem documento e temporários de envio com mais de 1 h.
- **Relay:** publica jobs `PENDING` com `next_attempt_at` vencido e ainda não despachados; republica se o despacho for antigo demais (cobre perda no broker).
- **Posse:** `UPDATE ... SET status='RUNNING' WHERE id=? AND status='PENDING'`. Zero linhas significa mensagem repetida: confirma e ignora.
- **Falha transitória** (banco, disco, timeout): volta a `PENDING` com espera de 30 s, 2 min, 10 min, 1 h; após 5 tentativas vira `DEAD` e o documento, `FAILED`.
- **Falha permanente** (XML malformado, campo obrigatório ausente): job `FAILED`, documento `REJECTED`, sem repetição.
- **Recuperação:** jobs `RUNNING` além do tempo limite voltam a `PENDING` (contando a tentativa).
- **DLQ:** somente para mensagens que não podem ser interpretadas. As tentativas são controladas **em um só lugar**, o banco, sem *retry* paralelo do RabbitMQ.
- **Ambiguidade a evitar:** `FAILED` no job é falha permanente e corresponde a `REJECTED` no documento; `DEAD` no job corresponde a `FAILED` no documento.

## 9. Estratégia de segurança

### 9.1 Autenticação
- Access token JWT de 15 min, assinado com RS256; claims `sub`, `org`, `role`.
- Refresh token opaco de 7 dias, armazenado como hash, **rotacionado a cada uso**; reutilização de um token já trocado revoga toda a família. Token revogado por logout é só inválido.
- Chaves RS256 em PEM, vindas do ambiente (`JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`). Sem elas a aplicação não sobe, a menos que `documentflow.security.jwt.allow-ephemeral-key` esteja ligado: aí gera um par na memória, que some a cada reinício. Isso vale no perfil local, nos testes e no `compose.yaml` de desenvolvimento; em produção fica desligado.
- Senhas com Argon2id (`DelegatingPasswordEncoder`, permitindo migração futura).
- Limite de tentativas por IP e por conta e bloqueio temporário (5 erros seguidos bloqueiam a conta por 15 min, menos a de demonstração; 30 falhas por IP em 15 min geram 429). E-mail inexistente, senha errada e conta bloqueada recebem a mesma resposta, e o e-mail inexistente também passa por uma verificação Argon2 para o tempo de resposta não denunciar a diferença.
- Mudança de perfil vale no próximo token; desativação revoga os refresh tokens. A janela de até 15 min é aceita e documentada, com uma exceção: quem altera membros e convites tem o vínculo e o perfil conferidos no banco a cada chamada, para que um token antigo não sirva para desfazer a própria desativação ou rebaixamento.
- O limite por IP usa o endereço da conexão. Atrás de um proxy reverso, ligar `server.forward-headers-strategy` (e confiar só no proxy), senão todos os clientes viram um IP só.
- **Navegador:** com o cabeçalho `X-Session-Mode: cookie`, login, renovação, troca de organização e logout usam o refresh token num cookie `HttpOnly`, `Secure`, `SameSite=Strict`, restrito a `/api/v1/auth`, e ele não aparece no corpo. O cabeçalho é também a proteção contra CSRF: outro site não consegue enviá-lo, porque a API não libera CORS; o cookie sozinho recebe 400. O access token fica só na memória da página. Sem o cabeçalho, os outros clientes continuam recebendo os dois tokens no corpo.
- As telas fazem uma renovação por vez, inclusive entre abas (Web Locks): duas ao mesmo tempo pareceriam reuso de token e derrubariam a sessão.

### 9.2 Autorização
RBAC por perfil do membro na organização ativa ([matriz](REQUIREMENTS.md#11-autenticação-usuários-e-organizações)), com `@PreAuthorize` nos controllers e negação por padrão; um teste falha se algum endpoint não declarar quem pode chamá-lo. Recurso de outra organização responde **404**, não 403.

### 9.3 Isolamento entre organizações
1. O `organization_id` vem **somente do token**, nunca do request.
2. Hibernate `@TenantId` filtra e preenche as consultas JPA.
3. FKs compostas `(organization_id, id)` impedem referência cruzada no banco.
4. SQL nativo ignora o `@TenantId`: cada consulta nativa filtra explicitamente e tem teste. O Row-Level Security (item 7) é a segunda barreira, para o filtro esquecido.
5. Componentes que atuam antes de existir um tenant ou entre tenants declaram um escopo de sistema no código (`TenantContext.callAsSystem`): o `iam` (login, convite e refresh buscam por e-mail ou hash de token), o relay, a descoberta da organização de um job, a recuperação de jobs presos, as métricas da fila, o agendador diário e a limpeza de arquivos. O escopo é aberto **antes** da transação, porque a organização é fixada quando a sessão e a conexão são abertas. O worker define o contexto a partir do job e o limpa ao terminar.
   Sem organização no contexto, nenhuma linha é lida e a gravação é recusada. O padrão é falhar fechado.
6. Testes automatizados tentam acessar, com o token da organização B, cada recurso da A.
7. **Row-Level Security** no PostgreSQL (migração V11). A aplicação entra com um usuário que não é dono das tabelas e, em cada conexão entregue, informa a organização (`app.organization_id`). A política de cada tabela só deixa passar as linhas dela, ou tudo no escopo de sistema; `audit_log` aceita inserir sem organização, e `app_user`, que é global, fica de fora. Não usa `FORCE`: o dono das tabelas, das migrações, não é filtrado. Um teste falha se uma tabela nova com `organization_id` não tiver política.
   **Limite:** protege contra consulta sem filtro, e não contra injeção de SQL, que poderia trocar a marca.

### 9.4 Upload e arquivos
| Ameaça | Controle |
|---|---|
| Tipo falsificado | Lista de permissão + detecção pelo conteúdo; a extensão precisa concordar e o `Content-Type` do cliente é ignorado |
| XXE e *billion laughs* | DTD e entidades externas **desabilitadas**; `DOCTYPE` rejeitado. O envio e o parser usam a mesma configuração (`SecureXml`) |
| Esgotamento de recursos | XML até 2 MB, com no máximo 990 itens e 120 parcelas (os limites do leiaute); CSV até 10 MB e 10 mil linhas; PDF até 10 MB, 50 páginas e 20 s de leitura |
| *Path traversal* | Chave de armazenamento gerada; nome original é só metadado, e nome com barra, caractere de controle ou marca de direção é recusado |
| Execução ou XSS no download | Arquivos fora da raiz web; `Content-Disposition: attachment`; `nosniff` |
| **Injeção de fórmula em CSV exportado** | Apóstrofo antes de células iniciadas por `=`, `+`, `-`, `@` (também na forma de largura total), tab ou quebra de linha, menos números; todas as células entre aspas |
| Malware | ClamAV pelo `INSTREAM`, antes de guardar o arquivo. Ligado em produção; sem resposta do antivírus o envio é recusado (503). O que ele acusa vai para a auditoria (`MALWARE_REJECTED`) |

O limite de páginas e o tempo limite do PDF valem na leitura; no recebimento há tamanho, tipo e antivírus. Contra um PDF pequeno que se expande muito (*decompression bomb*), os fluxos comprimidos são descomprimidos e contados **antes** de o PDFBox abrir o arquivo, com teto de 100 MB e até quatro camadas de compressão; LZW, RunLength, Flate por baixo de outro filtro e arquivo cifrado são recusados, mesmo os que abririam sem senha. Limite conhecido: o fluxo de referências e os fluxos de objetos são lidos já na abertura, e um deles com LZW, RunLength ou Flate embrulhado em ASCII85 ou hexadecimal escapa da conta. Um CSV é aceito em qualquer codificação, desde que não tenha byte nulo ou de controle.

A assinatura digital do XML **não é verificada** no MVP: o sistema não atesta autenticidade fiscal.

### 9.5 Geral e LGPD
- Segredos por variáveis de ambiente; `.env` fora do Git; chaves JWT nunca no repositório.
- Actuator expõe apenas `health` publicamente. No perfil `prod` a documentação da API só existe com `SWAGGER_ENABLED=true`, e o cadastro pode ser fechado (`REGISTRATION_ENABLED=false`).
- A conta só de leitura da demonstração (`DEMO_VIEWER_EMAIL`, perfil `VIEWER`) tem senha pública e, por isso, não é bloqueada por senha errada; o limite por IP vale para ela como para as outras.
- Na produção (`compose.prod.yaml`) só o Caddy tem porta aberta, com HTTPS automático; o IP de quem chamou, usado no limite de tentativas e na auditoria, vem dele. Passo a passo em [OPERATIONS](OPERATIONS.md).
- CORS restrito; cabeçalhos de segurança; erros sem stack trace.
- Logs sem senhas, tokens, conteúdo de documentos, CPF ou chave de acesso (a de um produtor rural contém o CPF dele). As mensagens de erro de um documento dizem qual campo está errado, e não o valor lido; a exceção é o CNPJ do destinatário que falta cadastrar.
- Dependabot, e o CI varre a imagem com Trivy a cada envio e toda semana: falha alta ou crítica com correção disponível quebra o build.
- LGPD: CPF e nomes podem aparecer em documentos; definir retenção e exclusão por organização. O prazo de guarda fiscal (referência usual: 5 anos) deve ser confirmado com um contador antes de automatizar qualquer expurgo.
- **Nunca** versionar documentos reais como massa de teste.

## 10. API

Base `/api/v1`, paginação em todas as listagens, erros em `ProblemDetail`, `X-Correlation-Id` em todas as respostas.

| Recurso | Endpoints principais |
|---|---|
| Autenticação | `POST /auth/register` · `/login` · `/refresh` · `/logout` · `/switch-organization` |
| Membros | `GET/PATCH /members` · `GET/POST /invitations` · `POST /invitations/accept` |
| Cadastros | `/companies` · `GET /suppliers` · `/suppliers/{id}` · `GET/PUT /suppliers/{id}/item-codes` · `DELETE .../item-codes/{id}` |
| Documentos | `POST/GET /documents` · `GET /documents/{id}` · `/content` · `/history` · `/issues` · `POST /documents/{id}/reprocess` |
| Registros | `GET /invoices` · `/invoices/{id}` · `/invoices/{id}/sources` · `/purchase-orders` · `/payments` · `GET /csv-templates/{type}` |
| Vínculos | `GET/POST /links/invoice-orders` · `/links/invoice-items` · `/links/payments` · `DELETE .../{id}` |
| Conferência | `GET /findings` · `GET/PATCH /findings/{id}` · `GET/PUT /rules` · `POST /reconciliations` |
| Relatórios | `GET /reports/summary` · `/reports/findings.csv` |

**Relatórios.** O resumo conta as divergências por gravidade, regra, fornecedor e mês; o CSV as exporta com as mesmas condições e fica na auditoria. Sem `status`, só as pendentes (`OPEN` e `ACKNOWLEDGED`). `from` e `to` são o dia, em São Paulo, em que a divergência foi aberta; também filtram `companyId`, `supplierId`, `severity` e `ruleCode`. O fornecedor é o da nota, senão o do pedido, senão o do pagamento; o DANFE sem XML não tem. O `reporting` lê pelas classes da raiz dos outros módulos e não guarda nada.

## 11. Estratégia de testes

| Nível | O que cobre | Ferramentas |
|---|---|---|
| Unitário | Regras, vinculação, parsers, CNPJ, estados, tolerâncias | JUnit, AssertJ, Mockito só em fronteiras |
| Parsers com arquivos de referência | XML, CSV, PDF válidos e hostis (XXE, encoding, CNPJ alfanumérico) | Fixtures sintéticas |
| Persistência | Migrações, constraints, consultas | Testcontainers com PostgreSQL 18 (**sem H2**) |
| Integração | Upload → fila → registros → divergências; retries e recuperação | Testcontainers PostgreSQL + RabbitMQ, Awaitility |
| API e segurança | Perfis, isolamento, validações, formato de erro | MockMvc |
| Arquitetura | Fronteiras e ciclos entre módulos | Spring Modulith, ArchUnit |
| Carga (antes de produção) | Metas RNF-04 a 06 | k6 ou Gatling |

- Regras e máquina de estados em **TDD**.
- Cada regra tem ao menos um caso que dispara, um que não dispara e um de limite da tolerância.
- Testes rápidos no `surefire`; integração no `failsafe` (`./mvnw verify`).
- CI em GitHub Actions a cada push e PR; cobertura com JaCoCo.

## 12. Docker e ambiente de desenvolvimento

**Pré-requisitos:** Docker, Git e JDK 21 ou superior. O Maven **não** precisa ser instalado (Maven Wrapper).

`compose.yaml`:

| Serviço | Imagem | Observações |
|---|---|---|
| `postgres` | `postgres:18` | Volume em `/var/lib/postgresql` (o caminho mudou na 18); health check `pg_isready` |
| `rabbitmq` | `rabbitmq:4-management` | Console em `localhost:15672`; health check |
| `app` | build local | Profile `full`; espera os dois ficarem saudáveis; volume para os arquivos |

- **Desenvolvimento:** infraestrutura no Docker (`docker compose up -d`) e aplicação pela IDE ou `./mvnw spring-boot:run`. O suporte a Docker Compose do Spring Boot ficou de fora: ele conectaria a aplicação com o usuário administrador do banco e esconderia a separação entre usuário de migração e de aplicação.
- **Tudo em containers:** `docker compose --profile full up --build`.
- **Produção:** `docker compose -f compose.prod.yaml up -d --build`, descrito em [OPERATIONS](OPERATIONS.md).
- **Dockerfile** em múltiplos estágios (build com JDK, execução com JRE Temurin 21), *layered jar*, usuário sem privilégios.
- **Profiles:** `local`, `test`, `prod`. Configuração sensível só por ambiente; `.env.example` versionado.
- Testcontainers usa as mesmas versões de imagem do Compose.

## 13. Observabilidade

Logs estruturados em JSON (suporte nativo do Spring Boot) com `correlationId`, `organizationId` e `jobId`, propagados da requisição ao worker. Métricas Micrometer: jobs por status, idade do job pendente mais antigo, duração por tipo de documento e tentativas. Health checks de banco, broker e armazenamento.

## 14. Riscos

| Risco | Mitigação |
|---|---|
| Fornecedores não preenchem referência de pedido (reduz muito o valor do automático) | Validar cedo com XMLs reais anonimizados; associação manual da nota ao pedido; sugestão automática como primeira evolução |
| Falsos positivos destroem a confiança | Tolerâncias, unidades não comparáveis sinalizadas, descarte persistente |
| Leiaute da NF-e muda (Reforma Tributária, CNPJ alfanumérico) | Parser lê só o necessário, ignora campos desconhecidos, versão do extrator registrada, reprocessamento |
| Vazamento entre clientes | Camadas da seção 9.3 |
| Escopo crescer | Fora do MVP listado em [PRODUCT](PRODUCT.md#53-fora-do-mvp-e-por-quê) |
