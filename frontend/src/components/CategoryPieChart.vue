<script setup>
import { computed } from 'vue'
import { Chart as ChartJS, ArcElement, Tooltip } from 'chart.js'
import { Pie as PieChart } from 'vue-chartjs'
import { coloredCategories } from '@/utils/consumptionCharts'
import { useThemeStore } from '@/stores/theme'

ChartJS.register(ArcElement, Tooltip)
const props = defineProps({
  categories: { type: Array, required: true },
  totalAmount: { type: Number, required: true },
})
const emit = defineEmits(['select'])
const theme = useThemeStore()
const chartable = computed(
  () =>
    props.totalAmount > 0 &&
    props.categories.length > 0 &&
    props.categories.every(
      (category) =>
        Number.isFinite(category.amount) && category.amount >= 0 && category.sharePercent != null,
    ),
)
const slices = computed(() =>
  chartable.value ? coloredCategories(props.categories, theme.mode) : [],
)
const money = (value) => `${Number(value).toLocaleString('ko-KR')}원`
const label = (category) =>
  `${category.categoryName} · ${money(category.amount)} · ${category.sharePercent}%`
const chartData = computed(() => ({
  labels: slices.value.map((category) => category.categoryName),
  datasets: [
    {
      data: slices.value.map((category) => category.amount),
      backgroundColor: slices.value.map((category) => category.color),
      borderColor: theme.mode === 'dark' ? '#101b2b' : '#ffffff',
      borderWidth: 2,
      hoverOffset: 6,
    },
  ],
}))
const options = computed(() => ({
  responsive: true,
  maintainAspectRatio: false,
  animation: false,
  plugins: {
    tooltip: { callbacks: { label: (context) => label(slices.value[context.dataIndex]) } },
  },
  onClick: (_event, elements) => {
    if (elements.length)
      emit('select', String(slices.value[elements[0].index].categoryId ?? 'unclassified'))
  },
}))
</script>

<template>
  <figure class="category-pie">
    <figcaption>카테고리별 소비 비중</figcaption>
    <template v-if="slices.length">
      <div class="pie-content">
        <div class="pie-canvas">
          <PieChart
            :data="chartData"
            :options="options"
            role="img"
            :aria-label="'카테고리별 지출 원그래프. ' + slices.map(label).join(', ')"
          />
        </div>
        <ul class="pie-legend" aria-label="카테고리별 금액과 비중">
          <li v-for="category in slices" :key="category.categoryId ?? 'unclassified'">
            <button
              type="button"
              :aria-label="label(category) + ', 하위 항목 펼치기'"
              @click="emit('select', String(category.categoryId ?? 'unclassified'))"
            >
              <span
                class="legend-dot"
                :style="{ backgroundColor: category.color }"
                aria-hidden="true"
              ></span>
              <span class="legend-name">{{ category.categoryName }}</span>
              <span class="legend-amount"
                >{{ money(category.amount) }}<small>{{ category.sharePercent }}%</small></span
              >
            </button>
          </li>
        </ul>
      </div>
      <p class="pie-note">
        그래프에 마우스를 올리면 금액·비중이 표시됩니다. 조각이나 항목을 누르면 아래 표에서 하위
        카테고리를 펼칠 수 있어요.
      </p>
    </template>
    <p v-else class="pie-empty" role="status">
      {{
        totalAmount <= 0
          ? '총지출이 0원 이하이므로 원그래프를 표시하지 않습니다.'
          : '환불로 음수가 된 항목이 있어 원그래프를 표시하지 않습니다. 아래 표에서 금액을 확인해주세요.'
      }}
    </p>
  </figure>
</template>

<style scoped>
.category-pie {
  margin: 24px 0 32px;
  padding: 24px;
  background: var(--surface-soft);
  border-radius: 12px;
}
figcaption {
  font-size: 15px;
  font-weight: 600;
  margin-bottom: 22px;
}
.pie-content {
  display: grid;
  grid-template-columns: minmax(220px, 1fr) minmax(240px, 1fr);
  align-items: center;
  gap: 32px;
}
.pie-canvas {
  position: relative;
  height: 280px;
  min-width: 0;
}
.pie-legend {
  list-style: none;
  margin: 0;
  padding: 0;
  max-height: 320px;
  overflow-y: auto;
}
.pie-legend button {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  border: 0;
  border-radius: 8px;
  padding: 12px 10px;
  background: none;
  color: var(--text);
  text-align: left;
}
.pie-legend button:hover {
  background: var(--accent-soft);
}
.legend-dot {
  width: 12px;
  height: 12px;
  border-radius: 50%;
  flex-shrink: 0;
}
.legend-name {
  flex: 1;
  font-size: 13px;
  overflow-wrap: anywhere;
}
.legend-amount {
  font-size: 13px;
  text-align: right;
  white-space: nowrap;
}
.legend-amount small {
  display: block;
  color: var(--text-muted);
  font-size: 12px;
  margin-top: 4px;
}
.pie-note,
.pie-empty {
  color: var(--text-muted);
  font-size: 12px;
  line-height: 1.7;
  margin: 22px 0 0;
}
@media (max-width: 1000px) {
  .pie-content {
    grid-template-columns: 1fr;
    gap: 20px;
  }
}
@media (max-width: 540px) {
  .category-pie {
    padding: 16px;
  }
  .pie-canvas {
    height: 240px;
  }
}

/* 소비 분석의 좁은 카드에만 적용하고 리포트의 기본 배치는 유지한다. */
.compact {
  background: transparent;
  padding: 0;
  margin: 16px 0 0;
}
.compact figcaption,
.compact .pie-note {
  display: none;
}
.compact .pie-content {
  grid-template-columns: minmax(0, 1fr);
  gap: 12px;
}
.compact .pie-canvas {
  height: 178px;
}
.compact .pie-legend {
  max-height: 158px;
}
.compact .pie-legend button {
  padding: 7px 4px;
  gap: 8px;
}
.compact .legend-amount small {
  display: inline-block;
  min-width: 55px;
  margin: 0 0 0 6px;
}
@container (min-width: 510px) {
  .compact .pie-content {
    grid-template-columns: 1fr 1.2fr;
    gap: 20px;
  }
  .compact .pie-canvas {
    height: 220px;
  }
  .compact .pie-legend {
    max-height: 230px;
  }
}
</style>
