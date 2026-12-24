export function heatLevel(amount, budget) {
  if (!Number.isFinite(amount) || !Number.isFinite(budget) || amount <= 0 || !(budget > 0)) return 0
  const level = Math.min(7, Math.ceil((amount / budget) * 4))
  return amount > budget ? Math.max(5, level) : Math.min(4, level)
}

export function overageLabel(amount, budget) {
  if (!Number.isFinite(amount) || !Number.isFinite(budget) || !(budget > 0) || amount <= budget)
    return ''
  // Monthly targets divided by month length can carry binary floating-point noise at rounding ties.
  const percent = Number((((amount - budget) / budget) * 100).toPrecision(10))
  // Keep tiny positive overruns visible instead of rounding to 0% or hiding behind '<1%'.
  const digits = percent >= 1 ? 2 : Math.min(20, Math.max(2, Math.ceil(-Math.log10(percent)) + 1))
  return (
    '+' +
    percent.toLocaleString('ko-KR', { maximumFractionDigits: digits, useGrouping: false }) +
    '%'
  )
}

export function calendarStats(days, through, completedThrough = through) {
  const elapsed = days.filter((day) => day.date <= through)
  const max = Math.max(0, ...elapsed.map((day) => day.amount))
  return {
    noSpendDates: elapsed
      .filter((day) => day.date <= completedThrough && !day.rows.length)
      .map((day) => day.date),
    peaks: elapsed.filter((day) => max > 0 && day.amount === max),
  }
}
