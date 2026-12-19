# DocumentFlow — Produto

> Status: **em construção**. O que já está pronto está no [ROADMAP](ROADMAP.md).
> Documentos relacionados: [REQUIREMENTS](REQUIREMENTS.md) · [ARCHITECTURE](ARCHITECTURE.md) · [DATABASE](DATABASE.md) · [ROADMAP](ROADMAP.md)

## 1. Visão

O DocumentFlow é um SaaS B2B que recebe documentos de compra de uma empresa (nota fiscal, pedido de compra, registro de pagamento), transforma cada um em dados estruturados e **confere uns contra os outros**, apontando divergências com gravidade, evidência e histórico de tratamento.

Em uma frase: **conferência automática entre o que foi pedido, o que foi faturado e o que foi pago** (o *three-way match* de contas a pagar, adaptado à NF-e brasileira).

O produto **não** é um ERP, um emissor de notas, um sistema de pagamentos nem um GED. Ele lê, compara e reporta.

## 2. Problema

Equipes financeiras e fiscais conferem manualmente, em planilhas e telas diferentes, se:

- a nota fiscal corresponde a um pedido aprovado;
- preço, quantidade e fornecedor batem;
- a mesma nota não foi lançada ou paga duas vezes;
- o que foi pago tem nota, e a nota vencida foi paga;
- uma nota cancelada não seguiu para pagamento.

As consequências são pagamento em duplicidade ou a maior, pagamento a CNPJ errado, atraso no fechamento e falta de trilha de auditoria: ninguém sabe quem olhou uma divergência nem por que ela foi liberada.

## 3. Público-alvo

| Perfil | Dor principal | Como usa o sistema |
|---|---|---|
| Analista de contas a pagar / fiscal | Conferência manual e repetitiva | Envia documentos, trata divergências |
| Coordenador / controller | Falta de visibilidade e controle | Define tolerâncias, acompanha pendências, extrai relatórios |
| Administrador da conta | Acesso e segregação | Gerencia usuários, empresas e permissões |
| Auditor / consulta | Evidência | Lê documentos, divergências e histórico |

**Segmento inicial:** pequenas e médias empresas que compram mercadorias (indústria, distribuição, varejo), com centenas a alguns milhares de notas por mês.

**Segmento secundário:** escritórios de contabilidade e BPO financeiro, que atendem vários clientes. São atendidos pelo modelo de dados (um usuário pode participar de várias organizações), sem funcionalidade específica no MVP.

## 4. Conceitos do domínio

Estes termos são usados em toda a documentação e no código (entre parênteses, o nome em inglês usado no código).

| Termo | Significado |
|---|---|
| Organização (`organization`) | O cliente do SaaS. É a **fronteira de isolamento de dados** |
| Empresa (`company`) | Um CNPJ **da própria organização** (matriz ou filial), destinatário das compras |
| Fornecedor (`business_partner`) | A contraparte: quem emite a nota e recebe o pagamento |
| Documento (`document`) | O **arquivo** enviado (XML, CSV, PDF), imutável |
| Registro (`invoice`, `purchase_order`, `payment`) | O **dado de negócio** extraído de um documento |
| Vínculo (`link`) | A relação entre item da nota e item do pedido, ou entre pagamento e nota |
| Divergência (`finding`) | Resultado de uma regra de conferência que falhou |

A distinção entre *documento* e *registro* é deliberada: um CSV gera centenas de pedidos, um PDF pode não gerar registro nenhum, e um documento pode ser reprocessado sem duplicar registros.

## 5. Definição do MVP

### 5.1 Objetivo

Provar, de ponta a ponta, que um usuário consegue enviar XML de NF-e e planilhas CSV de pedidos e pagamentos e receber uma lista confiável de divergências para tratar.

### 5.2 Dentro do MVP

| Área | Escopo |
|---|---|
| Acesso | Cadastro da organização, login com JWT, convite por link, 4 perfis |
| Cadastros | Empresas (CNPJ próprio), fornecedores (criados automaticamente na importação) e de-para de códigos de item |
| Entrada | NF-e modelo 55, XML autorizado (`nfeProc`), finalidade normal; XML de cancelamento; CSV de pedidos; CSV de pagamentos; PDF de DANFE |
| PDF | Somente PDF **com camada de texto**: extrai a chave de acesso e associa o DANFE à nota |
| Processamento | Assíncrono, com tentativas, falhas classificadas, reprocessamento e histórico |
| Conferência | Catálogo fixo de regras, com liga/desliga, gravidade e tolerância configuráveis por organização |
| Tratamento | Reconhecer, descartar com justificativa, vincular/desvincular manualmente |
| Saída | API REST, resumo de pendências e exportação CSV |

### 5.3 Fora do MVP (e por quê)

| Item | Motivo |
|---|---|
| OCR de documentos escaneados | Alto custo e erro; a informação fiscal confiável já existe no XML |
| Extração completa de campos de PDF livre | Cada fornecedor usa um layout; exige templates ou IA e validação humana |
| Consulta à SEFAZ / download automático de XML | Exige certificado digital A1 do cliente, com implicações sérias de segurança |
| NFS-e (serviços), CT-e, NFC-e | Layouts e regras próprios; entram depois que o motor estiver estável |
| Notas de devolução, complementares e de ajuste | Alteram a lógica de saldo do pedido; rejeitadas com motivo explícito |
| Nota de entrada (`tpNF` = 0) | Quem emite é o próprio comprador: não há fornecedor para conferir; rejeitada com motivo explícito |
| XLSX | CSV cobre o caso de uso e tem superfície de ataque muito menor |
| Front-end, integração com ERP, webhooks, e-mail | Dependem de uma API estável |
| Cobrança / planos | Sem usuários pagantes ainda |

**Limitação que precisa ficar visível para o usuário:** o MVP só sabe que uma nota foi cancelada se o XML de cancelamento for enviado. Ele não substitui a consulta de situação na SEFAZ.

**Serviços:** o enunciado cita "produtos ou serviços inconsistentes". O MVP cobre produtos (NF-e). Serviços dependem de NFS-e e estão no pós-MVP.

### 5.4 Critérios de sucesso do MVP

1. Com um conjunto de dados sintéticos com divergências plantadas, o sistema aponta todas e não gera falso positivo nos casos corretos.
2. Nenhum usuário acessa dado de outra organização (demonstrado por testes automatizados).
3. Nenhum documento enviado se perde: todo upload termina em `PROCESSED`, `REJECTED` ou `FAILED` com motivo consultável.
4. Reprocessar um documento não duplica registros nem apaga o tratamento já feito pelo usuário.
5. `docker compose up` sobe o ambiente completo em uma máquina limpa.
