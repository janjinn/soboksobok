<script setup>
import { ledgerPages } from '@/router/ledgerPages'

const menu = ledgerPages.filter((page) => page.meta?.menu)
</script>

<template>
  <nav aria-label="가계부">
    <b>MY LEDGER</b>
    <RouterLink
      v-for="page in menu"
      :key="page.name"
      :to="{ name: page.name }"
      :class="{ 'active-section': $route.meta.activeMenu === page.name }"
    >
      <component :is="page.meta.icon" :size="18" aria-hidden="true" />
      {{ page.meta.menu }}
    </RouterLink>
  </nav>
</template>

<style scoped>
nav {
  padding: 32px 16px;
  background: #fff;
  border-right: 1px solid #e5ebf4;
}
b {
  font-size: 11px;
  color: #62799b;
  display: block;
  margin: 0 14px 22px;
  letter-spacing: 0.09em;
}
a {
  display: flex;
  align-items: center;
  padding: 14px;
  gap: 12px;
  font-size: 14px;
  font-weight: 500;
  color: #4e6587;
  border-radius: 9px;
  margin-bottom: 6px;
  text-decoration: none;
  white-space: nowrap;
}
a:hover {
  background: #f0f5fc;
}
a.router-link-exact-active,
a.active-section {
  background: #e9f1fd;
  color: #255ca4;
  font-weight: 700;
}
@media (max-width: 980px) {
  nav {
    display: flex;
    flex-wrap: wrap;
    padding: 6px 16px;
    border-bottom: 1px solid #e5ebf4;
    gap: 6px;
  }
  b {
    display: none;
  }
  a {
    margin: 0;
    padding: 10px;
    gap: 7px;
  }
}
@media (max-width: 540px) {
  nav {
    justify-content: space-around;
    padding: 6px;
  }
  a {
    font-size: 13px;
    padding: 10px 8px;
  }
}
</style>
