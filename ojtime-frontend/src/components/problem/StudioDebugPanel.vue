<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch, watchEffect } from 'vue'
import { ArrowLeft, ArrowRight, Search } from '@element-plus/icons-vue'
import type {
  StudioAction,
  StudioDiagnostic,
  StudioEvent,
  StudioEventBatch,
  StudioProject,
  StudioSession,
  StudioStandard,
} from '@/types/studio'

const props = defineProps<{
  pid: string
  contestId?: number | null
  loginToken: string
  source: string
  standard: StudioStandard
  stdin: string
  breakpoints: number[]
}>()

const emit = defineEmits<{ highlight: [line: number | null] }>()

const STATUS_LABELS: Record<string, string> = {
  starting: '正在编译调试版本',
  running: '正在执行',
  pausing: '正在暂停',
  paused: '已暂停',
  exited: '程序已退出',
  stopped: '调试已停止',
  failed: '调试失败',
  timeout: '调试超时',
  trace_limit: '已达到记录上限',
  compile_error: '调试编译失败',
}

const ACTIVE_STATES = new Set(['starting', 'running', 'pausing', 'paused'])

const session = ref<StudioSession | null>(null)
const sessionProject = ref<StudioProject | null>(null)
const busy = ref(false)
const history = ref<StudioEvent[]>([])
const replayIndex = ref(0)
const follow = ref(true)
const statusMessage = ref('')
const lastErrorStatus = ref<number | null>(null)
const diagnostics = ref<StudioDiagnostic[]>([])
const activeTab = ref<'vars' | 'output' | 'stack'>('vars')
const varFilter = ref('')
const watchList = ref<string[]>([])
const watchInput = ref('')
const latestOutput = ref<{ stdout: string; stderr: string }>({ stdout: '', stderr: '' })
let breakpointSyncTimer: ReturnType<typeof setTimeout> | undefined

let closed = false
let ticket: { token: string; expiresAt: string } | undefined
let issuing: Promise<{ token: string; expiresAt: string }> | undefined
let pollController: AbortController | null = null
let pollTimer: ReturnType<typeof setTimeout> | undefined
let pollCursor = 0
let pollingSessionId: string | null = null

const base = computed(() => '/api/studio/' + encodeURIComponent(props.pid))
const authHeader = computed(() => 'Bearer ' + props.loginToken)

const isActive = computed(() => !!session.value && ACTIVE_STATES.has(session.value.status))
const isPaused = computed(() => session.value?.status === 'paused')
const isRunning = computed(() => session.value?.status === 'running')

const statusText = computed(() => {
  if (!session.value) return '等待启动'
  return STATUS_LABELS[session.value.status] ?? session.value.status
})

const statusTagType = computed<'info' | 'primary' | 'warning' | 'success' | 'danger'>(() => {
  const s = session.value?.status
  if (!s) return 'info'
  if (s === 'paused') return 'warning'
  if (s === 'starting' || s === 'running' || s === 'pausing') return 'primary'
  if (s === 'exited' || s === 'stopped') return 'success'
  return 'danger'
})

const currentEvent = computed(() => history.value[replayIndex.value] ?? null)
const currentSnapshot = computed(() => currentEvent.value?.snapshot ?? null)

const isSourceStale = computed(() => {
  if (!session.value || !sessionProject.value) return false
  return sessionProject.value.source !== props.source || sessionProject.value.standard !== props.standard
})

const highlightedLine = computed(() => {
  const loc = currentSnapshot.value?.location
  if (!loc || loc.file !== 'main.cpp' || !loc.line || isSourceStale.value) return null
  return loc.line
})

const locationText = computed(() => {
  const loc = currentSnapshot.value?.location
  if (!loc?.file || !loc.line) return ''
  return `${loc.file}:${loc.line} · GDB 停点`
})

const changeMap = computed(() => {
  const map = new Map<string, { before: string | null; after: string | null }>()
  for (const ch of currentEvent.value?.variableChanges ?? []) {
    map.set(ch.name, { before: ch.before, after: ch.after })
  }
  return map
})

const variableRows = computed(() => {
  const raw = currentSnapshot.value?.variables ?? []
  const kw = varFilter.value.trim().toLowerCase()
  return raw
    .filter((v) => !kw || v.name.toLowerCase().includes(kw))
    .map((v) => {
      const ch = changeMap.value.get(v.name)
      return {
        name: v.name,
        value: v.value ?? '未知',
        changed: !!ch,
        changeText: ch ? `${ch.before ?? '未知'} → ${v.value ?? '未知'}` : '',
      }
    })
})

const stackFrames = computed(() => currentSnapshot.value?.stack ?? [])
const watchRows = computed(() => {
  const evaluated = currentSnapshot.value?.watches ?? []
  const byExpr = new Map(evaluated.map((w) => [w.expression, w]))
  return watchList.value.map((expr) => {
    const hit = byExpr.get(expr)
    return {
      expression: expr,
      value: hit?.error ? `错误: ${hit.error}` : (hit?.value ?? '待求值'),
      isError: !!hit?.error,
    }
  })
})
const displayStdout = computed(() => {
  if (follow.value && latestOutput.value.stdout) return latestOutput.value.stdout
  return currentSnapshot.value?.stdout ?? latestOutput.value.stdout ?? ''
})
const hasOutput = computed(() => !!(displayStdout.value || displayStderr.value))
const displayStderr = computed(() => {
  if (follow.value && latestOutput.value.stderr) return latestOutput.value.stderr
  return currentSnapshot.value?.stderr ?? latestOutput.value.stderr ?? ''
})

const formattedDiagnostics = computed(() =>
  diagnostics.value.map(({ line, message }) => (line ? `第 ${line} 行：${message}` : message)),
)

async function rawRequest<T>(
  path: string,
  body?: unknown,
  credential?: string,
  signal?: AbortSignal,
): Promise<T> {
  const headers = new Headers({ Authorization: authHeader.value })
  if (credential) headers.set('X-Studio-Ticket', credential)
  if (body !== undefined) headers.set('Content-Type', 'application/json')
  const suffix = props.contestId != null
    ? (path.includes('?') ? '&' : '?') + 'contestId=' + encodeURIComponent(String(props.contestId))
    : ''
  const response = await fetch(base.value + path + suffix, {
    headers,
    method: body === undefined ? 'GET' : 'POST',
    body: body === undefined ? undefined : JSON.stringify(body),
    signal,
    cache: 'no-store',
  })
  const result = await response.json().catch(() => ({}))
  if (!response.ok) {
    throw Object.assign(
      new Error(result.error?.message ?? result.message ?? 'Studio 调试服务暂不可用。'),
      { status: response.status },
    )
  }
  return result as T
}

async function getTicket() {
  if (ticket && Date.parse(ticket.expiresAt) > Date.now()) return ticket
  issuing ??= rawRequest<NonNullable<typeof ticket>>('/ticket', {}).finally(() => {
    issuing = undefined
  })
  ticket = await issuing
  return ticket
}

async function studioRequest<T>(path: string, body?: unknown, signal?: AbortSignal): Promise<T> {
  const credential = await getTicket()
  try {
    return await rawRequest<T>(path, body, credential.token, signal)
  } catch (error) {
    if ((error as { status?: number }).status !== 403) throw error
    if (ticket === credential) ticket = undefined
    return rawRequest<T>(path, body, (await getTicket()).token, signal)
  }
}

function stopPolling() {
  clearTimeout(pollTimer)
  pollTimer = undefined
  pollController?.abort()
  pollController = null
  pollingSessionId = null
}

function schedulePoll(sessionId: string, delayMs: number) {
  if (closed || pollingSessionId !== sessionId) return
  clearTimeout(pollTimer)
  pollTimer = setTimeout(() => {
    void pollOnce(sessionId)
  }, delayMs)
}

async function pollOnce(sessionId: string) {
  if (closed || pollingSessionId !== sessionId || session.value?.id !== sessionId) return
  pollController?.abort()
  const controller = new AbortController()
  pollController = controller
  try {
    const batch = await studioRequest<StudioEventBatch>(
      `/sessions/${sessionId}/events?after=${pollCursor}`,
      undefined,
      controller.signal,
    )
    if (closed || controller.signal.aborted || session.value?.id !== sessionId) return
    const incoming = batch.events ?? []
    for (const ev of incoming) {
      if (ev.snapshot && (ev.snapshot.stdout !== undefined || ev.snapshot.stderr !== undefined)) {
        latestOutput.value = {
          stdout: ev.snapshot.stdout ?? '',
          stderr: ev.snapshot.stderr ?? '',
        }
      }
    }
    const snapshots = incoming.filter((ev) => ev.snapshot && !ev.snapshot.exited)
    if (snapshots.length) {
      history.value = [...history.value, ...snapshots]
      if (follow.value) {
        replayIndex.value = Math.max(0, history.value.length - 1)
      }
    }
    const last = incoming.at(-1)
    if (last) pollCursor = last.sequence
    const msg = incoming.filter((ev) => ev.message).at(-1)?.message
    if (msg) statusMessage.value = msg
    if (batch.lastSequence >= session.value.lastSequence) {
      session.value = {
        ...session.value,
        status: batch.status,
        lastSequence: batch.lastSequence,
      }
    }
    if (last && batch.status === 'compile_error') {
      void studioRequest<StudioSession>(`/sessions/${sessionId}`)
        .then((item) => {
          if (!closed && session.value?.id === sessionId) {
            diagnostics.value = item.diagnostics ?? []
          }
        })
        .catch(() => {})
    }
    lastErrorStatus.value = null
    const behind = pollCursor < batch.lastSequence
    if (behind) {
      schedulePoll(sessionId, 0)
    } else if (ACTIVE_STATES.has(batch.status)) {
      schedulePoll(sessionId, batch.status === 'paused' ? 2500 : 600)
    }
  } catch (error) {
    if (closed || controller.signal.aborted) return
    const status = (error as { status?: number }).status ?? 0
    lastErrorStatus.value = status
    statusMessage.value = (error as Error).message || '事件连接已断开。'
    if (![401, 403, 404].includes(status)) {
      schedulePoll(sessionId, 3500)
    }
  }
}

function startPolling(sessionId: string) {
  stopPolling()
  pollCursor = 0
  pollingSessionId = sessionId
  void pollOnce(sessionId)
}

async function startDebug() {
  if (busy.value || isActive.value) return
  if (!props.source.trim()) {
    statusMessage.value = '请先输入代码。'
    lastErrorStatus.value = null
    return
  }
  busy.value = true
  lastErrorStatus.value = null
  statusMessage.value = ''
  diagnostics.value = []
  history.value = []
  replayIndex.value = 0
  follow.value = true
  varFilter.value = ''
  latestOutput.value = { stdout: '', stderr: '' }
  stopPolling()

  const project: StudioProject = {
    source: props.source,
    standard: props.standard,
    stdin: props.stdin,
    breakpoints: props.breakpoints.map((line) => ({ file: 'main.cpp', line })),
    watches: [...watchList.value],
  }
  sessionProject.value = project

  try {
    const created = await studioRequest<StudioSession>('/sessions', project)
    if (closed) {
      void studioRequest(`/sessions/${created.id}/stop`, { expectedSequence: created.lastSequence }).catch(() => {})
      return
    }
    session.value = created
    startPolling(created.id)
  } catch (error) {
    lastErrorStatus.value = (error as { status?: number }).status ?? null
    statusMessage.value = (error as Error).message
  } finally {
    busy.value = false
  }
}

async function sendCommand(action: StudioAction) {
  if (busy.value || !session.value) return
  busy.value = true
  statusMessage.value = ''
  lastErrorStatus.value = null
  const currentId = session.value.id
  try {
    const updated = await studioRequest<StudioSession>(`/sessions/${currentId}/${action}`, {
      expectedSequence: session.value.lastSequence,
    })
    if (!closed && session.value?.id === currentId && updated.lastSequence >= session.value.lastSequence) {
      session.value = updated
      follow.value = true
      if (ACTIVE_STATES.has(updated.status) || action !== 'stop') {
        schedulePoll(currentId, 80)
      }
    }
  } catch (error) {
    lastErrorStatus.value = (error as { status?: number }).status ?? null
    statusMessage.value = (error as Error).message
  } finally {
    busy.value = false
  }
}

function stepReplay(delta: number) {
  const next = Math.max(0, Math.min(history.value.length - 1, replayIndex.value + delta))
  replayIndex.value = next
  follow.value = next === history.value.length - 1
}

function onReplaySlider(val: number | number[]) {
  const num = Array.isArray(val) ? (val[0] ?? 0) : val
  replayIndex.value = num
  follow.value = num === history.value.length - 1
}

function jumpLatest() {
  replayIndex.value = Math.max(0, history.value.length - 1)
  follow.value = true
}

async function syncWatches() {
  if (!session.value || !isPaused.value) return
  const sid = session.value.id
  try {
    await studioRequest(`/sessions/${sid}/watches`, { watches: [...watchList.value] })
    schedulePoll(sid, 80)
  } catch {
    // 非关键同步失败时不打断当前停点
  }
}

function addWatch() {
  const expr = watchInput.value.trim()
  if (!expr) return
  if (watchList.value.length >= 8) {
    statusMessage.value = '最多添加 8 条监视表达式。'
    return
  }
  if (!watchList.value.includes(expr)) {
    watchList.value = [...watchList.value, expr]
    void syncWatches()
  }
  watchInput.value = ''
}

function removeWatch(expr: string) {
  watchList.value = watchList.value.filter((item) => item !== expr)
  void syncWatches()
}

watch(
  () => props.breakpoints,
  (bps) => {
    clearTimeout(breakpointSyncTimer)
    if (!session.value || !isPaused.value || isSourceStale.value) return
    const sid = session.value.id
    breakpointSyncTimer = setTimeout(() => {
      if (closed || session.value?.id !== sid || !isPaused.value || isSourceStale.value) return
      void studioRequest(`/sessions/${sid}/breakpoints`, {
        breakpoints: bps.map((line) => ({ file: 'main.cpp', line })),
      }).catch(() => {})
    }, 150)
  },
  { deep: true },
)

function onKeydown(e: KeyboardEvent) {
  if (!isPaused.value || busy.value || e.ctrlKey || e.altKey || e.metaKey) return
  const target = e.target as HTMLElement | null
  if (target) {
    const tag = target.tagName
    if (tag === 'INPUT' || tag === 'TEXTAREA' || target.isContentEditable) return
  }
  if (e.key === 'F8') {
    e.preventDefault()
    void sendCommand('continue')
  } else if (e.key === 'F10') {
    e.preventDefault()
    void sendCommand('next')
  } else if (e.key === 'F11') {
    e.preventDefault()
    void sendCommand(e.shiftKey ? 'finish' : 'step')
  }
}

watch(
  () => props.pid,
  () => {
    ticket = undefined
  },
)

watchEffect(() => emit('highlight', highlightedLine.value))

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
})

onBeforeUnmount(() => {
  closed = true
  window.removeEventListener('keydown', onKeydown)
  clearTimeout(breakpointSyncTimer)
  stopPolling()
  if (session.value && ACTIVE_STATES.has(session.value.status)) {
    const s = session.value
    void studioRequest(`/sessions/${s.id}/stop`, { expectedSequence: s.lastSequence }).catch(() => {})
  }
  emit('highlight', null)
})
</script>

<template>
  <section class="studio-debug" aria-label="Studio 调试">
    <div class="studio-head">
      <div class="studio-head-left">
        <strong class="studio-title">GDB 调试</strong>
        <el-tag :type="statusTagType" size="small" effect="light">{{ statusText }}</el-tag>
        <span v-if="locationText" class="studio-loc">{{ locationText }}</span>
      </div>
      <span class="studio-hint">点击行号左侧添加断点，使用上方自测输入</span>
    </div>

    <div class="studio-toolbar">
      <el-button size="small" type="primary" :disabled="busy || isActive" @click="startDebug">
        启动调试
      </el-button>
      <el-button-group size="small">
        <el-button :disabled="busy || !isPaused" title="继续 (F8)" @click="sendCommand('continue')">继续</el-button>
        <el-button :disabled="busy || !isPaused" title="单步跳过 (F10)" @click="sendCommand('next')">跳过</el-button>
        <el-button :disabled="busy || !isPaused" title="单步进入 (F11)" @click="sendCommand('step')">进入</el-button>
        <el-button :disabled="busy || !isPaused" title="单步跳出 (Shift+F11)" @click="sendCommand('finish')">跳出</el-button>
      </el-button-group>
      <el-button size="small" :disabled="busy || !isRunning" @click="sendCommand('pause')">暂停</el-button>
      <el-button size="small" type="danger" plain :disabled="busy || !isActive" @click="sendCommand('stop')">
        停止
      </el-button>
    </div>

    <el-alert
      v-if="isSourceStale"
      type="warning"
      :closable="false"
      show-icon
      class="studio-alert"
      title="代码已修改，当前停点对应启动调试时的旧版本；如需调试新代码，请停止后重新启动。"
    />

    <el-alert
      v-if="lastErrorStatus === 429"
      type="warning"
      :closable="false"
      show-icon
      class="studio-alert"
      :title="statusMessage || '调试槽位繁忙，请稍后重试'"
    >
      <template #default>
        <el-button size="small" type="warning" plain :disabled="busy || isActive" @click="startDebug">
          重试
        </el-button>
      </template>
    </el-alert>
    <p v-else-if="statusMessage" class="studio-msg" role="status">{{ statusMessage }}</p>

    <el-alert
      v-if="formattedDiagnostics.length"
      type="error"
      :closable="false"
      show-icon
      class="studio-alert"
      title="调试编译失败"
    >
      <ul class="studio-diag-list">
        <li v-for="(item, idx) in formattedDiagnostics" :key="idx">{{ item }}</li>
      </ul>
    </el-alert>

    <div v-if="history.length" class="studio-replay">
      <span class="studio-replay-label">停点回看</span>
      <el-button size="small" :icon="ArrowLeft" circle :disabled="replayIndex <= 0" @click="stepReplay(-1)" />
      <el-slider
        class="studio-slider"
        :model-value="replayIndex"
        :min="0"
        :max="Math.max(0, history.length - 1)"
        :disabled="history.length < 2"
        :show-tooltip="false"
        @input="onReplaySlider"
      />
      <el-button
        size="small"
        :icon="ArrowRight"
        circle
        :disabled="replayIndex >= history.length - 1"
        @click="stepReplay(1)"
      />
      <span class="studio-replay-count">{{ replayIndex + 1 }} / {{ history.length }}</span>
      <el-button v-if="!follow" size="small" link type="primary" @click="jumpLatest">回到最新</el-button>
    </div>

    <el-tabs v-model="activeTab" class="studio-tabs">
      <el-tab-pane label="变量与监视" name="vars">
        <div class="studio-panel">
          <div class="studio-panel-head">
            <span>局部变量</span>
            <el-input
              v-if="(currentSnapshot?.variables?.length ?? 0) > 6"
              v-model="varFilter"
              size="small"
              clearable
              :prefix-icon="Search"
              placeholder="筛选变量"
              class="studio-var-filter"
            />
          </div>
          <el-table :data="variableRows" size="small" border empty-text="暂无停点变量" max-height="190">
            <el-table-column prop="name" label="变量" min-width="92" show-overflow-tooltip />
            <el-table-column prop="value" label="值" min-width="110" show-overflow-tooltip>
              <template #default="{ row }">
                <code :class="{ 'var-changed': row.changed }">{{ row.value }}</code>
              </template>
            </el-table-column>
            <el-table-column label="变更" min-width="110" show-overflow-tooltip>
              <template #default="{ row }">
                <el-tag v-if="row.changed" size="small" type="primary" effect="plain">{{ row.changeText }}</el-tag>
                <span v-else class="studio-muted">—</span>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <div class="studio-panel studio-watch-panel">
          <div class="studio-panel-head">
            <span>监视 ({{ watchList.length }}/8)</span>
            <form class="studio-watch-form" @submit.prevent="addWatch">
              <el-input
                v-model="watchInput"
                size="small"
                maxlength="128"
                placeholder="如 a[i] 或 x * 2"
                class="studio-watch-input"
              />
              <el-button size="small" native-type="submit" :disabled="!watchInput.trim() || watchList.length >= 8">
                添加
              </el-button>
            </form>
          </div>
          <el-table v-if="watchRows.length" :data="watchRows" size="small" border max-height="140">
            <el-table-column prop="expression" label="表达式" min-width="100" show-overflow-tooltip>
              <template #default="{ row }"><code>{{ row.expression }}</code></template>
            </el-table-column>
            <el-table-column prop="value" label="值" min-width="120" show-overflow-tooltip>
              <template #default="{ row }">
                <code :class="{ 'watch-error': row.isError }">{{ row.value }}</code>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="52" align="center">
              <template #default="{ row }">
                <el-button size="small" link type="danger" @click="removeWatch(row.expression)">删</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>

      <el-tab-pane name="output">
        <template #label>
          <span>程序输出<span v-if="hasOutput" class="studio-tab-dot" /></span>
        </template>
        <pre v-if="displayStdout" class="studio-output">{{ displayStdout }}</pre>
        <pre v-if="displayStderr" class="studio-output studio-stderr">{{ displayStderr }}</pre>
        <p v-if="!displayStdout && !displayStderr" class="studio-empty">暂无 stdout / stderr 输出</p>
      </el-tab-pane>

      <el-tab-pane :label="stackFrames.length ? `调用栈 (${stackFrames.length})` : '调用栈'" name="stack">
        <ul v-if="stackFrames.length" class="studio-stack">
          <li v-for="(frame, idx) in stackFrames" :key="idx">
            <span class="stack-idx">#{{ idx }}</span>
            <span class="stack-fn">{{ frame.function || '未知函数' }}</span>
            <span v-if="frame.file" class="stack-pos">{{ frame.file }}:{{ frame.line }}</span>
          </li>
        </ul>
        <p v-else class="studio-empty">暂无停点栈帧</p>
      </el-tab-pane>
    </el-tabs>
  </section>
</template>

<style scoped>
.studio-debug {
  padding: 10px 12px;
  border-top: 1px solid var(--oj-border, var(--el-border-color));
  background: var(--oj-card-bg, var(--el-bg-color));
  display: flex;
  flex-direction: column;
  gap: 8px;
  overflow-wrap: anywhere;
}
.studio-tabs :deep(.el-tabs__header) {
  margin-bottom: 8px;
}
.studio-tab-dot {
  display: inline-block;
  width: 6px;
  height: 6px;
  margin-left: 4px;
  border-radius: 50%;
  background: var(--el-color-primary);
  vertical-align: middle;
}
.studio-watch-panel {
  margin-top: 10px;
}
.studio-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.studio-head-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.studio-title {
  font-size: 14px;
}
.studio-loc,
.studio-hint,
.studio-msg,
.studio-muted,
.studio-empty,
.studio-replay-count {
  font-size: 12px;
  color: var(--oj-text-muted, var(--el-text-color-secondary));
}
.studio-msg {
  margin: 0;
}
.studio-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.studio-alert {
  padding: 8px 12px;
}
.studio-diag-list {
  margin: 4px 0 0;
  padding-left: 18px;
  font-size: 12px;
}
.studio-replay {
  display: flex;
  align-items: center;
  gap: 8px;
}
.studio-replay-label {
  font-size: 12px;
  white-space: nowrap;
  color: var(--el-text-color-regular);
}
.studio-slider {
  flex: 1;
  min-width: 100px;
}
.studio-replay-count {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.studio-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr);
  gap: 12px;
}
.studio-panel {
  min-width: 0;
}
.studio-panel-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
  font-size: 13px;
  font-weight: 600;
}
.studio-var-filter {
  width: 140px;
}
.var-changed {
  color: var(--el-color-primary);
  font-weight: 600;
}
.studio-stack {
  list-style: none;
  margin: 0;
  padding: 0;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  max-height: 220px;
  overflow-y: auto;
}
.studio-stack li {
  display: flex;
  align-items: baseline;
  gap: 6px;
  padding: 6px 10px;
  font-size: 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.studio-stack li:last-child {
  border-bottom: none;
}
.stack-idx {
  color: var(--el-text-color-secondary);
  font-variant-numeric: tabular-nums;
}
.stack-fn {
  font-family: var(--oj-font-mono, monospace);
  font-weight: 600;
}
.stack-pos {
  margin-left: auto;
  color: var(--el-text-color-secondary);
  font-size: 11px;
}
.studio-watch-form {
  display: flex;
  gap: 6px;
  align-items: center;
}
.studio-watch-input {
  width: 150px;
}
.watch-error {
  color: var(--el-color-danger);
}
.studio-output {
  margin: 0;
  padding: 8px 10px;
  font-size: 12px;
  line-height: 1.45;
  max-height: 160px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  background: var(--el-fill-color-lighter);
  font-family: var(--oj-font-mono, monospace);
}
.studio-stderr {
  margin-top: 6px;
  color: var(--el-color-danger);
  border-color: var(--el-color-danger-light-7);
}
.studio-empty {
  margin: 0;
  padding: 16px;
  text-align: center;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
}
@media (max-width: 720px) {
  .studio-grid {
    grid-template-columns: 1fr;
  }
}
</style>
