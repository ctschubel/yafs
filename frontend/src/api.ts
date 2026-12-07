import { equalAmounts, parseDecimal, sumAmounts } from './money.ts'

export interface Booking {
  userId: string
  accountIban: string
  transactionId: string
  bookingDate: string
  amount: string
  currency: 'EUR'
  counterpartyName: string | null
  purpose: string | null
  merchantNormalized: string
  category: string
  isRecurring: boolean
  classificationConfigVersion: string | null
  classificationRuleId: string | null
  storedAt: string
}

export interface BookingPage {
  items: Booking[]
  page: number
  size: number
  totalElements: number
}

export interface Filters {
  accountIban: string
  from: string
  to: string
  q: string
  allowTypos: boolean
  uncategorizedOnly: boolean
}

export interface BookingListOptions {
  flow: 'expenses' | 'all' | 'income'
  sortBy: 'date' | 'counterparty' | 'purpose' | 'category' | 'user' | 'account' | 'amount'
  order: 'asc' | 'desc'
}

export type GroupBy = 'category' | 'counterparty' | 'purpose'

export interface Totals {
  count: number
  income: string
  expenses: string
  net: string
}

export interface Group extends Totals {
  key: string | null
}

export interface GroupPage {
  items: Group[]
  page: number
  size: number
  totalGroups: number
  totals: Totals
}

interface Category {
  id: string
  displayName: string
}

export const pageSize = 50

function reportingQuery(filters: Filters, page: number, size: number) {
  const { accountIban, from, to, q, allowTypos, uncategorizedOnly } = filters
  const params = new URLSearchParams({
    page: String(page),
    size: String(size),
    allowTypos: String(allowTypos),
    uncategorizedOnly: String(uncategorizedOnly),
  })

  for (const [key, value] of Object.entries({ accountIban, from, to, q })) {
    if (value) params.set(key, value)
  }
  return params
}

async function get<T>(path: string, signal: AbortSignal, headers?: HeadersInit): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, { headers, signal })
  } catch {
    throw new Error('Der Dienst ist nicht erreichbar.')
  }
  if (response.status === 400) {
    const problem = await response.json().catch(() => null)
    const reason = typeof problem?.detail === 'string' ? problem.detail.trim() : ''
    throw new Error(reason || 'Der Dienst hat die Anfrage als ungültig abgelehnt.')
  }
  if (response.status === 404) throw new Error('Die angeforderten Daten wurden nicht gefunden.')
  if (!response.ok) throw new Error('Der Dienst konnte die Anfrage nicht beantworten.')

  try {
    return await response.json()
  } catch {
    throw new Error('Der Dienst hat eine ungültige Antwort geliefert.')
  }
}

export function getBookings(filters: Filters, page: number, options: BookingListOptions, signal: AbortSignal) {
  const params = reportingQuery(filters, page, pageSize)
  params.set('flow', options.flow)
  params.set('sortBy', options.sortBy)
  params.set('order', options.order)
  return get<BookingPage>(`/api/v1/reporting/transactions?${params}`, signal)
}

export function getGroups(
  filters: Filters,
  groupBy: GroupBy,
  page: number,
  signal: AbortSignal,
  size = pageSize,
) {
  const params = reportingQuery(filters, page, size)
  params.set('groupBy', groupBy)
  return get<GroupPage>(`/api/v1/reporting/transaction-aggregates?${params}`, signal)
}

function sameTotals(left: Totals, right: Totals) {
  return left.count === right.count && (['income', 'expenses', 'net'] as const).every(field =>
    equalAmounts(parseDecimal(left[field]), parseDecimal(right[field])),
  )
}

async function readMonthGroups(filters: Filters, signal: AbortSignal) {
  const size = 100
  const first = await getGroups(filters, 'category', 0, signal, size)
  if (first.page !== 0 || first.size <= 0) return null

  const items = [...first.items]
  for (let page = 1; page * first.size < first.totalGroups; page++) {
    signal.throwIfAborted()
    const next = await getGroups(filters, 'category', page, signal, size)
    if (next.page !== page || next.size !== first.size || next.totalGroups !== first.totalGroups
      || !sameTotals(first.totals, next.totals)) return null
    items.push(...next.items)
  }
  if (items.length !== first.totalGroups || new Set(items.map(item => item.key)).size !== items.length
    || !equalAmounts(sumAmounts(items.map(item => item.expenses)), parseDecimal(first.totals.expenses))) return null

  return { items, expenses: first.totals.expenses }
}

export async function getMonthGroups(filters: Filters, signal: AbortSignal) {
  for (let attempt = 0; attempt < 2; attempt++) {
    signal.throwIfAborted()
    const result = await readMonthGroups(filters, signal)
    if (result !== null) return result
  }
  throw new Error('Die Monatsausgaben haben sich während des Ladens geändert. Bitte erneut laden.')
}

export async function getBooking(booking: Booking, signal: AbortSignal) {
  const { userId } = booking
  // The list contains the full booking, even if its owner cannot fit a legacy HTTP header.
  if (userId.length > 4096 || userId.trim() !== userId || /[^\x20-\x7e\x80-\xff]/.test(userId)) {
    return booking
  }
  const params = new URLSearchParams({ accountIban: booking.accountIban })
  const path = `/api/v1/transactions/${encodeURIComponent(booking.transactionId)}?${params}`
  return get<Booking>(path, signal, { 'X-User-Id': userId })
}

export async function getCategoryNames(signal: AbortSignal) {
  const categories = await get<Category[]>('/api/v1/admin/classification/categories', signal)
  return new Map(categories.map(category => [category.id, category.displayName]))
}
