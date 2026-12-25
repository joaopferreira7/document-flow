import { useIsMutating, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { type FormEvent, type KeyboardEvent, type ReactNode, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import type { Finding } from '../api/types'
import type { Related } from '../findings/describe'
import {
  type Candidate, type Candidates, link, type LinkKind, linkKindOf, loadCandidates, loadLinked, type Undo, unlink, unlinkKindOf,
} from '../findings/links'
import { expectRun } from '../runs'

export interface LinkingProps {
  finding: Finding
  records: Related
  onStart: () => void
  onLinked: (finding: Finding, text: string, undo?: Undo) => void
  onFailed: (finding: Finding, message: string) => void
}

const OPEN: Record<LinkKind, string> = {
  order: 'Ligar a um pedido', item: 'Ligar a um item do pedido', invoice: 'Ligar a uma nota',
}

/** Corrige o que a conferência ligou errado ou não soube ligar. */
export function Linking(props: LinkingProps) {
  const { finding, records } = props
  const [open, setOpen] = useState(false)
  const opener = useRef<HTMLButtonElement>(null)
  const panel = useRef<HTMLDivElement>(null)
  const wasOpen = useRef(false)
  useEffect(() => {
    if (open) panel.current?.focus()
    else if (wasOpen.current) opener.current?.focus()
    wasOpen.current = open
  }, [open])
  const busy = useIsMutating({ mutationKey: ['links', finding.id] }) > 0
  const kind = linkKindOf(finding)
  const wrong = unlinkKindOf(finding)
  if (!kind && !wrong) return null

  const name = kind ? OPEN[kind] : wrong === 'order' ? `${finding.invoiceId ? 'A' : 'Uma'} nota não é deste pedido` : 'Um pagamento não é desta nota'
  if (!open) {
    const missing = finding.ruleCode === 'ORDER_REFERENCE_NOT_FOUND' ? 'Se o pedido ainda não chegou'
      : records.payment?.invoiceNumber || records.payment?.invoiceAccessKey ? 'Se a nota ainda não chegou' : null
    return (
      <div className="linking">
        {kind && missing && <p className="small">{missing}, <Link to="/documentos">envie o arquivo</Link>. Se já chegou, ligue aqui.</p>}
        <button type="button" ref={opener} className={kind ? 'primary' : undefined} onClick={() => setOpen(true)}>{name}</button>
      </div>
    )
  }
  const close = () => setOpen(false)
  /** Ligado: quem recebe o aviso decide para onde vai o foco. */
  const done = () => {
    wasOpen.current = false
    setOpen(false)
  }
  return (
    <div ref={panel} className="linking" role="group" aria-label={name} tabIndex={-1}
      onKeyDown={(event: KeyboardEvent) => { if (event.key === 'Escape' && !busy) close() }}>
      <h3>{name}</h3>
      {kind ? <Choose {...props} kind={kind} onClose={close} onDone={done} /> : <Disconnect {...props} onClose={close} onDone={done} />}
    </div>
  )
}

interface PanelProps extends LinkingProps {
  onClose: () => void
  onDone: () => void
}

/** Só volta a liberar os botões quando a conferência pedida já aparece: até lá, nada na tela mudou. */
function useChange({ finding, onStart, onLinked, onFailed, onDone }: PanelProps, change: (chosen: Candidate) => Promise<{ text: string; undo?: Undo }>) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationKey: ['links', finding.id],
    mutationFn: change,
    onMutate: onStart,
    onSuccess: async ({ text, undo }) => {
      void queryClient.invalidateQueries({ queryKey: ['links'] })
      expectRun()
      await queryClient.invalidateQueries({ queryKey: ['runs'] })
      onDone()
      onLinked(finding, text, undo)
    },
    onError: (error) => onFailed(finding, error.message),
  })
}

function Choose({ kind, ...props }: PanelProps & { kind: LinkKind }) {
  const { finding, records } = props
  const [number, setNumber] = useState('')
  const [invalid, setInvalid] = useState(false)
  const supplierId = (records.invoice ?? records.payment)?.supplier.id
  // sem saber o fornecedor, viriam os de todos com o título de "mesmo fornecedor"
  const canSearch = kind === 'item' || number !== '' || supplierId !== undefined
  const candidates = useQuery({
    queryKey: ['links', 'candidates', kind, finding.id, supplierId, number],
    queryFn: () => loadCandidates(kind, finding, supplierId, number),
    enabled: canSearch,
  })
  const change = useChange(props, async (chosen) => {
    const undo = await link(kind, finding, records.invoice, chosen.id)
    const subject = kind === 'invoice' ? `Pagamento ${records.payment?.externalReference ?? ''}`.trim()
      : kind === 'item' ? `Item ${finding.details.invoiceLine} da nota ${records.invoice?.number ?? ''}`.trim()
        : `Nota ${records.invoice?.number ?? ''}`.trim()
    const target = kind === 'item' ? `ao item ${chosen.name}` : `${kind === 'order' ? 'ao pedido' : 'à nota'} ${chosen.name.replace(/^\S+ /, '')}`
    return { text: `${subject} ${kind === 'order' ? 'ligada' : 'ligado'} ${target}.`, undo }
  })

  const search = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const typed = String(new FormData(event.currentTarget).get('number')).trim()
    const bad = kind === 'invoice' && !/^\d{0,9}$/.test(typed)
    setInvalid(bad)
    if (!bad) setNumber(typed)
  }
  const empty = number ? `Nenhum${kind === 'invoice' ? 'a nota' : ' pedido'} com o número ${number}.`
    : kind === 'item' ? 'A nota não está ligada a nenhum pedido. Procure pelo número.'
      : `Nenhum${kind === 'invoice' ? 'a nota' : ' pedido'} deste fornecedor. Procure pelo número.`
  return (
    <>
      <form className="search" onSubmit={search}>
        <label htmlFor="link-number">Número completo {kind === 'invoice' ? 'da nota' : 'do pedido'}, de qualquer fornecedor</label>
        <div className="actions">
          <input id="link-number" name="number" inputMode={kind === 'invoice' ? 'numeric' : undefined} maxLength={60} autoComplete="off"
            aria-invalid={invalid} aria-describedby={invalid ? 'link-error' : undefined} onChange={() => setInvalid(false)} />
          <button type="submit">Procurar</button>
        </div>
        {invalid && <p id="link-error" className="error" role="alert">O número da nota só tem algarismos.</p>}
      </form>
      {!canSearch ? <p className="small">Procure pelo número.</p> : <Options candidates={candidates} change={change} action="Ligar" empty={empty}
        title={number ? `Com o número ${number}` : kind === 'item' ? 'Itens dos pedidos desta nota' : `Do mesmo fornecedor`}
        records={kind === 'invoice' ? 'notas' : 'pedidos'} more={number ? '' : ' Procure pelo número.'} />}
      <p className="small">Ligar pode abrir outras divergências: a conferência passa a ter com o que comparar.</p>
      <div><button type="button" disabled={change.isPending} onClick={props.onClose}>Cancelar</button></div>
    </>
  )
}

function Disconnect(props: PanelProps) {
  const { finding } = props
  const kind = unlinkKindOf(finding) ?? 'order'
  const linked = useQuery({ queryKey: ['links', 'linked', kind, finding.id], queryFn: () => loadLinked(kind, finding) })
  const change = useChange(props, async (chosen) => {
    await unlink(chosen.id)
    return { text: `${chosen.name} ${kind === 'order' ? 'desligada do pedido' : 'desligado da nota'}.` }
  })
  return (
    <>
      <p className="small">
        {kind === 'order'
          ? 'Desligar tira também os itens da nota deste pedido. Se ela não tiver outro, volta à lista como “Nota sem pedido” ou “Pedido não encontrado”, onde pode ser ligada ao certo.'
          : 'Se o pagamento não ficar ligado a outra nota, aparece como “Pagamento sem nota”, onde pode ser ligado à certa.'}
      </p>
      <Options candidates={linked} change={change} action="Desligar" title={kind === 'order' ? 'Notas deste pedido' : 'Pagamentos desta nota'}
        empty="Nada está ligado agora." records={kind === 'order' ? 'notas' : 'pagamentos'} more="" />
      <div><button type="button" disabled={change.isPending} onClick={props.onClose}>Cancelar</button></div>
    </>
  )
}

interface OptionsProps {
  candidates: { data?: Candidates; error: Error | null }
  change: { mutate: (chosen: Candidate) => void; isPending: boolean; error: Error | null }
  action: string
  title: ReactNode
  empty: string
  /** O que a contagem conta, no plural. */
  records: string
  more: string
}

function Options({ candidates: { data, error }, change, action, title, empty, records, more }: OptionsProps) {
  return (
    <>
      {(error ?? change.error) && <p className="error" role="alert">{(change.error ?? error)?.message}</p>}
      <p className="small" role="status">
        {!data ? !error && 'Carregando…' : data.found.length === 0 ? empty
          : <>{title}{data.total > data.read && `: só ${data.read} de ${data.total} ${records} aparecem aqui.${more}`}</>}
      </p>
      {data && data.found.length > 0 && (
        <ul className="options">
          {data.found.map((candidate) => (
            <li key={candidate.id}>
              <span><strong>{candidate.name}</strong><small>{candidate.about}</small></span>
              <button type="button" disabled={change.isPending} aria-label={`${action}: ${candidate.name}`} onClick={() => change.mutate(candidate)}>{action}</button>
            </li>
          ))}
        </ul>
      )}
    </>
  )
}
