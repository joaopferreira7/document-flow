import { get } from '../api/client'
import type {
  Finding, FindingStatus, Invoice, ItemLink, Order, OrderLink, Page, Payment, PaymentLink, Severity,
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
  return { invoice, order, payment, document, billed }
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
