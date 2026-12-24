<script setup>
import SectionTabs from '@/components/SectionTabs.vue'
import { onMounted, onUnmounted, ref } from 'vue'
import GoalAmountInput from '@/components/GoalAmountInput.vue'
import { useRoute } from 'vue-router'
import { getGoalHistory, getMonthlyGoal, putMonthlyGoal } from '@/api/goals'

const selectedMonth = ref(
  new Intl.DateTimeFormat('sv-SE', {
    timeZone: 'Asia/Seoul',
    year: 'numeric',
    month: '2-digit',
  }).format(new Date()),
)
const requestedMonth = useRoute().query.month
if (typeof requestedMonth === 'string' && /^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(requestedMonth))
  selectedMonth.value = requestedMonth
const goal = ref(null)
const history = ref([])
const amount = ref('1000000')
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const message = ref('')

const formatMoney = (value) => Number(value).toLocaleString('ko-KR') + '원'

async function loadGoals() {
  loading.value = true
  error.value = ''
  message.value = ''
  try {
    const [goalResponse, historyResponse] = await Promise.all([
      getMonthlyGoal(selectedMonth.value),
      getGoalHistory(),
    ])
    goal.value = goalResponse.data.data
    history.value = historyResponse.data.data
    amount.value = String(goal.value.targetAmount)
  } catch (err) {
    goal.value = null
    amount.value = '1000000'
    error.value = err.response?.data?.message || '목표를 불러오지 못했습니다.'
  } finally {
    loading.value = false
  }
}

async function saveGoal() {
  const raw = amount.value.trim()
  const parsed = Number(raw)
  if (!/^\d+$/.test(raw) || !Number.isSafeInteger(parsed) || parsed <= 0) {
    error.value = '목표 지출액은 1원 이상의 정수로 입력해주세요.'
    return
  }
  saving.value = true
  error.value = ''
  message.value = ''
  try {
    await putMonthlyGoal(selectedMonth.value, parsed)
    await loadGoals()
    message.value = `${selectedMonth.value} 목표를 저장했습니다.`
  } catch (err) {
    error.value = err.response?.data?.message || '목표를 저장하지 못했습니다.'
  } finally {
    saving.value = false
  }
}

function selectHistory(month) {
  selectedMonth.value = month
  loadGoals()
}

onMounted(() => {
  loadGoals()
  window.addEventListener('monthly-goal-updated', loadGoals)
})
onUnmounted(() => window.removeEventListener('monthly-goal-updated', loadGoals))
</script>

<template>
  <main class="goal-page">
    <SectionTabs :month="selectedMonth" />
    <header class="page-heading">
      <h1>월별 목표 지출액</h1>
      <p>나에게 맞는 예산을 정하고, 월별 목표 기록을 확인하세요.</p>
    </header>
    <div class="goal-columns">
      <section class="card">
        <label for="goal-month">조회할 월</label>
        <input
          id="goal-month"
          v-model="selectedMonth"
          type="month"
          :disabled="loading || saving"
          @change="loadGoals"
        />
        <p v-if="loading" role="status">목표를 불러오는 중입니다.</p>
        <template v-else-if="goal">
          <p>
            적용 목표: <strong>{{ formatMoney(goal.targetAmount) }}</strong>
          </p>
          <p v-if="!goal.explicitlySet" class="note">
            {{ goal.inheritedFrom }} 목표가 적용 중입니다. 이 달의 목표를 저장하면 별도 기록이
            생깁니다.
          </p>
        </template>

        <form @submit.prevent="saveGoal">
          <label for="target-amount">이 달의 목표 지출액 (원)</label>
          <GoalAmountInput id="target-amount" v-model="amount" :disabled="loading || saving" />
          <p class="note">위 / 아래 버튼으로 10,000원씩 조정할 수 있어요.</p>
          <button type="submit" :disabled="loading || saving || !selectedMonth">
            {{ saving ? '저장 중...' : '목표 저장' }}
          </button>
        </form>
        <p v-if="error" role="alert" class="error">{{ error }}</p>
        <p v-if="message" role="status">{{ message }}</p>
      </section>

      <section class="card">
        <h2>월별 설정 기록</h2>
        <p class="note">
          직접 설정한 월만 표시됩니다. 목표를 수정하면 해당 월의 금액이 갱신됩니다.
        </p>
        <p v-if="!loading && history.length === 0" class="note">
          아직 설정한 월별 목표가 없습니다.
        </p>
        <ul>
          <li v-for="entry in history" :key="entry.goalMonth">
            <button
              type="button"
              :disabled="loading || saving"
              @click="selectHistory(entry.goalMonth)"
            >
              {{ entry.goalMonth }}
            </button>
            <span>{{ formatMoney(entry.targetAmount) }}</span>
          </li>
        </ul>
      </section>
    </div>
  </main>
</template>

<style scoped>
.goal-page {
  width: 100%;
}
.goal-columns {
  display: grid;
  grid-template-columns: 1.15fr 1fr;
  gap: 24px;
  align-items: start;
}
@media (max-width: 900px) {
  .goal-columns {
    grid-template-columns: 1fr;
  }
}
.card {
  margin-top: 0;
  padding: 24px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface);
}
label {
  display: block;
  margin: 12px 0 8px;
  font-weight: 600;
}
input {
  box-sizing: border-box;
  width: 100%;
  padding: 12px;
  border: 1px solid var(--input-border);
  border-radius: 8px;
  font: inherit;
}
form {
  margin-top: 20px;
}
form button {
  margin-top: 12px;
  padding: 12px 18px;
  border: 0;
  border-radius: 8px;
  background: var(--primary);
  color: var(--on-primary);
  cursor: pointer;
}
button:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.note {
  color: var(--text-muted);
  font-size: 14px;
}
.error {
  color: var(--danger);
}
ul {
  padding: 0;
  list-style: none;
}
li {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
  border-top: 1px solid var(--border);
}
li button {
  border: 0;
  background: none;
  color: var(--accent);
  text-decoration: underline;
  cursor: pointer;
}
</style>
