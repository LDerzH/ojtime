<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Loading, MagicStick, Plus, Promotion, Setting } from '@element-plus/icons-vue'
import MarkdownView from '@/components/MarkdownView.vue'
import RLink from '@/components/RLink.vue'
import { formatDateTime } from '@/utils/format'
import {
  deleteAssistantConversation,
  getAssistantContext,
  getAssistantConversation,
  getAssistantStatus,
  listAssistantConversations,
  saveAssistantContext,
  teacherAssistantStream,
  type TeacherAssistantConversation,
  type TeacherAssistantStatus,
  type ToolTraceItem,
} from '@/api/teacherAssistant'

/**
 * 教师 AI 学情助手（路由 /admin/teach-assistant，2026-12-24）。
 *
 * 教师使用自己在「我的 AI 配置」里填写的模型，以多轮对话方式只读查看本站教学数据：
 * 班级与学生、提交、考勤、打卡、私聊、讨论区发帖、比赛/作业、题单与题库等；
 * 服务端通过白名单只读工具查询并逐次写入审计日志，查询范围由老师在对话中指定。
 * 界面复用现有 AI 答疑的视觉风格与 SSE 事件模型（本页只做教师侧，独立于学生 AI 答疑）。
 */

interface ChatItem {
  role: 'user' | 'assistant'
  content: string
  reasoning?: string
  toolTrace?: ToolTraceItem[]
  pendingTools?: { name: string; label: string }[]
  fallback?: string
  provider?: string
  error?: string
}

const QUICK_PROMPTS = [
  '「初一B班」最近 14 天的易错点是什么？按易错点给我讲评要点（哪题、错在哪、怎么讲）。',
  '统计「初一B班」最近 14 天的学情：哪些题通过率最低，哪些学生需要重点关注？',
  '查一下「初一B班」最近的考勤和请假情况：谁缺勤最多？哪些学生长期没有每日打卡？',
  '最近一次比赛/作业的题目通过情况如何？哪些题最需要讲评？',
  '分析题单「C++基础⑦·函数与递归」里哪些题学生掌握得最差？',
  '看看「初一B班」学生最近的私聊和讨论区发帖，反映出哪些学习困难？',
]

const status = ref<TeacherAssistantStatus | null>(null)
const statusLoading = ref(false)

const ctxOpen = ref(false)
const ctxText = ref('')
const ctxMaxChars = ref<number>()
const ctxLoaded = ref(false)
const ctxSaving = ref(false)

async function loadContext() {
  try {
    const r = await getAssistantContext()
    ctxText.value = r.content
    ctxMaxChars.value = r.maxChars
    ctxLoaded.value = true
  } catch {
    /* 拦截器已提示 */
  }
}

async function saveCtx() {
  ctxSaving.value = true
  try {
    const r = await saveAssistantContext(ctxText.value)
    ctxText.value = r.content
    ElMessage.success('已保存，之后的提问都会带上这段上下文')
  } catch {
    /* 拦截器已提示 */
  } finally {
    ctxSaving.value = false
  }
}
const conversations = ref<TeacherAssistantConversation[]>([])
const conversationsLoading = ref(false)
const currentId = ref<number | null>(null)
const currentTitle = ref('')
const chat = ref<ChatItem[]>([])
const input = ref('')
const sending = ref(false)
const sidebarOpen = ref(false)
const bodyRef = ref<HTMLElement>()
let abortCtrl: AbortController | null = null

const available = computed(() => !!status.value?.configured)
const currentModel = computed(() => status.value?.model || status.value?.providerName || '')

async function loadStatus() {
  statusLoading.value = true
  try {
    status.value = await getAssistantStatus()
  } catch {
    status.value = null
  } finally {
    statusLoading.value = false
  }
}

async function loadConversations() {
  conversationsLoading.value = true
  try {
    const data = await listAssistantConversations()
    conversations.value = data?.items || []
  } catch {
    conversations.value = []
  } finally {
    conversationsLoading.value = false
  }
}

let scrollTimer: number | null = null
function scrollToBottomThrottled() {
  if (scrollTimer != null) return
  scrollTimer = window.setTimeout(() => {
    scrollTimer = null
    void scrollToBottom()
  }, 100)
}

async function scrollToBottom() {
  await nextTick()
  const el = bodyRef.value
  if (el) el.scrollTop = el.scrollHeight
}

function newChat() {
  if (sending.value) {
    ElMessage.warning('AI 正在回答，请稍候或先点「停止」')
    return
  }
  currentId.value = null
  currentTitle.value = ''
  chat.value = []
  sidebarOpen.value = false
}

async function selectConversation(id: number) {
  if (sending.value) {
    ElMessage.warning('AI 正在回答，请稍候或先点「停止」')
    return
  }
  if (currentId.value === id && chat.value.length) {
    sidebarOpen.value = false
    return
  }
  try {
    const detail = await getAssistantConversation(id)
    currentId.value = detail.id
    currentTitle.value = detail.title
    chat.value = (detail.messages || []).map((m) => ({
      role: m.role === 'assistant' ? 'assistant' : 'user',
      content: m.content || '',
      reasoning: m.reasoning || '',
      toolTrace: m.toolTrace || [],
    }))
    sidebarOpen.value = false
    await scrollToBottom()
  } catch {
    /* 错误提示由 request 拦截器统一弹出 */
  }
}

async function removeConversation(c: TeacherAssistantConversation) {
  if (sending.value) {
    ElMessage.warning('AI 正在回答，请稍候或先点「停止」')
    return
  }
  try {
    await ElMessageBox.confirm(`确定删除对话「${c.title}」吗？`, '删除对话', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await deleteAssistantConversation(c.id)
    if (currentId.value === c.id) {
      newChat()
    }
    await loadConversations()
  } catch {
    /* 错误提示由 request 拦截器统一弹出 */
  }
}

function stop() {
  abortCtrl?.abort()
}

async function send(preset?: string) {
  if (sending.value) return
  if (!available.value) {
    ElMessage.warning(status.value?.message || '请先在「我的 AI 配置」中配置并启用你的 AI')
    return
  }
  const content = (preset ?? input.value).trim()
  if (!content) {
    ElMessage.warning('请输入你想了解的问题')
    return
  }

  const wasNew = currentId.value == null
  if (wasNew) currentTitle.value = content.slice(0, 30)
  chat.value.push({ role: 'user', content })
  if (preset == null) input.value = ''
  sending.value = true
  sidebarOpen.value = false

  // 先占位一条 assistant 气泡，流式往里填；整条替换以确保 Vue 触发重渲染
  chat.value.push({ role: 'assistant', content: '', reasoning: '', toolTrace: [], pendingTools: [] })
  const idx = chat.value.length - 1
  const cur = () => chat.value[idx]
  const patch = (p: Partial<ChatItem>) => {
    chat.value[idx] = { ...cur(), ...p }
  }
  void scrollToBottom()

  const ctrl = new AbortController()
  abortCtrl = ctrl
  try {
    await teacherAssistantStream(
      { conversationId: currentId.value, content },
      {
        onMeta: (id) => {
          if (currentId.value == null) currentId.value = id
          if (wasNew && !currentTitle.value) currentTitle.value = content.slice(0, 30)
        },
        onReasoning: (delta) => {
          patch({ reasoning: (cur().reasoning || '') + delta })
          scrollToBottomThrottled()
        },
        onContent: (delta) => {
          patch({ content: cur().content + delta })
          scrollToBottomThrottled()
        },
        onTool: (evt) => {
          const pending = cur().pendingTools || []
          if (evt.phase === 'start') {
            patch({ pendingTools: [...pending, { name: evt.name, label: evt.label }] })
          } else {
            const nextPending = [...pending]
            const at = nextPending.findIndex((p) => p.name === evt.name)
            if (at >= 0) nextPending.splice(at, 1)
            patch({
              pendingTools: nextPending,
              toolTrace: [
                ...(cur().toolTrace || []),
                { name: evt.name, label: evt.label, ok: evt.ok !== false, summary: evt.summary || '' },
              ],
            })
          }
          scrollToBottomThrottled()
        },
        onFallback: (message) => {
          patch({ fallback: message })
        },
        onDone: (info) => {
          const name = info.model || info.provider || ''
          patch({ provider: name || undefined, pendingTools: [] })
        },
      },
      ctrl.signal,
    )
    if (!cur().content && !ctrl.signal.aborted) {
      patch({ error: '模型没有返回正文内容，请重试' })
    }
    await loadConversations()
  } catch (e: any) {
    const msg = e?.message || 'AI 调用失败'
    if (ctrl.signal.aborted) {
      patch({ pendingTools: [], content: cur().content || '（已停止生成）' })
    } else {
      patch({ pendingTools: [], error: msg })
    }
  } finally {
    abortCtrl = null
    sending.value = false
    await scrollToBottom()
  }
}

onMounted(() => {
  void loadStatus()
  void loadConversations()
  void loadContext()
})

onBeforeUnmount(() => {
  abortCtrl?.abort()
  if (scrollTimer != null) window.clearTimeout(scrollTimer)
})
</script>

<template>
  <div class="assistant-page">
    <div class="page-head">
      <div class="oj-eyebrow">admin.teach-assistant</div>
      <h1 class="page-title">AI 学情助手</h1>
      <p class="page-desc">
        用你自己配置的 AI 只读查询本站教学数据：班级与学生的提交、考勤签到、每日打卡、私聊记录、讨论区发帖，以及比赛/作业、题单和题库，帮你总结学情、了解学生状态、归类共性错因、给出针对性教学建议。
        AI 只能查看和统计，不能修改任何数据；查询哪个班级或范围由你在对话中说明，每次查询都会记录审计。
      </p>
    </div>

    <el-alert
      v-if="!statusLoading && status && !status.configured"
      type="warning"
      :closable="false"
      show-icon
      class="setup-alert"
    >
      <template #title>还没有可用的 AI</template>
      <div class="setup-line">
        <span>{{ status.message }}</span>
        <RLink to="/admin/my-ai">
          <el-button type="primary" size="small" :icon="Setting">去配置我的 AI</el-button>
        </RLink>
      </div>
    </el-alert>

    <div class="ctx-bar">
      <el-button link type="primary" @click="ctxOpen = !ctxOpen">
        <el-icon><Setting /></el-icon>
        自定义上下文
      </el-button>
      <span class="ctx-hint">
        默认填入学情分析提示词。可按自己的班级情况和分析习惯修改，保存后仅对你的提问生效。
      </span>
    </div>
    <div v-if="ctxOpen" class="ctx-panel">
      <el-input
        v-model="ctxText"
        type="textarea"
        :rows="12"
        :maxlength="ctxMaxChars"
        :disabled="!ctxLoaded || ctxSaving"
        show-word-limit
      />
      <div class="ctx-actions">
        <el-button type="primary" size="small" :loading="ctxSaving" :disabled="!ctxLoaded" @click="saveCtx">保存</el-button>
        <span class="ctx-hint">清空后保存可恢复默认内容。双花括号中的变量会在提问时自动填入。</span>
      </div>
    </div>

    <el-card shadow="never" class="chat-card" :body-style="{ padding: '0' }">
      <div class="chat-wrap">
        <aside class="conv-side" :class="{ open: sidebarOpen }">
          <el-button
            class="new-btn"
            type="primary"
            plain
            :icon="Plus"
            :disabled="sending"
            @click="newChat"
          >
            新对话
          </el-button>
          <div v-loading="conversationsLoading" class="conv-list">
            <div v-if="!conversations.length" class="conv-empty">还没有历史对话</div>
            <div
              v-for="c in conversations"
              :key="c.id"
              class="conv-item"
              :class="{ active: c.id === currentId }"
              @click="selectConversation(c.id)"
            >
              <div class="conv-main">
                <div class="conv-title">{{ c.title }}</div>
                <div class="conv-sub">{{ c.lastMessage || '（暂无消息）' }}</div>
                <div class="conv-time">{{ formatDateTime(c.updatedAt) }}</div>
              </div>
              <el-button
                class="conv-del"
                text
                size="small"
                :icon="Delete"
                title="删除对话"
                @click.stop="removeConversation(c)"
              />
            </div>
          </div>
        </aside>

        <section class="chat-main">
          <div class="chat-bar">
            <el-button class="side-toggle" text size="small" @click="sidebarOpen = !sidebarOpen">
              对话记录
            </el-button>
            <span class="bar-title">{{ currentTitle || '新对话' }}</span>
            <el-tag v-if="available" size="small" effect="plain" type="success" class="model-tag">
              {{ currentModel }}
            </el-tag>
          </div>

          <div ref="bodyRef" class="chat-body">
            <div v-if="!chat.length" class="welcome">
              <div class="welcome-title">想让 AI 帮你看点什么？</div>
              <div class="welcome-sub">
                你可以问任意班级的整体学情、某个学生的近期表现、某道题的通过率、某场比赛/作业或题单的完成情况，或者让 AI 帮你找出需要重点跟进的学生。
              </div>
              <div class="suggests">
                <button
                  v-for="q in QUICK_PROMPTS"
                  :key="q"
                  type="button"
                  class="suggest"
                  :disabled="sending || !available"
                  @click="send(q)"
                >
                  {{ q }}
                </button>
              </div>
            </div>

            <div v-for="(m, i) in chat" :key="i" class="msg" :class="m.role">
              <div class="avatar" :class="m.role">
                <el-icon v-if="m.role === 'assistant'"><MagicStick /></el-icon>
                <span v-else>师</span>
              </div>
              <div class="msg-main">
                <div
                  v-if="m.role === 'assistant' && (m.toolTrace?.length || m.pendingTools?.length)"
                  class="tools"
                >
                  <span
                    v-for="(t, ti) in m.toolTrace || []"
                    :key="'done-' + ti"
                    class="tool-chip"
                    :class="{ fail: !t.ok }"
                  >
                    <el-icon><MagicStick /></el-icon>
                    <span>{{ t.label }}</span>
                    <template v-if="t.summary">· {{ t.summary }}</template>
                  </span>
                  <span v-for="(p, pi) in m.pendingTools || []" :key="'run-' + pi" class="tool-chip running">
                    <el-icon class="is-loading"><Loading /></el-icon>
                    <span>{{ p.label }}…</span>
                  </span>
                </div>
                <div v-if="m.fallback" class="fallback-tip">{{ m.fallback }}</div>

                <details v-if="m.role === 'assistant' && m.reasoning" class="think">
                  <summary>思考过程（{{ m.reasoning.length }} 字，点击展开）</summary>
                  <div class="think-body">{{ m.reasoning }}</div>
                </details>

                <div v-if="m.role === 'user'" class="bubble user-bubble">{{ m.content }}</div>
                <div v-else class="bubble assistant-bubble">
                  <MarkdownView v-if="m.content" :content="m.content" ai-reply />
                  <span v-else-if="sending && i === chat.length - 1" class="typing">
                    {{ m.pendingTools?.length ? '正在查询数据…' : 'AI 正在思考…' }}
                  </span>
                </div>

                <div v-if="m.error" class="msg-error">{{ m.error }}</div>
                <div v-if="m.provider" class="msg-meta">由 {{ m.provider }} 回答</div>
              </div>
            </div>
          </div>

          <div class="composer">
            <el-input
              v-model="input"
              type="textarea"
              :autosize="{ minRows: 1, maxRows: 5 }"
              resize="none"
              maxlength="8000"
              :disabled="sending || !available"
              placeholder="例如：总结初一B班最近一周的学情，哪些题最需要重点讲？最近一次比赛的通过率如何？"
              @keydown.enter.exact.prevent="send()"
            />
            <el-button v-if="sending" type="danger" plain @click="stop">停止</el-button>
            <el-button
              v-else
              type="primary"
              :icon="Promotion"
              :disabled="!available || !input.trim()"
              @click="send()"
            >
              发送
            </el-button>
          </div>
          <div class="composer-hint">
            Enter 发送，Shift+Enter 换行 · 只读查询本站教学数据（班级/提交/考勤/打卡/私聊/发帖/比赛/题单/题库），结论请以原始记录为准
          </div>
        </section>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.ctx-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}
.ctx-panel {
  margin-bottom: 12px;
}
.ctx-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 8px;
}
.ctx-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.6;
}
.assistant-page {
  max-width: 1180px;
  margin: 0 auto;
}
.page-head {
  margin-bottom: 14px;
}
.page-title {
  margin: 4px 0 6px;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  font-weight: 700;
  color: var(--oj-text);
}
.page-desc {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--oj-text-muted);
}
.setup-alert {
  margin-bottom: 12px;
}
.setup-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.chat-card {
  border-radius: 12px;
  overflow: hidden;
}
.chat-wrap {
  display: flex;
  height: 640px;
  max-height: calc(100vh - 240px);
  min-height: 460px;
}

/* 左侧会话列表 */
.conv-side {
  width: 236px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
  border-right: 1px solid var(--oj-border);
  background-color: var(--el-fill-color-lighter);
}
.new-btn {
  width: 100%;
}
.conv-list {
  flex: 1;
  overflow-y: auto;
  min-height: 80px;
}
.conv-empty {
  padding: 20px 6px;
  font-size: 12.5px;
  color: var(--oj-text-muted);
  text-align: center;
}
.conv-item {
  display: flex;
  align-items: flex-start;
  gap: 4px;
  padding: 8px 8px;
  border: 1px solid transparent;
  border-radius: 8px;
  cursor: pointer;
  margin-bottom: 4px;
}
.conv-item:hover {
  background-color: var(--oj-card-bg);
  border-color: var(--oj-border);
}
.conv-item.active {
  background-color: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-7);
}
.conv-main {
  flex: 1;
  min-width: 0;
}
.conv-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--oj-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.conv-sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--oj-text-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.conv-time {
  margin-top: 2px;
  font-size: 11.5px;
  color: var(--oj-text-muted);
}
.conv-del {
  flex-shrink: 0;
  color: var(--oj-text-muted);
}

/* 右侧对话区 */
.chat-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.chat-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 14px;
  border-bottom: 1px solid var(--oj-border);
}
.side-toggle {
  display: none;
}
.bar-title {
  flex: 1;
  min-width: 0;
  font-family: var(--oj-font-serif);
  font-size: 14px;
  font-weight: 700;
  color: var(--oj-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.model-tag {
  flex-shrink: 0;
  max-width: 220px;
  overflow: hidden;
  text-overflow: ellipsis;
}
.chat-body {
  flex: 1;
  overflow-y: auto;
  padding: 18px 18px 8px;
}

/* 空状态 */
.welcome {
  max-width: 640px;
  margin: 28px auto 0;
  text-align: center;
}
.welcome-title {
  font-family: var(--oj-font-serif);
  font-size: 18px;
  font-weight: 700;
  color: var(--oj-text);
}
.welcome-sub {
  margin: 8px 0 18px;
  font-size: 13px;
  line-height: 1.7;
  color: var(--oj-text-muted);
}
.suggests {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.suggest {
  padding: 10px 14px;
  font-size: 13px;
  line-height: 1.5;
  text-align: left;
  color: var(--oj-text);
  background-color: var(--el-fill-color-light);
  border: 1px solid var(--oj-border);
  border-radius: 10px;
  cursor: pointer;
}
.suggest:hover:not(:disabled) {
  border-color: var(--oj-accent);
  color: var(--oj-accent);
}
.suggest:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

/* 消息 */
.msg {
  display: flex;
  gap: 10px;
  margin-bottom: 18px;
}
.avatar {
  flex-shrink: 0;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 500;
}
.avatar.assistant {
  color: var(--oj-accent);
  background-color: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-7);
}
.avatar.user {
  color: var(--oj-text-secondary);
  background-color: var(--el-fill-color);
  border: 1px solid var(--oj-border);
  font-family: var(--oj-font-serif);
}
.msg-main {
  flex: 1;
  min-width: 0;
}
.tools {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 6px;
}
.tool-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  font-size: 12px;
  line-height: 1.6;
  border-radius: 999px;
  color: var(--oj-text-secondary);
  background-color: var(--el-fill-color-light);
  border: 1px solid var(--oj-border);
}
.tool-chip.fail {
  color: var(--el-color-danger);
  background-color: var(--el-color-danger-light-9);
  border-color: var(--el-color-danger-light-7);
}
.tool-chip.running {
  color: var(--oj-accent);
  border-color: var(--el-color-primary-light-7);
  background-color: var(--el-color-primary-light-9);
}
.fallback-tip {
  display: inline-block;
  margin-bottom: 6px;
  padding: 2px 8px;
  font-size: 12px;
  border-radius: 6px;
  color: var(--el-color-warning);
  background-color: var(--el-color-warning-light-9);
}
.think {
  margin-bottom: 6px;
  font-size: 12.5px;
  color: var(--oj-text-muted);
}
.think summary {
  cursor: pointer;
  user-select: none;
}
.think-body {
  margin-top: 6px;
  padding: 8px 10px;
  white-space: pre-wrap;
  line-height: 1.7;
  color: var(--oj-text-secondary);
  background: var(--oj-bg);
  border-left: 3px solid var(--oj-border);
  border-radius: 0 6px 6px 0;
  max-height: 220px;
  overflow-y: auto;
}
.bubble {
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--oj-text);
  word-break: break-word;
}
.user-bubble {
  display: inline-block;
  max-width: 100%;
  padding: 8px 12px;
  white-space: pre-wrap;
  background-color: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-7);
  border-radius: 10px;
}
.assistant-bubble {
  padding-top: 1px;
}
.assistant-bubble :deep(.markdown-body) {
  font-size: 13.5px;
  line-height: 1.75;
}
.typing {
  font-size: 13px;
  color: var(--oj-text-muted);
}
.msg-error {
  margin-top: 6px;
  padding: 6px 10px;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--el-color-danger);
  background-color: var(--el-color-danger-light-9);
  border-radius: 6px;
}
.msg-meta {
  margin-top: 4px;
  font-size: 11.5px;
  color: var(--oj-text-muted);
}

/* 输入区 */
.composer {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 10px 14px 4px;
  border-top: 1px solid var(--oj-border);
}
.composer :deep(.el-textarea) {
  flex: 1;
}
.composer-hint {
  padding: 0 14px 10px;
  font-size: 11.5px;
  color: var(--oj-text-muted);
}

@media (max-width: 860px) {
  .chat-wrap {
    position: relative;
  }
  .conv-side {
    display: none;
    position: absolute;
    z-index: 5;
    top: 0;
    left: 0;
    bottom: 0;
    width: 240px;
    max-width: 78%;
    box-shadow: 0 4px 16px rgba(0, 0, 0, 0.12);
  }
  .conv-side.open {
    display: flex;
  }
  .side-toggle {
    display: inline-flex;
  }
}
</style>
