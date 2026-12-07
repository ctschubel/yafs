interface Decimal {
  units: bigint
  scale: number
}

export function parseDecimal(value: string): Decimal {
  const [whole, fraction = ''] = value.split('.')
  return { units: BigInt(whole + fraction), scale: fraction.length }
}

export function amountAtScale(amount: Decimal, scale: number) {
  return amount.units * 10n ** BigInt(scale - amount.scale)
}

export function sumAmounts(values: string[]): Decimal {
  const amounts = values.map(parseDecimal)
  const scale = amounts.reduce((maximum, amount) => Math.max(maximum, amount.scale), 0)
  return { units: amounts.reduce((sum, amount) => sum + amountAtScale(amount, scale), 0n), scale }
}

export function equalAmounts(left: Decimal, right: Decimal) {
  const scale = Math.max(left.scale, right.scale)
  return amountAtScale(left, scale) === amountAtScale(right, scale)
}

export function formatAmount({ units, scale }: Decimal, showPlus = true) {
  const sign = units < 0n ? '−' : units > 0n && showPlus ? '+' : ''
  const digits = (units < 0n ? -units : units).toString().padStart(scale + 1, '0')
  const boundary = digits.length - scale
  const firstGroupLength = boundary % 3 || 3
  const groups = [digits.slice(0, firstGroupLength)]
  for (let index = firstGroupLength; index < boundary; index += 3) {
    groups.push(digits.slice(index, index + 3))
  }
  const whole = groups.join('.')
  const fraction = digits.slice(boundary).replace(/0+$/, '').padEnd(2, '0')
  return `${sign}${whole},${fraction}\u00a0€`
}

export function formatMoney(value: string) {
  return formatAmount(parseDecimal(value))
}

export function isPositive(value: string) {
  return parseDecimal(value).units > 0n
}

export function magnitude(amount: Decimal): Decimal {
  return { units: amount.units < 0n ? -amount.units : amount.units, scale: amount.scale }
}

export function percentage(part: bigint, whole: bigint, digits = 1) {
  if (whole === 0n) return '0'
  const scale = 10n ** BigInt(digits)
  const rounded = (part * 100n * scale + whole / 2n) / whole
  const integer = rounded / scale
  const fraction = String(rounded % scale).padStart(digits, '0').replace(/0+$/, '')
  return fraction ? `${integer}.${fraction}` : String(integer)
}

export function barWidth(value: string, largestExpenses: string) {
  const amount = magnitude(parseDecimal(value))
  const largest = magnitude(parseDecimal(largestExpenses))
  const scale = Math.max(amount.scale, largest.scale)
  return percentage(amountAtScale(amount, scale), amountAtScale(largest, scale), 4) + '%'
}
