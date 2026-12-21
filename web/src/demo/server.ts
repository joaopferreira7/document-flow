import recorded from './recorded.json'

/**
 * A API da demonstração publicada sem servidor. Responde às consultas das telas com o que a API de
 * verdade respondeu (demo/record.mjs) e recusa o resto, como ela recusa para uma conta só de leitura.
 */
export async function recordedApi(url: string, init: RequestInit = {}): Promise<Response> {
  const { pathname, searchParams: query } = new URL(url, 'http://recorded')
  const path = pathname.replace('/api/v1', '')
  if (path.startsWith('/auth/')) return session(path)
  if ((init.method ?? 'GET') !== 'GET') return problem(403, 'A demonstração é somente leitura.')

  switch (path) {
    case '/findings':
      return paged(recorded.findings, query, ['status', 'severity'])
    case '/documents':
      return paged(recorded.documents, query, ['status', 'type'])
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
      return Response.json(recorded.summary)
    case '/reports/findings.csv':
      return csv(recorded.exports, query.get('status') ?? '')
  }

  const [, resource = '', id = '', part] = path.split('/')
  if (resource === 'csv-templates') return csv(recorded.templates, id)
  if (resource === 'documents') {
    if (part === 'issues') return paged(find<unknown[]>(recorded.issues, id) ?? [], query, [])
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

/** Some ao fechar a aba. Não há o que proteger: serve só para recarregar a página sem voltar à entrada. */
const ENTERED = 'documentflow-demo'

function session(path: string): Response {
  if (path === '/auth/logout') {
    sessionStorage.removeItem(ENTERED)
    return new Response(null, { status: 204 })
  }
  if (path === '/auth/login') sessionStorage.setItem(ENTERED, 'true')
  return sessionStorage.getItem(ENTERED)
    ? Response.json({ accessToken: 'demonstracao', organization: recorded.organization })
    : problem(401, 'Entre para continuar.')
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

function csv(files: object, name: string): Response {
  const text = find<string>(files, name)
  return text === undefined ? problem(404, 'Arquivo não encontrado.') : new Response(text, { headers: { 'Content-Type': 'text/csv; charset=utf-8' } })
}

const problem = (status: number, detail: string): Response => Response.json({ detail }, { status })
