<script setup lang="ts">
import { USER_RISK_PERMISSIONS } from '@/constants/adminPermissions'
import { computed, ref, watch } from 'vue'
import ReportManage from '@/views/admin/ReportManage.vue'
import UserRiskHub from '@/views/admin/UserRiskHub.vue'
import SensitiveManage from '@/views/admin/SensitiveManage.vue'
import PasteManage from '@/views/admin/PasteManage.vue'
import AntiAiManage from '@/views/admin/AntiAiManage.vue'
import LimitSettingsSection from '@/components/admin/LimitSettingsSection.vue'
import { useUserStore } from '@/stores/user'
import RLink from '@/components/RLink.vue'

/**
 * 「审核中心」合并页（路由 `/admin/audit-center`）。
 *
 * Tab 切换：
 * - Tab1「内容审核」→ ReportManage（权限 content.moderate）
 * - Tab2「用户风控」→ UserRiskHub（权限 pm.view / mute.* / ai.manage）
 * - Tab3「敏感词管理」→ SensitiveManage（权限 system.sensitive）
 * - Tab4「云剪贴板」→ PasteManage（权限 paste.manage）
 * - Tab5「字数限制设置」→ LimitSettingsSection（权限 system.setting）
 *
 * Tab 按权限显隐；无任何权限则 403。
 */
const userStore = useUserStore()

const canReport = computed(() => userStore.can('content.moderate'))
const canUserRisk = computed(() =>
  userStore.can(USER_RISK_PERMISSIONS),
)
const canSensitive = computed(() => userStore.can('system.sensitive'))
const canPaste = computed(() => userStore.can('paste.manage'))
const canAntiAi = computed(() => userStore.can(['system.setting', 'content.moderate']))
const canLimit = computed(() => userStore.can('system.setting'))

type HubTab = 'report' | 'risk' | 'sensitive' | 'paste' | 'antiai' | 'limit'

const availableTabs = computed<HubTab[]>(() => {
  const arr: HubTab[] = []
  if (canReport.value) arr.push('report')
  if (canUserRisk.value) arr.push('risk')
  if (canAntiAi.value) arr.push('antiai')
  if (canSensitive.value) arr.push('sensitive')
  if (canPaste.value) arr.push('paste')
  if (canLimit.value) arr.push('limit')
  return arr
})

const activeTab = ref<HubTab>(availableTabs.value[0] ?? 'report')

watch(availableTabs, (v) => {
  if (v.length && !v.includes(activeTab.value)) {
    activeTab.value = v[0]
  }
})
</script>

<template>
  <div class="audit-center">
    <div class="page-head">
      <div class="oj-eyebrow">audit.center</div>
      <h1 class="page-title">审核中心</h1>
      <p class="page-sub">内容审核、用户风控、敏感词与字数限制，所有审核相关的管理入口。</p>
    </div>

    <el-tabs v-if="availableTabs.length" v-model="activeTab" class="hub-tabs">
      <el-tab-pane v-if="canReport" label="内容审核" name="report">
        <ReportManage />
      </el-tab-pane>
      <el-tab-pane v-if="canUserRisk" label="用户风控" name="risk" lazy>
        <UserRiskHub />
      </el-tab-pane>
      <el-tab-pane v-if="canAntiAi" label="AI 作弊" name="antiai" lazy>
        <AntiAiManage />
      </el-tab-pane>
      <el-tab-pane v-if="canSensitive" label="敏感词管理" name="sensitive" lazy>
        <SensitiveManage />
      </el-tab-pane>
      <el-tab-pane v-if="canPaste" label="云剪贴板" name="paste" lazy>
        <PasteManage />
      </el-tab-pane>
      <el-tab-pane v-if="canLimit" label="字数限制设置" name="limit" lazy>
        <el-card shadow="never" class="settings-card">
          <template #header>
            <div class="card-head">
              <span class="card-title">字数限制设置</span>
              <span class="card-desc">各场景内容字数上限配置，保存后全局生效</span>
            </div>
          </template>
          <el-form label-width="160px" label-position="left" class="setting-form">
            <LimitSettingsSection />
          </el-form>
        </el-card>
      </el-tab-pane>
    </el-tabs>

    <el-empty v-else description="你没有审核相关权限">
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

.audit-center {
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

.settings-card {
  margin-top: 4px;
}

.card-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
}

.card-title {
  font-family: var(--oj-font-serif);
  font-size: 20px;
  font-weight: 700;
  color: var(--oj-text);
}

.card-desc {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.setting-form {
  max-width: 640px;
}
</style>
