<script setup lang="ts">
import PageOutlet from '@/components/layout/PageOutlet.vue'
import { navigationNotice } from '@/router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
</script>

<template>
  <el-config-provider :locale="zhCn">
    <PageOutlet :depth="0" />
    <div v-if="navigationNotice" class="navigation-notice" role="status">
      <span v-if="navigationNotice.status === 'failed'">「{{ navigationNotice.title }}」加载失败</span>
      <span v-else>正在打开「{{ navigationNotice.title }}」…</span>
      <a v-if="navigationNotice.status !== 'loading'" :href="navigationNotice.href">重新打开</a>
    </div>
  </el-config-provider>
</template>


<style scoped>
.navigation-notice {
  position: fixed;
  z-index: 1900;
  top: 72px;
  left: 50%;
  transform: translateX(-50%);
  display: flex;
  align-items: center;
  gap: 12px;
  width: max-content;
  max-width: calc(100vw - 24px);
  padding: 10px 14px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  color: var(--el-text-color-primary);
  background: var(--el-bg-color-overlay);
  box-shadow: var(--el-box-shadow-light);
  font-size: 14px;
}

.navigation-notice a {
  flex: none;
  color: var(--el-color-primary);
}
</style>
