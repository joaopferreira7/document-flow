import { type InfiniteData, useInfiniteQuery, useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query'
import { type FormEvent, type KeyboardEvent, type RefObject, useEffect, useEffectEvent, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { ApiError, download, get, post } from '../api/client'
import type {
  Finding, FindingEvent, FindingHistory, FindingStatus, Invoice, Page, Severity, Summary, Supplier,
} from '../api/types'
import { brief, describe, type Related, SEVERITIES, SEVERITY_NAME, SEVERITY_PLURAL } from '../findings/describe'
import {
  type Batch, type Cursor, isCaseKey, loadBatch, loadCaseFindings, loadCaseName, loadMembers, loadRelated, sourceOf,
} from '../findings/load'
import { linkKindOf, type Undo, undoLink } from '../findings/links'
import { downloadDocument } from '../documents'
import { dateTime } from '../format'
import { expectRun, useRuns } from '../runs'
import { useCanEdit } from '../session'
import { useTitle } from '../title'
import { Linking, type LinkingProps } from './Linking'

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
  /** Um vínculo mudou: o resultado só vem com a próxima conferência. */
  relinked?: boolean
  /** Quando terminou a última conferência de antes da mudança: essa não vale. */
  since?: string | null
  undo?: Undo
}

export function Findings() {
  useTitle('Divergências')
  const [params, setParams] = useSearchParams()
  const requested = params.get('situacao')
  const status: FindingStatus = requested === 'ACKNOWLEDGED' || requested === 'DISMISSED' ? requested : 'OPEN'
  /** O caso que o painel abriu: um pedido, uma nota ou um pagamento. */
  const asked = params.get('caso')
  const only = isCaseKey(asked) ? asked : null
  const severity = only ? null : SEVERITIES.find((s) => s === params.get('gravidade')) ?? null
  const queryClient = useQueryClient()
  const [notice, setNotice] = useState<Notice | null>(null)
  const [announced, setAnnounced] = useState<{ id: string | null; text: string } | null>(null)
  const heading = useRef<HTMLHeadingElement>(null)
  const [leaving, setLeaving] = useState<string | null>(null)
  const rows = useRef<HTMLDivElement>(null)
  const detail = useRef<HTMLElement>(null)
  /** O próximo detalhe a ficar pronto deve ser trazido para a tela. */
  const bring = useRef<'none' | 'show' | 'focus'>('none')
  /** Justificativas começadas, por divergência: trocar de item ou cancelar não joga o texto fora. */
  const drafts = useRef(new Map<string, string>())

  const list = useInfiniteQuery({
    queryKey: ['findings', 'list', status, severity, only],
    queryFn: ({ pageParam }) => (only ? loadCaseFindings(only, status)
      : loadBatch(status, pageParam, undefined, severity ? [severity] : undefined)),
    initialPageParam: { severity: 0, page: 0 } as Cursor,
    getNextPageParam: (last) => last.next,
  })
  const loaded = list.data?.pages.flatMap((p) => p.findings) ?? []
  const summary = useQuery({ queryKey: ['summary', status], queryFn: () => get<Summary>('/reports/summary', { status }) })
  const caseName = useQuery({ queryKey: ['case', only], queryFn: () => loadCaseName(only as string), enabled: only !== null, staleTime: Infinity })

  // sem escolha, abre a primeira e fica nela: uma conferência nova não pode trocar a divergência sob os botões
  const chosen = params.get('id')
  const view = `${status} ${severity} ${only}`
  // um link direto pode abrir uma que ainda não foi carregada na lista: ela entra no lugar da sua gravidade,
  // e continua ali depois que a pessoa abre outra
  const isLoaded = (id: string) => loaded.some((f) => f.id === id)
  const [kept, setKept] = useState<{ view: string; id: string } | null>(null)
  if (chosen && list.data && !isLoaded(chosen) && (kept?.id !== chosen || kept.view !== view)) setKept({ view, id: chosen })
  const extra = kept?.view === view && list.data && !isLoaded(kept.id) ? kept.id : null
  const linked = useQuery({
    queryKey: ['findings', 'one', extra],
    queryFn: () => get<FindingHistory>(`/findings/${extra}`),
    enabled: extra !== null,
  }).data?.finding
  const findings = [...loaded]
  if (extra && linked?.status === status && !only && (!severity || linked.severity === severity)) {
    const rank = (f: Finding) => SEVERITIES.indexOf(f.severity)
    const at = findings.findIndex((f) => rank(f) > rank(linked))
    findings.splice(at < 0 ? findings.length : at, 0, linked)
  }
  const first = loaded[0]?.id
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

  // a lista só traz os ids; o número da nota e o fornecedor vêm do registro que a divergência cita
  const paths = [...new Set(findings.map(sourceOf).filter((path) => path !== null))]
  const sources = useQueries({
    queries: paths.map((path) => ({
      queryKey: ['source', path], queryFn: () => get<Partial<Invoice> & { supplier?: Supplier }>(path), staleTime: Infinity,
    })),
  })
  const records = new Map(paths.map((path, index) => [path, sources[index]?.data]))
  const recordOf = (finding: Finding) => records.get(sourceOf(finding) ?? '')
  const summarize = (finding: Finding) => brief(finding, finding.invoiceId ? recordOf(finding)?.number : undefined)

  const exportCsv = useMutation({
    mutationFn: () => download('/reports/findings.csv', 'divergencias.csv', { status, severity }),
  })

  const go = (to: { id?: string | null; status?: FindingStatus; severity?: Severity | null; only?: string | null }, replace = false) => {
    const next = { id: null, status, severity, only, ...to }
    setParams({
      ...(next.status === 'OPEN' ? {} : { situacao: next.status }),
      ...(next.severity ? { gravidade: next.severity } : {}),
      ...(next.only ? { caso: next.only } : {}),
      ...(next.id ? { id: next.id } : {}),
    }, { replace })
  }

  const pick = (id: string) => {
    setNotice(null)
    bring.current = 'show'
    setAnnounced(null)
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
  const showDetail = (summary: string) => {
    const wanted = bring.current
    bring.current = 'none'
    if (wanted === 'none' || !detail.current) return
    if (wanted === 'focus' || rows.current?.offsetParent === null) {
      detail.current.querySelector('h2')?.focus({ preventScroll: true })
    } else {
      // o foco ficou na lista: quem não vê a tela precisa ouvir o que abriu
      setAnnounced({ id: selected, text: summary })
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
  const decided = (finding: Finding, as: Decided, updated: Finding) => {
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
      // sem isto, a cópia guardada ainda aberta voltaria para a lista como link direto
      queryClient.setQueryData<FindingHistory>(['findings', 'one', finding.id], (data) => data && { ...data, finding: updated })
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

  /** A divergência só sai da lista quando a conferência terminar; aqui o foco sai do formulário que fechou. */
  const { running, last } = useRuns()
  const since = useRef<string | null | undefined>(undefined)
  const linkedNow = (finding: Finding, text: string, undo?: Undo) => {
    setNotice({ text, relinked: true, since: since.current, undo })
    if (!isShown(finding.id) || !detail.current) return
    detail.current.querySelector('h2')?.focus({ preventScroll: true })
    // o aviso e o Desfazer ficam no alto do detalhe
    if (detail.current.getBoundingClientRect().top < 0) detail.current.scrollIntoView()
    detail.current.scrollTop = 0
  }
  const undoing = useMutation({
    mutationFn: ({ undo }: { undo: Undo; text: string }) => undoLink(undo),
    onMutate: () => { since.current = last?.finishedAt },
    onSuccess: async () => {
      expectRun()
      void queryClient.invalidateQueries({ queryKey: ['links'] })
      await queryClient.invalidateQueries({ queryKey: ['runs'] })
      // a pessoa pode já estar em outra coisa, até escrevendo uma justificativa
      const active = document.activeElement
      const free = !active || active === document.body || active.closest('.decided')
      setNotice({ text: 'Vínculo desfeito.', relinked: true, since: since.current })
      if (free) detail.current?.focus()
    },
    onError: (error, { undo, text }) => setNotice({ text: `${text} Não foi desfeito: ${error.message}`, undo }),
  })
  const progress = !notice?.relinked ? ''
    : running || !last || last.finishedAt === notice.since ? ' Conferindo de novo…'
      : last.status === 'FAILED' ? ' A conferência falhou: peça outra no painel.' : ' Conferência feita.'

  /** Com a divergência na tela, o erro aparece junto dos botões; se a pessoa já saiu dela, aparece aqui. */
  const failed = (finding: Finding, message: string, what = 'Não foi decidida') => {
    if (isShown(finding.id)) return
    const { title, place } = summarize(finding)
    setNotice({ text: `${what}: ${title}, ${place}. ${message}` })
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
        <h1 ref={heading} tabIndex={-1}>Divergências</h1>
        <div className="actions">
          <label className="small" htmlFor="situation">Situação</label>
          <select id="situation" value={status} onChange={(e) => { setNotice(null); go({ status: e.target.value as FindingStatus }) }}>
            {Object.entries(FILTERS).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
          </select>
          {!only && <button type="button" disabled={exportCsv.isPending} onClick={() => exportCsv.mutate()}>Exportar CSV</button>}
        </div>
      </div>
      {only ? (
        <p className="only">
          Só as divergências {caseName.data ?? 'do caso escolhido'}.
          <button type="button" className="link" onClick={() => { setNotice(null); heading.current?.focus(); go({ only: null }) }}>Mostrar todas</button>
        </p>
      ) : <div className="severities" role="group" aria-label="Gravidade">
        {choices.map(([value, name, total]) => (
          <button key={name} type="button" aria-pressed={value === severity}
            onClick={() => { setNotice(null); go({ severity: value }) }}>
            {name}{total !== undefined && <> <b>{total}</b></>}
          </button>
        ))}
      </div>}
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
                    <span className="small">{recordOf(finding)?.supplier?.legalName}</span>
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
            <p className="unseen" role="status">{announced?.id === selected ? announced?.text : ''}</p>
            <div className="decided">
              <span role="status">{notice && notice.text + progress}</span>
              {notice?.decision && <button type="button" className="link" onClick={() => notice.decision && review(notice.decision)}>Rever</button>}
              {notice?.undo && <button type="button" className="link" disabled={undoing.isPending} onClick={() => notice.undo && undoing.mutate({ undo: notice.undo, text: notice.text })}>Desfazer</button>}
            </div>
            {selected
              ? <Detail key={selected} id={selected} status={status} chosen={chosen !== null} drafts={drafts}
                  onReady={showDetail} onDecided={decided} onFailed={failed} onLinked={linkedNow}
                  onLinkFailed={(finding, message) => failed(finding, message, 'O vínculo não mudou')} onStart={() => { since.current = last?.finishedAt; setNotice(null) }} onOutdated={refresh} />
              : status === 'OPEN' && !severity && !only ? <NothingOpen onLeave={() => heading.current?.focus()} />
                : <p className="muted">{severity ? 'Nenhuma divergência com esta situação e gravidade.' : 'Nenhuma divergência nesta situação.'}</p>}
          </section>
        </div>
      )}
    </main>
  )
}

/** Sem nada aberto há dois casos opostos: tudo foi tratado, ou ainda não chegou nada para conferir. */
function NothingOpen({ onLeave }: { onLeave: () => void }) {
  const canEdit = useCanEdit()
  const documents = useQuery({ queryKey: ['documents', 'count'], queryFn: () => get<Page<unknown>>('/documents', { size: 1 }) })
  const { running, last } = useRuns()
  if (documents.isPending) return <p className="muted" role="status">Carregando…</p>
  if (documents.error) return <p className="error" role="alert">{documents.error.message}</p>
  if (documents.data.totalElements === 0) {
    return (
      <div className="empty">
        <p>Nenhum documento chegou ainda, então não há o que conferir.</p>
        <Link to="/documentos">{canEdit ? 'Enviar documentos' : 'Ver documentos'}</Link>
      </div>
    )
  }
  if (running) return <p className="muted" role="status">Conferindo…</p>
  // sem uma conferência que deu certo, a lista vazia não prova nada
  if (last?.status !== 'SUCCEEDED') {
    return (
      <div className="empty">
        <p>{last?.finishedAt ? `A última conferência falhou: ${dateTime(last.finishedAt)}. Pode haver divergências que ela não encontrou.`
          : 'Os documentos chegaram, mas nenhuma conferência terminou ainda.'}</p>
        <Link to="/">Ir para o painel</Link>
      </div>
    )
  }
  return (
    <div className="empty">
      <h2>Nenhuma divergência aberta</h2>
      {last.finishedAt && <p className="muted">Última conferência: {dateTime(last.finishedAt)}</p>}
      <Link to="?situacao=ACKNOWLEDGED" onClick={onLeave}>Ver as reconhecidas</Link>
    </div>
  )
}

interface DetailProps {
  id: string
  /** A situação que a lista mostra. */
  status: FindingStatus
  chosen: boolean
  drafts: RefObject<Map<string, string>>
  onReady: (summary: string) => void
  onDecided: (finding: Finding, as: Decided, updated: Finding) => void
  onFailed: (finding: Finding, message: string) => void
  onLinked: LinkingProps['onLinked']
  onLinkFailed: LinkingProps['onFailed']
  /** Uma decisão nova começou: o aviso da anterior já não vale. */
  onStart: () => void
  /** Alguém decidiu antes, ou a conferência mudou os valores. */
  onOutdated: () => void
}

function Detail({ id, status, chosen, drafts, onReady, onDecided, onFailed, onLinked, onLinkFailed, onStart, onOutdated }: DetailProps) {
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
  const byPerson = ready && history.data?.events.some((e) => e.actorUserId)
  const members = useQuery({
    queryKey: ['members'], queryFn: loadMembers, enabled: Boolean(byPerson), staleTime: 60_000,
  })
  const nameOf = (userId: string | null) => userId && members.data?.find((m) => m.userId === userId)?.fullName
  const announce = useEffectEvent(() => {
    const { title, sentence } = describe(finding as Finding, related.data ?? {})
    onReady(`${title}. ${sentence}`)
  })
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
      {/* os papéis vão escritos porque no celular as linhas viram grade, e o navegador deixaria de ver uma tabela */}
      <table className="compare" role="table" aria-label="Comparação">
        <thead role="rowgroup">
          <tr role="row">
            <th role="columnheader" scope="col">Campo</th><th role="columnheader" scope="col">{view.left}</th><th role="columnheader" scope="col">{view.right}</th>
          </tr>
        </thead>
        <tbody role="rowgroup">
          {view.rows.map((row, index) => (
            <tr key={index} role="row">
              <th role="rowheader" scope="row">{row.label}</th><td role="cell">{row.left}</td>
              <td role="cell" className={row.wrong ? 'wrong' : undefined}>{row.wrong && <><span className="unseen">Não confere:</span>{' '}</>}{row.right}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <Files files={records.files ?? []} />
      {conflict && (
        <p className="error" role="alert">A divergência mudou enquanto estava aberta. A tela foi atualizada: confira de novo antes de decidir.</p>
      )}
      {finding.status !== status && <p>Saiu desta lista: agora está {STATUS_NAME[finding.status]}.</p>}
      {finding.status !== 'RESOLVED' && canEdit && (
        <Linking finding={finding} records={records} onStart={onStart} onLinked={onLinked} onFailed={onLinkFailed} />
      )}
      {finding.status !== 'RESOLVED' && canEdit && (
        <Decision finding={finding} drafts={drafts} onDecided={onDecided} onFailed={onFailed}
          onStart={() => { setConflict(false); onStart() }} onOutdated={() => { setConflict(true); onOutdated() }} />
      )}
      {finding.status === 'OPEN' && !canEdit && (
        <p className="muted">Sua conta só consulta. Uma conta de analista pode reconhecer ou descartar esta divergência.</p>
      )}
      <ol className="events">
        {history.data?.events.filter((e) => e.action !== 'UPDATED').map((event, index) => (
          <li key={index}>{EVENT_NAME[event.action]}{nameOf(event.actorUserId) && ` por ${nameOf(event.actorUserId)}`} em {dateTime(event.occurredAt)}{event.comment && <>: {event.comment}</>}</li>
        ))}
      </ol>
    </div>
  )
}

function Files({ files }: { files: NonNullable<Related['files']> }) {
  const fetchFile = useMutation({ mutationFn: downloadDocument })
  if (files.length === 0) return null
  return (
    <div>
      <div className="files" role="group" aria-label="Baixar os originais">
        <span className="small">Baixar:</span>
        {files.map(({ documentId, name }) => (
          <button key={documentId} type="button" className="link" disabled={fetchFile.isPending} onClick={() => fetchFile.mutate(documentId)}>{name}</button>
        ))}
      </div>
      {fetchFile.error && <p className="error" role="alert">{fetchFile.error.message}</p>}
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
    onSuccess: (updated, { action }) => onDecided(finding, action === 'dismiss' ? 'DISMISSED' : 'ACKNOWLEDGED', updated),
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
              <button type="button" className={linkKindOf(finding) ? undefined : 'primary'} disabled={busy} onClick={() => decide.mutate({ action: 'acknowledge' })}>Reconhecer</button>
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
