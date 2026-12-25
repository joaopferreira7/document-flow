import type { AuthResult, Organization } from './types'

const BASE = '/api/v1'
/** Pede o refresh token num cookie HttpOnly. Também é o que impede outro site de renovar a sessão. */
const COOKIE_MODE = { 'X-Session-Mode': 'cookie' }

export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

/** Só na memória: some ao fechar a aba, e o cookie abre a sessão de novo. */
let accessToken: string | null = null
let refreshing: Promise<Organization | null> | null = null
let onSession: (organization: Organization | null) => void = () => {}

/** Quem responde às chamadas: a rede ou, na demonstração sem servidor, as respostas gravadas. */
let answer: (url: string, init: RequestInit) => Promise<Response> = (url, init) => fetch(url, init)

/** O id de quem entrou, que o token de acesso já traz. A demonstração sem servidor não tem um. */
export function currentUserId(): string | null {
  try {
    const payload = accessToken?.split('.')[1]?.replaceAll('-', '+').replaceAll('_', '/')
    return payload ? (JSON.parse(atob(payload)).sub ?? null) : null
  } catch {
    return null
  }
}

export function answerWith(api: typeof answer): void {
  answer = api
}

export function listenToSession(listener: (organization: Organization | null) => void): void {
  onSession = listener
}

async function send(path: string, init: RequestInit): Promise<Response> {
  let response: Response
  try {
    response = await answer(BASE + path, init)
  } catch {
    throw new ApiError(0, 'Não foi possível falar com o servidor. Verifique a conexão e tente de novo.')
  }
  return response
}

async function failure(response: Response): Promise<ApiError> {
  const problem = await response.json().catch(() => null)
  const fields: { message?: string }[] = Array.isArray(problem?.errors) ? problem.errors : []
  const message = fields.map((f) => f.message).filter(Boolean).join(' ') || problem?.detail
  return new ApiError(
    response.status,
    message || (response.status === 413 ? 'O arquivo passa do tamanho aceito.' : 'O servidor não conseguiu responder. Tente de novo.'),
  )
}

function open(result: AuthResult): Organization {
  accessToken = result.accessToken
  onSession(result.organization)
  return result.organization
}

function close(): null {
  accessToken = null
  onSession(null)
  return null
}

/**
 * Renova a sessão pelo cookie; nulo quando não há sessão. O token muda a cada uso, e usar o antigo de
 * novo derruba a sessão inteira. Por isso só uma renovação acontece por vez, inclusive entre abas.
 */
export function restoreSession(): Promise<Organization | null> {
  refreshing ??= exclusive(async () => {
    const response = await send('/auth/refresh', { method: 'POST', headers: COOKIE_MODE })
    if (response.status === 401) return close()
    if (!response.ok) throw await failure(response)
    return open(await response.json())
  }).finally(() => {
    refreshing = null
  })
  return refreshing
}

function exclusive<T>(action: () => Promise<T>): Promise<T> {
  return navigator.locks ? navigator.locks.request('documentflow-refresh', action) : action()
}

export async function login(email: string, password: string): Promise<Organization> {
  const response = await send('/auth/login', {
    method: 'POST',
    headers: { ...COOKIE_MODE, 'Content-Type': 'application/json' },
    body: JSON.stringify({ email, password }),
  })
  if (!response.ok) throw await failure(response)
  return open(await response.json())
}

export async function logout(): Promise<void> {
  const response = await exclusive(() => send('/auth/logout', { method: 'POST', headers: COOKIE_MODE }))
  // 401: já não havia sessão
  if (!response.ok && response.status !== 401) throw await failure(response)
  close()
}

async function request(path: string, init: RequestInit = {}): Promise<Response> {
  const attempt = () =>
    send(path, { ...init, headers: { ...init.headers, Authorization: `Bearer ${accessToken}` } })

  const used = accessToken
  let response = await attempt()
  if (response.status === 401) {
    // outra chamada pode ter renovado enquanto esta esperava
    if (accessToken === used && !(await restoreSession())) {
      throw new ApiError(401, 'Sua sessão terminou. Entre de novo.')
    }
    response = await attempt()
  }
  if (!response.ok) throw await failure(response)
  return response
}

type Params = Record<string, string | number | null | undefined>

function withQuery(path: string, params: Params): string {
  const query = new URLSearchParams()
  for (const [name, value] of Object.entries(params)) {
    if (value !== null && value !== undefined) query.set(name, String(value))
  }
  return query.size ? `${path}?${query}` : path
}

export async function get<T>(path: string, params: Params = {}): Promise<T> {
  return (await request(withQuery(path, params))).json()
}

export async function post<T>(path: string, body?: unknown): Promise<T> {
  const init: RequestInit = body === undefined
    ? { method: 'POST' }
    : { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }
  return (await request(path, init)).json()
}

/** A API responde sem corpo. */
export async function remove(path: string): Promise<void> {
  await request(path, { method: 'DELETE' })
}

export async function upload<T>(path: string, file: File, params: Params = {}): Promise<T> {
  const body = new FormData()
  body.set('file', file)
  return (await request(withQuery(path, params), { method: 'POST', body })).json()
}

/** Um link comum não leva o token, então o arquivo é baixado aqui e entregue ao navegador. */
export async function download(path: string, filename: string, params: Params = {}): Promise<void> {
  const url = URL.createObjectURL(await (await request(withQuery(path, params))).blob())
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
