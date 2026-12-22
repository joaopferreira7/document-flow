import { cleanup, createEvent, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { answerWith } from './api/client'
import type { Finding } from './api/types'
import { recordedApi } from './demo/server'
import { fakeApi, finding, page } from './test/api'
import { renderApp } from './test/render'

beforeEach(() => vi.stubGlobal('matchMedia', () => ({ matches: true })))
afterEach(cleanup)

/** Guarda as divergências como a API: decidir muda a situação e a versão. */
function findingsApi(role: 'ANALYST' | 'VIEWER', all: Finding[], conflict = false) {
  return fakeApi(role, ({ path, method, query }) => {
    if (path === '/findings') {
      return { body: page(all.filter((f) => f.status === query.get('status') && f.severity === query.get('severity'))) }
    }
    const [, , id, action] = path.split('/')
    const target = path.startsWith('/findings/') ? all.find((f) => f.id === id) : undefined
    if (!target) return undefined
    if (method === 'POST') {
      if (conflict) {
        // outra pessoa decidiu enquanto esta tela estava aberta
        target.status = 'ACKNOWLEDGED'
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

  expect(await screen.findByText('Divergência reconhecida.')).toBeTruthy()
  expect(calls.find((c) => c.path === '/findings/critical/acknowledge')?.body).toEqual({ version: 3 })
  expect(await listed()).toHaveLength(2)
  expect(await screen.findByText('A nota cita o pedido PC-ALTA, que não está no sistema.')).toBeTruthy()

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

  await user.type(screen.getByLabelText('Justificativa (obrigatória)'), 'Combinado por telefone')
  await user.click(screen.getByRole('button', { name: 'Descartar divergência' }))

  expect(await screen.findByText('Divergência descartada.')).toBeTruthy()
  expect(calls.find((c) => c.path.endsWith('/dismiss'))?.body).toEqual({ version: 3, comment: 'Combinado por telefone' })
})

test('a conflict shows why and takes the already decided item off the list', async () => {
  findingsApi('ANALYST', three(), true)
  const user = userEvent.setup()
  renderApp('/divergencias')

  await user.click(await screen.findByRole('button', { name: 'Reconhecer' }))

  expect((await screen.findByRole('alert')).textContent).toContain('A divergência mudou')
  await waitFor(async () => expect(await listed()).toHaveLength(2))
  expect(screen.getByRole('alert').textContent).toContain('A divergência mudou')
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
  let finished = false
  const run = { id: 'r1', status: 'PENDING', finishedAt: null }
  fakeApi('ANALYST', ({ path, query }) => {
    if (path === '/reconciliation-runs') {
      if (!finished) {
        finished = true
        return { body: page([run]) }
      }
      return { body: page([{ ...run, status: 'SUCCEEDED', finishedAt: '2026-12-21T21:30:00Z' }]) }
    }
    if (path === '/findings') return { body: page(finished && query.get('severity') === 'HIGH' && ran() ? [finding({})] : []) }
    return undefined
  })
  const started = Date.now()
  const ran = () => Date.now() - started > 1500
  renderApp('/divergencias')

  expect(await screen.findByText('Nenhuma divergência nesta situação.')).toBeTruthy()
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

test('leaving goes back to the login', async () => {
  fakeApi('ANALYST', ({ path }) => (path === '/auth/logout' ? { status: 204 } : undefined))
  const user = userEvent.setup()
  renderApp('/')

  await user.click(await screen.findByRole('button', { name: 'Sair' }))

  expect(await screen.findByRole('button', { name: 'Entrar' })).toBeTruthy()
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
