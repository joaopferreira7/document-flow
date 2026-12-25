import { get } from '../api/client'
import type {
  Finding, FindingStatus, Invoice, ItemLink, Member, Order, OrderLink, Page, Payment, PaymentLink, Severity,
} from '../api/types'
import { cents } from '../format'
import { type Related, SEVERITIES } from './describe'

const BATCH = 20

/** Onde a próxima leitura começa. */
export interface Cursor {
  severity: number
  page: number
  /** Quantas desta página já foram no lote anterior. */
  skip?: number
}

export interface Batch {
  findings: Finding[]
  next: Cursor | null
}

/**
 * Um lote da lista, das críticas para as baixas. A API devolve sempre da mais nova para a mais antiga,
 * então a ordem por gravidade vem de ler uma gravidade de cada vez. Lê até achar a primeira que não cabe:
 * só assim sabe se ainda há o que mostrar.
 */
export async function loadBatch(
  status: FindingStatus, start: Cursor, size = BATCH, severities: readonly Severity[] = SEVERITIES,
): Promise<Batch> {
  const findings: Finding[] = []
  let { severity, page, skip = 0 } = start
  while (severity < severities.length) {
    const result = await get<Page<Finding>>('/findings', { status, severity: severities[severity], page, size })
    const room = size - findings.length
    const unread = result.content.slice(skip)
    findings.push(...unread.slice(0, room))
    if (unread.length > room) return { findings, next: { severity, page, skip: skip + room } }
    skip = 0
    if (page + 1 < result.totalPages) {
      page++
    } else {
      severity++
      page = 0
    }
  }
  return { findings, next: null }
}

/** Todas as páginas, para o que é pequeno: as notas de um pedido, os membros. */
async function all<T>(path: string, params: Record<string, string>): Promise<T[]> {
  const found: T[] = []
  for (let page = 0, total = 1; page < total; page++) {
    const result = await get<Page<T>>(path, { ...params, page, size: 100 })
    found.push(...result.content)
    total = result.totalPages
  }
  return found
}

export const loadMembers = () => all<Member>('/members', {})

/** A chave de um caso do painel: `order:id`, `invoice:id` ou `payment:id`. */
export const isCaseKey = (key: string | null): key is string => /^(order|invoice|payment):[\w-]+$/.test(key ?? '')

/**
 * As divergências de um caso do painel, das críticas para as baixas. Uma nota de dois pedidos aparece aqui nos dois;
 * `loadCases` a conta só no primeiro.
 */
export async function loadCaseFindings(key: string, status: FindingStatus): Promise<Batch> {
  const [kind, id] = key.split(':') as [string, string]
  const find = (params: Record<string, string>) => all<Finding>('/findings', { status, ...params })
  let found: Finding[]
  if (kind === 'order') {
    const links = await all<OrderLink>('/links/invoice-orders', { purchaseOrderId: id })
    const invoiceIds = [...new Set(links.map((l) => l.invoiceId))]
    const lists = await Promise.all([find({ purchaseOrderId: id }), ...invoiceIds.map((invoiceId) => find({ invoiceId }))])
    // uma nota pode ser de dois pedidos: a divergência que cita o outro é do caso dele
    found = lists.flat().filter((f) => !f.purchaseOrderId || f.purchaseOrderId === id)
  } else if (kind === 'invoice') {
    found = (await find({ invoiceId: id })).filter((f) => !f.purchaseOrderId)
  } else {
    found = (await find({ paymentId: id })).filter((f) => !f.purchaseOrderId && !f.invoiceId)
  }
  const unique = [...new Map(found.map((f) => [f.id, f])).values()]
  return { findings: unique.sort((a, b) => SEVERITIES.indexOf(a.severity) - SEVERITIES.indexOf(b.severity)), next: null }
}

/** Já com o artigo, para completar "Só as divergências…". */
export async function loadCaseName(key: string): Promise<string> {
  const [kind, id] = key.split(':') as [string, string]
  if (kind === 'order') return `do pedido ${(await get<Order>(`/purchase-orders/${id}`)).orderNumber}`
  if (kind === 'invoice') return `da nota ${(await loadInvoice(id)).number}`
  return `do pagamento ${(await get<Payment>(`/payments/${id}`)).externalReference}`
}

/** O registro de onde a lista tira o fornecedor e o número da nota. */
export function sourceOf(finding: Finding): string | null {
  if (finding.invoiceId) return `/invoices/${finding.invoiceId}`
  if (finding.purchaseOrderId) return `/purchase-orders/${finding.purchaseOrderId}`
  return finding.paymentId && `/payments/${finding.paymentId}`
}

export const loadInvoice = (id: string) => get<Invoice>(`/invoices/${id}`)

/** Um registro que sumiu ou falhou não pode esconder a divergência: a tela mostra o que tiver. */
const optional = <T>(id: string | null | undefined, load: (id: string) => Promise<T>): Promise<T | undefined> =>
  id ? load(id).catch(() => undefined) : Promise.resolve(undefined)

export async function loadRelated(finding: Finding): Promise<Related> {
  const [invoice, order, payment, document, billed] = await Promise.all([
    optional(finding.invoiceId, loadInvoice),
    optional(finding.purchaseOrderId, (id) => get<Order>(`/purchase-orders/${id}`)),
    optional(finding.paymentId, (id) => get<Payment>(`/payments/${id}`)),
    optional(finding.documentId, (id) => get<{ originalFilename: string }>(`/documents/${id}`)),
    finding.ruleCode === 'ORDER_TOTAL_EXCEEDED' ? optional(finding.purchaseOrderId, loadBilled) : undefined,
  ])
  return { invoice, order, payment, document, billed, files: await loadFiles(finding, { invoice, order, payment }) }
}

const LINKED_FILES = 5

/** Além do que a divergência cita: as notas somadas de um pedido e os pagamentos somados de uma nota. */
async function loadFiles(finding: Finding, { invoice, order, payment }: Related): Promise<Related['files']> {
  const linked = async <L, R>(path: string, params: Record<string, string>, load: (link: L) => Promise<R>): Promise<R[]> => {
    const links = await get<Page<L>>(path, { ...params, size: LINKED_FILES })
    return Promise.all(links.content.map(load))
  }
  const [invoices, payments] = await Promise.all([
    order && !invoice
      ? linked('/links/invoice-orders', { purchaseOrderId: order.id }, (l: OrderLink) => loadInvoice(l.invoiceId)).catch(() => [])
      : [],
    invoice && /PAYMENT|PAID$/.test(finding.ruleCode)
      ? linked('/links/payments', { invoiceId: invoice.id }, (l: PaymentLink) => get<Payment>(`/payments/${l.paymentId}`)).catch(() => [])
      : [],
  ])
  const files = new Map<string, string>()
  for (const { documentId, number } of [...(invoice ? [invoice] : []), ...invoices]) files.set(documentId, `XML da nota ${number}`)
  if (order) files.set(order.documentId, 'CSV do pedido')
  // um CSV traz vários pagamentos: o número só aparece quando há mais de um arquivo
  const sheets = [...new Set([...(payment ? [payment] : []), ...payments].map((p) => p.documentId))]
  sheets.forEach((id, index) => files.set(id, sheets.length > 1 ? `CSV de pagamentos ${index + 1}` : 'CSV de pagamentos'))
  if (finding.documentId && !files.has(finding.documentId)) files.set(finding.documentId, 'Arquivo recebido')
  return [...files].map(([documentId, name]) => ({ documentId, name }))
}

/** Quanto as notas cobraram de cada item do pedido; a cancelada não cobra, como nas regras da API. Sem todos os vínculos, melhor não mostrar por item. */
async function loadBilled(orderId: string): Promise<Record<string, number> | undefined> {
  const links = await get<Page<ItemLink>>('/links/invoice-items', { purchaseOrderId: orderId, size: 200 })
  if (links.totalPages > 1) return undefined
  const invoices = await Promise.all([...new Set(links.content.map((l) => l.invoiceId))].map(loadInvoice))
  const items = new Map(invoices.filter(isActive).flatMap((i) => i.items).map((item) => [item.id, item]))
  const billed: Record<string, number> = {}
  for (const link of links.content) {
    const item = items.get(link.invoiceItemId)
    if (item?.inProductsTotal) {
      billed[link.purchaseOrderItemId] =
        (billed[link.purchaseOrderItemId] ?? 0) + cents(item.totalAmount) - cents(item.discountAmount)
    }
  }
  return billed
}

/** Um pedido com as notas e os pagamentos dele, e o que não confere. */
export interface Case {
  key: string
  order?: Order
  invoices: Invoice[]
  /** Em centavos, sem as canceladas. O pago conta todas: pagar uma cancelada é justamente um problema. */
  invoiced: number
  paid: number
  paymentCount: number
  /** O pagamento que não achou a nota. */
  payment?: Payment
  findings: Finding[]
}

const isActive = (invoice: Invoice) => invoice.status === 'ACTIVE'

const CASE_FINDINGS = 100
const CASES = 10

/**
 * Junta as divergências abertas por pedido; sem pedido, por nota; sem nota, por pagamento. O DANFE sem
 * XML fica de fora: aparece nos documentos com pendência.
 */
export async function loadCases(): Promise<{ cases: Case[]; partial: boolean }> {
  const { findings, next } = await loadBatch('OPEN', { severity: 0, page: 0 }, CASE_FINDINGS)

  const orderOf = new Map<string, string | undefined>()
  const loose = new Set(findings.filter((f) => f.invoiceId && !f.purchaseOrderId).map((f) => f.invoiceId as string))
  await Promise.all([...loose].map(async (invoiceId) => {
    const links = await get<Page<OrderLink>>('/links/invoice-orders', { invoiceId })
    orderOf.set(invoiceId, links.content[0]?.purchaseOrderId)
  }))

  const groups = new Map<string, Finding[]>()
  for (const finding of findings) {
    const orderId = finding.purchaseOrderId ?? (finding.invoiceId && orderOf.get(finding.invoiceId))
    const key = orderId ? `order:${orderId}`
      : finding.invoiceId ? `invoice:${finding.invoiceId}`
        : finding.paymentId ? `payment:${finding.paymentId}` : null
    if (key) groups.set(key, [...(groups.get(key) ?? []), finding])
  }

  const cases = await Promise.all([...groups].slice(0, CASES).map(([key, found]) => loadCase(key, found)))
  return { cases, partial: next !== null || groups.size > CASES }
}

async function loadCase(key: string, findings: Finding[]): Promise<Case> {
  const [kind, id] = key.split(':') as [string, string]
  if (kind === 'payment') {
    const payment = await optional(id, () => get<Payment>(`/payments/${id}`))
    return { key, invoices: [], invoiced: 0, paid: cents(payment?.amount ?? 0), paymentCount: payment ? 1 : 0, payment, findings }
  }

  const [order, invoiceIds] = kind === 'order'
    ? await Promise.all([
        optional(id, () => get<Order>(`/purchase-orders/${id}`)),
        get<Page<OrderLink>>('/links/invoice-orders', { purchaseOrderId: id, size: 200 })
          .then((links) => links.content.map((l) => l.invoiceId)),
      ])
    : [undefined, [id]]
  const [invoices, links] = await Promise.all([
    Promise.all(invoiceIds.map(loadInvoice)),
    Promise.all(invoiceIds.map((invoiceId) => get<Page<PaymentLink>>('/links/payments', { invoiceId, size: 200 }))),
  ])
  const payments = links.flatMap((page) => page.content)
  return {
    key,
    order,
    invoices,
    invoiced: invoices.filter(isActive).reduce((sum, i) => sum + cents(i.totalAmount), 0),
    paid: payments.reduce((sum, p) => sum + cents(p.allocatedAmount), 0),
    paymentCount: new Set(payments.map((p) => p.paymentId)).size,
    findings,
  }
}
