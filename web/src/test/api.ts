import { vi } from 'vitest'
import type { Finding, Role } from '../api/types'

export interface Call {
  method: string
  path: string
  query: URLSearchParams
  body: unknown
}

type Answer = { status?: number; body?: unknown } | undefined
type Handler = (call: Call) => Answer | Promise<Answer>

export const page = (content: unknown[]) =>
  ({ content, page: 0, size: 20, totalElements: content.length, totalPages: content.length ? 1 : 0 })

export const finding = (over: Partial<Finding>): Finding => ({
  id: 'f1', ruleCode: 'ORDER_REFERENCE_NOT_FOUND', severity: 'HIGH', status: 'OPEN', companyId: 'c1', invoiceId: null,
  purchaseOrderId: null, paymentId: null, documentId: null, expectedValue: 'pedido cadastrado', actualValue: 'PC-1',
  details: {}, version: 3, createdAt: '2026-12-21T21:13:05Z', ...over,
})

/** Troca o fetch por uma API de mentira com sessão aberta. O que o teste não tratar responde uma lista vazia. */
export function fakeApi(role: Role, handler: Handler): Call[] {
  const calls: Call[] = []
  vi.stubGlobal('fetch', async (url: string, init: RequestInit = {}) => {
    const { pathname, searchParams } = new URL(url, 'http://localhost')
    const body = typeof init.body === 'string' ? JSON.parse(init.body) : init.body
    const call = { method: init.method ?? 'GET', path: pathname.replace('/api/v1', ''), query: searchParams, body }
    calls.push(call)
    const organization = { id: 'o1', name: 'Comercial Exemplo', role }
    const answer = await handler(call)
      ?? (call.path === '/auth/refresh' ? { body: { accessToken: 'token', organization } } : { body: page([]) })
    return answer.status === 204 ? new Response(null, { status: 204 }) : Response.json(answer.body ?? {}, { status: answer.status ?? 200 })
  })
  return calls
}
