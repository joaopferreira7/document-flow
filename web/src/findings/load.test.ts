import { expect, test } from 'vitest'
import { restoreSession } from '../api/client'
import { fakeApi, finding, page } from '../test/api'
import { loadBatch, loadCases, loadRelated } from './load'

const item = (id: string, totalAmount: number, discountAmount = 0, inProductsTotal = true) =>
  ({ id, totalAmount, discountAmount, inProductsTotal })
const invoices: Record<string, unknown> = {
  i1: { id: 'i1', number: 1, status: 'ACTIVE', totalAmount: 100.1, items: [item('a', 60.1, 10), item('b', 50), item('gift', 9, 0, false)] },
  i2: { id: 'i2', number: 2, status: 'ACTIVE', totalAmount: 200.2, items: [item('c', 200.2)] },
  gone: { id: 'gone', number: 3, status: 'CANCELLED', totalAmount: 999, items: [item('d', 999)] },
}
const itemLinks = [['i1', 'a'], ['i1', 'gift'], ['i2', 'c'], ['gone', 'd']]
  .map(([invoiceId, invoiceItemId]) => ({ invoiceId, invoiceItemId, purchaseOrderItemId: 'pi1' }))

async function api(findings: ReturnType<typeof finding>[]) {
  fakeApi('ANALYST', ({ path, query }) => {
    if (path === '/findings') return { body: page(findings.filter((f) => f.severity === query.get('severity'))) }
    if (path === '/links/invoice-items') return { body: page(itemLinks) }
    if (path === '/links/invoice-orders') {
      return { body: page(Object.keys(invoices).map((invoiceId) => ({ invoiceId, purchaseOrderId: 'p1' }))) }
    }
    if (path === '/links/payments') {
      const paid: Record<string, number> = { i1: 100.1, i2: 50, gone: 30 }
      const invoiceId = query.get('invoiceId')!
      return { body: page([{ paymentId: `g-${invoiceId}`, invoiceId, allocatedAmount: paid[invoiceId] }]) }
    }
    if (path.startsWith('/invoices/')) return { body: invoices[path.split('/')[2]!] }
    if (path === '/purchase-orders/p1') return { body: { id: 'p1', orderNumber: 'PC-1', totalAmount: 300, items: [] } }
    return undefined
  })
  await restoreSession()
}

test('what an order was billed leaves out discounts, gifts and cancelled invoices', async () => {
  await api([])

  const related = await loadRelated(finding({ ruleCode: 'ORDER_TOTAL_EXCEEDED', purchaseOrderId: 'p1' }))

  expect(related.billed).toEqual({ pi1: 5010 + 20020 })
})

test('a case joins the findings of an order and does not bill cancelled invoices', async () => {
  await api([finding({ id: 'x', purchaseOrderId: 'p1' }), finding({ id: 'y', invoiceId: 'i1', severity: 'LOW' })])

  const { cases, partial } = await loadCases()

  expect(partial).toBe(false)
  expect(cases).toHaveLength(1)
  expect(cases[0]).toMatchObject({ invoiced: 10010 + 20020, paid: 10010 + 5000 + 3000, paymentCount: 3 })
  expect(cases[0]?.findings.map((f) => f.id)).toEqual(['x', 'y'])
})

test('a batch crosses severities and continues where it stopped', async () => {
  const all = [finding({ id: 'c', severity: 'CRITICAL' }), finding({ id: 'h', severity: 'HIGH' }), finding({ id: 'l', severity: 'LOW' })]
  await api(all)

  const first = await loadBatch('OPEN', { severity: 0, page: 0 }, 2)
  const second = await loadBatch('OPEN', first.next!, 2)

  expect(first.findings.map((f) => f.id)).toEqual(['c', 'h'])
  expect(second.findings.map((f) => f.id)).toEqual(['l'])
  expect(second.next).toBeNull()
})

test('a batch never passes its size, and knows when nothing is left', async () => {
  const all = ['a', 'b', 'c'].map((id) => finding({ id, severity: 'CRITICAL' }))
    .concat(['d', 'e', 'f'].map((id) => finding({ id, severity: 'HIGH' })))
  await api(all)

  const first = await loadBatch('OPEN', { severity: 0, page: 0 }, 4)
  const second = await loadBatch('OPEN', first.next!, 4)

  expect(first.findings.map((f) => f.id)).toEqual(['a', 'b', 'c', 'd'])
  expect(second.findings.map((f) => f.id)).toEqual(['e', 'f'])
  expect(second.next).toBeNull()
  // cabe exato: não pode sobrar um "Mostrar mais" que não mostra nada
  expect((await loadBatch('OPEN', { severity: 0, page: 0 }, 6)).next).toBeNull()
})

test('a batch of one severity leaves the others out', async () => {
  await api([finding({ id: 'c', severity: 'CRITICAL' }), finding({ id: 'h', severity: 'HIGH' })])

  const only = await loadBatch('OPEN', { severity: 0, page: 0 }, 20, ['HIGH'])

  expect(only.findings.map((f) => f.id)).toEqual(['h'])
  expect(only.next).toBeNull()
})
