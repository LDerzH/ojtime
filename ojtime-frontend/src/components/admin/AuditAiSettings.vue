<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { adminGetSettings, adminUpdateSettings } from '@/api/setting'
import { listAllGrades, listEnabledGrades } from '@/api/grade'
import type { GradeVO } from '@/types/api'

/**
 * 内容审核 AI 配置（AI 管理 → 内容审核 AI）。
 *
 * 主备双引擎自动切换：
 * - 主方案：阿里云内容安全（专用签名协议）
 * - 备用方案：站内 AI 助手接口（复用 ai.providers，与 AI 答疑共用配置）
 *
 * 阿里云未配置/超时/报错 → 自动切 AI 助手；两边都挂 → 放行（不阻断用户）。
 */

const emit = defineEmits<{ (e: 'gotoSettings'): void }>()

const loading = ref(false)
const saving = ref(false)

const auditEnabled = ref(false)
const primaryEnabled = ref(true)
const backupEnabled = ref(true)
const scopes = ref('discussion')
const dailyLimit = ref(500)

// 私信按年级送审（阶段212）
const grades = ref<GradeVO[]>([])
const pmToGrades = ref<number[]>([])
const pmFromGrades = ref<number[]>([])

const pmScopes = computed(() => (scopes.value || '').split(',').map((x) => x.trim()).filter(Boolean))
const pmEnabled = computed(() => pmScopes.value.includes('pm'))

function enablePmScope() {
  if (!pmEnabled.value) {
    scopes.value = [...pmScopes.value, 'pm'].join(',')
  }
}

function removePmScope() {
  scopes.value = pmScopes.value.filter((x) => x !== 'pm').join(',')
}

// 主方案：阿里云
const primary = ref({
  akId: '',
  akSecret: '',
  service: 'comment_detection',
  timeoutMs: 3000,
})

// 备用方案状态（展示用）
const aiProviderName = ref('')
const aiModelName = ref('')
const aiAvailable = computed(() => !!aiProviderName.value && !!aiModelName.value)

function parseIds(v: string | undefined | null): number[] {
  return (v || '')
    .split(',')
    .map((x) => Number(x.trim()))
    .filter((x) => Number.isFinite(x) && x > 0)
}

/** 年级 id → 名称（年级字典临时取不到时，用兜底名称显示已配置的项，避免下拉空白） */
const FALLBACK_GRADE_NAMES: Record<number, string> = {
  1: '高二',
  2: '高一',
  3: '初三',
  4: '初二',
  5: '初一',
  6: '小学',
}

function gradeLabel(id: number): string {
  const g = grades.value.find((x) => x.id === id)
  return g ? g.name : FALLBACK_GRADE_NAMES[id] || `年级#${id}`
}

/** 年级字典取不到时，把已配置的年级补进下拉选项，保证能看到并取消勾选 */
function ensureConfiguredOptions() {
  const known = new Set(grades.value.map((g) => g.id))
  const extra: GradeVO[] = []
  for (const id of [...pmToGrades.value, ...pmFromGrades.value]) {
    if (!known.has(id)) {
      known.add(id)
      extra.push({ id, name: gradeLabel(id), sort: 0, enabled: true } as GradeVO)
    }
  }
  if (extra.length > 0) {
    grades.value = [...grades.value, ...extra]
  }
}

async function loadGrades() {
  // 优先走「启用中的年级」（任意登录用户可读），失败再回落到后台年级接口
  try {
    const list = await listEnabledGrades()
    if (Array.isArray(list) && list.length > 0) {
      grades.value = list
      return
    }
  } catch {
    /* 继续尝试后台接口 */
  }
  try {
    const list = await listAllGrades()
    if (Array.isArray(list) && list.length > 0) {
      grades.value = list
      return
    }
  } catch {
    /* 两个接口都失败 */
  }
  // 都失败：至少把已配置的年级显示出来
  grades.value = Object.entries(FALLBACK_GRADE_NAMES).map(([id, name]) => ({
    id: Number(id),
    name,
    sort: Number(id),
    enabled: true,
  })) as GradeVO[]
  ElMessage.warning('年级字典接口暂时不可用，已按默认年级显示；如与实际不符请刷新重试')
}

async function load() {
  loading.value = true
  try {
    const d = await adminGetSettings()
    auditEnabled.value = (d['audit.enabled'] ?? 'false') === 'true'
    primaryEnabled.value = (d['audit.primary.enabled'] ?? 'true') === 'true'
    backupEnabled.value = (d['audit.backup.enabled'] ?? 'true') === 'true'
    scopes.value = d['audit.scopes'] || 'discussion'
    // 注意：0 是合法值（表示不限次数），不能用 `|| 默认值` 兜底，否则 0 会被改写回 500
    const dl = Number(d['audit.dailyLimit'] ?? '500')
    dailyLimit.value = Number.isFinite(dl) && dl >= 0 ? dl : 500
    pmToGrades.value = parseIds(d['audit.pm.toGrades'])
    pmFromGrades.value = parseIds(d['audit.pm.fromGrades'])
    ensureConfiguredOptions()

    primary.value = {
      akId: d['cloud.audit.akId'] || '',
      akSecret: d['cloud.audit.akSecret'] || '',
      service: d['cloud.audit.service'] || 'comment_detection',
      timeoutMs: Number(d['cloud.audit.timeoutMs'] ?? '3000') || 3000,
    }

    try {
      const arr = JSON.parse(d['ai.providers'] || '[]')
      const first = Array.isArray(arr) ? arr.find((x: any) => x?.enabled !== false) : null
      if (first) {
        aiProviderName.value = first.name || ''
        aiModelName.value = first.model || ''
      }
    } catch { /* ignore */ }
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

async function save() {
  // 只提交本页管理的键
  const payload: Record<string, string> = {
    'audit.enabled': auditEnabled.value ? 'true' : 'false',
    'audit.primary.enabled': primaryEnabled.value ? 'true' : 'false',
    'audit.backup.enabled': backupEnabled.value ? 'true' : 'false',
    'audit.scopes': scopes.value.trim(),
    'audit.dailyLimit': String(
      dailyLimit.value === null || dailyLimit.value === undefined ? 0 : dailyLimit.value
    ),
    'audit.pm.toGrades': pmToGrades.value.join(','),
    'audit.pm.fromGrades': pmFromGrades.value.join(','),
    'cloud.audit.akId': primary.value.akId.trim(),
    'cloud.audit.service': primary.value.service.trim(),
    'cloud.audit.timeoutMs': String(primary.value.timeoutMs),
  }
  // 密钥：非空且非打码才提交
  const sk = primary.value.akSecret.trim()
  if (sk && sk !== '********') {
    payload['cloud.audit.akSecret'] = sk
  }

  if (primaryEnabled.value && !payload['cloud.audit.akId']) {
    ElMessage.warning('主方案（阿里云）需填写 AccessKey ID')
    return
  }

  saving.value = true
  try {
    await adminUpdateSettings(payload)
    ElMessage.success('内容审核 AI 配置已保存')
    await load()
  } catch {
    /* 拦截器已提示 */
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  loadGrades()
  load()
})
</script>

<template>
  <div v-loading="loading" class="audit-ai">
    <el-card shadow="never" class="sec">
      <template #header>
        <div class="card-head">
          <span class="card-title">内容审核 AI</span>
          <span class="card-desc">讨论/题解的语义审核，主备双引擎自动切换</span>
        </div>
      </template>

      <el-form label-width="180px" label-position="left">
        <el-form-item label="启用内容审核">
          <el-switch v-model="auditEnabled" />
          <div class="hint">开启后，指定场景的新内容会先经审核判断；命中违规按审核流程处理。</div>
        </el-form-item>
        <el-form-item label="审核场景">
          <el-input v-model="scopes" style="max-width: 320px" placeholder="discussion,pm" />
          <div class="hint">逗号分隔：discussion（讨论）、solution（题解）、pm（私信，需在下方按年级配置送审范围）。</div>
        </el-form-item>
        <el-form-item label="私信送审范围">
          <el-switch
            :model-value="pmEnabled"
            active-text="对私信启用内容审核"
            @update:model-value="(v: any) => (v ? enablePmScope() : removePmScope())"
          />
          <div class="hint">
            启用后，仅下方勾选年级的私信会送审（收件人或发件人任一命中即送审）。未选任何年级 = 私信全部不审。
          </div>
        </el-form-item>
        <template v-if="pmEnabled">
          <el-form-item label="收件人在这些年级">
            <el-select
              v-model="pmToGrades"
              multiple
              collapse-tags
              collapse-tags-tooltip
              clearable
              placeholder="选择年级（可多选）"
              style="max-width: 420px"
            >
              <el-option
                v-for="g in grades"
                :key="g.id"
                :label="g.enabled === false ? g.name + '（已停用）' : g.name"
                :value="g.id"
              />
            </el-select>
            <div class="hint">
              学生作为<b>收件人</b>时，命中这些年级的私信会送审（防陌生人骚扰低年级学生）。
              
            </div>
          </el-form-item>
          <el-form-item label="发件人在这些年级">
            <el-select
              v-model="pmFromGrades"
              multiple
              collapse-tags
              collapse-tags-tooltip
              clearable
              placeholder="选择年级（可多选）"
              style="max-width: 420px"
            >
              <el-option
                v-for="g in grades"
                :key="g.id"
                :label="g.enabled === false ? g.name + '（已停用）' : g.name"
                :value="g.id"
              />
            </el-select>
            <div class="hint">
              该年级学生作为<b>发件人</b>时，发出的私信会送审。
              
            </div>
          </el-form-item>
        </template>
        <el-form-item label="每日调用上限">
          <el-input-number v-model="dailyLimit" :min="0" :max="1000000" /> 次
          <div class="hint">双引擎合计护栏，用满当天停止送审（放行）。填 0 表示不限次数。</div>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 主方案：阿里云 -->
    <el-card shadow="never" class="sec">
      <template #header>
        <div class="card-head">
          <span class="card-title">
            主方案 · 阿里云内容安全
            <el-tag size="small" type="success" style="margin-left: 8px">优先</el-tag>
          </span>
          <el-switch v-model="primaryEnabled" active-text="启用" />
        </div>
      </template>
      <el-form label-width="180px" label-position="left" :disabled="!primaryEnabled">
        <el-form-item label="AccessKey ID">
          <el-input v-model="primary.akId" placeholder="阿里云 AccessKey ID" />
        </el-form-item>
        <el-form-item label="AccessKey Secret">
          <el-input v-model="primary.akSecret" type="password" show-password placeholder="留空或保持 *** 表示不修改" />
          <div class="hint">已配置时显示 ********；留空 = 不修改已有密钥。</div>
        </el-form-item>
        <el-form-item label="审核策略">
          <el-input v-model="primary.service" placeholder="comment_detection" />
          <div class="hint">内容安全 2.0 的 Service 参数，如 comment_detection / nickname_detection。</div>
        </el-form-item>
        <el-form-item label="超时（毫秒）">
          <el-input-number v-model="primary.timeoutMs" :min="500" :max="30000" />
          <div class="hint">超时视为本方案失败，自动切备用方案。</div>
        </el-form-item>
        <el-form-item label="说明">
          <div class="hint">需在阿里云控制台开通「内容安全」，地域为上海。</div>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 备用方案：AI 助手 -->
    <el-card shadow="never" class="sec">
      <template #header>
        <div class="card-head">
          <span class="card-title">
            备用方案 · AI 助手接口
            <el-tag size="small" type="info" style="margin-left: 8px">主方案失败时自动接管</el-tag>
          </span>
          <el-switch v-model="backupEnabled" active-text="启用" />
        </div>
      </template>
      <el-form label-width="180px" label-position="left" :disabled="!backupEnabled">
        <el-form-item label="使用模型">
          <div class="provider-info">
            <template v-if="aiAvailable">
              <el-tag type="success" size="small">已配置</el-tag>
              <span class="pv">{{ aiProviderName }}<span v-if="aiModelName"> · {{ aiModelName }}</span></span>
            </template>
            <template v-else>
              <el-tag type="warning" size="small">未配置</el-tag>
              <span class="pv">AI 答疑配置里还没设置可用模型</span>
            </template>
          </div>
          <div class="hint">
            复用「AI 答疑配置」里的服务商与模型，无需重复填写 Key。阿里云调用失败时自动切到这里。
          </div>
        </el-form-item>
        <el-form-item label="前往配置">
          <el-button size="small" @click="emit('gotoSettings')">去「AI 答疑配置」设置模型</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <div class="footer">
      <el-button type="primary" :loading="saving" @click="save">保存配置</el-button>
      <el-button @click="load">重新加载</el-button>
    </div>
  </div>
</template>

<style scoped>
.audit-ai {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.sec {
  background: var(--el-bg-color);
}
.card-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}
.card-title {
  font-weight: 600;
  font-size: 15px;
}
.card-desc {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
  margin-top: 4px;
}
.hint-warn {
  color: var(--el-color-danger);
  margin-left: 4px;
}
.provider-info {
  display: flex;
  align-items: center;
  gap: 8px;
}
.pv {
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.footer {
  display: flex;
  gap: 8px;
  padding: 4px 0 16px;
}
</style>
