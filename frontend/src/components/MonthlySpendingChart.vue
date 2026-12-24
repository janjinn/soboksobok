<script setup>
import { computed, toRef } from 'vue'
import { getGoalPerformance } from '@/api/goalPerformance'
import { useDashboardData } from '@/composables/useDashboardData'
import { won } from '@/utils/consumptionCharts'

const props = defineProps({ month: { type: String, required: true } })
const emit = defineEmits(['select'])
const performance = useDashboardData(getGoalPerformance, toRef(props, 'month'))
const trend = computed(() => performance.data?.months.slice(-6) ?? [])
const high = computed(() => Math.max(0, ...trend.value.map((row) => row.totalAmount)))
const low = computed(() => Math.min(0, ...trend.value.map((row) => row.totalAmount)))
const range = computed(() => high.value - low.value || 1)
</script>
<template>
  <p class="caption">선택 월까지 최근 6개월 · 막대를 누르면 해당 월로 이동해요.</p>
  <p v-if="performance.error" class="notice" role="alert">
    추이를 불러오지 못했어요. <button @click="performance.retry">다시 시도</button>
  </p>
  <p v-else-if="!performance.data" class="notice" role="status">추이 조회 중…</p>
  <p v-else-if="!trend.some((row) => row.transactionCount)" class="notice">
    최근 6개월간 등록된 거래가 없어요.
  </p>
  <div v-else class="trend" :style="{ '--baseline': (-low / range) * 100 + '%' }">
    <button
      v-for="row in trend"
      :key="row.yearMonth"
      class="column"
      :aria-label="row.yearMonth + ' 순지출 ' + won(row.totalAmount)"
      :aria-pressed="row.yearMonth === month"
      @click="emit('select', row.yearMonth)"
    >
      <span
        class="bar"
        :class="{ negative: row.totalAmount < 0 }"
        :style="{
          height: (Math.abs(row.totalAmount) / range) * 100 + '%',
          bottom: ((Math.min(0, row.totalAmount) - low) / range) * 100 + '%',
        }"
      ></span>
      <span class="tick">{{ Number(row.yearMonth.slice(5)) + '월' }}</span>
      <span class="tooltip">{{ won(row.totalAmount) }}</span>
    </button>
  </div>
</template>
<style scoped>
.caption,
.tick,
.notice {
  font-size: 13px;
  color: var(--text-secondary);
}
.notice {
  margin: 60px 0;
  text-align: center;
}
.notice button {
  background: transparent;
  border: 0;
  color: var(--accent);
}
.trend {
  display: flex;
  height: 210px;
  position: relative;
  margin: 38px 0 34px;
}
.trend::before {
  content: '';
  position: absolute;
  bottom: var(--baseline);
  width: 100%;
  border-top: 1px solid var(--border);
}
.column {
  position: relative;
  background: transparent;
  border: 0;
  padding: 0;
  flex: 1;
  display: flex;
  justify-content: center;
}
.bar {
  position: absolute;
  width: min(34px, 55%);
  border-radius: 5px;
  background: #75a6e9;
}
.column[aria-pressed='true'] .bar,
.column:hover .bar {
  background: var(--accent);
}
.column .bar.negative {
  background: var(--danger);
}
.tick {
  position: absolute;
  top: calc(100% + 10px);
}
.column[aria-pressed='true'] .tick {
  font-weight: 700;
  color: var(--accent);
}
.tooltip {
  display: none;
  position: absolute;
  top: -24px;
  white-space: nowrap;
  z-index: 1;
  padding: 3px 9px;
  background: var(--text);
  color: var(--surface);
  font-size: 12px;
  border-radius: 6px;
}
.column:is(:hover, :focus-visible) .tooltip {
  display: block;
}
.column:first-child .tooltip {
  left: 0;
}
.column:last-child .tooltip {
  right: 0;
}
</style>
