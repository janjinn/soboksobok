<script setup>
import { computed, onBeforeUnmount, onMounted, ref, useId } from 'vue'
import { CalendarDays, ChevronDown, ChevronLeft, ChevronRight } from '@lucide/vue'
import { getExpenseMonths } from '@/api/expense'

const props = defineProps({
  modelValue: { type: String, required: true },
  label: { type: String, default: '조회 월' },
  highlightExpenseMonths: Boolean,
})
const emit = defineEmits(['update:modelValue'])
const panelId = useId()
const root = ref(null)
const trigger = ref(null)
const yearInput = ref(null)
const open = ref(false)
const browsingYear = ref(0)
const expenseMonths = ref([])
const monthsLoading = ref(false)
const monthsError = ref(false)
const expenseMonthSet = computed(() => new Set(expenseMonths.value))
const selectedMonthHasExpenses = computed(() => expenseMonthSet.value.has(props.modelValue))
let monthsRequest
let requestVersion = 0
function hasExpenses(value) {
  return expenseMonthSet.value.has(`${browsingYear.value}-${String(value).padStart(2, '0')}`)
}
async function loadExpenseMonths() {
  if (!props.highlightExpenseMonths) return
  monthsRequest?.abort()
  monthsRequest = new AbortController()
  const version = ++requestVersion
  monthsLoading.value = true
  monthsError.value = false
  try {
    const response = await getExpenseMonths(monthsRequest.signal)
    if (version !== requestVersion) return
    const values = response.data.data
    if (
      !Array.isArray(values) ||
      values.some(
        (value) => typeof value !== 'string' || !/^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(value),
      )
    )
      throw new Error('Invalid expense months')
    expenseMonths.value = values
  } catch {
    if (version === requestVersion) {
      expenseMonths.value = []
      monthsError.value = true
    }
  } finally {
    if (version === requestVersion) monthsLoading.value = false
  }
}
const currentMonth = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
}).format(new Date())
const maxYear = Math.min(9998, Number(currentMonth.slice(0, 4)))
const year = computed(() => Number(props.modelValue.slice(0, 4)))
const month = computed(() => Number(props.modelValue.slice(5, 7)))
const years = computed(() => {
  const first = Math.max(1000, browsingYear.value - 10)
  const last = Math.min(maxYear, browsingYear.value + 10)
  return Array.from({ length: last - first + 1 }, (_, index) => first + index)
})

function close(restoreFocus = false) {
  open.value = false
  requestVersion++
  monthsRequest?.abort()
  monthsLoading.value = false
  if (restoreFocus) trigger.value?.focus()
}
function toggle() {
  if (open.value) return close()
  browsingYear.value = Math.min(maxYear, year.value)
  open.value = true
  if (!monthsLoading.value) loadExpenseMonths()
}
function select(nextYear, nextMonth) {
  nextYear = Number(nextYear)
  nextMonth = Number(nextMonth)
  if (
    !Number.isInteger(nextYear) ||
    nextYear < 1000 ||
    nextYear > maxYear ||
    !Number.isInteger(nextMonth) ||
    nextMonth < 1 ||
    nextMonth > 12
  )
    return
  emit('update:modelValue', `${nextYear}-${String(nextMonth).padStart(2, '0')}`)
  close(true)
}
function move(offset) {
  const index = year.value * 12 + month.value - 1 + offset
  select(Math.floor(index / 12), (index % 12) + 1)
}
function outside(event) {
  if (open.value && !root.value?.contains(event.target)) close()
}
onMounted(() => {
  loadExpenseMonths()
  document.addEventListener('pointerdown', outside)
})
onBeforeUnmount(() => {
  requestVersion++
  monthsRequest?.abort()
  document.removeEventListener('pointerdown', outside)
})
</script>

<template>
  <div
    ref="root"
    class="month-selector"
    :class="{ 'expense-highlights': highlightExpenseMonths }"
    @keydown.esc.stop.prevent="close(true)"
  >
    <div class="month-bar" role="group" :aria-label="label">
      <button
        class="arrow"
        type="button"
        aria-label="이전 달"
        :disabled="modelValue === '1000-01'"
        @click="move(-1)"
      >
        <ChevronLeft :size="17" />
      </button>
      <button
        ref="trigger"
        class="month-trigger"
        type="button"
        :aria-label="`${label}: ${year}년 ${month}월, 월 선택 열기`"
        :aria-expanded="open"
        :aria-controls="panelId"
        @click="toggle"
      >
        <CalendarDays :size="16" class="calendar-icon" />
        <span
          >{{ year }}년 <strong>{{ month }}월</strong></span
        >
        <ChevronDown :size="14" class="expand-icon" :class="{ rotated: open }" />
      </button>
      <button
        class="arrow"
        type="button"
        aria-label="다음 달"
        :disabled="year >= maxYear && month === 12"
        @click="move(1)"
      >
        <ChevronRight :size="17" />
      </button>
    </div>
    <div v-if="open" :id="panelId" class="month-panel" role="group" :aria-label="`${label} 선택`">
      <div class="panel-header">
        <span class="panel-title">월 선택</span>
        <div class="year-controls">
          <button
            class="arrow"
            type="button"
            aria-label="이전 연도"
            :disabled="browsingYear <= 1000"
            @click="browsingYear--"
          >
            <ChevronLeft :size="16" />
          </button>
          <select ref="yearInput" v-model="browsingYear" aria-label="연도 선택">
            <option v-for="value in years" :key="value" :value="value">{{ value }}년</option>
          </select>
          <button
            class="arrow"
            type="button"
            aria-label="다음 연도"
            :disabled="browsingYear >= maxYear"
            @click="browsingYear++"
          >
            <ChevronRight :size="16" />
          </button>
        </div>
      </div>
      <div class="month-grid">
        <button
          v-for="value in 12"
          :key="value"
          type="button"
          class="month-cell"
          :class="{
            selected: browsingYear === year && value === month,
            'has-expenses': highlightExpenseMonths && hasExpenses(value),
          }"
          :aria-pressed="browsingYear === year && value === month"
          :aria-label="`${browsingYear}년 ${value}월${highlightExpenseMonths && hasExpenses(value) ? ', 지출 내역 있음' : ''}`"
          @pointerdown.stop.prevent="select(browsingYear, value)"
          @click.stop="select(browsingYear, value)"
        >
          {{ value }}월
        </button>
      </div>
      <p v-if="highlightExpenseMonths" class="expense-month-legend" role="status">
        <template v-if="monthsLoading">지출 기록 확인 중…</template>
        <template v-else-if="monthsError"
          >월 표시를 불러오지 못했어요.
          <button type="button" @click="loadExpenseMonths">다시 시도</button></template
        >
        <template v-else>
          <span
            v-if="selectedMonthHasExpenses"
            class="expense-month-swatch"
            aria-hidden="true"
          ></span>
          {{ year }}년 {{ month }}월: 지출 내역 {{ selectedMonthHasExpenses ? '있음' : '없음' }}
        </template>
      </p>
      <button
        class="today-button"
        type="button"
        @click="select(Number(currentMonth.slice(0, 4)), Number(currentMonth.slice(5, 7)))"
      >
        이번 달로 이동
      </button>
    </div>
  </div>
</template>

<style scoped>
.month-selector {
  position: relative;
}
button,
select {
  font: inherit;
  color: var(--text);
}
button {
  border: 0;
  cursor: pointer;
  background: transparent;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.month-bar {
  display: flex;
  align-items: center;
  padding: 4px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface);
  gap: 2px;
}
.arrow {
  width: 32px;
  height: 34px;
  border-radius: 8px;
  color: var(--text-secondary);
  flex-shrink: 0;
}
.month-trigger {
  height: 34px;
  padding: 0 10px;
  gap: 9px;
  border-radius: 8px;
  font-size: 14px;
  font-weight: 500;
  white-space: nowrap;
}
.month-trigger strong {
  font-weight: 700;
}
.calendar-icon,
.expand-icon {
  color: var(--text-muted);
}
.expand-icon {
  transition: transform 0.15s;
}
.rotated {
  transform: rotate(180deg);
}
button:hover:not(:disabled) {
  background: var(--surface-soft);
}
button:disabled {
  opacity: 0.3;
  cursor: default;
}
button:focus-visible,
select:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 2px;
}
.month-panel {
  position: absolute;
  z-index: 30;
  top: calc(100% + 8px);
  right: 0;
  width: 280px;
  max-width: calc(100vw - 32px);
  padding: 16px;
  border: 1px solid var(--border);
  border-radius: 16px;
  background: var(--surface);
  box-shadow: 0 12px 36px var(--overlay);
}
.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}
.panel-title {
  font-size: 12px;
  color: var(--text-muted);
}
.year-controls {
  display: flex;
  align-items: center;
  gap: 2px;
}
.year-controls select {
  width: 86px;
  border: 0;
  border-radius: 6px;
  background: var(--surface);
  font-size: 14px;
  font-weight: 700;
  padding: 4px 0;
  cursor: pointer;
}
.month-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 6px;
}
.month-cell {
  min-height: 42px;
  font-size: 13px;
  border-radius: 9px;
}
.month-cell.selected,
.month-cell.selected:hover {
  background: var(--accent-soft);
  color: var(--accent);
  font-weight: 700;
}
.expense-highlights .month-cell,
.expense-highlights .month-cell:hover {
  background: var(--surface);
}
.expense-highlights .month-cell.has-expenses,
.expense-highlights .month-cell.has-expenses:hover {
  background: var(--accent-soft);
  color: var(--accent);
}
.expense-highlights .month-cell.selected {
  box-shadow: inset 0 0 0 1px var(--accent);
}
.expense-month-legend {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 12px 0 0;
  font-size: 11px;
  color: var(--text-muted);
}
.expense-month-legend button {
  padding: 0;
  color: var(--accent);
  font-size: inherit;
}
.expense-month-swatch {
  width: 12px;
  height: 12px;
  flex-shrink: 0;
  border-radius: 4px;
  background: var(--accent-soft);
  border: 1px solid var(--border);
}
.today-button {
  width: 100%;
  margin-top: 14px;
  padding: 11px 0 0;
  border-top: 1px solid var(--border);
  color: var(--accent);
  font-size: 12px;
  font-weight: 600;
}
@media (max-width: 640px) {
  .month-panel {
    left: 0;
    right: auto;
  }
}
</style>
