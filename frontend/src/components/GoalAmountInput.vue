<script setup>
import { computed } from 'vue'
import { DEFAULT_GOAL, koreanAmount } from '@/utils/goalAmount'
import { ChevronDown, ChevronUp } from '@lucide/vue'

const props = defineProps({
  modelValue: { type: [String, Number], default: '' },
  id: { type: String, required: true },
  disabled: Boolean,
  placeholder: { type: String, default: '1,000,000' },
})
const emit = defineEmits(['update:modelValue'])
const amount = computed(() => Number(props.modelValue || DEFAULT_GOAL))
const displayAmount = computed(() => {
  const text = String(props.modelValue ?? '')
  return /^\d+$/.test(text) ? BigInt(text).toLocaleString('ko-KR') : text
})
function adjust(delta) {
  if (props.disabled) return
  const current = Number.isSafeInteger(amount.value) ? amount.value : DEFAULT_GOAL
  const next = current + delta
  if (next > 0 && Number.isSafeInteger(next)) emit('update:modelValue', String(next))
}
</script>

<template>
  <div class="amount-input">
    <input
      :id="id"
      :aria-describedby="`${id}-amount-text`"
      :value="displayAmount"
      type="text"
      inputmode="numeric"
      pattern="[0-9,]+"
      :placeholder="placeholder"
      :disabled="disabled"
      required
      @input="emit('update:modelValue', $event.target.value.replace(/[^0-9]/g, ''))"
      @keydown.up.prevent="adjust(10000)"
      @keydown.down.prevent="adjust(-10000)"
    />
    <span aria-hidden="true">원</span>
    <div class="stepper" role="group" aria-label="목표 금액 조정">
      <button
        type="button"
        aria-label="목표 지출액 10,000원 늘리기"
        :disabled="disabled"
        @click="adjust(10000)"
      >
        <ChevronUp :size="15" />
      </button>
      <button
        type="button"
        aria-label="목표 지출액 10,000원 줄이기"
        :disabled="disabled || amount <= 10000"
        @click="adjust(-10000)"
      >
        <ChevronDown :size="15" />
      </button>
    </div>
  </div>
  <p :id="`${id}-amount-text`" class="amount-description" aria-live="polite">
    {{ koreanAmount(modelValue) }}
  </p>
</template>

<style scoped>
.amount-description {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--text-secondary);
}
.amount-input {
  display: flex;
  align-items: center;
  border: 1px solid var(--input-border);
  border-radius: 10px;
  background: var(--surface);
  padding: 4px;
  gap: 4px;
}
.amount-input input {
  width: 100%;
  min-width: 0;
  border: 0;
  border-radius: 6px;
  padding: 10px 6px;
  background: transparent;
  color: var(--text);
  font: inherit;
  text-align: right;
}
.stepper {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex-shrink: 0;
}
.amount-input button {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 24px;
  padding: 0;
  margin: 0;
  flex-shrink: 0;
  border: 0;
  border-radius: 5px;
  background: var(--surface-soft);
  color: var(--text-secondary);
  cursor: pointer;
}
.amount-input button:disabled {
  opacity: 0.4;
  cursor: default;
}
.amount-input span {
  font-size: 13px;
  color: var(--text-muted);
  padding-right: 6px;
}
.amount-input:focus-within {
  outline: 2px solid var(--focus);
  outline-offset: 2px;
}
</style>
