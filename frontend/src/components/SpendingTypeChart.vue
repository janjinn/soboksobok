<script setup>
import { computed } from 'vue'
import { typeNames, typeShares, won } from '@/utils/consumptionCharts'
const props = defineProps({ types: { type: Array, required: true }, previous: Boolean })
const rows = computed(() => {
  const periods = [{ label: '선택 월', key: 'amount' }]
  if (props.previous) periods.push({ label: '전월', key: 'previousAmount' })
  return periods.map((period) => ({ ...period, segments: typeShares(props.types, period.key) }))
})
const format = (value) => Number(value.toFixed(2)) + '%'
</script>

<template>
  <div class="stack" v-for="row in rows" :key="row.key">
    <b>{{ row.label }}</b>
    <div v-if="row.segments.length">
      <div class="track" aria-hidden="true">
        <span
          v-for="segment in row.segments"
          :key="segment.key"
          :class="segment.key"
          :style="{ width: segment.percent + '%' }"
        ></span>
      </div>
      <div class="legend">
        <span v-for="segment in row.segments" :key="segment.key" :title="won(segment.amount)">
          <i :class="segment.key"></i>{{ typeNames[segment.key] }} {{ format(segment.percent) }}
        </span>
      </div>
    </div>
    <span v-else>순지출 합계가 0원 이하이거나 음수인 항목이 있어 비중을 표시할 수 없어요.</span>
  </div>
</template>

<style scoped>
.stack {
  display: grid;
  grid-template-columns: 58px minmax(0, 1fr);
  gap: 12px;
  font-size: 14px;
  margin-top: 22px;
}
.track {
  display: flex;
  height: 22px;
  border-radius: 6px;
  overflow: hidden;
}
.FIXED {
  background: #3977c7;
}
.VARIABLE {
  background: #249788;
}
.UNCLASSIFIED {
  background: #ae8856;
}
.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  margin-top: 8px;
  font-size: 13px;
  color: var(--text-secondary);
}
.legend i {
  display: inline-block;
  width: 10px;
  height: 10px;
  margin-right: 6px;
  border-radius: 3px;
}
@media (max-width: 540px) {
  .stack {
    grid-template-columns: 1fr;
    gap: 6px;
  }
}
</style>
