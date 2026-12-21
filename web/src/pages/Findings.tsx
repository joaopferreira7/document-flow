import { type InfiniteData, useInfiniteQuery, useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query'
import { type FormEvent, useEffect, useEffectEvent, useRef, useState } from 'react'
import { useSearchParams } from 'react-router'
import { ApiError, download, get, post } from '../api/client'
import type { Finding, FindingEvent, FindingHistory, FindingStatus } from '../api/types'
import { brief, describe, type Related, SEVERITY_NAME } from '../findings/describe'
import { type Batch, type Cursor, loadBatch, loadInvoice, loadRelated } from '../findings/load'
import { dateTime } from '../format'
import { useCanEdit } from '../session'
import { useTitle } from '../title'

const FILTERS: Partial<Record<FindingStatus, string>> = {
  OPEN: 'Abertas', ACKNOWLEDGED: 'Reconhecidas', DISMISSED: 'Descartadas',
}
const FADE = 180

export function Findings() {
  useTitle('Divergências')
  const [params, setParams] = useSearchParams()
  const requested = params.get('situacao')
  const status: FindingStatus = requested === 'ACKNOWLEDGED' || requested === 'DISMISSED' ? requested : 'OPEN'
  const queryClient = useQueryClient()
  const [notice, setNotice] = useState('')
  const [conflict, setConflict] = useState('')
  const [leaving, setLeaving] = useState<string | null>(null)
  const detail = useRef<HTMLElement>(null)
  const picked = useRef(false)

  const list = useInfiniteQuery({
    queryKey: ['findings', 'list', status],
    queryFn: ({ pageParam }) => loadBatch(status, pageParam),
    initialPageParam: { severity: 0, page: 0 } as Cursor,
    getNextPageParam: (last) => last.next,
  })
  const findings = list.data?.pages.flatMap((p) => p.findings) ?? []
  const selected = params.get('id') ?? findings[0]?.id ?? null

  // a lista só traz o id da nota; o número vem à parte e fica guardado para o detalhe
  const invoiceIds = [...new Set(findings.map((f) => f.invoiceId).filter((id): id is string => id !== null))]
  const invoices = useQueries({
    queries: invoiceIds.map((id) => ({ queryKey: ['invoice', id], queryFn: () => loadInvoice(id), staleTime: Infinity })),
  })
  const numbers = new Map(invoiceIds.map((id, index) => [id, invoices[index]?.data?.number]))

  const exportCsv = useMutation({ mutationFn: () => download('/reports/findings.csv', 'divergencias.csv', { status }) })

  const select = (id: string | null, situation: FindingStatus = status) =>
    setParams({ ...(situation === 'OPEN' ? {} : { situacao: situation }), ...(id ? { id } : {}) }, { replace: true })

  const clearMessages = () => {
    setNotice('')
    setConflict('')
  }

  const pick = (id: string) => {
    clearMessages()
    picked.current = true
    if (id === selected) showDetail()
    else select(id)
  }

  /**
   * No celular o detalhe fica abaixo da lista: sem isto, o toque parece não fazer nada. Espera o conteúdo,
   * porque antes dele a página é curta demais para rolar até lá.
   */
  const showDetail = () => {
    if (!picked.current || !detail.current) return
    picked.current = false
    if (detail.current.getBoundingClientRect().top > window.innerHeight / 2) {
      detail.current.focus({ preventScroll: true })
      detail.current.scrollIntoView({
        behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth',
      })
    }
  }

  /** Só depois que a API confirmou: tira da lista com um esmaecer curto e abre a próxima. */
  const decided = (finding: Finding, message: string) => {
    setConflict('')
    setLeaving(finding.id)
    setTimeout(() => {
      const index = findings.findIndex((f) => f.id === finding.id)
      const rest = findings.filter((f) => f.id !== finding.id)
      queryClient.setQueryData<InfiniteData<Batch, Cursor>>(['findings', 'list', status], (data) => data && {
        ...data,
        pages: data.pages.map((p) => ({ ...p, findings: p.findings.filter((f) => f.id !== finding.id) })),
      })
      select(rest[Math.max(index, 0)]?.id ?? rest.at(-1)?.id ?? null)
      setLeaving(null)
      setNotice(message)
      void queryClient.invalidateQueries({ queryKey: ['summary'] })
      void queryClient.invalidateQueries({ queryKey: ['findings'] })
    }, FADE)
  }

  /** Alguém decidiu antes, ou a conferência mudou os valores. O aviso fica aqui porque o detalhe recarrega. */
  const outdated = (message: string) => {
    setConflict(message)
    void queryClient.invalidateQueries({ queryKey: ['summary'] })
    void queryClient.invalidateQueries({ queryKey: ['findings'] })
  }

  return (
    <main>
      <div className="head">
        <div className="head-title"><h1>Divergências</h1><span className="muted" role="status">{notice}</span></div>
        <div className="actions">
          <label className="small" htmlFor="situation">Situação</label>
          <select id="situation" value={status} onChange={(e) => { clearMessages(); select(null, e.target.value as FindingStatus) }}>
            {Object.entries(FILTERS).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
          </select>
          <button type="button" disabled={exportCsv.isPending} onClick={() => exportCsv.mutate()}>Exportar CSV</button>
        </div>
      </div>
      {(list.error ?? exportCsv.error) && <p className="error" role="alert">{(list.error ?? exportCsv.error)?.message}</p>}
      {conflict && <p className="error" role="alert">{conflict}</p>}
      {list.isPending && <p className="muted" role="status">Carregando…</p>}
      {list.data && (
        <div className="split">
          <div className="split-list" role="group" aria-label="Lista de divergências">
            {findings.map((finding) => {
              const text = brief(finding, finding.invoiceId ? numbers.get(finding.invoiceId) : undefined)
              return (
                <button key={finding.id} type="button" aria-pressed={finding.id === selected}
                  className={finding.id === leaving ? 'leaving' : undefined} onClick={() => pick(finding.id)}>
                  <span><strong>{text.title}</strong><small className={finding.severity === 'CRITICAL' ? 'critical' : undefined}>{SEVERITY_NAME[finding.severity]}</small></span>
                  <span className="small"><span>{text.place}</span><span>{text.difference}</span></span>
                </button>
              )
            })}
            {list.hasNextPage && (
              <button type="button" className="more" disabled={list.isFetchingNextPage} onClick={() => list.fetchNextPage()}>
                {list.isFetchingNextPage ? 'Carregando…' : 'Mostrar mais'}
              </button>
            )}
          </div>
          <section ref={detail} className="split-detail" aria-label="Conferência" tabIndex={-1}>
            {selected
              ? <Detail key={selected} id={selected} onReady={showDetail} onDecided={decided} onOutdated={outdated} />
              : <p className="muted">Nenhuma divergência nesta situação.</p>}
          </section>
        </div>
      )}
    </main>
  )
}

interface DetailProps {
  id: string
  onReady: () => void
  onDecided: (finding: Finding, message: string) => void
  onOutdated: (message: string) => void
}

function Detail({ id, onReady, onDecided, onOutdated }: DetailProps) {
  const canEdit = useCanEdit()
  const history = useQuery({ queryKey: ['findings', 'one', id], queryFn: () => get<FindingHistory>(`/findings/${id}`) })
  const finding = history.data?.finding
  const related = useQuery({
    queryKey: ['findings', 'related', id, finding?.version],
    queryFn: () => loadRelated(finding as Finding),
    enabled: finding !== undefined,
  })
  const ready = finding !== undefined && !related.isPending
  const announce = useEffectEvent(onReady)
  useEffect(() => {
    if (ready) announce()
  }, [ready])

  if (history.error) return <p className="error" role="alert">{history.error.message}</p>
  // espera os dois: mostrar em partes faria a tabela pular
  if (!finding || related.isPending) return <p className="muted" role="status">Carregando…</p>

  const records: Related = related.data ?? {}
  const view = describe(finding, records)
  const supplier = records.invoice?.supplier ?? records.order?.supplier ?? records.payment?.supplier
  return (
    <div className="detail">
      <div>
        <div className="detail-title"><h2>{view.title}</h2><span className="impact">{view.impact}</span></div>
        <p>{view.sentence}</p>
        {supplier && <p className="small">{supplier.legalName}, <span className="nowrap">{supplier.taxIdFormatted}</span></p>}
      </div>
      <table className="compare" aria-label="Comparação">
        <thead><tr><th scope="col">Campo</th><th scope="col">{view.left}</th><th scope="col">{view.right}</th></tr></thead>
        <tbody>
          {view.rows.map((row, index) => (
            <tr key={index}><th scope="row">{row.label}</th><td>{row.left}</td><td className={row.wrong ? 'wrong' : undefined}>{row.right}</td></tr>
          ))}
        </tbody>
      </table>
      {finding.status === 'OPEN' && (canEdit
        ? <Decision finding={finding} onDecided={onDecided} onOutdated={onOutdated} />
        : <p className="muted">Sua conta só consulta. Uma conta de analista pode reconhecer ou descartar esta divergência.</p>)}
      <ol className="events">
        {history.data?.events.filter((e) => e.action !== 'UPDATED').map((event, index) => (
          <li key={index}>{EVENT_NAME[event.action]} em {dateTime(event.occurredAt)}{event.comment && <>: {event.comment}</>}</li>
        ))}
      </ol>
    </div>
  )
}

const isConflict = (error: Error) => error instanceof ApiError && error.status === 409

const EVENT_NAME: Record<FindingEvent['action'], string> = {
  OPENED: 'Aberta pela conferência',
  UPDATED: 'Atualizada pela conferência',
  REOPENED: 'Reaberta pela conferência',
  RESOLVED: 'Resolvida pela conferência',
  ACKNOWLEDGED: 'Reconhecida',
  DISMISSED: 'Descartada',
}

function Decision({ finding, onDecided, onOutdated }: Omit<DetailProps, 'id' | 'onReady'> & { finding: Finding }) {
  const [dismissing, setDismissing] = useState(false)
  const reason = useRef<HTMLTextAreaElement>(null)
  useEffect(() => {
    if (dismissing) reason.current?.focus()
  }, [dismissing])

  const decide = useMutation({
    mutationFn: ({ action, comment }: { action: 'acknowledge' | 'dismiss'; comment?: string }) =>
      post<Finding>(`/findings/${finding.id}/${action}`, { version: finding.version, comment }),
    onSuccess: (_, { action }) =>
      onDecided(finding, action === 'dismiss' ? 'Divergência descartada.' : 'Divergência reconhecida.'),
    onError: (error) => {
      if (isConflict(error)) onOutdated(error.message)
    },
  })
  const busy = decide.isPending || decide.isSuccess

  const dismiss = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const comment = reason.current?.value.trim()
    if (comment) decide.mutate({ action: 'dismiss', comment })
    else reason.current?.focus()
  }

  return (
    <div>
      {decide.error && !isConflict(decide.error) && <p className="error" role="alert">{decide.error.message}</p>}
      {dismissing ? (
        <form className="dismiss" onSubmit={dismiss}>
          <label htmlFor="reason">Justificativa (obrigatória)</label>
          <textarea id="reason" ref={reason} rows={3} maxLength={500} required />
          <div className="actions">
            <button type="submit" className="primary" disabled={busy}>Descartar divergência</button>
            <button type="button" disabled={busy} onClick={() => setDismissing(false)}>Cancelar</button>
          </div>
        </form>
      ) : (
        <div className="actions">
          <button type="button" className="primary" disabled={busy} onClick={() => decide.mutate({ action: 'acknowledge' })}>Reconhecer</button>
          <button type="button" disabled={busy} onClick={() => setDismissing(true)}>Descartar</button>
        </div>
      )}
    </div>
  )
}
