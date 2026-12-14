# DocumentFlow

[![CI](https://github.com/joaopferreira7/document-flow/actions/workflows/ci.yml/badge.svg)](https://github.com/joaopferreira7/document-flow/actions/workflows/ci.yml)

Back-end que confere nota fiscal, pedido de compra e pagamento e aponta o que não bate: preço acima do pedido, CNPJ trocado, nota paga duas vezes.

Projeto pessoal de portfólio, em Java 21 e Spring Boot 4.2, construído em fases com critério de pronto.

## Estado atual

**Fase 0, Fundação.** A aplicação sobe, conecta no PostgreSQL e no RabbitMQ, aplica as migrações e responde em `/actuator/health`. As funcionalidades de negócio começam na Fase 1. O plano completo está em [docs/ROADMAP.md](docs/ROADMAP.md).

O que já existe:

- Monólito modular com os pacotes de cada módulo e um teste que falha se um módulo usar o interior de outro (Spring Modulith)
- PostgreSQL 18 com Flyway e **dois usuários**: o Flyway altera a estrutura; a aplicação só lê e escreve dados. Um teste prova que a aplicação não consegue criar tabela
- Erros em ProblemDetail (RFC 9457), com `X-Correlation-Id` em toda resposta e nos logs
- API fechada por padrão: só health, info e a documentação são públicos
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

## Documentação

| Documento | Conteúdo |
|---|---|
| [PRODUCT](docs/PRODUCT.md) | Problema, usuários, escopo do MVP e o que fica de fora |
| [REQUIREMENTS](docs/REQUIREMENTS.md) | Requisitos funcionais e não funcionais |
| [ARCHITECTURE](docs/ARCHITECTURE.md) | Decisões e alternativas, módulos, fluxo, segurança, testes |
| [DATABASE](docs/DATABASE.md) | Modelo de dados e regras de integridade |
| [ROADMAP](docs/ROADMAP.md) | Fases e critérios de pronto |
