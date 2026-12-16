<script setup lang="ts">
import { provideDuelSession } from '@/composables/useDuelSession'
import PageOutlet from '@/components/layout/PageOutlet.vue'
import { navigationNotice } from '@/router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'

const { entrySeconds, enterMatch } = provideDuelSession()
</script>

<template>
  <el-config-provider :locale="zhCn">
    <div v-show="!entrySeconds" class="app-page"><PageOutlet :depth="0" /></div>
    <el-dialog :model-value="!!entrySeconds" title="匹配成功" width="min(90vw, 360px)"
      :show-close="false" :close-on-click-modal="false" :close-on-press-escape="false" append-to-body>
      <div class="entry-count" aria-live="polite"><strong>{{ entrySeconds }}</strong> 秒后进入对局</div>
      <template #footer><el-button type="primary" @click="enterMatch">立即进入</el-button></template>
    </el-dialog>

    <div v-if="navigationNotice" class="navigation-notice" role="status">
      <span v-if="navigationNotice.status === 'failed'">「{{ navigationNotice.title }}」加载失败</span>
      <span v-else>正在打开「{{ navigationNotice.title }}」…</span>
      <a v-if="navigationNotice.status !== 'loading'" :href="navigationNotice.href">重新打开</a>
    </div>
  </el-config-provider>
</template>


<style scoped>
.app-page { height: 100%; }
.entry-count { text-align: center; padding: 12px; }
.entry-count strong { font-size: 34px; color: var(--el-color-primary); }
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
