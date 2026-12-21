#!/usr/bin/env bash
# Copia o banco e os arquivos enviados para backups/<data e hora>/.
# PROJECT e COMPOSE_FILE escolhem o ambiente (padrão: o de produção). A fila não entra: o banco é a
# fonte da verdade e os jobs pendentes são avisados de novo.
set -euo pipefail
cd "$(dirname "$0")/.."
PROJECT=${PROJECT:-documentflow-prod}
COMPOSE_FILE=${COMPOSE_FILE:-compose.prod.yaml}
DIR=${1:-backups/$(date +%Y%m%d-%H%M%S)}
mkdir -p "$DIR"
chmod 700 "$DIR"

# o banco primeiro: um arquivo é gravado antes de o banco apontar para ele, então todo o que o banco
# copiado cita já está no disco quando os arquivos são copiados
docker compose -p "$PROJECT" -f "$COMPOSE_FILE" exec -T postgres \
    pg_dump -U postgres -d documentflow -Fc > "$DIR/db.dump"
MSYS_NO_PATHCONV=1 docker run --rm -v "${PROJECT}_files:/files:ro" postgres:18 tar -C /files -cf - . \
    > "$DIR/files.tar"
(cd "$DIR" && sha256sum db.dump files.tar > SHA256SUMS)
echo "Backup em $DIR"
