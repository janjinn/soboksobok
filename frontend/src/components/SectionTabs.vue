<script setup>
import { useRoute } from 'vue-router'
import { ledgerPages } from '@/router/ledgerPages'

defineProps({ month: { type: String, required: true } })
const route = useRoute()
const group = route.meta.activeMenu || route.name
const parent = ledgerPages.find((page) => page.name === group)
const tabs = [
  parent,
  ...ledgerPages.filter((page) => page.meta?.activeMenu === group && page.meta.tab),
]
</script>

<template>
  <nav class="section-tabs" :aria-label="parent.meta.menu">
    <RouterLink v-for="tab in tabs" :key="tab.name" :to="{ name: tab.name, query: { month } }">
      {{ tab.meta.tab }}
    </RouterLink>
  </nav>
</template>

<style scoped>
.section-tabs {
  display: flex;
  gap: 6px;
  border-bottom: 1px solid var(--border);
  margin: 0 0 24px;
}
a {
  font-size: 15px;
  padding: 8px 16px 12px;
  color: var(--text-secondary);
  text-decoration: none;
  border-bottom: 3px solid transparent;
}
a:hover,
.router-link-exact-active {
  color: var(--accent);
  border-color: currentColor;
  font-weight: 700;
}
</style>
