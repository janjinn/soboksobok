<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { signupUser, checkLoginId } from '@/api/user'
import ThemeToggle from '@/components/ThemeToggle.vue'
import BirthYearPicker from '@/components/BirthYearPicker.vue'
import GoalAmountInput from '@/components/GoalAmountInput.vue'
import ServiceSymbol from '@/components/ServiceSymbol.vue'

const router = useRouter()

const form = reactive({
  loginId: '',
  password: '',
  passwordConfirm: '',
  targetAmount: 1000000,
})

const birthYear = ref('')
const currentYear = Number(
  new Intl.DateTimeFormat('en', { timeZone: 'Asia/Seoul', year: 'numeric' }).format(new Date()),
)
const birthYears = Array.from(
  { length: 2025 - Math.max(1900, currentYear - 150) + 1 },
  (_, index) => 2025 - index,
)
const passwordsMatch = computed(
  () => form.passwordConfirm.length > 0 && form.password === form.passwordConfirm,
)
const errorMessage = ref('')
const loading = ref(false)
const checkingId = ref(false)
const checkedId = ref('')
const idMessage = ref('')
const idAvailable = computed(() => checkedId.value !== '' && checkedId.value === form.loginId)
let idCheckVersion = 0
watch(
  () => form.loginId,
  () => {
    idCheckVersion++
    checkedId.value = ''
    idMessage.value = ''
    checkingId.value = false
  },
  { flush: 'sync' },
)
async function checkId() {
  if (checkingId.value || loading.value) return
  checkedId.value = ''
  if (!/^[A-Za-z0-9_]{4,50}$/.test(form.loginId)) {
    idMessage.value = '영문, 숫자, _를 사용한 4~50자를 입력해주세요.'
    return
  }
  const loginId = form.loginId
  const version = ++idCheckVersion
  checkingId.value = true
  idMessage.value = ''
  try {
    const response = await checkLoginId(loginId)
    if (version !== idCheckVersion || form.loginId !== loginId) return
    if (response.data.data.available) {
      checkedId.value = loginId
      idMessage.value = '사용 가능한 아이디입니다.'
    } else idMessage.value = '이미 사용 중인 아이디입니다.'
  } catch (error) {
    if (version === idCheckVersion)
      idMessage.value =
        error.response?.status === 404
          ? '중복 확인 API가 반영되지 않았습니다. 백엔드를 재시작해주세요.'
          : error.response?.data?.message || '아이디 중복 확인에 실패했습니다. 다시 시도해주세요.'
  } finally {
    if (version === idCheckVersion) checkingId.value = false
  }
}

const signup = async () => {
  errorMessage.value = ''
  if (loading.value) return
  if (!idAvailable.value) {
    errorMessage.value = '아이디 중복 확인을 완료해주세요.'
    return
  }

  // 비밀번호 일치 검사
  if (form.password !== form.passwordConfirm) {
    errorMessage.value = '비밀번호가 일치하지 않습니다.'
    return
  }

  if (birthYear.value !== '' && !birthYears.includes(Number(birthYear.value))) {
    errorMessage.value = '출생연도는 목록에서 선택해주세요.'
    return
  }
  // 목표 지출액 검사
  if (
    !/^\d+$/.test(String(form.targetAmount)) ||
    !Number.isSafeInteger(Number(form.targetAmount)) ||
    Number(form.targetAmount) <= 0
  ) {
    errorMessage.value = '목표 지출액을 입력해주세요.'
    return
  }

  loading.value = true

  try {
    await signupUser({
      ...form,
      age: birthYear.value === '' ? null : currentYear - Number(birthYear.value),
      targetAmount: Number(form.targetAmount),
    })

    alert('회원가입이 완료되었습니다.')

    router.push('/login')
  } catch (error) {
    if (error.response?.data?.code === 'DUPLICATE_LOGIN_ID') {
      checkedId.value = ''
      idMessage.value = '이미 사용 중인 아이디입니다. 다른 아이디를 입력해주세요.'
    }
    errorMessage.value = error.response?.data?.message || '회원가입에 실패했습니다.'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main class="signup-page">
    <header class="signup-header">
      <RouterLink to="/login" class="brand"
        ><ServiceSymbol />소복소복</RouterLink
      >
      <ThemeToggle />
    </header>
    <form class="signup-form" @submit.prevent="signup">
      <h1>회원가입</h1>
      <p class="signup-steps">01 계정 정보 → 02 목표 지출액 설정</p>
      <div class="signup-columns">
        <section class="panel">
          <h2>계정 정보</h2>
          <div class="signup-fields">
            <div class="id-field">
              <label for="signup-id">아이디</label>
              <div class="id-input-row">
                <input
                  id="signup-id"
                  v-model="form.loginId"
                  type="text"
                  placeholder="영문, 숫자, _ 4~50자"
                  pattern="[A-Za-z0-9_]{4,50}"
                  minlength="4"
                  maxlength="50"
                  autocomplete="username"
                  :disabled="loading"
                  aria-describedby="id-check-message"
                  required
                />
                <button
                  type="button"
                  class="id-check-button"
                  :disabled="checkingId || loading || !form.loginId"
                  @click="checkId"
                >
                  {{ checkingId ? '확인 중…' : '중복 확인' }}
                </button>
              </div>
              <p
                id="id-check-message"
                class="id-check-message"
                :class="{ available: idAvailable }"
                role="status"
                aria-live="polite"
              >
                {{ idMessage || '가입 전 아이디 중복 확인을 해주세요.' }}
              </p>
            </div>
            <div class="birth-year-field">
              <label for="signup-birth-year">출생연도 (선택)</label>
              <BirthYearPicker
                id="signup-birth-year"
                v-model="birthYear"
                :years="birthYears"
                :disabled="loading"
              />
            </div>
            <label for="signup-password"
              >비밀번호
              <input
                id="signup-password"
                v-model="form.password"
                type="password"
                placeholder="비밀번호 8자 이상"
                minlength="8"
                maxlength="72"
                autocomplete="new-password"
                required
              />
            </label>
            <label for="signup-confirm"
              >비밀번호 확인
              <input
                id="signup-confirm"
                v-model="form.passwordConfirm"
                type="password"
                placeholder="비밀번호를 다시 입력해주세요"
                :aria-invalid="form.passwordConfirm.length > 0 && !passwordsMatch"
                aria-describedby="password-match"
                maxlength="72"
                autocomplete="new-password"
                required
              />
            </label>
            <p
              v-if="form.passwordConfirm.length"
              id="password-match"
              class="password-match"
              :class="{ matched: passwordsMatch }"
              role="status"
              aria-live="polite"
            >
              {{ passwordsMatch ? '비밀번호가 일치합니다.' : '비밀번호가 일치하지 않습니다.' }}
            </p>
          </div>
        </section>
        <section class="panel signup-goal">
          <h2>월 목표 지출액</h2>
          <label for="signup-goal">매월 사용할 수 있는 금액 (원)</label>
          <GoalAmountInput id="signup-goal" v-model="form.targetAmount" :disabled="loading" />
          <p>기본 1,000,000원 · 위 / 아래 버튼으로 10,000원씩 조정할 수 있어요.</p>
          <p>목표는 가입 후에도 월별로 수정할 수 있어요.</p>
          <p v-if="errorMessage" class="error-message" role="alert">{{ errorMessage }}</p>
          <button
            type="submit"
            :disabled="loading || checkingId || !passwordsMatch || !idAvailable"
          >
            {{ loading ? '가입 처리 중…' : '가입하고 시작하기' }}
          </button>
          <RouterLink to="/login" class="signup-login">이미 계정이 있으신가요? 로그인</RouterLink>
        </section>
      </div>
    </form>
  </main>
</template>

<style scoped>
.id-field {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.id-input-row {
  display: flex;
  gap: 8px;
  align-items: stretch;
}
.id-input-row input {
  min-width: 0;
  flex: 1;
}
.id-check-button {
  flex-shrink: 0;
  padding: 0 10px;
  border: 1px solid var(--input-border);
  border-radius: 8px;
  background: var(--accent-soft);
  color: var(--accent);
  font: inherit;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}
.id-check-button:disabled {
  opacity: 0.5;
  cursor: default;
}
.id-check-message {
  margin: 0;
  font-size: 12px;
  color: var(--text-muted);
}
.id-check-message.available {
  color: var(--success);
}

.birth-year-field {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.password-match {
  margin: 0;
  grid-column: 1 / -1;
  font-size: 13px;
  color: var(--danger);
}
.password-match.matched {
  color: var(--success);
}
</style>
