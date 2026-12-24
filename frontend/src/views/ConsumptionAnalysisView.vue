<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import MonthSelector from '@/components/MonthSelector.vue'
import { RefreshCw } from '@lucide/vue'
import { getConsumptionAnalysis, getDashboardDaily } from '@/api/dashboard'
import CategoryPieChart from '@/components/CategoryPieChart.vue'

import MonthlySpendingChart from '@/components/MonthlySpendingChart.vue'
import DailySpendingChart from '@/components/DailySpendingChart.vue'
import CategoryComparisonChart from '@/components/CategoryComparisonChart.vue'
import SpendingTypeChart from '@/components/SpendingTypeChart.vue'
import { useDashboardData } from '@/composables/useDashboardData'
import {
  dailyStats,
  insightsFor,
  typeNames as labels,
  won as money,
} from '@/utils/consumptionCharts'

const today = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
}).format(new Date())
const currentMonth = today.slice(0, 7)
const requestedMonth = useRoute().query.month
const validMonth = (value) =>
  typeof value === 'string' && /^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(value) && value < '9999-01'
const month = ref(validMonth(requestedMonth) ? requestedMonth : currentMonth)
const data = ref(null)
const loading = ref(false)
const error = ref('')
let request
let generation = 0
const compare = ref(false)
const monthly = ref(false)
const daily = useDashboardData(getDashboardDaily, month)
const stats = computed(() => dailyStats(daily.data ?? [], today))
const insights = computed(() => insightsFor(data.value, stats.value.peaks))
function refresh() {
  daily.retry()
  load()
}
const difference = (value) =>
  value == null ? '비교 불가' : `${value > 0 ? '+' : ''}${money(value)}`
const rate = (value) =>
  value == null ? '비교 불가' : `${value > 0 ? '+' : ''}${Number(value).toLocaleString('ko-KR')}%`
const share = (value) => (value == null ? '계산 제외' : `${Number(value).toLocaleString('ko-KR')}%`)
async function load() {
  const version = ++generation
  request?.abort()
  data.value = null
  error.value = ''
  if (!validMonth(month.value)) {
    loading.value = false
    error.value = '조회할 연도와 월을 선택해주세요.'
    return
  }
  request = new AbortController()
  loading.value = true
  try {
    const response = await getConsumptionAnalysis(month.value, request.signal)
    if (version === generation) {
      data.value = response.data.data
    }
  } catch (err) {
    if (version === generation && err.code !== 'ERR_CANCELED') {
      const status = err.response?.status
      if (status === 401) {
        error.value = '로그인이 만료되었습니다. 다시 로그인해주세요.'
      } else if (status === 404) {
        error.value =
          '소비 분석 API가 서버에 반영되지 않았습니다. 백엔드를 다시 빌드하고 재시작해주세요.'
      } else if (status >= 500) {
        error.value =
          '서버에서 소비 분석을 처리하지 못했습니다. 백엔드를 재시작한 후에도 계속되면 서버 오류 로그를 확인해주세요.'
      } else {
        error.value = err.response?.data?.message || '소비 분석 서버에 연결하지 못했습니다.'
      }
    }
  } finally {
    if (version === generation) loading.value = false
  }
}
watch(month, load, { immediate: true })
onBeforeUnmount(() => {
  generation++
  request?.abort()
})
</script>

<template>
  <main class="analysis-page">
    <header class="page-heading analysis-heading">
      <div>
        <h1>소비 패턴 분석</h1>
        <p>일별·월별 순지출과 카테고리별 변화, 고정·변동 지출을 확인하세요.</p>
      </div>
      <div class="month-controls">
        <MonthSelector v-model="month" label="조회 월" highlight-expense-months />
        <button
          type="button"
          class="theme-toggle"
          :disabled="loading"
          @click="refresh"
          aria-label="분석 새로고침"
        >
          <RefreshCw :size="17" />
        </button>
      </div>
    </header>
    <p class="period-note">
      거래일 기준으로 환불·취소를 차감합니다. 이번 달을 선택하면 현재까지 등록한 지출과 전월 전체를
      비교합니다.
    </p>
    <section v-if="data" class="panel insights">
      <h2>소비 인사이트</h2>
      <ul v-if="insights.length">
        <li v-for="item in insights" :key="item.title">
          <span>{{ item.title }}</span><strong>{{ item.text }}</strong>
        </li>
      </ul>
      <p v-else-if="!data.hasCurrentData">
        선택한 달에 등록된 거래가 없어 소비 특징을 분석할 수 없어요.
      </p>
      <p v-else>선택한 달에 순지출이 양수인 카테고리가 없어요.</p>
      <div class="insight-links">
        <RouterLink :to="{ name: 'savings-guide', query: { month } }"
          >절약 가이드 보기 →</RouterLink
        >
        <RouterLink :to="{ name: 'monthly-report', query: { month } }"
          >월별 리포트 보기 →</RouterLink
        >
      </div>
    </section>
    <p v-if="loading" class="panel" role="status">소비 데이터를 분석하고 있습니다.</p>
    <div v-else-if="error" class="panel error-message" role="alert">
      {{ error }} <button type="button" class="theme-toggle" @click="refresh">다시 시도</button>
    </div>
    <template v-else-if="data">
      <div class="summary-grid">
        <section class="panel metric-card metric-spend">
          <h2>선택 월 순지출</h2>
          <strong class="summary-amount">{{ money(data.totalAmount) }}</strong>
          <p>{{ data.hasCurrentData ? '환불·취소 반영' : '등록된 거래 없음' }}</p>
        </section>
        <section v-if="data.hasPreviousData" class="panel metric-card">
          <h2>전월 순지출</h2>
          <strong class="summary-amount">{{ money(data.previousTotalAmount) }}</strong>
          <p>{{ data.hasPreviousData ? '바로 이전 달과 비교' : '전월 거래 기록 없음' }}</p>
        </section>
        <section
          v-if="data.hasPreviousData"
          class="panel metric-card"
          :class="{
            'metric-negative': data.changeAmount > 0,
            'metric-positive': data.changeAmount < 0,
          }"
        >
          <h2>전월 대비 변화</h2>
          <strong class="summary-amount">{{ difference(data.changeAmount) }}</strong>
          <p>
            {{
              data.changePercent == null
                ? '전월 순지출이 0원 이하로 증감률 비교 불가'
                : rate(data.changePercent)
            }}
          </p>
        </section>
        <template v-if="!data.hasPreviousData">
          <section
            v-for="type in data.spendingTypes.filter(
              (type) => type.spendingType !== 'UNCLASSIFIED',
            )"
            :key="type.spendingType"
            class="panel"
          >
            <h2>선택 월 {{ labels[type.spendingType] }}</h2>
            <strong class="summary-amount">{{ money(type.amount) }}</strong>
            <p>선택 월 비중 {{ share(type.sharePercent) }}</p>
          </section>
        </template>
      </div>
      <p v-if="!data.hasPreviousData" class="notice" role="status">
        전월 기록이 없어 이번 달 기록만으로 분석합니다. 카테고리·하위 항목·고정·변동 분석은
        제공하며, 전월 비교만 생략합니다.
      </p>
      <p v-if="!data.hasCurrentData" class="notice" role="status">
        이 달에 등록한 거래가 없습니다. 전월에만 기록이 있는 항목은 이번 달 0원으로 표시합니다.
        <RouterLink to="/expenses/upload">지출 등록</RouterLink>
      </p>

      <div class="chart-grid">
        <section class="panel daily-panel">
          <div class="section-heading">
            <h2>{{ monthly ? '월별' : '일별' }} 지출 추이</h2>
            <div class="chart-switch" role="group" aria-label="지출 추이 단위">
              <button type="button" :aria-pressed="!monthly" @click="monthly = false">일별</button>
              <button type="button" :aria-pressed="monthly" @click="monthly = true">월별</button>
            </div>
          </div>
          <MonthlySpendingChart v-if="monthly" :month="month" @select="month = $event" />
          <p v-else-if="daily.error" role="alert" class="notice">
            일별 지출을 불러오지 못했어요.
            <button class="theme-toggle" @click="daily.retry">다시 시도</button>
          </p>
          <p v-else-if="!daily.data" role="status">일별 금액을 불러오고 있어요.</p>
          <p v-else-if="!data.hasCurrentData" class="notice">
            이 달의 거래를 등록하면 일별 추이를 볼 수 있어요.
          </p>
          <DailySpendingChart v-else :stats="stats" />
        </section>

        <section class="panel category-panel">
          <div class="section-heading">
            <h2>카테고리별 지출</h2>
            <div class="chart-switch" role="group" aria-label="카테고리 차트 선택">
              <button type="button" :aria-pressed="!compare" @click="compare = false">
                소비 비중
              </button>
              <button type="button" :aria-pressed="compare" @click="compare = true">
                전월 비교
              </button>
            </div>
          </div>
          <div v-if="compare && !data.hasPreviousData" class="comparison-empty" role="status">
            <strong>전월 지출 내역이 없어 비교할 수 없어요.</strong>
            <span>전월 지출을 등록하면 카테고리별 소비 변화를 확인할 수 있어요.</span>
          </div>
          <CategoryComparisonChart v-else-if="compare" :categories="data.categories" />
          <CategoryPieChart
            v-else
            class="compact"
            :categories="data.categories"
            :total-amount="data.totalAmount"
          />
        </section>
      </div>

      <section class="panel type-panel">
        <h2>고정·변동 지출 분석</h2>
        <p class="section-description">
          카테고리의 현재 기본값 대신 거래·상품에 저장된 소비 유형으로 분석합니다.
        </p>
        <SpendingTypeChart :types="data.spendingTypes" :previous="data.hasPreviousData" />
        <div class="type-grid">
          <article v-for="type in data.spendingTypes" :key="type.spendingType" class="type-card">
            <h3>{{ labels[type.spendingType] || type.spendingType }}</h3>
            <strong>{{ money(type.amount) }}</strong>
            <p>비중 {{ share(type.sharePercent) }}</p>
            <p v-if="data.hasPreviousData">
              전월 {{ money(type.previousAmount) }}<br />{{ difference(type.changeAmount) }} /
              {{ rate(type.changePercent) }}
            </p>
          </article>
        </div>
      </section>
    </template>
  </main>
</template>

<style scoped>
.section-heading,
.insight-links {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
}
.chart-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.8fr) minmax(338px, 1fr);
  gap: 20px;
  margin-top: 24px;
}
.category-panel {
  container-type: inline-size;
  padding: 20px;
  display: flex;
  flex-direction: column;
}
.comparison-empty {
  flex: 1;
  display: grid;
  align-content: center;
  gap: 8px;
  min-height: 200px;
  text-align: center;
  text-wrap: balance;
  word-break: keep-all;
  line-height: 1.6;
}
.comparison-empty span {
  color: var(--text-secondary);
  font-size: 14px;
}
.section-heading {
  gap: 8px;
}
.section-heading h2 {
  margin: 0;
  font-size: 17px;
}
@media (max-width: 1080px) {
  .chart-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

.chart-switch {
  display: flex;
  background: var(--surface-soft);
  padding: 4px;
  border-radius: 10px;
  border: 1px solid var(--border);
}
.chart-switch button {
  background: none;
  font-size: 13px;
  border: 0;
  border-radius: 7px;
  color: var(--text-secondary);
  padding: 6px 9px;
}
.chart-switch button[aria-pressed='true'] {
  background: var(--primary);
  color: var(--on-primary);
  font-weight: 600;
}
.insights {
  margin-top: 24px;
}
.insights h2,
.daily-panel .section-heading {
  margin: 0 0 16px;
}
.insights ul {
  list-style: none;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(215px, 100%), 1fr));
  padding: 0;
  gap: 12px;
}
.insights li {
  background: var(--surface-soft);
  padding: 18px;
  border-radius: 10px;
  overflow-wrap: anywhere;
}
.insights span {
  display: block;
  font-size: 13px;
  color: var(--text-secondary);
  margin-bottom: 6px;
}
.insight-links {
  justify-content: flex-start;
  gap: 10px 22px;
  font-size: 14px;
}
.insight-links a {
  text-decoration: none;
  font-weight: 600;
}
.insight-links a:hover {
  text-decoration: underline;
}
.analysis-page {
  min-width: 0;
}
.analysis-heading,
.month-controls {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.month-controls {
  flex-shrink: 0;
}
.period-note,
.section-description {
  color: var(--text-muted);
  font-size: 13px;
}
.summary-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 20px;
  margin: 24px 0;
}
.summary-grid h2 {
  margin: 0 0 18px;
  font-size: 14px;
  color: var(--text-secondary);
}
.summary-amount {
  display: block;
  font-size: clamp(22px, 2.4vw, 32px);
  letter-spacing: -0.04em;
  overflow-wrap: anywhere;
}
.summary-grid p {
  color: var(--text-muted);
  font-size: 12px;
}
.type-panel {
  margin-top: 24px;
}
.type-panel h2 {
  margin: 0 0 8px;
}
.notice {
  padding: 12px 16px;
  background: var(--surface-soft);
  border-radius: 8px;
  font-size: 13px;
  color: var(--text-secondary);
}
.increased {
  color: var(--danger);
}
.decreased {
  color: var(--success);
}
.empty {
  padding: 32px 0;
  color: var(--text-muted);
  text-align: center;
}
.type-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
  gap: 16px;
  margin: 24px 0;
}
.type-card {
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 20px;
}
.type-card h3 {
  margin: 0 0 14px;
  font-size: 14px;
}
.type-card strong {
  font-size: 24px;
}
.type-card p {
  color: var(--text-muted);
  font-size: 12px;
}
@media (max-width: 1000px) {
  .analysis-heading {
    flex-direction: column;
    align-items: start;
  }
  .summary-grid {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 540px) {
  .month-controls {
    flex-wrap: wrap;
  }
  .category-panel {
    padding: 16px;
  }
}
</style>
