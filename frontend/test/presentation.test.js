import assert from 'node:assert/strict'
import test from 'node:test'
import { formatMonth, monthBounds, normalizeFilters, shiftMonth, validateFilters } from '../src/filters.ts'
import { barWidth, formatAmount, formatMoney, sumAmounts } from '../src/money.ts'
import { monthBreakdown } from '../src/month.ts'

test('formats and groups exact amounts without losing digits or significant decimals', () => {
  assert.equal(formatMoney('9007199254740993.00010'), '+9.007.199.254.740.993,0001\u00a0€')
  assert.equal(formatMoney('-0.010000000000000000001'), '−0,010000000000000000001\u00a0€')
  assert.equal(formatMoney('-0.0000'), '0,00\u00a0€')
  assert.equal(formatAmount(sumAmounts(['-10.10', '-0.20', '0.000'])), '−10,30\u00a0€')
  assert.equal(barWidth('-0.20', '-10.10'), '1.9802%')
})

test('month proportions use only visible debit totals and the chart handles a single slice', () => {
  const items = [
    { key: 'housing', expenses: '-60.00' },
    { key: 'groceries', expenses: '-30.0', income: '15.00' },
    { key: 'transport', expenses: '-10' },
    { key: 'income', expenses: '0.00', income: '20.00' },
  ]
  const breakdown = monthBreakdown(items, '-100.00', new Set(['housing']))
  assert.equal(formatAmount(breakdown.total, false), '100,00\u00a0€')
  assert.equal(formatAmount(breakdown.visibleAmount, false), '40,00\u00a0€')
  assert.deepEqual(breakdown.rows.map(row => row.share), [null, '75', '25'])
  assert.match(breakdown.background, /0% 75%.*75% 100%/)

  const single = monthBreakdown(items, '-100.00', new Set(['housing', 'groceries']))
  assert.equal(single.background, '#6179a2')
  const hidden = monthBreakdown(items, '-100.00', new Set(['housing', 'groceries', 'transport']))
  assert.equal(hidden.background, '')
  assert.equal(formatAmount(hidden.visibleAmount, false), '0,00\u00a0€')
  assert.deepEqual(monthBreakdown([], '0.00', new Set()).rows, [])
})

test('calendar and own account filters support year zero and inclusive boundaries', () => {
  assert.deepEqual(monthBounds('0000-02'), { from: '0000-02-01', to: '0000-02-29' })
  assert.deepEqual(monthBounds('1900-02'), { from: '1900-02-01', to: '1900-02-28' })
  assert.deepEqual(monthBounds('2000-02'), { from: '2000-02-01', to: '2000-02-29' })
  assert.deepEqual(monthBounds('9999-12'), { from: '9999-12-01', to: '9999-12-31' })
  assert.equal(formatMonth('0000-02'), 'Februar 0000')
  assert.equal(shiftMonth('0001-01', -1), '0000-12')
  assert.equal(shiftMonth('0000-01', -1), null)
  assert.equal(shiftMonth('9999-12', 1), null)

  const filters = normalizeFilters({
    accountIban: 'de00 0000 0000 0000 0000 42',
    from: '0000-02-29', to: '0000-02-28', q: ' Wochenmarkt ', allowTypos: true, uncategorizedOnly: false,
  })
  assert.equal(filters.accountIban, 'DE00000000000000000042')
  assert.equal(filters.q, 'Wochenmarkt')
  assert.match(validateFilters(filters, null).to, /nicht vor/)
  assert.deepEqual(validateFilters(filters, '0000-02'), {})
  assert.match(validateFilters({ ...filters, from: '2026-02-30' }, null).from, /ungültig/)
})
