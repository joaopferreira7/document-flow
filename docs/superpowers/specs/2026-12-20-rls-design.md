# Row-Level Security (Fase 8, parte 1)

## Para que serve

O banco passa a recusar linhas de outra organização mesmo que uma consulta esqueça o filtro. Hoje o
isolamento depende do `@TenantId` e de cada SQL nativo lembrar de filtrar. O destino do projeto é uma
demonstração pública, só com dados inventados.

**Não protege** contra injeção de SQL: quem executa SQL arbitrário na conexão também troca a marca.

## Abordagens

| Abordagem | A favor | Contra |
|---|---|---|
| **Marca na conexão (escolhida)** | Um ponto só no código; cobre JPA e SQL nativo | A aplicação pode se declarar "sistema" |
| Segundo usuário de banco para os fluxos sem organização | O usuário normal nunca pula a regra | Segundo pool e transações; mexe em login e fila |

## Como funciona

1. O `DataSource` da aplicação é envolvido: a cada conexão entregue, roda
   `set_config('app.organization_id', <TenantContext.current()>, false)`. Vale para a sessão do banco e é
   reescrito a cada entrega, então uma conexão do pool nunca leva a marca anterior. O Flyway usa outro
   usuário e não passa por aí.
2. Migração **V11**: `ENABLE ROW LEVEL SECURITY` (sem `FORCE`, para migrações futuras de dados do dono
   das tabelas não serem filtradas) e uma política por tabela:
   - a linha passa se `organization_id` é o da marca, ou se a marca é a de sistema
     (`TenantContext.SYSTEM`), tanto na leitura quanto na escrita (`WITH CHECK`);
   - marca vazia ou `TenantContext.NONE` não vê nada;
   - `organization`: compara `id`;
   - `audit_log`: aceita inserir sem organização; só o modo sistema lê essas linhas;
   - `app_user` fica de fora: é global, sem organização.
3. Passam a declarar escopo de sistema os fluxos que hoje agem sem organização e usam SQL nativo: o
   relay (`JobRelay.dispatchDue`) e, no `JobWorker`, a descoberta da organização do job e a busca de
   jobs presos, e as métricas da fila (`JobMetrics`, achado pelos testes). `AuthService`,
   `DailyConference` e `OrphanCleanup` já declaram.
4. Como o Hibernate já exige, o escopo é aberto **antes** da transação: a marca é a do momento em que a
   conexão é entregue.

## Testes (antes do código)

- Toda tabela com `organization_id` tem RLS ligada e política (uma migração futura que esqueça quebra o
  teste, como o `RoleMatrixIT` faz com endpoints).
- Com a marca da organização A, um `SELECT` sem filtro não traz nada da B, e um `INSERT` com a
  organização B é recusado. Sem marca, nada é visto.
- O usuário da aplicação não é dono das tabelas nem tem `BYPASSRLS`.
- O relay e a recuperação de jobs funcionam (os testes rodam com o agendamento desligado, então esses
  caminhos precisam de teste que os chame).
- Os testes que hoje preparam ou conferem dados com o usuário da aplicação passam a usar uma conexão de
  administrador.
- V11 aplicada sobre uma cópia do volume existente.

## Fica de fora

Antivírus, varreduras, Swagger, PDF que estoura a memória, carga, backup, retenção e deploy: são as
próximas partes da Fase 8. Para o deploy, fica anotada uma decisão sua: com cadastro aberto, um estranho
pode enviar documento real (com CPF) para a demonstração. Opções: aviso, limpeza periódica ou cadastro
fechado.
