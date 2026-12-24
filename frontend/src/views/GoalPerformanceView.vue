<script setup>
import SectionTabs from '@/components/SectionTabs.vue'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { RefreshCw } from '@lucide/vue'
import MonthSelector from '@/components/MonthSelector.vue'
import { getGoalPerformance } from '@/api/goalPerformance'

const today = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
}).format(new Date())
const validMonth = (value) =>
  typeof value === 'string' && /^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(value) && value < '9999-01'
const requested = useRoute().query.month
const month = ref(validMonth(requested) ? requested : today)
const data = ref(null)
const loading = ref(false)
const error = ref('')
const labels = {
  ACHIEVED: '목표 달성',
  EXCEEDED: '목표 초과',
  IN_PROGRESS: '진행 중',
  NO_GOAL: '목표 없음',
  NO_DATA: '거래 없음',
  REFUND_EXCESS: '환불 초과',
  UPCOMING: '예정 월',
}
const money = (value) => (value == null ? '—' : `${Number(value).toLocaleString('ko-KR')}원`)
const percent = (value) => (value == null ? '—' : `${Number(value).toLocaleString('ko-KR')}%`)
const maximum = computed(() =>
  Math.max(
    1,
    ...(data.value?.months || []).flatMap((row) => [row.totalAmount, row.targetAmount || 0]),
  ),
)
const barHeight = (value) => `${(Math.max(0, Number(value || 0)) / maximum.value) * 100}%`
let request
let generation = 0
async function load() {
  const version = ++generation
  request?.abort()
  error.value = ''
  data.value = null
  if (!validMonth(month.value)) {
    loading.value = false
    error.value = '조회할 월을 선택해주세요.'
    return
  }
  loading.value = true
  request = new AbortController()
  try {
    const response = await getGoalPerformance(month.value, request.signal)
    if (version === generation) data.value = response.data.data
  } catch (err) {
    if (version === generation && err.code !== 'ERR_CANCELED') {
      error.value =
        err.response?.status === 401
          ? '로그인이 만료되었습니다. 다시 로그인해주세요.'
          : err.response?.status === 404 || err.response?.data?.code === 'INVALID_GOAL_MONTH'
            ? '성과 분석 API가 반영되지 않았습니다. 백엔드를 다시 빌드하고 재시작해주세요.'
            : err.response?.data?.message || '절약 목표 성과를 불러오지 못했습니다.'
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
  <main class="performance-page">
    <SectionTabs :month="month" />
    <header class="heading">
      <div>
        <h1>절약 목표 성과</h1>
        <p>월별 목표를 얼마나 지켰는지, 소비가 어떻게 변했는지 확인하세요.</p>
      </div>
      <div class="controls">
        <MonthSelector v-model="month" label="종료 월" />
        <button
          class="theme-toggle"
          type="button"
          :disabled="loading"
          aria-label="성과 새로고침"
          @click="load"
        >
          <RefreshCw :size="17" />
        </button>
      </div>
    </header>
    <p v-if="loading" class="panel" role="status">목표 성과를 분석하고 있습니다.</p>
    <div v-else-if="error" class="panel" role="alert">
      {{ error }} <button class="theme-toggle" type="button" @click="load">다시 시도</button>
    </div>
    <template v-else-if="data">
      <p class="period">{{ data.fromMonth }} ~ {{ data.toMonth }} · 최근 12개월</p>
      <div class="summary">
        <section class="panel metric-card metric-budget">
          <h2>목표 달성률</h2>
          <strong>{{ percent(data.achievementRate) }}</strong>
          <p>평가 가능한 종료 월 기준</p>
        </section>
        <section class="panel metric-card metric-positive">
          <h2>목표 달성</h2>
          <strong>{{ data.achievedMonths }}개월</strong>
          <p>월 순지출이 목표 이내인 달</p>
        </section>
        <section class="panel metric-card">
          <h2>평가 대상</h2>
          <strong>{{ data.evaluatedMonths }}개월</strong>
          <p>목표와 거래 기록이 있는 종료 월</p>
        </section>
      </div>
      <p v-if="data.evaluatedMonths === 0" class="notice">
        아직 평가할 수 있는 종료 월이 없습니다. 이번 달은 진행 상황만 표시하며, 거래가 없는 달을
        목표 달성으로 계산하지 않습니다.
      </p>
      <section class="panel">
        <div class="section-heading">
          <h2>목표와 순지출 추이</h2>
          <div class="legend">
            <span><i class="target" />목표</span><span><i class="actual" />순지출</span>
          </div>
        </div>
        <p class="hint">
          정확한 금액과 평가 상태는 아래 월별 표에서 확인하세요. 환불 초과로 순지출이 음수인 달은
          막대를 표시하지 않습니다.
        </p>
        <div class="chart-scroll">
          <div
            class="chart"
            role="img"
            aria-label="최근 12개월 목표와 순지출 비교. 상세 금액은 아래 월별 성과 표에 있습니다."
          >
            <div
              v-for="row in data.months"
              :key="row.yearMonth"
              class="chart-column"
              :title="`${row.yearMonth} · 목표 ${money(row.targetAmount)} · 순지출 ${money(row.totalAmount)} · ${labels[row.status]}`"
            >
              <div class="bars">
                <div class="bar target" :style="{ height: barHeight(row.targetAmount) }" />
                <div class="bar actual" :style="{ height: barHeight(row.totalAmount) }" />
              </div>
              <span>{{ row.yearMonth.slice(2).replace('-', '.') }}</span>
            </div>
          </div>
        </div>
      </section>
      <section class="panel">
        <h2>월별 성과</h2>
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">월</th>
                <th scope="col">목표</th>
                <th scope="col">순지출</th>
                <th scope="col">여유 / 초과 금액</th>
                <th scope="col">목표 사용률</th>
                <th scope="col">전월 대비 순지출</th>
                <th scope="col">상태</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in [...data.months].reverse()" :key="row.yearMonth">
                <th scope="row">
                  <RouterLink :to="{ name: 'monthly-report', query: { month: row.yearMonth } }">{{
                    row.yearMonth
                  }}</RouterLink>
                </th>
                <td>
                  {{ money(row.targetAmount)
                  }}<small v-if="row.goalSourceMonth && row.goalSourceMonth !== row.yearMonth"
                    >{{ row.goalSourceMonth }} 목표 승계</small
                  ><RouterLink
                    v-if="row.targetAmount == null"
                    :to="{ name: 'goals', query: { month: row.yearMonth } }"
                    >목표 설정</RouterLink
                  >
                </td>
                <td>
                  {{ money(row.totalAmount)
                  }}<small v-if="!row.transactionCount">등록된 거래 없음</small>
                </td>
                <td>
                  {{
                    row.remainingBudget == null
                      ? '—'
                      : `${row.remainingBudget < 0 ? '초과' : '여유'} ${money(Math.abs(row.remainingBudget))}`
                  }}
                </td>
                <td>{{ percent(row.spendingRate) }}</td>
                <td>
                  {{
                    row.changeAmount == null
                      ? '비교 불가'
                      : `${row.changeAmount > 0 ? '+' : ''}${money(row.changeAmount)}`
                  }}
                </td>
                <td>
                  <span class="badge" :class="row.status.toLowerCase()">{{
                    labels[row.status]
                  }}</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
      <section class="panel notes">
        <h2>성과 계산 기준</h2>
        <ul>
          <li>
            순지출은 결제에서 환불·취소를 차감한 금액입니다. 상품 금액을 다시 더하지 않습니다.
          </li>
          <li>
            종료된 달 중 목표가 있고 거래가 등록된 달을 평가합니다. 순지출이 목표 이하면 달성입니다.
          </li>
          <li>이번 달·예정 월·목표 없음·거래 없음·환불 초과 월은 달성률에서 제외합니다.</li>
          <li>
            여유 금액은 목표 대비 남은 예산이며 실제 저축액이 아닙니다. 사용률은 순지출 ÷
            목표입니다.
          </li>
          <li>
            전월 대비는 두 달 모두 거래가 있을 때 표시합니다. 거래 등록 누락 여부를 확인해주세요.
          </li>
          <li>
            목표가 없는 달에는 이전 목표를 승계합니다. 과거 목표·거래를 수정하면 성과도 다시
            계산됩니다.
          </li>
        </ul>
      </section>
    </template>
  </main>
</template>

<style scoped>
.performance-page {
  max-width: 1240px;
  margin: 0 auto;
  min-width: 0;
}
.heading,
.controls,
.section-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
h1 {
  margin: 0;
  font-size: 26px;
}
h2 {
  margin: 0 0 16px;
  font-size: 16px;
}
p {
  color: var(--text-muted);
  font-size: 13px;
}
.controls {
  flex-shrink: 0;
}
.panel {
  padding: 24px;
  margin-bottom: 20px;
  border: 1px solid var(--border);
  border-radius: 16px;
  background: var(--surface);
}
.summary {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 20px;
}
.summary strong {
  font-size: 28px;
}
.summary h2 {
  color: var(--text-secondary);
  font-size: 14px;
}
.notice {
  padding: 16px;
  background: var(--accent-soft);
  border-radius: 12px;
  color: var(--text);
}
.legend,
.legend span {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--text-secondary);
}
.legend {
  gap: 16px;
}
.legend i {
  width: 10px;
  height: 10px;
  border-radius: 3px;
}
.target {
  background: var(--input-border);
}
.actual {
  background: var(--accent);
}
.chart-scroll,
.table-scroll {
  overflow-x: auto;
}
.chart {
  display: grid;
  grid-template-columns: repeat(12, minmax(40px, 1fr));
  gap: 10px;
  min-width: 620px;
}
.chart-column {
  text-align: center;
  font-size: 11px;
  color: var(--text-muted);
}
.bars {
  height: 160px;
  display: flex;
  gap: 4px;
  align-items: flex-end;
  justify-content: center;
  border-bottom: 1px solid var(--border);
  margin-bottom: 10px;
}
.bar {
  width: 14px;
  border-radius: 4px 4px 0 0;
}
table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
  white-space: nowrap;
}
th,
td {
  padding: 15px 12px;
  border-bottom: 1px solid var(--border);
  text-align: right;
}
th:first-child {
  text-align: left;
}
thead th {
  color: var(--text-secondary);
  font-weight: 500;
}
small {
  display: block;
  color: var(--text-muted);
  font-size: 11px;
  margin-top: 4px;
}
a {
  color: var(--accent);
}
.badge {
  padding: 5px 9px;
  background: var(--surface-soft);
  color: var(--text-secondary);
  border-radius: 6px;
  font-size: 12px;
}
.achieved {
  background: var(--success-soft);
  color: var(--success);
}
.exceeded {
  background: var(--danger-soft);
  color: var(--danger);
}
.in_progress {
  background: var(--accent-soft);
  color: var(--accent);
}
.notes {
  color: var(--text-secondary);
  font-size: 13px;
}
.notes ul {
  padding-left: 20px;
  line-height: 1.9;
}
@media (max-width: 900px) {
  .heading {
    align-items: flex-start;
    flex-direction: column;
  }
}
@media (max-width: 600px) {
  .summary {
    grid-template-columns: 1fr;
    gap: 0;
  }
  .panel {
    padding: 18px;
  }
  h1 {
    font-size: 22px;
  }
  .section-heading {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>
