const currency = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' })
const unitPrice = new Intl.NumberFormat('pt-BR', {
  style: 'currency',
  currency: 'BRL',
  maximumFractionDigits: 10,
})
const decimal = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 10 })
const instant = new Intl.DateTimeFormat('pt-BR', {
  timeZone: 'America/Sao_Paulo',
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
})

/** Centavos inteiros: somar reais em ponto flutuante cria diferenças que não existem. */
export const cents = (value: number | string): number => Math.round(Number(value) * 100)
export const fromCents = (value: number): string => currency.format(value / 100)

export const money = (value: number | string): string => currency.format(Number(value))
export const price = (value: number | string): string => unitPrice.format(Number(value))
export const quantity = (value: number | string): string => decimal.format(Number(value))

/** Um dia sem hora. Passar por `Date` mostraria o dia anterior no Brasil. */
export function day(iso: string): string {
  const [year, month, date] = iso.split('-')
  return `${date}/${month}/${year}`
}

export const dateTime = (iso: string): string => instant.format(new Date(iso))

export function taxId(value: string): string {
  return value.length === 14
    ? value.replace(/^(.{2})(.{3})(.{3})(.{4})(.{2})$/, '$1.$2.$3/$4-$5')
    : value
}

/** O número da nota fica nas posições 26 a 34 da chave de acesso. */
export const invoiceNumberOf = (accessKey: string): string => String(Number(accessKey.slice(25, 34)))

export const plural = (count: number, one: string, many: string): string => `${count} ${count === 1 ? one : many}`
