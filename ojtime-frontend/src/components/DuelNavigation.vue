<script setup lang="ts">
import { useRoute } from 'vue-router'
import RLink from '@/components/RLink.vue'
import { useSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const settings = useSettingsStore()
const user = useUserStore()
</script>

<template>
  <nav v-if="user.isLoggedIn && (settings.duelEnabled || route.name === 'duels' || route.name === 'duel-history')" class="duel-nav" aria-label="对战栏目">
    <RLink to="/duels" :aria-current="route.name === 'duels' ? 'page' : undefined">双人对战</RLink>
    <RLink to="/ladder" :aria-current="route.name === 'ladder' ? 'page' : undefined">天梯榜</RLink>
    <RLink to="/duels/history" :aria-current="route.name === 'duel-history' ? 'page' : undefined">对战记录</RLink>
  </nav>
</template>

<style scoped>
.duel-nav { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 16px; }
.duel-nav a { padding: 8px 14px; border-radius: 8px; color: var(--oj-text-secondary); text-decoration: none; }
.duel-nav a:hover, .duel-nav a:focus-visible { background: var(--el-fill-color-light); }
.duel-nav a[aria-current="page"] { color: var(--el-color-primary); background: var(--el-color-primary-light-9); font-weight: 600; }
</style>
