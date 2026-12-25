import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { type ReactNode, useEffect, useEffectEvent, useRef, useState } from 'react'
import { useSearchParams } from 'react-router'
import { ApiError, download, get, post, upload } from '../api/client'
import type { CsvType, DocumentFile, DocumentIssue, DocumentStatus, DocumentType, Page } from '../api/types'
import { csvTypeOf, downloadDocument, isWaiting, loadMissingXml, noteOf, STATUS_NAME, TYPE_NAME } from '../documents'
import { dateTime, plural } from '../format'
import { expectRun } from '../runs'
import { useCanEdit } from '../session'
import { useTitle } from '../title'

interface Failure {
  name: string
  message: string
}

const oneOf = <T extends string>(names: Record<T, string>, value: string | null): T | null =>
  value !== null && Object.hasOwn(names, value) ? (value as T) : null

export function Documents() {
  useTitle('Documentos')
  const canEdit = useCanEdit()
  const queryClient = useQueryClient()
  const [params, setParams] = useSearchParams()
  const status = oneOf<DocumentStatus>(STATUS_NAME, params.get('situacao'))
  const type = oneOf<DocumentType>(TYPE_NAME, params.get('tipo'))
  const page = Math.max(0, (Number.parseInt(params.get('pagina') ?? '1', 10) || 1) - 1)
  const go = (to: { status?: string | null; type?: string | null; page?: number }, replace = false) => {
    const next = { status, type, page: 0, ...to }
    setParams({
      ...(next.status ? { situacao: next.status } : {}),
      ...(next.type ? { tipo: next.type } : {}),
      ...(next.page ? { pagina: String(next.page + 1) } : {}),
    }, { replace })
  }
  // um envio longo pode terminar com outra tela aberta, e mudar o endereço traria a pessoa de volta
  const onScreen = useRef(false)
  useEffect(() => {
    onScreen.current = true
    return () => { onScreen.current = false }
  }, [])
  const input = useRef<HTMLInputElement>(null)
  const [dragging, setDragging] = useState(false)
  const [progress, setProgress] = useState('')
  const [retried, setRetried] = useState<{ id: string; name: string; attempt: number }[]>([])
  const [failures, setFailures] = useState<Failure[]>([])
  /** CSVs cujo cabeçalho não diz o que trazem. */
  const [unknown, setUnknown] = useState<File[]>([])

  const list = useQuery({
    queryKey: ['documents', 'page', status, type, page],
    queryFn: async () => {
      const documents = await get<Page<DocumentFile>>('/documents', { status, type, page, size: 20 })
      return { documents, missing: await loadMissingXml(documents.content) }
    },
    placeholderData: (previous) => previous,
    refetchInterval: (query) => (query.state.data?.documents.content.some(isWaiting) ? 2000 : false),
  })
  const documents = list.data?.documents
  const missing = list.data?.missing ?? new Set<string>()

  const waiting = documents?.content.some(isWaiting) ?? false
  const settled = !list.isPlaceholderData
  const view = `${status} ${type} ${page}`
  const before = useRef<string | null>(null)
  useEffect(() => {
    if (!settled) return
    // mudar de filtro também esconde o que está na fila, e isso não quer dizer que terminou
    if (before.current === view && !waiting) {
      expectRun()
      void queryClient.invalidateQueries({ queryKey: ['runs'] })
      void queryClient.invalidateQueries({ queryKey: ['documents', 'pending'] })
    }
    before.current = waiting ? view : null
  }, [waiting, settled, view, queryClient])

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
      if (sent && onScreen.current) go({ status: null, type: null }, true)
      void queryClient.invalidateQueries({ queryKey: ['documents'] })
    },
  })
  const original = useMutation({ mutationFn: downloadDocument })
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
  const error = list.error ?? original.error ?? template.error

  return (
    <main className={dragging ? 'dragging' : undefined}>
      <div className="head">
        <div>
          <h1>Documentos</h1>
          {canEdit && <p className="muted"><span className="mouse">Arraste arquivos para esta tela: </span><span className="touch">Aceita </span>XML da NF-e, DANFE em PDF ou CSV.</p>}
        </div>
        <div className="actions">
          <Menu label="Baixar modelo de CSV">
            <button type="button" onClick={() => template.mutate('PURCHASE_ORDER_CSV')}>Pedidos de compra</button>
            <button type="button" onClick={() => template.mutate('PAYMENT_CSV')}>Pagamentos</button>
          </Menu>
          {canEdit && (
            <>
              <input ref={input} type="file" multiple hidden accept=".xml,.pdf,.csv" aria-label="Arquivos"
                onChange={(event) => { start([...(event.target.files ?? [])]); event.target.value = '' }} />
              <button type="button" className="primary" disabled={send.isPending} onClick={() => input.current?.click()}>Enviar arquivos</button>
            </>
          )}
        </div>
      </div>

      <div className="filters">
        <span>
          <label className="small" htmlFor="document-status">Situação</label>
          <select id="document-status" value={status ?? ''} onChange={(e) => go({ status: e.target.value || null })}>
            <option value="">Todas</option>
            {Object.entries(STATUS_NAME).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
          </select>
        </span>
        <span>
          <label className="small" htmlFor="document-type">Tipo</label>
          <select id="document-type" value={type ?? ''} onChange={(e) => go({ type: e.target.value || null })}>
            <option value="">Todos</option>
            {Object.entries(TYPE_NAME).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
          </select>
        </span>
      </div>

      {/* sempre na página: um leitor de tela só anuncia a mudança de uma região que já existia */}
      <p className="progress" role="status">{progress}</p>
      {retried.map((r) => <Retried key={`${r.id} ${r.attempt}`} {...r} />)}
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
      {settled && documents?.totalElements === 0 && (status || type
        ? <p className="muted">Nenhum documento com estes filtros.</p>
        : (
          <div className="empty">
            <p>Nenhum documento enviado.</p>
            {canEdit && <p className="muted">Envie os pedidos e os pagamentos em CSV e o XML das notas. A conferência roda sozinha quando eles chegam.</p>}
          </div>
        ))}
      {settled && !!documents?.totalElements && documents.content.length === 0 && (
        <p className="muted">Esta página não existe mais. <button type="button" className="link" onClick={() => go({})}>Ir para a primeira</button></p>
      )}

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
                <th scope="row" data-label="Arquivo">
                  <div>
                    <button type="button" className="link file" title="Baixar o original" disabled={original.isPending} onClick={() => original.mutate(d.id)}>{d.originalFilename}</button>
                  </div>
                </th>
                <td data-label="Tipo"><div>{TYPE_NAME[d.type]}</div></td>
                <td data-label="Situação">
                  <div>
                    <span className={d.status === 'REJECTED' || d.status === 'FAILED' ? 'wrong' : undefined}>{STATUS_NAME[d.status]}</span>
                    <small>{noteOf(d, missing)}</small>
                    {d.status === 'REJECTED' && <Issues id={d.id} />}
                    {(d.status === 'FAILED' || d.status === 'REJECTED') && canEdit && <Retry document={d} onQueued={() => setRetried((all) => [
                      ...all.filter((r) => r.id !== d.id), { id: d.id, name: d.originalFilename, attempt: Date.now() },
                    ])} />}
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
          <button type="button" disabled={page === 0} onClick={() => go({ page: page - 1 })}>Anterior</button>
          <span>Página {page + 1} de {documents.totalPages}</span>
          <button type="button" disabled={page + 1 >= documents.totalPages} onClick={() => go({ page: page + 1 })}>Próxima</button>
        </nav>
      )}
    </main>
  )
}

/** Fecha com Esc, com um clique fora e quando o foco sai. */
function Menu({ label, children }: { label: string; children: ReactNode }) {
  const menu = useRef<HTMLDetailsElement>(null)
  const close = () => menu.current?.removeAttribute('open')
  useEffect(() => {
    const outside = (event: PointerEvent) => {
      if (!menu.current?.contains(event.target as Node)) close()
    }
    document.addEventListener('pointerdown', outside)
    return () => document.removeEventListener('pointerdown', outside)
  }, [])
  return (
    <details ref={menu} className="menu"
      onBlur={(event) => { if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) close() }}
      onKeyDown={(event) => {
        if (event.key !== 'Escape') return
        close()
        menu.current?.querySelector('summary')?.focus()
      }}>
      <summary>{label}</summary>
      <div onClick={() => { close(); menu.current?.querySelector('summary')?.focus() }}>{children}</div>
    </details>
  )
}

/** Acompanha o documento até o fim, porque com a lista filtrada a linha dele some ao voltar para a fila. */
function Retried({ id, name, attempt }: { id: string; name: string; attempt: number }) {
  const queryClient = useQueryClient()
  const line = useRef<HTMLParagraphElement>(null)
  const { data } = useQuery({
    queryKey: ['documents', 'retried', id, attempt],
    queryFn: () => get<DocumentFile>(`/documents/${id}`),
    refetchInterval: (query) => (query.state.data && !isWaiting(query.state.data) ? false : 2000),
  })
  // o botão que tinha o foco sumiu com a linha
  useEffect(() => line.current?.focus(), [])
  const done = data !== undefined && !isWaiting(data)
  useEffect(() => {
    if (!done) return
    expectRun()
    for (const queryKey of [['runs'], ['documents', 'page'], ['documents', 'pending']]) void queryClient.invalidateQueries({ queryKey })
  }, [done, queryClient])
  return (
    <p ref={line} tabIndex={-1} role="status">
      {done ? `${name}: ${STATUS_NAME[data.status].toLowerCase()}${data.statusReason ? `. ${data.statusReason}` : '.'}` : `${name} voltou para a fila.`}
    </p>
  )
}

function Retry({ document, onQueued }: { document: DocumentFile; onQueued: () => void }) {
  const queryClient = useQueryClient()
  const retry = useMutation({
    mutationFn: () => post(`/documents/${document.id}/reprocess`),
    onSuccess: onQueued,
    // 409: outra pessoa já pediu, então só resta acompanhar
    onError: (error) => { if (error instanceof ApiError && error.status === 409) onQueued() },
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['documents'] }),
  })
  return (
    <>
      {document.status === 'REJECTED' && <small>Corrija o arquivo e envie de novo. Se faltava um cadastro, processe este mesmo.</small>}
      <button type="button" className="link" disabled={retry.isPending} onClick={() => retry.mutate()}>Processar de novo</button>
      {retry.error && <small className="alert" role="alert">{retry.error.message}</small>}
    </>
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
