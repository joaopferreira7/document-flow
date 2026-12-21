import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router'
import { get, post } from '../api/client'
import type { Invoice, Page, Run, Summary } from '../api/types'
import { loadPending, TYPE_NAME } from '../documents'
import { brief } from '../findings/describe'
import { type Case, loadCases } from '../findings/load'
import { dateTime, fromCents, money, plural } from '../format'
import { useRuns } from '../runs'
import { useCanEdit } from '../session'
import { useTitle } from '../title'

const SEVERITY_LABEL = { CRITICAL: 'Críticas', HIGH: 'Altas', MEDIUM: 'Médias', LOW: 'Baixas' }

export function Dashboard() {
  useTitle('Painel')
  const summary = useQuery({ queryKey: ['summary'], queryFn: () => get<Summary>('/reports/summary', { status: 'OPEN' }) })
  const documents = useQuery({ queryKey: ['documents', 'count'], queryFn: () => get<Page<unknown>>('/documents', { size: 1 }) })
  const cases = useQuery({ queryKey: ['findings', 'cases'], queryFn: loadCases })
  const pending = useQuery({ queryKey: ['documents', 'pending'], queryFn: loadPending })
  const error = summary.error ?? documents.error ?? cases.error ?? pending.error

  return (
    <main>
      <div className="head">
        <h1>{summary.data ? plural(summary.data.total, 'divergência aberta', 'divergências abertas') : 'Painel'}</h1>
        <LastRun />
      </div>
      {error && <p className="error" role="alert">{error.message}</p>}

      <dl className="figures" aria-label="Divergências por gravidade">
        {(summary.data?.bySeverity ?? []).map((s) => (
          <div key={s.severity}><dt>{SEVERITY_LABEL[s.severity]}</dt><dd>{s.total}</dd></div>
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

      {!!pending.data?.length && (
        <section>
          <h2>Documentos com pendência</h2>
          <table className="list" aria-label="Documentos com pendência">
            <thead>
              <tr><th scope="col" style={{ width: '42%' }}>Arquivo</th><th scope="col" style={{ width: '21%' }}>Tipo</th><th scope="col">Pendência</th></tr>
            </thead>
            <tbody>
              {pending.data.map(({ document, note }) => (
                <tr key={document.id}>
                  <th scope="row" data-label="Arquivo"><div>{document.originalFilename}</div></th>
                  <td data-label="Tipo"><div>{TYPE_NAME[document.type]}</div></td>
                  <td data-label="Pendência">
                    <div className={document.status === 'PROCESSED' ? undefined : 'alert'}>
                      {document.status === 'REJECTED' ? `Rejeitado: ${note ?? 'sem motivo informado'}`
                        : document.status === 'FAILED' ? 'Falhou no processamento' : note}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      )}
    </main>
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
              <span className={invoices.length > 0 && item.paid > item.invoiced ? 'wrong' : undefined}>{fromCents(item.paid)}</span>
              <small>{payment?.externalReference ?? plural(item.paymentCount, 'pagamento', 'pagamentos')}</small>
            </>
          )}
        </div>
      </td>
      <td data-label="O que não confere">
        <div>
          <Link to={`/divergencias?id=${findings[0]?.id}`}>{plural(findings.length, 'divergência', 'divergências')}</Link>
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
      <span className="small" role="status">
        {start.error ? start.error.message
          : busy ? 'Conferindo…'
            : last?.finishedAt ? `${last.status === 'FAILED' ? 'A última conferência falhou' : 'Última conferência'}: ${dateTime(last.finishedAt)}` : ''}
      </span>
      {canEdit && <button type="button" disabled={busy} onClick={() => start.mutate()}>Conferir agora</button>}
    </div>
  )
}
