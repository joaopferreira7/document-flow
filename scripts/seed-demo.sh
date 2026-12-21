#!/usr/bin/env bash
# Carrega a demonstração numa instalação vazia: a conta do dono, os dados inventados de samples/ e uma
# conta só de leitura, para visitantes. Precisa do cadastro aberto (compose.seed.yaml); quem chama é o
# scripts/reset-demo.sh. Senhas de 10 a 128 caracteres, sem aspas nem barra invertida.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${BASE_URL:?}" "${DEMO_OWNER_EMAIL:?}" "${DEMO_OWNER_PASSWORD:?}" "${DEMO_VIEWER_EMAIL:?}" "${DEMO_VIEWER_PASSWORD:?}"
API="$BASE_URL/api/v1"
field() { grep -o "\"$1\":\"[^\"]*" | head -n 1 | sed "s/\"$1\":\"//"; }
# o corpo vai pela entrada padrão, para a senha não aparecer na lista de processos
post() { curl -sS --fail-with-body -X POST "$API$1" -H 'Content-Type: application/json' "${@:2}" -d @-; }

DEMO_OWNER_EMAIL="$DEMO_OWNER_EMAIL" DEMO_OWNER_PASSWORD="$DEMO_OWNER_PASSWORD" BASE_URL="$BASE_URL" \
    bash samples/demo.sh > /dev/null

TOKEN=$(printf '{"email":"%s","password":"%s"}' "$DEMO_OWNER_EMAIL" "$DEMO_OWNER_PASSWORD" \
    | post /auth/login | field accessToken)
INVITE=$(printf '{"email":"%s","role":"VIEWER"}' "$DEMO_VIEWER_EMAIL" \
    | post /invitations -H "Authorization: Bearer $TOKEN" | field token)
printf '{"token":"%s","fullName":"Visitante","password":"%s"}' "$INVITE" "$DEMO_VIEWER_PASSWORD" \
    | post /invitations/accept > /dev/null
echo "Demonstração carregada. Visitantes entram com $DEMO_VIEWER_EMAIL e a senha de DEMO_VIEWER_PASSWORD."
