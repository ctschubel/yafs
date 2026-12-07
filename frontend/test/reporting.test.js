import assert from 'node:assert/strict'
import test from 'node:test'
import { getBooking, getBookings, getMonthGroups } from '../src/api.ts'

const filters = {
  accountIban: 'DE00000000000000000042',
  from: '0000-02-01',
  to: '0000-02-29',
  q: 'Wochenmarkt + West',
  allowTypos: false,
  uncategorizedOnly: true,
}

function category(key, expenses = '-0.001') {
  return { key, count: 1, income: '0.00', expenses, net: expenses }
}

function monthPage(page, items, totalGroups, expenses) {
  return {
    page, size: 100, items, totalGroups,
    totals: { count: totalGroups, income: '0.00', expenses, net: expenses },
  }
}

function expectFilters(url) {
  for (const [field, expected] of Object.entries(filters)) {
    assert.equal(url.searchParams.get(field), String(expected))
  }
}

test('reporting sends every filter and only the detail carries the selected booking owner', async t => {
  const signal = new AbortController().signal
  const booking = {
    accountIban: filters.accountIban,
    transactionId: '4'.repeat(64),
    userId: 'Ben',
  }
  const mock = t.mock.method(globalThis, 'fetch', async (path, options) => {
    const url = new URL(path, 'http://localhost')
    assert.equal(options.signal, signal)
    if (url.pathname === '/api/v1/reporting/transactions') {
      expectFilters(url)
      assert.equal(url.searchParams.get('page'), '2')
      assert.equal(url.searchParams.get('flow'), 'expenses')
      assert.equal(url.searchParams.get('sortBy'), 'amount')
      assert.equal(url.searchParams.get('order'), 'asc')
      assert.equal(options.headers, undefined)
      return Response.json({ items: [booking] })
    }

    assert.equal(url.pathname, `/api/v1/transactions/${booking.transactionId}`)
    assert.equal(url.searchParams.get('accountIban'), booking.accountIban)
    assert.equal(options.headers['X-User-Id'], 'Ben')
    return Response.json(booking)
  })

  const result = await getBookings(filters, 2, { flow: 'expenses', sortBy: 'amount', order: 'asc' }, signal)
  assert.deepEqual(await getBooking(result.items[0], signal), booking)
  for (const userId of ['Anna Ω', 'Anna\nBen', 'A'.repeat(8192)]) {
    const selected = { ...booking, userId }
    assert.deepEqual(await getBooking(selected, signal), selected)
  }
  assert.equal(mock.mock.callCount(), 2)
})

test('a month fetches all group pages with the same filters and keeps precise totals', async t => {
  const first = Array.from({ length: 100 }, (_, index) => category(`category-${index}`))
  const last = [category('last', '-0.0001')]
  const pages = [monthPage(0, first, 101, '-0.1001'), monthPage(1, last, 101, '-0.10010')]
  const signal = new AbortController().signal
  t.mock.method(globalThis, 'fetch', async (path, options) => {
    const url = new URL(path, 'http://localhost')
    assert.equal(url.pathname, '/api/v1/reporting/transaction-aggregates')
    assert.equal(url.searchParams.get('groupBy'), 'category')
    assert.equal(url.searchParams.get('size'), '100')
    assert.equal(options.signal, signal)
    expectFilters(url)
    return Response.json(pages[Number(url.searchParams.get('page'))])
  })

  assert.deepEqual(await getMonthGroups(filters, signal), { items: [...first, ...last], expenses: '-0.1001' })
})

test('a month retries after data changes between result pages', async t => {
  const first = Array.from({ length: 100 }, (_, index) => category(`category-${index}`))
  const last = category('last')
  const responses = [
    monthPage(0, first, 101, '-0.101'),
    monthPage(1, [last], 102, '-0.102'),
    monthPage(0, first, 101, '-0.101'),
    monthPage(1, [last], 101, '-0.101'),
  ]
  const mock = t.mock.method(globalThis, 'fetch', async () => Response.json(responses.shift()))

  const result = await getMonthGroups(filters, new AbortController().signal)
  assert.deepEqual(result, { items: [...first, last], expenses: '-0.101' })
  assert.equal(mock.mock.callCount(), 4)
})

test('a month rejects duplicate groups and implausible sums after a retry', async t => {
  const responses = [
    monthPage(0, [category('same'), category('same')], 2, '-0.002'),
    monthPage(0, [category('different')], 1, '-0.002'),
  ]
  const mock = t.mock.method(globalThis, 'fetch', async () => Response.json(responses.shift()))

  await assert.rejects(getMonthGroups(filters, new AbortController().signal), /während des Ladens geändert/)
  assert.equal(mock.mock.callCount(), 2)
})
