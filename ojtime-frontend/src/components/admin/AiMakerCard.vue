<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Check,
  Document,
  MagicStick,
  Paperclip,
  Picture,
  Plus,
  Promotion,
  Refresh,
} from '@element-plus/icons-vue'
import MarkdownView from '@/components/MarkdownView.vue'
import RLink from '@/components/RLink.vue'
import { formatDateTime } from '@/utils/format'
import { fileUrl, uploadFile } from '@/api/file'
import {
  createAiMakerSession,
  finalizeAiMakerSession,
  getAiMakerSession,
  listAiMakerSessions,
  sendAiMakerMessage,
} from '@/api/aiMaker'
import type { AiMakerMessageVO, AiMakerSessionVO } from '@/types/api'

/**
 * 管理后台「AI 造题」卡片（173 · 对话式改造）。
 *
 * 老师与造题 AI 多轮对话（像聊天）：讨论需求 → 定稿 → 点「确认并上传」才真正建题。
 * 仅教师 / 管理员身份可见（由父级按 userStore.isTeacherIdentity 控制渲染）。
 */

/** 附件：图片走 /api/files 上传（agent 用 image 工具看）；文本文件在本地读取内容，随消息内联发给 agent。 */
interface ImageAttachment {
  id: number
  name: string
  url: string
}
interface TextAttachment {
  name: string
  text: string
}

const sessions = ref<AiMakerSessionVO[]>([])
const activeId = ref<number | null>(null)
const activeSession = ref<AiMakerSessionVO | null>(null)
const messages = ref<AiMakerMessageVO[]>([])
const loadingSessions = ref(false)
const loadingDetail = ref(false)
const sending = ref(false)
/** AI 是否正在思考（等待 assistant 回复） */
const thinking = ref(false)
/** 思考已过去的秒数（用于显示计时，让用户知道没卡住） */
const thinkSeconds = ref(0)
let thinkTimer: ReturnType<typeof setInterval> | null = null

function startThinkClock() {
  thinkSeconds.value = 0
  if (thinkTimer) clearInterval(thinkTimer)
  thinkTimer = setInterval(() => {
    thinkSeconds.value += 1
  }, 1000)
}
function stopThinkClock() {
  if (thinkTimer) {
    clearInterval(thinkTimer)
    thinkTimer = null
  }
}

const input = ref('')
const images = ref<ImageAttachment[]>([])
const textFiles = ref<TextAttachment[]>([])

const fileInputEl = ref<HTMLInputElement | null>(null)
const scrollEl = ref<HTMLDivElement | null>(null)

/** 轮询定时器 + 计数（发送后轮询拿 assistant 新回复） */
let pollTimer: ReturnType<typeof setTimeout> | null = null
const POLL_MS = 2500
const MAX_POLLS = 240 // 约 10 分钟（造题可能较慢；到顶不当成失败，只提示可继续等）

const isActive = computed(() => activeSession.value?.status === 'active')
const canSend = computed(() => (input.value.trim().length > 0 || images.value.length > 0 || textFiles.value.length > 0) && !sending.value)
const hasBuilt = computed(() => !!activeSession.value?.problemPid)

function clearPoll() {
  if (pollTimer) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
  stopThinkClock()
}

// ------------------------------------------------------------------ 会话列表

async function loadSessions() {
  loadingSessions.value = true
  try {
    const res = await listAiMakerSessions(1, 50)
    sessions.value = res?.items ?? []
  } catch {
    /* 拦截器已提示 */
  } finally {
    loadingSessions.value = false
  }
}

async function newSession() {
  try {
    const s = await createAiMakerSession()
    sessions.value = [s, ...sessions.value]
    await openSession(s.id)
    ElMessage.success('已新建对话')
  } catch {
    /* 频次限制等由拦截器提示 */
  }
}

async function openSession(id: number) {
  clearPoll()
  thinking.value = false
  activeId.value = id
  images.value = []
  textFiles.value = []
  input.value = ''
  await loadDetail(id)
}

async function loadDetail(id: number) {
  loadingDetail.value = true
  try {
    const d = await getAiMakerSession(id)
    activeSession.value = d.session
    messages.value = d.messages ?? []
    updateSessionInList(d.session)
    await scrollToBottom()
  } catch {
    /* 拦截器已提示 */
  } finally {
    loadingDetail.value = false
  }
}

function updateSessionInList(s: AiMakerSessionVO) {
  const i = sessions.value.findIndex((x) => x.id === s.id)
  if (i >= 0) {
    sessions.value.splice(i, 1, s)
  } else {
    sessions.value.unshift(s)
  }
}

// ------------------------------------------------------------------ 发送 / 轮询

async function send() {
  if (!activeId.value) {
    ElMessage.warning('请先新建或选择一个对话')
    return
  }
  if (!canSend.value) return
  const sessionId = activeId.value

  // 组装文本：输入 + 文本附件内容（内联，供 agent 读取）
  let text = input.value.trim()
  for (const f of textFiles.value) {
    const body = f.text.length > 8000 ? f.text.slice(0, 8000) + '\n…（内容过长已截断）' : f.text
    text += `\n\n【附件文件：${f.name}】\n\`\`\`\n${body}\n\`\`\``
  }
  if (!text) {
    text = '（见附件）'
  }
  const attIds = images.value.map((x) => x.id)

  sending.value = true
  try {
    const userMsg = await sendAiMakerMessage(sessionId, text, attIds)
    messages.value.push(userMsg)
    input.value = ''
    images.value = []
    textFiles.value = []
    await scrollToBottom()
    // 派发后轮询等 AI 回复
    startPoll(sessionId, userMsg.id)
  } catch {
    /* 拦截器已提示 */
  } finally {
    sending.value = false
  }
}

function startPoll(sessionId: number, afterMsgId: number) {
  clearPoll()
  thinking.value = true
  startThinkClock()
  void scrollToBottom()
  let polls = 0
  const tick = async () => {
    polls += 1
    try {
      const d = await getAiMakerSession(sessionId)
      activeSession.value = d.session
      updateSessionInList(d.session)
      messages.value = d.messages ?? []
      const replied = messages.value.some((m) => m.role === 'assistant' && m.id > afterMsgId)
      if (replied) {
        thinking.value = false
        await scrollToBottom()
        clearPoll()
        return
      }
    } catch {
      /* 单次失败继续 */
    }
    if (polls >= MAX_POLLS) {
      thinking.value = false
      stopThinkClock()
      ElMessage.warning('AI 回复较慢，可稍后下拉刷新查看结果')
      clearPoll()
      return
    }
    pollTimer = setTimeout(tick, POLL_MS)
  }
  pollTimer = setTimeout(tick, POLL_MS)
}

// ------------------------------------------------------------------ 确认上传

async function confirmUpload() {
  if (!activeId.value || !activeSession.value) return
  if (!isActive.value) {
    ElMessage.warning('该会话已结束')
    return
  }
  if (hasBuilt.value) {
    ElMessage.info(`该会话已建题：${activeSession.value.problemPid}`)
    return
  }
  let pid: string | undefined
  try {
    const r = await ElMessageBox.prompt(
      '确认后 AI 才会真正建题入库。可填写指定题号（留空 = 自动取 T 系列下一个空号）。',
      '确认并上传',
      {
        confirmButtonText: '确认上传',
        cancelButtonText: '再想想',
        inputPlaceholder: '留空 = 默认 T 系列，例如 T0063',
        inputValidator: (v) => !v || /^[A-Za-z0-9_-]{1,16}$/.test(v.trim()) || '题号只能含字母/数字/下划线/连字符（≤16 位）',
      },
    )
    pid = (r.value || '').trim() || undefined
  } catch {
    return // 取消
  }
  const sessionId = activeId.value
  const lastId = messages.value.length ? messages.value[messages.value.length - 1].id : 0
  try {
    await finalizeAiMakerSession(sessionId, pid)
    ElMessage.success('已确认上传，AI 正在建题…')
    // 拉一次详情看系统事件，并开始轮询建题结果
    await loadDetail(sessionId)
    startPoll(sessionId, lastId)
  } catch {
    /* 拦截器已提示 */
  }
}

// ------------------------------------------------------------------ 附件

function pickFiles() {
  fileInputEl.value?.click()
}

async function onFilesPicked(e: Event) {
  const el = e.target as HTMLInputElement
  const list = el.files
  if (!list || list.length === 0) return
  for (const f of Array.from(list)) {
    if (f.type.startsWith('image/')) {
      if (f.size > 5 * 1024 * 1024) {
        ElMessage.warning(`图片 ${f.name} 超过 5MB，已跳过`)
        continue
      }
      try {
        const r = await uploadFile(f, 'common')
        images.value.push({ id: r.id, name: f.name, url: r.url || fileUrl(r.id) })
      } catch {
        /* 拦截器已提示 */
      }
    } else {
      if (f.size > 2 * 1024 * 1024) {
        ElMessage.warning(`文件 ${f.name} 超过 2MB，暂不支持，已跳过`)
        continue
      }
      try {
        const text = await f.text()
        textFiles.value.push({ name: f.name, text })
      } catch {
        ElMessage.warning(`无法读取文件 ${f.name}`)
      }
    }
  }
  el.value = ''
}

function removeImage(i: number) {
  images.value.splice(i, 1)
}
function removeTextFile(i: number) {
  textFiles.value.splice(i, 1)
}

// ------------------------------------------------------------------ 工具

async function scrollToBottom() {
  await nextTick()
  const el = scrollEl.value
  if (el) {
    el.scrollTop = el.scrollHeight
  }
}

function onKeydown(e: Event) {
  if (!(e instanceof KeyboardEvent)) return
  if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') {
    e.preventDefault()
    send()
  }
}

function shortTime(s: string): string {
  return formatDateTime(s)
}

onMounted(loadSessions)
onBeforeUnmount(clearPoll)
</script>

<template>
  <section class="ai-maker">
    <!-- 左：会话列表 -->
    <aside class="session-pane">
      <div class="session-head">
        <span class="session-head-title">
          <el-icon><MagicStick /></el-icon>
          造题对话
        </span>
        <el-button size="small" type="primary" :icon="Plus" @click="newSession">新建</el-button>
      </div>
      <div class="session-list" v-loading="loadingSessions">
        <div
          v-for="s in sessions"
          :key="s.id"
          class="session-item"
          :class="{ active: s.id === activeId }"
          @click="openSession(s.id)"
        >
          <div class="session-title">{{ s.title || '新对话' }}</div>
          <div class="session-meta">
            <span class="session-time">{{ shortTime(s.updatedAt) }}</span>
            <el-tag v-if="s.pendingReply" size="small" type="warning" effect="light">造题中…</el-tag>
            <el-tag v-if="s.problemPid" size="small" type="success" effect="light">{{ s.problemPid }}</el-tag>
          </div>
        </div>
        <el-empty v-if="!loadingSessions && sessions.length === 0" description="还没有对话" :image-size="60" />
      </div>
      <div class="session-foot">
        <el-button text size="small" :icon="Refresh" @click="loadSessions">刷新列表</el-button>
      </div>
    </aside>

    <!-- 右：对话区 -->
    <div class="chat-pane">
      <template v-if="activeSession">
        <div class="chat-head">
          <div class="chat-head-left">
            <span class="chat-title">{{ activeSession.title || '新对话' }}</span>
            <el-tag size="small" :type="isActive ? 'primary' : 'info'" effect="light">
              {{ isActive ? '进行中' : '已结束' }}
            </el-tag>
            <el-tag v-if="activeSession.pendingReply" size="small" type="warning" effect="light" class="pending-tag">
              AI 造题中…
            </el-tag>
            <span v-if="hasBuilt" class="chat-built">
              已建题：
              <RLink :to="`/problems/${activeSession.problemPid}`" class="problem-link">{{ activeSession.problemPid }}</RLink>
            </span>
          </div>
        </div>

        <div ref="scrollEl" class="chat-body" v-loading="loadingDetail">
          <div v-for="m in messages" :key="m.id" class="msg-row" :class="`role-${m.role}`">
            <template v-if="m.role === 'system'">
              <div class="msg-system">— {{ m.content }} —</div>
            </template>
            <template v-else>
              <div class="bubble" :class="m.role === 'user' ? 'bubble-user' : 'bubble-assistant'">
                <div v-if="m.role === 'assistant'" class="bubble-md">
                  <MarkdownView :content="m.content" />
                </div>
                <div v-else class="bubble-text">{{ m.content }}</div>
                <div v-if="m.attachmentIds && m.attachmentIds.length" class="bubble-atts">
                  <a
                    v-for="fid in m.attachmentIds"
                    :key="fid"
                    :href="fileUrl(fid)"
                    target="_blank"
                    rel="noopener"
                    class="att-thumb"
                  >
                    <img :src="fileUrl(fid)" alt="附件" />
                  </a>
                </div>
              </div>
            </template>
          </div>
          <div v-if="thinking" class="msg-row role-assistant">
            <div class="bubble bubble-assistant thinking">
              <span class="dot" /><span class="dot" /><span class="dot" />
              <span class="thinking-text">AI 正在思考…<span v-if="thinkSeconds >= 3" class="thinking-time">（{{ thinkSeconds }}s）</span></span>
            </div>
          </div>
          <el-empty v-if="!loadingDetail && messages.length === 0" description="和造题 AI 说说你想要一道什么样的题吧" :image-size="72" />
        </div>

        <div class="chat-input">
          <div v-if="images.length || textFiles.length" class="att-strip">
            <div v-for="(im, i) in images" :key="`img-${im.id}`" class="att-item">
              <el-icon class="att-k"><Picture /></el-icon>
              <span class="att-name">{{ im.name }}</span>
              <el-button text size="small" @click="removeImage(i)">移除</el-button>
            </div>
            <div v-for="(tf, i) in textFiles" :key="`txt-${i}`" class="att-item">
              <el-icon class="att-k"><Document /></el-icon>
              <span class="att-name">{{ tf.name }}</span>
              <el-button text size="small" @click="removeTextFile(i)">移除</el-button>
            </div>
          </div>
          <el-input
            v-model="input"
            type="textarea"
            :rows="3"
            resize="none"
            maxlength="4000"
            placeholder="描述你的造题需求，或继续讨论…（Ctrl + Enter 发送）"
            :disabled="!isActive"
            @keydown="onKeydown"
          />
          <div class="chat-actions">
            <input
              ref="fileInputEl"
              type="file"
              multiple
              accept="image/*,.txt,.md,.cpp,.c,.h,.hpp,.py,.java,.js,.ts,.json,.csv"
              class="hidden-file"
              @change="onFilesPicked"
            />
            <el-button :icon="Paperclip" :disabled="!isActive" @click="pickFiles">附件</el-button>
            <span class="hint">图片直接上传，文件读取内容随消息发送</span>
            <div class="chat-actions-right">
              <el-button
                type="success"
                :icon="Check"
                :disabled="!isActive || hasBuilt"
                @click="confirmUpload"
              >
                确认并上传
              </el-button>
              <el-button type="primary" :icon="Promotion" :loading="sending" :disabled="!canSend || !isActive" @click="send">
                发送
              </el-button>
            </div>
          </div>
        </div>
      </template>

      <div v-else class="chat-empty">
        <el-empty description="选择左侧对话，或点「新建」开始一次造题对话" />
      </div>
    </div>
  </section>
</template>

<style scoped>
.ai-maker {
  display: flex;
  gap: 14px;
  height: 68vh;
  min-height: 480px;
}

/* 左栏 */
.session-pane {
  width: 250px;
  flex: 0 0 250px;
  display: flex;
  flex-direction: column;
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  background-color: var(--oj-card-bg);
  overflow: hidden;
}

.session-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  border-bottom: 1px solid var(--oj-border);
}

.session-head-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-weight: 600;
  color: var(--oj-text);
}

.session-list {
  flex: 1;
  overflow-y: auto;
  padding: 6px;
}

.session-item {
  padding: 8px 10px;
  border-radius: 4px;
  cursor: pointer;
  border: 1px solid transparent;
}

.session-item:hover {
  background-color: var(--oj-hover-bg, rgba(128, 128, 128, 0.08));
}

.session-item.active {
  border-color: var(--oj-accent);
  background-color: rgba(64, 128, 255, 0.08);
}

.session-title {
  font-size: 13px;
  color: var(--oj-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.session-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 4px;
  font-size: 11px;
  color: var(--oj-text-muted);
}

.session-foot {
  border-top: 1px solid var(--oj-border);
  padding: 6px 8px;
  text-align: center;
}

/* 右栏 */
.chat-pane {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  background-color: var(--oj-card-bg);
  overflow: hidden;
}

.chat-head {
  padding: 10px 14px;
  border-bottom: 1px solid var(--oj-border);
}

.chat-head-left {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.chat-title {
  font-weight: 600;
  color: var(--oj-text);
}

.chat-built {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.problem-link {
  color: var(--oj-accent);
  font-weight: 600;
}

.chat-body {
  flex: 1;
  overflow-y: auto;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.msg-row {
  display: flex;
}

.role-user {
  justify-content: flex-end;
}

.role-assistant {
  justify-content: flex-start;
}

.role-system {
  justify-content: center;
}

.msg-system {
  font-size: 12px;
  color: var(--oj-text-muted);
  background-color: rgba(128, 128, 128, 0.08);
  border-radius: 10px;
  padding: 2px 12px;
}

.bubble {
  max-width: 78%;
  padding: 8px 12px;
  border-radius: 8px;
  font-size: 14px;
  line-height: 1.6;
  word-break: break-word;
}

.bubble-user {
  background-color: var(--oj-accent);
  color: #fff;
  border-bottom-right-radius: 2px;
}

.bubble-assistant {
  background-color: var(--oj-assistant-bg, rgba(128, 128, 128, 0.1));
  color: var(--oj-text);
  border-bottom-left-radius: 2px;
}

.bubble-text {
  white-space: pre-wrap;
}

.bubble-atts {
  margin-top: 6px;
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.att-thumb img {
  width: 64px;
  height: 64px;
  object-fit: cover;
  border-radius: 4px;
  border: 1px solid var(--oj-border);
}

.thinking {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--oj-text-muted);
}
.thinking-text {
  font-size: 13px;
}
.thinking-time {
  color: var(--oj-text-muted);
  opacity: 0.75;
}

.dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background-color: var(--oj-text-muted);
  animation: blink 1.2s infinite ease-in-out;
}
.dot:nth-child(2) {
  animation-delay: 0.2s;
}
.dot:nth-child(3) {
  animation-delay: 0.4s;
}
@keyframes blink {
  0%,
  80%,
  100% {
    opacity: 0.2;
  }
  40% {
    opacity: 1;
  }
}

.chat-input {
  border-top: 1px solid var(--oj-border);
  padding: 10px 12px;
}

.att-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 8px;
}

.att-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: var(--oj-text);
  background-color: rgba(128, 128, 128, 0.1);
  border-radius: 4px;
  padding: 2px 6px;
}

.att-name {
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 8px;
  flex-wrap: wrap;
}

.chat-actions-right {
  margin-left: auto;
  display: flex;
  gap: 8px;
}

.hint {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.hidden-file {
  display: none;
}

.chat-empty {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.bubble-md :deep(.markdown-body) {
  background: transparent;
}
</style>
