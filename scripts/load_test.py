#!/usr/bin/env python3
"""Mede os RNF-04, 05 e 06 contra um ambiente local do compose, só com dados inventados.

    docker compose -p df-carga --profile full up --build -d
    python scripts/load_test.py --project df-carga
    docker compose -p df-carga --profile full down -v

Grava dados no banco do projeto informado: use um projeto descartável, nunca o seu.
"""
import argparse
import json
import pathlib
import statistics
import subprocess
import sys
import time
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor

ROOT = pathlib.Path(__file__).resolve().parent.parent
FIXTURE = (ROOT / "src/test/resources/fixtures/nfe/nota.xml").read_text(encoding="utf-8")
FIXTURE_KEY = "35260912345678000195550010000010421202609103"


def access_key(number):
    body = FIXTURE_KEY[:25] + f"{number:09d}" + "1" + f"{number:08d}"
    weights = sum(int(c) * (2 + i % 8) for i, c in enumerate(reversed(body)))
    digit = 11 - weights % 11
    return body + str(0 if digit >= 10 else digit)


def nfe(number):
    key = access_key(number)
    xml = FIXTURE.replace(FIXTURE_KEY, key)
    xml = xml.replace("<nNF>1042</nNF>", f"<nNF>{number}</nNF>")
    xml = xml.replace("<cNF>20260910</cNF>", f"<cNF>{number:08d}</cNF>")
    return xml.replace("<cDV>3</cDV>", f"<cDV>{key[-1]}</cDV>").encode("utf-8")


def large_orders_csv(number):
    header = (ROOT / "src/test/resources/fixtures/csv/pedidos.csv").read_text(encoding="utf-8").splitlines()
    head, sample = header[0], header[1]
    fields = sample.split(";")
    lines = [head]
    size = len(head)
    order = 0
    while size < 950_000:
        order += 1
        row = list(fields)
        row[2] = f"CARGA-{number}-{order}"
        line = ";".join(row)
        lines.append(line)
        size += len(line) + 1
    return ("\n".join(lines) + "\n").encode("utf-8")


class Api:
    def __init__(self, base):
        self.base = base + "/api/v1"
        self.token = None

    def call(self, method, path, body=None, content_type="application/json"):
        request = urllib.request.Request(self.base + path, data=body, method=method)
        if self.token:
            request.add_header("Authorization", "Bearer " + self.token)
        if body is not None:
            request.add_header("Content-Type", content_type)
        with urllib.request.urlopen(request, timeout=300) as response:
            data = response.read()
        return json.loads(data) if data else None

    def upload(self, name, content, kind=None):
        boundary = uuid.uuid4().hex
        parts = []
        if kind:
            parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="type"\r\n\r\n{kind}\r\n'.encode())
        parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{name}"\r\n'
                     "Content-Type: application/octet-stream\r\n\r\n".encode() + content + b"\r\n")
        parts.append(f"--{boundary}--\r\n".encode())
        return self.call("POST", "/documents", b"".join(parts), "multipart/form-data; boundary=" + boundary)


def p95(values):
    return statistics.quantiles(values, n=20)[-1] if len(values) > 1 else values[0]


def timed(work):
    started = time.perf_counter()
    result = work()
    return (time.perf_counter() - started) * 1000, result


def psql(project, sql):
    command = ["docker", "compose", "-p", project, "exec", "-T", "postgres", "psql", "-U", "postgres",
               "-d", "documentflow", "-v", "ON_ERROR_STOP=1", "-tA"]
    done = subprocess.run(command, input=sql, capture_output=True, text=True, encoding="utf-8", cwd=ROOT)
    if done.returncode:
        sys.exit(done.stderr)
    return done.stdout.strip()


def wait_for_queue(project):
    while psql(project, "SELECT count(*) FROM processing_job WHERE status IN ('PENDING','RUNNING')") != "0":
        time.sleep(1)


def report(name, values, limit_ms):
    worst = p95(values)
    verdict = "ok" if worst < limit_ms else "FORA DA META"
    print(f"{name}: {len(values)} medidas, mediana {statistics.median(values):.0f} ms, "
          f"p95 {worst:.0f} ms (meta {limit_ms} ms) {verdict}", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", required=True, help="projeto descartável do compose")
    parser.add_argument("--base", default="http://localhost:8080")
    parser.add_argument("--invoices", type=int, default=100_000)
    args = parser.parse_args()
    if args.project == "documentflow":
        sys.exit("Use um projeto descartável: este é o do ambiente de desenvolvimento.")

    api = Api(args.base)
    email = f"carga-{uuid.uuid4().hex[:10]}@exemplo.com.br"
    api.token = api.call("POST", "/auth/register", json.dumps({
        "organizationName": "Carga", "fullName": "Teste de Carga", "email": email,
        "password": "uma-senha-de-carga-123",
        "company": {"taxId": "12.ABC.345/01DE-35", "legalName": "Comercial Exemplo Ltda"}}).encode())["accessToken"]
    organization = psql(args.project, f"""SELECT organization_id FROM membership m
        JOIN app_user u ON u.id = m.user_id WHERE u.email = '{email}'""")

    # RNF-04: resposta do envio, arquivos de até 1 MB, 10 ao mesmo tempo
    files = [(f"nota-{n}.xml", nfe(10_000 + n), None) for n in range(100)]
    files += [(f"pedidos-{n}.csv", large_orders_csv(n), "PURCHASE_ORDER_CSV") for n in range(10)]
    with ThreadPoolExecutor(10) as pool:
        times = list(pool.map(lambda f: timed(lambda: api.upload(*f))[0], files))
    report("RNF-04 envio", times, 500)
    wait_for_queue(args.project)

    # RNF-05: do envio até processada, a 2 notas por segundo (20 vezes a média da premissa de volume)
    def processed_in(number):
        time.sleep(number * 0.5)
        started = time.perf_counter()
        document = api.upload(f"ritmo-{number}.xml", nfe(20_000 + number))["id"]
        while api.call("GET", f"/documents/{document}")["status"] in ("QUEUED", "PROCESSING"):
            time.sleep(0.2)
        return (time.perf_counter() - started) * 1000

    with ThreadPoolExecutor(64) as pool:
        times = list(pool.map(processed_in, range(60)))
    report("RNF-05 processamento", times, 30_000)
    wait_for_queue(args.project)
    conference = [float(v) for v in psql(args.project, f"""SELECT extract(epoch FROM finished_at - created_at) * 1000
        FROM processing_job WHERE job_type = 'RECONCILIATION' AND organization_id = '{organization}'
          AND finished_at IS NOT NULL""").splitlines()]
    report("RNF-05 conferência (da fila ao fim)", conference, 30_000)

    # RNF-06: listagens com muitas notas na organização
    print(f"criando {args.invoices} notas direto no banco...", flush=True)
    psql(args.project, f"""
        INSERT INTO invoice (id, organization_id, company_id, business_partner_id, source_document_id, access_key,
            series, number, issued_at, products_amount, total_amount, authorization_protocol, status,
            created_at, updated_at)
        SELECT gen_random_uuid(), i.organization_id, i.company_id, i.business_partner_id, i.source_document_id,
            k.body || CASE WHEN 11 - k.sum % 11 >= 10 THEN 0 ELSE 11 - k.sum % 11 END,
            2, k.n, now() - k.n * interval '1 minute', 100, 100, '135260000000001', 'ACTIVE', now(), now()
        FROM (SELECT * FROM invoice WHERE organization_id = '{organization}' LIMIT 1) i,
             (SELECT n, body,
                  -- dígito verificador da chave: módulo 11 com pesos de 2 a 9, da direita para a esquerda
                  (SELECT sum(substr(reverse(body), p, 1)::int * (2 + (p - 1) % 8))
                     FROM generate_series(1, 43) p) AS sum
              FROM (SELECT n, '352601' || '12345678000195' || '55' || lpad(n::text, 21, '0') AS body
                    FROM generate_series(1, {args.invoices}) n) b) k;
        ANALYZE invoice;""")
    for name, path in [("notas", "/invoices?size=20"), ("notas, página 200", "/invoices?size=20&page=200"),
                       ("documentos", "/documents?size=20"), ("divergências", "/findings?size=20")]:
        times = [timed(lambda: api.call("GET", path))[0] for _ in range(30)]
        report(f"RNF-06 {name}", times, 300)

    # conferência da organização inteira, agora com o volume grande
    started = time.perf_counter()
    api.call("POST", "/reconciliation-runs")
    wait_for_queue(args.project)
    outcome = psql(args.project, f"""SELECT status || ' ' || coalesce(last_error_code, '') FROM processing_job
        WHERE job_type = 'RECONCILIATION' AND organization_id = '{organization}' ORDER BY created_at DESC LIMIT 1""")
    print(f"conferência com {args.invoices} notas: {time.perf_counter() - started:.0f} s, {outcome}")
    times = [timed(lambda: api.call("GET", "/reports/summary"))[0] for _ in range(10)]
    print(f"resumo com o volume grande (sem meta nos requisitos): mediana {statistics.median(times):.0f} ms, "
          f"p95 {p95(times):.0f} ms")


if __name__ == "__main__":
    main()
