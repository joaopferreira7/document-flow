import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router'
import { get, post } from '../api/client'
import type { DocumentFile, Invoice, Page, Run, Summary } from '../api/types'
import { loadPending, TYPE_NAME } from '../documents'
import { brief, SEVERITY_PLURAL } from '../findings/describe'
import { type Case, loadCases } from '../findings/load'
import { dateTime, fromCents, money, plural } from '../format'
import { useRuns } from '../runs'
import { useCanEdit } from '../session'
import { useTitle } from '../title'

export function Dashboard() {
  useTitle('Painel')
  const summary = useQuery({ queryKey: ['summary'], queryFn: () => get<Summary>('/reports/summary', { status: 'OPEN' }) })
  const documents = useQuery({ queryKey: ['documents', 'count'], queryFn: () => get<Page<unknown>>('/documents', { size: 1 }) })
  const cases = useQuery({ queryKey: ['findings', 'cases'], queryFn: loadCases })
  const pending = useQuery({ queryKey: ['documents', 'pending'], queryFn: loadPending })
  const canEdit = useCanEdit()
  const nothingYet = documents.data?.totalElements === 0 && summary.data?.total === 0
  const error = summary.error ?? documents.error ?? cases.error ?? pending.error

  return (
    <main>
      <div className="head">
        <h1>{nothingYet ? 'Comece pelos documentos' : summary.data ? plural(summary.data.total, 'divergência aberta', 'divergências abertas') : 'Painel'}</h1>
        {!nothingYet && <LastRun />}
      </div>
      {error && <p className="error" role="alert">{error.message}</p>}
      {nothingYet ? <FirstSteps canEdit={canEdit} /> : <>

      <dl className="figures" aria-label="Divergências por gravidade">
        {(summary.data?.bySeverity ?? []).map((s) => (
          <div key={s.severity}><dt>{SEVERITY_PLURAL[s.severity]}</dt>
            <dd className={s.severity === 'CRITICAL' && s.total > 0 ? 'alert' : undefined}>
              {s.total > 0 ? <Link to={`/divergencias?gravidade=${s.severity}`} aria-label={`${s.total} ${SEVERITY_PLURAL[s.severity].toLowerCase()}, ver na lista`}>{s.total}</Link> : s.total}
            </dd>
          </div>
        ))}
        {summary.data && documents.data && (
          <div className="wide"><dt>Documentos recebidos</dt><dd>{documents.data.totalElements}</dd></div>
        )}
      </dl>

      <section>
        <h2>Pedido, nota e pagamento</h2>
        {cases.isPending && <p className="muted" role="status">Carregando…</p>}
        {cases.data?.cases.length === 0 && <p className="muted">Nada em aberto.</p>}
        {!!cases.data?.cases.length && (
          <table className="list" aria-label="Pedido, nota e pagamento">
            <thead>
              <tr>
                <th scope="col" style={{ width: '21%' }}>Pedido</th><th scope="col" style={{ width: '21%' }}>Nota</th>
                <th scope="col" style={{ width: '21%' }}>Pago</th><th scope="col">O que não confere</th>
              </tr>
            </thead>
            <tbody>{cases.data.cases.map((c) => <CaseRow key={c.key} item={c} />)}</tbody>
          </table>
        )}
        {cases.data?.partial && (
          <p className="small">Aqui estão só os casos mais graves. <Link to="/divergencias">Ver todas as divergências</Link></p>
        )}
      </section>

      {!!pending.data?.items.length && (
        <section>
          <h2>Documentos com pendência</h2>
          <table className="list" aria-label="Documentos com pendência">
            <thead>
              <tr><th scope="col" style={{ width: '42%' }}>Arquivo</th><th scope="col" style={{ width: '21%' }}>Tipo</th><th scope="col">Pendência</th></tr>
            </thead>
            <tbody>
              {pending.data.items.map(({ document, note }) => (
                <tr key={document.id}>
                  <th scope="row" data-label="Arquivo"><div><Link to={filteredLike(document)}>{document.originalFilename}</Link></div></th>
                  <td data-label="Tipo"><div>{TYPE_NAME[document.type]}</div></td>
                  <td data-label="Pendência">
                    <div className={document.status === 'PROCESSED' ? undefined : 'alert'}>
                      {document.status === 'REJECTED' ? `Rejeitado: ${note ?? 'sem motivo informado'}`
                        : document.status === 'FAILED' ? `Falhou no processamento${note ? `: ${note}` : ''}` : note}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {pending.data.partial && <p className="small">Há mais documentos com pendência. <Link to="/documentos">Ver todos os documentos</Link></p>}
        </section>
      )}
      </>}
    </main>
  )
}

/** A lista de documentos já filtrada para o que este tem de errado. */
const filteredLike = (document: DocumentFile) =>
  document.status === 'PROCESSED' ? `/documentos?tipo=${document.type}` : `/documentos?situacao=${document.status}`

/** Zero divergências sem nenhum documento não quer dizer que está tudo certo. */
function FirstSteps({ canEdit }: { canEdit: boolean }) {
  return (
    <section className="empty">
      <p>Nada foi conferido ainda. A conferência compara três coisas:</p>
      <ul className="steps">
        <li><b>Pedidos de compra</b>, em CSV</li>
        <li><b>Notas fiscais</b>, no XML da NF-e</li>
        <li><b>Pagamentos</b>, em CSV</li>
      </ul>
      <p className="muted">Ela roda sozinha quando os documentos chegam. Os modelos de CSV estão na tela de documentos.</p>
      <Link className="button" to="/documentos">{canEdit ? 'Enviar documentos' : 'Ver documentos'}</Link>
    </section>
  )
}

function invoiceNames(invoices: Invoice[]): string {
  const cancelled = invoices.filter((i) => i.status === 'CANCELLED').length
  if (invoices.length === 1) return `Nota ${invoices[0]?.number}${cancelled ? ', cancelada' : ''}`
  return `${invoices.length} notas${cancelled ? `, ${plural(cancelled, 'cancelada', 'canceladas')}` : ''}`
}

function CaseRow({ item }: { item: Case }) {
  const { order, invoices, payment, findings } = item
  const titles = [...new Set(findings.map((f) => brief(f).title))]
  const cited = payment?.invoiceNumber
  return (
    <tr>
      <th scope="row" data-label="Pedido">
        <div>{order ? <>{money(order.totalAmount)}<small>{order.orderNumber}</small></> : <span className="muted">Não informado</span>}</div>
      </th>
      <td data-label="Nota">
        <div>
          {invoices.length > 0
            ? <>{fromCents(item.invoiced)}<small>{invoiceNames(invoices)}</small></>
            : <span className="alert">{cited ? `Nota ${cited} não encontrada` : 'Sem nota'}</span>}
        </div>
      </td>
      <td data-label="Pago">
        <div>
          {item.paymentCount === 0 ? 'Nada pago' : (
            <>
              <span className={invoices.length > 0 && item.paid > item.invoiced ? 'wrong' : undefined}>
                {invoices.length > 0 && item.paid > item.invoiced && <><span className="unseen">Acima da nota:</span>{' '}</>}{fromCents(item.paid)}
              </span>
              <small>{payment?.externalReference ?? plural(item.paymentCount, 'pagamento', 'pagamentos')}</small>
            </>
          )}
        </div>
      </td>
      <td data-label="O que não confere">
        <div>
          <Link to={`/divergencias?caso=${item.key}`}>{plural(findings.length, 'divergência', 'divergências')}</Link>
          <small>{titles.map((t, i) => (i ? t.charAt(0).toLowerCase() + t.slice(1) : t)).join(', ')}</small>
        </div>
      </td>
    </tr>
  )
}

/** A última conferência e o botão que pede outra. */
function LastRun() {
  const canEdit = useCanEdit()
  const queryClient = useQueryClient()
  const { running, last } = useRuns()
  const start = useMutation({
    mutationFn: () => post<Run>('/reconciliation-runs'),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['runs'] }),
  })

  const busy = running || start.isPending
  return (
    <div className="actions">
      {start.error && <span className="error" role="alert">{start.error.message}</span>}
      <span className="small" role="status">
        {start.error ? ''
          : busy ? 'Conferindo…'
            : last?.finishedAt ? `${last.status === 'FAILED' ? 'A última conferência falhou' : 'Última conferência'}: ${dateTime(last.finishedAt)}` : ''}
      </span>
      {canEdit && <button type="button" disabled={busy} onClick={() => start.mutate()}>Conferir agora</button>}
    </div>
  )
}
