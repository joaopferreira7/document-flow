# DocumentFlow — Requisitos

> Status: **proposta para validação**. Escopo do MVP definido em [PRODUCT](PRODUCT.md#5-definição-do-mvp).

Prioridade: **M** = obrigatório no MVP · **S** = desejável no MVP · **P** = pós-MVP.

## 1. Requisitos funcionais

### 1.1 Autenticação, usuários e organizações

| ID | Requisito | Pri. |
|---|---|---|
| RF-001 | Cadastrar uma organização junto com o primeiro usuário (perfil `OWNER`) | M |
| RF-002 | Autenticar por e-mail e senha, emitindo access token (JWT) e refresh token | M |
| RF-003 | Renovar a sessão com rotação de refresh token e encerrar a sessão (logout) | M |
| RF-004 | Convidar usuário por token de uso único, com expiração e perfil definido | M |
| RF-005 | Permitir que um usuário pertença a várias organizações e troque a organização ativa | S |
| RF-006 | Alterar perfil e desativar membros; a organização nunca fica sem `OWNER` | M |
| RF-007 | Cadastrar empresas (CNPJ próprio) da organização | M |
| RF-008 | Recuperar senha por e-mail | P |

**Usuários e empresas:** no MVP, o usuário é associado à **organização** e, por ela, acessa todas as empresas (CNPJs) cadastradas. Restringir um usuário a CNPJs ou filiais específicos fica para o pós-MVP (decisão D9).

**Perfis**

| Ação | OWNER | ADMIN | ANALYST | VIEWER |
|---|:-:|:-:|:-:|:-:|
| Consultar documentos, registros e divergências | ✔ | ✔ | ✔ | ✔ |
| Enviar e reprocessar documentos (`FAILED`/`REJECTED`) | ✔ | ✔ | ✔ | |
| Tratar divergências e vínculos | ✔ | ✔ | ✔ | |
| Configurar regras, empresas e de-para | ✔ | ✔ | | |
| Reprocessar documento já `PROCESSED` | ✔ | ✔ | | |
| Gerenciar usuários e convites | ✔ | ✔ | | |
| Conceder ou remover o perfil `OWNER` | ✔ | | | |

### 1.2 Documentos

| ID | Requisito | Pri. |
|---|---|---|
| RF-010 | Enviar arquivo XML, CSV ou PDF e receber imediatamente o identificador e o status | M |
| RF-011 | Validar extensão, tipo real do conteúdo e tamanho antes de aceitar | M |
| RF-012 | Recusar upload de arquivo idêntico (mesmo SHA-256) na mesma organização, indicando o documento existente | M |
| RF-013 | Manter o arquivo original imutável e permitir download autorizado | M |
| RF-014 | Controlar o status: `QUEUED`, `PROCESSING`, `PROCESSED`, `REJECTED`, `FAILED` | M |
| RF-015 | Registrar histórico de transições com data, autor e motivo | M |
| RF-016 | Listar documentos com filtros (status, tipo, empresa, período) e paginação | M |

### 1.3 Extração e normalização

| ID | Requisito | Pri. |
|---|---|---|
| RF-020 | Extrair de NF-e XML: chave, número, série, emissão, emitente, destinatário, itens, totais, duplicatas, referência de pedido e protocolo | M |
| RF-021 | Processar XML de cancelamento, mesmo que chegue antes da nota | M |
| RF-022 | Importar pedidos e pagamentos por CSV em modelo documentado | M |
| RF-023 | Rejeitar o CSV inteiro se houver linha inválida, listando **todos** os erros com linha e campo | M |
| RF-024 | Extrair a chave de acesso de DANFE em PDF com texto e ligar o PDF à nota | S |
| RF-025 | Normalizar CNPJ (inclusive alfanumérico), datas, números, unidades e textos | M |
| RF-026 | Rejeitar documento com informação obrigatória ausente, informando quais | M |

### 1.4 Conferência

| ID | Requisito | Pri. |
|---|---|---|
| RF-030 | Vincular automaticamente item de nota a item de pedido e pagamento a nota | M |
| RF-031 | Permitir vincular e desvincular manualmente (nota a pedido, item a item, pagamento a nota); a decisão manual prevalece sobre o automático | M |
| RF-032 | Executar as regras após cada importação, sob demanda e diariamente (regras que dependem de prazo) | M |
| RF-033 | Classificar divergências em `CRITICAL`, `HIGH`, `MEDIUM`, `LOW` | M |
| RF-034 | Configurar por organização: regra ativa, gravidade e tolerâncias | M |
| RF-035 | Não duplicar divergências ao reexecutar; fechar as que deixaram de ocorrer | M |
| RF-036 | Reconhecer ou descartar divergência com justificativa; reabrir se os valores mudarem | M |
| RF-037 | Manter de-para entre código do fornecedor e código interno do item | S |

#### Catálogo de regras do MVP

| Código | Detecta | Gravidade padrão | Situação do enunciado |
|---|---|---|---|
| `SUPPLIER_TAX_ID_MISMATCH` | Emitente da nota difere do fornecedor do pedido (LOW se for outra filial: mesma raiz de 8 caracteres) | CRITICAL / LOW | CNPJ diferente |
| `COMPANY_MISMATCH` | Nota emitida para CNPJ diferente da empresa do pedido | HIGH | CNPJ diferente |
| `INVOICE_DUPLICATE_SUBMISSION` | Mesma chave em outro arquivo (CRITICAL se os valores divergem, LOW se iguais) | CRITICAL / LOW | Nota duplicada |
| `INVOICE_NUMBER_REUSED` | Mesmo fornecedor, série e número com chave diferente | HIGH | Nota duplicada |
| `PAYMENT_DUPLICATE` | Mesmo fornecedor, valor e data, com referências diferentes e ligados à mesma nota ou sem nota | CRITICAL | Duplicidade financeira |
| `UNIT_PRICE_MISMATCH` | Preço unitário fora da tolerância | HIGH | Valor divergente |
| `ORDER_TOTAL_EXCEEDED` | Soma das notas excede o total do pedido | HIGH | Valor divergente |
| `PAYMENT_AMOUNT_MISMATCH` | Pago acima do valor da nota (CRITICAL) ou abaixo após o vencimento (MEDIUM) | CRITICAL / MEDIUM | Valor divergente |
| `QUANTITY_EXCEEDED` | Quantidade faturada acumulada maior que a pedida | HIGH | Quantidade divergente |
| `ITEM_NOT_IN_ORDER` | Item da nota sem correspondente no pedido | MEDIUM | Produto inconsistente |
| `UNIT_MISMATCH` | Unidades diferentes (ex.: CX × UN); quantidade não é comparada | MEDIUM | Produto inconsistente |
| `ORDER_REFERENCE_NOT_FOUND` | Nota cita pedido inexistente | HIGH | Documento ausente |
| `INVOICE_WITHOUT_ORDER` | Nota sem referência de pedido e sem vínculo | MEDIUM | Documento ausente |
| `ORDER_NOT_INVOICED` | Pedido com entrega prevista vencida e sem nota | LOW | Documento ausente |
| `INSTALLMENT_UNPAID` | Duplicata vencida sem pagamento | MEDIUM | Documento ausente |
| `PAYMENT_WITHOUT_INVOICE` | Pagamento sem nota correspondente | HIGH | Documento ausente |
| `DANFE_WITHOUT_XML` | PDF cuja chave não tem XML enviado, após o prazo de tolerância | LOW | Documento ausente |
| `CANCELLED_INVOICE_PAID` | Nota cancelada com pagamento vinculado | CRITICAL | Risco fiscal (acréscimo proposto) |

Notas canceladas e versões divergentes reenviadas **não entram** nos acumulados de quantidade e valor. Nota cancelada só é examinada por `CANCELLED_INVOICE_PAID`. `DANFE_WITHOUT_XML` considera o dia em que o PDF foi enviado e começa a valer no dia seguinte, mais os `graceDays`; é uma divergência por chave, e o XML cancelado também conta como enviado.

#### Como as regras comparam

- **Tolerâncias** começam em zero. Onde há valor em reais (`amount`) e percentual (`percent`), basta a diferença caber em um dos dois. `graceDays` são os dias de folga depois do prazo.

| Regra | Ajustes aceitos |
|---|---|
| `UNIT_PRICE_MISMATCH`, `ORDER_TOTAL_EXCEEDED` | `percent`, `amount` |
| `PAYMENT_AMOUNT_MISMATCH` | `amount`, `graceDays` |
| `QUANTITY_EXCEEDED` | `percent` |
| `ORDER_NOT_INVOICED`, `INSTALLMENT_UNPAID`, `DANFE_WITHOUT_XML` | `graceDays` |

- **Gravidade configurada** vale para o caso principal; o caso mais leve (outra filial, reenvio igual, pago a menos) mantém a do catálogo.
- **Preço** vale nos dois sentidos, acima e abaixo do pedido, e considera o desconto do item (`vDesc`): compara `(total - desconto) / quantidade`, aceitando um centavo de arredondamento por linha. Sem desconto, a linha que dá o mesmo dinheiro que o preço do pedido, ao centavo, não é divergência. Nota lida antes da Fase 6 é comparada sem desconto até o documento de origem ser reprocessado.
- **Total do pedido:** soma os produtos, já com desconto, das notas ligadas a ele, sem frete nem impostos, e sem brinde e serviço. Numa nota de um pedido só, o item sem correspondente também conta.
- **Unidades diferentes** suspendem a comparação de quantidade e de preço daquele item. A conversão de unidades fica para o pós-MVP.
- **Item fora do pedido** só é apontado em nota que tem pedido. Num pedido ligado à mão, de outra empresa, os itens sem GTIN ou de-para em comum também precisam ser ligados à mão.
- **Pago a mais** compara com o maior entre o total da nota e a soma das duplicatas. Os pagamentos cobrem as duplicatas na ordem do vencimento: vencida e coberta em parte é `PAYMENT_AMOUNT_MISMATCH` (MEDIUM); vencida sem um centavo é `INSTALLMENT_UNPAID`. Sem duplicatas, o prazo da nota paga em parte é a data de emissão; a que não tem duplicatas nem pagamento nenhum não é apontada, porque o catálogo só cobra duplicata vencida.
- **Pagamento reduzido** por um CSV novo abaixo do que foi alocado à mão também é `PAYMENT_AMOUNT_MISMATCH`, no pagamento.
- **Pagamento duplicado:** duas parcelas iguais, pagas no mesmo dia para a mesma nota, são apontadas. Quem conferiu descarta a divergência.

"Informações obrigatórias não preenchidas" é tratada **antes** da conferência, na validação da extração (RF-026): o documento é rejeitado com a lista de campos.

### 1.5 Processamento assíncrono

| ID | Requisito | Pri. |
|---|---|---|
| RF-040 | Processar em segundo plano, sem bloquear o upload | M |
| RF-041 | Repetir falhas transitórias com intervalo crescente e limite de tentativas | M |
| RF-042 | Não repetir falhas permanentes (arquivo inválido); marcar `REJECTED` | M |
| RF-043 | Permitir reprocessamento manual | M |
| RF-044 | Recuperar jobs presos após queda do worker | M |
| RF-045 | Registrar tentativas, erros e identificador de correlação | M |

### 1.6 Relatórios e auditoria

| ID | Requisito | Pri. |
|---|---|---|
| RF-050 | Resumo de divergências por gravidade, regra, fornecedor e período | M |
| RF-051 | Exportar divergências em CSV | M |
| RF-052 | Trilha de auditoria de ações sensíveis (login, usuários, regras, descarte, download) | M |
| RF-053 | Relatório em PDF | P |

## 2. Requisitos não funcionais

As metas de desempenho são **alvos a medir**, não resultados. Premissa de volume do MVP: até 50 organizações e 5.000 documentos por mês em cada uma.

| ID | Categoria | Requisito |
|---|---|---|
| RNF-01 | Segurança | Isolamento total entre organizações; todo endpoint autorizado no servidor |
| RNF-02 | Segurança | Senhas com Argon2id; segredos fora do código; TLS em produção |
| RNF-03 | Segurança | Upload tratado como entrada hostil (ver [ARCHITECTURE §9](ARCHITECTURE.md#9-estratégia-de-segurança)) |
| RNF-04 | Desempenho | Upload responde em p95 < 500 ms para arquivos de até 1 MB |
| RNF-05 | Desempenho | NF-e processada e conferida em p95 < 30 s sob carga nominal |
| RNF-06 | Desempenho | Listagens em p95 < 300 ms com 100 mil notas na organização |
| RNF-07 | Confiabilidade | Nenhum job perdido em queda de aplicação ou do broker |
| RNF-08 | Confiabilidade | Processamento idempotente (entrega *at-least-once*) |
| RNF-09 | Escalabilidade | API sem estado; workers escaláveis separadamente a partir da mesma imagem |
| RNF-10 | Manutenibilidade | Fronteiras entre módulos verificadas por teste automatizado |
| RNF-11 | Manutenibilidade | Esquema versionado por migrações; nunca alterado pelo Hibernate |
| RNF-12 | Qualidade | Cobertura de linhas ≥ 80% em parsers, regras e domínio |
| RNF-13 | Observabilidade | Logs JSON com `correlationId`, `organizationId`, `jobId`; sem dados sensíveis; health checks e métricas |
| RNF-14 | API | Versionada em `/api/v1`, documentada em OpenAPI, erros em RFC 9457 (`ProblemDetail`) |
| RNF-15 | Privacidade | LGPD: minimização, controle de acesso, política de retenção |
| RNF-16 | Recuperação | Em produção: backup diário de banco e arquivos, RPO 24 h, RTO 4 h, restauração testada |
| RNF-17 | Portabilidade | Ambiente local reproduzível com Docker Compose |

## 3. Casos de uso principais

### UC-01 — Cadastrar organização
- **Ator:** visitante.
- **Fluxo:** informa nome da organização, e-mail e senha → sistema cria organização e usuário `OWNER` → cadastra a primeira empresa (CNPJ).
- **Alternativas:** e-mail já cadastrado; CNPJ com dígito verificador inválido.

### UC-02 — Convidar usuário
- **Ator:** OWNER/ADMIN.
- **Fluxo:** informa e-mail e perfil → sistema devolve link de convite de uso único → convidado define a senha (ou autentica, se já tiver conta) → vínculo criado.
- **Alternativas:** convite expirado ou já usado.
- **Nota:** sem envio de e-mail no MVP; o administrador compartilha o link.

### UC-03 — Enviar documento
- **Ator:** ANALYST.
- **Fluxo:** envia o arquivo (para CSV, informa o tipo) → sistema valida, armazena e responde `202 Accepted` com status `QUEUED` → processamento em segundo plano.
- **Alternativas:** tipo não permitido (415); arquivo grande demais (413); arquivo idêntico já enviado (409 com o ID existente).

### UC-04 — Importar pedidos ou pagamentos
- **Ator:** ANALYST.
- **Fluxo:** baixa o modelo CSV → preenche → envia → sistema valida todas as linhas → cria ou atualiza os registros → confere.
- **Alternativas:** qualquer linha inválida rejeita o arquivo, com relatório de erros. Reimportar o mesmo pedido substitui os dados anteriores e gera auditoria.

### UC-05 — Tratar divergências
- **Ator:** ANALYST.
- **Fluxo:** filtra divergências abertas por gravidade → abre uma → vê valor esperado, valor encontrado e documentos de origem → reconhece, descarta com justificativa ou corrige o vínculo → sistema reconfere.
- **Alternativas:** outro usuário alterou a divergência (409, controle otimista).

### UC-06 — Reprocessar documento
- **Ator:** ANALYST (falhas) ou ADMIN (já processados).
- **Fluxo:** solicita reprocessamento de `FAILED` ou `REJECTED` após corrigir a causa (ex.: cadastrar a empresa destinatária) → documento volta a `QUEUED`.
- **Alternativas:** já existe job pendente (409).

### UC-07 — Configurar regras
- **Ator:** ADMIN.
- **Fluxo:** ajusta tolerância (ex.: preço ± 1% ou ± R$ 0,05), gravidade ou desativa a regra → sistema audita → usuário pode disparar reconferência.

### UC-08 — Gerar relatório
- **Ator:** qualquer perfil.
- **Fluxo:** escolhe período e filtros → consulta o resumo ou exporta CSV.
