<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ChatDotRound, ChatLineRound, Delete, Plus, Promotion } from '@element-plus/icons-vue'
import { aiChatStream } from '@/api/aiStream'
import {
  deleteAiConversation,
  getAiConversation,
  getAiHistory,
  getAiStatus,
  listAiConversations,
} from '@/api/ai'
import type { AiConversationVO, AiMessageVO, AiStatusVO } from '@/types/api'
import MarkdownView from '@/components/MarkdownView.vue'
import { formatDateTime } from '@/utils/format'

/**
 * AI 答疑核心（可复用）：
 * 消息列表 + 输入框 + 发送 + 每日剩余 + 题目上下文 + 历史记录。
 *
 * - `/ai` 深链页与右下角悬浮面板（AiWidget）都复用它；
 * - 通过事件把「状态 / 当前应答模型 / 消息条数」上抛给父级用于标题栏展示；
 * - 用 defineExpose 暴露 clearChat / openHistory 供父级标题栏按钮调用。
 */
const props = withDefaults(
  defineProps<{
    /** 带入题目上下文 */
    problemId?: number | null
    /** 题面编号（显示用） */
    pid?: string
    /** 题目标题（显示用；优先于编号） */
    title?: string
    /** 紧凑模式（用于悬浮面板） */
    compact?: boolean
    /** 是否挂载历史记录弹窗 */
    historyEnabled?: boolean
    /** 是否展示左侧会话列表（仅 /ai 整页；悬浮面板不展示） */
    showSidebar?: boolean
  }>(),
  { problemId: null, pid: '', title: '', compact: false, historyEnabled: true, showSidebar: false },
)

const emit = defineEmits<{
  (e: 'status', s: AiStatusVO | null): void
  (e: 'provider', p: string): void
  (e: 'chatCount', n: number): void
}>()

interface ChatItem {
  role: string
  content: string
  /** 实际应答的服务商（仅 assistant） */
  provider?: string
  /** 模型思考过程（阶段214，仅 assistant，可空） */
  reasoning?: string
}

const status = ref<AiStatusVO | null>(null)
const statusLoading = ref(false)
const chat = ref<ChatItem[]>([])
const input = ref('')
const sending = ref(false)
const bodyRef = ref<HTMLElement>()

// ---- 会话（163） ----
const conversations = ref<AiConversationVO[]>([])
const conversationsLoading = ref(false)
const currentConversationId = ref<number | null>(null)
const sidebarOpen = ref(false)

const available = computed(
  () =>
    !!status.value
    && status.value.enabled
    && status.value.configured
    && status.value.classEnabled !== false,
)

/** 当前应答模型（最近一条带 provider 的 assistant 消息） */
const currentProvider = computed(() => {
  for (let i = chat.value.length - 1; i >= 0; i--) {
    const p = chat.value[i].provider
    if (p) return p
  }
  return ''
})

async function loadStatus() {
  statusLoading.value = true
  try {
    status.value = await getAiStatus()
  } catch {
    status.value = null
  } finally {
    statusLoading.value = false
    emit('status', status.value)
  }
}

let scrollTimer: number | null = null
/** 流式增量时的滚动节流：避免每个字都触发一次滚动 */
function scrollToBottomThrottled() {
  if (scrollTimer != null) return
  scrollTimer = window.setTimeout(() => {
    scrollTimer = null
    scrollToBottom()
  }, 120)
}

async function scrollToBottom() {
  await nextTick()
  const el = bodyRef.value
  if (el) el.scrollTop = el.scrollHeight
}

async function doSend() {
  if (!available.value) {
    ElMessage.warning(
      status.value?.classEnabled === false
        ? '本班已关闭 AI 答疑，如需使用请联系老师'
        : '管理员未开启 AI 答疑',
    )
    return
  }
  const content = input.value.trim()
  if (!content) {
    ElMessage.warning('请输入你的问题')
    return
  }
  if (status.value && status.value.remainToday <= 0) {
    ElMessage.warning('今日提问次数已用完，明天再来吧')
    return
  }

  const wasNew = currentConversationId.value == null
  chat.value.push({ role: 'user', content })
  input.value = ''
  sending.value = true
  // 先占位一条 assistant 气泡，流式往里填，实现「实时看到思考过程」
  // 注意：用「整条替换」而不是改对象字段——直接改 push 进去的对象在 Vue3 ref 里
  // 可能不触发重渲染（对象未被深度代理），表现为界面一直停在「正在思考」。
  const placeholder: ChatItem = { role: 'assistant', content: '', reasoning: '' }
  chat.value.push({ ...placeholder })
  /** 当前流式气泡在数组里的下标 */
  const streamIndex = chat.value.length - 1
  const patchStream = (patch: Partial<ChatItem>) => {
    const cur = chat.value[streamIndex]
    if (!cur) return
    chat.value[streamIndex] = { ...cur, ...patch }
  }
  await scrollToBottom()
  try {
    const payload = chat.value
      .slice(0, chat.value.length - 1)  // 去掉刚占位的空 assistant
      .slice(-12)
      .map((m) => ({ role: m.role, content: m.content }))
    await aiChatStream(
      payload,
      props.problemId,
      currentConversationId.value,
      {
        onMeta: (cid) => {
          currentConversationId.value = cid
        },
        onReasoning: (delta) => {
          const cur = chat.value[streamIndex]
          if (!cur) return
          patchStream({ reasoning: (cur.reasoning || '') + delta })
          scrollToBottomThrottled()
        },
        onContent: (delta) => {
          const cur = chat.value[streamIndex]
          if (!cur) return
          patchStream({ content: (cur.content || '') + delta })
          scrollToBottomThrottled()
        },
        onDone: (info) => {
          if (info.provider) patchStream({ provider: info.provider })
          if (info.conversationId != null) currentConversationId.value = info.conversationId
        },
      },
    )
    await scrollToBottom()
    await loadStatus()
    if (props.showSidebar && (wasNew || currentConversationId.value != null)) {
      await loadConversations(true)
    }
  } catch (e) {
    // 失败处理：已经收到内容就保留下来（不回退提问、不清空气泡），
    // 否则用户看到的是「答到一半整个消失 + 提问也没了」。
    const cur = chat.value[streamIndex]
    const gotSomething = !!cur && ((cur.content || '').trim().length > 0 || (cur.reasoning || '').trim().length > 0)
    if (!gotSomething) {
      // 一个字都没收到：才撤回占位，并把提问还给输入框
      if (cur && cur.role === 'assistant') {
        chat.value.splice(streamIndex, 1)
      }
      chat.value.pop()
      input.value = content
    }
    ElMessage.error(
      gotSomething
        ? '连接中断，已保留已生成的回答（可重新发送继续）'
        : (e as Error)?.message || 'AI 调用失败',
    )
  } finally {
    sending.value = false
    scrollToBottom()
  }
}

/** 清空右侧对话并回到「无会话」态（下一次发送会新建会话）。 */
function clearChat() {
  chat.value = []
  input.value = ''
  currentConversationId.value = null
  sidebarOpen.value = false
}

/** 「新对话」：等价于清空当前会话（不删除历史）。 */
function newConversation() {
  clearChat()
}

// ---- 会话列表（163，仅 /ai 整页） ----
async function loadConversations(silent = false) {
  if (!props.showSidebar) return
  if (!silent) conversationsLoading.value = true
  try {
    const data = await listAiConversations(1, 50)
    conversations.value = data.items ?? []
  } catch {
    conversations.value = []
  } finally {
    conversationsLoading.value = false
  }
}

/** 切换会话：拉取全部消息渲染到右侧。 */
async function openConversation(c: AiConversationVO) {
  if (sending.value) return
  sidebarOpen.value = false
  if (c.id === currentConversationId.value) return
  conversationsLoading.value = true
  try {
    const data = await getAiConversation(c.id)
    chat.value = data.messages.map((m) => ({
      role: m.role,
      content: m.content,
      reasoning: m.reasoning || undefined,
    }))
    currentConversationId.value = c.id
    input.value = ''
    await scrollToBottom()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    conversationsLoading.value = false
  }
}

/** 删除会话（二次确认 → 软删 → 移出列表；删的是当前会话则回到空态）。 */
async function removeConversation(c: AiConversationVO) {
  try {
    await ElMessageBox.confirm(`确定删除会话「${c.title}」？`, '删除会话', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      confirmButtonClass: 'el-button--danger',
    })
  } catch {
    return // 取消
  }
  try {
    await deleteAiConversation(c.id)
    ElMessage.success('已删除会话')
    conversations.value = conversations.value.filter((x) => x.id !== c.id)
    if (currentConversationId.value === c.id) {
      clearChat()
    }
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

function applySample(s: string) {
  if (available.value) input.value = s
}

// ---- 历史记录 ----
const historyVisible = ref(false)
const historyLoading = ref(false)
const historyItems = ref<AiMessageVO[]>([])

async function openHistory() {
  historyVisible.value = true
  historyLoading.value = true
  try {
    const data = await getAiHistory(1, 50)
    historyItems.value = data.items
  } catch {
    historyItems.value = []
  } finally {
    historyLoading.value = false
  }
}

onMounted(async () => {
  await loadStatus()
  // /ai 整页：加载左侧会话列表（打开页面不自动恢复上次会话，右侧保持空欢迎态）
  await loadConversations()
  if (props.problemId) {
    await scrollToBottom()
  }
})

// 题目上下文变化 → 重置会话（进入无会话态）
watch(
  () => props.problemId,
  () => {
    chat.value = []
    input.value = ''
    currentConversationId.value = null
  },
)

watch(currentProvider, (p) => emit('provider', p))
watch(
  () => chat.value.length,
  (n) => emit('chatCount', n),
)

defineExpose({ loadStatus, clearChat, newConversation, openHistory, loadConversations })
</script>

<template>
  <div class="ai-core" :class="{ 'is-compact': compact, 'has-sidebar': showSidebar }">
    <!-- 左侧会话列表（163，仅 /ai 整页） -->
    <aside v-if="showSidebar" class="ai-conv-sidebar" :class="{ 'is-open': sidebarOpen }">
      <div class="ai-conv-head">
        <span>会话</span>
        <el-button size="small" :icon="Plus" @click="newConversation">新对话</el-button>
      </div>
      <div v-loading="conversationsLoading" class="ai-conv-list">
        <div v-if="!conversationsLoading && conversations.length === 0" class="ai-conv-empty">
          暂无历史会话
        </div>
        <div
          v-for="c in conversations"
          :key="c.id"
          class="ai-conv-item"
          :class="{ 'is-active': c.id === currentConversationId }"
          @click="openConversation(c)"
        >
          <div class="ai-conv-item-main">
            <div class="ai-conv-title">{{ c.title }}</div>
            <div class="ai-conv-time">{{ formatDateTime(c.updatedAt) }}</div>
          </div>
          <button
            class="ai-conv-del"
            type="button"
            title="删除会话"
            @click.stop="removeConversation(c)"
          >
            <el-icon><Delete /></el-icon>
          </button>
        </div>
      </div>
    </aside>
    <div
      v-if="showSidebar"
      class="ai-conv-backdrop"
      :class="{ 'is-open': sidebarOpen }"
      @click="sidebarOpen = false"
    ></div>

    <div class="ai-main">
      <button
        v-if="showSidebar"
        class="ai-conv-toggle"
        type="button"
        @click="sidebarOpen = true"
      >
        <el-icon><ChatLineRound /></el-icon> 会话
      </button>

      <!-- 未开启 / 未配置提示 -->
    <el-alert
      v-if="status && !available"
      class="ai-alert"
      type="warning"
      :closable="false"
      show-icon
      :title="status.classEnabled === false ? '本班已关闭 AI 答疑' : '管理员未开启 AI 答疑'"
    >
      <template #default>
        <span v-if="status.classEnabled === false">本班已关闭 AI 答疑，如需使用请联系老师。</span>
        <span v-else-if="!status.enabled">管理员未开启 AI 答疑。</span>
        <span v-else>AI 答疑尚未配置完成，请联系管理员。</span>
      </template>
    </el-alert>

    <!-- 题目上下文提示 -->
    <div v-if="problemId" class="ai-context">
      <el-icon><Promotion /></el-icon>
      <span>
        正在就题目
        <router-link v-if="pid" :to="`/problems/${pid}`" class="ai-context-link">
          {{ title || `P${pid}` }}
        </router-link>
        <b v-else>{{ title || `#${problemId}` }}</b>
        提问（题面会自动作为上下文）
      </span>
    </div>

    <!-- 对话区 -->
    <div ref="bodyRef" class="ai-body">
      <div v-if="chat.length === 0" class="ai-empty">
        <el-icon class="ai-empty-icon"><ChatDotRound /></el-icon>
        <p class="ai-empty-title">你好，我是 OJTime 的 AI 答疑助手</p>
        <p class="ai-empty-tip">
          可以问我：这题该从哪入手？我的思路哪里有问题？这个算法怎么理解？
        </p>
        <div class="ai-samples">
          <span
            v-for="s in ['这道题该用什么算法？', '帮我看看这段代码为什么 WA？', '讲讲前缀和的思想']"
            :key="s"
            class="ai-sample"
            :class="{ 'is-disabled': !available }"
            @click="applySample(s)"
          >
            {{ s }}
          </span>
        </div>
      </div>

      <div
        v-for="(m, i) in chat"
        :key="i"
        class="bubble-row"
        :class="{ 'is-mine': m.role === 'user' }"
      >
        <div class="bubble">
          <!-- 思考过程：流式时默认展开、随文字实时滚动；生成完可自行收起 -->
          <details
            v-if="m.role === 'assistant' && m.reasoning"
            class="bubble-think"
            :open="sending && i === chat.length - 1"
          >
            <summary>
              思考过程
              <span v-if="sending && i === chat.length - 1" class="think-live">实时</span>
            </summary>
            <div class="bubble-think-body">{{ m.reasoning }}</div>
          </details>
          <MarkdownView v-if="m.role === 'assistant' && m.content" :content="m.content" ai-reply />
          <div v-else-if="m.role !== 'assistant'" class="bubble-text">{{ m.content }}</div>
          <!-- 正文还没开始时先给个提示，避免气泡空白 -->
          <span
            v-else-if="sending && !m.content"
            class="typing"
          >{{ m.reasoning ? '正在组织回答…' : 'AI 正在思考…' }}</span>
          <div v-if="m.role === 'assistant' && m.provider" class="bubble-by">
            由 {{ m.provider }} 应答
          </div>
        </div>
      </div>


    </div>

    <!-- 输入区 -->
    <div class="ai-composer">
      <el-input
        v-model="input"
        type="textarea"
        :rows="compact ? 2 : 3"
        resize="none"
        maxlength="4000"
        :show-word-limit="!compact"
        :disabled="!available || sending"
        :placeholder="
          available ? '输入你的问题，Enter 发送，Shift+Enter 换行' : '管理员未开启 AI 答疑'
        "
        @keydown.enter.exact.prevent="doSend"
      />
      <div class="ai-composer-actions">
        <span v-if="!compact" class="ai-hint">回答由 AI 生成，请自行判断，切勿直接照抄提交。</span>
        <span v-else class="ai-hint ai-hint-compact">AI 生成 · 仅供参考</span>
        <el-button type="primary" :loading="sending" :disabled="!available" @click="doSend">
          发送
        </el-button>
      </div>
    </div>
    </div>

    <!-- 历史记录 -->
    <el-dialog
      v-if="historyEnabled"
      v-model="historyVisible"
      title="我的提问历史"
      width="620px"
      top="8vh"
      append-to-body
    >
      <div v-loading="historyLoading" class="history-list">
        <div v-if="!historyLoading && historyItems.length === 0" class="history-empty">
          暂无历史记录
        </div>
        <div v-for="h in historyItems" :key="h.id" class="history-item">
          <div class="history-meta">
            <el-tag size="small" :type="h.role === 'user' ? 'primary' : 'success'" effect="plain">
              {{ h.role === 'user' ? '我' : 'AI' }}
            </el-tag>
            <span v-if="h.problemId" class="history-problem">题目 #{{ h.problemId }}</span>
            <span class="history-time">{{ formatDateTime(h.createdAt) }}</span>
          </div>
          <div class="history-content">{{ h.content }}</div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
/* 思考过程折叠块（阶段214）：默认收起，点开看模型怎么想的 */
.bubble-think {
  margin-bottom: 8px;
  padding: 6px 10px;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--oj-text-secondary);
  background: var(--oj-bg);
  border-left: 3px solid var(--oj-border);
  border-radius: 4px;
}
.bubble-think summary {
  cursor: pointer;
  user-select: none;
  color: var(--oj-text-muted);
  font-size: 12.5px;
}
.bubble-think summary:hover {
  color: var(--oj-accent);
}
.think-live {
  margin-left: 6px;
  padding: 0 5px;
  font-size: 11px;
  color: #fff;
  background: var(--oj-accent);
  border-radius: 3px;
  vertical-align: 1px;
}
.bubble-think-body {
  margin-top: 6px;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 320px;
  overflow-y: auto;
  opacity: 0.85;
}
.ai-core {
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.ai-alert {
  margin: 14px 18px 0;
}

.ai-context {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 14px 18px 0;
  padding: 8px 12px;
  font-size: 13px;
  color: var(--oj-text-secondary);
  background-color: var(--el-color-primary-light-9);
  border: 1px solid var(--oj-border);
  border-radius: 4px;
}

.ai-context-link {
  color: var(--oj-accent);
  text-decoration: none;
  font-weight: 600;
}

.ai-body {
  flex: 1;
  min-height: 320px;
  max-height: calc(100vh - 64px - 360px);
  overflow-y: auto;
  padding: 18px;
}

.ai-empty {
  padding: 34px 10px;
  text-align: center;
}

.ai-empty-icon {
  font-size: 42px;
  color: var(--oj-border);
}

.ai-empty-title {
  margin: 14px 0 6px;
  font-family: var(--oj-font-serif);
  font-size: 16px;
  font-weight: 600;
  color: var(--oj-text);
}

.ai-empty-tip {
  margin: 0 0 16px;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.ai-samples {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  justify-content: center;
}

.ai-sample {
  padding: 5px 12px;
  font-size: 12.5px;
  color: var(--oj-text-secondary);
  background-color: var(--el-fill-color-light);
  border: 1px solid var(--oj-border);
  border-radius: 999px;
  cursor: pointer;
  transition: color 0.15s, border-color 0.15s;
}

.ai-sample:hover {
  color: var(--oj-accent);
  border-color: var(--oj-accent);
}

.ai-sample.is-disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.bubble-row {
  display: flex;
  margin-bottom: 14px;
}

.bubble-row.is-mine {
  justify-content: flex-end;
}

.bubble {
  max-width: 82%;
  padding: 9px 13px;
  border: 1px solid var(--oj-border);
  border-radius: 8px;
  background-color: var(--el-fill-color-light);
  color: var(--oj-text);
}

.bubble :deep(pre > code:not(.md-code-ln)) {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.bubble-row.is-mine .bubble {
  background-color: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-7);
}

.bubble-text {
  font-size: 14px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
}

.typing {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.ai-composer {
  flex-shrink: 0;
  padding: 14px 18px 16px;
  border-top: 1px solid var(--oj-border);
}

.ai-composer-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 10px;
}

.ai-hint {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.bubble-by {
  margin-top: 6px;
  font-size: 11.5px;
  color: var(--oj-text-muted);
}

/* 历史 */
.history-list {
  max-height: 60vh;
  overflow-y: auto;
}

.history-empty {
  padding: 30px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.history-item {
  padding: 10px 0;
  border-bottom: 1px dashed var(--oj-border);
}

.history-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.history-problem {
  color: var(--oj-accent);
}

.history-content {
  margin-top: 5px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--oj-text);
  white-space: pre-wrap;
  word-break: break-word;
  display: -webkit-box;
  -webkit-line-clamp: 4;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

/* ===== 紧凑模式（悬浮面板） ===== */
.ai-core.is-compact .ai-alert {
  margin: 10px 12px 0;
}

.ai-core.is-compact .ai-context {
  margin: 10px 12px 0;
  padding: 6px 10px;
  font-size: 12px;
}

.ai-core.is-compact .ai-body {
  min-height: 0;
  max-height: none;
  padding: 12px;
}

.ai-core.is-compact .ai-empty {
  padding: 20px 4px;
}

.ai-core.is-compact .ai-empty-icon {
  font-size: 32px;
}

.ai-core.is-compact .ai-empty-title {
  font-size: 14px;
}

.ai-core.is-compact .ai-empty-tip {
  font-size: 12px;
}

.ai-core.is-compact .bubble {
  max-width: 90%;
  padding: 8px 11px;
}

.ai-core.is-compact .bubble-text {
  font-size: 13px;
}

.ai-core.is-compact .ai-composer {
  padding: 10px 12px 12px;
}

.ai-core.is-compact .ai-composer-actions {
  margin-top: 8px;
}

@media (max-width: 768px) {
  .ai-body {
    max-height: none;
  }
}

/* ===== 会话列表（163，仅 /ai 整页） ===== */
.ai-core.has-sidebar {
  position: relative;
  flex-direction: row;
}

.ai-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.ai-conv-sidebar {
  flex-shrink: 0;
  width: 240px;
  display: flex;
  flex-direction: column;
  min-height: 0;
  border-right: 1px solid var(--oj-border);
  background-color: var(--el-fill-color-lighter);
}

.ai-conv-head {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 12px 12px 10px;
  font-family: var(--oj-font-serif);
  font-size: 14px;
  font-weight: 700;
  color: var(--oj-text);
}

.ai-conv-list {
  flex: 1;
  min-height: 200px;
  overflow-y: auto;
  padding: 0 8px 10px;
}

.ai-conv-empty {
  padding: 28px 8px;
  text-align: center;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.ai-conv-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 8px 10px;
  margin-bottom: 4px;
  border: 1px solid transparent;
  border-radius: 6px;
  cursor: pointer;
  transition: background-color 0.15s, border-color 0.15s;
}

.ai-conv-item:hover {
  background-color: var(--oj-card-bg);
  border-color: var(--oj-border);
}

.ai-conv-item.is-active {
  background-color: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-7);
}

.ai-conv-item-main {
  flex: 1;
  min-width: 0;
}

.ai-conv-title {
  font-size: 13px;
  color: var(--oj-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ai-conv-time {
  margin-top: 2px;
  font-size: 11px;
  color: var(--oj-text-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ai-conv-del {
  flex-shrink: 0;
  display: none;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  padding: 0;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: var(--oj-text-muted);
  cursor: pointer;
}

.ai-conv-item:hover .ai-conv-del {
  display: inline-flex;
}

.ai-conv-del:hover {
  color: var(--el-color-danger);
  background-color: var(--el-color-danger-light-9);
}

.ai-conv-toggle {
  display: none;
}

.ai-conv-backdrop {
  display: none;
}

@media (max-width: 768px) {
  .ai-conv-sidebar {
    position: absolute;
    left: 0;
    top: 0;
    bottom: 0;
    z-index: 30;
    width: min(78%, 280px);
    transform: translateX(-102%);
    transition: transform 0.2s ease;
    box-shadow: 0 0 24px rgba(0, 0, 0, 0.18);
  }

  .ai-conv-sidebar.is-open {
    transform: translateX(0);
  }

  .ai-conv-backdrop {
    display: block;
    position: absolute;
    inset: 0;
    z-index: 20;
    background-color: rgba(0, 0, 0, 0.35);
    opacity: 0;
    pointer-events: none;
    transition: opacity 0.2s ease;
  }

  .ai-conv-backdrop.is-open {
    opacity: 1;
    pointer-events: auto;
  }

  .ai-conv-toggle {
    display: inline-flex;
    align-items: center;
    gap: 4px;
    align-self: flex-start;
    margin: 10px 14px 0;
    padding: 4px 12px;
    font-size: 13px;
    color: var(--oj-text-secondary);
    background-color: var(--el-fill-color-light);
    border: 1px solid var(--oj-border);
    border-radius: 999px;
    cursor: pointer;
  }

  .ai-conv-del {
    display: inline-flex;
  }
}
</style>
