import { get, post, remove } from '../api/client'
import type { Finding, Invoice, InvoiceSummary, ItemLink, Order, OrderLink, OrderSummary, Page, Payment, PaymentLink } from '../api/types'
import { day, money, quantity } from '../format'
import { loadInvoice } from './load'

/** O que falta ligar em cada regra; as outras não se resolvem com um vínculo novo. */
export type LinkKind = 'order' | 'item' | 'invoice'
const LINKS: Record<string, LinkKind> = {
  INVOICE_WITHOUT_ORDER: 'order',
  ORDER_REFERENCE_NOT_FOUND: 'order',
  ITEM_NOT_IN_ORDER: 'item',
  PAYMENT_WITHOUT_INVOICE: 'invoice',
}
export const linkKindOf = (finding: Finding): LinkKind | null => LINKS[finding.ruleCode] ?? null

/** As comparações que saem erradas quando o vínculo está errado. */
export type UnlinkKind = 'order' | 'payment'
const PAID = ['PAYMENT_AMOUNT_MISMATCH', 'PAYMENT_DUPLICATE', 'CANCELLED_INVOICE_PAID']
export function unlinkKindOf(finding: Finding): UnlinkKind | null {
  if (finding.purchaseOrderId && finding.ruleCode !== 'ORDER_NOT_INVOICED') return 'order'
  return finding.invoiceId && PAID.includes(finding.ruleCode) ? 'payment' : null
}

export interface Candidate {
  id: string
  name: string
  about: string
}
export interface Candidates {
  found: Candidate[]
  /** Quantos registros a busca achou e quantos foram lidos: dos itens, contam os pedidos. */
  total: number
  read: number
}

const SHOWN = 10

/** Sem número, os do mesmo fornecedor; com número, os de qualquer um: a outra filial é outro fornecedor. */
export async function loadCandidates(kind: LinkKind, finding: Finding, supplierId: string | undefined, number: string): Promise<Candidates> {
  const params = { companyId: finding.companyId, ...(number ? {} : { supplierId }), size: SHOWN }
  if (kind === 'invoice') {
    const page = await get<Page<InvoiceSummary>>('/invoices', { ...params, number: number || null })
    return { found: page.content.map(invoiceCandidate), total: page.totalElements, read: page.content.length }
  }
  if (kind === 'order') {
    const page = await get<Page<OrderSummary>>('/purchase-orders', { ...params, orderNumber: number || null })
    return { found: page.content.map(orderCandidate), total: page.totalElements, read: page.content.length }
  }
  const source = number
    ? await get<Page<OrderSummary>>('/purchase-orders', { ...params, orderNumber: number })
    : await get<Page<OrderLink>>('/links/invoice-orders', { invoiceId: finding.invoiceId, size: SHOWN })
  const orderIds = source.content.map((record) => ('purchaseOrderId' in record ? record.purchaseOrderId : record.id))
  const orders = await Promise.all(orderIds.map((id) => get<Order>(`/purchase-orders/${id}`)))
  const found = orders.flatMap((order) => order.items.map((item) => ({
    id: item.id,
    name: item.description,
    about: `Pedido ${order.orderNumber}, item ${item.lineNumber}: ${quantity(item.quantity)} ${item.unit}, ${money(item.totalAmount)}`,
  })))
  return { found, total: source.totalElements, read: orderIds.length }
}

const orderCandidate = (o: OrderSummary): Candidate => ({
  id: o.id, name: `Pedido ${o.orderNumber}`, about: `${money(o.totalAmount)}, de ${day(o.issueDate)}, ${o.supplier.legalName}`,
})
const invoiceCandidate = (i: InvoiceSummary): Candidate => ({
  id: i.id, name: `Nota ${i.number}`, about: `${money(i.totalAmount)}${i.status === 'CANCELLED' ? ', cancelada' : ''}, ${i.supplier.legalName}`,
})

/** Como tirar o vínculo criado. `newOrder`: ligar o item ligou também a nota a este pedido, e sai tudo junto. */
export interface Undo {
  path: string
  newOrder?: { invoiceId: string; purchaseOrderId: string }
}

/**
 * Liga e devolve como desfazer. Se a nota já estava ligada ao pedido do item, a API passa a tratar essa ligação
 * como decisão da pessoa, e desfazer o item não muda isso.
 */
export async function link(kind: LinkKind, finding: Finding, invoice: Invoice | undefined, chosenId: string): Promise<Undo> {
  if (kind === 'order') {
    const { id } = await post<OrderLink>('/links/invoice-orders', { invoiceId: finding.invoiceId, purchaseOrderId: chosenId })
    return { path: `/links/invoice-orders/${id}` }
  }
  if (kind === 'invoice') {
    const { id } = await post<PaymentLink>('/links/payments', { paymentId: finding.paymentId, invoiceId: chosenId })
    return { path: `/links/payments/${id}` }
  }
  const item = invoice?.items.find((i) => String(i.lineNumber) === finding.details.invoiceLine)
  if (!item) throw new Error('O item da nota não foi encontrado. Recarregue a página.')
  const before = await get<Page<OrderLink>>('/links/invoice-orders', { invoiceId: finding.invoiceId, size: 200 })
  const made = await post<ItemLink>('/links/invoice-items', { invoiceItemId: item.id, purchaseOrderItemId: chosenId })
  // nada depois do POST pode falhar: o vínculo já existe
  const known = before.content.some((l) => l.purchaseOrderId === made.purchaseOrderId)
  return {
    path: `/links/invoice-items/${made.id}`,
    ...(known ? {} : { newOrder: { invoiceId: made.invoiceId, purchaseOrderId: made.purchaseOrderId } }),
  }
}

export async function undoLink({ path, newOrder }: Undo): Promise<void> {
  const added = newOrder && (await get<Page<OrderLink>>('/links/invoice-orders', { ...newOrder })).content[0]
  await remove(added ? `/links/invoice-orders/${added.id}` : path)
}

export const unlink = (path: string) => remove(path)

/** O que está ligado agora e pode estar errado; o id já é o caminho que desfaz. */
export async function loadLinked(kind: UnlinkKind, finding: Finding): Promise<Candidates> {
  if (kind === 'order') {
    const links = await get<Page<OrderLink>>('/links/invoice-orders',
      { invoiceId: finding.invoiceId, purchaseOrderId: finding.purchaseOrderId, size: SHOWN })
    const found = await Promise.all(links.content.map(async (l) =>
      ({ ...invoiceCandidate(await loadInvoice(l.invoiceId)), id: `/links/invoice-orders/${l.id}` })))
    return { found, total: links.totalElements, read: found.length }
  }
  const links = await get<Page<PaymentLink>>('/links/payments', { invoiceId: finding.invoiceId, size: SHOWN })
  const found = await Promise.all(links.content.map(async (l) => {
    const payment = await get<Payment>(`/payments/${l.paymentId}`)
    return { id: `/links/payments/${l.id}`, name: `Pagamento ${payment.externalReference}`, about: `${money(l.allocatedAmount)}, de ${day(payment.paymentDate)}` }
  }))
  return { found, total: links.totalElements, read: found.length }
}
