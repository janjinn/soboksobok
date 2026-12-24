<script setup>
import { computed, onBeforeUnmount, onMounted, ref, useId } from 'vue'
import { CalendarDays, Check, ChevronDown, Search } from '@lucide/vue'

const props = defineProps({
  id: { type: String, required: true },
  modelValue: { type: [String, Number], default: '' },
  years: { type: Array, required: true },
  disabled: Boolean,
})
const emit = defineEmits(['update:modelValue'])
const panelId = useId()
const root = ref(null)
const trigger = ref(null)
const open = ref(false)
const search = ref('')
const filtered = computed(() =>
  props.years.filter((year) => String(year).includes(search.value.trim())),
)
function choose(year) {
  if (props.disabled || (year !== '' && !props.years.includes(year))) return
  emit('update:modelValue', year)
  open.value = false
  trigger.value?.focus()
}
function toggle() {
  search.value = ''
  open.value = !open.value
}
function close() {
  open.value = false
  trigger.value?.focus()
}
function outside(event) {
  if (!root.value?.contains(event.target)) open.value = false
}
onMounted(() => document.addEventListener('pointerdown', outside))
onBeforeUnmount(() => document.removeEventListener('pointerdown', outside))
</script>

<template>
  <div ref="root" class="birth-year-picker" @keydown.esc.stop.prevent="close">
    <button
      :id="id"
      ref="trigger"
      class="year-trigger"
      type="button"
      :disabled="disabled"
      :aria-expanded="open"
      :aria-controls="panelId"
      @click="toggle"
    >
      <CalendarDays :size="17" aria-hidden="true" />
      <span :class="{ placeholder: modelValue === '' }">{{
        modelValue === '' ? '출생연도를 선택하세요' : `${modelValue}년`
      }}</span>
      <ChevronDown :size="16" class="chevron" :class="{ expanded: open }" aria-hidden="true" />
    </button>
    <div v-if="open" :id="panelId" class="year-panel" role="group" aria-label="출생연도 선택">
      <div class="panel-heading"><strong>출생연도</strong><span>2025년까지 선택 가능</span></div>
      <label class="search-box"
        ><Search :size="15" aria-hidden="true" /><input
          v-model="search"
          aria-label="출생연도 검색"
          type="text"
          inputmode="numeric"
          maxlength="4"
          placeholder="연도 검색 · 예: 2000"
      /></label>
      <div class="year-grid">
        <button
          v-for="year in filtered"
          :key="year"
          type="button"
          class="year-option"
          :class="{ selected: Number(modelValue) === year }"
          :aria-pressed="Number(modelValue) === year"
          @pointerdown.stop.prevent="choose(year)"
          @click="choose(year)"
        >
          {{ year }}<Check v-if="Number(modelValue) === year" :size="12" />
        </button>
        <p v-if="!filtered.length" role="status">선택할 수 있는 연도가 없습니다.</p>
      </div>
      <button class="clear-button" type="button" @click="choose('')">선택 안 함</button>
    </div>
  </div>
</template>

<style scoped>
.birth-year-picker {
  position: relative;
}
.birth-year-picker button {
  font: inherit;
  cursor: pointer;
  color: var(--text);
}
.year-trigger {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  min-height: 49px;
  padding: 12px 13px;
  background: var(--surface);
  border: 1px solid var(--input-border);
  border-radius: 9px;
  text-align: left;
}
.year-trigger > svg {
  color: var(--text-muted);
  flex-shrink: 0;
}
.year-trigger span {
  flex: 1;
  font-size: 14px;
}
.placeholder {
  color: var(--text-muted);
}
.chevron {
  transition: transform 0.15s;
}
.expanded {
  transform: rotate(180deg);
}
.year-trigger:disabled {
  opacity: 0.5;
  cursor: default;
}
.year-trigger:focus-visible,
.year-option:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 2px;
}
.year-panel {
  position: absolute;
  top: calc(100% + 8px);
  left: 0;
  width: max(100%, 268px);
  max-width: calc(100vw - 64px);
  padding: 16px;
  z-index: 40;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 14px;
  box-shadow: var(--shadow);
}
.panel-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 12px;
}
.panel-heading strong {
  color: var(--text);
  font-size: 13px;
}
.panel-heading span {
  font-size: 11px;
  color: var(--text-muted);
}
.search-box {
  display: flex;
  flex-direction: row;
  align-items: center;
  gap: 6px;
  padding: 0 10px;
  margin-bottom: 12px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--surface-soft);
  color: var(--text-muted);
}
.search-box input {
  border: 0;
  background: transparent;
  padding: 9px 0;
  color: var(--text);
  width: 100%;
  min-width: 0;
  font: inherit;
  font-size: 13px;
  outline: none;
}
.search-box:focus-within {
  outline: 2px solid var(--focus);
}
.year-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 5px;
  max-height: 208px;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
}
.year-option {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 3px;
  padding: 10px 2px;
  background: transparent;
  border: 0;
  border-radius: 7px;
  font-size: 13px !important;
}
.year-option:hover {
  background: var(--surface-soft);
}
.year-option.selected {
  background: var(--accent-soft);
  color: var(--accent);
  font-weight: 700;
}
.year-grid p {
  grid-column: 1 / -1;
  color: var(--text-muted);
  font-size: 13px;
}
.clear-button {
  display: block;
  width: 100%;
  margin-top: 12px;
  padding: 10px 0 0;
  border: 0;
  border-top: 1px solid var(--border);
  background: transparent;
  color: var(--text-secondary) !important;
  font-size: 12px !important;
}
</style>
