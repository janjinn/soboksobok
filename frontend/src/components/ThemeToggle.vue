<script setup>
import { Moon, Sun } from '@lucide/vue'
import { useThemeStore } from '@/stores/theme'
const theme = useThemeStore()
</script>

<template>
  <button
    class="theme-toggle"
    type="button"
    :aria-pressed="theme.mode === 'dark'"
    :aria-label="theme.mode === 'dark' ? '밝은 모드로 전환' : '다크모드로 전환'"
    @click="theme.toggle"
  >
    <Sun v-if="theme.mode === 'dark'" :size="18" aria-hidden="true" />
    <Moon v-else :size="18" aria-hidden="true" />
    <span>{{ theme.mode === 'dark' ? '밝은 모드' : '다크모드' }}</span>
  </button>
</template>
