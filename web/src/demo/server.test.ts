import { beforeEach, describe, expect, it } from 'vitest'
import type { Finding, Page } from '../api/types'
import { recordedApi } from './server'

const call = (path: string, method = 'GET') => recordedApi(`/api/v1${path}`, { method })
const list = async <T>(path: string): Promise<Page<T>> => (await call(path)).json()

describe('the recorded API', () => {
  beforeEach(() => sessionStorage.clear())

  it('has no session until the visitor enters, and none after leaving', async () => {
    expect((await call('/auth/refresh', 'POST')).status).toBe(401)
    const entered = await (await call('/auth/login', 'POST')).json()
    expect(entered.organization).toMatchObject({ name: 'Comercial Exemplo', role: 'VIEWER' })
    expect((await call('/auth/refresh', 'POST')).status).toBe(200)
    expect((await call('/auth/logout', 'POST')).status).toBe(204)
    expect((await call('/auth/refresh', 'POST')).status).toBe(401)
  })

  it('filters and pages like the real one', async () => {
    const critical = await list<Finding>('/findings?status=OPEN&severity=CRITICAL&page=0&size=1')
    expect(critical).toMatchObject({ page: 0, size: 1, totalElements: 2, totalPages: 2 })
    expect(critical.content).toHaveLength(1)
    const second = await list<Finding>('/findings?status=OPEN&severity=CRITICAL&page=1&size=1')
    expect(second.content[0]?.id).not.toBe(critical.content[0]?.id)
    expect((await list('/findings?status=OPEN&severity=MEDIUM')).totalPages).toBe(0)
  })

  it('matches the open findings with the recorded summary', async () => {
    const summary = await (await call('/reports/summary?status=OPEN')).json()
    expect(summary.total).toBe((await list('/findings?status=OPEN')).totalElements)
  })

  it('knows that one DANFE has no XML', async () => {
    const danfes = (await list<{ relatedAccessKey: string }>('/documents?type=DANFE_PDF&status=PROCESSED')).content
    const found = await Promise.all(danfes.map(async (d) => (await list(`/invoices?accessKey=${d.relatedAccessKey}`)).totalElements))
    expect(found.sort()).toEqual([0, 1])
  })

  it('answers every record that a finding points to', async () => {
    const { content } = await list<Finding>('/findings')
    for (const f of content) {
      const paths = [
        `/findings/${f.id}`,
        f.invoiceId && `/invoices/${f.invoiceId}`,
        f.purchaseOrderId && `/purchase-orders/${f.purchaseOrderId}`,
        f.paymentId && `/payments/${f.paymentId}`,
      ].filter((p) => p !== null)
      for (const path of paths) expect((await call(path)).status, path).toBe(200)
    }
  })

  it('keeps the mark that lets a spreadsheet read the accents', async () => {
    for (const path of ['/reports/findings.csv?status=OPEN', '/reports/findings.csv?status=DISMISSED', '/csv-templates/PAYMENT_CSV']) {
      const response = await call(path)
      expect(response.status).toBe(200)
      expect([...new Uint8Array(await response.arrayBuffer())].slice(0, 3)).toEqual([0xef, 0xbb, 0xbf])
    }
  })

  it('refuses changes and unknown paths', async () => {
    expect((await call('/reconciliation-runs', 'POST')).status).toBe(403)
    expect((await call('/nothing')).status).toBe(404)
    expect((await call('/invoices/constructor')).status).toBe(404)
  })
})
