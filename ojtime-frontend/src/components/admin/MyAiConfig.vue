<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/api/request'

/**
 * 教师个人 AI 配置（2026-11-20）。
 *
 * 站长定：不再共享站点 AI，每位教师配置并使用自己的 AI；
 * 其他需要 AI 的功能（个人训练拟题、生成学习路线等）统一复用这份配置。
 *
 * 接口：
 * - GET  /api/train/ai/config  读取（apiKey 掩码回显）
 * - PUT  /api/train/ai/config  保存（apiKey 为空或仅掩码 = 保留原值）
 * - GET  /api/train/ai/status  状态
 */
interface AiConfigVO {
  name?: string
  baseUrl?: string
  model?: string
  apiKeyMasked?: string
  hasApiKey?: boolean
  enabled?: boolean
  mode?: string
}

const loading = ref(false)
const saving = ref(false)
const testing = ref(false)
const testResult = ref<{ ok: boolean; msg: string } | null>(null)

const form = ref({
  name: '我的 AI',
  baseUrl: '',
  model: '',
  apiKey: '',
  enabled: true,
})
const masked = ref('')
const hasKey = ref(false)
const configured = ref(false)

// request 实例已带 /api 前缀（baseURL='/api'），这里不能再写 /api，否则拼成 /api/api/...
const base = '/teacher-ai'

async function load() {
  if (loading.value) return
  loading.value = true
  try {
    const data = await request.get<unknown, AiConfigVO>(`${base}/config`)
    if (data) {
      form.value.name = data.name || '我的 AI'
      form.value.baseUrl = data.baseUrl || ''
      form.value.model = data.model || ''
      form.value.enabled = data.enabled !== false
      masked.value = data.apiKeyMasked || ''
      hasKey.value = !!data.hasApiKey
      configured.value = data.mode === 'own'
    }
  } catch {
    /* 错误提示由 request 拦截器统一弹出 */
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!form.value.baseUrl.trim()) {
    ElMessage.warning('请填写 API 地址（baseUrl）')
    return
  }
  if (!form.value.model.trim()) {
    ElMessage.warning('请填写模型名称（model）')
    return
  }
  if (!hasKey.value && !form.value.apiKey.trim()) {
    ElMessage.warning('请填写 API Key')
    return
  }
  saving.value = true
  testResult.value = null
  try {
    await request.put<unknown, AiConfigVO>(`${base}/config`, {
      name: form.value.name.trim() || '我的 AI',
      baseUrl: form.value.baseUrl.trim(),
      model: form.value.model.trim(),
      // 留空表示保留原值；填了就更新
      apiKey: form.value.apiKey.trim(),
      enabled: form.value.enabled,
    })
    ElMessage.success('已保存，AI 功能即刻生效')
    form.value.apiKey = ''
    await load()
  } catch {
    /* 错误提示由 request 拦截器统一弹出 */
  } finally {
    saving.value = false
  }
}

/** 试连：保存后用一次最小请求验证配置是否真能用。 */
async function testConnection() {
  testing.value = true
  testResult.value = null
  try {
    const r = await request.get<unknown, { ok?: boolean; message?: string; reply?: string }>(
      `${base}/config/test`,
      { timeout: 60000 },
    )
    testResult.value = { ok: !!r?.ok, msg: r?.message || r?.reply || '连接正常' }
  } catch (e) {
    testResult.value = { ok: false, msg: e instanceof Error ? e.message : '连接失败' }
  } finally {
    testing.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="my-ai" v-loading="loading">
    <header>
      <h3>我的 AI 配置</h3>
      <el-tag v-if="configured" type="success" size="small">已配置，AI 功能可用</el-tag>
      <el-tag v-else type="info" size="small">未配置</el-tag>
    </header>

    <p class="tip">
      个人训练里的「AI 拟题」「生成学习路线」以及「AI 学情助手」都会使用这里配置的 AI。
      每位教师使用自己的配置，不共享站点 AI。任何兼容 OpenAI 协议的服务都可以填在这里；
      AI 学情助手需要模型支持工具调用（function calling），不支持时会自动降级为预取数据模式。
    </p>

    <el-form label-width="110px" class="form">
      <el-form-item label="配置名称">
        <el-input v-model="form.name" placeholder="例如：我的 DeepSeek" maxlength="40" />
      </el-form-item>

      <el-form-item label="API 地址">
        <el-input v-model="form.baseUrl" placeholder="例如：https://api.deepseek.com/v1" />
        <div class="hint">OpenAI 兼容格式的 baseUrl，通常以 /v1 结尾</div>
      </el-form-item>

      <el-form-item label="模型名称">
        <el-input v-model="form.model" placeholder="例如：deepseek-chat、gpt-4o-mini、doubao-seed-1-6" />
      </el-form-item>

      <el-form-item label="API Key">
        <el-input
          v-model="form.apiKey"
          type="password"
          show-password
          :placeholder="hasKey ? `已设置（${masked}），留空则不修改` : '粘贴你的 API Key'"
        />
        <div class="hint">Key 以加密形式存储，页面只显示掩码</div>
      </el-form-item>

      <el-form-item label="启用">
        <el-switch v-model="form.enabled" />
        <span class="hint inline">关闭后 AI 功能会提示未配置</span>
      </el-form-item>

      <el-form-item>
        <el-button type="primary" :loading="saving" @click="save">保存配置</el-button>
        <el-button :loading="testing" :disabled="!configured" @click="testConnection">
          测试连接
        </el-button>
      </el-form-item>
    </el-form>

    <el-alert
      v-if="testResult"
      :type="testResult.ok ? 'success' : 'error'"
      :title="testResult.msg"
      :closable="false"
      show-icon
    />
  </section>
</template>

<style scoped>
.my-ai {
  max-width: 720px;
}
header {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}
header h3 {
  margin: 0;
  font-size: 16px;
}
.tip {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.7;
  margin: 0 0 18px;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
.hint.inline {
  margin-left: 10px;
}
</style>
