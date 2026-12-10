<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import Monitor from '@/views/admin/Monitor.vue'
import AuditHub from '@/views/admin/AuditHub.vue'
import BackupManage from '@/views/admin/BackupManage.vue'
import FeaturesPanel from '@/components/admin/FeaturesPanel.vue'
import { useUserStore } from '@/stores/user'
import RLink from '@/components/RLink.vue'

/**
 * 「系统工具」合并页（路由 `/admin/system-tools`）。
 *
 * Tab 切换：
 * - Tab1「运行监控」→ Monitor（权限 system.monitor）
 * - Tab2「审计」→ AuditHub（权限 system.audit）
 * - Tab3「备份/恢复」→ BackupManage（权限 system.backup）
 * - Tab4「功能总览」→ FeaturesPanel（仅站长可见，不入权限表）
 *
 * Tab 按权限显隐；无任何权限则 403。
 */
const userStore = useUserStore()

const canMonitor = computed(() => userStore.can('system.monitor'))
const canAudit = computed(() => userStore.can('system.audit'))
const canBackup = computed(() => userStore.can('system.backup'))
/** 功能总览仅站点所有者可见（不依赖权限点） */
const isOwner = computed(() => userStore.userInfo?.isOwner === true)

type HubTab = 'monitor' | 'audit' | 'backup' | 'features'

const availableTabs = computed<HubTab[]>(() => {
  const arr: HubTab[] = []
  if (canMonitor.value) arr.push('monitor')
  if (canAudit.value) arr.push('audit')
  if (canBackup.value) arr.push('backup')
  if (isOwner.value) arr.push('features')
  return arr
})

const activeTab = ref<HubTab>(availableTabs.value[0] ?? 'monitor')

watch(availableTabs, (v) => {
  if (v.length && !v.includes(activeTab.value)) {
    activeTab.value = v[0]
  }
})
</script>

<template>
  <div class="system-tools">
    <div class="page-head">
      <div class="oj-eyebrow">system.tools</div>
      <h1 class="page-title">系统工具</h1>
      <p class="page-sub">运行监控、审计与备份恢复，站点运维相关的工具箱。</p>
    </div>

    <el-tabs v-if="availableTabs.length" v-model="activeTab" class="hub-tabs">
      <el-tab-pane v-if="canMonitor" label="运行监控" name="monitor">
        <Monitor />
      </el-tab-pane>
      <el-tab-pane v-if="canAudit" label="审计" name="audit" lazy>
        <AuditHub />
      </el-tab-pane>
      <el-tab-pane v-if="canBackup" label="备份/恢复" name="backup" lazy>
        <BackupManage />
      </el-tab-pane>
      <el-tab-pane v-if="isOwner" label="功能总览" name="features" lazy>
        <FeaturesPanel />
      </el-tab-pane>
    </el-tabs>

    <el-empty v-else description="你没有系统工具相关权限">
      <RLink to="/dashboard" class="nav-btn">
        <el-button type="primary">返回首页</el-button>
      </RLink>
    </el-empty>
  </div>
</template>

<style scoped>
.nav-btn {
  display: inline-flex;
  text-decoration: none;
}
.nav-btn :deep(.el-button) {
  margin: 0;
}

.system-tools {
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
  font-size: 14px;
  color: var(--oj-text-muted);
}
</style>
