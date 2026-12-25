import type { Finding, Invoice, Order, Payment, Severity } from '../api/types'
import { cents, day, fromCents, invoiceNumberOf, money, plural, price, quantity, taxId } from '../format'

/** O que a lista mostra: só depende da divergência e do número da nota. */
export interface Brief {
  title: string
  place: string
  difference: string
}

export interface Row {
  label: string
  left: string
  right: string
  wrong: boolean
}

export interface Description {
  title: string
  impact: string
  sentence: string
  left: string
  right: string
  rows: Row[]
}

/** Os registros que a divergência cita por id. Todos podem faltar: ainda carregando, ou já apagados. */
export interface Related {
  invoice?: Invoice
  order?: Order
  payment?: Payment
  document?: { originalFilename: string }
  /** Os arquivos de onde vieram os valores comparados. */
  files?: { documentId: string; name: string }[]
  /** Por item do pedido, o que as notas já cobraram, em centavos. */
  billed?: Record<string, number>
}

interface Context extends Related {
  finding: Finding
  expected: string
  actual: string
  details: Record<string, string>
  invoiceName: string
  orderName: string
}

interface Rule {
  title: (c: Context) => string
  place: (c: Context) => string
  difference: (c: Context) => string
  impact?: (c: Context) => string
  sentence: (c: Context) => string
  left: (c: Context) => string
  right: (c: Context) => string
  rows: (c: Context) => Row[]
}

export const SEVERITIES: Severity[] = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW']
export const SEVERITY_PLURAL: Record<Severity, string> = { CRITICAL: 'Críticas', HIGH: 'Altas', MEDIUM: 'Médias', LOW: 'Baixas' }
export const SEVERITY_NAME: Record<Severity, string> = { CRITICAL: 'Crítica', HIGH: 'Alta', MEDIUM: 'Média', LOW: 'Baixa' }

const NONE = '—'
const same = (label: string, left?: string | null, right?: string | null): Row =>
  ({ label, left: left || NONE, right: right || NONE, wrong: false })
const wrong = (label: string, left: string, right: string): Row =>
  ({ label, left: left || NONE, right: right || NONE, wrong: true })
const present = (rows: (Row | false | null | undefined)[]): Row[] => rows.filter((row): row is Row => Boolean(row))

const excess = (c: Context) => fromCents(cents(c.actual) - cents(c.expected))
const invoiceItem = (c: Context) => c.invoice?.items.find((i) => String(i.lineNumber) === c.details.invoiceLine)
const orderItem = (c: Context) => c.order?.items.find((i) => String(i.lineNumber) === c.details.orderLine)
const itemPlace = (c: Context) =>
  c.details.invoiceLine ? `${c.invoiceName}, item ${c.details.invoiceLine}` : c.invoiceName

function productRows(c: Context): (Row | false)[] {
  const ordered = orderItem(c)
  const invoiced = invoiceItem(c)
  return ordered || invoiced
    ? [same('Produto', ordered?.description, invoiced?.description), same('Código', ordered?.itemCode, invoiced?.supplierCode)]
    : []
}

function perUnit(c: Context): string {
  const difference = Number(c.actual) - Number(c.expected)
  // a subtração em ponto flutuante deixa restos como 0,04999999999
  return `${price(Math.abs(difference).toFixed(6))} ${difference > 0 ? 'a mais' : 'a menos'} por unidade`
}

/** O que a nota cobrou pelo item e o que cobraria pelo preço do pedido, na mesma quantidade. */
function itemTotals(c: Context): { ordered: number; invoiced: number } | null {
  const item = invoiceItem(c)
  return item
    ? { ordered: cents(item.quantity * Number(c.expected)), invoiced: cents(item.totalAmount) - cents(item.discountAmount) }
    : null
}

function references(c: Context): string[] {
  return (c.details.references ?? '').split(',').filter(Boolean)
}

type Amount = 'over' | 'under' | 'allocated'
function amountCase(c: Context): Amount {
  if (c.finding.paymentId) return 'allocated'
  return cents(c.actual) < cents(c.expected) ? 'under' : 'over'
}

const CATALOG: Record<string, Rule> = {
  SUPPLIER_TAX_ID_MISMATCH: {
    title: () => 'Fornecedor diferente do pedido',
    place: (c) => c.invoiceName,
    difference: (c) => (c.finding.severity === 'LOW' ? 'Outra filial' : 'CNPJ diferente'),
    sentence: (c) =>
      c.finding.severity === 'LOW'
        ? 'Quem emitiu a nota foi outra filial do fornecedor do pedido.'
        : 'Quem emitiu a nota não é o fornecedor do pedido.',
    left: (c) => c.orderName,
    right: (c) => c.invoiceName,
    rows: (c) => present([
      (c.order || c.invoice) && same('Fornecedor', c.order?.supplier.legalName, c.invoice?.supplier.legalName),
      wrong('CNPJ', taxId(c.expected), taxId(c.actual)),
    ]),
  },
  COMPANY_MISMATCH: {
    title: () => 'Nota para outra empresa',
    place: (c) => c.invoiceName,
    difference: () => 'CNPJ diferente',
    sentence: () => 'A nota foi emitida para uma empresa diferente da que fez o pedido.',
    left: (c) => c.orderName,
    right: (c) => c.invoiceName,
    rows: (c) => [wrong('CNPJ de quem compra', taxId(c.expected), taxId(c.actual))],
  },
  INVOICE_DUPLICATE_SUBMISSION: {
    title: () => 'Nota enviada de novo',
    place: (c) => c.invoiceName,
    difference: (c) => (c.details.contentDiffers === 'true' ? 'Conteúdo diferente' : 'Mesmo conteúdo'),
    sentence: (c) =>
      c.details.contentDiffers === 'true'
        ? 'A mesma nota chegou em outro arquivo, com conteúdo diferente.'
        : 'A mesma nota chegou em outro arquivo, com o mesmo conteúdo.',
    left: () => 'Primeiro envio',
    right: () => 'Novo envio',
    rows: (c) => present([
      c.document && same('Arquivo', null, c.document.originalFilename),
      { ...same('Total', money(c.expected), money(c.actual)), wrong: cents(c.expected) !== cents(c.actual) },
    ]),
  },
  INVOICE_NUMBER_REUSED: {
    title: () => 'Número de nota repetido',
    place: (c) => c.invoiceName,
    difference: (c) => plural(Number(c.actual), 'nota', 'notas'),
    sentence: () => 'O fornecedor emitiu notas diferentes com o mesmo número e a mesma série.',
    left: () => 'Esperado',
    right: () => 'Encontrado',
    rows: (c) => present([
      c.details.number !== undefined && same('Número', c.details.number, c.details.number),
      c.details.series !== undefined && same('Série', c.details.series, c.details.series),
      wrong('Notas', quantity(c.expected), quantity(c.actual)),
    ]),
  },
  PAYMENT_DUPLICATE: {
    title: () => 'Pagamento em duplicidade',
    place: (c) => (c.finding.invoiceId ? c.invoiceName : (references(c)[0] ?? 'Pagamentos')),
    difference: (c) => (c.details.amount ? `${c.actual} de ${money(c.details.amount)}` : plural(Number(c.actual), 'pagamento', 'pagamentos')),
    impact: (c) =>
      c.details.amount ? `${fromCents(cents(c.details.amount) * (Number(c.actual) - 1))} repetidos` : 'Valor repetido',
    sentence: (c) =>
      `${c.details.amount ? `${c.actual} pagamentos de ${money(c.details.amount)}` : 'Pagamentos iguais'} no mesmo dia ${
        c.finding.invoiceId || c.invoice ? 'para a mesma nota' : 'para o mesmo fornecedor'}.`,
    left: (c) => references(c)[0] ?? 'Primeiro',
    right: (c) => references(c).slice(1).join(', ') || 'Repetido',
    rows: (c) => present([
      c.invoice && same('Nota', String(c.invoice.number), String(c.invoice.number)),
      c.details.paymentDate !== undefined && wrong('Data', day(c.details.paymentDate), day(c.details.paymentDate)),
      c.details.amount !== undefined
        ? wrong('Valor', money(c.details.amount), money(c.details.amount))
        : wrong('Pagamentos', c.expected, c.actual),
    ]),
  },
  UNIT_PRICE_MISMATCH: {
    title: (c) => (Number(c.actual) < Number(c.expected) ? 'Preço abaixo do pedido' : 'Preço acima do pedido'),
    place: itemPlace,
    difference: perUnit,
    impact: (c) => {
      const totals = itemTotals(c)
      if (!totals || totals.ordered === totals.invoiced) return perUnit(c)
      const difference = totals.invoiced - totals.ordered
      return `${fromCents(Math.abs(difference))} ${difference > 0 ? 'a mais' : 'a menos'}`
    },
    sentence: (c) => `A nota cobra ${price(c.actual)} por unidade; o pedido combinou ${price(c.expected)}.`,
    left: (c) => c.orderName,
    right: (c) => c.invoiceName,
    rows: (c) => {
      const item = invoiceItem(c)
      const ordered = orderItem(c)
      const totals = itemTotals(c)
      return present([
        ...productRows(c),
        item && ordered && same('Quantidade', `${quantity(ordered.quantity)} ${ordered.unit}`, `${quantity(item.quantity)} ${item.unit}`),
        wrong('Preço unitário', price(c.expected), price(c.actual)),
        item && totals && wrong(`Total de ${quantity(item.quantity)} ${item.unit}`, fromCents(totals.ordered), fromCents(totals.invoiced)),
      ])
    },
  },
  ORDER_TOTAL_EXCEEDED: {
    title: () => 'Notas acima do pedido',
    place: (c) => c.details.orderNumber ?? 'Pedido',
    difference: (c) => `${excess(c)} a mais`,
    sentence: (c) => `Os produtos das notas somam ${excess(c)} acima do total do pedido. Frete e impostos não entram nesta conta.`,
    left: (c) => c.orderName,
    right: () => 'Notas do pedido',
    rows: (c) => {
      const billed = c.billed
      const items = billed && c.order ? c.order.items : []
      return [
        ...items.map((item): Row => {
          const charged = billed?.[item.id] ?? 0
          return {
            label: item.description,
            left: money(item.totalAmount),
            right: charged ? fromCents(charged) : NONE,
            wrong: charged > cents(item.totalAmount),
          }
        }),
        wrong('Total dos produtos', money(c.expected), money(c.actual)),
      ]
    },
  },
  PAYMENT_AMOUNT_MISMATCH: {
    title: (c) => ({
      over: 'Pagamentos acima da nota', under: 'Pagamento incompleto', allocated: 'Pagamento usado além do valor',
    })[amountCase(c)],
    place: (c) => (c.finding.paymentId ? (c.details.reference ?? 'Pagamento') : c.invoiceName),
    difference: (c) =>
      amountCase(c) === 'under' ? `Faltam ${fromCents(cents(c.expected) - cents(c.actual))}` : `${excess(c)} a mais`,
    sentence: (c) => ({
      over: `Foram pagos ${excess(c)} a mais que o valor da nota.`,
      under: `A parcela ${c.details.dueDate ? `venceu em ${day(c.details.dueDate)}` : 'venceu'} e foi paga só em parte.`,
      allocated: 'As notas ligadas a este pagamento somam mais que o valor pago.',
    })[amountCase(c)],
    left: (c) => ({ over: c.invoiceName, under: 'Parcela', allocated: 'Pagamento' })[amountCase(c)],
    right: (c) => ({ over: 'Pagamentos', under: 'Pago', allocated: 'Ligado a notas' })[amountCase(c)],
    rows: (c) => present([
      amountCase(c) === 'under' && c.details.dueDate !== undefined && same('Vencimento', day(c.details.dueDate), null),
      amountCase(c) === 'over' && c.invoice && c.invoice.installments.length > 0
        && same('Parcelas', plural(c.invoice.installments.length, 'parcela', 'parcelas'), null),
      wrong('Total', money(c.expected), money(c.actual)),
    ]),
  },
  QUANTITY_EXCEEDED: {
    title: () => 'Quantidade acima do pedido',
    place: (c) => [c.details.orderNumber ?? 'Pedido', c.details.orderLine && `item ${c.details.orderLine}`].filter(Boolean).join(', '),
    difference: (c) => `${quantity((Number(c.actual) - Number(c.expected)).toFixed(4))} a mais`,
    sentence: (c) => `As notas somam ${quantity(c.actual)} ${orderItem(c)?.unit ?? 'no item'}; o pedido tem ${quantity(c.expected)}.`,
    left: (c) => c.orderName,
    right: () => 'Notas do pedido',
    rows: (c) => {
      const item = orderItem(c)
      return present([
        item && same('Produto', item.description, item.description),
        wrong(item ? `Quantidade (${item.unit})` : 'Quantidade', quantity(c.expected), quantity(c.actual)),
      ])
    },
  },
  ITEM_NOT_IN_ORDER: {
    title: () => 'Item fora do pedido',
    place: itemPlace,
    difference: () => 'Sem item no pedido',
    impact: (c) => {
      const item = invoiceItem(c)
      return item ? `${money(item.totalAmount)} fora do pedido` : 'Sem item no pedido'
    },
    sentence: () => 'Este item da nota não corresponde a nenhum item do pedido.',
    left: () => 'Pedido',
    right: (c) => c.invoiceName,
    rows: (c) => {
      const item = invoiceItem(c)
      return item
        ? [
            wrong('Produto', 'Nenhum', item.description),
            same('Código', null, item.supplierCode),
            same('Quantidade', null, `${quantity(item.quantity)} ${item.unit}`),
            same('Total', null, money(item.totalAmount)),
          ]
        : [wrong('Item', 'No pedido', 'Não encontrado')]
    },
  },
  UNIT_MISMATCH: {
    title: () => 'Unidade diferente do pedido',
    place: itemPlace,
    difference: (c) => `${c.expected} e ${c.actual}`,
    sentence: (c) => `O pedido usa ${c.expected} e a nota usa ${c.actual}. Por isso a quantidade não foi comparada.`,
    left: (c) => c.orderName,
    right: (c) => c.invoiceName,
    rows: (c) => present([...productRows(c), wrong('Unidade', c.expected, c.actual)]),
  },
  ORDER_REFERENCE_NOT_FOUND: {
    title: () => 'Pedido não encontrado',
    place: (c) => c.invoiceName,
    difference: (c) => c.actual,
    impact: () => 'Falta o pedido',
    sentence: (c) => `A nota cita o pedido ${c.actual}, que não está no sistema.`,
    left: () => 'Esperado',
    right: (c) => c.invoiceName,
    rows: (c) => present([
      wrong('Pedido', 'Pedido recebido', `${c.actual}, não encontrado`),
      c.invoice && same('Total da nota', null, money(c.invoice.totalAmount)),
    ]),
  },
  INVOICE_WITHOUT_ORDER: {
    title: () => 'Nota sem pedido',
    place: (c) => c.invoiceName,
    difference: () => 'Sem pedido',
    sentence: () => 'A nota não informa de qual pedido é e não está ligada a nenhum.',
    left: () => 'Esperado',
    right: (c) => c.invoiceName,
    rows: (c) => present([
      wrong('Pedido', 'Pedido ligado à nota', 'Nenhum'),
      c.invoice && same('Total da nota', null, money(c.invoice.totalAmount)),
    ]),
  },
  ORDER_NOT_INVOICED: {
    title: () => 'Pedido sem nota',
    place: (c) => c.details.orderNumber ?? 'Pedido',
    difference: (c) => (/^\d{4}-/.test(c.expected) ? `Venceu em ${day(c.expected)}` : 'Prazo vencido'),
    impact: () => 'Prazo vencido',
    sentence: () => 'O prazo de entrega venceu e nenhuma nota chegou.',
    left: (c) => c.orderName,
    right: () => 'Nota',
    rows: (c) => present([
      wrong('Entrega', /^\d{4}-/.test(c.expected) ? day(c.expected) : 'Vencida', 'Sem nota'),
      ...(c.order?.items.slice(0, 5).map((i) => same(i.description, `${quantity(i.quantity)} ${i.unit}`, null)) ?? []),
      c.order && c.order.items.length > 5 && same('Outros itens', String(c.order.items.length - 5), null),
      c.order && same('Total', money(c.order.totalAmount), null),
    ]),
  },
  INSTALLMENT_UNPAID: {
    title: () => 'Parcela sem pagamento',
    place: (c) => c.invoiceName,
    difference: (c) => (c.details.dueDate ? `Venceu em ${day(c.details.dueDate)}` : 'Vencida'),
    impact: (c) => `${money(c.expected)} em aberto`,
    sentence: () => 'A parcela venceu e nenhum pagamento foi encontrado.',
    left: () => 'Parcela',
    right: () => 'Pagamento',
    rows: (c) => present([
      c.details.dueDate !== undefined && same('Vencimento', day(c.details.dueDate), null),
      wrong('Valor', money(c.expected), money(c.actual)),
    ]),
  },
  PAYMENT_WITHOUT_INVOICE: {
    title: () => 'Pagamento sem nota',
    place: (c) => c.details.reference ?? 'Pagamento',
    difference: (c) => money(c.actual),
    impact: (c) => `${money(c.actual)} sem nota`,
    sentence: (c) => {
      if (!c.payment) return 'O pagamento não está ligado a nenhuma nota.'
      const cited = citedInvoice(c)
      return cited ? `O pagamento cita a nota ${cited}, que não está no sistema.` : 'O pagamento não informa de qual nota é.'
    },
    left: () => 'Esperado',
    right: (c) => (c.details.reference ? `Pagamento ${c.details.reference}` : 'Pagamento'),
    rows: (c) => {
      const cited = citedInvoice(c)
      return present([
        wrong('Nota', 'Nota recebida', cited ? `${cited}, não encontrada` : 'Nenhuma'),
        c.details.paymentDate !== undefined && same('Data', null, day(c.details.paymentDate)),
        same('Valor', null, money(c.actual)),
      ])
    },
  },
  CANCELLED_INVOICE_PAID: {
    title: () => 'Nota cancelada e paga',
    place: (c) => c.invoiceName,
    difference: (c) => money(c.actual),
    impact: (c) => `${money(c.actual)} pagos`,
    sentence: () => 'A nota foi cancelada, mas há pagamento ligado a ela.',
    left: () => 'Nota cancelada',
    right: () => 'Pagamentos',
    rows: (c) => [wrong('Valor', money(c.expected), money(c.actual))],
  },
  DANFE_WITHOUT_XML: {
    title: () => 'DANFE sem o XML',
    place: (c) => (c.details.accessKey ? `Nota ${invoiceNumberOf(c.details.accessKey)}` : 'DANFE'),
    difference: () => 'Falta o XML',
    sentence: () => 'Só o PDF da nota chegou. Sem o XML, ela não pode ser conferida.',
    left: () => 'Esperado',
    right: () => 'Recebido',
    rows: (c) => present([
      wrong('Arquivo', 'XML da nota', c.document?.originalFilename ?? 'Só o DANFE'),
      c.details.accessKey !== undefined && same('Nota', null, invoiceNumberOf(c.details.accessKey)),
    ]),
  },
}

/** Uma regra criada na API depois desta tela: mostra os valores como vieram. */
const UNKNOWN: Rule = {
  title: () => 'Divergência',
  place: (c) => c.details.orderNumber ?? c.details.reference ?? c.invoiceName,
  difference: () => 'Valores diferentes',
  sentence: () => 'O valor encontrado é diferente do esperado.',
  left: () => 'Esperado',
  right: () => 'Encontrado',
  rows: (c) => [wrong('Valor', c.expected, c.actual)],
}

export const RULES = Object.keys(CATALOG)

function citedInvoice(c: Context): string | null {
  if (c.payment?.invoiceNumber) return String(c.payment.invoiceNumber)
  return c.payment?.invoiceAccessKey ? invoiceNumberOf(c.payment.invoiceAccessKey) : null
}

function contextOf(finding: Finding, related: Related, invoiceNumber?: number): Context {
  const number = related.invoice?.number ?? invoiceNumber
  const orderNumber = related.order?.orderNumber ?? finding.details.orderNumber
  return {
    ...related,
    finding,
    expected: finding.expectedValue,
    actual: finding.actualValue,
    details: finding.details,
    invoiceName: number === undefined ? 'Nota' : `Nota ${number}`,
    orderName: orderNumber ? `Pedido ${orderNumber}` : 'Pedido',
  }
}

export function brief(finding: Finding, invoiceNumber?: number): Brief {
  const rule = CATALOG[finding.ruleCode] ?? UNKNOWN
  const context = contextOf(finding, {}, invoiceNumber)
  return { title: rule.title(context), place: rule.place(context), difference: rule.difference(context) }
}

export function describe(finding: Finding, related: Related): Description {
  const rule = CATALOG[finding.ruleCode] ?? UNKNOWN
  const context = contextOf(finding, related)
  return {
    title: rule.title(context),
    impact: (rule.impact ?? rule.difference)(context),
    sentence: rule.sentence(context),
    left: rule.left(context),
    right: rule.right(context),
    rows: rule.rows(context),
  }
}
