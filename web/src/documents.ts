import { get } from './api/client'
import type { CsvType, DocumentFile, DocumentStatus, DocumentType, InvoiceSummary, Page } from './api/types'
import { invoiceNumberOf } from './format'

export const TYPE_NAME: Record<DocumentType, string> = {
  NFE: 'NF-e',
  NFE_CANCELLATION: 'Cancelamento de NF-e',
  DANFE_PDF: 'DANFE',
  PURCHASE_ORDER_CSV: 'Pedidos de compra',
  PAYMENT_CSV: 'Pagamentos',
}

export const STATUS_NAME: Record<DocumentStatus, string> = {
  QUEUED: 'Na fila',
  PROCESSING: 'Processando',
  PROCESSED: 'Processado',
  REJECTED: 'Rejeitado',
  FAILED: 'Falhou',
}

export const isWaiting = (d: DocumentFile) => d.status === 'QUEUED' || d.status === 'PROCESSING'

/** O PDF só traz a chave; quem tem os dados é o XML da mesma nota. */
const needsXml = (d: DocumentFile) => d.type === 'DANFE_PDF' && d.status === 'PROCESSED' && d.relatedAccessKey !== null

/** As chaves de acesso, entre os DANFEs da lista, cujo XML ainda não chegou. */
export async function loadMissingXml(documents: DocumentFile[]): Promise<Set<string>> {
  const keys = [...new Set(documents.filter(needsXml).map((d) => d.relatedAccessKey as string))]
  const found = await Promise.all(keys.map((accessKey) => get<Page<InvoiceSummary>>('/invoices', { accessKey, size: 1 })))
  return new Set(keys.filter((_, index) => found[index]?.totalElements === 0))
}

export function noteOf(document: DocumentFile, missingXml: ReadonlySet<string>): string | null {
  if (document.status === 'REJECTED' || document.status === 'FAILED') return document.statusReason
  if (!document.relatedAccessKey) return null
  const number = invoiceNumberOf(document.relatedAccessKey)
  return missingXml.has(document.relatedAccessKey) ? `Falta o XML da nota ${number}` : `Nota ${number}`
}

/** Documentos que esperam alguém: rejeitados, falhos e DANFEs sem XML. */
export async function loadPending(): Promise<{ document: DocumentFile; note: string | null }[]> {
  const list = (params: Record<string, string>) => get<Page<DocumentFile>>('/documents', { ...params, size: 20 })
  const [failed, rejected, danfes] = await Promise.all([
    list({ status: 'FAILED' }), list({ status: 'REJECTED' }), list({ type: 'DANFE_PDF', status: 'PROCESSED' }),
  ])
  const missing = await loadMissingXml(danfes.content)
  const withoutXml = danfes.content.filter((d) => d.relatedAccessKey && missing.has(d.relatedAccessKey))
  return [...failed.content, ...rejected.content, ...withoutXml]
    .slice(0, 10)
    .map((document) => ({ document, note: noteOf(document, missing) }))
}

/** A API precisa saber o que o CSV traz. O cabeçalho do modelo já diz; se não disser, a tela pergunta. */
export function csvTypeOf(firstLine: string): CsvType | null {
  const columns = firstLine.replace(/^\uFEFF/, '').toLowerCase().split(/[;,\t]/).map((c) => c.trim().replaceAll('"', ''))
  if (columns.includes('order_number')) return 'PURCHASE_ORDER_CSV'
  return columns.includes('external_reference') ? 'PAYMENT_CSV' : null
}
