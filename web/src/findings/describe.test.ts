import { expect, test } from 'vitest'
import type { Finding, Invoice, Order, Payment, Supplier } from '../api/types'
import { dateTime, day, invoiceNumberOf } from '../format'
import { brief, describe, RULES } from './describe'

const supplier: Supplier = {
  id: 's1', taxId: '12345678000195', taxIdFormatted: '12.345.678/0001-95', legalName: 'Fornecedor Exemplo Ltda',
}
const invoice = {
  id: 'i1', accessKey: '35260912345678000195550010000010421202609103', number: 1042, status: 'ACTIVE', totalAmount: 1000, supplier,
  documentId: 'd1',
  items: [
    { id: 'ii1', lineNumber: 1, supplierCode: 'PAR-M8', description: 'Parafuso M8 x 40 mm', unit: 'UN', quantity: 1000,
      unitPrice: 0.35, totalAmount: 350, discountAmount: 0, inProductsTotal: true },
  ],
  installments: [{ number: '001', dueDate: '2026-10-10', amount: 500 }, { number: '002', dueDate: '2026-11-10', amount: 500 }],
} satisfies Invoice
const order = {
  id: 'p1', orderNumber: 'PC-2026-0042', issueDate: '2026-09-01', expectedDeliveryDate: '2026-09-15', totalAmount: 945, supplier, documentId: 'd2',
  items: [
    { id: 'pi1', lineNumber: 1, itemCode: 'MP-001', description: 'Parafuso M8 x 40 mm', unit: 'UN', quantity: 1000,
      unitPrice: 0.3, totalAmount: 300 },
  ],
} satisfies Order
const payment = (over: Partial<Payment> = {}): Payment => ({
  id: 'g1', externalReference: 'PAG-2026-104', paymentDate: '2026-11-12', amount: 89.9, invoiceAccessKey: null,
  invoiceNumber: 9999, companyId: 'c1', supplier, documentId: 'd3', ...over,
})
const finding = (ruleCode: string, expectedValue: string, actualValue: string, over: Partial<Finding> = {}): Finding => ({
  id: 'f1', ruleCode, severity: 'HIGH', status: 'OPEN', companyId: 'c1', invoiceId: null, purchaseOrderId: null,
  paymentId: null, documentId: null, expectedValue, actualValue, details: {}, version: 0,
  createdAt: '2026-12-21T21:13:05Z', ...over,
})
// o Intl separa o R$ com espaço que não quebra
const plain = (value: unknown) => JSON.parse(JSON.stringify(value).replaceAll('\u00a0', ' '))

test('price above the order shows both sides and the total difference', () => {
  const f = finding('UNIT_PRICE_MISMATCH', '0.30', '0.35', {
    invoiceId: 'i1', purchaseOrderId: 'p1', details: { orderNumber: 'PC-2026-0042', invoiceLine: '1', orderLine: '1' },
  })

  const view = plain(describe(f, { invoice, order }))

  expect(view).toMatchObject({
    title: 'Preço acima do pedido',
    impact: 'R$ 50,00 a mais',
    sentence: 'A nota cobra R$ 0,35 por unidade; o pedido combinou R$ 0,30.',
    left: 'Pedido PC-2026-0042',
    right: 'Nota 1042',
  })
  expect(view.rows).toContainEqual({ label: 'Preço unitário', left: 'R$ 0,30', right: 'R$ 0,35', wrong: true })
  expect(view.rows).toContainEqual({ label: 'Total de 1.000 UN', left: 'R$ 300,00', right: 'R$ 350,00', wrong: true })
  expect(plain(brief(f, 1042))).toEqual({
    title: 'Preço acima do pedido', place: 'Nota 1042, item 1', difference: 'R$ 0,05 a mais por unidade',
  })
})

test('price below the order says so', () => {
  const view = describe(finding('UNIT_PRICE_MISMATCH', '0.35', '0.30'), {})

  expect(view.title).toBe('Preço abaixo do pedido')
  expect(plain(view.impact)).toBe('R$ 0,05 a menos por unidade')
})

test('compares the total by the invoiced quantity in a partial delivery', () => {
  const partial = { ...invoice, items: [{ ...invoice.items[0]!, quantity: 100, totalAmount: 35 }] }
  const f = finding('UNIT_PRICE_MISMATCH', '0.30', '0.35', { details: { invoiceLine: '1', orderLine: '1' } })

  const view = plain(describe(f, { invoice: partial, order }))

  expect(view.impact).toBe('R$ 5,00 a mais')
  expect(view.rows).toContainEqual({ label: 'Total de 100 UN', left: 'R$ 30,00', right: 'R$ 35,00', wrong: true })
})

test('duplicate payment counts only the repeated ones', () => {
  const f = finding('PAYMENT_DUPLICATE', '1', '3', {
    details: { amount: '500.00', references: 'PAG-1,PAG-2,PAG-3', paymentDate: '2026-11-10' },
  })

  const view = plain(describe(f, { invoice }))

  expect(view.impact).toBe('R$ 1.000,00 repetidos')
  expect(view.sentence).toBe('3 pagamentos de R$ 500,00 no mesmo dia para a mesma nota.')
  expect(view.left).toBe('PAG-1')
  expect(view.right).toBe('PAG-2, PAG-3')
  expect(view.rows).toContainEqual({ label: 'Data', left: '10/11/2026', right: '10/11/2026', wrong: false })
  expect(view.rows).toContainEqual({ label: 'Valor', left: 'R$ 500,00', right: 'R$ 500,00, repetido', wrong: true })
})

test('payment amount has three meanings', () => {
  const over = plain(describe(finding('PAYMENT_AMOUNT_MISMATCH', '1000.00', '1500.00', { invoiceId: 'i1' }), { invoice }))
  const under = plain(describe(finding('PAYMENT_AMOUNT_MISMATCH', '500.00', '200.00', {
    invoiceId: 'i1', details: { dueDate: '2026-10-10' },
  }), { invoice }))
  const allocated = plain(describe(finding('PAYMENT_AMOUNT_MISMATCH', '100.00', '150.00', {
    paymentId: 'g1', details: { reference: 'PAG-9' },
  }), {}))

  expect([over.title, over.impact]).toEqual(['Pagamentos acima da nota', 'R$ 500,00 a mais'])
  expect([under.title, under.impact]).toEqual(['Pagamento incompleto', 'Faltam R$ 300,00'])
  expect([allocated.title, allocated.impact]).toEqual(['Pagamento usado além do valor', 'R$ 50,00 a mais'])
})

test('order total compares each item when the invoices are known', () => {
  const f = finding('ORDER_TOTAL_EXCEEDED', '945.00', '995.00', { details: { orderNumber: 'PC-2026-0042' } })

  const view = plain(describe(f, { order, billed: { pi1: 35000 } }))

  expect(view.impact).toBe('R$ 50,00 a mais')
  expect(view.rows).toEqual([
    { label: 'Parafuso M8 x 40 mm', left: 'R$ 300,00', right: 'R$ 350,00', wrong: true },
    { label: 'Total dos produtos', left: 'R$ 945,00', right: 'R$ 995,00', wrong: true },
  ])
})

test('payment without invoice names the invoice it cites', () => {
  const f = finding('PAYMENT_WITHOUT_INVOICE', 'nota vinculada', '89.90', {
    paymentId: 'g1', details: { reference: 'PAG-2026-104', paymentDate: '2026-11-12' },
  })

  expect(describe(f, { payment: payment() }).sentence).toBe('O pagamento cita a nota 9999, mas não está ligado a nenhuma.')
  expect(describe(f, { payment: payment({ invoiceNumber: null }) }).sentence).toBe('O pagamento não informa de qual nota é.')
})

test('late order shows the calendar day it was due', () => {
  const f = finding('ORDER_NOT_INVOICED', '2026-09-30', 'sem nota', { details: { orderNumber: 'PC-2026-0043' } })

  expect(brief(f).difference).toBe('Venceu em 30/09/2026')
})

test('missing XML takes the invoice number from the access key', () => {
  const f = finding('DANFE_WITHOUT_XML', 'XML da nota', 'só o DANFE', {
    documentId: 'd9', details: { accessKey: '35260912345678000195550010000010431202609100' },
  })

  expect(brief(f)).toEqual({ title: 'DANFE sem o XML', place: 'Nota 1043', difference: 'Falta o XML' })
})

test('every rule has a text even before the related records arrive', () => {
  for (const code of RULES) {
    const view = describe(finding(code, '1.00', '2.00'), {})
    const text = JSON.stringify([view, brief(finding(code, '1.00', '2.00'))])
    expect(view.rows.length, code).toBeGreaterThan(0)
    expect(text, code).not.toMatch(/undefined|NaN|null/)
    expect(text, code).not.toContain(code)
  }
})

test('covers the whole catalog of the API', () => {
  expect(RULES).toHaveLength(18)
})

test('an unknown rule still shows what was expected and found', () => {
  const view = describe(finding('NEW_RULE', 'a', 'b'), {})

  expect(view.rows).toEqual([{ label: 'Valor', left: 'a', right: 'b', wrong: true }])
})

test('formats days, instants and access keys', () => {
  expect(day('2026-09-30')).toBe('30/09/2026')
  expect(dateTime('2026-12-22T01:30:00Z')).toBe('21/12/2026, 22:30')
  expect(invoiceNumberOf(invoice.accessKey)).toBe('1042')
})
