<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import dayjs from 'dayjs'
import { ArrowRight, CalendarDays, ChevronDown, Tags } from '@lucide/vue'
import { changeExpenseTag } from '@/api/spendingType'
import { getExpenses, getExpense } from '@/api/expense'
import { getDashboardSummary } from '@/api/dashboard'
import { useDashboardData } from '@/composables/useDashboardData'
import ExpenseCalendar from '@/components/ExpenseCalendar.vue'
import ExpenseEditDialog from '@/components/ExpenseEditDialog.vue'
import SpendingTag from '@/components/SpendingTag.vue'

const router = useRouter()
const { month: requestedMonth, expenseId } = useRoute().query
const month = ref(
  typeof requestedMonth === 'string' && /^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(requestedMonth)
    ? dayjs(requestedMonth + '-01')
    : dayjs().startOf('month'),
)

const yearOptions = computed(() => {
  const first = Math.min(1900, month.value.year())
  const last = Math.max(dayjs().year() + 5, month.value.year())
  return Array.from({ length: last - first + 1 }, (_, index) => last - index)
})
const selectedYear = computed({
  get: () => month.value.year(),
  set: (value) => {
    month.value = month.value.year(Number(value)).startOf('month')
  },
})
const selectedMonth = computed({
  get: () => month.value.month() + 1,
  set: (value) => {
    month.value = month.value.month(Number(value) - 1).startOf('month')
  },
})

const summary = useDashboardData(
  getDashboardSummary,
  computed(() => month.value.format('YYYY-MM')),
)
const dailyBudget = computed(() => {
  const target = summary.data?.targetAmount
  return target > 0 ? target / month.value.daysInMonth() : null
})

const rows = ref([])
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const status = ref('')
const filter = ref('')
const types = { FIXED: '고정지출', VARIABLE: '변동지출' }
const sources = { RECEIPT: '영수증', CARD: '카드 내역', SMS: '문자', MANUAL: '수기 입력' }
const transactions = { PAYMENT: '결제', CANCEL: '취소', REFUND: '환불' }
const expanded = ref(null)
const editing = ref(null)
let pendingSelection = expenseId ? { expenseId } : null
const items = ref([])
const detailLoading = ref(false)
const detailError = ref('')

// 상품별 태그가 섞인 거래는 두 필터 모두에서 한 번씩 보여준다.
function matches(row, type) {
  if (!row.itemCount) return row.spendingType === type
  return type === 'FIXED' ? row.fixedCount > 0 : row.fixedCount < row.itemCount
}
const visible = computed(() =>
  rows.value.filter((row) => !filter.value || matches(row, filter.value)),
)
const selected = ref(null)
const dailyHeader = ref(null)

// 혼합 영수증은 선택한 태그에 해당하는 상품 금액만 합산한다.
function amountFor(row) {
  let amount = row.totalAmount
  if (filter.value && row.itemCount) {
    amount = filter.value === 'FIXED' ? row.fixedItemAmount : row.totalAmount - row.fixedItemAmount
  }
  return row.transactionType === 'PAYMENT' ? amount : -amount
}

function afterEdit(date, message) {
  editing.value = null
  filter.value = ''
  const target = dayjs(date)
  pendingSelection = { date: target.date(), message }
  if (target.isSame(month.value, 'month')) load()
  else month.value = target.startOf('month')
}
const days = computed(() => {
  const result = Array.from({ length: month.value.daysInMonth() }, (_, i) => ({
    date: i + 1,
    amount: 0,
    paid: 0,
    returned: 0,
    rows: [],
  }))
  for (const row of visible.value) {
    const day = result[dayjs(row.spentAt).date() - 1]
    day.rows.push(row)
    const amount = amountFor(row)
    if (row.transactionType === 'PAYMENT') day.paid += amount
    else day.returned -= amount
    day.amount += amount
  }
  return result
})
const monthlyTotal = computed(() => days.value.reduce((sum, day) => sum + day.amount, 0))
const current = computed(() => days.value[selected.value - 1])
const visibleItems = computed(() =>
  items.value.filter((item) => !filter.value || item.spendingType === filter.value),
)

async function selectDay(date) {
  selected.value = date
  expanded.value = null
  status.value = ''
  await nextTick()
  dailyHeader.value?.scrollIntoView({ block: 'nearest' })
}
watch(filter, () => {
  selected.value = null
  expanded.value = null
  status.value = ''
})

async function openDetail(row) {
  expanded.value = row.expenseId
  detailLoading.value = true
  detailError.value = ''
  items.value = []
  try {
    const { data } = await getExpense(row.expenseId)
    Object.assign(row, data.data.expense)
    items.value = data.data.items
  } catch (err) {
    if (err.response?.status === 401) await router.replace('/login')
    else detailError.value = err.response?.data?.message || '상세 내역을 불러오지 못했어요.'
  } finally {
    detailLoading.value = false
  }
}

async function load() {
  selected.value = null
  expanded.value = null
  status.value = ''
  error.value = ''
  rows.value = []
  loading.value = true
  try {
    const response = await getExpenses(month.value.format('YYYY-MM'))
    rows.value = response.data.data
    const requested = pendingSelection?.expenseId
      ? rows.value.find((row) => String(row.expenseId) === pendingSelection.expenseId)
      : null
    const first = requested ?? visible.value[0]
    selected.value = pendingSelection?.date ?? (first ? dayjs(first.spentAt).date() : 1)
    status.value = pendingSelection?.message || ''
  } catch (err) {
    if (err.response?.status === 401) await router.replace('/login')
    else error.value = '지출 목록을 불러오지 못했어요.'
  } finally {
    pendingSelection = null
    loading.value = false
  }
}
watch(month, load, { immediate: true })

async function change(row, type, item = null) {
  if (saving.value) return
  saving.value = true
  error.value = ''
  status.value = ''
  try {
    await changeExpenseTag({ expenseId: row.expenseId, itemId: item?.itemId }, type)
    if (item) {
      item.spendingType = type
      const fixed = items.value.filter((entry) => entry.spendingType === 'FIXED')
      row.fixedCount = fixed.length
      row.fixedItemAmount = fixed.reduce((sum, entry) => sum + entry.itemAmount, 0)
    } else row.spendingType = type
    if (filter.value && !matches(row, filter.value)) expanded.value = null
    status.value =
      (item?.itemName || row.merchantName) + ' 항목을 #' + types[type] + '로 저장했어요.'
  } catch (err) {
    if (err.response?.status === 401) await router.replace('/login')
    else error.value = err.response?.data?.message || '태그를 저장하지 못했어요.'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <main>
    <header>
      <div>
        <h1>지출 내역</h1>
        <p>날짜를 선택하면 그날의 지출을 확인할 수 있어요.</p>
      </div>
      <RouterLink to="/categories">카테고리 기본값 설정 <ArrowRight :size="16" /></RouterLink>
    </header>
    <section aria-label="월별 지출 내역">
      <div class="toolbar">
        <div class="month-picker" role="group" aria-label="지출 내역 조회 연월">
          <span class="month-picker-icon"><CalendarDays :size="21" aria-hidden="true" /></span>
          <label class="date-select">
            <span class="date-select-caption">연도</span>
            <select
              v-model="selectedYear"
              aria-label="조회 연도"
              :disabled="saving || loading || detailLoading"
            >
              <option v-for="year in yearOptions" :key="year" :value="year">{{ year }}년</option>
            </select>
            <ChevronDown :size="14" aria-hidden="true" />
          </label>
          <span class="date-divider" aria-hidden="true"></span>
          <label class="date-select month-select">
            <span class="date-select-caption">월</span>
            <select
              v-model="selectedMonth"
              aria-label="조회 월"
              :disabled="saving || loading || detailLoading"
            >
              <option v-for="value in 12" :key="value" :value="value">{{ value }}월</option>
            </select>
            <ChevronDown :size="14" aria-hidden="true" />
          </label>
        </div>
        <div class="filters">
          <button :disabled="saving || detailLoading" :aria-pressed="!filter" @click="filter = ''">
            전체
          </button>
          <button
            v-for="(text, key) in types"
            :key="key"
            :disabled="saving || detailLoading"
            :aria-pressed="filter === key"
            @click="filter = key"
          >
            {{ text }}
          </button>
        </div>
      </div>
      <div v-if="loading" class="empty" role="status">불러오는 중이에요.</div>
      <template v-else>
        <div class="totals expense-total-strip">
          <div class="monthly-total">
            <span class="monthly-total-label">{{ filter ? types[filter] : '월' }} 순지출</span>
            <strong class="monthly-total-amount"
              ><span>{{ monthlyTotal.toLocaleString('ko-KR') }}</span
              ><small>원</small></strong
            >
          </div>
          <div class="budget-note" role="status">
            <template v-if="summary.error"
              >예산을 불러오지 못해 색상이 표시되지 않아요.
              <button @click="summary.retry">다시 시도</button></template
            >
            <template v-else-if="!summary.data">예산을 확인하고 있어요.</template>
            <template v-else-if="!dailyBudget"
              >월 목표를 설정하면 하루 예산에 따라 색상이 표시돼요.
              <RouterLink :to="{ name: 'goals', query: { month: month.format('YYYY-MM') } }"
                >목표 설정 →</RouterLink
              >
            </template>
            <template v-else
              >하루 예산 {{ Number.isInteger(dailyBudget) ? '' : '약 '
              }}{{ dailyBudget.toLocaleString('ko-KR', { maximumFractionDigits: 2 }) }}원 · 월 목표
              {{ summary.data.targetAmount.toLocaleString('ko-KR') }}원 ÷ {{ days.length }}일
              <small class="budget-calculation-note"
                >초과율은 반올림 전 하루 예산을 기준으로 계산합니다.</small
              >
            </template>
          </div>
        </div>
        <ExpenseCalendar
          :key="month.format('YYYY-MM') + filter"
          :budget="dailyBudget"
          :filter-label="types[filter]"
          :unavailable="!!error && !rows.length"
          :month="month"
          :days="days"
          :selected="selected"
          :disabled="saving || detailLoading"
          @select="selectDay"
        />
        <div v-if="current" ref="dailyHeader" class="daily">
          <h2>
            {{ month.format('M월') }} {{ selected }}일 <small>{{ current.rows.length }}건</small>
          </h2>
          <b>{{ current.amount.toLocaleString('ko-KR') }}원</b>
        </div>
        <p v-else class="empty" role="status">내역을 확인할 날짜를 선택해주세요.</p>
      </template>
      <p role="status" v-if="status || saving" class="success">
        {{ saving ? '저장 중…' : status }}
      </p>
      <p v-if="error" role="alert">
        {{ error }} <button :disabled="saving || detailLoading" @click="load">새로고침</button>
      </p>
      <div v-if="!loading && current && !current.rows.length" class="empty">
        <Tags :size="28" aria-hidden="true" />
        <p>{{ filter ? '선택한 태그의 지출이 없어요.' : '이날은 지출이 없어요.' }}</p>
        <button v-if="filter" @click="filter = ''">전체 보기</button>
      </div>
      <ul v-else-if="!loading && current">
        <li
          v-for="row in current.rows"
          :key="row.expenseId"
          :class="{ 'linked-expense': String(row.expenseId) === expenseId }"
        >
          <div class="summary">
            <div>
              <strong>{{ row.merchantName }}</strong>
              <small
                ><template v-if="row.transactionType === 'PAYMENT'"
                  >{{ dayjs(row.spentAt).format('HH:mm') }} ·
                  {{ sources[row.sourceType] }}</template
                >
                <template v-else
                  >{{ transactions[row.transactionType] }} · 원거래 #{{
                    row.originalExpenseId
                  }}</template
                >
                <template v-if="!row.itemCount">
                  · {{ row.categoryName || '미분류' }}</template
                ></small
              >
              <small v-if="row.adjustedAmount" class="adjusted"
                >{{
                  row.cancelled
                    ? '취소 완료'
                    : row.adjustedAmount === row.totalAmount
                      ? '전액 환불'
                      : '부분 환불'
                }}
                · {{ row.adjustedAmount.toLocaleString('ko-KR') }}원</small
              >
            </div>
            <b :class="{ adjusted: row.transactionType !== 'PAYMENT' }"
              >{{ amountFor(row).toLocaleString('ko-KR') }}원</b
            >
            <SpendingTag
              v-if="!row.itemCount"
              :label="row.merchantName"
              :model-value="row.spendingType"
              :disabled="
                saving || detailLoading || !!row.adjustedAmount || row.transactionType !== 'PAYMENT'
              "
              @update:model-value="change(row, $event)"
            />
            <button
              v-else
              class="toggle"
              :aria-expanded="expanded === row.expenseId"
              :aria-label="row.merchantName + ' 상품 내역'"
              :disabled="detailLoading || saving"
              @click="expanded === row.expenseId ? (expanded = null) : openDetail(row)"
            >
              상품
              {{
                filter === 'FIXED'
                  ? row.fixedCount
                  : filter === 'VARIABLE'
                    ? row.itemCount - row.fixedCount
                    : row.itemCount
              }}개
              <ChevronDown :size="16" aria-hidden="true" />
            </button>
            <button
              class="manage"
              :disabled="saving || detailLoading"
              @click="editing = row.expenseId"
            >
              {{
                row.transactionType !== 'PAYMENT'
                  ? '되돌리기'
                  : row.adjustedAmount
                    ? '처리 내역'
                    : '수정'
              }}
            </button>
          </div>
          <div v-if="expanded === row.expenseId" class="detail">
            <p v-if="detailLoading" role="status">상세 내역을 불러오는 중이에요.</p>
            <p v-else-if="detailError" role="alert">
              {{ detailError }} <button @click="openDetail(row)">다시 시도</button>
            </p>
            <template v-else>
              <div v-for="item in visibleItems" :key="item.itemId" class="item">
                <span
                  >{{ item.itemName
                  }}<small
                    >{{ item.categoryName || '미분류' }}
                    <template v-if="row.transactionType === 'PAYMENT'"
                      >· 수량 {{ item.quantity }} · 단가
                      {{ item.unitPrice.toLocaleString('ko-KR') }}원</template
                    ></small
                  ></span
                >
                <b
                  >{{ row.transactionType === 'PAYMENT' ? '' : '−'
                  }}{{ item.itemAmount.toLocaleString('ko-KR') }}원</b
                >
                <SpendingTag
                  :label="item.itemName"
                  :model-value="item.spendingType"
                  :disabled="saving || !!row.adjustedAmount || row.transactionType !== 'PAYMENT'"
                  @update:model-value="change(row, $event, item)"
                />
              </div>
            </template>
          </div>
        </li>
      </ul>
    </section>
    <ExpenseEditDialog v-if="editing" :id="editing" @close="editing = null" @done="afterEdit" />
  </main>
</template>

<style scoped>
.linked-expense {
  outline: 1px solid color-mix(in srgb, var(--accent) 35%, var(--border));
  outline-offset: -1px;
  background: var(--accent-soft);
}
main {
  padding: 0;
  max-width: 1120px;
  width: 100%;
  margin: 0 auto;
  min-width: 0;
  overflow-wrap: anywhere;
}
header,
.toolbar,
.filters,
a,
button {
  display: flex;
  align-items: center;
  gap: 8px;
}
header,
.toolbar {
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 18px;
}
h1,
h2,
h3,
p,
ul {
  margin: 0;
}
h1 {
  font-size: 29px;
}
h2,
h3 {
  font-size: 18px;
}
p,
small {
  color: var(--merged-muted, #5d718c);
  font-size: 14px;
  margin-top: 8px;
  line-height: 1.6;
}
a {
  font-size: 14px;
  color: var(--merged-text, #24579c);
  text-decoration: none;
  font-weight: 600;
}
section {
  background: var(--surface);
  border: 1px solid var(--merged-border, #e0e8f1);
  border-radius: 16px;
  margin-top: 26px;
  padding: 24px;
}
.toolbar {
  border-bottom: 1px solid var(--merged-border, #e2eaf5);
  padding-bottom: 18px;
}
button {
  font: inherit;
  font-size: 14px;
  color: var(--merged-text, #456085);
  background: var(--merged-surface, #f3f6fb);
  border: 0;
  border-radius: 8px;
  cursor: pointer;
  min-height: 38px;
  padding: 8px 12px;
}
button:hover {
  background: var(--merged-soft, #e8effa);
}
button[aria-pressed='true'] {
  background: var(--merged-primary, #1c4075);
  color: var(--on-primary);
}
.month-picker {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  padding: 10px 14px;
  border: 1px solid var(--border);
  border-radius: 16px;
  background: var(--surface-soft);
}
.month-picker-icon {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: 12px;
  color: var(--accent);
  background: var(--accent-soft);
}
.date-select {
  position: relative;
  display: grid;
  gap: 3px;
}
.date-select-caption {
  padding-left: 8px;
  font-size: 10px;
  font-weight: 600;
  color: var(--text-muted);
}
.date-select select {
  appearance: none;
  min-width: 110px;
  padding: 4px 28px 4px 8px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 18px;
  font-weight: 700;
  cursor: pointer;
}
.month-select select {
  min-width: 82px;
}
.date-select select option {
  background: var(--surface);
  color: var(--text);
}
.date-select select:hover:not(:disabled) {
  background: var(--accent-soft);
}
.date-select select:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 2px;
}
.date-select select:disabled {
  opacity: 0.5;
  cursor: wait;
}
.date-select > svg {
  position: absolute;
  right: 8px;
  bottom: 9px;
  pointer-events: none;
  color: var(--text-muted);
}
.date-divider {
  width: 1px;
  height: 28px;
  background: var(--border);
}
ul {
  padding: 0;
}
li {
  padding: 12px 0;
  border-bottom: 1px solid var(--merged-border, #eef2f8);
  font-size: 15px;
}
.summary,
.item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto 118px 90px;
  align-items: center;
  gap: 12px;
}
.totals,
.budget-note {
  flex-wrap: wrap;
  gap: 10px;
}
.budget-note {
  display: flex;
  align-items: center;
  font-size: 13px;
  color: var(--text-secondary);
  margin-top: 8px;
}
.totals,
.daily {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 0 4px;
}
.totals.expense-total-strip {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 20px;
  padding: 20px;
}
.monthly-total {
  min-width: 0;
}
.monthly-total-label {
  display: block;
  color: var(--text-secondary);
  font-size: 13px;
  margin-bottom: 6px;
}
.monthly-total-amount {
  display: flex;
  align-items: baseline;
  gap: 6px;
  color: var(--accent);
  font-size: clamp(22px, 2.4vw, 30px);
  line-height: 1.3;
  font-variant-numeric: tabular-nums;
}
.monthly-total-amount > span {
  min-width: 0;
  overflow-wrap: anywhere;
}
.monthly-total-amount small {
  flex-shrink: 0;
  font-size: 14px;
  font-weight: 500;
}
.expense-total-strip .budget-note {
  display: block;
  min-width: 0;
  margin: 0;
  line-height: 1.7;
  overflow-wrap: anywhere;
}
.budget-calculation-note {
  display: block;
  margin-top: 4px;
  color: var(--text-muted);
  font-size: 11px;
}
@media (max-width: 720px) {
  .totals.expense-total-strip {
    grid-template-columns: minmax(0, 1fr);
    gap: 12px;
    padding: 16px;
  }
}
.daily {
  margin-top: 20px;
  padding: 18px 0;
  border-block: 1px solid var(--merged-border, #dce6f2);
  color: var(--merged-text, #183e75);
  scroll-margin-bottom: 140px;
}
.daily small {
  display: inline;
  font-weight: 400;
  margin-left: 6px;
}
.adjusted {
  color: var(--merged-success, #087260);
}
.manage,
.toggle {
  justify-content: center;
}
.toggle[aria-expanded='true'] svg {
  transform: rotate(180deg);
}
.toggle svg,
b {
  flex-shrink: 0;
}
b {
  margin-left: auto;
}

.detail {
  margin-top: 8px;
  padding: 18px;
  border-radius: 12px;
  background: var(--merged-surface, #f6f9fd);
}
.item {
  grid-template-columns: 1fr auto 118px;
  border-top: 1px solid var(--merged-border, #e0e8f1);
  margin-top: 12px;
  padding-top: 12px;
}
li:last-child {
  border: none;
}
li svg,
.empty svg {
  color: var(--merged-muted, #426ba4);
}
small {
  display: block;
  margin-top: 4px;
  font-size: 13px;
}
.empty {
  display: grid;
  justify-items: center;
  padding: 64px 0;
  text-align: center;
  gap: 12px;
}
.empty p {
  margin: 0;
}
[role='alert'] {
  color: var(--merged-danger, #a4293c);
}
.success {
  color: var(--merged-success, #17614c);
}
@media (max-width: 680px) {
  main {
    padding: 0;
  }
  h1 {
    font-size: 23px;
  }
  section {
    padding: 14px;
  }
  .filters {
    gap: 4px;
  }
  .filters button {
    font-size: 12px;
    padding: 7px;
  }
  .summary,
  .item {
    grid-template-columns: minmax(0, 1fr) auto;
    gap: 8px;
  }
  .summary > :nth-child(3) {
    justify-self: start;
  }
  .summary > :last-child {
    justify-self: end;
  }
  .item > :last-child {
    grid-column: 1/-1;
    justify-self: end;
  }
  .detail {
    padding: 10px;
  }
  .item:first-child {
    border: none;
    padding-top: 0;
    margin-top: 0;
  }
}
</style>
