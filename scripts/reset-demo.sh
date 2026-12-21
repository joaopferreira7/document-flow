#!/usr/bin/env bash
# Zera a demonstração pública: apaga banco, arquivos e fila e sobe de novo. Com DEMO_OWNER_PASSWORD e
# DEMO_VIEWER_PASSWORD no .env, recria as contas e os dados de exemplo antes de abrir o site.
# Os certificados e a base do antivírus ficam. Para rodar toda semana, ponha no cron.
#   scripts/reset-demo.sh --apagar-tudo
set -euo pipefail
cd "$(dirname "$0")/.."
PROJECT=${PROJECT:-documentflow-prod}
COMPOSE_FILE=${COMPOSE_FILE:-compose.prod.yaml}
ENV_FILE=${COMPOSE_ENV_FILES:-.env}
[[ ${1:-} == --apagar-tudo ]] || { echo "uso: $0 --apagar-tudo" >&2; exit 2; }
compose() { docker compose -p "$PROJECT" -f "$COMPOSE_FILE" "$@"; }
# só as variáveis da demonstração: o .env tem chaves que o shell não lê
setting() { grep -m1 "^$1=" "$ENV_FILE" 2>/dev/null | cut -d= -f2- | tr -d '\r' || true; }

export DEMO_OWNER_EMAIL=${DEMO_OWNER_EMAIL:-$(setting DEMO_OWNER_EMAIL)}
export DEMO_OWNER_PASSWORD=${DEMO_OWNER_PASSWORD:-$(setting DEMO_OWNER_PASSWORD)}
export DEMO_VIEWER_EMAIL=${DEMO_VIEWER_EMAIL:-$(setting DEMO_VIEWER_EMAIL)}
export DEMO_VIEWER_PASSWORD=${DEMO_VIEWER_PASSWORD:-$(setting DEMO_VIEWER_PASSWORD)}
SEED_PORT=${SEED_PORT:-18080}
export SEED_PORT

# confere antes de apagar
if [[ -n $DEMO_VIEWER_PASSWORD ]]; then
    for name in DEMO_OWNER_EMAIL DEMO_OWNER_PASSWORD DEMO_VIEWER_EMAIL; do
        [[ -n ${!name} ]] || { echo "falta $name no $ENV_FILE" >&2; exit 2; }
    done
    for name in DEMO_OWNER_PASSWORD DEMO_VIEWER_PASSWORD; do
        value=${!name}
        [[ ${#value} -ge 10 && ${#value} -le 128 && $value != *[\"\\]* ]] \
            || { echo "$name: de 10 a 128 caracteres, sem aspas nem barra invertida" >&2; exit 2; }
    done
fi

compose down
docker volume rm -f "${PROJECT}_pgdata" "${PROJECT}_files" "${PROJECT}_queue" > /dev/null

if [[ -n $DEMO_VIEWER_PASSWORD ]]; then
    # sem o Caddy, ninguém de fora alcança a aplicação enquanto o cadastro está aberto
    compose -f compose.seed.yaml up -d app
    export BASE_URL="http://127.0.0.1:$SEED_PORT"
    for _ in $(seq 150); do
        curl -sf "$BASE_URL/actuator/health" > /dev/null && break
        sleep 2
    done
    bash scripts/seed-demo.sh || { compose down; echo "a carga falhou; o site ficou fora do ar" >&2; exit 1; }
fi
# recria a aplicação com o cadastro fechado e sem porta própria, e sobe o Caddy
compose up -d
