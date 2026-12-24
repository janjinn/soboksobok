<script setup>
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Sparkles, RefreshCw, Check, Snowflake, ArrowRight } from '@lucide/vue'
import MonthSelector from '@/components/MonthSelector.vue'
import SnowmanLoading from '@/components/SnowmanLoading.vue'
import CategoryPieChart from '@/components/CategoryPieChart.vue'
import { useSavingsReport } from '@/composables/useSavingsReport'

const today = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
}).format(new Date())
const requested = useRoute().query.month
const month = ref(
  typeof requested === 'string' &&
    /^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(requested) &&
    requested < '9999-01'
    ? requested
    : today,
)
const {
  baseline,
  job,
  savedReport,
  reportButtonLabel,
  data,
  loading,
  starting,
  answering,
  error,
  agentError,
  generationNotice,
  running,
  requiredDone,
  canReveal,
  showResult,
  currentQuestion,
  extraQuiz,
  load,
  reportAction,
  answer,
  reveal,
} = useSavingsReport(month)
const money = (value) => (value == null ? '—' : `${Number(value).toLocaleString('ko-KR')}원`)
const categories = computed(() => data.value?.analysis.categories.flatMap((p) => p.children) || [])
const categoryName = (id) =>
  categories.value.find((c) => c.categoryId === id)?.categoryName || '소비 항목'
const quizVisible = computed(() => !!job.value && !showResult.value)
const quizCardVisible = computed(
  () => currentQuestion.value && (!requiredDone.value || (extraQuiz.value && running.value)),
)
const rules = computed(() => data.value?.savings.recommendations || [])
const detailFor = (id) => job.value?.details?.find((detail) => detail.categoryId === id)
const comparisonFor = (id) =>
  job.value?.comparison?.categories?.find((detail) => detail.categoryId === id)
const feedbackSummaryFor = (id) => {
  const category = comparisonFor(id)
  if (category?.feedbackSummary) return category.feedbackSummary
  const counts = { SATISFIED: 0, REGRETTED: 0, ESSENTIAL: 0 }
  for (const feedback of category?.feedback || []) {
    if (Object.hasOwn(counts, feedback.choice))
      counts[feedback.choice] += Number(feedback.count) || 0
  }
  const total = Object.values(counts).reduce((sum, count) => sum + count, 0)
  if (!total) return { label: '아직 평가한 소비가 없습니다.' }
  const largest = Math.max(...Object.values(counts))
  const leaders = Object.entries(counts)
    .filter(([, count]) => count === largest)
    .map(([choice]) => choice)
  const names = { SATISFIED: '만족', REGRETTED: '후회', ESSENTIAL: '필수' }
  const label =
    leaders.length > 1
      ? leaders.map((choice) => names[choice]).join('과 ') + '로 평가한 소비 비율이 같습니다.'
      : {
          SATISFIED: '만족하는 소비가 많은 카테고리입니다.',
          REGRETTED: '후회하는 소비가 많은 카테고리입니다.',
          ESSENTIAL: '필수로 평가한 소비가 많은 카테고리입니다.',
        }[leaders[0]]
  return { label }
}
const timeSummary = (pattern) =>
  pattern?.times
    ?.slice(0, 2)
    .map((time) => `${time.label} ${time.count}회`)
    .join(' · ') || '비교할 결제 시간대 없음'
const feedbackLabels = { SATISFIED: '만족', REGRETTED: '후회', ESSENTIAL: '필수' }
const rankedScenarios = computed(() =>
  (job.value?.result?.simulations || [])
    .filter((s) => s.id !== 'COMBINED')
    .slice()
    .sort((a, b) => b.saving - a.saving),
)
const combinedScenario = computed(() =>
  job.value?.result?.simulations.find((s) => s.id === 'COMBINED'),
)
const choices = [
  { key: 'SATISFIED', emoji: '🙂', title: '만족', detail: '가치 있는 소비였어요' },
  { key: 'REGRETTED', emoji: '😕', title: '후회', detail: '다음에는 다시 생각할래요' },
  { key: 'ESSENTIAL', emoji: '🧾', title: '필수', detail: '꼭 필요한 지출이었어요' },
]
</script>

<template>
  <main class="savings-report-page">
    <header class="report-heading">
      <div>
        <span class="eyebrow">나의 소비에서, 다음 달의 여유로</span>
        <h1>절약 리포트</h1>
        <p>카테고리 분석부터 소비 시뮬레이션, 다음 달 실천 계획까지.</p>
      </div>
      <div class="controls">
        <MonthSelector v-model="month" label="리포트 월" highlight-expense-months /><button
          class="icon-button"
          :disabled="loading || starting || answering"
          aria-label="리포트 새로고침"
          @click="load"
        >
          <RefreshCw :size="18" />
        </button>
      </div>
    </header>
    <p v-if="loading" class="panel" role="status">선택한 달의 소비를 불러오고 있어요.</p>
    <div v-else-if="error" class="panel error-message" role="alert">
      {{ error }} <button class="secondary-button" @click="load">다시 조회</button>
    </div>
    <template v-else-if="data">
      <section class="overview-grid" aria-label="월별 소비 요약">
        <article class="panel metric-card metric-spend">
          <span>이번 달 순지출</span><strong>{{ money(data.overview.totalAmount) }}</strong
          ><small>할인·환불·취소를 반영했어요</small>
        </article>
        <article class="panel metric-card metric-budget">
          <span>목표 예산</span><strong>{{ money(data.overview.targetAmount) }}</strong
          ><RouterLink :to="{ name: 'goals', query: { month } }">목표 확인하기 →</RouterLink>
        </article>
        <article
          class="panel metric-card"
          :class="{
            over: data.overview.remainingBudget < 0,
            'metric-negative': data.overview.remainingBudget < 0,
            'metric-positive':
              data.overview.remainingBudget != null && data.overview.remainingBudget >= 0,
          }"
        >
          <span>{{
            data.overview.remainingBudget < 0 ? '목표 초과 금액' : '남은 목표 예산'
          }}</span><strong>{{
            money(
              data.overview.remainingBudget == null
                ? null
                : Math.abs(data.overview.remainingBudget),
            )
          }}</strong
          ><small>{{
            data.savings.periodState === 'IN_PROGRESS'
              ? '진행 중인 달의 현재까지 기록이에요'
              : data.savings.periodState === 'COMPLETED'
                ? '종료된 달의 등록 기록이에요'
                : '아직 시작되지 않은 달이에요'
          }}</small>
        </article>
      </section>
      <section class="generation-banner">
        <div>
          <Sparkles :size="22" />
          <div>
            <h2>
              {{
                running
                  ? '나에게 맞는 리포트를 작성하고 있어요'
                  : '소비 기록을 다음 달의 계획으로 바꿔보세요'
              }}
            </h2>
            <p>AI가 분석할 소비를 고르고, 계산된 시뮬레이션으로 실천할 방법을 정리해요.</p>
          </div>
        </div>
        <button
          class="primary-button"
          :disabled="
            starting ||
            running ||
            answering ||
            (!baseline?.analysis.hasCurrentData && !savedReport) ||
            (month > today && !savedReport)
          "
          @click="reportAction"
        >
          {{ reportButtonLabel }}<ArrowRight :size="16" />
        </button>
      </section>
      <p v-if="savedReport && !job" class="notice">
        {{
          savedReport.changed && savedReport.status !== 'RUNNING'
            ? '리포트 생성 후 소비 기록·목표 또는 반영할 정보가 변경됐어요. AI 리포트를 업데이트해주세요.'
            : savedReport.status === 'RUNNING'
              ? '이미 생성 중인 리포트가 있어요. 이어보기를 누르면 진행 상태와 소비 돌아보기를 확인할 수 있어요.'
              : '이전에 생성한 리포트가 있어요. 기존 리포트 불러오기를 누르면 AI 재호출 없이 확인할 수 있어요.'
        }}
      </p>
      <div v-if="agentError" class="notice error-message" role="alert">
        <strong>리포트 요청을 처리하지 못했어요</strong>
        <p>{{ agentError }}</p>
        <button
          type="button"
          class="secondary-button"
          :disabled="starting || answering"
          @click="load"
        >
          서버 상태 다시 확인
        </button>
      </div>
      <p v-if="generationNotice" class="notice" role="status">{{ generationNotice }}</p>
      <p v-if="!data.analysis.hasCurrentData" class="notice">
        분석할 거래가 없어요. <RouterLink to="/expenses/upload">지출을 등록해주세요.</RouterLink>
      </p>
      <section v-if="job" class="panel report-context" aria-label="리포트 저장 정보와 비교 기준">
        <p class="snapshot-note">
          {{ job.createdAt.replace('T', ' ').slice(0, 16) }} 기준으로 저장된 리포트예요. 거래·목표
          변경 후 생성 버튼을 누르면 변경 여부를 확인해요.
        </p>
        <div v-if="job.comparison" class="comparison-notice" role="status">
          <strong>{{
            job.comparison.mode === 'BASELINE'
              ? '첫 기준 리포트'
              : `${job.comparison.referenceMonth} 소비 기록과 비교`
          }}</strong>
          <p>{{ job.comparison.notice }}</p>
        </div>
        <p v-if="job.previousReport" class="snapshot-note">
          {{ job.previousReport.month }}의
          {{ job.previousReport.status === 'FALLBACK' ? '규칙 기반' : '완료된' }} 리포트 분석·실천
          계획을 참고합니다. 실행 여부를 단정하지 않고 이번 소비 기록과 대조합니다.
        </p>
      </section>

      <section v-if="quizVisible" class="panel quiz-panel" aria-label="소비 돌아보기">
        <div class="quiz-top">
          <span class="eyebrow"><Snowflake :size="16" /> 소비 돌아보기</span
          ><span
            >{{ Math.min(job.answered, job.requiredAnswers) }} / {{ job.requiredAnswers }}</span
          >
        </div>
        <div v-if="running" class="generation-state" role="status">
          <span class="working-dot"></span>소비 분석과 시뮬레이션을 작성 중이에요. 잠깐 나의 소비를
          돌아볼까요?
        </div>
        <div class="snow-progress" aria-hidden="true">
          <span
            v-for="value in job.requiredAnswers"
            :key="value"
            :class="{ filled: job.answered >= value }"
            ><Snowflake :size="22"
          /></span>
        </div>
        <template v-if="quizCardVisible">
          <span class="question-tag">{{ currentQuestion.reason }}</span>
          <h2>{{ currentQuestion.merchant }}</h2>
          <strong class="quiz-amount"
            >{{ money(currentQuestion.amount)
            }}<small v-if="currentQuestion.count > 1">
              · {{ currentQuestion.count }}회 결제</small
            ></strong
          >
          <p>지금 돌아보면 어떤 소비였나요? 가장 가까운 하나를 골라주세요.</p>
          <div class="quiz-choices">
            <button
              v-for="choice in choices"
              :key="choice.key"
              :disabled="answering"
              @click="answer(choice.key)"
            >
              <span class="emoji">{{ choice.emoji }}</span><strong>{{ choice.title }}</strong
              ><small>{{ choice.detail }}</small>
            </button>
          </div>
          <p class="muted">정답은 없어요. 어떤 선택이든 나를 알아가는 한 걸음이에요.</p>
        </template>
        <template v-else>
          <div class="quiz-complete">
            <Check :size="26" />
            <h2>
              {{
                job.requiredAnswers
                  ? '소비 돌아보기를 마쳤어요!'
                  : '이번 달에는 새로 회고할 거래가 없어요'
              }}
            </h2>
          </div>
          <p v-if="running">답변은 저장됐어요. 리포트가 완성되면 바로 열 수 있어요.</p>
          <SnowmanLoading v-if="running" message="나만의 절약 리포트를 완성하고 있어요" />
          <button
            v-if="running && currentQuestion"
            class="secondary-button"
            @click="extraQuiz = true"
          >
            기다리는 동안 하나 더 돌아보기
          </button>
        </template>
        <p class="next-month-note">
          선택한 평가는 <strong>{{ job.reflectionAppliesFrom }}</strong> 리포트부터 반영돼요. 이번
          리포트의 분석 내용은 바뀌지 않아요.
        </p>
        <p v-if="job.questions.length < 3 && job.requiredAnswers" class="muted">
          회고 대상이 적어 이번에는 {{ job.requiredAnswers }}개만 준비했어요.
        </p>
        <button
          v-if="canReveal"
          class="primary-button reveal-button"
          :disabled="answering"
          @click="reveal"
        >
          절약 리포트 열기 <ArrowRight :size="17" />
        </button>
        <p v-else-if="!running && !requiredDone" class="muted" role="status">
          리포트 준비가 완료됐어요. 기본 소비 돌아보기를 마치면 열 수 있어요.
        </p>
      </section>

      <template v-if="showResult && job.result">
        <section class="panel result-summary">
          <span class="eyebrow">{{
            job.status === 'FALLBACK' ? '기본 절약 리포트' : '나의 맞춤 절약 리포트'
          }}</span>
          <h2>{{ job.result.summary }}</h2>
          <p>{{ job.result.notice }}</p>
          <details v-if="job.errorCode" class="rule-details">
            <summary>AI 리포트 실패 정보 확인</summary>
            <p>오류 코드: {{ job.errorCode }} · AI 요청 {{ job.result.calls }}회</p>
            <p v-if="job.errorCode === 'REPORT_AI_UNAVAILABLE'">
              이전에 생성된 결과에는 상세 실패 사유가 저장되지 않아 정확한 원인을 확인할 수
              없습니다.
            </p>
            <ul>
              <li v-for="(entry, index) in job.result.trace" :key="index">
                {{ entry.role }}: {{ entry.outcome }}
              </li>
            </ul>
          </details>
        </section>
        <section class="panel report-section">
          <div class="section-title">
            <span class="step">01</span>
            <div>
              <h2>카테고리별 소비 분석</h2>
              <p>카테고리별 소비 분석</p>
            </div>
          </div>
          <div class="findings">
            <article v-for="finding in job.result.analysis" :key="finding.categoryId">
              <h3>{{ categoryName(finding.categoryId) }}</h3>
              <div class="comparison-evidence">
                <p>
                  이번 달 변동지출 {{ money(detailFor(finding.categoryId)?.observedAmount) }} ·
                  {{ detailFor(finding.categoryId)?.purchaseCount ?? '—' }}회
                </p>
                <template v-if="comparisonFor(finding.categoryId)">
                  <p>
                    {{ job.comparison.referenceMonth }} 변동지출
                    {{ money(comparisonFor(finding.categoryId).referenceAmount) }} ·
                    {{ comparisonFor(finding.categoryId).reference.purchaseCount }}회
                  </p>
                  <p>{{ feedbackSummaryFor(finding.categoryId).label }}</p>
                </template>
                <p v-else>비교할 이전 소비 기록 없음</p>
                <small>비교 월에 평가한 거래 기준</small>
              </div>
              <p>{{ finding.text }}</p>
              <div v-if="detailFor(finding.categoryId)" class="transaction-evidence">
                <span class="evidence-heading"
                  >실제 결제 근거 · {{ detailFor(finding.categoryId).purchaseCount }}건</span
                >
                <p v-if="detailFor(finding.categoryId).pattern" class="pattern-evidence">
                  선택 월 결제한 날 {{ detailFor(finding.categoryId).pattern.activeDays }}일 ·
                  {{ timeSummary(detailFor(finding.categoryId).pattern) }}
                </p>
                <ul class="merchant-evidence">
                  <li
                    v-for="merchant in detailFor(finding.categoryId).merchants"
                    :key="merchant.name"
                  >
                    <span
                      >{{ merchant.name }}
                      <small v-if="merchant.protectedExpense" class="protected-label"
                        >이전 필수 평가</small
                      ></span
                    >
                    <span
                      >{{ merchant.count }}회 · <strong>{{ money(merchant.amount) }}</strong></span
                    >
                  </li>
                </ul>
                <details v-if="detailFor(finding.categoryId).purchases.length">
                  <summary>고액 거래·상품 근거 보기</summary>
                  <ul class="purchase-evidence">
                    <li
                      v-for="(purchase, index) in detailFor(finding.categoryId).purchases"
                      :key="index"
                    >
                      <div>
                        <span>{{ purchase.date }} · {{ purchase.merchant }}</span
                        ><strong>{{ money(purchase.amount) }}</strong>
                      </div>
                      <small v-if="purchase.items">{{ purchase.items }}</small>
                    </li>
                  </ul>
                </details>
                <div v-if="comparisonFor(finding.categoryId)" class="comparison-evidence">
                  <strong>{{ job.comparison.referenceMonth }} 비교 기록</strong>
                  <p>
                    카테고리 순지출 {{ money(comparisonFor(finding.categoryId).referenceAmount) }} ·
                    결제 {{ comparisonFor(finding.categoryId).reference.purchaseCount }}건
                  </p>
                  <p>{{ timeSummary(comparisonFor(finding.categoryId).reference.pattern) }}</p>
                  <ul class="merchant-evidence">
                    <li
                      v-for="merchant in comparisonFor(finding.categoryId).reference.merchants"
                      :key="merchant.name"
                    >
                      <span>{{ merchant.name }}</span><span
                        >{{ merchant.count }}회 · {{ money(merchant.amount) }}</span
                      >
                    </li>
                  </ul>
                  <div
                    v-if="comparisonFor(finding.categoryId).feedback.length"
                    class="reference-feedback"
                  >
                    <span
                      v-for="(feedback, index) in comparisonFor(finding.categoryId).feedback"
                      :key="index"
                      :class="feedback.choice"
                    >
                      {{ feedback.merchantName }} · {{ feedbackLabels[feedback.choice] }}
                      {{ feedback.count }}건
                    </span>
                  </div>
                  <p v-else class="muted">반영 가능한 비교 월의 소비 만족도 기록이 없어요.</p>
                </div>
              </div>
            </article>
          </div>
          <p v-if="job.details?.length" class="muted">
            거래 근거는 선택 월 결제의 현재 환불 반영값이에요. 다른 달의 환불 등으로 월별 순지출과
            범위가 다를 수 있어요. 상품 수를 구매 횟수로 세지 않았어요. 시간대는 승인 일시 기준이며
            실제 이용 시각이나 구매 이유를 뜻하지 않아요.
          </p>
        </section>
        <section class="panel report-section">
          <div class="section-title">
            <span class="step">02</span>
            <div>
              <h2>소비 조정 시뮬레이션</h2>
              <p>카테고리별 계산된 절약액이 큰 순서예요. 실제 지출은 변경되지 않아요.</p>
            </div>
          </div>
          <div v-if="rankedScenarios.length" class="scenario-grid">
            <article
              v-for="(scenario, index) in rankedScenarios"
              :key="scenario.id"
              :class="{ combined: scenario.id === 'COMBINED' }"
            >
              <span>{{ `${index + 1}순위 · ${scenario.reductionPercent}% 조정 가정` }}</span>
              <h3>{{ scenario.name }}</h3>
              <strong>{{ money(scenario.saving) }} 조정</strong>
              <dl>
                <div>
                  <dt>조정 후 순지출</dt>
                  <dd>{{ money(scenario.afterAmount) }}</dd>
                </div>
                <div>
                  <dt>목표 대비 남은 예산</dt>
                  <dd>{{ money(scenario.remainingBudget) }}</dd>
                </div>
              </dl>
              <p>{{ scenario.assumption }}</p>
            </article>
          </div>
          <p v-else class="notice">
            자동으로 조정할 근거가 충분하지 않아요. 필수 소비를 유지하고 실제 조정 가능한 항목을
            먼저 확인해주세요.
          </p>
          <article v-if="combinedScenario" class="combined-summary">
            <span>두 조정안을 함께 적용하면</span
            ><strong>{{ money(combinedScenario.saving) }} 조정</strong>
            <p>
              조정 후 순지출 {{ money(combinedScenario.afterAmount) }} · 목표 대비 남은 예산
              {{ money(combinedScenario.remainingBudget) }}
            </p>
          </article>
          <p class="muted">
            각 안은 비교를 위한 대안이에요. 결합안에 개별안의 금액을 다시 더하지 마세요.
          </p>
        </section>
        <section class="panel report-section">
          <div class="section-title">
            <span class="step">03</span>
            <div>
              <h2>다음 달 실천 계획</h2>
              <p>작게 시작할 수 있는 우선 행동</p>
            </div>
          </div>
          <ol class="actions">
            <li v-for="(action, index) in job.result.actions" :key="action.scenarioId">
              <span>{{ index + 1 }}</span>
              <div>
                <h3>{{ action.title }}</h3>
                <p>{{ action.how }}</p>
              </div>
            </li>
          </ol>
          <p v-if="!job.result.actions.length" class="notice">
            무리한 감축보다 현재 소비를 점검하고 유지할 예산을 정해보세요.
          </p>
        </section>
      </template>

      <section v-if="!job || showResult" class="panel report-section">
        <div class="section-title">
          <div>
            <h2>
              {{ showResult ? '소비 기록과 추천 기준 자세히 보기' : '이번 달 소비 먼저 살펴보기' }}
            </h2>
            <p>아래 값은 등록된 거래로 계산했어요.</p>
          </div>
        </div>
        <CategoryPieChart
          v-if="data.analysis.hasCurrentData"
          :categories="data.analysis.categories"
          :total-amount="data.analysis.totalAmount"
        />
        <details class="rule-details">
          <summary>카테고리별 절약 검토 기준</summary>
          <ul>
            <li v-for="item in rules" :key="`${item.categoryId}-${item.spendingType}`">
              <strong>{{ item.parentName }} · {{ item.categoryName }}</strong
              ><span>검토 범위 {{ money(item.capacity) }}</span>
              <p>{{ item.advice }}</p>
            </li>
          </ul>
          <p v-if="!rules.length">자동 추천 기준이 없거나 필수·미분류 소비만 있어요.</p>
          <p class="muted">
            규칙 기반 참고 범위이며 절약을 보장하지 않아요. 이전 필수 평가는 같은 상호의 소비를
            보수적으로 보호하며, 실제 필요 여부는 다시 확인해주세요.
          </p>
        </details>
        <RouterLink :to="{ name: 'goal-performance', query: { month } }" class="performance-link"
          >월별 목표 달성 추이 확인 →</RouterLink
        >
      </section>
    </template>
  </main>
</template>

<style scoped>
.comparison-notice p {
  margin: 6px 0 0;
}
.pattern-evidence {
  margin: 8px 0;
  font-size: 12px;
  color: var(--text-secondary);
}
.comparison-evidence {
  margin-top: 14px;
  padding: 14px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface);
  font-size: 13px;
}
.comparison-evidence > p {
  margin: 6px 0;
}
.reference-feedback {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}
.reference-feedback span {
  padding: 4px 8px;
  border-radius: 8px;
  background: var(--surface-soft);
  color: var(--text-secondary);
}
.reference-feedback .REGRETTED {
  background: var(--warning-soft);
  color: var(--warning);
}
.reference-feedback .SATISFIED,
.reference-feedback .ESSENTIAL {
  background: var(--success-soft);
  color: var(--success);
}
.transaction-evidence {
  margin-top: 16px;
  padding: 16px;
  border-radius: 12px;
  background: var(--surface-soft);
  font-size: 12px;
}
.evidence-heading {
  color: var(--text-muted);
  font-weight: 600;
}
.merchant-evidence,
.purchase-evidence {
  list-style: none;
  padding: 0;
  margin: 10px 0;
}
.merchant-evidence li,
.purchase-evidence li {
  padding: 9px 0;
  border-bottom: 1px solid var(--border);
}
.merchant-evidence li,
.purchase-evidence li > div {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 8px;
}
.transaction-evidence summary {
  margin-top: 14px;
  color: var(--accent);
  cursor: pointer;
}
.protected-label {
  color: var(--accent);
  margin-left: 4px;
}
.combined-summary {
  margin-top: 18px;
  padding: 20px;
  border-radius: 14px;
  background: var(--accent-soft);
}
.combined-summary > span {
  display: block;
  margin-bottom: 10px;
  font-size: 12px;
  color: var(--text-secondary);
}
.combined-summary > strong {
  font-size: 24px;
  color: var(--accent);
}
.savings-report-page {
  max-width: 1120px;
  margin: auto;
  min-width: 0;
}
.report-heading,
.controls,
.generation-banner,
.generation-banner > div,
.quiz-top,
.section-title,
.quiz-complete {
  display: flex;
  align-items: center;
  gap: 14px;
}
.report-heading,
.generation-banner,
.quiz-top {
  justify-content: space-between;
}
.report-heading {
  flex-wrap: wrap;
  margin-bottom: 26px;
}
.eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  color: var(--accent);
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.03em;
}
h1 {
  font-size: 30px;
  margin: 8px 0;
}
h2 {
  font-size: 19px;
  margin: 0;
}
h3 {
  font-size: 15px;
  margin: 0;
}
p {
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.8;
  margin: 8px 0;
}
small,
.muted,
.snapshot-note {
  font-size: 12px;
  color: var(--text-muted);
  line-height: 1.8;
}
.panel {
  padding: 26px;
}
.overview-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}
.overview-grid article {
  display: grid;
  gap: 12px;
}
.overview-grid span {
  font-size: 13px;
  color: var(--text-secondary);
}
.overview-grid strong {
  font-size: clamp(23px, 2.6vw, 33px);
  overflow-wrap: anywhere;
}
.overview-grid a {
  font-size: 12px;
  color: var(--accent);
}
.overview-grid .over strong {
  color: var(--warning);
}
.generation-banner {
  margin: 22px 0;
  padding: 23px;
  border: 1px solid var(--border);
  border-radius: 18px;
  background: var(--accent-soft);
  flex-wrap: wrap;
}
.generation-banner > div > svg {
  flex-shrink: 0;
  color: var(--accent);
}
.generation-banner h2 {
  font-size: 16px;
}
.generation-banner p {
  margin: 5px 0 0;
}
.primary-button,
.secondary-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 9px;
  min-height: 44px;
  padding: 11px 18px;
  border-radius: 12px;
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.primary-button {
  border: 0;
  background: var(--primary);
  color: var(--on-primary, #fff);
}
.secondary-button {
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text);
}
button:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
button:focus-visible,
summary:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 4px;
}
.snapshot-note {
  margin: 16px 0;
}
.report-context {
  margin: 16px 0 24px;
  display: grid;
  gap: 16px;
}
.report-context > .snapshot-note {
  margin: 0;
}
.report-context > .comparison-notice {
  border-top: 1px solid var(--border);
  padding-top: 16px;
}
.notice {
  padding: 14px 18px;
  border-radius: 12px;
  background: var(--surface-soft);
}
.quiz-panel {
  margin: 24px 0;
  text-align: center;
  background: var(--surface);
  border-radius: 22px;
}
.quiz-top {
  font-size: 12px;
  color: var(--text-muted);
}
.generation-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 12px;
  color: var(--text-secondary);
  margin: 20px 0;
}
.working-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--accent);
  animation: pulse 1.2s ease-in-out infinite;
}
.snow-progress {
  display: flex;
  justify-content: center;
  gap: 12px;
  margin: 24px 0;
}
.snow-progress > span {
  display: grid;
  place-items: center;
  width: 42px;
  height: 42px;
  border-radius: 50%;
  background: var(--surface-soft);
  color: var(--text-muted);
}
.snow-progress .filled {
  background: var(--accent-soft);
  color: var(--accent);
}
.question-tag {
  display: inline-block;
  font-size: 11px;
  padding: 5px 11px;
  border-radius: 20px;
  background: var(--accent-soft);
  color: var(--accent);
  margin-bottom: 14px;
}
.quiz-amount {
  display: block;
  font-size: 30px;
  margin: 12px 0 20px;
}
.quiz-choices {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  max-width: 600px;
  margin: 24px auto;
}
.quiz-choices button {
  display: grid;
  justify-items: center;
  gap: 8px;
  padding: 22px 12px;
  border: 1px solid var(--border);
  border-radius: 16px;
  background: var(--surface);
  color: var(--text);
  cursor: pointer;
}
.quiz-choices button:hover:not(:disabled) {
  background: var(--accent-soft);
  border-color: var(--accent);
}
.emoji {
  font-size: 30px;
}
.quiz-choices strong {
  font-size: 15px;
}
.next-month-note {
  margin-top: 24px;
  padding: 12px;
  border-radius: 10px;
  background: var(--surface-soft);
  font-size: 12px;
}
.quiz-complete {
  justify-content: center;
  color: var(--accent);
  margin: 20px 0;
}
.reveal-button {
  margin-top: 16px;
}
.result-summary {
  margin: 24px 0;
  background: var(--accent-soft);
}
.result-summary h2 {
  margin-top: 12px;
  line-height: 1.7;
}
.report-section {
  margin-top: 22px;
}
.section-title {
  margin-bottom: 22px;
}
.section-title p {
  margin: 5px 0 0;
}
.step {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: 12px;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 13px;
  font-weight: 700;
  flex-shrink: 0;
}
.findings {
  display: grid;
  gap: 12px;
}
.findings article {
  padding: 18px;
  border: 1px solid var(--border);
  border-radius: 12px;
}
.findings h3 {
  color: var(--accent);
}
.scenario-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 14px;
}
.scenario-grid article {
  padding: 22px;
  border: 1px solid var(--border);
  border-radius: 16px;
  background: var(--surface-soft);
}
.scenario-grid article.combined {
  background: var(--accent-soft);
}
.scenario-grid article > span {
  font-size: 11px;
  color: var(--text-muted);
}
.scenario-grid h3 {
  margin: 10px 0 16px;
}
.scenario-grid strong {
  display: block;
  color: var(--accent);
  font-size: 23px;
}
dl {
  margin-top: 20px;
}
dl > div {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  font-size: 12px;
  margin: 10px 0;
}
dt {
  color: var(--text-muted);
}
dd {
  margin: 0;
  text-align: right;
}
.scenario-grid p {
  font-size: 11px;
}
.actions {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 14px;
}
.actions li {
  display: flex;
  gap: 14px;
  padding: 18px;
  background: var(--surface-soft);
  border-radius: 14px;
}
.actions li > span {
  color: var(--accent);
  font-size: 20px;
  font-weight: 700;
}
.actions p {
  margin-bottom: 0;
}
.rule-details {
  margin: 20px 0;
  font-size: 13px;
}
.rule-details summary {
  cursor: pointer;
  font-weight: 600;
}
.rule-details ul {
  list-style: none;
  padding: 0;
}
.rule-details li {
  padding: 16px 0;
  border-bottom: 1px solid var(--border);
}
.rule-details li > span {
  display: block;
  color: var(--accent);
  margin-top: 6px;
}
.performance-link {
  display: inline-block;
  margin-top: 12px;
  font-size: 13px;
  color: var(--accent);
}
@keyframes pulse {
  50% {
    opacity: 0.3;
  }
}
@media (prefers-reduced-motion: reduce) {
  .working-dot {
    animation: none;
  }
}
@media (max-width: 680px) {
  .overview-grid {
    grid-template-columns: 1fr;
  }
  .overview-grid article {
    gap: 8px;
  }
  .panel {
    padding: 20px;
  }
  .generation-banner {
    padding: 20px;
  }
  .generation-banner > .primary-button {
    width: 100%;
  }
  .quiz-choices {
    gap: 7px;
  }
  .quiz-choices button {
    padding: 18px 6px;
  }
  .quiz-choices small {
    font-size: 10px;
  }
  .quiz-complete h2 {
    font-size: 16px;
  }
  .report-heading h1 {
    font-size: 26px;
  }
  .quiz-amount {
    font-size: 26px;
  }
}
</style>
