#!/usr/bin/env bash
# Restaura um backup num ambiente parado. Substitui o banco e os arquivos do projeto.
#   scripts/restore.sh backups/<data e hora> --substituir
set -euo pipefail
cd "$(dirname "$0")/.."
PROJECT=${PROJECT:-documentflow-prod}
COMPOSE_FILE=${COMPOSE_FILE:-compose.prod.yaml}
DIR=${1:-}
if [[ -z $DIR || ! -f $DIR/db.dump || ${2:-} != --substituir ]]; then
    echo "uso: $0 <pasta do backup> --substituir" >&2
    exit 2
fi
(cd "$DIR" && sha256sum --quiet -c SHA256SUMS)
compose() { docker compose -p "$PROJECT" -f "$COMPOSE_FILE" "$@"; }

compose stop app 2>/dev/null || true
compose up -d --wait postgres
compose exec -T postgres pg_restore -U postgres -d documentflow --clean --if-exists --exit-on-error < "$DIR/db.dump"
docker volume create "${PROJECT}_files" > /dev/null
MSYS_NO_PATHCONV=1 docker run --rm -i -v "${PROJECT}_files:/files" postgres:18 \
    sh -c 'rm -rf /files/* /files/.staging && tar -C /files -xf -' < "$DIR/files.tar"
compose up -d
echo "Restaurado de $DIR"
