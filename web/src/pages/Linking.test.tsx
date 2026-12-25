import { cleanup, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import type { Finding, Role } from '../api/types'
import { type Call, fakeApi, finding, page } from '../test/api'
import { renderApp } from '../test/render'

beforeEach(() => vi.stubGlobal('matchMedia', () => ({ matches: true })))
afterEach(cleanup)

const supplier = { id: 's1', taxId: '12345678000195', taxIdFormatted: '12.345.678/0001-95', legalName: 'Fornecedor Exemplo Ltda' }
const item = { id: 'ii2', lineNumber: 2, supplierCode: 'LUV-G', description: 'Luva G', unit: 'UND', quantity: 50, unitPrice: 12.9, totalAmount: 645, discountAmount: 0, inProductsTotal: true }
const invoice = { id: 'i1', accessKey: '', number: 1042, status: 'ACTIVE', totalAmount: 1000, supplier, documentId: 'd1', items: [item], installments: [] }
const order = { id: 'p1', orderNumber: 'PC-42', issueDate: '2026-09-01', expectedDeliveryDate: null, totalAmount: 945, supplier, documentId: 'd2',
  items: [{ id: 'pi2', lineNumber: 2, itemCode: 'EPI-014', description: 'Luva nitrílica G', unit: 'UN', quantity: 50, unitPrice: 12.9, totalAmount: 645 }] }
const payment = { id: 'g1', externalReference: 'PAG-104', paymentDate: '2026-11-12', amount: 89.9, invoiceAccessKey: null, invoiceNumber: 9999, companyId: 'c1', supplier, documentId: 'd3' }

const withoutOrder = () => finding({ id: 'f1', ruleCode: 'INVOICE_WITHOUT_ORDER', invoiceId: 'i1', actualValue: 'nenhum' })
const withoutInvoice = () => finding({ id: 'f1', ruleCode: 'PAYMENT_WITHOUT_INVOICE', paymentId: 'g1', actualValue: '89.90', details: { reference: 'PAG-104' } })

interface Options {
  role?: Role
  answer?: (call: Call) => { status?: number; body?: unknown } | undefined | Promise<{ status?: number; body?: unknown } | undefined>
}

/** Uma divergência só. Mudar um vínculo deixa uma conferência pendente, que o teste termina. */
function linkApi(target: Finding, { role = 'ANALYST', answer }: Options = {}) {
  const state = { run: 'SUCCEEDED', at: 1 }
  const calls = fakeApi(role, async (call) => {
    const { path, method, query } = call
    const special = await answer?.(call)
    if (special) return special
    if (path === '/findings') {
      return { body: page(target.status === query.get('status') && target.severity === query.get('severity') ? [target] : []) }
    }
    if (path === '/findings/f1') return { body: { finding: target, events: [] } }
    if (path === '/invoices/i1') return { body: invoice }
    if (path === '/payments/g1') return { body: payment }
    if (path === '/purchase-orders/p1') return { body: order }
    if (path === '/purchase-orders') return { body: page([order]) }
    if (path === '/invoices') return { body: page([invoice]) }
    if (path === '/reconciliation-runs') {
      return { body: page([{ id: `r${state.at}`, status: state.run, finishedAt: state.run === 'PENDING' ? null : `2026-12-25T10:0${state.at}:00Z` }]) }
    }
    if (path.startsWith('/links/') && method !== 'GET') {
      state.run = 'PENDING'
      state.at++
      return method === 'DELETE' ? { status: 204 } : { body: { id: 'l1', invoiceId: 'i1', purchaseOrderId: 'p1' } }
    }
    return undefined
  })
  return { calls, state }
}
const sent = (calls: Call[], method: string) => calls.filter((c) => c.method === method && c.path.startsWith('/links/'))
  .map((c) => (method === 'POST' ? [c.path, c.body] : c.path))

test.each(['INVOICE_WITHOUT_ORDER', 'ORDER_REFERENCE_NOT_FOUND'])('%s links the invoice to an order of the same supplier', async (ruleCode) => {
  const { calls } = linkApi({ ...withoutOrder(), ruleCode })
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Ligar a um pedido' }))
  await user.click(await screen.findByRole('button', { name: 'Ligar: Pedido PC-42' }))

  expect(await screen.findByText('Nota 1042 ligada ao pedido PC-42. Conferindo de novo…')).toBeTruthy()
  expect(sent(calls, 'POST')).toEqual([['/links/invoice-orders', { invoiceId: 'i1', purchaseOrderId: 'p1' }]])
  expect(calls.find((c) => c.path === '/purchase-orders')?.query.get('supplierId')).toBe('s1')
  // o formulário fechou: o foco não pode cair no começo da página
  await waitFor(() => expect(document.activeElement?.tagName).toBe('H2'))
})

test('typing a number looks in every supplier, and an invoice number takes digits only', async () => {
  const { calls } = linkApi(withoutInvoice())
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Ligar a uma nota' }))
  const field = screen.getByLabelText(/^Número completo da nota/)

  await user.type(field, '10x{Enter}')
  expect(screen.getByRole('alert').textContent).toBe('O número da nota só tem algarismos.')
  expect(calls.some((c) => c.query.has('number'))).toBe(false)

  await user.clear(field)
  await user.type(field, '1042{Enter}')
  await screen.findByText('Com o número 1042')
  const search = calls.find((c) => c.query.get('number') === '1042')
  expect(search?.query.has('supplierId')).toBe(false)

  await user.click(screen.getByRole('button', { name: 'Ligar: Nota 1042' }))
  await screen.findByText(/^Pagamento PAG-104 ligado à nota 1042\./)
  expect(sent(calls, 'POST')).toEqual([['/links/payments', { paymentId: 'g1', invoiceId: 'i1' }]])
})

test('an item is linked to an item of the orders of the invoice, and undone alone', async () => {
  const { calls } = linkApi(finding({ id: 'f1', ruleCode: 'ITEM_NOT_IN_ORDER', invoiceId: 'i1', details: { invoiceLine: '2' } }), {
    answer: ({ path, method }) => (path === '/links/invoice-orders' && method === 'GET' ? { body: page([{ id: 'lo', invoiceId: 'i1', purchaseOrderId: 'p1' }]) } : undefined),
  })
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Ligar a um item do pedido' }))
  await user.click(await screen.findByRole('button', { name: 'Ligar: Luva nitrílica G' }))
  await screen.findByText(/^Item 2 da nota 1042 ligado ao item Luva nitrílica G\./)
  expect(sent(calls, 'POST')).toEqual([['/links/invoice-items', { invoiceItemId: 'ii2', purchaseOrderItemId: 'pi2' }]])

  await user.click(screen.getByRole('button', { name: 'Desfazer' }))
  await screen.findByText(/^Vínculo desfeito\./)
  expect(sent(calls, 'DELETE')).toEqual(['/links/invoice-items/l1'])
})

test('undoing an item of a new order also takes the invoice off that order', async () => {
  let linked = false
  const { calls } = linkApi(finding({ id: 'f1', ruleCode: 'ITEM_NOT_IN_ORDER', invoiceId: 'i1', details: { invoiceLine: '2' } }), {
    answer: ({ path, method }) => {
      if (path === '/links/invoice-items' && method === 'POST') linked = true
      return path === '/links/invoice-orders' && method === 'GET' ? { body: page(linked ? [{ id: 'novo', invoiceId: 'i1', purchaseOrderId: 'p1' }] : []) } : undefined
    },
  })
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Ligar a um item do pedido' }))
  await user.type(screen.getByLabelText(/^Número completo do pedido/), 'PC-42{Enter}')
  await user.click(await screen.findByRole('button', { name: 'Ligar: Luva nitrílica G' }))

  await user.click(await screen.findByRole('button', { name: 'Desfazer' }))
  await waitFor(() => expect(sent(calls, 'DELETE')).toEqual(['/links/invoice-orders/novo']))
})

test('the link can still be undone after the finding is resolved', async () => {
  const target = withoutOrder()
  const { calls, state } = linkApi(target)
  const user = userEvent.setup()
  const { queryClient } = renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Ligar a um pedido' }))
  await user.click(await screen.findByRole('button', { name: 'Ligar: Pedido PC-42' }))
  await screen.findByText(/Conferindo de novo…$/)

  target.status = 'RESOLVED'
  state.run = 'SUCCEEDED'
  await queryClient.invalidateQueries({ queryKey: ['runs'] })

  expect(await screen.findByText('Saiu desta lista: agora está resolvida.')).toBeTruthy()
  expect(screen.getByText('Nota 1042 ligada ao pedido PC-42. Conferência feita.')).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Ligar a um pedido' })).toBeNull()
  await user.click(screen.getByRole('button', { name: 'Desfazer' }))
  await waitFor(() => expect(sent(calls, 'DELETE')).toEqual(['/links/invoice-orders/l1']))
})

test('a run that fails is not shown as still running', async () => {
  const { state } = linkApi(withoutOrder())
  const user = userEvent.setup()
  const { queryClient } = renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Ligar a um pedido' }))
  await user.click(await screen.findByRole('button', { name: 'Ligar: Pedido PC-42' }))
  await screen.findByText(/Conferindo de novo…$/)

  state.run = 'FAILED'
  await queryClient.invalidateQueries({ queryKey: ['runs'] })

  expect(await screen.findByText(/A conferência falhou: peça outra no painel\.$/)).toBeTruthy()
})

test('a refusal from the API shows in the form, which stays open', async () => {
  linkApi(withoutInvoice(), {
    answer: ({ method, path }) => (method === 'POST' && path === '/links/payments' ? { status: 409, body: { detail: 'O valor do pagamento já está todo alocado a outras notas.' } } : undefined),
  })
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Ligar a uma nota' }))
  await user.click(await screen.findByRole('button', { name: 'Ligar: Nota 1042' }))

  expect((await screen.findByRole('alert')).textContent).toBe('O valor do pagamento já está todo alocado a outras notas.')
  expect(screen.getByRole('button', { name: 'Cancelar' })).toBeTruthy()
})

test('a wrong payment is taken off the invoice', async () => {
  const { calls } = linkApi(finding({ id: 'f1', ruleCode: 'PAYMENT_AMOUNT_MISMATCH', invoiceId: 'i1', expectedValue: '1000.00', actualValue: '1089.90' }), {
    answer: ({ path, method }) => (path === '/links/payments' && method === 'GET' ? { body: page([{ id: 'lp', paymentId: 'g1', invoiceId: 'i1', allocatedAmount: 89.9 }]) } : undefined),
  })
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Um pagamento não é desta nota' }))
  await user.click(await screen.findByRole('button', { name: 'Desligar: Pagamento PAG-104' }))

  await screen.findByText(/^Pagamento PAG-104 desligado da nota\./)
  expect(sent(calls, 'DELETE')).toEqual(['/links/payments/lp'])
  // desligado, ele volta como "Pagamento sem nota": não há o que desfazer aqui
  expect(screen.queryByRole('button', { name: 'Desfazer' })).toBeNull()
})

test('a wrong order is taken off the invoice', async () => {
  const { calls } = linkApi(finding({ id: 'f1', ruleCode: 'COMPANY_MISMATCH', invoiceId: 'i1', purchaseOrderId: 'p1', expectedValue: '1', actualValue: '2' }), {
    answer: ({ path, method }) => (path === '/links/invoice-orders' && method === 'GET' ? { body: page([{ id: 'lo', invoiceId: 'i1', purchaseOrderId: 'p1' }]) } : undefined),
  })
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'A nota não é deste pedido' }))
  const panel = within(screen.getByRole('group', { name: 'A nota não é deste pedido' }))
  await user.click(await panel.findByRole('button', { name: 'Desligar: Nota 1042' }))

  await screen.findByText(/^Nota 1042 desligada do pedido\./)
  expect(sent(calls, 'DELETE')).toEqual(['/links/invoice-orders/lo'])
})

test('Escape waits for the answer, so a refusal is never lost; then it gives the focus back', async () => {
  let refuse = () => {}
  const held = new Promise<void>((resolve) => { refuse = resolve })
  linkApi(withoutInvoice(), {
    answer: async ({ method, path }) => {
      if (method !== 'POST' || path !== '/links/payments') return undefined
      await held
      return { status: 409, body: { detail: 'Recusado.' } }
    },
  })
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Ligar a uma nota' }))
  await user.click(await screen.findByRole('button', { name: 'Ligar: Nota 1042' }))
  screen.getByRole('group', { name: 'Ligar a uma nota' }).focus()
  await user.keyboard('{Escape}')
  refuse()

  expect((await screen.findByRole('alert')).textContent).toBe('Recusado.')
  screen.getByRole('group', { name: 'Ligar a uma nota' }).focus()
  await user.keyboard('{Escape}')
  expect(document.activeElement?.textContent).toBe('Ligar a uma nota')
})

test('a failed undo is reported and can be tried again', async () => {
  let failures = 1
  const { calls } = linkApi(withoutOrder(), {
    answer: ({ method }) => (method === 'DELETE' && failures-- > 0 ? { status: 500, body: { detail: 'O servidor falhou.' } } : undefined),
  })
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Ligar a um pedido' }))
  await user.click(await screen.findByRole('button', { name: 'Ligar: Pedido PC-42' }))
  await user.click(await screen.findByRole('button', { name: 'Desfazer' }))
  expect(await screen.findByText('Nota 1042 ligada ao pedido PC-42. Não foi desfeito: O servidor falhou.')).toBeTruthy()

  await user.click(screen.getByRole('button', { name: 'Desfazer' }))
  await screen.findByText(/^Vínculo desfeito\./)
  expect(sent(calls, 'DELETE')).toHaveLength(2)
})

test('undoing does not take the focus from who is already writing', async () => {
  let finish = () => {}
  const held = new Promise<void>((resolve) => { finish = resolve })
  linkApi(withoutOrder(), { answer: async ({ method }) => { if (method === 'DELETE') await held; return undefined } })
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Ligar a um pedido' }))
  await user.click(await screen.findByRole('button', { name: 'Ligar: Pedido PC-42' }))
  await user.click(await screen.findByRole('button', { name: 'Desfazer' }))
  await user.click(screen.getByRole('button', { name: 'Descartar' }))
  finish()

  await screen.findByText(/^Vínculo desfeito\./)
  expect(document.activeElement?.tagName).toBe('TEXTAREA')
})

test('an old run is never shown as the check of the new link', async () => {
  let linked = false
  linkApi(withoutOrder(), {
    answer: ({ method, path }) => {
      if (method === 'POST' && path.startsWith('/links/')) linked = true
      return linked && path === '/reconciliation-runs' ? { status: 503, body: { detail: 'Fora do ar.' } } : undefined
    },
  })
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Ligar a um pedido' }))
  await user.click(await screen.findByRole('button', { name: 'Ligar: Pedido PC-42' }))

  expect(await screen.findByText('Nota 1042 ligada ao pedido PC-42. Conferindo de novo…')).toBeTruthy()
})

test('an order billed above its total lists every invoice linked to it', async () => {
  const { calls } = linkApi(finding({ id: 'f1', ruleCode: 'ORDER_TOTAL_EXCEEDED', purchaseOrderId: 'p1', expectedValue: '945.00', actualValue: '995.00' }), {
    answer: ({ path, method }) => (path === '/links/invoice-orders' && method === 'GET' ? { body: { ...page([{ id: 'lo', invoiceId: 'i1', purchaseOrderId: 'p1' }]), totalElements: 12 } } : undefined),
  })
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Uma nota não é deste pedido' }))

  expect(await screen.findByText('Notas deste pedido: só 1 de 12 notas aparecem aqui.')).toBeTruthy()
  await user.click(screen.getByRole('button', { name: 'Desligar: Nota 1042' }))
  await waitFor(() => expect(sent(calls, 'DELETE')).toEqual(['/links/invoice-orders/lo']))
})

test('without the supplier, asks for the number instead of listing everyone', async () => {
  const { calls } = linkApi(withoutOrder(), { answer: ({ path }) => (path === '/invoices/i1' ? { status: 404, body: { detail: 'Sumiu.' } } : undefined) })
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Ligar a um pedido' }))

  expect(screen.getByText('Procure pelo número.')).toBeTruthy()
  expect(calls.some((c) => c.path === '/purchase-orders')).toBe(false)
})

test('a viewer sees no link action and asks for no candidates', async () => {
  const { calls } = linkApi(withoutOrder(), { role: 'VIEWER' })
  renderApp('/divergencias')
  await screen.findByText(/Sua conta só consulta/)

  expect(screen.queryByRole('button', { name: 'Ligar a um pedido' })).toBeNull()
  expect(calls.some((c) => c.path === '/purchase-orders')).toBe(false)
})
