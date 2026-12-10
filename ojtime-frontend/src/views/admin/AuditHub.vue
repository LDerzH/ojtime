<script setup lang="ts">
import { ref } from 'vue'
import AuditLogManage from '@/views/admin/AuditLogManage.vue'
import AuditAlertManage from '@/views/admin/AuditAlertManage.vue'

/**
 * 「审计」合并页（路由 `/admin/audit`，权限点 system.audit）。
 *
 * 把原「审计日志」与「审计告警」两个入口合并为一页，用 Tab 切换：
 * - Tab1「审计日志」→ `AuditLogManage`（所有写操作留痕，保留 90 天）
 * - Tab2「审计告警」→ `AuditAlertManage`（规则命中的风险操作告警，可标记已处理）
 *
 * 两个子页面的逻辑与原来完全一致，仅隐藏各自页头（由本页 Tab 承担标题）。
 */
const activeTab = ref<'log' | 'alert'>('log')
</script>

<template>
  <div class="audit-hub">
    <div class="page-head">
      <div class="oj-eyebrow">audit.hub</div>
      <h1 class="page-title">审计</h1>
      <p class="page-sub">写操作留痕与风险告警，可追溯、可处理。</p>
    </div>

    <el-tabs v-model="activeTab" class="hub-tabs">
      <el-tab-pane label="审计日志" name="log">
        <AuditLogManage />
      </el-tab-pane>
      <el-tab-pane label="审计告警" name="alert" lazy>
        <AuditAlertManage />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.audit-hub {
  min-height: 100%;
}

.page-head {
  margin-bottom: 12px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}

/* 子页面自身带页头，这里统一隐藏（标题由本页 Tab 承担） */
.audit-hub :deep(.page-head) {
  display: none;
}
</style>
