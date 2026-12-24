<script setup>
import { computed, inject, onBeforeUnmount, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { withdrawUser } from '@/api/user'

const auth = useAuthStore()
const router = useRouter()
const pageBusy = inject('pageBusy', ref(false))
const password = ref('')
const acknowledged = ref(false)
const confirmationOpen = ref(false)
const submitting = ref(false)
const done = ref(false)
const error = ref('')
const ready = computed(() => password.value.length > 0 && acknowledged.value && !submitting.value)
watch([password, acknowledged], () => {
  confirmationOpen.value = false
  error.value = ''
})
watch(submitting, (value) => {
  pageBusy.value = value
})
onBeforeRouteLeave(() => !submitting.value || done.value)
function beforeUnload(event) {
  if (submitting.value && !done.value) {
    event.preventDefault()
    event.returnValue = ''
  }
}
window.addEventListener('beforeunload', beforeUnload)
onBeforeUnmount(() => {
  pageBusy.value = false
  password.value = ''
  window.removeEventListener('beforeunload', beforeUnload)
})
async function withdraw() {
  if (!ready.value || !confirmationOpen.value) return
  submitting.value = true
  error.value = ''
  try {
    const response = await withdrawUser(password.value)
    if (response.status !== 204) throw new Error('회원 탈퇴 결과를 확인할 수 없습니다.')
    done.value = true
    password.value = ''
    auth.clearSession()
    window.alert('회원 탈퇴가 완료되었습니다.')
  } catch (err) {
    error.value =
      err.response?.status === 401
        ? '로그인이 만료됐거나 이미 탈퇴한 계정입니다. 로그인 화면에서 계정 상태를 확인해주세요.'
        : !err.response
          ? '서버 응답을 받지 못했습니다. 연결을 확인한 뒤 다시 시도해주세요.'
          : err.response.status >= 500
            ? '서버에서 탈퇴 처리에 실패했습니다. 백엔드를 다시 빌드·재시작한 후에도 계속되면 서버 오류 로그를 확인해주세요.'
            : err.response?.status === 404 || err.response?.status === 405
              ? '회원 탈퇴 API가 반영되지 않았습니다. 백엔드를 다시 빌드하고 재시작해주세요.'
              : err.response?.data?.message || '회원 탈퇴에 실패했습니다.'
  } finally {
    submitting.value = false
  }
  if (done.value) await router.replace({ name: 'login' })
}
</script>

<template>
  <main class="account-page">
    <header>
      <h1>계정 설정</h1>
      <p>내 계정 정보를 확인하고 관리하세요.</p>
    </header>
    <section v-if="done" class="card" role="status">
      <h2>회원 탈퇴가 완료되었습니다.</h2>
      <p>계정과 관련 데이터가 삭제되었으며 로그아웃되었습니다.</p>
      <button class="primary" type="button" @click="router.replace({ name: 'login' })">
        로그인 화면으로
      </button>
    </section>
    <template v-else>
      <section class="card">
        <h2>내 계정</h2>
        <p class="login-id">{{ auth.user?.loginId }}</p>
      </section>
      <section class="card withdrawal">
        <h2>회원 탈퇴</h2>
        <p>탈퇴하면 다음 데이터가 영구 삭제되며 복구할 수 없습니다.</p>
        <ul>
          <li>회원 정보</li>
          <li>지출·상품·환불·취소 내역</li>
          <li>월별 목표 지출액</li>
          <li>사용자 정의 카테고리와 개인 분류 설정</li>
        </ul>
        <p>소비 분석·리포트·목표 성과도 더 이상 조회할 수 없습니다.</p>
        <form @submit.prevent="confirmationOpen = true">
          <label for="withdraw-password">현재 비밀번호</label>
          <input
            id="withdraw-password"
            v-model="password"
            type="password"
            autocomplete="current-password"
            maxlength="72"
            required
            :disabled="submitting"
          />
          <label class="agreement"
            ><input v-model="acknowledged" type="checkbox" :disabled="submitting" />데이터가 영구
            삭제되며 복구할 수 없음을 확인했습니다.</label
          >
          <p v-if="error" class="error" role="alert">{{ error }}</p>
          <button v-if="!confirmationOpen" class="danger" type="submit" :disabled="!ready">
            회원 탈퇴 진행
          </button>
          <div v-else class="confirmation" role="group" aria-label="회원 탈퇴 최종 확인">
            <strong>정말 탈퇴하시겠어요?</strong>
            <p>확정하면 계정과 위 데이터가 모두 삭제됩니다.</p>
            <div class="actions">
              <button type="button" :disabled="submitting" @click="confirmationOpen = false">
                취소</button
              ><button class="danger" type="button" :disabled="!ready" @click="withdraw">
                {{ submitting ? '탈퇴 처리 중…' : '탈퇴 확정' }}
              </button>
            </div>
          </div>
        </form>
      </section>
    </template>
  </main>
</template>

<style scoped>
.account-page {
  max-width: 720px;
  margin: 0 auto;
}
h1 {
  margin: 0;
  font-size: 26px;
}
header {
  margin-bottom: 28px;
}
h2 {
  margin: 0 0 16px;
  font-size: 18px;
}
p,
li {
  color: var(--text-secondary);
  font-size: 14px;
}
.card {
  padding: 28px;
  margin-bottom: 20px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 16px;
}
.login-id {
  color: var(--text);
  font-weight: 600;
}
.withdrawal {
  border-color: var(--danger-border);
}
ul {
  padding-left: 20px;
  line-height: 1.9;
}
form {
  margin-top: 24px;
}
label {
  display: block;
  font-size: 14px;
  margin-bottom: 8px;
}
input[type='password'] {
  width: 100%;
  padding: 12px;
  background: var(--surface-soft);
  color: var(--text);
  border: 1px solid var(--input-border);
  border-radius: 8px;
  font: inherit;
}
.agreement {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin: 20px 0;
  color: var(--text-secondary);
}
.agreement input {
  margin-top: 4px;
  accent-color: var(--primary);
}
button {
  padding: 10px 18px;
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text);
  font: inherit;
  border-radius: 8px;
  cursor: pointer;
}
button:disabled {
  opacity: 0.5;
  cursor: default;
}
.danger {
  background: var(--danger-soft);
  color: var(--danger);
  border-color: var(--danger-border);
}
.primary {
  background: var(--primary);
  color: var(--on-primary);
}
.confirmation {
  padding: 20px;
  border-radius: 12px;
  border: 1px solid var(--danger-border);
  background: var(--danger-soft);
}
.actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
.error {
  color: var(--danger);
}
@media (max-width: 480px) {
  .card {
    padding: 20px;
  }
}
</style>
