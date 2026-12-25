import { type InfiniteData, useInfiniteQuery, useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query'
import { type FormEvent, type KeyboardEvent, type RefObject, useEffect, useEffectEvent, useRef, useState } from 'react'
import { useSearchParams } from 'react-router'
import { ApiError, download, get, post } from '../api/client'
import type { Finding, FindingEvent, FindingHistory, FindingStatus, Severity, Summary } from '../api/types'
import { brief, describe, type Related, SEVERITIES, SEVERITY_NAME, SEVERITY_PLURAL } from '../findings/describe'
import { type Batch, type Cursor, loadBatch, loadInvoice, loadRelated } from '../findings/load'
import { dateTime } from '../format'
import { useCanEdit } from '../session'
import { useTitle } from '../title'

const FILTERS: Partial<Record<FindingStatus, string>> = {
  OPEN: 'Abertas', ACKNOWLEDGED: 'Reconhecidas', DISMISSED: 'Descartadas',
}
const STATUS_NAME: Record<FindingStatus, string> = {
  OPEN: 'aberta', ACKNOWLEDGED: 'reconhecida', DISMISSED: 'descartada', RESOLVED: 'resolvida',
}
const FADE = 180

type Decided = 'ACKNOWLEDGED' | 'DISMISSED'
interface Notice {
  text: string
  /** Ausente quando a decisão falhou: não há o que rever. */
  decision?: { id: string; status: Decided }
}

export function Findings() {
  useTitle('Divergências')
  const [params, setParams] = useSearchParams()
  const requested = params.get('situacao')
  const status: FindingStatus = requested === 'ACKNOWLEDGED' || requested === 'DISMISSED' ? requested : 'OPEN'
  const severity = SEVERITIES.find((s) => s === params.get('gravidade')) ?? null
  const queryClient = useQueryClient()
  const [notice, setNotice] = useState<Notice | null>(null)
  const [leaving, setLeaving] = useState<string | null>(null)
  const rows = useRef<HTMLDivElement>(null)
  const detail = useRef<HTMLElement>(null)
  /** O próximo detalhe a ficar pronto deve ser trazido para a tela. */
  const bring = useRef<'none' | 'show' | 'focus'>('none')
  /** Justificativas começadas, por divergência: trocar de item ou cancelar não joga o texto fora. */
  const drafts = useRef(new Map<string, string>())

  const listKey = ['findings', 'list', status, severity]
  const list = useInfiniteQuery({
    queryKey: listKey,
    queryFn: ({ pageParam }) => loadBatch(status, pageParam, undefined, severity ? [severity] : undefined),
    initialPageParam: { severity: 0, page: 0 } as Cursor,
    getNextPageParam: (last) => last.next,
  })
  const findings = list.data?.pages.flatMap((p) => p.findings) ?? []
  const summary = useQuery({ queryKey: ['summary', status], queryFn: () => get<Summary>('/reports/summary', { status }) })

  // sem escolha, abre a primeira e fica nela: uma conferência nova não pode trocar a divergência sob os botões
  const chosen = params.get('id')
  const view = `${status} ${severity}`
  const first = findings[0]?.id
  const [pinned, setPinned] = useState<{ view: string; id: string } | null>(null)
  if (first && pinned?.view !== view) setPinned({ view, id: first })
  const selected = chosen ?? (pinned?.view === view ? pinned.id : first) ?? null

  // o que está na tela agora: a API pode demorar, e a resposta não pode tirar a pessoa do que abriu nesse meio-tempo
  const shown = useRef<string | null>(null)
  useEffect(() => {
    shown.current = `${view} ${selected}`
    return () => { shown.current = null }
  }, [view, selected])
  const isShown = (id: string) => shown.current === `${view} ${id}` && detail.current !== null
    && getComputedStyle(detail.current).display !== 'none'

  // a lista só traz o id da nota; o número vem à parte e fica guardado para o detalhe
  const invoiceIds = [...new Set(findings.map((f) => f.invoiceId).filter((id): id is string => id !== null))]
  const invoices = useQueries({
    queries: invoiceIds.map((id) => ({ queryKey: ['invoice', id], queryFn: () => loadInvoice(id), staleTime: Infinity })),
  })
  const numbers = new Map(invoiceIds.map((id, index) => [id, invoices[index]?.data?.number]))
  const summarize = (finding: Finding) => brief(finding, finding.invoiceId ? numbers.get(finding.invoiceId) : undefined)

  const exportCsv = useMutation({
    mutationFn: () => download('/reports/findings.csv', 'divergencias.csv', { status, severity }),
  })

  const go = (to: { id?: string | null; status?: FindingStatus; severity?: Severity | null }, replace = false) => {
    const next = { id: null, status, severity, ...to }
    setParams({
      ...(next.status === 'OPEN' ? {} : { situacao: next.status }),
      ...(next.severity ? { gravidade: next.severity } : {}),
      ...(next.id ? { id: next.id } : {}),
    }, { replace })
  }

  const pick = (id: string) => {
    setNotice(null)
    bring.current = 'show'
    if (id !== chosen) go({ id })
  }

  const review = ({ id, status: decidedAs }: NonNullable<Notice['decision']>) => {
    setNotice(null)
    bring.current = 'focus'
    go({ id, status: decidedAs, severity: null })
  }

  /**
   * Espera o conteúdo, porque antes dele a página é curta demais para rolar até lá. No celular a lista some e o
   * foco precisa ir junto; no computador ele fica na linha clicada, menos depois de uma decisão, que tira a linha.
   */
  const showDetail = () => {
    const wanted = bring.current
    bring.current = 'none'
    if (wanted === 'none' || !detail.current) return
    if (wanted === 'focus' || rows.current?.offsetParent === null) {
      detail.current.querySelector('h2')?.focus({ preventScroll: true })
    }
    const { top } = detail.current.getBoundingClientRect()
    if (top < 0 || top > window.innerHeight / 2) detail.current.scrollIntoView()
    detail.current.scrollTop = 0
  }

  // ao voltar do detalhe para a lista, retoma da linha que estava aberta
  const lastChosen = useRef<string | null>(null)
  useEffect(() => {
    const previous = lastChosen.current
    lastChosen.current = chosen
    if (chosen || !previous) return
    const active = document.activeElement
    if (active && active !== document.body && !detail.current?.contains(active)) return
    rowButtons().find((row) => row.dataset.id === previous)?.focus()
  }, [chosen])

  const rowButtons = () => [...(rows.current?.querySelectorAll<HTMLButtonElement>('button') ?? [])]
  const walk = (event: KeyboardEvent) => {
    const buttons = rowButtons()
    const at = buttons.indexOf(event.target as HTMLButtonElement)
    const to = { ArrowDown: at + 1, ArrowUp: at - 1, Home: 0, End: buttons.length - 1 }[event.key]
    if (to === undefined) return
    event.preventDefault()
    buttons[to]?.focus()
  }
  /** A lista é uma parada só do Tab; dentro dela, andam as setas. */
  const tabStop = findings.some((f) => f.id === selected) ? selected : first

  /** Só depois que a API confirmou: tira da lista com um esmaecer curto e abre a próxima. */
  const decided = (finding: Finding, as: Decided) => {
    const text = summarize(finding)
    drafts.current.delete(finding.id)
    setLeaving(finding.id)
    setTimeout(() => {
      const index = findings.findIndex((f) => f.id === finding.id)
      const rest = findings.filter((f) => f.id !== finding.id)
      // também nas listas guardadas de outros filtros: a tela mostra a guardada antes de buscar a nova
      queryClient.setQueriesData<InfiniteData<Batch, Cursor>>({ queryKey: ['findings', 'list'] }, (data) => data && {
        ...data,
        pages: data.pages.map((p) => ({ ...p, findings: p.findings.filter((f) => f.id !== finding.id) })),
      })
      const next = rest[Math.max(index, 0)]?.id ?? rest.at(-1)?.id ?? null
      setPinned((pin) => (pin?.id !== finding.id ? pin : next ? { view, id: next } : null))
      if (isShown(finding.id)) {
        bring.current = next ? 'focus' : 'none'
        if (!next) detail.current?.focus()
        go({ id: next }, true)
      }
      setLeaving(null)
      setNotice({
        text: `${as === 'DISMISSED' ? 'Descartada' : 'Reconhecida'}: ${text.title}, ${text.place}.`,
        decision: { id: finding.id, status: as },
      })
      refresh()
    }, FADE)
  }

  /** Com a divergência na tela, o erro aparece junto dos botões; se a pessoa já saiu dela, aparece aqui. */
  const failed = (finding: Finding, message: string) => {
    if (isShown(finding.id)) return
    const { title, place } = summarize(finding)
    setNotice({ text: `Não foi decidida: ${title}, ${place}. ${message}` })
  }

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['summary'] })
    void queryClient.invalidateQueries({ queryKey: ['findings'] })
  }

  const totals = new Map(summary.data?.bySeverity?.map((s) => [s.severity, s.total]))
  const choices: [Severity | null, string, number | undefined][] = [
    [null, 'Todas', summary.data?.total],
    ...SEVERITIES.map((s): [Severity, string, number | undefined] => [s, SEVERITY_PLURAL[s], totals.get(s)]),
  ]
  // no celular a tela mostra a lista ou o detalhe, nunca os dois
  const reading = chosen !== null || findings.length === 0

  return (
    <main className={chosen && list.data ? 'reading' : undefined}>
      <div className="head">
        <h1>Divergências</h1>
        <div className="actions">
          <label className="small" htmlFor="situation">Situação</label>
          <select id="situation" value={status} onChange={(e) => { setNotice(null); go({ status: e.target.value as FindingStatus }) }}>
            {Object.entries(FILTERS).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
          </select>
          <button type="button" disabled={exportCsv.isPending} onClick={() => exportCsv.mutate()}>Exportar CSV</button>
        </div>
      </div>
      <div className="severities" role="group" aria-label="Gravidade">
        {choices.map(([value, name, total]) => (
          <button key={name} type="button" aria-pressed={value === severity}
            onClick={() => { setNotice(null); go({ severity: value }) }}>
            {name}{total !== undefined && <> <b>{total}</b></>}
          </button>
        ))}
      </div>
      {(list.error ?? exportCsv.error) && <p className="error" role="alert">{(list.error ?? exportCsv.error)?.message}</p>}
      {list.isPending && <p className="muted" role="status">Carregando…</p>}
      {list.data && (
        <div className="split">
          {findings.length > 0 && (
            <div ref={rows} className="split-list" role="group" aria-label="Lista de divergências" onKeyDown={walk}>
              {findings.map((finding) => {
                const text = summarize(finding)
                return (
                  <button key={finding.id} type="button" data-id={finding.id} aria-pressed={finding.id === selected}
                    tabIndex={finding.id === tabStop ? 0 : -1}
                    className={finding.id === leaving ? 'leaving' : undefined} onClick={() => pick(finding.id)}>
                    <span><strong>{text.title}</strong><small className={finding.severity === 'CRITICAL' ? 'critical' : undefined}>{SEVERITY_NAME[finding.severity]}</small></span>
                    <span className="small"><span>{text.place}</span><span>{text.difference}</span></span>
                  </button>
                )
              })}
              {list.hasNextPage && (
                <button type="button" className="more" disabled={list.isFetching} onClick={() => list.fetchNextPage()}>
                  {list.isFetchingNextPage ? 'Carregando…' : 'Mostrar mais'}
                </button>
              )}
            </div>
          )}
          <section ref={detail} className={reading ? 'split-detail reading' : 'split-detail'} aria-label="Conferência" tabIndex={-1}>
            {chosen && (
              <button type="button" className="back" onClick={() => { setNotice(null); go({}, true) }}>Voltar à lista</button>
            )}
            <div className="decided">
              <span role="status">{notice?.text}</span>
              {notice?.decision && <button type="button" className="link" onClick={() => notice.decision && review(notice.decision)}>Rever</button>}
            </div>
            {selected
              ? <Detail key={selected} id={selected} status={status} chosen={chosen !== null} drafts={drafts}
                  onReady={showDetail} onDecided={decided} onFailed={failed} onOutdated={refresh} />
              : <p className="muted">{severity ? 'Nenhuma divergência com esta situação e gravidade.' : 'Nenhuma divergência nesta situação.'}</p>}
          </section>
        </div>
      )}
    </main>
  )
}

interface DetailProps {
  id: string
  /** A situação que a lista mostra. */
  status: FindingStatus
  chosen: boolean
  drafts: RefObject<Map<string, string>>
  onReady: () => void
  onDecided: (finding: Finding, as: Decided) => void
  onFailed: (finding: Finding, message: string) => void
  /** Alguém decidiu antes, ou a conferência mudou os valores. */
  onOutdated: () => void
}

function Detail({ id, status, chosen, drafts, onReady, onDecided, onFailed, onOutdated }: DetailProps) {
  const canEdit = useCanEdit()
  const [conflict, setConflict] = useState(false)
  const history = useQuery({ queryKey: ['findings', 'one', id], queryFn: () => get<FindingHistory>(`/findings/${id}`) })
  const finding = history.data?.finding
  const related = useQuery({
    queryKey: ['findings', 'related', id, finding?.version],
    queryFn: () => loadRelated(finding as Finding),
    enabled: finding !== undefined,
    // versão nova da mesma divergência: sem isto a tela voltaria a carregar e levaria junto a justificativa
    placeholderData: (previous) => previous,
  })
  const ready = finding !== undefined && !related.isPending
  const announce = useEffectEvent(onReady)
  useEffect(() => {
    if (ready) announce()
  }, [ready, chosen])

  if (history.error) return <p className="error" role="alert">{history.error.message}</p>
  // espera os dois: mostrar em partes faria a tabela pular
  if (!finding || related.isPending) return <p className="muted" role="status">Carregando…</p>

  const records: Related = related.data ?? {}
  const view = describe(finding, records)
  const supplier = records.invoice?.supplier ?? records.order?.supplier ?? records.payment?.supplier
  return (
    <div className="detail">
      <div>
        <div className="detail-title"><h2 tabIndex={-1}>{view.title}</h2><span className="impact">{view.impact}</span></div>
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
      {conflict && (
        <p className="error" role="alert">A divergência mudou enquanto estava aberta. A tela foi atualizada: confira de novo antes de decidir.</p>
      )}
      {finding.status !== status && <p>Saiu desta lista: agora está {STATUS_NAME[finding.status]}.</p>}
      {finding.status !== 'RESOLVED' && canEdit && (
        <Decision finding={finding} drafts={drafts} onDecided={onDecided} onFailed={onFailed}
          onStart={() => setConflict(false)} onOutdated={() => { setConflict(true); onOutdated() }} />
      )}
      {finding.status === 'OPEN' && !canEdit && (
        <p className="muted">Sua conta só consulta. Uma conta de analista pode reconhecer ou descartar esta divergência.</p>
      )}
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

interface DecisionProps extends Pick<DetailProps, 'drafts' | 'onDecided' | 'onFailed' | 'onOutdated'> {
  finding: Finding
  onStart: () => void
}

/** Uma decisão pode ser trocada pela outra; voltar a aberta, só a conferência faz. */
function Decision({ finding, drafts, onDecided, onFailed, onStart, onOutdated }: DecisionProps) {
  const [asked, setDismissing] = useState(false)
  // outra pessoa pode descartar enquanto a justificativa é escrita
  const dismissing = asked && finding.status !== 'DISMISSED'
  const [missing, setMissing] = useState(false)
  const reason = useRef<HTMLTextAreaElement>(null)
  const box = useRef<HTMLDivElement>(null)
  const open = useRef<HTMLButtonElement>(null)
  const wasDismissing = useRef(false)
  useEffect(() => {
    if (dismissing) reason.current?.focus()
    else if (wasDismissing.current) (open.current ?? box.current?.querySelector('button'))?.focus()
    wasDismissing.current = dismissing
  }, [dismissing])

  const decide = useMutation({
    mutationFn: ({ action, comment }: { action: 'acknowledge' | 'dismiss'; comment?: string }) =>
      post<Finding>(`/findings/${finding.id}/${action}`, { version: finding.version, comment }),
    onMutate: onStart,
    onSuccess: (_, { action }) => onDecided(finding, action === 'dismiss' ? 'DISMISSED' : 'ACKNOWLEDGED'),
    onError: (error) => {
      onFailed(finding, error.message)
      if (isConflict(error)) onOutdated()
    },
  })
  const busy = decide.isPending || decide.isSuccess

  const dismiss = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const comment = reason.current?.value.trim()
    setMissing(!comment)
    if (comment) decide.mutate({ action: 'dismiss', comment })
    else reason.current?.focus()
  }
  const cancel = () => {
    setMissing(false)
    setDismissing(false)
  }

  return (
    <div ref={box} className="decision">
      {decide.error && !isConflict(decide.error) && <p className="error" role="alert">{decide.error.message}</p>}
      {dismissing ? (
        <form className="dismiss" onSubmit={dismiss} onKeyDown={(event) => { if (event.key === 'Escape' && !busy) cancel() }}>
          <label htmlFor="reason">Justificativa (obrigatória)</label>
          <textarea id="reason" ref={reason} rows={3} maxLength={500} required defaultValue={drafts.current.get(finding.id)}
            aria-invalid={missing} aria-describedby={missing ? 'reason-error' : undefined}
            onChange={(event) => { drafts.current.set(finding.id, event.target.value); setMissing(false) }} />
          {missing && <p id="reason-error" className="error" role="alert">Escreva a justificativa para descartar.</p>}
          <div className="actions">
            <button type="submit" className="primary" disabled={busy}>Descartar divergência</button>
            <button type="button" disabled={busy} onClick={cancel}>Cancelar</button>
          </div>
        </form>
      ) : (
        <>
          <div className="actions">
            {finding.status !== 'ACKNOWLEDGED' && (
              <button type="button" className="primary" disabled={busy} onClick={() => decide.mutate({ action: 'acknowledge' })}>Reconhecer</button>
            )}
            {finding.status !== 'DISMISSED' && (
              <button type="button" ref={open} disabled={busy} onClick={() => setDismissing(true)}>Descartar</button>
            )}
          </div>
          <ul className="small">
            {finding.status !== 'ACKNOWLEDGED' && <li>Reconhecer: o problema existe. Fica em Reconhecidas até uma conferência encontrar tudo certo.</li>}
            {finding.status !== 'DISMISSED' && <li>Descartar: não é um problema. Pede uma justificativa.</li>}
          </ul>
        </>
      )}
    </div>
  )
}
