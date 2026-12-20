# DocumentFlow — Banco de Dados

> PostgreSQL 18 · migrações Flyway · `hibernate.ddl-auto=validate`
> Modelagem **inicial**: será refinada a cada fase do [ROADMAP](ROADMAP.md).

## 1. Convenções

- Tabelas e colunas em `snake_case`, em inglês, nomes no singular.
- PK `id uuid` (UUIDv7, ordenável no tempo, gerado na aplicação).
- Toda tabela de negócio tem `organization_id uuid not null`, `UNIQUE (organization_id, id)` e FKs **compostas** para outras tabelas de negócio. As tabelas abaixo omitem essa coluna repetida quando marcadas com 🏢.
- Toda tabela com `organization_id`, e `organization` pelo `id`, tem Row-Level Security (política `tenant_isolation`, ver [ARCHITECTURE §9.3](ARCHITECTURE.md#93-isolamento-entre-organizações)). Uma tabela nova precisa da sua na migração que a cria.
- `created_at` e `updated_at` em `timestamptz`; datas sem hora em `date`.
- `version bigint` (controle otimista) onde há edição concorrente.
- Dinheiro `numeric(15,2)`, quantidade `numeric(15,4)`, preço unitário `numeric(21,10)`, conforme a precisão da NF-e. **Nunca** `float`. Em Java, `BigDecimal` comparado com `compareTo`.
- Enums como `varchar` com `CHECK`, não `ENUM` nativo (mais simples de evoluir).

## 2. Entidades

```mermaid
erDiagram
    ORGANIZATION ||--o{ MEMBERSHIP : possui
    APP_USER ||--o{ MEMBERSHIP : participa
    ORGANIZATION ||--o{ COMPANY : possui
    ORGANIZATION ||--o{ BUSINESS_PARTNER : cadastra
    ORGANIZATION ||--o{ DOCUMENT : recebe
    DOCUMENT ||--o{ PROCESSING_JOB : gera
    COMPANY ||--o{ INVOICE : recebe
    BUSINESS_PARTNER ||--o{ INVOICE : emite
    DOCUMENT ||--o{ INVOICE_SOURCE : origina
    INVOICE ||--o{ INVOICE_SOURCE : tem
    INVOICE ||--o{ INVOICE_ITEM : contem
    INVOICE ||--o{ INVOICE_INSTALLMENT : parcela
    COMPANY ||--o{ PURCHASE_ORDER : emite
    BUSINESS_PARTNER ||--o{ PURCHASE_ORDER : atende
    PURCHASE_ORDER ||--o{ PURCHASE_ORDER_ITEM : contem
    BUSINESS_PARTNER ||--o{ PAYMENT : recebe
    PURCHASE_ORDER_ITEM ||--o{ INVOICE_ITEM_LINK : atendido
    INVOICE_ITEM ||--o{ INVOICE_ITEM_LINK : vincula
    INVOICE ||--o{ INVOICE_ORDER_LINK : associada
    PURCHASE_ORDER ||--o{ INVOICE_ORDER_LINK : associado
    PAYMENT ||--o{ PAYMENT_LINK : liquida
    INVOICE ||--o{ PAYMENT_LINK : liquidada
    ORGANIZATION ||--o{ FINDING : possui
    FINDING ||--o{ FINDING_EVENT : historico
```

### 2.1 Acesso (`iam`)

| Tabela | Colunas principais | Restrições |
|---|---|---|
| `organization` | `id`, `name`, `status` | |
| `app_user` | `email`, `password_hash`, `full_name`, `status`, `failed_login_count`, `locked_until` | `UNIQUE (lower(email))` |
| `membership` 🏢 | `user_id`, `role`, `status`, `version` | `UNIQUE (organization_id, user_id)` |
| `invitation` 🏢 | `email`, `role`, `token_hash`, `expires_at`, `accepted_at`, `invited_by` | `UNIQUE (token_hash)` |
| `refresh_token` 🏢 | `user_id`, `family_id`, `token_hash`, `expires_at`, `revoked_at`, `replaced_by_id` | `UNIQUE (token_hash)` |

`app_user` é global: uma pessoa, várias organizações.

### 2.2 Cadastros (`registry`)

| Tabela | Colunas principais | Restrições |
|---|---|---|
| `company` 🏢 | `tax_id varchar(14)`, `legal_name`, `trade_name`, `active` | `UNIQUE (organization_id, tax_id)` |
| `business_partner` 🏢 | `tax_id varchar(14)`, `tax_id_type` (`CNPJ`/`CPF`), `legal_name`, `name_as_of` | `UNIQUE (organization_id, tax_id)` |
| `item_code_mapping` 🏢 | `business_partner_id`, `supplier_code`, `internal_code` | `UNIQUE (organization_id, business_partner_id, supplier_code)` |

`business_partner.name_as_of` é a emissão da nota de onde veio o nome: só uma nota mais recente o troca. Um fornecedor conhecido só por CSV fica com uma data anterior a qualquer emissão, para o nome da nota prevalecer; se só apareceu num pagamento, que não traz o nome, fica como "(nome não informado)".

### 2.3 Documentos e processamento

| Tabela | Colunas principais | Restrições |
|---|---|---|
| `document` 🏢 | `company_id?`, `uploaded_by`, `type`, `status`, `status_reason`, `original_filename`, `content_type`, `size_bytes`, `sha256`, `storage_key`, `related_access_key?`, `extractor_version?`, `version` | `UNIQUE (organization_id, sha256)` |
| `document_status_history` 🏢 | `document_id`, `from_status`, `to_status`, `reason`, `actor_user_id?`, `occurred_at` | |
| `document_issue` 🏢 | `document_id`, `seq`, `code`, `field?`, `line_number?`, `message` | `UNIQUE (organization_id, document_id, seq)` |
| `processing_job` 🏢 | `job_type`, `company_id?`, `document_id?`, `status`, `attempts`, `max_attempts`, `next_attempt_at`, `dispatched_at`, `locked_at`, `locked_by`, `last_error_code`, `last_error_message`, `correlation_id`, `finished_at` | ver abaixo |

- `document.type`: `NFE`, `NFE_CANCELLATION`, `PURCHASE_ORDER_CSV`, `PAYMENT_CSV`, `DANFE_PDF`.
- `document.status`: `QUEUED`, `PROCESSING`, `PROCESSED`, `REJECTED`, `FAILED`.
- `document.type` é definido no recebimento; `company_id`, `related_access_key` e `extractor_version` ficam nulos até o conteúdo ser lido. Num cancelamento ou num DANFE que chega antes da nota, a empresa só é preenchida quando a nota aparece.
- O DANFE se liga à nota pela chave: `related_access_key` do PDF é a chave lida no texto dele. A conferência considera os PDFs que têm chave, mesmo que estejam na fila para nova leitura.
- `document_issue` guarda só os problemas do último processamento; o começo de um novo os apaga. Todos impedem a importação, por isso não há gravidade.
- `document_status_history` é somente inserção: o usuário da aplicação não tem `UPDATE` nem `DELETE`.
- O filtro de listagem por período usa o dia no horário de Brasília.
- `processing_job.job_type`: `INGESTION`, `RECONCILIATION`.
- `processing_job.status`: `PENDING`, `RUNNING`, `SUCCEEDED`, `FAILED`, `DEAD`.
- Índice único parcial: um único job de ingestão ativo por documento (`WHERE job_type='INGESTION' AND status IN ('PENDING','RUNNING')`).
- Índice para o relay: `(next_attempt_at) WHERE status='PENDING'`; para a recuperação: `(locked_at) WHERE status='RUNNING'`.
- `processing_job` é acessada por SQL direto, sem o filtro automático do Hibernate: relay e recuperação atravessam organizações, e o worker assume a organização do job antes de tocar nos dados.
- `document_status_history.seq` (identidade) define a ordem do histórico. O horário não serve: o relógio do sistema anda em degraus e duas mudanças rápidas podem empatar.
- `document.storage_key` é única; a limpeza de órfãos procura por ela.

### 2.4 Registros (`records`)

| Tabela | Colunas principais | Restrições |
|---|---|---|
| `invoice` 🏢 | `company_id`, `business_partner_id`, `source_document_id`, `access_key varchar(44)`, `number`, `series`, `issued_at`, `products_amount`, `total_amount`, `order_reference?`, `authorization_protocol`, `status` (`ACTIVE`/`CANCELLED`) | `UNIQUE (organization_id, access_key)` |
| `invoice_source` 🏢 | `invoice_id`, `document_id`, `content_differs`, `total_amount` | `UNIQUE (organization_id, invoice_id, document_id)` |
| `invoice_cancellation` 🏢 | `access_key`, `document_id`, `cancelled_at`, `protocol` | `UNIQUE (organization_id, access_key)` |
| `invoice_item` 🏢 | `invoice_id`, `line_number`, `supplier_code`, `gtin?`, `description`, `ncm`, `cfop`, `unit`, `quantity`, `unit_price`, `total_amount`, `discount_amount?`, `in_products_total`, `order_reference?`, `order_line_reference?` | `UNIQUE (organization_id, invoice_id, line_number)` |
| `invoice_installment` 🏢 | `invoice_id`, `seq`, `number?`, `due_date?`, `amount` | `UNIQUE (organization_id, invoice_id, seq)` |
| `purchase_order` 🏢 | `company_id`, `business_partner_id`, `source_document_id`, `source_uploaded_at`, `order_number`, `issue_date`, `expected_delivery_date?`, `total_amount` | `UNIQUE (organization_id, company_id, order_number)` |
| `purchase_order_item` 🏢 | `purchase_order_id`, `line_number`, `item_code`, `gtin?`, `description`, `unit`, `quantity`, `unit_price`, `total_amount` | `UNIQUE (organization_id, purchase_order_id, line_number)` |
| `payment` 🏢 | `company_id`, `business_partner_id`, `source_document_id`, `source_uploaded_at`, `external_reference`, `payment_date`, `amount`, `invoice_access_key?`, `invoice_number?` | `UNIQUE (organization_id, company_id, external_reference)` |

`invoice_cancellation` é separada de `invoice`, e sem FK para ela, porque o cancelamento pode chegar antes da nota.

`invoice_item.in_products_total` é falso para brinde e serviço, que não somam em `products_amount`. `discount_amount` é o `vDesc` do item: zero quando a nota não tem desconto e nulo nas notas lidas antes da Fase 6, até o documento de origem ser reprocessado. A parcela é identificada pela posição no XML, porque a NF-e não obriga o número nem o vencimento.

Pedidos e pagamentos, ao contrário da nota, são substituídos: **vale o arquivo enviado por último** (`source_uploaded_at`), em qualquer ordem de processamento. A linha do pedido mantém o id enquanto o número e o `item_code` forem os mesmos; se o produto da linha mudar, ela é outra linha e os vínculos da antiga caem. Um pedido que não vem no arquivo novo continua como está, e não há cancelamento de pedido no MVP. A troca de um conteúdo por outro é auditada (`PURCHASE_ORDER_REPLACED`, `PAYMENT_REPLACED`).

A segunda versão de uma mesma chave **não sobrescreve** a primeira: fica registrada em `invoice_source`, e a conferência gera `INVOICE_DUPLICATE_SUBMISSION`. Os dados da nota são sempre os do `source_document_id`.

### 2.5 Conferência (`reconciliation`)

| Tabela | Colunas principais | Restrições |
|---|---|---|
| `invoice_order_link` 🏢 | `invoice_id`, `purchase_order_id`, `match_method`, `rejected`, `decided_by?` | `UNIQUE (organization_id, invoice_id, purchase_order_id)` |
| `invoice_item_link` 🏢 | `invoice_id`, `invoice_item_id`, `purchase_order_id`, `purchase_order_item_id`, `match_method`, `rejected`, `decided_by?` | `UNIQUE (organization_id, invoice_item_id) WHERE NOT rejected` |
| `payment_link` 🏢 | `payment_id`, `invoice_id`, `allocated_amount`, `match_method`, `rejected`, `decided_by?` | `UNIQUE (organization_id, payment_id, invoice_id)` |
| `rule_setting` 🏢 | `rule_code`, `enabled`, `severity`, `parameters jsonb`, `version` | `UNIQUE (organization_id, rule_code)` |
| `reconciliation_run` 🏢 | `trigger`, `status`, `requested_by?`, `requested_at`, `finished_at?`, `settings_snapshot jsonb?`, `opened_count`, `reopened_count`, `resolved_count` | `UNIQUE (organization_id) WHERE status = 'PENDING'` |
| `finding` 🏢 | `company_id?`, `rule_code`, `severity`, `status`, `fingerprint`, `values_hash`, `invoice_id?`, `purchase_order_id?`, `payment_id?`, `document_id?`, `expected_value`, `actual_value`, `details jsonb`, `first_run_id`, `last_run_id`, `resolved_at?`, `version` | `UNIQUE (organization_id, fingerprint)` |
| `finding_event` 🏢 | `finding_id`, `seq`, `action`, `actor_user_id?`, `comment?`, `occurred_at` | somente inserção |

- `match_method`: `ORDER_REFERENCE`, `GTIN`, `SUPPLIER_CODE`, `ACCESS_KEY`, `INVOICE_NUMBER`, `MANUAL`.
- `finding.status`: `OPEN`, `ACKNOWLEDGED`, `DISMISSED`, `RESOLVED`.
- `finding_event.action`: `OPENED`, `UPDATED`, `REOPENED`, `RESOLVED`, `ACKNOWLEDGED`, `DISMISSED`; `seq` dá a ordem, e `actor_user_id` é nulo quando foi a conferência.
- `reconciliation_run.trigger`: `IMPORT`, `CHANGE`, `ON_DEMAND`, `SCHEDULED`; `status`: `PENDING`, `SUCCEEDED`, `FAILED`. A execução é da organização inteira, por isso não tem empresa nem documento.
- `rule_setting` só tem as regras que a organização mudou; as outras valem pelo padrão do catálogo. Gravações ao mesmo tempo são serializadas e vale a última.
- `finding.last_run_id` é a última execução que mudou a divergência, não a última que a encontrou.
- `invoice_order_link` aceita `ORDER_REFERENCE` e `MANUAL`; `invoice_item_link`, `ORDER_REFERENCE`, `GTIN`, `SUPPLIER_CODE` e `MANUAL`; `payment_link`, `ACCESS_KEY`, `INVOICE_NUMBER` e `MANUAL`.
- Um vínculo rejeitado permanece na tabela para o automático não recriá-lo.
- O vínculo de item cai junto (`ON DELETE CASCADE`) se o item do pedido deixa de existir.
- `invoice_item_link` repete a nota e o pedido para as consultas não precisarem passar pelos registros.
- `settings_snapshot` permite explicar por que uma divergência surgiu com a configuração da época.

### 2.6 Auditoria

`audit_log` 🏢: `actor_user_id?`, `action`, `entity_type`, `entity_id`, `metadata jsonb`, `ip_address`, `occurred_at`. Somente inserção: o usuário de aplicação não recebe `UPDATE` nem `DELETE`. Aqui `organization_id` pode ser nulo (ex.: tentativa de login com e-mail inexistente).

## 3. Relacionamentos

| Relação | Cardinalidade | Observação |
|---|---|---|
| organização ↔ usuário | N:N via `membership` | Perfil pertence ao vínculo |
| organização → empresa, fornecedor, documento | 1:N | Fronteira de isolamento |
| documento → job | 1:N | Um por tentativa de ciclo (reprocessamentos) |
| documento ↔ nota | N:N via `invoice_source` | Reenvios da mesma chave |
| documento (CSV) → pedidos / pagamentos | 1:N | O arquivo enviado por último fica em `source_document_id` |
| nota → itens, parcelas | 1:N | |
| pedido → itens | 1:N | |
| nota ↔ pedido | N:N via `invoice_order_link` | Itens da mesma nota podem citar pedidos diferentes |
| item de pedido → itens de nota | 1:N via `invoice_item_link` | Entregas parciais |
| item de nota → item de pedido | 0..1 | Item que agrupa dois pedidos fica para o pós-MVP |
| pagamento ↔ nota | N:N via `payment_link` | Parcelas e pagamentos agrupados |

No CSV de pagamentos, cada linha refere uma nota e tem sua própria `external_reference`; um pagamento que quita várias notas vira várias linhas.

## 4. Índices iniciais

Além das constraints: `(organization_id, status, created_at)` e `(organization_id, related_access_key)`, este só onde há chave, em `document`; `(organization_id, issued_at DESC, id DESC)` e `(organization_id, company_id, business_partner_id, issued_at)` em `invoice`; `(organization_id, business_partner_id, series, number)` em `invoice`; `(organization_id, business_partner_id, payment_date, amount)` em `payment`; `(organization_id, status, severity)` em `finding`; e um índice para cada FK. Demais índices, só a partir de medição com `EXPLAIN`.

O primeiro índice de `invoice` veio de medição. Com 120 mil notas no banco, 100 mil delas na organização, a primeira página da listagem lia a tabela inteira (15 ms) e passou a ler 4 blocos (menos de 0,1 ms). É o tempo da consulta no banco, numa máquina de desenvolvimento, e não o da API.

## 5. Normalização

| Dado | Regra |
|---|---|
| CNPJ | Remover pontuação, maiúsculas, `^[A-Z0-9]{12}[0-9]{2}$`, validar dígito verificador. **Sempre texto** |
| Chave de acesso | 44 posições, `^[0-9]{6}[A-Z0-9]{12}[0-9]{26}$`, validar dígito verificador |
| CPF | 11 dígitos, validar dígito verificador. **Dado pessoal:** fora de logs e de mensagens de erro |
| Datas | XML com fuso → `timestamptz`; CSV aceita `dd/MM/yyyy` ou `yyyy-MM-dd` |
| Números | CSV com vírgula decimal, sem separador de milhar |
| Unidades | Maiúsculas, sem espaços, tabela de sinônimos (`UND`, `UNI`, `UNID`, `UNIDADE` → `UN`). Sem conversão entre unidades no MVP |
| GTIN | `SEM GTIN`, vazio, só zeros ou com dígito verificador errado → `null`. Não rejeita a nota: o campo só serve para casar itens |
| Texto | `trim`, espaços colapsados, vazio → `null`; original preservado no arquivo |
| Número do pedido | `trim`, maiúsculas, zeros à esquerda preservados |

### CNPJ alfanumérico
Desde julho de 2026 a NF-e aceita CNPJ com letras ([NT 2026.004](https://blog.tecnospeed.com.br/layout-cnpj-alfanumerico/)). O dígito verificador mantém o módulo 11, usando `código ASCII − 48` como valor de cada caractere; o mesmo vale para a chave de acesso. Uma coluna numérica ou uma validação "só dígitos" já nasce quebrada. O exemplo `12.ABC.345/01DE-35` entra nos testes.

## 6. Modelos CSV

UTF-8 (com ou sem BOM; Windows-1252 como alternativa, pois é o padrão do Excel no Brasil), separador `;`, primeira linha com cabeçalho.

**Pedidos** (uma linha por item; linhas com o mesmo CNPJ da empresa e número formam um pedido):
```
company_cnpj;order_number;supplier_cnpj;supplier_name;issue_date;expected_delivery_date;line_number;item_code;gtin;description;unit;quantity;unit_price
```

**Pagamentos:**
```
company_cnpj;external_reference;supplier_cnpj;payment_date;amount;invoice_access_key;invoice_number
```

`expected_delivery_date`, `gtin`, `invoice_access_key` e `invoice_number` são opcionais. O total do pedido é calculado a partir dos itens (quantidade × preço, arredondado por item em duas casas).

Os modelos, só com o cabeçalho, saem em `GET /api/v1/csv-templates/{PURCHASE_ORDER_CSV|PAYMENT_CSV}`.

- As colunas do cabeçalho podem vir em qualquer ordem e sem diferença de maiúsculas, mas todas as do modelo precisam estar lá. Coluna desconhecida rejeita o arquivo; linhas e colunas finais vazias são ignoradas.
- Casas decimais a mais rejeitam a linha; nada é arredondado na leitura. `supplier_cnpj` aceita CPF (produtor rural); `company_cnpj` tem de ser um CNPJ cadastrado e ativo na organização.
- As linhas de um mesmo pedido precisam concordar no cabeçalho dele (fornecedor e datas), e `line_number` e `external_reference` não se repetem.
- Qualquer linha inválida rejeita o arquivo inteiro. Os problemas de formato aparecem todos de uma vez, com a linha da planilha (o cabeçalho é a linha 1) e sem repetir o valor lido; corrigidos, aparecem os de cadastro da empresa.
