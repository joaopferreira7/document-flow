#!/usr/bin/env bash
# Demonstração de ponta a ponta com os dados inventados desta pasta.
# Antes: docker compose --profile full up --build
# Uso:   bash samples/demo.sh            (ou BASE_URL=http://host:porta bash samples/demo.sh)
# Só precisa de bash e curl. Cada execução cadastra uma organização nova.
# DEMO_OWNER_EMAIL e DEMO_OWNER_PASSWORD escolhem a conta criada (padrão: uma nova, de exemplo).
set -euo pipefail

cd "$(dirname "$0")"
BASE_URL="${BASE_URL:-http://localhost:8080}"
API="$BASE_URL/api/v1"

fail() { echo "ERRO: $*" >&2; exit 1; }
# primeiro valor de um campo de texto ou número num JSON de uma linha
field() { grep -o "\"$1\":\"\?[^\",}]*" | head -n 1 | sed "s/\"$1\":\"\?//"; }
get() { curl -sS --fail-with-body "$API$1" -H "Authorization: Bearer $TOKEN"; }

curl -sS --fail "$BASE_URL/actuator/health" > /dev/null || fail "a aplicação não responde em $BASE_URL"

echo "1. Cadastrando a organização e a empresa que compra"
EMAIL="${DEMO_OWNER_EMAIL:-demo-$(date +%s)-$RANDOM@exemplo.com.br}"
PASSWORD="${DEMO_OWNER_PASSWORD:-uma-senha-de-demonstracao}"
AUTH=$(curl -sS --fail-with-body -X POST "$API/auth/register" -H 'Content-Type: application/json' -d "{
  \"organizationName\": \"Comercial Exemplo\", \"fullName\": \"Ana Souza\",
  \"email\": \"$EMAIL\", \"password\": \"$PASSWORD\",
  \"company\": {\"taxId\": \"12.ABC.345/01DE-35\", \"legalName\": \"Empresa Exemplo Ltda\"}}")
TOKEN=$(echo "$AUTH" | field accessToken)
[ -n "$TOKEN" ] || fail "o cadastro não devolveu o token"

send() { # arquivo [tipo do CSV]
  local extra=()
  [ -n "${2:-}" ] && extra=(-F "type=$2")
  curl -sS --fail-with-body "$API/documents" -H "Authorization: Bearer $TOKEN" -F "file=@$1" "${extra[@]}" > /dev/null
  echo "   $1"
}

echo "2. Enviando os documentos"
send nota.xml
send pedidos.csv PURCHASE_ORDER_CSV
send pagamentos.csv PAYMENT_CSV
send danfe.pdf
send danfe-sem-xml.pdf

echo "3. Esperando o processamento"
waiting() { get "/documents?size=1&status=$1" | field totalElements; }
for _ in $(seq 60); do
  [ "$(waiting QUEUED)$(waiting PROCESSING)" = "00" ] && break
  sleep 1
done
[ "$(waiting QUEUED)$(waiting PROCESSING)" = "00" ] || fail "o processamento não terminou em 60 s"
[ "$(waiting PROCESSED)" = "5" ] || fail "algum documento não foi processado; veja GET /documents"

echo "4. Conferindo"
RUN=$(curl -sS --fail-with-body -X POST "$API/reconciliation-runs" -H "Authorization: Bearer $TOKEN" | field id)
for _ in $(seq 60); do
  STATUS=$(get "/reconciliation-runs?size=20" | grep -o "\"id\":\"$RUN\",\"trigger\":\"[A-Z_]*\",\"status\":\"[A-Z]*" | sed 's/.*"//')
  [ "$STATUS" = "SUCCEEDED" ] && break
  [ "$STATUS" = "FAILED" ] && fail "a conferência falhou"
  sleep 1
done
[ "$STATUS" = "SUCCEEDED" ] || fail "a conferência não terminou em 60 s"

echo
echo "Documentos da nota 1042 (o XML e o DANFE se encontram pela chave de acesso):"
get "/documents?accessKey=35260912345678000195550010000010421202609103" \
  | grep -o '"type":"[A-Z_]*","status":"[A-Z]*"' | sed 's/"type":"/   /; s/","status":"/  /; s/"$//'

echo
echo "Resumo das divergências pendentes:"
get "/reports/summary"
echo
echo
get "/reports/findings.csv" > divergencias.csv
echo "Planilha com cada divergência: samples/divergencias.csv"
echo "O DANFE sem XML (nota 1043) vira divergência na conferência do dia seguinte."
echo "Para olhar pela API, entre com $EMAIL e a senha deste script em $BASE_URL/swagger-ui.html"
