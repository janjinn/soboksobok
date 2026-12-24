export const won = (amount) => (amount == null ? '—' : amount.toLocaleString('ko-KR') + '원')
export const typeNames = { FIXED: '고정지출', VARIABLE: '변동지출', UNCLASSIFIED: '미분류 지출' }

const categoryPalettes = {
  dark: ['#50c2d2', '#7098fb', '#53b9a5', '#b78aee', '#ffb3c1', '#5db7f2', '#e76d72', '#cec3ef'],
  light: ['#259fb1', '#527ee4', '#349e88', '#9b6bd7', '#e27892', '#3e6ea1', '#c74754', '#6853a3'],
}

// 홈과 원 그래프에서 동액인 카테고리도 같은 순서로 색을 배정한다.
export function coloredCategories(rows, mode) {
  const palette = categoryPalettes[mode] ?? categoryPalettes.light
  return rows
    .filter((row) => row.amount > 0)
    .sort((a, b) => b.amount - a.amount || (a.categoryId ?? Infinity) - (b.categoryId ?? Infinity))
    .map((row, index) => ({ ...row, color: palette[index % palette.length] }))
}

export function topCategories(rows) {
  const positive = rows.filter((row) => row.amount > 0).sort((a, b) => b.amount - a.amount)
  // 순위가 누락된 응답에도 서버의 RANK()와 동일한 공동 순위 규칙을 적용한다.
  let rank = 0
  return positive
    .map((row, index) => {
      if (index === 0 || row.amount !== positive[index - 1].amount) rank = index + 1
      return { ...row, spendingRank: row.spendingRank ?? rank }
    })
    .filter((row) => row.spendingRank <= 4)
}

export function dailyStats(rows, today) {
  // API는 월말까지 0원으로 채워 준다. 진행 중인 달은 오늘까지만 평균에 포함한다.
  const days = rows.filter((row) => row.spentDate <= today)
  const total = days.reduce((sum, day) => sum + day.amount, 0)
  const max = Math.max(0, ...days.map((day) => day.amount))
  const peaks = days.filter((day) => max > 0 && day.amount === max)
  return { days, peaks, average: days.length ? Math.round(total / days.length) : null }
}

export function typeShares(types, key) {
  const total = types.reduce((sum, type) => sum + type[key], 0)
  if (total <= 0 || types.some((type) => !Number.isFinite(type[key]) || type[key] < 0)) return []
  return types.map((type) => ({
    key: type.spendingType,
    amount: type[key],
    percent: (type[key] / total) * 100,
  }))
}

export function insightsFor(data, peaks) {
  if (!data.hasCurrentData) return []
  const insights = []
  const highest = Math.max(0, ...data.categories.map((c) => c.amount))
  const leaders = data.categories.filter((c) => highest > 0 && c.amount === highest)
  if (leaders.length) {
    const first = leaders[0]
    const label =
      leaders.length > 1
        ? first.categoryName + ' 외 ' + (leaders.length - 1) + '개 항목'
        : first.categoryName
    const share = first.sharePercent == null ? '' : ' (전체의 ' + first.sharePercent + '%)'
    insights.push({
      title: '가장 큰 지출',
      text: label + ' · ' + (leaders.length > 1 ? '각 ' : '') + won(highest) + share,
    })
  }
  if (data.hasPreviousData) {
    const change = data.categories.reduce(
      (best, c) => (Math.abs(c.changeAmount) > Math.abs(best?.changeAmount ?? 0) ? c : best),
      null,
    )
    if (change)
      insights.push({
        title: '가장 큰 전월 변화',
        text:
          change.categoryName +
          ' · ' +
          won(Math.abs(change.changeAmount)) +
          (change.changeAmount > 0 ? ' 증가' : ' 감소'),
      })
  }
  if (peaks.length) {
    const date = peaks[0].spentDate
    const extra = peaks.length > 1 ? ' 외 ' + (peaks.length - 1) + '일' : ''
    insights.push({
      title: '순지출이 가장 큰 날',
      text:
        Number(date.slice(5, 7)) +
        '월 ' +
        Number(date.slice(8)) +
        '일' +
        extra +
        ' · ' +
        won(peaks[0].amount),
    })
  }
  return insights
}
