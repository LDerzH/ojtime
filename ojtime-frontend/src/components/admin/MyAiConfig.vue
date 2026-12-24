<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/api/request'

/**
 * 教师个人 AI 配置（2026-11-20 / 2026-12-24 支持多条 + 排序）。
 *
 * 站长定：不再共享站点 AI，每位教师配置并使用自己的 AI；
 * 其他需要 AI 的功能（个人训练拟题、生成学习路线、学情助手等）统一复用这份配置。
 *
 * 2026-12-24 起可保存多条配置并调整顺序：排在前面的优先使用，前面的停用或调用失败时
 * 会依次尝试后面的（resolveProviders 按顺序返回）。
 *
 * 接口：
 * - GET    /api/teacher-ai/configs          列表（apiKey 掩码）
 * - POST   /api/teacher-ai/configs          新增
 * - PUT    /api/teacher-ai/configs/{id}     更新（apiKey 为空 = 保留原值）
 * - DELETE /api/teacher-ai/configs/{id}     删除
 * - PUT    /api/teacher-ai/configs/order    调整顺序（ids 顺序）
 * - POST   /api/teacher-ai/configs/{id}/test 测试连接
 */
interface AiConfigItemVO {
  id: number
  name?: string
  baseUrl?: string
  model?: string
  apiKeyMasked?: string
  hasApiKey?: boolean
  enabled?: boolean
  sortOrder?: number
}

const loading = ref(false)
const items = ref<AiConfigItemVO[]>([])
const testingId = ref<number | null>(null)
const testResults = ref<Record<number, { ok: boolean; msg: string }>>({})

const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const saving = ref(false)
const form = ref({
  name: '',
  baseUrl: '',
  model: '',
  apiKey: '',
  enabled: true,
})
const editMasked = ref('')
const editHasKey = ref(false)

// request 实例已带 /api 前缀（baseURL='/api'），这里不能再写 /api，否则拼成 /api/api/...
const base = '/teacher-ai'

async function load() {
  if (loading.value) return
  loading.value = true
  try {
    const data = await request.get<unknown, AiConfigItemVO[]>(`${base}/configs`)
    items.value = Array.isArray(data) ? data : []
  } catch {
    /* 错误提示由 request 拦截器统一弹出 */
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  form.value = { name: '', baseUrl: '', model: '', apiKey: '', enabled: true }
  editMasked.value = ''
  editHasKey.value = false
  dialogVisible.value = true
}

function openEdit(it: AiConfigItemVO) {
  editingId.value = it.id
  form.value = {
    name: it.name || '',
    baseUrl: it.baseUrl || '',
    model: it.model || '',
    apiKey: '',
    enabled: it.enabled !== false,
  }
  editMasked.value = it.apiKeyMasked || ''
  editHasKey.value = !!it.hasApiKey
  dialogVisible.value = true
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
  if (editingId.value == null && !form.value.apiKey.trim()) {
    ElMessage.warning('请填写 API Key')
    return
  }
  saving.value = true
  const payload = {
    name: form.value.name.trim() || '我的 AI',
    baseUrl: form.value.baseUrl.trim(),
    model: form.value.model.trim(),
    // 留空表示保留原值；填了就更新
    apiKey: form.value.apiKey.trim(),
    enabled: form.value.enabled,
  }
  try {
    if (editingId.value == null) {
      await request.post(`${base}/configs`, payload)
      ElMessage.success('已新增配置，AI 功能即刻生效')
    } else {
      await request.put(`${base}/configs/${editingId.value}`, payload)
      ElMessage.success('已保存')
    }
    dialogVisible.value = false
    await load()
  } catch {
    /* 错误提示由 request 拦截器统一弹出 */
  } finally {
    saving.value = false
  }
}

async function remove(it: AiConfigItemVO) {
  try {
    await ElMessageBox.confirm(
      `确定删除配置「${it.name || it.model || '未命名'}」吗？`,
      '删除配置',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await request.delete(`${base}/configs/${it.id}`)
    ElMessage.success('已删除')
    delete testResults.value[it.id]
    await load()
  } catch {
    /* 错误提示由 request 拦截器统一弹出 */
  }
}

/** 上移 / 下移：先本地换位再提交新顺序，失败则重新拉取。 */
async function move(index: number, delta: number) {
  const target = index + delta
  if (target < 0 || target >= items.value.length) return
  const next = [...items.value]
  ;[next[index], next[target]] = [next[target], next[index]]
  items.value = next
  try {
    const data = await request.put<unknown, AiConfigItemVO[]>(`${base}/configs/order`, {
      ids: next.map((i) => i.id),
    })
    if (Array.isArray(data)) items.value = data
  } catch {
    await load()
  }
}

/** 启用 / 停用（只改 enabled，不动 apiKey）。 */
async function toggle(it: AiConfigItemVO) {
  try {
    await request.put(`${base}/configs/${it.id}`, { enabled: it.enabled })
    ElMessage.success(it.enabled ? '已启用' : '已停用')
  } catch {
    await load()
  }
}

/** 测试某一条配置能否连通。 */
async function testItem(it: AiConfigItemVO) {
  testingId.value = it.id
  delete testResults.value[it.id]
  try {
    const r = await request.post<unknown, { ok?: boolean; message?: string; reply?: string }>(
      `${base}/configs/${it.id}/test`,
      {},
      { timeout: 60000 },
    )
    testResults.value = { ...testResults.value, [it.id]: { ok: !!r?.ok, msg: r?.message || r?.reply || '连接正常' } }
  } catch (e) {
    testResults.value = {
      ...testResults.value,
      [it.id]: { ok: false, msg: e instanceof Error ? e.message : '连接失败' },
    }
  } finally {
    testingId.value = null
  }
}

onMounted(load)
</script>

<template>
  <section class="my-ai" v-loading="loading">
    <header>
      <h3>我的 AI 配置</h3>
      <el-tag v-if="items.length" type="success" size="small">已配置 {{ items.length }} 个</el-tag>
      <el-tag v-else type="info" size="small">未配置</el-tag>
      <span class="spacer" />
      <el-button type="primary" @click="openCreate">新增配置</el-button>
    </header>

    <p class="tip">
      个人训练里的「AI 拟题」「生成学习路线」以及「AI 学情助手」都会使用这里配置的 AI。
      可以配置多个（例如不同服务商、不同模型），<b>排在前面的优先使用</b>，前面的停用或调用失败时会依次尝试后面的。
      任何兼容 OpenAI 协议的服务都可以填；AI 学情助手需要模型支持工具调用（function calling），不支持时会自动降级为预取数据模式。
    </p>

    <el-empty
      v-if="!loading && !items.length"
      description="还没有配置，点右上角「新增配置」填一个"
      :image-size="70"
    />

    <ul v-else class="cfg-list">
      <li v-for="(it, i) in items" :key="it.id" class="cfg-item" :class="{ off: it.enabled === false }">
        <div class="cfg-row">
          <span class="cfg-order">{{ i + 1 }}</span>
          <div class="cfg-text">
            <div class="cfg-title">
              {{ it.name || '未命名配置' }}
              <span class="cfg-model">{{ it.model }}</span>
            </div>
            <div class="cfg-meta">{{ it.baseUrl }}</div>
            <div v-if="it.hasApiKey" class="cfg-meta">Key：{{ it.apiKeyMasked }}</div>
            <div v-else class="cfg-meta warn">未设置 API Key</div>
          </div>
          <div class="cfg-actions">
            <el-switch v-model="it.enabled" inline-prompt active-text="启用" inactive-text="停用" @change="toggle(it)" />
            <el-button size="small" :disabled="i === 0" @click="move(i, -1)">上移</el-button>
            <el-button size="small" :disabled="i === items.length - 1" @click="move(i, 1)">下移</el-button>
            <el-button size="small" :loading="testingId === it.id" @click="testItem(it)">测试连接</el-button>
            <el-button size="small" @click="openEdit(it)">编辑</el-button>
            <el-button size="small" type="danger" text @click="remove(it)">删除</el-button>
          </div>
        </div>
        <el-alert
          v-if="testResults[it.id]"
          class="cfg-test"
          :type="testResults[it.id].ok ? 'success' : 'error'"
          :title="testResults[it.id].msg"
          :closable="false"
          show-icon
        />
      </li>
    </ul>

    <el-dialog
      v-model="dialogVisible"
      :title="editingId == null ? '新增 AI 配置' : '编辑 AI 配置'"
      width="560px"
      append-to-body
    >
      <el-form label-width="100px">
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
            :placeholder="editHasKey ? `已设置（${editMasked}），留空则不修改` : '粘贴你的 API Key'"
          />
          <div class="hint">Key 以加密形式存储，页面只显示掩码</div>
        </el-form-item>

        <el-form-item label="启用">
          <el-switch v-model="form.enabled" />
          <span class="hint inline">关闭后不会使用这条配置</span>
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.my-ai {
  max-width: 860px;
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
.spacer {
  flex: 1;
}
.tip {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.7;
  margin: 0 0 16px;
}
.cfg-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.cfg-item {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  padding: 12px 14px;
}
.cfg-item.off {
  opacity: 0.65;
}
.cfg-row {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}
.cfg-order {
  flex: 0 0 24px;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-size: 12px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.cfg-text {
  flex: 1;
  min-width: 0;
}
.cfg-title {
  font-size: 14px;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.cfg-model {
  font-size: 12px;
  font-weight: 400;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border-radius: 4px;
  padding: 1px 6px;
}
.cfg-meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.6;
  word-break: break-all;
}
.cfg-meta.warn {
  color: var(--el-color-warning);
}
.cfg-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  justify-content: flex-end;
}
.cfg-test {
  margin-top: 8px;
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
