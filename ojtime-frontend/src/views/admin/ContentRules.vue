<script setup lang="ts">
import { useRouter } from 'vue-router'
import AuditAiSettings from '@/components/admin/AuditAiSettings.vue'
import RLink from '@/components/RLink.vue'
import { useUserStore } from '@/stores/user'

const router = useRouter()
const user = useUserStore()
</script>

<template>
  <section class="content-rules">
    <header>
      <h1>自动审核配置</h1>
      <p>配置讨论与私信的自动送审范围、审核服务和每日额度。</p>
      <div class="related-links">
        <RLink v-if="user.can('system.sensitive')" to="/admin/sensitive">敏感词与限流</RLink>
        <RLink to="/admin/content-limits">字数限制</RLink>
      </div>
    </header>
    <AuditAiSettings @goto-settings="router.push({ path: '/admin/ai-hub', query: { tab: 'settings' } })" />
  </section>
</template>

<style scoped>
.content-rules { display: grid; gap: 16px; }
h1 { margin: 0; font-size: 26px; }
p { margin: 6px 0 0; color: var(--oj-text-secondary); }
.related-links { display: flex; flex-wrap: wrap; gap: 12px; margin-top: 10px; font-size: 14px; }
</style>
