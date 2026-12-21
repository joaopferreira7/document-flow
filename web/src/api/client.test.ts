import { beforeEach, expect, test, vi } from 'vitest'

const organization = { id: 'o1', name: 'Comercial Exemplo', role: 'OWNER' }
const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status })

/** Uma API de mentira que gira o refresh token e derruba a sessão se um antigo voltar. */
function fakeApi() {
  let valid = 'token-0'
  let count = 0
  const calls = { refresh: 0 }
  vi.stubGlobal('fetch', async (url: string, init: RequestInit) => {
    await Promise.resolve()
    if (url === '/api/v1/auth/refresh') {
      calls.refresh++
      valid = `token-${++count}`
      return json(200, { accessToken: valid, organization })
    }
    const sent = (init.headers as Record<string, string>).Authorization
    return sent === `Bearer ${valid}` ? json(200, { ok: true }) : json(401, { detail: 'Autenticação necessária.' })
  })
  return { calls, expire: () => { valid = 'outro' } }
}

beforeEach(() => vi.resetModules())

test('parallel requests with an expired token refresh only once', async () => {
  const api = fakeApi()
  const { get, restoreSession } = await import('./client')
  await restoreSession()
  api.expire()

  const results = await Promise.all([get('/a'), get('/b'), get('/c')])

  expect(results).toEqual([{ ok: true }, { ok: true }, { ok: true }])
  expect(api.calls.refresh).toBe(2)
})

test('restoring twice at the same time uses the cookie once', async () => {
  const api = fakeApi()
  const { restoreSession } = await import('./client')

  await Promise.all([restoreSession(), restoreSession()])

  expect(api.calls.refresh).toBe(1)
})

test('refresh waits for the lock shared between tabs', async () => {
  fakeApi()
  const request = vi.fn((_name: string, action: () => Promise<unknown>) => action())
  vi.stubGlobal('navigator', { locks: { request } })
  const { restoreSession } = await import('./client')

  await restoreSession()

  expect(request).toHaveBeenCalledWith('documentflow-refresh', expect.any(Function))
})

test('an ended session closes and asks to log in', async () => {
  vi.stubGlobal('fetch', async () => json(401, {}))
  const { get, listenToSession } = await import('./client')
  const listener = vi.fn()
  listenToSession(listener)

  await expect(get('/a')).rejects.toMatchObject({ status: 401, message: 'Sua sessão terminou. Entre de novo.' })
  expect(listener).toHaveBeenCalledWith(null)
})

test('a server failure during refresh does not log the user out', async () => {
  vi.stubGlobal('fetch', async (url: string) => json(url.endsWith('/refresh') ? 503 : 401, {}))
  const { get, listenToSession } = await import('./client')
  const listener = vi.fn()
  listenToSession(listener)

  await expect(get('/a')).rejects.toMatchObject({ status: 503 })
  expect(listener).not.toHaveBeenCalled()
})

test('shows the message that the API sent', async () => {
  vi.stubGlobal('fetch', async () => json(409, { detail: 'Este arquivo já foi enviado.' }))
  const { get } = await import('./client')

  await expect(get('/a')).rejects.toThrow('Este arquivo já foi enviado.')
})
