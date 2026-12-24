<script setup>
import { computed } from 'vue'
import { won } from '@/utils/consumptionCharts'

const props = defineProps({ categories: { type: Array, required: true } })
const periods = [
  { key: 'amount', name: '선택 월' },
  { key: 'previousAmount', name: '전월' },
]
const bounds = computed(() => {
  const values = props.categories.flatMap((row) => [row.amount, row.previousAmount])
  const min = Math.min(0, ...values)
  const max = Math.max(0, ...values)
  return { origin: -min, span: max - min || 1 }
})
const percent = (value) => (value / bounds.value.span) * 100 + '%'
</script>

<template>
  <figure>
    <figcaption>
      <span v-for="period in periods" :key="period.key"
        ><i :class="period.key"></i>{{ period.name }}</span
      >
    </figcaption>
    <div class="comparison" v-for="row in categories" :key="row.categoryId">
      <b>{{ row.categoryName }}</b>
      <div class="pair">
        <div v-for="period in periods" :key="period.key" class="series">
          <div class="plot" :style="{ '--zero': percent(bounds.origin) }" aria-hidden="true">
            <i
              :class="period.key"
              :style="{
                left: percent(bounds.origin + Math.min(0, row[period.key])),
                width: percent(Math.abs(row[period.key])),
              }"
            ></i>
          </div>
          <span
            ><span class="visually-hidden">{{ period.name }} </span>{{ won(row[period.key]) }}</span
          >
        </div>
      </div>
    </div>
  </figure>
</template>

<style scoped>
figure {
  margin: 16px 0 0;
  max-height: 350px;
  overflow-y: auto;
  border-radius: 12px;
  font-size: 13px;
}
figcaption {
  display: flex;
  gap: 20px;
  justify-content: flex-end;
  margin-bottom: 10px;
}
figcaption i {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 3px;
  margin-right: 6px;
}
.amount {
  background: #3977c7;
}
.previousAmount {
  background: #9baec7;
}
.comparison {
  display: grid;
  grid-template-columns: minmax(88px, 16%) 1fr;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
}
.comparison + .comparison {
  border-top: 1px solid var(--border);
}
b {
  overflow-wrap: anywhere;
}
.series {
  display: grid;
  grid-template-columns: 1fr minmax(100px, 22%);
  gap: 12px;
  text-align: right;
  font-variant-numeric: tabular-nums;
  align-items: center;
}
.series span {
  overflow-wrap: anywhere;
}
.plot {
  position: relative;
  height: 22px;
}
.plot::before {
  position: absolute;
  content: '';
  height: 100%;
  left: var(--zero);
  border-left: 1px solid var(--text-muted);
}
.plot i {
  position: absolute;
  top: 5px;
  height: 12px;
  border-radius: 3px;
}
.visually-hidden {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
}
@container (max-width: 500px) {
  .comparison {
    grid-template-columns: minmax(0, 1fr);
    gap: 4px;
  }
  .series {
    grid-template-columns: 1fr 42%;
    gap: 6px;
    font-size: 12px;
  }
}
</style>
