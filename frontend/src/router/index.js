import { createRouter, createWebHistory } from 'vue-router'

import { useAuthStore } from '@/stores/auth'

import LedgerLayout from '@/layouts/LedgerLayout.vue'
import { ledgerPages } from './ledgerPages'
import LoginView from '@/views/LoginView.vue'
import SignupView from '@/views/SignupView.vue'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),

  routes: [
    {
      path: '/',
      component: LedgerLayout,
      meta: { requiresAuth: true },
      children: ledgerPages,
    },

    {
      path: '/login',
      name: 'login',
      component: LoginView,
      meta: {
        guestOnly: true,
      },
    },

    {
      path: '/signup',
      name: 'signup',
      component: SignupView,
      meta: {
        guestOnly: true,
      },
    },
  ],
})

// Navigation Guard
router.beforeEach(async (to) => {
  const authStore = useAuthStore()

  // 최초 접속 또는 보호된 화면 접근
  if (!authStore.initialized || to.meta.requiresAuth) {
    try {
      await authStore.restore()
    } catch (error) {
      console.error('인증 상태 조회 실패:', error)

      if (to.name !== 'login') {
        return { name: 'login' }
      }
    }
  }

  // 비로그인 사용자의 보호된 페이지 접근 차단
  if (to.meta.requiresAuth && !authStore.isLoggedIn) {
    return { name: 'login' }
  }

  // 로그인 사용자의 로그인 및 회원가입 접근 제한
  if (to.meta.guestOnly && authStore.isLoggedIn) {
    return { name: 'home' }
  }

  return true
})

export default router
