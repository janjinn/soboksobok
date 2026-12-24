<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { putMonthlyGoal } from '@/api/goals'
import GoalAmountInput from './GoalAmountInput.vue'
import { DEFAULT_GOAL } from '@/utils/goalAmount'

const auth = useAuthStore()
const open = ref(false)
const amount = ref(String(DEFAULT_GOAL))
const saving = ref(false)
const error = ref('')
let month = ''
let key = ''
let timer
function check() {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Seoul',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(new Date())
  const part = (type) => parts.find((p) => p.type === type)?.value
  if (part('day') !== '01' || !auth.user || open.value) return
  month = `${part('year')}-${part('month')}`
  key = `sobok-goal-prompt:${auth.user.userId ?? auth.user.loginId}:${month}`
  if (localStorage.getItem(key)) return
  amount.value = String(DEFAULT_GOAL)
  error.value = ''
  open.value = true
}
function close() {
  localStorage.setItem(key, 'seen')
  open.value = false
}
async function save() {
  if (saving.value) return
  if (
    !/^\d+$/.test(String(amount.value)) ||
    !Number.isSafeInteger(Number(amount.value)) ||
    Number(amount.value) <= 0
  ) {
    error.value = '목표 금액을 1원 이상의 정수로 입력해주세요.'
    return
  }
  saving.value = true
  try {
    await putMonthlyGoal(month, Number(amount.value))
    close()
    window.dispatchEvent(new Event('monthly-goal-updated'))
  } catch (e) {
    error.value = e.response?.data?.message || '목표를 저장하지 못했습니다. 다시 시도해주세요.'
  } finally {
    saving.value = false
  }
}
onMounted(() => {
  check()
  timer = window.setInterval(check, 60_000)
  document.addEventListener('visibilitychange', check)
})
onUnmounted(() => {
  clearInterval(timer)
  document.removeEventListener('visibilitychange', check)
})
</script>

<template>
  <Teleport to="body">
    <div v-if="open" class="goal-prompt-backdrop">
      <form
        class="goal-prompt"
        role="dialog"
        aria-modal="true"
        aria-labelledby="monthly-goal-title"
        @submit.prevent="save"
      >
        <h2 id="monthly-goal-title">새로운 달의 목표를 설정해주세요</h2>
        <p>{{ month }} 월 목표 지출액입니다. 기본 금액은 100만원입니다.</p>
        <label for="monthly-goal-amount">목표 지출액</label>
        <GoalAmountInput id="monthly-goal-amount" v-model="amount" :disabled="saving" />
        <p v-if="error" role="alert">{{ error }}</p>
        <div class="goal-prompt-actions">
          <button type="button" :disabled="saving" @click="close">나중에 설정</button>
          <button type="submit" :disabled="saving">{{ saving ? '저장 중…' : '목표 저장' }}</button>
        </div>
      </form>
    </div>
  </Teleport>
</template>

<style scoped>
.goal-prompt-backdrop {
  position: fixed;
  inset: 0;
  z-index: 1000;
  background: #0006;
  display: grid;
  place-items: center;
  padding: 20px;
}
.goal-prompt {
  width: min(440px, 100%);
  box-sizing: border-box;
  padding: 28px;
  border-radius: 20px;
  background: var(--surface);
  color: var(--text);
  box-shadow: 0 12px 48px #0003;
}
.goal-prompt h2 {
  font-size: 20px;
}
.goal-prompt p {
  font-size: 14px;
  line-height: 1.6;
}
.goal-prompt-actions {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
  margin-top: 20px;
}
.goal-prompt button {
  padding: 10px 14px;
  border: 1px solid var(--input-border);
  border-radius: 10px;
  background: var(--accent-soft);
  color: var(--text);
  cursor: pointer;
}
</style>
