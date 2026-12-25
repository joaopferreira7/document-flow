// Grava as respostas da API que a demonstração sem servidor usa (src/demo/recorded.json).
// Antes: a API no ar com uma organização nova de samples/demo.sh. Uso:
//   DEMO_EMAIL=... DEMO_PASSWORD=... node demo/record.mjs     (BASE_URL é opcional)
// Reconhece uma divergência e descarta outra, para as três situações terem o que mostrar.
import { writeFile } from 'node:fs/promises'

const { BASE_URL = 'http://localhost:8080', DEMO_EMAIL, DEMO_PASSWORD } = process.env
if (!DEMO_EMAIL || !DEMO_PASSWORD) throw new Error('Informe DEMO_EMAIL e DEMO_PASSWORD.')

let token
async function call(path, init = {}) {
  const response = await fetch(`${BASE_URL}/api/v1${path}`, {
    ...init,
    headers: { 'Content-Type': 'application/json', ...(token && { Authorization: `Bearer ${token}` }) },
  })
  if (!response.ok) throw new Error(`${path}: ${response.status} ${await response.text()}`)
  return response
}
const get = async (path) => (await call(path)).json()
const post = async (path, body) => (await call(path, { method: 'POST', body: JSON.stringify(body) })).json()
async function all(path) {
  const page = await get(`${path}${path.includes('?') ? '&' : '?'}size=100`)
  if (page.totalPages > 1) throw new Error(`${path}: mais de 100 registros; a demonstração é para poucos dados.`)
  return page.content
}
const byId = async (path, records) =>
  Object.fromEntries(await Promise.all(records.map(async ({ id }) => [id, await get(`${path}/${id}`)])))
// text() tiraria a marca do início do arquivo, que o Excel usa para ler os acentos
const csv = async (path) =>
  new TextDecoder('utf-8', { ignoreBOM: true }).decode(await (await call(path)).arrayBuffer())

const base64 = async (path) => Buffer.from(await (await call(path)).arrayBuffer()).toString('base64')

const session = await post('/auth/login', { email: DEMO_EMAIL, password: DEMO_PASSWORD })
token = session.accessToken

const open = await all('/findings?status=OPEN')
const decide = (rule, action, comment) => {
  const finding = open.find((f) => f.ruleCode === rule)
  return finding && post(`/findings/${finding.id}/${action}`, { version: finding.version, comment })
}
await decide('ORDER_NOT_INVOICED', 'acknowledge')
await decide('PAYMENT_WITHOUT_INVOICE', 'dismiss', 'Pagamento de um serviço, que não tem NF-e.')

const [findings, documents, invoices, orders, payments, runs, summary, members] = await Promise.all([
  all('/findings'), all('/documents'), all('/invoices'), all('/purchase-orders'), all('/payments'),
  all('/reconciliation-runs'), get('/reports/summary?status=OPEN'), all('/members'),
])
const [histories, invoiceById, orderById, issues, invoiceOrders, invoiceItems, paymentLinks, exports, templates, files] =
  await Promise.all([
    byId('/findings', findings),
    byId('/invoices', invoices),
    byId('/purchase-orders', orders),
    Promise.all(documents.map(async ({ id }) => [id, await all(`/documents/${id}/issues`)])).then(Object.fromEntries),
    all('/links/invoice-orders'), all('/links/invoice-items'), all('/links/payments'),
    Promise.all(['OPEN', 'ACKNOWLEDGED', 'DISMISSED'].map(async (s) => [s, await csv(`/reports/findings.csv?status=${s}`)]))
      .then(Object.fromEntries),
    Promise.all(['PURCHASE_ORDER_CSV', 'PAYMENT_CSV'].map(async (t) => [t, await csv(`/csv-templates/${t}`)]))
      .then(Object.fromEntries),
    Promise.all(documents.map(async ({ id }) => [id, await base64(`/documents/${id}/content`)])).then(Object.fromEntries),
  ])

const recorded = {
  organization: { id: session.organization.id, name: session.organization.name, role: 'VIEWER' },
  findings, histories, documents, issues, invoices, invoiceById, orderById,
  paymentById: Object.fromEntries(payments.map((p) => [p.id, p])),
  invoiceOrders, invoiceItems, paymentLinks, runs, summary, exports, templates, files,
  // só o que a tela mostra: o e-mail não precisa ir para a página publicada
  members: members.map(({ userId, fullName }) => ({ userId, fullName })),
}
await writeFile(new URL('../src/demo/recorded.json', import.meta.url), `${JSON.stringify(recorded, null, 1)}\n`)
console.log(`${findings.length} divergências, ${documents.length} documentos, ${invoices.length} notas, ${orders.length} pedidos, ${payments.length} pagamentos.`)
