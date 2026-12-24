<script setup>
import { Check } from '@lucide/vue'
import { categoryIcons } from './categoryIcons'

const selected = defineModel({ type: String, required: true })
</script>

<template>
  <fieldset>
    <legend>
      아이콘 <span>{{ categoryIcons[selected].label }}</span>
    </legend>
    <div class="icons">
      <label v-for="(option, key) in categoryIcons" :key="key" :title="option.label">
        <input
          v-model="selected"
          type="radio"
          name="category-icon"
          :value="key"
          :aria-label="option.label"
        />
        <component :is="option.icon" :size="22" aria-hidden="true" />
        <Check
          v-if="selected === key"
          class="check"
          :size="12"
          :stroke-width="3"
          aria-hidden="true"
        />
      </label>
    </div>
  </fieldset>
</template>

<style scoped>
fieldset {
  padding: 0;
  border: 0;
  min-width: 0;
  margin: 22px 0 0;
}
legend {
  padding: 0;
  font-size: 14px;
  font-weight: 600;
}
legend span {
  margin-left: 6px;
  color: var(--merged-muted, #506d87);
  font-weight: 400;
}
.icons {
  margin-top: 10px;
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
}
label {
  position: relative;
  display: grid;
  place-items: center;
  min-height: 46px;
  color: var(--merged-text, #315e87);
  background: var(--merged-surface, #f0f6fc);
  border-radius: 10px;
}
label:hover {
  background: var(--merged-soft, #dcecf8);
}
label:has(:checked) {
  color: var(--on-primary);
  background: var(--merged-primary, #315e87);
}
label:has(:focus-visible) {
  outline: 2px solid var(--focus);
  outline-offset: 2px;
}
input {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  margin: 0;
  opacity: 0;
  cursor: pointer;
}
.check {
  position: absolute;
  right: 2px;
  top: 2px;
}
@media (max-width: 390px) {
  .icons {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}
</style>
