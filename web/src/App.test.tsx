import { cleanup, createEvent, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { answerWith, restoreSession } from './api/client'
import type { Finding } from './api/types'
import { recordedApi } from './demo/server'
import { fakeApi, finding, page } from './test/api'
import { renderApp } from './test/render'

beforeEach(() => vi.stubGlobal('matchMedia', () => ({ matches: true })))
afterEach(cleanup)

/** Guarda as divergências como a API: decidir muda a situação e a versão. */
function findingsApi(role: 'ANALYST' | 'VIEWER', all: Finding[], conflict: false | 'ACKNOWLEDGED' | 'DISMISSED' = false, answered?: Promise<unknown>, failing = false) {
  return fakeApi(role, async ({ path, method, query }) => {
    if (path === '/findings') {
      return { body: page(all.filter((f) => f.status === query.get('status') && f.severity === query.get('severity'))) }
    }
    const [, , id, action] = path.split('/')
    const target = path.startsWith('/findings/') ? all.find((f) => f.id === id) : undefined
    if (!target) return undefined
    if (method === 'POST') {
      await answered
      if (failing) return { status: 500, body: { detail: 'O servidor falhou.' } }
      if (conflict) {
        // outra pessoa decidiu enquanto esta tela estava aberta
        target.status = conflict
        target.version++
      }
      if (conflict) return { status: 409, body: { detail: 'A divergência mudou. Recarregue e tente de novo.' } }
      target.status = action === 'dismiss' ? 'DISMISSED' : 'ACKNOWLEDGED'
      target.version++
      return { body: target }
    }
    return { body: { finding: target, events: [{ action: 'OPENED', comment: null, occurredAt: target.createdAt }] } }
  })
}
const three = () => [
  finding({ id: 'low', severity: 'LOW', actualValue: 'PC-BAIXA' }),
  finding({ id: 'high', severity: 'HIGH', actualValue: 'PC-ALTA' }),
  finding({ id: 'critical', severity: 'CRITICAL', actualValue: 'PC-CRITICA' }),
]
const list = async () => within(await screen.findByRole('group', { name: 'Lista de divergências' }))
const listed = async () => (await list()).getAllByRole('button').map((b) => b.textContent)

test('without a session shows only the login', async () => {
  fakeApi('OWNER', ({ path }) => (path === '/auth/refresh' ? { status: 401 } : undefined))
  renderApp('/divergencias')

  expect(await screen.findByRole('button', { name: 'Entrar' })).toBeTruthy()
  expect(screen.queryByRole('navigation')).toBeNull()
  expect(screen.queryByText('Abrir a demonstração')).toBeNull()
})

test('a wrong password shows the message and stays on the login', async () => {
  fakeApi('OWNER', ({ path }) => {
    if (path === '/auth/refresh') return { status: 401 }
    return path === '/auth/login' ? { status: 401, body: { detail: 'E-mail ou senha inválidos.' } } : undefined
  })
  const user = userEvent.setup()
  renderApp('/')

  await user.type(await screen.findByLabelText('E-mail'), 'ana@exemplo.com.br')
  await user.type(screen.getByLabelText('Senha'), 'errada')
  await user.click(screen.getByRole('button', { name: 'Entrar' }))

  expect((await screen.findByRole('alert')).textContent).toBe('E-mail ou senha inválidos.')
  const password = screen.getByLabelText('Senha')
  expect(password.getAttribute('aria-invalid')).toBe('true')
  expect(document.getElementById(password.getAttribute('aria-describedby') ?? '')?.textContent).toBe('E-mail ou senha inválidos.')
  expect(screen.getByRole('button', { name: 'Entrar' }).className).toBe('primary')
})

test('lists the most severe first and opens the first one', async () => {
  findingsApi('ANALYST', three())
  renderApp('/divergencias')

  expect((await listed()).map((t) => t?.match(/PC-\w+/)?.[0])).toEqual(['PC-CRITICA', 'PC-ALTA', 'PC-BAIXA'])
  expect(await screen.findByText('A nota cita o pedido PC-CRITICA, que não está no sistema.')).toBeTruthy()
})

test('acknowledging sends the version, removes the item and opens the next', async () => {
  const calls = findingsApi('ANALYST', three())
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Reconhecer' }))

  expect(await screen.findByText(/^Reconhecida: Pedido não encontrado/)).toBeTruthy()
  expect(calls.find((c) => c.path === '/findings/critical/acknowledge')?.body).toEqual({ version: 3 })
  expect(await listed()).toHaveLength(2)
  expect(await screen.findByText('A nota cita o pedido PC-ALTA, que não está no sistema.')).toBeTruthy()
  // sem mover o foco, quem usa teclado recomeçaria do topo a cada decisão
  await waitFor(() => expect(document.activeElement?.tagName).toBe('H2'))

  await user.selectOptions(screen.getByLabelText('Situação'), 'Reconhecidas')
  await waitFor(async () => expect(await listed()).toHaveLength(1))
  expect(screen.queryByRole('button', { name: 'Reconhecer' })).toBeNull()
})

test('dismissing requires a reason', async () => {
  const calls = findingsApi('ANALYST', three())
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Descartar' }))
  await user.type(screen.getByLabelText('Justificativa (obrigatória)'), '   ')
  await user.click(screen.getByRole('button', { name: 'Descartar divergência' }))
  expect(calls.some((c) => c.path.endsWith('/dismiss'))).toBe(false)
  expect(screen.getByRole('alert').textContent).toBe('Escreva a justificativa para descartar.')

  await user.type(screen.getByLabelText('Justificativa (obrigatória)'), 'Combinado por telefone')
  await user.click(screen.getByRole('button', { name: 'Descartar divergência' }))

  expect(await screen.findByText(/^Descartada: Pedido não encontrado/)).toBeTruthy()
  expect(calls.find((c) => c.path.endsWith('/dismiss'))?.body).toEqual({ version: 3, comment: 'Combinado por telefone' })
})

test('a conflict shows why and takes the already decided item off the list', async () => {
  findingsApi('ANALYST', three(), 'ACKNOWLEDGED')
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Reconhecer' }))

  expect((await screen.findByRole('alert')).textContent).toContain('A divergência mudou')
  await waitFor(async () => expect(await listed()).toHaveLength(2))
  expect(screen.getByRole('alert').textContent).toContain('A divergência mudou')
})

test('a conflict keeps the reason already typed', async () => {
  findingsApi('ANALYST', three(), 'ACKNOWLEDGED')
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Descartar' }))
  await user.type(screen.getByLabelText('Justificativa (obrigatória)'), 'Combinado')
  await user.click(screen.getByRole('button', { name: 'Descartar divergência' }))

  await screen.findByRole('alert')
  await waitFor(async () => expect(await listed()).toHaveLength(2))
  expect(screen.getByLabelText<HTMLTextAreaElement>('Justificativa (obrigatória)').value).toBe('Combinado')
})

test('cancelling keeps the draft and returns the focus', async () => {
  findingsApi('ANALYST', three())
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Descartar' }))
  await user.type(screen.getByLabelText('Justificativa (obrigatória)'), 'Combinado')
  await user.keyboard('{Escape}')
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Descartar' }))

  await user.click(screen.getByRole('button', { name: 'Descartar' }))
  expect(screen.getByLabelText<HTMLTextAreaElement>('Justificativa (obrigatória)').value).toBe('Combinado')
})

test('a decided finding can be reviewed and changed', async () => {
  const calls = findingsApi('ANALYST', three())
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Reconhecer' }))
  await user.click(await screen.findByRole('button', { name: 'Rever' }))
  expect(await screen.findByText('A nota cita o pedido PC-CRITICA, que não está no sistema.')).toBeTruthy()
  expect(screen.getByLabelText<HTMLSelectElement>('Situação').value).toBe('ACKNOWLEDGED')

  await user.click(await screen.findByRole('button', { name: 'Descartar' }))
  await user.type(screen.getByLabelText('Justificativa (obrigatória)'), 'Clique errado')
  await user.click(screen.getByRole('button', { name: 'Descartar divergência' }))

  await waitFor(() => expect(calls.find((c) => c.path === '/findings/critical/dismiss')?.body)
    .toEqual({ version: 4, comment: 'Clique errado' }))
})

test('the open finding stays when a more severe one arrives', async () => {
  const all = three().filter((f) => f.id !== 'critical')
  findingsApi('ANALYST', all)
  const { queryClient } = renderApp('/divergencias')
  await screen.findByText('A nota cita o pedido PC-ALTA, que não está no sistema.')

  all.push(finding({ id: 'critical', severity: 'CRITICAL', actualValue: 'PC-CRITICA' }))
  await queryClient.invalidateQueries({ queryKey: ['findings'] })

  await waitFor(async () => expect(await listed()).toHaveLength(3))
  expect(screen.getByText('A nota cita o pedido PC-ALTA, que não está no sistema.')).toBeTruthy()
  expect((await list()).getByRole('button', { pressed: true }).textContent).toContain('PC-ALTA')
})

const LOW = 'A nota cita o pedido PC-BAIXA, que não está no sistema.'

test('a slow answer does not take the person away from what was opened meanwhile', async () => {
  let confirm = () => {}
  findingsApi('ANALYST', three(), false, new Promise<void>((resolve) => { confirm = resolve }))
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Reconhecer' }))
  await user.click((await list()).getByRole('button', { name: /PC-BAIXA/ }))
  await screen.findByText(LOW)
  confirm()

  expect(await screen.findByText(/^Reconhecida: Pedido não encontrado/)).toBeTruthy()
  await waitFor(async () => expect(await listed()).toHaveLength(2))
  expect(screen.getByText(LOW)).toBeTruthy()
})

test('a slow answer does not bring back a screen already left', async () => {
  let confirm = () => {}
  const calls = findingsApi('ANALYST', three(), false, new Promise<void>((resolve) => { confirm = resolve }))
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Reconhecer' }))
  await user.click(screen.getByRole('link', { name: 'Painel' }))
  const before = calls.length
  confirm()

  await waitFor(() => expect(calls.length).toBeGreaterThan(before))
  await new Promise((resolve) => setTimeout(resolve, 300))
  expect(screen.queryByRole('group', { name: 'Lista de divergências' })).toBeNull()
})

test('a decision that fails after moving on is not silent', async () => {
  let answer = () => {}
  findingsApi('ANALYST', three(), false, new Promise<void>((resolve) => { answer = resolve }), true)
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Reconhecer' }))
  await user.click((await list()).getByRole('button', { name: /PC-BAIXA/ }))
  await screen.findByText(LOW)
  answer()

  expect(await screen.findByText(/^Não foi decidida: Pedido não encontrado/)).toBeTruthy()
})

test('a decided finding does not reopen when the filter changes', async () => {
  findingsApi('ANALYST', three())
  const user = userEvent.setup()
  renderApp('/divergencias')
  await listed()
  const severity = (name: RegExp) => within(screen.getByRole('group', { name: 'Gravidade' })).getByRole('button', { name })

  await user.click(await screen.findByRole('button', { name: 'Reconhecer' }))
  await screen.findByText(/^Reconhecida/)
  await user.click(severity(/Todas/))
  expect(await screen.findByText('A nota cita o pedido PC-ALTA, que não está no sistema.')).toBeTruthy()

  // decidida com o filtro ligado, a lista sem filtro guardada também precisa esquecê-la
  await user.click(severity(/Altas/))
  await user.click(await screen.findByRole('button', { name: 'Reconhecer' }))
  await screen.findByText(/^Reconhecida/)
  await user.click(severity(/Todas/))
  expect(await screen.findByText(LOW)).toBeTruthy()
  expect(screen.queryByText(/Saiu desta lista/)).toBeNull()
})

test('someone else dismissed it first: the form closes', async () => {
  findingsApi('ANALYST', three(), 'DISMISSED')
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Descartar' }))
  await user.type(screen.getByLabelText('Justificativa (obrigatória)'), 'Combinado')
  await user.click(screen.getByRole('button', { name: 'Descartar divergência' }))

  expect(await screen.findByText('Saiu desta lista: agora está descartada.')).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Descartar divergência' })).toBeNull()
  expect(screen.getByRole('button', { name: 'Reconhecer' })).toBeTruthy()
})

test('filters by severity', async () => {
  const calls = findingsApi('ANALYST', three())
  const user = userEvent.setup()
  renderApp('/divergencias')
  await listed()

  await user.click(within(screen.getByRole('group', { name: 'Gravidade' })).getByRole('button', { name: /Altas/ }))

  await waitFor(async () => expect(await listed()).toHaveLength(1))
  expect(await screen.findByText('A nota cita o pedido PC-ALTA, que não está no sistema.')).toBeTruthy()
  expect(calls.filter((c) => c.path === '/findings').at(-1)?.query.get('severity')).toBe('HIGH')
})

test('the arrows walk the list, which is a single tab stop', async () => {
  findingsApi('ANALYST', three())
  const user = userEvent.setup()
  renderApp('/divergencias')
  await screen.findByRole('button', { name: 'Reconhecer' })
  const rows = (await list()).getAllByRole('button')
  expect(rows.map((b) => b.tabIndex)).toEqual([0, -1, -1])

  rows[0]?.focus()
  await user.keyboard('{ArrowDown}{Enter}')

  expect(await screen.findByText('A nota cita o pedido PC-ALTA, que não está no sistema.')).toBeTruthy()
})

test('a viewer has no action that changes data', async () => {
  findingsApi('VIEWER', three())
  const { unmount } = renderApp('/divergencias')
  expect(await screen.findByText(/Sua conta só consulta/)).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Reconhecer' })).toBeNull()
  unmount()

  const second = renderApp('/documentos')
  await screen.findByText('Nenhum documento enviado.')
  expect(screen.queryByRole('button', { name: 'Enviar arquivos' })).toBeNull()
  second.unmount()

  renderApp('/')
  await screen.findByRole('heading', { name: 'Pedido, nota e pagamento' })
  expect(screen.queryByRole('button', { name: 'Conferir agora' })).toBeNull()
})

test('the CSV type comes from its header, and an unknown one asks', async () => {
  const calls = fakeApi('ANALYST', ({ path, method }) =>
    path === '/documents' && method === 'POST' ? { status: 202, body: {} } : undefined)
  const user = userEvent.setup()
  renderApp('/documentos')

  await user.upload(await screen.findByLabelText('Arquivos'), [
    new File(['\uFEFFcompany_cnpj;order_number\n'], 'a.csv'), new File(['x;y\n'], 'b.csv'),
  ])
  await user.click(within(await screen.findByRole('group', { name: 'Tipo de b.csv' })).getByRole('button', { name: 'Pagamentos' }))

  await waitFor(() =>
    expect(calls.filter((c) => c.method === 'POST' && c.path === '/documents').map((c) => c.query.get('type')))
      .toEqual(['PURCHASE_ORDER_CSV', 'PAYMENT_CSV']))
})

test('a refused file shows its name and the reason', async () => {
  fakeApi('ANALYST', ({ path, method }) =>
    path === '/documents' && method === 'POST' ? { status: 409, body: { detail: 'Este arquivo já foi enviado.' } } : undefined)
  const user = userEvent.setup()
  renderApp('/documentos')

  await user.upload(await screen.findByLabelText('Arquivos'), new File(['<a/>'], 'nota.xml'))

  expect((await screen.findByRole('alert')).textContent).toBe('nota.xml: Este arquivo já foi enviado.')
})

test('any screen shows the new findings when a run finishes', async () => {
  const run = { id: 'r1', status: 'PENDING', finishedAt: null }
  fakeApi('ANALYST', ({ path, query }) => {
    if (path === '/reconciliation-runs') {
      return { body: page([ran() ? { ...run, status: 'SUCCEEDED', finishedAt: '2026-12-21T21:30:00Z' } : run]) }
    }
    if (path === '/findings') return { body: page(query.get('severity') === 'HIGH' && ran() ? [finding({})] : []) }
    return undefined
  })
  const started = Date.now()
  const ran = () => Date.now() - started > 1500
  renderApp('/divergencias')

  expect(await screen.findByText(/Nenhum documento chegou ainda/)).toBeTruthy()
  expect(await screen.findByText('Pedido não encontrado', { selector: 'strong' }, { timeout: 4000 })).toBeTruthy()
})

test('a file dropped anywhere in the window is sent', async () => {
  const calls = fakeApi('ANALYST', () => undefined)
  renderApp('/documentos')
  await screen.findByText('Nenhum documento enviado.')

  const event = createEvent.drop(document.body, { dataTransfer: { files: [new File(['<a/>'], 'nota.xml')], types: ['Files'] } })
  fireEvent(document.body, event)

  expect(event.defaultPrevented).toBe(true)
  await waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.path === '/documents')).toBe(true))
})

test('for a viewer a dropped file neither opens in the browser nor is sent', async () => {
  const calls = fakeApi('VIEWER', () => undefined)
  renderApp('/documentos')
  await screen.findByText('Nenhum documento enviado.')

  const event = createEvent.drop(document.body, { dataTransfer: { files: [new File(['<a/>'], 'nota.xml')], types: ['Files'] } })
  fireEvent(document.body, event)

  expect(event.defaultPrevented).toBe(true)
  expect(calls.some((c) => c.path === '/documents' && c.method === 'POST')).toBe(false)
})

test('changing the organization clears the list of the previous one', async () => {
  let current = 'A'
  fakeApi('ANALYST', ({ path, query }) => {
    if (path === '/auth/refresh') {
      return { body: { accessToken: 't', organization: { id: current, name: current, role: 'ANALYST' } } }
    }
    if (path === '/findings') {
      return { body: page(query.get('severity') === 'HIGH' ? [finding({ id: current, actualValue: `PC-${current}` })] : []) }
    }
    return undefined
  })
  renderApp('/divergencias')
  expect((await listed())[0]).toContain('PC-A')

  current = 'B'
  await restoreSession()

  await waitFor(async () => expect((await listed())[0]).toContain('PC-B'))
})

test('leaving goes back to the login', async () => {
  fakeApi('ANALYST', ({ path }) => (path === '/auth/logout' ? { status: 204 } : undefined))
  const user = userEvent.setup()
  renderApp('/')

  await user.click(await screen.findByRole('button', { name: 'Sair' }))

  expect(await screen.findByRole('button', { name: 'Entrar' })).toBeTruthy()
})

const invoice = (id: string, number: number) => ({
  id, number, series: 1, status: 'ACTIVE', totalAmount: 100, documentId: `doc-${id}`, items: [], installments: [],
  supplier: { taxIdFormatted: '12.345.678/0001-95', legalName: `Fornecedor ${number}` },
})
const received = (over: object) => ({
  id: 'd1', type: 'NFE', status: 'PROCESSED', statusReason: null, originalFilename: 'nota.xml', relatedAccessKey: null,
  createdAt: '2026-12-21T21:41:26Z', ...over,
})

test('a case shows only its findings, across severities, and can be left', async () => {
  const mine = finding({ id: 'mine', severity: 'LOW', purchaseOrderId: 'p1' })
  const invoiced = finding({ id: 'invoiced', severity: 'CRITICAL', invoiceId: 'i1', actualValue: 'PC-DA-NOTA' })
  const other = finding({ id: 'other', invoiceId: 'i1', purchaseOrderId: 'p2', actualValue: 'PC-OUTRO' })
  fakeApi('ANALYST', ({ path, query }) => {
    if (path === '/links/invoice-orders') return { body: page([{ id: 'l1', invoiceId: 'i1', purchaseOrderId: 'p1' }]) }
    if (path === '/purchase-orders/p1') return { body: { id: 'p1', orderNumber: 'PC-7', items: [], supplier: invoice('i1', 7).supplier } }
    if (path === '/invoices/i1') return { body: invoice('i1', 7) }
    if (path === '/findings') {
      const [order, inv, severity] = ['purchaseOrderId', 'invoiceId', 'severity'].map((name) => query.get(name))
      return { body: page([mine, invoiced, other].filter((f) =>
        (!order || f.purchaseOrderId === order) && (!inv || f.invoiceId === inv) && (!severity || f.severity === severity))) }
    }
    const found = [mine, invoiced, other].find((f) => path === `/findings/${f.id}`)
    return found && { body: { finding: found, events: [] } }
  })
  const user = userEvent.setup()
  renderApp('/divergencias?caso=order:p1')

  const rows = await listed()
  expect(rows).toHaveLength(2)
  expect(rows[0]).toContain('PC-DA-NOTA')
  expect(await screen.findByText(/Só as divergências do pedido PC-7/)).toBeTruthy()

  await user.click(screen.getByRole('button', { name: 'Mostrar todas' }))
  await waitFor(async () => expect(await listed()).toHaveLength(3))
})

test('a finding shows the supplier, who decided and the original files', async () => {
  const decided = finding({ id: 'f1', status: 'ACKNOWLEDGED', invoiceId: 'i1' })
  const calls = fakeApi('ANALYST', ({ path, query }) => {
    if (path === '/invoices/i1') return { body: invoice('i1', 1042) }
    if (path === '/members') return { body: page([{ userId: 'u1', fullName: 'Ana Souza' }]) }
    if (path === '/documents/doc-i1') return { body: received({ id: 'doc-i1' }) }
    if (path === '/documents/doc-i1/content') return { status: 500, body: { detail: 'O arquivo não abriu.' } }
    if (path === '/findings') return { body: page(query.get('severity') === 'HIGH' ? [decided] : []) }
    if (path !== '/findings/f1') return undefined
    return { body: { finding: decided, events: [
      { action: 'ACKNOWLEDGED', actorUserId: 'u1', comment: null, occurredAt: decided.createdAt },
      { action: 'OPENED', actorUserId: null, comment: null, occurredAt: decided.createdAt },
    ] } }
  })
  const user = userEvent.setup()
  renderApp('/divergencias?situacao=ACKNOWLEDGED')

  await waitFor(async () => expect((await listed())[0]).toContain('Fornecedor 1042'))
  expect(await screen.findByText(/^Reconhecida por Ana Souza em/)).toBeTruthy()
  expect(screen.getByText(/^Aberta pela conferência em/)).toBeTruthy()
  expect(screen.getByRole('cell', { name: /^Não confere: / })).toBeTruthy()

  await user.click(screen.getByRole('button', { name: 'XML da nota 1042' }))
  expect((await screen.findByRole('alert')).textContent).toBe('O arquivo não abriu.')
  expect(calls.some((c) => c.path === '/documents/doc-i1/content')).toBe(true)
})

test('a direct link to a finding not loaded yet marks its row, in the place of its severity', async () => {
  const [low, high, critical] = three() as [Finding, Finding, Finding]
  fakeApi('ANALYST', ({ path, query }) => {
    // a alta existe, mas ficou para depois do que a lista já trouxe
    if (path === '/findings') return { body: page([low, critical].filter((f) => f.severity === query.get('severity'))) }
    const found = [low, high, critical].find((f) => path === `/findings/${f.id}`)
    return found && { body: { finding: found, events: [] } }
  })
  renderApp('/divergencias?id=high')

  await waitFor(async () => expect((await listed()).map((t) => t?.match(/PC-\w+/)?.[0])).toEqual(['PC-CRITICA', 'PC-ALTA', 'PC-BAIXA']))
  expect((await list()).getByRole('button', { pressed: true }).textContent).toContain('PC-ALTA')

  // abrir outra não tira a linha do lugar
  const user = userEvent.setup()
  await user.click((await list()).getByRole('button', { name: /PC-BAIXA/ }))
  await screen.findByText('A nota cita o pedido PC-BAIXA, que não está no sistema.')
  expect(await listed()).toHaveLength(3)

  await user.click((await list()).getByRole('button', { name: /PC-ALTA/ }))
  await user.click(await screen.findByRole('button', { name: 'Voltar à lista' }))
  await waitFor(() => expect(document.activeElement?.textContent).toContain('PC-ALTA'))
})

test('deciding a directly linked finding takes it off the list for good', async () => {
  const all = three()
  let open = true
  fakeApi('ANALYST', ({ path, method, query }) => {
    if (path === '/findings') return { body: page(all.filter((f) => f.id !== 'high' && f.severity === query.get('severity'))) }
    const high = all.find((f) => f.id === 'high') as Finding
    if (method === 'POST' && path === '/findings/high/acknowledge') {
      open = false
      return { body: { ...high, status: 'ACKNOWLEDGED', version: 4 } }
    }
    if (path === '/findings/high') return { body: { finding: open ? high : { ...high, status: 'ACKNOWLEDGED', version: 4 }, events: [] } }
    const found = all.find((f) => path === `/findings/${f.id}`)
    return found && { body: { finding: found, events: [] } }
  })
  const user = userEvent.setup()
  renderApp('/divergencias?id=high')
  await waitFor(async () => expect(await listed()).toHaveLength(3))

  await user.click(await screen.findByRole('button', { name: 'Reconhecer' }))

  expect(await screen.findByText(/^Reconhecida: /)).toBeTruthy()
  expect((await listed()).join()).not.toContain('PC-ALTA')
})

test('starting a new decision clears the notice of the previous one', async () => {
  let hold: Promise<unknown> | undefined
  const all = three()
  fakeApi('ANALYST', async ({ path, method, query }) => {
    if (path === '/findings') return { body: page(all.filter((f) => f.status === 'OPEN' && f.severity === query.get('severity'))) }
    const target = all.find((f) => f.id === path.split('/')[2])
    if (!target) return undefined
    if (method === 'POST') {
      await hold
      target.status = 'ACKNOWLEDGED'
      return { body: target }
    }
    return { body: { finding: target, events: [] } }
  })
  const user = userEvent.setup()
  renderApp('/divergencias')
  await user.click(await screen.findByRole('button', { name: 'Reconhecer' }))
  await screen.findByText(/^Reconhecida: /)

  hold = new Promise(() => {})
  await screen.findByText('A nota cita o pedido PC-ALTA, que não está no sistema.')
  await user.click(screen.getByRole('button', { name: 'Reconhecer' }))
  await waitFor(() => expect(screen.queryByText(/^Reconhecida: /)).toBeNull())
})

test('a login that fails for another reason does not blame the fields', async () => {
  fakeApi('OWNER', ({ path }) => {
    if (path === '/auth/refresh') return { status: 401 }
    return path === '/auth/login' ? { status: 503, body: { detail: 'Tente de novo em instantes.' } } : undefined
  })
  const user = userEvent.setup()
  renderApp('/')
  await user.type(await screen.findByLabelText('E-mail'), 'ana@exemplo.com.br')
  await user.type(screen.getByLabelText('Senha'), 'qualquer')
  await user.click(screen.getByRole('button', { name: 'Entrar' }))

  await screen.findByText('Tente de novo em instantes.')
  expect(screen.getByLabelText('Senha').getAttribute('aria-invalid')).toBe('false')
})

test('a linked finding of another situation stays out of the list', async () => {
  const high = finding({ id: 'high', status: 'DISMISSED', actualValue: 'PC-ALTA' })
  fakeApi('ANALYST', ({ path, query }) => {
    if (path === '/findings') return { body: page(query.get('severity') === 'LOW' ? [finding({ id: 'low', severity: 'LOW' })] : []) }
    return path === '/findings/high' ? { body: { finding: high, events: [] } } : undefined
  })
  renderApp('/divergencias?id=high')

  expect(await screen.findByText('Saiu desta lista: agora está descartada.')).toBeTruthy()
  expect(await listed()).toHaveLength(1)
})

test('the header shows who is signed in, and each severity opens its list', async () => {
  const token = `x.${btoa(JSON.stringify({ sub: 'u1' }))}.x`
  fakeApi('ANALYST', ({ path }) => {
    if (path === '/auth/refresh') return { body: { accessToken: token, organization: { id: 'o1', name: 'Comercial Exemplo', role: 'ANALYST' } } }
    if (path === '/members') return { body: page([{ userId: 'u2', fullName: 'Bia Lima' }, { userId: 'u1', fullName: 'Ana Souza' }]) }
    if (path === '/reports/summary') return { body: { total: 2, bySeverity: [{ severity: 'CRITICAL', total: 2 }, { severity: 'LOW', total: 0 }] } }
    return undefined
  })
  renderApp('/')

  expect(await screen.findByText('Ana Souza, analista')).toBeTruthy()
  expect((await screen.findByRole('link', { name: '2 críticas, ver na lista' })).getAttribute('href')).toBe('/divergencias?gravidade=CRITICAL')
  expect(screen.queryByRole('link', { name: /^0/ })).toBeNull()
})

test('nothing open is only good news after a run that worked', async () => {
  let status = 'FAILED'
  fakeApi('ANALYST', ({ path }) => {
    if (path === '/reconciliation-runs') return { body: page([{ id: 'r1', status, finishedAt: '2026-12-21T21:30:00Z' }]) }
    return path === '/documents' ? { body: page([received({})]) } : undefined
  })
  const { unmount } = renderApp('/divergencias')
  expect(await screen.findByText(/A última conferência falhou/)).toBeTruthy()
  expect(screen.queryByRole('heading', { name: 'Nenhuma divergência aberta' })).toBeNull()
  unmount()

  status = 'SUCCEEDED'
  renderApp('/divergencias')

  expect(await screen.findByRole('heading', { name: 'Nenhuma divergência aberta' })).toBeTruthy()
  expect(screen.queryByText(/Nenhum documento chegou/)).toBeNull()
})

test('the dashboard of a new organization says where to start', async () => {
  fakeApi('ANALYST', ({ path }) => (path === '/reports/summary' ? { body: { total: 0, bySeverity: [] } } : undefined))
  renderApp('/')

  expect(await screen.findByRole('heading', { name: 'Comece pelos documentos' })).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Enviar documentos' }).getAttribute('href')).toBe('/documentos')
})

test('the dashboard says when there are more pending documents and why a run was refused', async () => {
  const failed = Array.from({ length: 12 }, (_, i) =>
    received({ id: `d${i}`, status: 'FAILED', originalFilename: `nota-${i}.xml`, statusReason: 'Sem resposta do armazenamento.' }))
  fakeApi('ANALYST', ({ path, method, query }) => {
    if (path === '/documents') return { body: page(!query.get('status') || query.get('status') === 'FAILED' ? failed : []) }
    if (path === '/reports/summary') return { body: { total: 0, bySeverity: [] } }
    return path === '/reconciliation-runs' && method === 'POST' ? { status: 409, body: { detail: 'Já há uma conferência.' } } : undefined
  })
  const user = userEvent.setup()
  renderApp('/')

  const table = within(await screen.findByRole('table', { name: 'Documentos com pendência' }))
  expect(table.getAllByRole('row')).toHaveLength(11)
  expect(table.getAllByText('Falhou no processamento: Sem resposta do armazenamento.')).toHaveLength(10)
  expect(table.getByRole('link', { name: 'nota-0.xml' }).getAttribute('href')).toBe('/documentos?situacao=FAILED')
  expect(screen.getByText(/Há mais documentos com pendência/)).toBeTruthy()

  await user.click(screen.getByRole('button', { name: 'Conferir agora' }))
  expect((await screen.findByRole('alert')).textContent).toBe('Já há uma conferência.')
})

test('documents are filtered and paged by the address', async () => {
  const calls = fakeApi('ANALYST', ({ path }) =>
    path === '/documents' ? { body: { ...page([received({})]), totalElements: 60, totalPages: 3 } } : undefined)
  const queried = () => calls.filter((c) => c.path === '/documents' && c.query.get('size') === '20').at(-1)?.query
  const user = userEvent.setup()
  renderApp('/documentos?situacao=REJECTED&pagina=2')

  await screen.findByRole('button', { name: 'nota.xml' })
  expect([queried()?.get('status'), queried()?.get('page')]).toEqual(['REJECTED', '1'])

  await user.selectOptions(screen.getByLabelText('Tipo'), 'DANFE_PDF')
  await waitFor(() => expect([queried()?.get('status'), queried()?.get('type'), queried()?.get('page')]).toEqual(['REJECTED', 'DANFE_PDF', '0']))
})

test('a retried document is followed to the end, even when the filter hides it', async () => {
  let answer: { status: number; body?: object } = { status: 500, body: { detail: 'O servidor falhou.' } }
  let state = 'REJECTED'
  fakeApi('ANALYST', ({ path, method, query }) => {
    const file = received({ status: state, statusReason: 'Empresa não cadastrada.' })
    if (path === '/documents') return { body: page(query.get('status') === state ? [file] : []) }
    if (path === '/documents/d1') {
      state = 'REJECTED'
      return { body: file }
    }
    if (path !== '/documents/d1/reprocess' || method !== 'POST') return undefined
    if (answer.status !== 500) state = 'QUEUED'
    return answer
  })
  const user = userEvent.setup()
  renderApp('/documentos?situacao=REJECTED')

  const row = within(await screen.findByRole('row', { name: /nota\.xml/ }))
  await user.click(row.getByRole('button', { name: 'Processar de novo' }))
  expect((await row.findByRole('alert')).textContent).toBe('O servidor falhou.')

  // outra pessoa pediu antes: a API recusa, mas o documento está na fila
  answer = { status: 409, body: { detail: 'O documento já está na fila ou em processamento.' } }
  await user.click(row.getByRole('button', { name: 'Processar de novo' }))
  const line = await screen.findByText('nota.xml voltou para a fila.')
  expect(document.activeElement).toBe(line)
  expect(await screen.findByText('nota.xml: rejeitado. Empresa não cadastrada.', {}, { timeout: 4000 })).toBeTruthy()
  expect(await screen.findByRole('button', { name: 'Processar de novo' })).toBeTruthy()
})

test('the template menu closes with Esc and with a click outside', async () => {
  fakeApi('ANALYST', () => undefined)
  const user = userEvent.setup()
  renderApp('/documentos')
  const label = await screen.findByText('Baixar modelo de CSV')
  const menu = label.closest('details') as HTMLDetailsElement

  menu.open = true
  screen.getByRole('button', { name: 'Pagamentos' }).focus()
  await user.keyboard('{Escape}')
  expect(menu.open).toBe(false)
  expect(document.activeElement).toBe(label)

  menu.open = true
  await user.click(screen.getByRole('heading', { name: 'Documentos' }))
  expect(menu.open).toBe(false)
})

test('the published demo works without a server', async () => {
  const network = vi.fn()
  vi.stubGlobal('fetch', network)
  vi.stubEnv('VITE_RECORDED', 'true')
  answerWith(recordedApi)
  try {
    renderApp('/divergencias')
    expect(await listed()).toHaveLength(4)
    expect(await screen.findByText(/Sua conta só consulta/)).toBeTruthy()
    expect(screen.getByText(/respostas gravadas da API/)).toBeTruthy()
    expect(screen.getByRole('link', { name: 'Voltar ao início' }).getAttribute('href')).toBe('/')
    expect(screen.queryByRole('button', { name: 'Sair' })).toBeNull()
    expect(network).not.toHaveBeenCalled()
  } finally {
    answerWith((url, init) => fetch(url, init))
    vi.unstubAllEnvs()
  }
})
