# DocumentFlow

Back-end que confere NF-e, pedido de compra e pagamento. Java 21, Spring Boot 4.2, PostgreSQL 18, RabbitMQ 4. Monólito modular, construído em fases. As telas ficam em `web/` (React, TypeScript, Vite).

## Comandos

Use estas formas: quando passa, a saída é vazia (no `verify`, só um aviso inofensivo da JVM); quando quebra, mostra só as falhas. Log completo em `target/surefire-reports` e `target/failsafe-reports`.

```bash
# testes de unidade e fronteiras entre módulos (não precisa de Docker)
./mvnw -B -q test -Dmaven.test.redirectTestOutputToFile=true

# uma classe de unidade
./mvnw -B -q test -Dtest=NfeParserTest -Dmaven.test.redirectTestOutputToFile=true

# tudo, com integração (precisa do Docker ligado)
./mvnw -B -q verify -Dmaven.test.redirectTestOutputToFile=true

# uma classe de integração (o -Dtest deixa só uma classe de unidade rodando junto)
./mvnw -B -q verify -Dit.test=DocumentIT -Dtest=CnpjTest -Dmaven.test.redirectTestOutputToFile=true
```

Telas, dentro de `web/`:

```bash
npm run -s lint && npm test && npm run build   # o que o CI confere
npm run dev                                    # localhost:5173, com a API em localhost:8080
npm run build:demo                             # versão da Vercel: apresentação na raiz, telas em /app com respostas gravadas
```

- Durante o trabalho, rode só a classe afetada. A suíte completa fica para o fim.
- Antes de um push, rode o `verify` nas duas ordens: `-Dfailsafe.runOrder=alphabetical` e `reversealphabetical`. Os testes não podem depender da ordem das classes.
- O `verify` falha se a cobertura de linhas de um pacote de parsers, regras ou domínio ficar abaixo de 80% (RNF-12). Com `-Dit.test` a conferência de cobertura é pulada.
- O CI e a imagem Docker rodam em Java 21; a máquina local pode ter um JDK mais novo. O `pom.xml` já compila para 21.

## Onde ler

Leia só a seção necessária, não o documento inteiro.

| Para | Arquivo |
|---|---|
| Fase atual e critério de pronto | `docs/ROADMAP.md` |
| Módulos e dependências permitidas | `docs/ARCHITECTURE.md`, seções 4 e 5 |
| Leitura da NF-e, estados, vinculação | `docs/ARCHITECTURE.md`, seção 7 |
| Jobs, fila e tentativas | `docs/ARCHITECTURE.md`, seção 8 |
| Segurança e isolamento entre organizações | `docs/ARCHITECTURE.md`, seção 9 |
| Tabelas, normalização, modelos CSV | `docs/DATABASE.md` |
| Deploy, backup, exclusão e retenção | `docs/OPERATIONS.md` |
| Requisitos e matriz de perfis | `docs/REQUIREMENTS.md` |

## Regras que quebram o projeto se esquecidas

- **Isolamento:** `organization_id` vem só do token. SQL nativo ignora o `@TenantId`: filtre a organização na consulta e cubra com teste. O banco também tem Row-Level Security: tabela nova com `organization_id` precisa de política na migração, e fluxo sem organização declara `TenantContext.callAsSystem` antes da transação. Recurso de outra organização responde 404, não 403.
- **Módulos:** um módulo só usa as classes da raiz do pacote do outro. `ModularityTests` falha se usar o interior ou criar ciclo.
- **Endpoints:** todo endpoint declara quem pode chamá-lo. `RoleMatrixIT` falha se faltar.
- **Banco:** a estrutura só muda por uma migração Flyway nova. Nunca edite uma que já foi enviada.
- **Jobs:** o banco é a fonte da verdade e a fila leva só o id. Não publique na fila fora do relay.
- **XML:** leia sempre com `SecureXml`.
- **Dados:** só documentos sintéticos nos testes. Nada de CPF, chave de acesso ou conteúdo de documento nos logs.

- **Telas:** toda chamada passa por `web/src/api/client.ts`, com caminho relativo `/api/v1`. O refresh token nunca chega ao JavaScript. Regra nova na API precisa de texto em `web/src/findings/describe.ts`. Consulta nova nas telas precisa de resposta em `web/src/demo/server.ts`, senão a demonstração publicada quebra.

## Convenções

- Código em inglês, inclusive nome de teste. Comentários, logs, mensagens de erro e documentação em português.
- Controller não tem regra de negócio nem acessa repositório. DTO é `record`; entidade JPA não sai pela API.
- Teste de unidade termina em `Test`; o que sobe container, em `IT`. Testes de API estendem `ApiIntegrationTest`.
- Regras de conferência e estados em TDD.

## Fim de uma fase

1. Testes verdes e critério de pronto atendido.
2. Atualize `docs/ROADMAP.md`, os outros docs afetados, o "Estado atual" do README e o roadmap em `landing/site/index.html`.
3. Deixe sem commit, diga o que foi e o que não foi testado e peça o ok. Cada commit e cada push precisa de um ok próprio.
