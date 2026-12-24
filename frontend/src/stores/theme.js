import { ref } from 'vue'
import { defineStore } from 'pinia'

const STORAGE_KEY = 'sobok-theme'

export const useThemeStore = defineStore('theme', () => {
  const mode = ref('light')

  function apply(value) {
    mode.value = value === 'dark' ? 'dark' : 'light'
    document.documentElement.dataset.theme = mode.value
    document.documentElement.style.colorScheme = mode.value
  }

  function initialize() {
    let saved
    try {
      saved = localStorage.getItem(STORAGE_KEY)
    } catch {
      /* Storage may be unavailable. */
    }
    apply(
      saved === 'light' || saved === 'dark'
        ? saved
        : window.matchMedia('(prefers-color-scheme: dark)').matches
          ? 'dark'
          : 'light',
    )
  }

  function toggle() {
    apply(mode.value === 'dark' ? 'light' : 'dark')
    try {
      localStorage.setItem(STORAGE_KEY, mode.value)
    } catch {
      /* Keep the current session usable. */
    }
  }

  return { mode, initialize, toggle }
})
