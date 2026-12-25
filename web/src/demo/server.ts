import recorded from './recorded.json'

/**
 * A API da demonstração publicada sem servidor. Responde às consultas das telas com o que a API de
 * verdade respondeu (demo/record.mjs) e recusa o resto, como ela recusa para uma conta só de leitura.
 */
export async function recordedApi(url: string, init: RequestInit = {}): Promise<Response> {
  const { pathname, searchParams: query } = new URL(url, 'http://recorded')
  const path = pathname.replace('/api/v1', '')
  // não há o que proteger: quem abre a demonstração já entra, com uma conta que só consulta
  if (path === '/auth/refresh') return Response.json({ accessToken: 'demonstracao', organization: recorded.organization })
  if ((init.method ?? 'GET') !== 'GET') return problem(403, 'A demonstração é somente leitura.')

  switch (path) {
    case '/findings':
      return paged(recorded.findings, query, ['status', 'severity', 'invoiceId', 'purchaseOrderId', 'paymentId'])
    case '/documents':
      return paged(recorded.documents, query, ['status', 'type'])
    case '/members':
      return paged(recorded.members, query, [])
    case '/invoices':
      return paged(recorded.invoices, query, ['accessKey'])
    case '/links/invoice-orders':
      return paged(recorded.invoiceOrders, query, ['invoiceId', 'purchaseOrderId'])
    case '/links/invoice-items':
      return paged(recorded.invoiceItems, query, ['purchaseOrderId'])
    case '/links/payments':
      return paged(recorded.paymentLinks, query, ['invoiceId'])
    case '/reconciliation-runs':
      return paged(recorded.runs, query, [])
    case '/reports/summary':
      return Response.json(summaryOf(query.get('status') ?? 'OPEN'))
    case '/reports/findings.csv':
      return csv(recorded.exports, query.get('status') ?? '', query.get('severity'))
  }

  const [, resource = '', id = '', part] = path.split('/')
  if (resource === 'csv-templates') return csv(recorded.templates, id)
  if (resource === 'documents') {
    if (part === 'issues') return paged(find<unknown[]>(recorded.issues, id) ?? [], query, [])
    if (part === 'content') return file(find<string>(recorded.files, id))
    return one(recorded.documents.find((d) => d.id === id))
  }
  const records = {
    findings: recorded.histories,
    invoices: recorded.invoiceById,
    'purchase-orders': recorded.orderById,
    payments: recorded.paymentById,
  }
  return one(find(find<object>(records, resource) ?? {}, id))
}

function paged(records: unknown[], query: URLSearchParams, filters: string[]): Response {
  const found = records.filter((record) =>
    filters.every((name) => !query.has(name) || (record as Record<string, unknown>)[name] === query.get(name)))
  const page = Number(query.get('page') ?? 0)
  const size = Number(query.get('size') ?? 20)
  return Response.json({
    content: found.slice(page * size, (page + 1) * size),
    page,
    size,
    totalElements: found.length,
    totalPages: Math.ceil(found.length / size),
  })
}

const find = <T>(records: object, key: string): T | undefined =>
  Object.hasOwn(records, key) ? (records as Record<string, T>)[key] : undefined

const one = (record: unknown): Response =>
  record === undefined ? problem(404, 'Registro não encontrado.') : Response.json(record)

/** O resumo gravado é o das abertas; as outras situações saem das próprias divergências. */
function summaryOf(status: string) {
  const found = recorded.findings.filter((f) => f.status === status)
  return {
    ...recorded.summary,
    total: found.length,
    bySeverity: recorded.summary.bySeverity.map(({ severity }) =>
      ({ severity, total: found.filter((f) => f.severity === severity).length })),
  }
}

function csv(files: object, name: string, severity: string | null = null): Response {
  const whole = find<string>(files, name)
  // a gravidade é a primeira coluna
  const text = severity === null ? whole
    : whole?.split('\r\n').filter((row, index) => index === 0 || row === '' || row.startsWith(`"${severity}"`)).join('\r\n')
  return text === undefined ? problem(404, 'Arquivo não encontrado.') : new Response(text, { headers: { 'Content-Type': 'text/csv; charset=utf-8' } })
}

/** Os arquivos de samples/, guardados em base64 porque dois são PDF. */
function file(base64: string | undefined): Response {
  return base64 === undefined ? problem(404, 'Arquivo não encontrado.')
    : new Response(Uint8Array.from(atob(base64), (c) => c.charCodeAt(0)))
}

const problem = (status: number, detail: string): Response => Response.json({ detail }, { status })
