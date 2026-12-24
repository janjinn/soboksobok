<script setup>
import SectionTabs from '@/components/SectionTabs.vue'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import MonthSelector from '@/components/MonthSelector.vue'
import { RefreshCw } from '@lucide/vue'
import { getMonthlyReport } from '@/api/reports'
import CategoryPieChart from '@/components/CategoryPieChart.vue'

const today = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
}).format(new Date())
const requestedMonth = useRoute().query.month
const validMonth = (value) =>
  typeof value === 'string' && /^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(value) && value < '9999-01'
const month = ref(validMonth(requestedMonth) ? requestedMonth : today)
const data = ref(null)
const loading = ref(false)
const error = ref('')
const selectedCategory = ref('')
const money = (value) => (value == null ? '—' : `${Number(value).toLocaleString('ko-KR')}원`)
const percent = (value) =>
  value == null ? '계산 제외' : `${Number(value).toLocaleString('ko-KR')}%`
const delta = (value) => (value == null ? '비교 불가' : `${value > 0 ? '+' : ''}${money(value)}`)
const rate = (value) =>
  value == null ? '비교 불가' : `${value > 0 ? '+' : ''}${Number(value).toLocaleString('ko-KR')}%`
const keyOf = (category) => String(category.categoryId ?? 'unclassified')
const types = { FIXED: '고정지출', VARIABLE: '변동지출', UNCLASSIFIED: '미분류 지출' }
const selected = computed(() =>
  data.value?.analysis.categories.find((category) => keyOf(category) === selectedCategory.value),
)
const suggestions = computed(() => data.value?.savings.recommendations.slice(0, 5) || [])
let request
let generation = 0

async function load() {
  const version = ++generation
  request?.abort()
  data.value = null
  selectedCategory.value = ''
  error.value = ''
  if (!validMonth(month.value)) {
    loading.value = false
    error.value = '조회할 연도와 월을 선택해주세요.'
    return
  }
  loading.value = true
  request = new AbortController()
  try {
    const response = await getMonthlyReport(month.value, request.signal)
    if (generation === version) data.value = response.data.data
  } catch (err) {
    if (generation === version && err.code !== 'ERR_CANCELED') {
      error.value =
        err.response?.status === 404
          ? '월별 리포트 API가 반영되지 않았습니다. 백엔드를 다시 빌드하고 재시작해주세요.'
          : err.response?.status === 401
            ? '로그인이 만료되었습니다. 다시 로그인해주세요.'
            : err.response?.data?.message || '월별 리포트를 불러오지 못했습니다.'
    }
  } finally {
    if (generation === version) loading.value = false
  }
}
watch(month, load, { immediate: true })
onBeforeUnmount(() => {
  generation++
  request?.abort()
})
</script>

<template>
  <main class="report-page">
    <SectionTabs :month="month" />
    <header class="page-heading report-heading">
      <div>
        <h1>월별 맞춤형 소비 리포트</h1>
        <p>한 달의 소비 기록과 나에게 맞는 절약 제안을 함께 확인하세요.</p>
      </div>
      <div class="month-controls">
        <MonthSelector v-model="month" label="리포트 월" />
        <button
          type="button"
          class="theme-toggle"
          :disabled="loading"
          aria-label="리포트 새로고침"
          @click="load"
        >
          <RefreshCw :size="17" />
        </button>
      </div>
    </header>
    <p class="performance-link">
      <RouterLink :to="{ name: 'goal-performance', query: { month } }"
        >월별 목표 달성 추이 확인 →</RouterLink
      >
    </p>
    <p v-if="loading" class="panel" role="status">월별 리포트를 만들고 있습니다.</p>
    <div v-else-if="error" class="panel error-message" role="alert">
      {{ error }} <button type="button" class="theme-toggle" @click="load">다시 시도</button>
    </div>
    <template v-else-if="data">
      <section class="panel report-intro">
        <div class="intro-heading">
          <h2>{{ data.title }}</h2>
          <span class="period-badge">{{
            data.savings.periodState === 'IN_PROGRESS'
              ? '진행 중'
              : data.savings.periodState === 'COMPLETED'
                ? '종료된 월'
                : '예정 월'
          }}</span>
        </div>
        <p class="generated">
          {{ data.generatedAt.replace('T', ' ').slice(0, 19) }} 한국 시간 기준 조회
        </p>
        <ul>
          <li v-for="line in data.summaryLines" :key="line">{{ line }}</li>
        </ul>
      </section>
      <div class="summary-grid">
        <section class="panel">
          <h2>순지출</h2>
          <strong>{{ money(data.overview.totalAmount) }}</strong>
          <p>환불·취소 반영</p>
        </section>
        <section class="panel">
          <h2>목표 예산</h2>
          <strong>{{ money(data.overview.targetAmount) }}</strong>
          <p v-if="data.savings.inheritedGoal">{{ data.savings.goalSourceMonth }} 목표 승계</p>
          <RouterLink :to="{ name: 'goals', query: { month } }">목표 확인·수정</RouterLink>
        </section>
        <section class="panel">
          <h2>남은 목표 예산</h2>
          <strong>{{ money(data.overview.remainingBudget) }}</strong>
          <p>
            {{
              data.overview.spendingRate == null
                ? '목표를 설정하면 사용률을 확인할 수 있어요.'
                : `목표 대비 ${data.overview.spendingRate}% 사용`
            }}
          </p>
        </section>
      </div>
      <p v-if="!data.analysis.hasCurrentData" class="notice" role="status">
        이 달에 등록된 거래가 없습니다. <RouterLink to="/expenses/upload">지출 등록하기</RouterLink>
      </p>

      <section v-if="data.analysis.hasPreviousData" class="panel comparison">
        <h2>전월과 비교</h2>
        <div>
          <span
            >전월 순지출 <strong>{{ money(data.analysis.previousTotalAmount) }}</strong></span
          ><span
            >증감액 <strong>{{ delta(data.analysis.changeAmount) }}</strong></span
          ><span
            >증감률 <strong>{{ rate(data.analysis.changePercent) }}</strong></span
          >
        </div>
        <p v-if="data.analysis.changePercent == null" class="section-note">
          전월 순액이 0원 이하이면 증감률을 계산하지 않습니다.
        </p>
      </section>

      <section class="panel categories">
        <h2>카테고리별 소비</h2>
        <CategoryPieChart
          v-if="data.analysis.hasCurrentData"
          :categories="data.analysis.categories"
          :total-amount="data.analysis.totalAmount"
          @select="selectedCategory = $event"
        />
        <p v-if="!data.analysis.categories.length" class="empty">
          분석할 카테고리별 거래가 없습니다.
        </p>
        <div v-else class="table-scroll" tabindex="0" aria-label="카테고리 요약 표 가로 스크롤">
          <table>
            <caption>
              카테고리를 선택하면 하위 항목을 볼 수 있습니다. 비중을 계산할 수 없는 경우 금액만
              표시합니다.
            </caption>
            <thead>
              <tr>
                <th scope="col">카테고리</th>
                <th scope="col">순지출</th>
                <th scope="col">비중</th>
                <th v-if="data.analysis.hasPreviousData" scope="col">전월 대비</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="category in data.analysis.categories" :key="keyOf(category)">
                <th scope="row">
                  <button
                    type="button"
                    class="category-button"
                    :aria-expanded="selectedCategory === keyOf(category)"
                    @click="
                      selectedCategory = selectedCategory === keyOf(category) ? '' : keyOf(category)
                    "
                  >
                    {{ category.categoryName }}
                  </button>
                </th>
                <td>{{ money(category.amount) }}</td>
                <td>{{ percent(category.sharePercent) }}</td>
                <td v-if="data.analysis.hasPreviousData">
                  {{ delta(category.changeAmount)
                  }}<small>{{ rate(category.changePercent) }}</small>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <section
          v-if="selected"
          class="subcategory-panel"
          :aria-label="selected.categoryName + ' 하위 분석'"
        >
          <h3>{{ selected.categoryName }} · 하위 항목</h3>
          <ul>
            <li v-for="child in selected.children" :key="keyOf(child)">
              <span>{{ child.categoryName }}</span><span
                >{{ money(child.amount)
                }}<small>상위 내 비중 {{ percent(child.sharePercent) }}</small></span
              >
            </li>
          </ul>
        </section>
        <RouterLink :to="{ name: 'consumption-analysis', query: { month } }" class="detail-link"
          >소비 패턴 전체 분석 →</RouterLink
        >
      </section>

      <section class="panel spending-types">
        <h2>고정·변동 지출</h2>
        <p class="section-note">거래·상품에 저장된 소비 유형 기준입니다.</p>
        <div class="type-grid">
          <article v-for="type in data.analysis.spendingTypes" :key="type.spendingType">
            <h3>{{ types[type.spendingType] || type.spendingType }}</h3>
            <strong>{{ money(type.amount) }}</strong>
            <p>비중 {{ percent(type.sharePercent) }}</p>
            <p v-if="data.analysis.hasPreviousData">
              전월 대비 {{ delta(type.changeAmount) }} / {{ rate(type.changePercent) }}
            </p>
          </article>
        </div>
      </section>

      <section class="panel savings-section">
        <h2>맞춤형 절약 제안</h2>
        <p v-if="data.savings.status === 'MISSING_GOAL'" class="notice">
          월 목표가 없어 절약 필요 금액을 계산하지 않았습니다.
          <RouterLink :to="{ name: 'goals', query: { month } }">목표 설정하기</RouterLink>
        </p>
        <p v-else-if="data.savings.status === 'NO_EXPENSES'" class="notice">
          지출이 등록되면 절약 제안을 제공합니다.
        </p>
        <p v-else-if="data.savings.requiredSaving === 0" class="notice">
          현재 등록된 소비는 목표 범위 안에 있습니다. 추가 감축 권장액은 0원입니다.
        </p>
        <template v-else>
          <dl class="savings-totals">
            <div>
              <dt>절약 필요 금액</dt>
              <dd>{{ money(data.savings.requiredSaving) }}</dd>
            </div>
            <div>
              <dt>권장 절약액 합계</dt>
              <dd>{{ money(data.savings.recommendedSaving) }}</dd>
            </div>
            <div>
              <dt>추가 검토가 필요한 부족분</dt>
              <dd>{{ money(data.savings.uncoveredAmount) }}</dd>
            </div>
          </dl>
          <p v-if="data.savings.uncoveredAmount > 0" class="notice shortage">
            추천 범위만으로 목표에 도달하기 어렵습니다. 필수 지출을 무리하게 줄이지 말고 실제 조정
            가능 여부와 목표를 검토해주세요.
          </p>
          <p v-if="!suggestions.length" class="empty">자동 조정 기준에 해당하는 항목이 없습니다.</p>
          <ol v-else class="suggestions">
            <li v-for="item in suggestions" :key="`${item.categoryId}-${item.spendingType}`">
              <div>
                <strong>{{ item.rank }}. {{ item.parentName }} / {{ item.categoryName }}</strong
                ><span
                  >{{ types[item.spendingType] }} · 권장 {{ money(item.recommendedAmount) }}</span
                >
              </div>
              <p>{{ item.advice }}</p>
            </li>
          </ol>
          <p v-if="data.savings.recommendations.length > 5" class="section-note">
            상위 5개를 표시합니다. 전체 순위는 절약 가이드에서 확인하세요.
          </p>
        </template>
        <p class="section-note">
          서비스의 규칙 기반 검토안으로 절약을 보장하지 않습니다. 이미 결제된 금액을 바꾸지 않으며
          필수·사용자 정의·미분류 소비는 자동 감축에서 제외합니다.
        </p>
        <RouterLink :to="{ name: 'savings-guide', query: { month } }" class="detail-link"
          >절약 가이드·추천 기준 자세히 보기 →</RouterLink
        >
      </section>
      <p class="report-footer">
        조회할 때마다 등록된 거래와 목표로 다시 계산합니다. 거래 수정·환불·목표 변경 후에는 리포트를
        새로고침해주세요.
      </p>
    </template>
  </main>
</template>

<style scoped>
.performance-link {
  margin: 16px 0;
  font-size: 13px;
}
.performance-link a {
  color: var(--accent);
}
.report-page {
  min-width: 0;
}
.report-heading,
.month-controls,
.intro-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.month-controls {
  flex-shrink: 0;
}
.report-intro h2 {
  margin: 0;
  font-size: 22px;
}
.period-badge {
  background: var(--accent-soft);
  color: var(--accent);
  padding: 6px 12px;
  border-radius: 8px;
  white-space: nowrap;
  font-size: 12px;
}
.generated,
.section-note,
.report-footer {
  color: var(--text-muted);
  font-size: 12px;
  line-height: 1.8;
}
.report-intro ul {
  padding-left: 20px;
  color: var(--text-secondary);
  font-size: 14px;
  line-height: 1.9;
}
.summary-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 20px;
  margin: 24px 0;
}
.summary-grid h2 {
  font-size: 14px;
  color: var(--text-secondary);
  margin: 0 0 18px;
}
.summary-grid strong {
  display: block;
  font-size: clamp(23px, 2.5vw, 34px);
  overflow-wrap: anywhere;
}
.summary-grid p,
.summary-grid a {
  font-size: 12px;
}
.summary-grid p {
  color: var(--text-muted);
}
.comparison,
.categories,
.spending-types,
.savings-section {
  margin-top: 24px;
}
.comparison h2,
.categories h2,
.spending-types h2,
.savings-section h2 {
  margin: 0 0 16px;
}
.comparison > div {
  display: flex;
  flex-wrap: wrap;
  gap: 16px 40px;
  color: var(--text-secondary);
  font-size: 13px;
}
.comparison strong {
  display: block;
  font-size: 20px;
  color: var(--text);
  margin-top: 7px;
}
.notice {
  padding: 14px 18px;
  background: var(--surface-soft);
  border-radius: 8px;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.8;
}
.shortage {
  color: var(--warning);
  background: var(--warning-soft);
}
.empty {
  padding: 28px 0;
  color: var(--text-muted);
  text-align: center;
  font-size: 14px;
}
.table-scroll {
  overflow-x: auto;
}
table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}
caption {
  color: var(--text-muted);
  font-size: 12px;
  text-align: left;
  padding-bottom: 14px;
}
th,
td {
  padding: 13px 12px;
  border-bottom: 1px solid var(--border);
  text-align: right;
  white-space: nowrap;
}
th:first-child {
  text-align: left;
}
thead th {
  font-weight: 500;
  color: var(--text-secondary);
  background: var(--surface-soft);
}
td small {
  display: block;
  color: var(--text-muted);
}
.category-button {
  border: 0;
  background: none;
  color: var(--accent);
  text-align: left;
  padding: 5px 0;
  font-weight: 600;
}
.subcategory-panel {
  background: var(--surface-soft);
  padding: 18px;
  margin-top: 20px;
  border-radius: 8px;
}
.subcategory-panel h3 {
  font-size: 14px;
  margin: 0 0 12px;
}
.subcategory-panel ul {
  list-style: none;
  padding: 0;
  margin: 0;
}
.subcategory-panel li {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  padding: 10px 0;
  border-bottom: 1px solid var(--border);
  font-size: 13px;
}
.subcategory-panel li span:last-child {
  text-align: right;
}
.subcategory-panel small {
  display: block;
  color: var(--text-muted);
}
.detail-link {
  display: inline-block;
  margin-top: 20px;
  font-size: 13px;
}
.type-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
  gap: 18px;
}
.type-grid article {
  padding: 18px;
  border: 1px solid var(--border);
  border-radius: 10px;
}
.type-grid h3 {
  font-size: 14px;
  margin: 0 0 12px;
}
.type-grid strong {
  font-size: 23px;
}
.type-grid p {
  color: var(--text-muted);
  font-size: 12px;
}
.savings-totals {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
  padding: 18px;
  border-radius: 8px;
  background: var(--surface-soft);
}
dt {
  color: var(--text-muted);
  font-size: 12px;
}
dd {
  margin: 7px 0 0;
  font-weight: 600;
  overflow-wrap: anywhere;
}
.suggestions {
  list-style: none;
  padding: 0;
  margin: 20px 0;
}
.suggestions li {
  padding: 18px 0;
  border-bottom: 1px solid var(--border);
}
.suggestions li > div {
  display: flex;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 14px;
}
.suggestions span {
  color: var(--accent);
}
.suggestions p {
  color: var(--text-secondary);
  font-size: 13px;
}
.report-footer {
  margin-top: 24px;
}
@media (max-width: 1000px) {
  .report-heading {
    flex-direction: column;
    align-items: start;
  }
  .summary-grid {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 600px) {
  .month-controls {
    flex-wrap: wrap;
  }
  .savings-totals {
    grid-template-columns: 1fr;
  }
  .intro-heading {
    align-items: start;
  }
}
</style>
