<script setup>
import { ref, provide } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { LogOut, Menu, X } from '@lucide/vue'
import ServiceSymbol from './ServiceSymbol.vue'

import { useAuthStore } from '@/stores/auth'
import ThemeToggle from './ThemeToggle.vue'
import { ledgerPages } from '@/router/ledgerPages'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
function menuTarget(name) {
  const monthly = ['goals', 'expense-tags', 'monthly-report', 'consumption-analysis']
  if (route.name === 'home' && monthly.includes(name)) {
    return { name, query: { month: route.query.month } }
  }
  return { name }
}
const menuOpen = ref(false)
const leaving = ref(false)
const pageBusy = ref(false)
provide('pageBusy', pageBusy)
const error = ref('')
const links = ledgerPages.filter((page) => page.meta?.menu)

async function logout() {
  if (pageBusy.value) return
  leaving.value = true
  error.value = ''
  try {
    await auth.logout()
    await router.push('/login')
  } catch (err) {
    error.value = err.response?.data?.message || '로그아웃하지 못했습니다.'
  } finally {
    leaving.value = false
  }
}
</script>

<template>
  <div class="app-layout">
    <a class="skip-link" href="#page-content">본문으로 이동</a>
    <header class="app-header">
      <RouterLink to="/" class="brand"><ServiceSymbol />소복소복</RouterLink>
      <div class="header-actions">
        <div id="ledger-actions"></div>
        <span class="user-label">{{ auth.user?.loginId }}님</span>
        <ThemeToggle />
        <button
          class="menu-toggle icon-button"
          type="button"
          :aria-expanded="menuOpen"
          aria-controls="main-navigation"
          :aria-label="menuOpen ? '메뉴 닫기' : '메뉴 열기'"
          @click="menuOpen = !menuOpen"
        >
          <X v-if="menuOpen" :size="22" /><Menu v-else :size="22" />
        </button>
      </div>
    </header>
    <aside id="main-navigation" class="app-sidebar" :class="{ 'is-open': menuOpen }">
      <p class="nav-caption">MY LEDGER</p>
      <nav aria-label="주 메뉴">
        <RouterLink
          v-for="link in links"
          :key="link.name"
          :to="menuTarget(link.name)"
          :exact-active-class="'is-active'"
          class="nav-link section-theme"
          :data-section="link.meta.tone"
          :class="{ 'is-active': $route.meta.activeMenu === link.name }"
          @click="menuOpen = false"
        >
          <component :is="link.meta.icon" :size="19" aria-hidden="true" />{{ link.meta.menu }}
        </RouterLink>
      </nav>
      <div class="sidebar-footer">
        <p>작은 기록이 쌓여<br />더 나은 소비 습관으로.</p>
        <button type="button" class="logout-button" :disabled="leaving || pageBusy" @click="logout">
          <LogOut :size="17" aria-hidden="true" />{{ leaving ? '로그아웃 중…' : '로그아웃' }}
        </button>
        <p v-if="error" class="error-message" role="alert">{{ error }}</p>
      </div>
    </aside>
    <div
      id="page-content"
      class="app-content section-theme"
      :data-section="route.meta.tone || 'home'"
      tabindex="-1"
    >
      <slot />
    </div>
  </div>
</template>
