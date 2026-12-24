<script setup>
import SectionTabs from '@/components/SectionTabs.vue'
import { onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import MonthSelector from '@/components/MonthSelector.vue'
import { RefreshCw } from '@lucide/vue'
import { getSavingsGuide } from '@/api/savings'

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
const money = (value) => (value == null ? '—' : `${Number(value).toLocaleString('ko-KR')}원`)
const types = { VARIABLE: '변동지출', FIXED: '고정지출' }
let request
let generation = 0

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
  loading.value = true
  request = new AbortController()
  try {
    const response = await getSavingsGuide(month.value, request.signal)
    if (generation === version) data.value = response.data.data
  } catch (err) {
    if (generation === version && err.code !== 'ERR_CANCELED') {
      error.value =
        err.response?.status === 404
          ? '절약 가이드 API가 반영되지 않았습니다. 백엔드를 다시 빌드하고 재시작해주세요.'
          : err.response?.status === 401
            ? '로그인이 만료되었습니다. 다시 로그인해주세요.'
            : err.response?.data?.message || '절약 가이드를 불러오지 못했습니다.'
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
  <main class="savings-page">
    <SectionTabs :month="month" />
    <header class="page-heading savings-heading">
      <div>
        <h1>맞춤형 절약 가이드</h1>
        <p>월 목표와 소비 기록을 바탕으로 조정할 항목을 찾아보세요.</p>
      </div>
      <div class="month-controls">
        <MonthSelector v-model="month" label="조회 월" />
        <button
          class="theme-toggle"
          type="button"
          :disabled="loading"
          aria-label="절약 가이드 새로고침"
          @click="load"
        >
          <RefreshCw :size="17" />
        </button>
      </div>
    </header>
    <p v-if="loading" class="panel" role="status">절약 가이드를 계산하고 있습니다.</p>
    <div v-else-if="error" class="panel error-message" role="alert">
      {{ error }} <button type="button" class="theme-toggle" @click="load">다시 시도</button>
    </div>
    <template v-else-if="data">
      <p class="period-note">
        {{
          data.periodState === 'IN_PROGRESS'
            ? '진행 중인 달은 현재까지 등록한 소비 기준이며, 최종 목표 달성 여부가 아닙니다.'
            : data.periodState === 'COMPLETED'
              ? '종료된 달의 등록된 거래를 기준으로 계산합니다. 권장 금액은 향후 소비 계획의 참고값입니다.'
              : '아직 시작되지 않은 달입니다. 실제 지출이 등록되면 가이드를 제공합니다.'
        }}
      </p>
      <div class="summary-grid">
        <section class="panel">
          <h2>월 목표 지출액</h2>
          <strong>{{ money(data.targetAmount) }}</strong>
          <p v-if="data.inheritedGoal">{{ data.goalSourceMonth }} 목표를 이어서 적용</p>
          <RouterLink :to="{ name: 'goals', query: { month } }">목표 관리</RouterLink>
        </section>
        <section class="panel">
          <h2>현재 순지출</h2>
          <strong>{{ money(data.totalAmount) }}</strong>
          <p>환불·취소 차감 후 금액</p>
        </section>
        <section class="panel">
          <h2>목표 초과 · 절약 필요 금액</h2>
          <strong>{{ money(data.requiredSaving) }}</strong>
          <p>순지출 − 월 목표 (0원 미만이면 0원)</p>
        </section>
      </div>

      <div v-if="data.status === 'MISSING_GOAL'" class="notice" role="status">
        이 달에 적용할 목표가 없습니다.
        <RouterLink :to="{ name: 'goals', query: { month } }">월 목표를 설정</RouterLink>하면 권장
        금액을 배분할 수 있습니다. 아래 순위와 검토 한도는 참고용입니다.
      </div>
      <div v-else-if="data.status === 'NO_EXPENSES'" class="notice" role="status">
        등록된 지출이 없어 절약할 항목이 없습니다.
        <RouterLink to="/expenses/upload">지출 등록하기</RouterLink>
      </div>
      <div v-else-if="data.status === 'WITHIN_GOAL'" class="notice" role="status">
        현재 등록된 순지출은 목표 범위 안에 있습니다. 추가 감축 권장액은 0원이며, 아래 항목은 향후
        소비 계획의 참고 순위입니다.
      </div>
      <div v-else class="notice" :class="{ shortage: data.uncoveredAmount > 0 }" role="status">
        <p>
          권장 절약액 합계 <strong>{{ money(data.recommendedSaving) }}</strong>
        </p>
        <p v-if="data.uncoveredAmount > 0">
          목표까지 <strong>{{ money(data.uncoveredAmount) }}</strong>가 더 필요하지만, 자동 추천
          범위를 넘어섭니다. 필수 지출을 무리하게 줄이지 말고 실제 조정 가능 여부와 목표를 다시
          검토해주세요.
        </p>
        <p v-else>
          추천 항목을 모두 조정할 경우 목표 초과분을 충당하는 계산입니다. 실제 절약 가능 여부는 직접
          확인해주세요.
        </p>
      </div>
      <p class="policy-note">
        추천 금액은 서비스 규칙에 따른 검토안입니다. 절약을 보장하지 않으며 필수 지출·사용자
        정의·미분류 항목은 자동 감축에서 제외합니다. 이미 결제한 금액이 자동으로 줄어들지는
        않습니다.
      </p>
      <p v-if="!data.hasPreviousData" class="policy-note">
        전월 기록이 없어 이번 달 금액과 지출 유형으로 우선순위를 계산했습니다.
      </p>

      <section class="panel recommendation-panel">
        <h2>절약 우선순위와 카테고리별 가이드</h2>
        <p class="section-description">
          변동지출을 먼저 검토하고 구독 고정지출은 그 다음에 배정합니다. 각 유형 안에서는 지출 비중
          70% + 전월 증가율 30%로 순위를 정합니다.
        </p>
        <p v-if="!data.recommendations.length" class="empty">
          자동 추천 기준에 해당하는 조정 항목이 없습니다. 아래 제외 항목과 분류를 확인해주세요.
        </p>
        <ol v-else class="recommendations">
          <li v-for="item in data.recommendations" :key="`${item.categoryId}-${item.spendingType}`">
            <div class="recommendation-heading">
              <span class="rank">{{ item.rank }}</span>
              <div>
                <h3>{{ item.parentName }} / {{ item.categoryName }}</h3>
                <span class="tag">{{ types[item.spendingType] }}</span>
              </div>
            </div>
            <dl>
              <div>
                <dt>분석 대상 금액</dt>
                <dd>{{ money(item.spendingAmount) }}</dd>
              </div>
              <div>
                <dt>규칙상 검토 한도 ({{ item.reductionPercent }}%)</dt>
                <dd>{{ money(item.capacity) }}</dd>
              </div>
              <div>
                <dt>권장 절약 금액</dt>
                <dd class="recommended-amount">{{ money(item.recommendedAmount) }}</dd>
              </div>
            </dl>
            <p>{{ item.advice }}</p>
            <details>
              <summary>우선순위 근거 · 점수 {{ item.priorityScore }}</summary>
              <p>{{ item.reason }}</p>
              <p>
                전월 증가율:
                {{
                  item.changePercent == null
                    ? '비교 자료 없음 또는 전월 순액 0원 이하'
                    : item.changePercent + '%'
                }}
              </p>
            </details>
          </li>
        </ol>
      </section>

      <section class="panel policy-panel">
        <details>
          <summary>자동 추천에서 제외한 항목 ({{ data.excluded.length }})</summary>
          <ul v-if="data.excluded.length" class="excluded-list">
            <li v-for="item in data.excluded" :key="`${item.categoryId}-${item.parentName}`">
              <strong
                >{{ item.parentName }} / {{ item.categoryName }} · {{ money(item.amount) }}</strong
              >
              <p>{{ item.reason }}</p>
            </li>
          </ul>
          <p v-else>제외된 항목이 없습니다.</p>
        </details>
      </section>
      <section class="panel policy-panel">
        <details>
          <summary>적용한 추천 기준 · {{ data.policyVersion }}</summary>
          <p>
            기본 카테고리에만 적용하는 초기 서비스 규칙입니다. 필수 소비 여부와 구독 해지 조건을
            직접 확인해주세요. 미분류 금액에는 감축률을 적용하지 않습니다.
          </p>
          <p>
            전월 증가율은 0~100% 범위만 점수에 반영하며, 전월 정보가 없으면 증가 가중치는 0입니다.
            권장액은 우선순위대로 필요 금액까지만 배분하고 원 미만은 버립니다.
          </p>
          <div class="rules-scroll" tabindex="0" aria-label="추천 규칙 표 가로 스크롤">
            <table>
              <caption>
                변동/고정은 카테고리 기본값이 아닌 저장된 거래·상품의 지출 유형입니다.
              </caption>
              <thead>
                <tr>
                  <th>항목</th>
                  <th>변동</th>
                  <th>고정</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="rule in data.rules" :key="`${rule.parentName}-${rule.categoryName}`">
                  <th scope="row">{{ rule.parentName }} / {{ rule.categoryName }}</th>
                  <td>{{ rule.variablePercent }}%</td>
                  <td>{{ rule.fixedPercent }}%</td>
                </tr>
              </tbody>
            </table>
          </div>
        </details>
      </section>
      <RouterLink :to="{ name: 'consumption-analysis', query: { month } }" class="analysis-link"
        >이 달의 소비 분석 확인 →</RouterLink
      >
      <RouterLink :to="{ name: 'monthly-report', query: { month } }" class="report-link"
        >월별 리포트로 모아보기 →</RouterLink
      >
    </template>
  </main>
</template>

<style scoped>
.report-link {
  display: inline-block;
  margin-top: 24px;
  margin-left: 18px;
  font-size: 14px;
}
.savings-page {
  min-width: 0;
}
.savings-heading,
.month-controls {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}
.month-controls {
  flex-shrink: 0;
}
.period-note,
.policy-note,
.section-description {
  font-size: 13px;
  color: var(--text-muted);
  line-height: 1.8;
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
  margin: 0 0 20px;
}
.summary-grid strong {
  display: block;
  font-size: clamp(22px, 2.5vw, 32px);
  overflow-wrap: anywhere;
}
.summary-grid p,
.summary-grid a {
  font-size: 12px;
  color: var(--text-muted);
}
.summary-grid a {
  color: var(--accent);
}
.notice {
  padding: 18px 22px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--accent-soft);
  color: var(--text);
  font-size: 14px;
}
.notice p {
  margin: 6px 0;
}
.shortage {
  background: var(--warning-soft);
  border-color: var(--warning-border);
  color: var(--warning);
}
.recommendation-panel,
.policy-panel {
  margin-top: 24px;
}
.recommendation-panel h2 {
  margin: 0;
}
.recommendations {
  list-style: none;
  padding: 0;
  margin: 24px 0 0;
  display: grid;
  gap: 18px;
}
.recommendations > li {
  padding: 22px;
  border: 1px solid var(--border);
  border-radius: 10px;
}
.recommendation-heading {
  display: flex;
  align-items: center;
  gap: 14px;
}
.rank {
  display: grid;
  place-items: center;
  min-width: 34px;
  height: 34px;
  background: var(--accent-soft);
  border-radius: 8px;
  color: var(--accent);
  font-weight: 700;
}
.recommendation-heading h3 {
  margin: 0 0 5px;
  font-size: 16px;
}
.tag {
  color: var(--text-muted);
  font-size: 12px;
}
dl {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
  padding: 18px;
  background: var(--surface-soft);
  border-radius: 8px;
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
.recommended-amount {
  color: var(--accent);
}
.recommendations p,
details p,
.excluded-list p {
  color: var(--text-secondary);
  font-size: 13px;
}
summary {
  cursor: pointer;
  color: var(--text-secondary);
  font-size: 13px;
}
.empty {
  text-align: center;
  padding: 24px 0;
  color: var(--text-muted);
}
.excluded-list {
  list-style: none;
  padding: 0;
}
.excluded-list li {
  padding: 14px 0;
  border-bottom: 1px solid var(--border);
}
.excluded-list strong {
  font-size: 13px;
}
.rules-scroll {
  overflow-x: auto;
}
table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}
th,
td {
  text-align: left;
  padding: 12px;
  border-bottom: 1px solid var(--border);
}
caption {
  text-align: left;
  color: var(--text-muted);
  font-size: 12px;
  margin: 12px 0;
}
.analysis-link {
  display: inline-block;
  margin-top: 24px;
  font-size: 14px;
}
@media (max-width: 1000px) {
  .savings-heading {
    align-items: start;
    flex-direction: column;
  }
  .summary-grid {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 600px) {
  .month-controls {
    flex-wrap: wrap;
  }
  dl {
    grid-template-columns: 1fr;
  }
  .recommendations > li {
    padding: 16px;
  }
}
</style>
