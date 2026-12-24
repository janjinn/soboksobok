<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowRight, ReceiptText, Target, Wallet } from '@lucide/vue'
import { useAuthStore } from '@/stores/auth'
import MonthSelector from '@/components/MonthSelector.vue'
import { getDashboardSummary, getDashboardCategories } from '@/api/dashboard'
import { getRecentExpenses } from '@/api/expense'
import { useDashboardData } from '@/composables/useDashboardData'
import { useThemeStore } from '@/stores/theme'
import { coloredCategories, topCategories } from '@/utils/consumptionCharts'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const today = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
}).format(new Date())
const month = computed({
  get() {
    const value = route.query.month
    return typeof value === 'string' &&
      /^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(value) &&
      value < '9999-01'
      ? value
      : today
  },
  set(value) {
    router.replace({ name: 'home', query: { ...route.query, month: value } })
  },
})
const summary = useDashboardData(getDashboardSummary, month)
const categories = useDashboardData(getDashboardCategories, month)
// 최근 등록은 거래 월과 관계없이 등록일 기준 5건이다.
const recent = useDashboardData(getRecentExpenses)
const totals = computed(() => summary.data)
const theme = useThemeStore()
const top = computed(() => coloredCategories(topCategories(categories.data ?? []), theme.mode))
const money = (v) => (v == null ? '—' : Math.abs(v).toLocaleString('ko-KR') + '원')
const signed = (v) => (v < 0 ? '−' : '') + money(v)
const monthLabel = (value) => Number(value.slice(5)) + '월'
const comparison = computed(() => {
  const { changeAmount, changePercent } = totals.value
  if (changePercent == null) return '전월 순지출이 0원 이하라 증감률을 계산할 수 없어요.'
  if (!changeAmount) return '전월과 동일'
  return '전월 대비 ' + Math.abs(changePercent) + '% ' + (changeAmount > 0 ? '증가' : '감소')
})
const types = { PAYMENT: '결제', REFUND: '환불', CANCEL: '취소' }
</script>

<template>
  <main class="dashboard">
    <header class="page-heading">
      <div>
        <h1>홈 대시보드</h1>
        <p>{{ auth.user?.loginId }}님, 선택한 달의 지출과 예산을 한눈에 살펴보세요.</p>
      </div>
      <MonthSelector v-model="month" label="대시보드 조회 월" />
    </header>

    <div v-if="summary.error" class="panel notice" role="alert">
      요약 정보를 불러오지 못했어요. <button @click="summary.retry">다시 시도</button>
    </div>
    <div v-else-if="!totals" class="panel notice" role="status">요약을 불러오고 있어요.</div>
    <div v-else class="metrics" aria-live="polite">
      <section class="panel metric-card metric-spend">
        <h2>
          <ReceiptText :size="16" aria-hidden="true" />
          {{ month === today ? '이번 달' : monthLabel(month) }} 순지출 ·
          {{ totals.transactionCount }}건
        </h2>
        <strong>{{ signed(totals.totalAmount) }}</strong>
        <RouterLink v-if="!totals.transactionCount" to="/expenses/manual"
          >지출 등록하기 →</RouterLink
        >
        <p :class="{ saved: totals.changeAmount < 0, over: totals.changeAmount > 0 }">
          {{ comparison }}
        </p>
        <small
          >전월 {{ signed(totals.previousAmount) }} · {{ totals.changeAmount > 0 ? '+' : ''
          }}{{ signed(totals.changeAmount) }}</small
        >
      </section>
      <section class="panel metric-card metric-budget">
        <h2><Target :size="16" aria-hidden="true" /> 목표 예산</h2>
        <strong>{{ money(totals.targetAmount) }}</strong>
        <p v-if="totals.spendingRate != null">목표 대비 {{ totals.spendingRate }}% 사용</p>
        <p v-else>설정된 목표가 없어요.</p>
        <RouterLink :to="{ name: 'goals', query: { month } }">월별 목표 관리 →</RouterLink>
      </section>
      <section
        class="panel metric-card"
        :class="{
          'metric-negative': totals.remainingBudget < 0,
          'metric-positive': totals.remainingBudget != null && totals.remainingBudget >= 0,
        }"
      >
        <h2>
          <Wallet :size="16" aria-hidden="true" />{{
            totals.remainingBudget < 0 ? '초과 금액' : '남은 예산'
          }}
        </h2>
        <strong :class="{ over: totals.remainingBudget < 0 }">{{
          money(totals.remainingBudget)
        }}</strong>
        <p v-if="totals.spendingRate == null">목표를 설정하면 예산을 확인할 수 있어요.</p>
        <p v-else-if="totals.remainingBudget < 0" class="over">목표 예산 초과</p>
        <p v-else>예산의 {{ Number((100 - totals.spendingRate).toFixed(2)) }}% 남음</p>
        <RouterLink :to="{ name: 'monthly-report', query: { month } }">절약 리포트 →</RouterLink>
      </section>
    </div>

    <div class="insights">
      <section class="panel start-panel">
        <p class="eyebrow">나의 소비 기록</p>
        <h2>작은 지출부터, 소복소복.</h2>
        <p>영수증·카드 내역·결제 문자를 올리고<br />분석한 내용을 직접 확인해보세요.</p>
        <RouterLink to="/expenses/upload" class="primary-link"
          ><ReceiptText :size="18" aria-hidden="true" />지출 등록하기</RouterLink
        >
      </section>
      <section class="panel process-panel">
        <h2>지출 등록은 이렇게</h2>
        <ol>
          <li>
            <span>01</span>
            <div>
              <strong>이미지 선택</strong>
              <p>거래 정보가 보이도록 선명하게 올려주세요.</p>
            </div>
          </li>
          <li>
            <span>02</span>
            <div>
              <strong>AI 분석 결과 확인</strong>
              <p>금액·상품·카테고리를 확인하고 수정해요.</p>
            </div>
          </li>
          <li>
            <span>03</span>
            <div>
              <strong>확인 후 저장</strong>
              <p>원본과 비교한 뒤 지출을 확정해요.</p>
            </div>
          </li>
        </ol>
      </section>
    </div>
    <div class="home-bottom">
      <section class="panel">
        <div class="row">
          <h2>상위 지출 카테고리</h2>
          <RouterLink :to="{ name: 'consumption-analysis', query: { month } }"
            >소비 분석 <ArrowRight :size="14"
          /></RouterLink>
        </div>
        <small>{{ monthLabel(month) }} 순지출 기준 · 4위까지</small>
        <p v-if="categories.error" class="notice" role="alert">
          분류를 불러오지 못했어요. <button @click="categories.retry">다시 시도</button>
        </p>
        <p v-else-if="!categories.data" class="notice" role="status">카테고리 조회 중…</p>
        <p v-else-if="!top.length" class="notice">순지출이 있는 카테고리가 없어요.</p>
        <ol v-else class="categories">
          <li v-for="item in top" :key="item.categoryId">
            <span class="rank">{{ item.spendingRank }}위</span>
            <div>
              <div class="row">
                <b>{{ item.categoryName }}</b>
                <span
                  >{{ money(item.amount) }}
                  <small v-if="item.sharePercent != null">{{ item.sharePercent }}%</small></span
                >
              </div>
              <div v-if="item.sharePercent != null" class="track" aria-hidden="true">
                <div :style="{ width: item.sharePercent + '%', backgroundColor: item.color }"></div>
              </div>
            </div>
          </li>
        </ol>
      </section>
      <section class="panel recent">
        <div class="row">
          <h2>최근 거래</h2>
          <RouterLink :to="{ name: 'expense-tags', query: { month } }"
            >지출 내역 <ArrowRight :size="14"
          /></RouterLink>
        </div>
        <small>전체 기간 · 최근 등록순 5건</small>
        <p v-if="recent.error" class="notice" role="alert">
          거래를 불러오지 못했어요. <button @click="recent.retry">다시 시도</button>
        </p>
        <p v-else-if="!recent.data" class="notice" role="status">최근 거래 조회 중…</p>
        <p v-else-if="!recent.data.length" class="notice">
          아직 등록된 거래가 없어요. <RouterLink to="/expenses/upload">지출 등록하기 →</RouterLink>
        </p>
        <ul v-else>
          <li v-for="item in recent.data" :key="item.expenseId">
            <RouterLink
              :to="{
                name: 'expense-tags',
                query: { month: item.spentAt.slice(0, 7), expenseId: item.expenseId },
              }"
            >
              <b>{{ item.merchantName }}</b>
              <span
                >{{ item.categoryName || (item.itemCount ? '상품별 분류' : '기타') }} ·
                {{ types[item.transactionType] }} · {{ item.spentAt.slice(0, 10) }}</span
              >
              <b :class="{ saved: item.transactionType !== 'PAYMENT' }"
                >{{ item.transactionType === 'PAYMENT' ? '' : '−' }}{{ money(item.totalAmount) }}</b
              >
            </RouterLink>
          </li>
        </ul>
      </section>
    </div>
  </main>
</template>

<style scoped>
.dashboard {
  display: grid;
  gap: 24px;
  max-width: 1440px;
  margin: auto;
  grid-template-columns: minmax(0, 1fr);
  font-variant-numeric: tabular-nums;
}
.page-heading,
.row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.page-heading {
  margin: 0 0 4px;
  align-items: flex-start;
}
h1 {
  font-size: 32px;
}
h2,
p,
ul,
ol {
  margin: 0;
}
ul,
ol {
  padding: 0;
  list-style: none;
}
a:where(:not(.primary-link)),
.notice button {
  color: var(--accent);
  font-weight: 600;
  text-decoration: none;
  font-size: 13px;
  display: inline-flex;
  align-items: center;
  gap: 5px;
}
a:where(:not(.primary-link)):hover,
.notice button:hover {
  text-decoration: underline;
}
.metrics,
.insights,
.home-bottom {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 24px;
}
.panel {
  padding: 20px 24px;
  border-radius: 12px;
  overflow-wrap: anywhere;
}
.metrics h2,
small,
.metrics p,
.recent li span,
.notice {
  color: var(--text-muted);
  font-size: 13px;
  font-weight: 400;
}
.metrics h2 {
  display: flex;
  align-items: center;
  gap: 6px;
  font-weight: 600;
  font-size: 14px;
}
.metrics strong {
  display: block;
  font-size: clamp(21px, 1.8vw, 28px);
  letter-spacing: -0.035em;
  margin: 8px 0 4px;
}
.metrics small,
.metrics a {
  margin-top: 3px;
  display: block;
}
.metrics .over {
  color: var(--danger);
}
.dashboard .saved {
  color: var(--success);
}
.insights,
.home-bottom {
  grid-template-columns: minmax(310px, 1fr) minmax(0, 1.45fr);
}
.notice {
  padding: 36px 0;
  text-align: center;
}
.notice button {
  background: none;
  border: 0;
}
.categories {
  margin-top: 22px;
  display: grid;
  gap: 20px;
  font-size: 14px;
}
.categories li {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 12px;
  align-items: center;
}
.rank {
  font-weight: 700;
  color: var(--accent);
}
.categories .row {
  gap: 4px 10px;
}
.categories .row span {
  font-weight: 600;
  font-size: 13px;
}
.track {
  height: 7px;
  border-radius: 6px;
  background: var(--page);
  margin-top: 7px;
}
.track div {
  height: 100%;
  border-radius: inherit;
}
.categories small {
  margin-left: 6px;
}
.recent ul {
  margin-top: 10px;
}
.recent li + li {
  border-top: 1px solid var(--border);
}
.recent li a {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  padding: 9px 4px;
  font-size: 14px;
  color: inherit;
  gap: 2px 10px;
}
.recent li span {
  grid-column: 1/-1;
  grid-row: 2;
}
.recent li a:hover {
  background: var(--surface-soft);
  text-decoration: none;
}
.recent b {
  font-weight: 600;
}
.eyebrow {
  color: var(--accent);
  font-size: 12px;
  font-weight: 700;
}
.start-panel h2 {
  font-size: clamp(20px, 2vw, 26px);
  margin: 16px 0 10px;
}
.start-panel > p:not(.eyebrow) {
  color: var(--text-muted);
  font-size: 14px;
}
.start-panel .primary-link {
  margin-top: 20px;
}
.process-panel ol {
  list-style: none;
  padding: 0;
  margin: 18px 0 0;
}
.process-panel li {
  display: flex;
  align-items: start;
  gap: 15px;
  margin-top: 16px;
}
.process-panel li > span {
  font-size: 12px;
  background: var(--accent-soft);
  color: var(--accent);
  padding: 6px 9px;
  border-radius: 7px;
}
.process-panel strong {
  font-size: 14px;
}
.process-panel li p {
  font-size: 12px;
  color: var(--text-muted);
  margin: 3px 0;
}
@media (max-width: 1100px) {
  .metrics,
  .insights,
  .home-bottom,
  .dashboard {
    gap: 16px;
  }
  .panel {
    padding: 18px;
  }
}
@media (max-width: 940px) {
  .insights,
  .home-bottom {
    grid-template-columns: minmax(0, 1fr);
  }
  .metrics {
    gap: 10px;
  }
  .metrics .panel {
    padding: 14px;
  }
}
@media (max-width: 640px) {
  .page-heading {
    flex-direction: column;
  }
  h1 {
    font-size: 26px;
  }
  .metrics {
    grid-template-columns: 1fr;
  }
  .metrics .panel {
    display: grid;
    grid-template-columns: 1fr auto;
    align-items: center;
    gap: 4px 10px;
    padding: 14px 18px;
  }
  .metrics strong {
    margin: 0;
    max-width: 55vw;
    text-align: right;
  }
  .metrics p {
    grid-column: 1/-1;
  }
  .metrics a,
  .metrics small {
    grid-column: 1/-1;
    margin: 0;
  }
  .recent li a {
    grid-template-columns: minmax(0, 1fr) auto;
    gap: 2px 6px;
  }
  .recent li span {
    grid-row: 2;
    grid-column: 1/-1;
  }
  .recent li b:last-child {
    max-width: 42vw;
  }
}
</style>
