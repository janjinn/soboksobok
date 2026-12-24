<script setup>
import { ChevronDown } from '@lucide/vue'

const props = defineProps({
  modelValue: String,
  label: { type: String, required: true },
  disabled: Boolean,
})
const emit = defineEmits(['update:modelValue'])

// 저장에 실패해도 선택값은 마지막으로 확인된 상태를 유지한다.
function change(event) {
  const next = event.target.value
  event.target.value = props.modelValue ?? ''
  emit('update:modelValue', next)
}
</script>

<template>
  <div class="tag-control" :class="modelValue">
    <select
      :value="modelValue ?? ''"
      :aria-label="label + ' 지출 태그'"
      :disabled="disabled"
      @change="change"
    >
      <option v-if="!modelValue" disabled value="">미지정</option>
      <option value="FIXED">#고정지출</option>
      <option value="VARIABLE">#변동지출</option>
    </select>
    <ChevronDown :size="14" aria-hidden="true" />
  </div>
</template>

<style scoped>
.tag-control {
  position: relative;
  display: inline-flex;
  color: var(--merged-text, #405674);
  background: var(--merged-soft, #eef2f6);
  border-radius: 9px;
}
.FIXED {
  color: var(--tag-fixed, #684598);
  background: var(--tag-fixed-soft, #f1ecff);
}
.VARIABLE {
  color: var(--tag-variable, #28696c);
  background: var(--tag-variable-soft, #e8f4f2);
}
select {
  appearance: none;
  width: 100%;
  min-height: 36px;
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  padding: 7px 26px 7px 10px;
  background: transparent;
  border: 0;
  color: inherit;
  border-radius: inherit;
  cursor: pointer;
}
select:hover {
  box-shadow: inset 0 0 0 1px currentColor;
}
select:disabled {
  cursor: wait;
  opacity: 0.65;
}
option {
  color: var(--merged-text, #192e4c);
  background: var(--surface);
}
svg {
  position: absolute;
  right: 8px;
  top: 50%;
  transform: translateY(-50%);
  pointer-events: none;
}
</style>
