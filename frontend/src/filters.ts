import type { Filters } from './api.ts'

const ibanPattern = /^(?:DE[0-9]{20}|(?!DE)[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30})$/
const monthPattern = /^([0-9]{4})-(0[1-9]|1[0-2])$/
const datePattern = /^[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])$/

export type FilterErrors = Partial<Record<'accountIban' | 'from' | 'to' | 'month', string>>

export function normalizeFilters(filters: Filters): Filters {
  return {
    ...filters,
    accountIban: filters.accountIban.replace(/\s/g, '').toUpperCase(),
    q: filters.q.trim(),
  }
}

export function monthBounds(month: string) {
  const match = monthPattern.exec(month)
  if (!match) return null

  const [, yearText, monthText] = match
  const year = Number(yearText)
  const monthNumber = Number(monthText)
  // Only the Gregorian calendar day is used. Years 0–99 must not be offset by 1900.
  const date = new Date(0)
  date.setUTCFullYear(year, monthNumber, 0)
  return { from: `${month}-01`, to: `${month}-${date.getUTCDate()}` }
}

function validDate(value: string) {
  if (!datePattern.test(value)) return false
  const bounds = monthBounds(value.slice(0, 7))
  return bounds !== null && value <= bounds.to
}

export function validateFilters(filters: Filters, month: string | null): FilterErrors {
  const errors: FilterErrors = {}
  if (filters.accountIban && !ibanPattern.test(filters.accountIban)) {
    errors.accountIban = 'Die IBAN hat ein ungültiges Format.'
  }
  if (month !== null) {
    if (!monthBounds(month)) errors.month = 'Bitte einen gültigen Monat im Format JJJJ-MM wählen.'
    return errors
  }
  if (filters.from && !validDate(filters.from)) errors.from = 'Das Startdatum ist ungültig.'
  if (filters.to && !validDate(filters.to)) errors.to = 'Das Enddatum ist ungültig.'
  if (!errors.from && !errors.to && filters.from && filters.to && filters.from > filters.to) {
    errors.to = '„Bis“ darf nicht vor „Von“ liegen.'
  }
  return errors
}

export function currentMonth(now = new Date()) {
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
}

export function shiftMonth(month: string, offset: -1 | 1) {
  const match = monthPattern.exec(month)
  if (!match) return null
  const index = Number(match[1]) * 12 + Number(match[2]) - 1 + offset
  if (index < 0 || index >= 120_000) return null
  const year = String(Math.floor(index / 12)).padStart(4, '0')
  const nextMonth = String(index % 12 + 1).padStart(2, '0')
  return `${year}-${nextMonth}`
}

export function formatDate(date: string) {
  const [year, month, day] = date.split('-')
  return `${day}.${month}.${year}`
}

const monthFormatter = new Intl.DateTimeFormat('de-DE', { month: 'long', timeZone: 'UTC' })

export function formatMonth(month: string) {
  const name = monthFormatter.format(new Date(`${month}-01T00:00:00Z`))
  return `${name} ${month.slice(0, 4)}`
}
