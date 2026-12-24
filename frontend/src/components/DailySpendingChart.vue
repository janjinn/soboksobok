<script setup>
import { computed } from 'vue'
import {
  Chart,
  CategoryScale,
  LinearScale,
  PointElement,
  LineElement,
  Tooltip,
  Filler,
} from 'chart.js'
import { Line } from 'vue-chartjs'
import { useThemeStore } from '@/stores/theme'
import { won } from '@/utils/consumptionCharts'

Chart.register(CategoryScale, LinearScale, PointElement, LineElement, Tooltip, Filler)
const props = defineProps({ stats: { type: Object, required: true } })
const theme = useThemeStore()
const dark = computed(() => theme.mode === 'dark')
const labels = computed(() => props.stats.days.map((day) => Number(day.spentDate.slice(8)) + '일'))
const peakDays = computed(() => props.stats.peaks.map((d) => Number(d.spentDate.slice(8)) + '일'))
const series = computed(() => {
  const blue = dark.value ? '#89bbff' : '#356fc0'
  return {
    labels: labels.value,
    datasets: [
      {
        label: '순지출',
        data: props.stats.days.map((day) => day.amount),
        borderColor: blue,
        borderWidth: 2.5,
        fill: 'origin',
        backgroundColor: blue + '1c',
        pointBackgroundColor: props.stats.days.map((day) => (day.amount < 0 ? '#de7756' : blue)),
        pointRadius: props.stats.days.map((day) => (props.stats.peaks.includes(day) ? 5 : 2.5)),
        pointHoverRadius: 6,
        pointBorderColor: dark.value ? '#101b2b' : '#fff',
        pointBorderWidth: 1,
      },
    ],
  }
})
const options = computed(() => {
  const color = dark.value ? '#b2c6da' : '#526884'
  return {
    responsive: true,
    maintainAspectRatio: false,
    animation: false,
    interaction: { mode: 'index', intersect: false },
    plugins: { tooltip: { callbacks: { label: (ctx) => '순지출 ' + won(ctx.raw) } } },
    scales: {
      x: { grid: { display: false }, ticks: { color, maxTicksLimit: 10, maxRotation: 0 } },
      y: {
        beginAtZero: true,
        ticks: {
          color,
          precision: 0,
          maxTicksLimit: 6,
          callback: (v) => Number(v).toLocaleString('ko-KR'),
        },
        grid: { color: (ctx) => (ctx.tick.value === 0 ? color : color + '26') },
      },
    },
  }
})
</script>

<template>
  <div v-if="stats.days.length">
    <div class="metrics">
      <span
        >일평균 <b>{{ won(stats.average) }}</b></span
      >
      <span v-if="peakDays.length"
        >최대 순지출
        <b
          >{{ peakDays[0] }}{{ peakDays.length > 1 ? ' 외 ' + (peakDays.length - 1) + '일' : '' }} ·
          {{ won(stats.peaks[0].amount) }}</b
        ></span
      >
    </div>
    <div class="plot">
      <Line
        :data="series"
        :options="options"
        role="img"
        aria-label="날짜별 순지출 추이. 아래 일별 금액에서 값을 확인할 수 있습니다."
      />
    </div>
    <details>
      <summary>일별 금액 보기 · {{ stats.days.length }}일</summary>
      <dl>
        <div v-for="(day, index) in stats.days" :key="day.spentDate">
          <dt>{{ labels[index] }}</dt>
          <dd>{{ won(day.amount) }}</dd>
        </div>
      </dl>
    </details>
  </div>
  <p v-else>아직 시작하지 않은 달입니다.</p>
</template>

<style scoped>
.plot {
  position: relative;
  height: clamp(205px, 24vw, 276px);
  margin: 18px 0 12px;
}
.metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 24px;
  font-size: 14px;
  color: var(--text-secondary);
}
b {
  color: var(--text);
  margin-left: 6px;
}
summary {
  font-size: 13px;
  cursor: pointer;
  color: var(--accent);
  width: fit-content;
}
dl {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: 6px 20px;
  font-size: 13px;
}
dl div {
  display: flex;
  justify-content: space-between;
  border-bottom: 1px solid var(--border);
  padding: 6px;
}
dd {
  margin: 0;
}
</style>
