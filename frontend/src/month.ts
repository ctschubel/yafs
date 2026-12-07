import type { Group } from './api.ts'
import { amountAtScale, magnitude, parseDecimal, percentage } from './money.ts'

const categoryColors = new Map([
  ['housing', '#006b68'],
  ['groceries', '#d89a50'],
  ['transport', '#6179a2'],
  ['uncategorized', '#9d748b'],
])

function categoryColor(category: string | null) {
  if (category === null) return '#9d748b'
  const knownColor = categoryColors.get(category)
  if (knownColor) return knownColor

  let hue = 0
  for (const character of category) hue = (31 * hue + (character.codePointAt(0) ?? 0)) % 360
  return `hsl(${hue} 42% 42%)`
}

export function monthBreakdown(items: Group[], expenses: string, hidden: ReadonlySet<string | null>) {
  const total = magnitude(parseDecimal(expenses))
  const outgoingGroups = items
    .map(({ key, expenses }) => ({ key, amount: parseDecimal(expenses) }))
    .filter(({ amount }) => amount.units < 0n)
    .map(({ key, amount }) => ({ key, amount: magnitude(amount) }))

  const scale = outgoingGroups.reduce((largest, { amount }) => Math.max(largest, amount.scale), 0)
  const visibleUnits = outgoingGroups.reduce((sum, { key, amount }) =>
    hidden.has(key) ? sum : sum + amountAtScale(amount, scale), 0n)
  const slices: string[] = []
  let offset = 0n
  const rows = outgoingGroups.map(({ key, amount }) => {
    const color = categoryColor(key)
    const visible = !hidden.has(key)
    const scaled = amountAtScale(amount, scale)
    let endPercent: number | null = null
    if (visible) {
      const start = percentage(offset, visibleUnits, 6)
      offset += scaled
      const end = percentage(offset, visibleUnits, 6)
      endPercent = Number(end)
      slices.push(`${color} ${start}% ${end}%`)
    }
    return { key, amount, color, visible, endPercent, share: visible ? percentage(scaled, visibleUnits) : null }
  })
  const background = slices.length > 1
    ? `conic-gradient(${slices.join(', ')})`
    : rows.find(row => row.visible)?.color ?? ''

  return {
    rows,
    total,
    visibleAmount: { units: visibleUnits, scale },
    background,
  }
}
