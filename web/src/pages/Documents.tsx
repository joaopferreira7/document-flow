import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useEffectEvent, useRef, useState } from 'react'
import { download, get, post, upload } from '../api/client'
import type { CsvType, DocumentFile, DocumentIssue, Page } from '../api/types'
import { csvTypeOf, isWaiting, loadMissingXml, noteOf, STATUS_NAME, TYPE_NAME } from '../documents'
import { dateTime, plural } from '../format'
import { expectRun } from '../runs'
import { useCanEdit } from '../session'
import { useTitle } from '../title'

interface Failure {
  name: string
  message: string
}

export function Documents() {
  useTitle('Documentos')
  const canEdit = useCanEdit()
  const queryClient = useQueryClient()
  const [page, setPage] = useState(0)
  const input = useRef<HTMLInputElement>(null)
  const [dragging, setDragging] = useState(false)
  const [progress, setProgress] = useState('')
  const [failures, setFailures] = useState<Failure[]>([])
  /** CSVs cujo cabeçalho não diz o que trazem. */
  const [unknown, setUnknown] = useState<File[]>([])

  const list = useQuery({
    queryKey: ['documents', 'page', page],
    queryFn: async () => {
      const documents = await get<Page<DocumentFile>>('/documents', { page, size: 20 })
      return { documents, missing: await loadMissingXml(documents.content) }
    },
    placeholderData: (previous) => previous,
    refetchInterval: (query) => (query.state.data?.documents.content.some(isWaiting) ? 2000 : false),
  })
  const documents = list.data?.documents
  const missing = list.data?.missing ?? new Set<string>()

  const waiting = documents?.content.some(isWaiting) ?? false
  const before = useRef(false)
  useEffect(() => {
    if (before.current && !waiting) {
      expectRun()
      void queryClient.invalidateQueries({ queryKey: ['runs'] })
      void queryClient.invalidateQueries({ queryKey: ['documents', 'pending'] })
    }
    before.current = waiting
  }, [waiting, queryClient])

  const send = useMutation({
    mutationFn: async ({ files, type }: { files: File[]; type?: CsvType }) => {
      let sent = 0
      setFailures([])
      // um de cada vez: uma pasta inteira de uma vez pesaria no servidor e no navegador
      for (const [index, file] of files.entries()) {
        setProgress(`Enviando ${file.name} (${index + 1} de ${files.length})`)
        try {
          let csv = type
          if (!csv && /\.csv$/i.test(file.name)) {
            const detected = csvTypeOf((await file.slice(0, 2000).text()).split(/\r?\n/)[0] ?? '')
            if (!detected) {
              setUnknown((current) => [...current, file])
              continue
            }
            csv = detected
          }
          await upload('/documents', file, { type: csv })
          sent++
        } catch (error) {
          setFailures((current) => [...current, { name: file.name, message: (error as Error).message }])
        }
      }
      return sent
    },
    onSuccess: (sent) => {
      setProgress(sent ? plural(sent, 'arquivo enviado.', 'arquivos enviados.') : '')
      if (sent) setPage(0)
      void queryClient.invalidateQueries({ queryKey: ['documents'] })
    },
  })
  const retry = useMutation({
    mutationFn: (id: string) => post(`/documents/${id}/reprocess`),
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['documents'] }),
  })
  const template = useMutation({
    mutationFn: (type: CsvType) =>
      download(`/csv-templates/${type}`, type === 'PAYMENT_CSV' ? 'pagamentos.csv' : 'pedidos.csv'),
  })

  const start = (files: File[]) => {
    if (files.length && !send.isPending) send.mutate({ files })
  }
  const decideType = (file: File, type?: CsvType) => {
    setUnknown((current) => current.filter((f) => f !== file))
    if (type) send.mutate({ files: [file], type })
  }
  // na janela toda: um arquivo solto fora da área faria o navegador abri-lo e sair do sistema
  const dropped = useEffectEvent((files: File[]) => {
    if (canEdit) start(files)
  })
  const hovering = useEffectEvent((over: boolean) => setDragging(over && canEdit))
  useEffect(() => {
    const over = (event: DragEvent) => {
      event.preventDefault()
      hovering(true)
    }
    // sem relatedTarget, o ponteiro saiu da janela
    const leave = (event: DragEvent) => {
      if (!event.relatedTarget) hovering(false)
    }
    const drop = (event: DragEvent) => {
      event.preventDefault()
      hovering(false)
      dropped([...(event.dataTransfer?.files ?? [])])
    }
    window.addEventListener('dragover', over)
    window.addEventListener('dragleave', leave)
    window.addEventListener('drop', drop)
    return () => {
      window.removeEventListener('dragover', over)
      window.removeEventListener('dragleave', leave)
      window.removeEventListener('drop', drop)
    }
  }, [])
  const error = list.error ?? retry.error ?? template.error

  return (
    <main className={dragging ? 'dragging' : undefined}>
      <div className="head">
        <div>
          <h1>Documentos</h1>
          {canEdit && <p className="muted">Arraste arquivos para esta tela: XML da NF-e, DANFE em PDF ou CSV.</p>}
        </div>
        <div className="actions">
          <details className="menu">
            <summary>Baixar modelo de CSV</summary>
            <div onClick={(event) => event.currentTarget.closest('details')?.removeAttribute('open')}>
              <button type="button" onClick={() => template.mutate('PURCHASE_ORDER_CSV')}>Pedidos de compra</button>
              <button type="button" onClick={() => template.mutate('PAYMENT_CSV')}>Pagamentos</button>
            </div>
          </details>
          {canEdit && (
            <>
              <input ref={input} type="file" multiple hidden accept=".xml,.pdf,.csv" aria-label="Arquivos"
                onChange={(event) => { start([...(event.target.files ?? [])]); event.target.value = '' }} />
              <button type="button" className="primary" disabled={send.isPending} onClick={() => input.current?.click()}>Enviar arquivos</button>
            </>
          )}
        </div>
      </div>

      {progress && <p role="status">{progress}</p>}
      {failures.length > 0 && (
        <ul className="error" role="alert">{failures.map((f, i) => <li key={i}>{f.name}: {f.message}</li>)}</ul>
      )}
      {unknown.map((file, index) => (
        <div key={index} className="ask" role="group" aria-label={`Tipo de ${file.name}`}>
          <span>O que há em {file.name}?</span>
          <button type="button" disabled={send.isPending} onClick={() => decideType(file, 'PURCHASE_ORDER_CSV')}>Pedidos de compra</button>
          <button type="button" disabled={send.isPending} onClick={() => decideType(file, 'PAYMENT_CSV')}>Pagamentos</button>
          <button type="button" className="link" onClick={() => decideType(file)}>Não enviar</button>
        </div>
      ))}
      {error && <p className="error" role="alert">{error.message}</p>}
      {list.isPending && <p className="muted" role="status">Carregando…</p>}
      {documents?.totalElements === 0 && <p className="muted">Nenhum documento enviado.</p>}

      {!!documents?.content.length && (
        <table className="list" aria-label="Documentos">
          <thead>
            <tr>
              <th scope="col" style={{ width: '27%' }}>Arquivo</th><th scope="col" style={{ width: '19%' }}>Tipo</th>
              <th scope="col" style={{ width: '34%' }}>Situação</th><th scope="col">Enviado</th>
            </tr>
          </thead>
          <tbody>
            {documents.content.map((d) => (
              <tr key={d.id}>
                <th scope="row" data-label="Arquivo"><div>{d.originalFilename}</div></th>
                <td data-label="Tipo"><div>{TYPE_NAME[d.type]}</div></td>
                <td data-label="Situação">
                  <div>
                    <span className={d.status === 'REJECTED' || d.status === 'FAILED' ? 'wrong' : undefined}>{STATUS_NAME[d.status]}</span>
                    <small>{noteOf(d, missing)}</small>
                    {d.status === 'REJECTED' && <Issues id={d.id} />}
                    {d.status === 'FAILED' && canEdit && (
                      <button type="button" className="link" disabled={retry.isPending} onClick={() => retry.mutate(d.id)}>Processar de novo</button>
                    )}
                  </div>
                </td>
                <td data-label="Enviado"><div>{dateTime(d.createdAt)}</div></td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {documents && documents.totalPages > 1 && (
        <nav className="pages" aria-label="Páginas">
          <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)}>Anterior</button>
          <span>Página {page + 1} de {documents.totalPages}</span>
          <button type="button" disabled={page + 1 >= documents.totalPages} onClick={() => setPage(page + 1)}>Próxima</button>
        </nav>
      )}
    </main>
  )
}

/** Todos os motivos da rejeição; a linha da tabela só mostra o resumo. */
function Issues({ id }: { id: string }) {
  const [open, setOpen] = useState(false)
  const issues = useQuery({
    queryKey: ['documents', 'issues', id],
    queryFn: () => get<Page<DocumentIssue>>(`/documents/${id}/issues`, { size: 50 }),
    enabled: open,
  })
  return (
    <>
      <button type="button" className="link" aria-expanded={open} onClick={() => setOpen(!open)}>{open ? 'Esconder motivos' : 'Ver motivos'}</button>
      {open && issues.error && <small className="alert">{issues.error.message}</small>}
      {open && issues.data && (
        <ul className="issues">
          {issues.data.content.map((issue, i) => <li key={i}>{issue.lineNumber !== null && `Linha ${issue.lineNumber}: `}{issue.message}</li>)}
          {issues.data.totalPages > 1 && <li>E mais {issues.data.totalElements - issues.data.content.length}.</li>}
        </ul>
      )}
    </>
  )
}
