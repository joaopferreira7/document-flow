#!/usr/bin/env bash
# Apaga os dados e os arquivos de uma organização. Não tem volta: faça um backup antes.
#   scripts/delete-organization.sh <id da organização> --apagar
# PROJECT e COMPOSE_FILE escolhem o ambiente (padrão: o de produção).
set -euo pipefail
cd "$(dirname "$0")/.."
PROJECT=${PROJECT:-documentflow-prod}
COMPOSE_FILE=${COMPOSE_FILE:-compose.prod.yaml}
ORG=${1:-}
if [[ ! $ORG =~ ^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$ || ${2:-} != --apagar ]]; then
    echo "uso: $0 <id da organização> --apagar" >&2
    exit 2
fi
compose() { docker compose -p "$PROJECT" -f "$COMPOSE_FILE" "$@"; }

compose exec -T postgres psql -U postgres -d documentflow -v ON_ERROR_STOP=1 -v org="$ORG" \
    --single-transaction -q < scripts/delete-organization.sql
MSYS_NO_PATHCONV=1 docker run --rm -v "${PROJECT}_files:/files" postgres:18 rm -rf "/files/$ORG"
echo "Organização $ORG apagada."
