<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import ThemeToggle from '@/components/ThemeToggle.vue'
import ServiceSymbol from '@/components/ServiceSymbol.vue'

const router = useRouter()
const authStore = useAuthStore()

const form = reactive({
  loginId: '',
  password: '',
})

const errorMessage = ref('')
const loading = ref(false)

const login = async () => {
  errorMessage.value = ''
  loading.value = true

  try {
    // Pinia 로그인 Action 실행
    await authStore.login(form)

    // 로그인 성공 후 메인 페이지 이동
    router.push('/')
  } catch (error) {
    errorMessage.value = error.response?.data?.message || '로그인에 실패했습니다.'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main class="auth-container">
    <aside class="auth-intro">
      <RouterLink to="/login" class="brand"
        ><ServiceSymbol />소복소복</RouterLink
      >
      <div>
        <h2>우리 집 소비를<br />한눈에 관리해요</h2>
        <div class="intro-graphic" aria-hidden="true">
          <p>작은 소비도 차곡차곡 기록해요</p>
          <div class="intro-bars">
            <i style="--height: 46%"></i><i style="--height: 68%"></i><i style="--height: 54%"></i
            ><i style="--height: 84%"></i><i style="--height: 62%"></i>
          </div>
        </div>
      </div>
      <small>나에게 맞는 소비 습관, 소복소복과 함께.</small>
    </aside>
    <section class="auth-main" aria-label="로그인">
      <div class="auth-tools"><ThemeToggle /></div>
      <form class="auth-form" @submit.prevent="login">
        <h1>로그인</h1>
        <p class="auth-description">오늘의 소비 기록을 시작해보세요.</p>

        <label for="login-id">아이디</label>

        <input
          id="login-id"
          v-model="form.loginId"
          type="text"
          maxlength="50"
          placeholder="아이디를 입력해주세요"
          autocomplete="username"
          required
        />

        <label for="login-password">비밀번호</label>

        <input
          id="login-password"
          v-model="form.password"
          type="password"
          maxlength="72"
          placeholder="비밀번호를 입력해주세요"
          autocomplete="current-password"
          required
        />

        <p v-if="errorMessage" class="error-message" role="alert">
          {{ errorMessage }}
        </p>

        <button type="submit" :disabled="loading">
          {{ loading ? '로그인 중...' : '로그인' }}
        </button>

        <RouterLink to="/signup"> 계정이 없으신가요? 회원가입 </RouterLink>
      </form>
    </section>
  </main>
</template>
