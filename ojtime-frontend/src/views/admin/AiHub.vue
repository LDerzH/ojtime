<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import AiMaker from '@/views/admin/AiMaker.vue'
// 2026-11-11 旧训练模块软下线：移除「训练AI授权」Tab（TeacherAiGrant 视图文件保留在磁盘上，不再被引用）
import AiSettingsSection from '@/components/admin/AiSettingsSection.vue'
import AuditAiSettings from '@/components/admin/AuditAiSettings.vue'
import { useUserStore } from '@/stores/user'
import { adminGetSettings, adminUpdateSettings } from '@/api/setting'
import type { AiProvider } from '@/types/api'
import RLink from '@/components/RLink.vue'

/**
 * 「AI 管理」合并页（路由 `/admin/ai-hub`）。
 *
 * Tab 切换：
 * - Tab1「AI 造题」→ AiMaker（权限 identity.teacher / identity.admin）
 * - Tab2「AI 答疑配置」→ AI 设置表单（权限 system.setting）
 *
 * Tab 按权限显隐；无任何权限则 403。
 */
const userStore = useUserStore()

const canAiMaker = computed(() => userStore.can(['identity.teacher', 'identity.admin']))
const canAiSettings = computed(() => userStore.can('system.setting'))

type HubTab = 'maker' | 'settings' | 'audit'

const availableTabs = computed<HubTab[]>(() => {
  const arr: HubTab[] = []
  if (canAiMaker.value) arr.push('maker')
  if (canAiSettings.value) arr.push('settings')
  if (canAiSettings.value) arr.push('audit')
  return arr
})

const allTabs = computed<HubTab[]>(() => availableTabs.value)

const activeTab = ref<HubTab>(availableTabs.value[0] ?? 'maker')

watch(availableTabs, (v) => {
  if (v.length && !v.includes(activeTab.value)) {
    activeTab.value = v[0]
  }
})
// ---------- Tab3：AI 答疑配置（独立加载/保存） ----------
const aiLoading = ref(false)
const aiSaving = ref(false)
const aiEnabled = ref(false)
const aiContestAnalysisEnabled = ref(false)
const aiProviders = ref<AiProvider[]>([])
const aiSystemPrompt = ref('')
const aiDailyLimit = ref(20)

function parseProviders(raw?: string): AiProvider[] {
  try {
    if (raw) {
      const arr = JSON.parse(raw)
      if (Array.isArray(arr)) {
        return arr.map((x) => ({
          name: String(x?.name ?? ''),
          baseUrl: String(x?.baseUrl ?? ''),
          apiKey: String(x?.apiKey ?? ''),
          model: String(x?.model ?? ''),
          enabled: x?.enabled !== false,
        }))
      }
    }
  } catch {
    /* ignore */
  }
  return []
}

async function loadAiSettings() {
  if (aiLoading.value) return
  aiLoading.value = true
  try {
    const data = await adminGetSettings()
    aiEnabled.value = (data['ai.enabled'] ?? 'false') === 'true'
    aiContestAnalysisEnabled.value = (data['ai.contestAnalysisEnabled'] ?? 'true') === 'true'
    aiProviders.value = parseProviders(data['ai.providers'])
    aiSystemPrompt.value = data['ai.systemPrompt'] ?? ''
    aiDailyLimit.value = Number(data['ai.dailyLimit'] ?? '20') || 20
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    aiLoading.value = false
  }
}

async function saveAiSettings() {
  for (const p of aiProviders.value) {
    if (!p.name.trim()) {
      ElMessage.warning('每个 AI 模型都需要填写名称')
      return
    }
  }
  aiSaving.value = true
  try {
    await adminUpdateSettings({
      'ai.enabled': aiEnabled.value ? 'true' : 'false',
      'ai.contestAnalysisEnabled': aiContestAnalysisEnabled.value ? 'true' : 'false',
      'ai.providers': JSON.stringify(
        aiProviders.value.map((p) => ({
          name: p.name.trim(),
          baseUrl: p.baseUrl.trim(),
          apiKey: p.apiKey.trim(),
          model: p.model.trim(),
          enabled: p.enabled !== false,
        })),
      ),
      'ai.systemPrompt': aiSystemPrompt.value,
      'ai.dailyLimit': String(aiDailyLimit.value),
    })
    ElMessage.success('AI 答疑配置已保存')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    aiSaving.value = false
  }
}

// 切换到 AI 设置 Tab 时懒加载
watch(activeTab, (t) => {
  if (t === 'settings' && !aiProviders.value.length && !aiLoading.value) {
    loadAiSettings()
  }
})
</script>

<template>
  <div class="ai-hub">
    <div class="page-head">
      <div class="oj-eyebrow">ai.hub</div>
      <h1 class="page-title">AI 管理</h1>
      <p class="page-sub">AI 造题与答疑配置，一站式管理站点所有 AI 功能。</p>
    </div>
    <el-tabs v-if="allTabs.length" v-model="activeTab" class="hub-tabs">
      <el-tab-pane v-if="canAiMaker" label="AI 造题" name="maker">
        <AiMaker />
      </el-tab-pane>
      <el-tab-pane v-if="canAiSettings" label="AI 答疑配置" name="settings" lazy>
        <el-card v-loading="aiLoading" shadow="never" class="settings-card">
          <template #header>
            <div class="card-head">
              <span class="card-title">AI 答疑配置</span>
              <span class="card-desc">大模型服务商、系统提示词与每日调用上限</span>
            </div>
          </template>
          <el-form label-width="160px" label-position="left" class="setting-form">
            <AiSettingsSection
              v-model:aiEnabled="aiEnabled"
              v-model:aiContestAnalysisEnabled="aiContestAnalysisEnabled"
              v-model:aiProviders="aiProviders"
              v-model:aiSystemPrompt="aiSystemPrompt"
              v-model:aiDailyLimit="aiDailyLimit"
            />
            <el-form-item>
              <el-button type="primary" :loading="aiSaving" @click="saveAiSettings">保存配置</el-button>
              <el-button @click="loadAiSettings">重新加载</el-button>
            </el-form-item>
          </el-form>
        </el-card>
      </el-tab-pane>
      <el-tab-pane v-if="canAiSettings" label="内容审核 AI" name="audit" lazy>
        <AuditAiSettings @goto-settings="activeTab = 'settings'" />
      </el-tab-pane>
    </el-tabs>

    <el-empty v-else description="你没有 AI 管理相关权限">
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

.ai-hub {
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

.hubs-tabs {
  margin-top: 16px;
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
