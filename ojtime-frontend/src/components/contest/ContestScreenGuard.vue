<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { getMyContestScreenSwitch, reportContestScreenSwitch } from '@/api/contest'

const props = defineProps<{
  contestId: number
  enabled: boolean
  running: boolean
  limit: number
  problemPid?: string
  exempt?: boolean
  /** 隐藏固定悬浮顶条（如 Contest Arena 将状态内嵌进顶栏时使用） */
  hideBar?: boolean
}>()

const emit = defineEmits<{
  (e: 'status', payload: { active: boolean; isFullscreen: boolean; count: number; flagged: boolean }): void
}>()

const active = computed(() => props.enabled && props.running && !props.exempt && props.contestId > 0)
const isFullscreen = ref(!!document.fullscreenElement)
const hasEnteredFullscreen = ref(!!document.fullscreenElement)
const count = ref(0)
const fullscreenFailed = ref(false)

const showGate = computed(() => active.value && !isFullscreen.value)
const flagged = computed(() => props.limit > 0 && count.value >= props.limit)

watch(
  [active, isFullscreen, count, flagged],
  ([a, fs, c, f]) => {
    emit('status', { active: a, isFullscreen: fs, count: c, flagged: f })
  },
  { immediate: true },
)

const tabId = Math.random().toString(36).slice(2)
let channel: BroadcastChannel | null = null
let hideTimer: ReturnType<typeof setTimeout> | null = null
let pendingLogId: number | null = null
let leftAt = 0
let pendingExitFsLogId: number | null = null
let exitFsAt = 0

function exitFsStorageKey() {
  return `ojtime.guard.exitFs.${props.contestId}`
}

function savePendingExitFs(id: number | null) {
  pendingExitFsLogId = id
  try {
    if (id != null) sessionStorage.setItem(exitFsStorageKey(), String(id))
    else sessionStorage.removeItem(exitFsStorageKey())
  } catch {
    // ignore
  }
}

function loadPendingExitFs(): number | null {
  try {
    const raw = Number(sessionStorage.getItem(exitFsStorageKey()))
    return Number.isFinite(raw) && raw > 0 ? raw : null
  } catch {
    return null
  }
}
let lastOtherTabVisibleAt = 0
let lastExitReportAt = 0

function clearHideTimer() {
  if (hideTimer) {
    clearTimeout(hideTimer)
    hideTimer = null
  }
}

function broadcastVisible() {
  try {
    channel?.postMessage({ type: 'visible', tabId, ts: Date.now() })
  } catch {
    // ignore
  }
}

function setupChannel() {
  if (channel) {
    channel.close()
    channel = null
  }
  if (typeof BroadcastChannel === 'undefined' || !props.contestId) return
  channel = new BroadcastChannel(`ojtime-contest-guard-${props.contestId}`)
  channel.onmessage = (ev) => {
    if (ev.data?.type === 'visible' && ev.data?.tabId !== tabId) {
      lastOtherTabVisibleAt = Date.now()
      clearHideTimer()
    }
  }
}

async function fetchInitialCount() {
  if (!active.value) return
  try {
    const res = await getMyContestScreenSwitch(props.contestId)
    count.value = res.totalCount ?? 0
  } catch {
    // ignore
  }
}

async function reportLeave(eventType: 'hidden' | 'blur' | 'exit_fullscreen') {
  if (!active.value) return
  const now = Date.now()
  if (eventType === 'exit_fullscreen') {
    if (pendingExitFsLogId != null || now - lastExitReportAt < 2000) return
    lastExitReportAt = now
    exitFsAt = now
    try {
      const res = await reportContestScreenSwitch(props.contestId, {
        eventType,
        problemPid: props.problemPid,
      })
      count.value = res.totalCount
      savePendingExitFs(res.logId)
      ElMessage.warning(`检测到退出全屏，已记录切屏（累计 ${count.value} 次）`)
    } catch {
      // ignore
    }
    return
  }
  if (pendingLogId != null || pendingExitFsLogId != null) return
  if (leftAt <= 0 || now - leftAt > 10_000) leftAt = now
  try {
    const res = await reportContestScreenSwitch(props.contestId, {
      eventType,
      problemPid: props.problemPid,
    })
    count.value = res.totalCount
    pendingLogId = res.logId
  } catch {
    // ignore
  }
}

async function reportFullscreenReturn() {
  const logId = pendingExitFsLogId ?? loadPendingExitFs()
  if (logId == null || !active.value) return
  const durationMs = exitFsAt > 0 ? Math.max(0, Date.now() - exitFsAt) : 0
  savePendingExitFs(null)
  try {
    const res = await reportContestScreenSwitch(props.contestId, { logId, durationMs })
    count.value = res.totalCount
  } catch {
    // ignore
  }
}

async function reportReturn() {
  clearHideTimer()
  broadcastVisible()
  if (pendingLogId == null || !active.value) return
  const logId = pendingLogId
  const durationMs = Math.max(0, Date.now() - leftAt)
  leftAt = 0
  pendingLogId = null
  try {
    const res = await reportContestScreenSwitch(props.contestId, { logId, durationMs })
    count.value = res.totalCount
    ElMessage.warning(`检测到离开比赛页面 ${(durationMs / 1000).toFixed(1)} 秒，已记录切屏（累计 ${count.value} 次）`)
  } catch {
    // ignore
  }
}

function scheduleLeave(eventType: 'hidden' | 'blur') {
  if (!active.value || !isFullscreen.value || pendingLogId != null || pendingExitFsLogId != null || hideTimer != null) return
  const hiddenAt = Date.now()
  hideTimer = setTimeout(() => {
    hideTimer = null
    if (!active.value) return
    if (document.visibilityState === 'visible' && document.hasFocus()) return
    if (lastOtherTabVisibleAt >= hiddenAt - 200 && Date.now() - lastOtherTabVisibleAt <= 2000) return
    leftAt = hiddenAt
    void reportLeave(eventType)
  }, 1500)
}

function onVisibilityChange() {
  if (document.visibilityState === 'hidden') scheduleLeave('hidden')
  else void reportReturn()
}

function onWindowBlur() {
  if (!active.value) return
  scheduleLeave('blur')
}

function onWindowFocus() {
  void reportReturn()
}

function onFullscreenChange() {
  const nowFs = !!document.fullscreenElement
  const prevFs = isFullscreen.value
  isFullscreen.value = nowFs
  if (nowFs) {
    hasEnteredFullscreen.value = true
    fullscreenFailed.value = false
    broadcastVisible()
    void reportFullscreenReturn()
  } else if (prevFs && hasEnteredFullscreen.value && active.value) {
    void reportLeave('exit_fullscreen')
  }
}

async function enterFullscreen() {
  fullscreenFailed.value = false
  try {
    await document.documentElement.requestFullscreen()
    isFullscreen.value = true
    hasEnteredFullscreen.value = true
    broadcastVisible()
    void reportFullscreenReturn()
  } catch {
    fullscreenFailed.value = true
  }
}

watch(
  () => [props.contestId, active.value] as const,
  () => {
    setupChannel()
    if (active.value) {
      broadcastVisible()
      void fetchInitialCount()
    } else {
      clearHideTimer()
    }
  },
  { immediate: true },
)

onMounted(() => {
  document.addEventListener('visibilitychange', onVisibilityChange)
  window.addEventListener('blur', onWindowBlur)
  window.addEventListener('focus', onWindowFocus)
  document.addEventListener('fullscreenchange', onFullscreenChange)
  if (document.visibilityState === 'visible') broadcastVisible()
})

onBeforeUnmount(() => {
  clearHideTimer()
  document.removeEventListener('visibilitychange', onVisibilityChange)
  window.removeEventListener('blur', onWindowBlur)
  window.removeEventListener('focus', onWindowFocus)
  document.removeEventListener('fullscreenchange', onFullscreenChange)
  if (channel) {
    channel.close()
    channel = null
  }
})
</script>

<template>
  <Teleport to="body">
    <div v-if="active && isFullscreen && !hideBar" class="guard-bar" :class="{ 'guard-bar-danger': flagged }">
      <span>防切屏监控中 · 请保持全屏作答</span>
      <span class="guard-bar-count">
        已记录切屏 <b>{{ count }}</b> 次<template v-if="limit > 0">（告警阈值 {{ limit }} 次）</template>
      </span>
    </div>

    <div v-if="showGate" class="guard-overlay">
      <div class="guard-card">
        <h2 class="guard-title">本场比赛已开启防切屏全屏监控</h2>
        <p class="guard-desc">
          请点击下方按钮进入全屏模式开始作答。比赛期间在站内切换题目不会退出全屏；
          <strong>退出全屏、切换标签页或离开浏览器窗口超过 1.5 秒</strong>将被记录并同步至监考后台。
        </p>
        <p v-if="count > 0" class="guard-count-warn">
          当前已记录切屏 <b>{{ count }}</b> 次
        </p>
        <p v-if="fullscreenFailed" class="guard-error">
          浏览器未能进入全屏，请检查是否拦截了全屏权限后重试。
        </p>
        <el-button type="primary" size="large" @click="enterFullscreen">
          进入全屏并开始作答
        </el-button>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.guard-bar {
  position: fixed;
  top: 0;
  left: 50%;
  transform: translateX(-50%);
  z-index: 1900;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 4px 16px;
  font-size: 12px;
  color: #8a5300;
  background: rgba(255, 246, 224, 0.96);
  border: 1px solid #f0d08a;
  border-top: none;
  border-radius: 0 0 10px 10px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
  pointer-events: none;
}
.guard-bar-danger {
  color: #a8071a;
  background: rgba(255, 241, 240, 0.97);
  border-color: #ffa39e;
}
.guard-overlay {
  position: fixed;
  inset: 0;
  z-index: 2500;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(15, 23, 42, 0.86);
  backdrop-filter: blur(6px);
  padding: 20px;
}
.guard-card {
  max-width: 480px;
  width: 100%;
  padding: 32px 28px;
  border-radius: 14px;
  background: var(--oj-card-bg, var(--el-bg-color-overlay, #ffffff));
  border: 1px solid var(--oj-border, var(--el-border-color, #e5e7eb));
  color: var(--oj-text, var(--el-text-color-primary, #1f2937));
  text-align: center;
  box-shadow: 0 20px 50px rgba(0, 0, 0, 0.35);
}
.guard-title { margin: 0 0 12px; font-size: 20px; font-weight: 700; color: var(--oj-text, var(--el-text-color-primary, #1f2937)); }
.guard-desc { margin: 0 0 18px; font-size: 14px; line-height: 1.7; color: var(--oj-text-muted, var(--el-text-color-regular, #4b5563)); }
.guard-desc strong { color: var(--oj-text, var(--el-text-color-primary, #1f2937)); }
.guard-count-warn { margin: 0 0 14px; font-size: 14px; color: #d97706; }
.guard-error { margin: 0 0 14px; font-size: 13px; color: #dc2626; }
</style>
