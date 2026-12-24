import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import { loginUser, logoutUser, getMyInfo } from '@/api/user'

export const useAuthStore = defineStore('auth', () => {
  // State
  const user = ref(null)
  const initialized = ref(false)

  // Getter
  const isLoggedIn = computed(() => {
    return user.value !== null
  })

  // 로그인
  const login = async (loginData) => {
    const response = await loginUser(loginData)

    user.value = response.data.data
    initialized.value = true

    return user.value
  }

  // 새로고침 후 로그인 상태 복구
  const restore = async () => {
    try {
      const response = await getMyInfo()

      user.value = response.data.data
    } catch (error) {
      user.value = null

      if (error.response?.status !== 401) {
        throw error
      }
    }

    initialized.value = true
  }

  // 로그아웃
  const logout = async () => {
    try {
      await logoutUser()
    } catch (error) {
      // 이미 세션이 만료된 경우
      if (error.response?.status !== 401) {
        throw error
      }
    }

    user.value = null
    initialized.value = true
  }

  const clearSession = () => {
    user.value = null
    initialized.value = true
  }

  return {
    clearSession,
    user,
    initialized,
    isLoggedIn,
    login,
    restore,
    logout,
  }
})
