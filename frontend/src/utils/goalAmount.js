export const DEFAULT_GOAL = 1_000_000

export function koreanAmount(value) {
  const amount = Number(value)
  if (!Number.isSafeInteger(amount) || amount <= 0) return ''
  const units = [
    [1_0000_0000_0000, '조'],
    [1_0000_0000, '억'],
    [1_0000, '만'],
  ]
  let remaining = amount
  const parts = []
  for (const [unit, label] of units) {
    const count = Math.floor(remaining / unit)
    if (count) parts.push(`${count.toLocaleString('ko-KR')}${label}`)
    remaining %= unit
  }
  for (const [unit, label] of [
    [1000, '천'],
    [100, '백'],
    [10, '십'],
  ]) {
    const count = Math.floor(remaining / unit)
    if (count) parts.push(`${count}${label}`)
    remaining %= unit
  }
  if (remaining) parts.push(String(remaining))
  return parts.join(' ') + '원'
}
