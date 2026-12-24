<script setup>
import { computed, ref } from 'vue'
import { heatLevel, calendarStats, overageLabel } from '@/utils/calendar'
import dayjs from 'dayjs'

const props = defineProps({
  budget: Number,
  unavailable: Boolean,
  filterLabel: String,
  month: { type: Object, required: true },
  days: { type: Array, required: true },
  selected: Number,
  disabled: Boolean,
})
const emit = defineEmits(['select'])
function selectDay(date) {
  tooltip.value = null
  emit('select', date)
}
const today = dayjs().startOf('day')
const compact = new Intl.NumberFormat('ko-KR', { notation: 'compact', maximumFractionDigits: 1 })
const through = computed(() =>
  today.isSame(props.month, 'month')
    ? today.date()
    : today.isBefore(props.month)
      ? 0
      : props.days.length,
)
const stats = computed(() => {
  const completed = today.isSame(props.month, 'month') ? through.value - 1 : through.value
  return calendarStats(props.days, through.value, completed)
})
const cells = computed(() =>
  props.days.map((day) => ({
    ...day,
    noSpend: !props.unavailable && stats.value.noSpendDates.includes(day.date),
    level: heatLevel(day.amount, props.budget),
    excess: overageLabel(day.amount, props.budget),
    column: (props.month.day() + day.date - 1) % 7,
  })),
)
const legend = [
  '0원 이하',
  '25% 이하',
  '25~50%',
  '50~75%',
  '75~100%',
  '100~125%',
  '125~150%',
  '150% 초과',
]
const tooltip = ref(null)
const won = (value) => value.toLocaleString('ko-KR') + '원'
function description(day) {
  if (day.noSpend)
    return day.date + '일, ' + (props.filterLabel ? props.filterLabel + ' 없음' : '무지출')
  if (!day.rows.length) return day.date + '일, 거래 없음'
  return (
    day.date +
    '일, ' +
    day.rows.length +
    '건, 결제 ' +
    won(day.paid) +
    ', 환불·취소 ' +
    won(day.returned) +
    ', 순지출 ' +
    won(day.amount) +
    (day.excess ? ', 하루 예산 초과 ' + day.excess : '')
  )
}
</script>

<template>
  <div v-if="!unavailable" class="day-summary">
    <span
      >{{ filterLabel ? filterLabel + ' 없는 날' : '무지출일' }}
      <b>{{ through ? stats.noSpendDates.length + '일' : '—' }}</b></span
    >
    <span
      >최대 지출일
      <template v-if="stats.peaks.length">
        <button
          v-for="peak in stats.peaks"
          :key="peak.date"
          :disabled="disabled"
          @click="$emit('select', peak.date)"
        >
          {{ peak.date }}일
        </button>
        <b>{{ won(stats.peaks[0].amount) }}</b>
      </template>
      <b v-else>—</b>
    </span>
  </div>
  <div class="calendar">
    <div
      v-for="weekday in ['일', '월', '화', '수', '목', '금', '토']"
      :key="weekday"
      class="weekday"
    >
      {{ weekday }}
    </div>
    <span v-for="blank in month.day()" :key="'blank' + blank" aria-hidden="true"></span>
    <button
      v-for="day in cells"
      :data-level="day.level"
      @mouseenter="tooltip = day.date"
      @mouseleave="tooltip = null"
      @focus="tooltip = day.date"
      @blur="tooltip = null"
      @keydown.esc="tooltip = null"
      :key="day.date"
      :aria-pressed="selected === day.date"
      :aria-current="month.date(day.date).isSame(today, 'day') ? 'date' : undefined"
      :aria-label="description(day)"
      :disabled="disabled"
      @click="selectDay(day.date)"
    >
      <span class="date"
        >{{ day.date }}일<span v-if="day.noSpend" class="no-spend" aria-hidden="true"></span
      ></span>
      <b v-if="day.rows.length">
        {{ won(day.amount) }}
      </b>
      <strong v-if="day.rows.length">
        {{
          Math.abs(day.amount) < 10000
            ? day.amount.toLocaleString('ko-KR')
            : compact.format(day.amount)
        }}
      </strong>
      <span
        v-if="day.excess"
        class="badge"
        :title="`하루 예산 초과 ${day.excess}`"
        aria-hidden="true"
        >{{ day.excess }}</span
      >
      <span
        v-if="tooltip === day.date && day.rows.length"
        class="tip"
        role="tooltip"
        :class="{ left: day.column < 3, right: day.column > 3 }"
      >
        <span>{{ month.format('M월') }} {{ day.date }}일 · {{ day.rows.length }}건</span>
        <span
          >결제 <em>{{ won(day.paid) }}</em></span
        >
        <span
          >환불·취소 <em>{{ won(day.returned) }}</em></span
        >
        <span
          >순지출 <em>{{ won(day.amount) }}</em></span
        >
        <span v-if="day.excess"
          >하루 예산 초과 <em>{{ day.excess }}</em></span
        >
      </span>
    </button>
  </div>
  <div
    v-if="budget > 0 || (!unavailable && stats.noSpendDates.length)"
    class="legend"
    aria-label="지출 색상 범례"
  >
    <span v-if="!unavailable && stats.noSpendDates.length"
      ><span class="no-spend" aria-hidden="true"></span
      >{{ filterLabel ? filterLabel + ' 없음' : '무지출' }}</span
    >
    <template v-if="budget > 0">
      <span>하루 예산 대비</span>
      <span v-for="(label, level) in legend" :key="label"
        ><i :data-level="level"></i>{{ label }}</span
      >
    </template>
  </div>
</template>

<style scoped>
.calendar {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 6px;
  container-type: inline-size;
  font-variant-numeric: tabular-nums;
  color: var(--text-secondary);
}
.weekday {
  text-align: center;
  padding: 12px 0;
  font-size: 13px;
}
.calendar button {
  position: relative;
  background: var(--heat, var(--surface));
  border-radius: 11px;
  color: inherit;
  border: 0;

  display: flex;
  align-items: flex-start;
  flex-direction: column;
  gap: 12px;
  padding: 12px 10px;
  min-height: 100px;
  text-align: left;
  font: inherit;
  font-size: 13px;
  cursor: pointer;
}
.weekday:first-child,
button:nth-child(7n + 1)[data-level='0'] .date {
  color: var(--merged-danger, #bb4854);
}
.weekday:nth-child(7),
button:nth-child(7n)[data-level='0'] .date {
  color: var(--merged-muted, #3468b0);
}
button[aria-current] .date {
  font-weight: 800;
  text-decoration: underline;
  text-underline-offset: 3px;
}
b,
strong {
  font-size: clamp(11px, 1.7cqw, 14px);
  color: var(--merged-text, #183e75);
  overflow-wrap: anywhere;
}
strong {
  display: none;
}

.calendar,
.legend {
  --blue1: #edf5fc;
  --blue2: #d7eafa;
  --blue3: #b8d8f1;
  --blue4: #91bce0;
  --rose1: #fff1f2;
  --rose2: #ffdee2;
  --rose3: #f6bfc9;
  --rose-text: #841f39;
  --badge-bg: rgb(255 255 255 / 82%);
}
:root[data-theme='dark'] .calendar,
:root[data-theme='dark'] .legend {
  --blue1: #162d44;
  --blue2: #1e3b57;
  --blue3: #264966;
  --blue4: #325a7b;
  --rose1: #402535;
  --rose2: #572b3e;
  --rose3: #753248;
  --rose-text: #ffe4ea;
  --badge-bg: #461329;
}
[data-level='1'] {
  --heat: var(--blue1);
}
[data-level='2'] {
  --heat: var(--blue2);
}
[data-level='3'] {
  --heat: var(--blue3);
}
[data-level='4'] {
  --heat: var(--blue4);
}
[data-level='5'] {
  --heat: var(--rose1);
}
[data-level='6'] {
  --heat: var(--rose2);
}
[data-level='7'] {
  --heat: var(--rose3);
}
.calendar button .date {
  position: relative;
  font-weight: 600;
  color: var(--text);
}
.calendar button:has(.badge) > :is(.date, b, strong) {
  color: var(--rose-text);
}
.no-spend {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #329780;
}
:root[data-theme='dark'] .no-spend {
  background: #69cdb4;
}
.date .no-spend {
  position: absolute;
  top: calc(100% + 8px);
  left: 50%;
  transform: translateX(-50%);
}
.badge {
  position: absolute;
  top: 10px;
  right: 6px;
  display: block;
  background: var(--badge-bg);
  color: var(--rose-text);
  font-size: 9px;
  font-weight: 700;
  line-height: 1.5;
  border-radius: 16px;
  padding: 1px 3px;
  max-width: calc(100% - 38px);
  min-width: 0;
  white-space: normal;
  overflow-wrap: anywhere;
}
.calendar button:has(.badge) .date {
  padding-right: 65px;
}
.calendar button:hover {
  box-shadow: inset 0 0 0 1px var(--accent);
}
.calendar button[aria-pressed='true'] {
  box-shadow: inset 0 0 0 2px var(--accent);
}
.calendar button:focus-visible {
  outline: 2px solid var(--text);
  outline-offset: 1px;
}
.day-summary,
.legend,
.day-summary span,
.legend span {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.day-summary,
.legend {
  gap: 10px 20px;
  color: var(--text-secondary);
  font-size: 13px;
  margin: 12px 0;
}
.day-summary {
  background: var(--surface-soft);
  border-radius: 10px;
  padding: 12px 16px;
}
.day-summary button {
  color: var(--accent);
  background: transparent;
  border: 0;
  padding: 4px;
  font-weight: 700;
  text-decoration: underline;
  cursor: pointer;
}
.legend {
  font-size: 12px;
  gap: 6px 12px;
}
.legend i {
  width: 14px;
  height: 14px;
  border-radius: 4px;
  background: var(--heat, var(--surface));
  border: 1px solid var(--border);
}
.tip {
  position: absolute;
  bottom: 100%;
  left: 50%;
  transform: translateX(-50%);
  display: grid;
  gap: 5px;
  z-index: 4;
  width: min(190px, 69cqw);
  padding: 12px;
  color: var(--surface);
  background: var(--text);
  border-radius: 10px;
  box-shadow: var(--shadow);
  font-size: 12px;
  pointer-events: none;
}
.tip.left {
  left: 0;
  transform: none;
}
.tip.right {
  left: auto;
  right: 0;
  transform: none;
}
.tip span {
  display: flex;
  justify-content: space-between;
  gap: 5px;
}
.tip em {
  font-style: normal;
  font-weight: 600;
}
.tip span:first-child {
  font-weight: 700;
  padding-bottom: 5px;
  border-bottom: 1px solid var(--text-muted);
}
@container (max-width: 830px) {
  .calendar button {
    min-height: 78px;
    font-size: 12px;
    gap: 4px;
    align-items: center;
    text-align: center;
    padding: 7px 0;
  }
  .badge {
    top: 7px;
    right: 3px;
    font-size: 8px;
    padding: 1px 2px;
  }
  .calendar button {
    padding-top: 29px;
  }
  .calendar button .date {
    position: absolute;
    top: 7px;
    left: 4px;
    font-size: 10px;
  }
  .calendar button:has(.badge) .date {
    padding-right: 0;
  }
}
@container (max-width: 600px) {
  b {
    display: none;
  }
  strong {
    display: block;
    font-size: clamp(10px, 3cqw, 12px);
  }
  .badge {
    font-size: 7px;
    max-width: calc(100% - 23px);
    padding: 1px;
  }
}
@media (max-width: 600px) {
  .calendar {
    gap: 2px;
  }
}
</style>
