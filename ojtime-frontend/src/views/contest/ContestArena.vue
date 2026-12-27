<script setup lang="ts">
/**
 * OJTime Contest Arena —— 独立沉浸式竞赛工作区（/contests/:id/arena）。
 *
 * 复用现有题目渲染（MarkdownView）、在线 IDE 引擎（ProblemIdePanel + Studio 调试）、
 * 防切屏监控（ContestScreenGuard）、公告抽屉（ContestAnnouncePanel）与提交弹窗，
 * 隐藏站点全局导航、题库、讨论、商城与 AI 悬浮球，保持 Windows 7 + Chrome 109 兼容。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch, watchEffect } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Bell,
  Clock,
  Expand,
  Fold,
  FullScreen,
  List,
  Lock,
  Paperclip,
  SwitchButton,
} from '@element-plus/icons-vue'
import { getContest, getMyContestSubmissions, reportContestScreenSwitch, sendContestHeartbeat } from '@/api/contest'
import { getProblemByPid, listProblemAttachments } from '@/api/problem'
import MarkdownView from '@/components/MarkdownView.vue'
import ProblemIdePanel from '@/components/problem/ProblemIdePanel.vue'
import ContestScreenGuard from '@/components/contest/ContestScreenGuard.vue'
import ContestAnnouncePanel from '@/components/contest/ContestAnnouncePanel.vue'
import ContestSubmissionsDialog from '@/components/contest/ContestSubmissionsDialog.vue'
import RecordDetailDialog from '@/components/contest/RecordDetailDialog.vue'
import type {
  ContestDetailVO,
  ContestMySubmissionVO,
  ContestProblemVO,
  ProblemAttachmentVO,
  ProblemVO,
} from '@/types/api'
import { contestRuleLabel, formatMemoryKb, formatTimeMs } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import { canWriteScoped } from '@/utils/perm'
import { TOKEN_KEY } from '@/api/request'
import { injectAntiAiHint } from '@/utils/antiAiHint'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const contestId = computed(() => Number(route.params.id))
const loading = ref(false)
const contest = ref<ContestDetailVO | null>(null)
const loadError = ref('')

const isStaff = computed(() => userStore.can('contest.view.staff'))
const canManage = computed(() => {
  if (!userStore.isLoggedIn || !contest.value) return false
  return canWriteScoped(
    userStore.permissions,
    contest.value.ownerId,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    contest.value.campusId,
    { own: 'contest.edit.own', any: 'contest.edit.any', school: 'contest.edit.school' },
  )
})
const canViewProblems = computed(() => {
  if (isStaff.value) return true
  if (!contest.value?.participated) return false
  return contest.value.status !== 'upcoming'
})
const isHomework = computed(() => contest.value?.kind === 'homework')
const allowedLangList = computed(() =>
  (contest.value?.allowedLanguages || '')
    .split(',')
    .map((s) => s.trim().toLowerCase())
    .filter(Boolean),
)
const pasteBlocked = computed(
  () =>
    !!contest.value &&
    contest.value.status === 'running' &&
    contest.value.allowCopyPaste === false &&
    !isStaff.value &&
    !canManage.value,
)
let lastPasteReportAt = 0
function onPasteBlocked() {
  if (!contest.value || !pasteBlocked.value) return
  const nowTs = Date.now()
  if (nowTs - lastPasteReportAt < 3000) return
  lastPasteReportAt = nowTs
  void reportContestScreenSwitch(contest.value.id, {
    eventType: 'paste',
    problemPid: activePid.value || undefined,
  }).catch(() => undefined)
}
const orderedProblems = computed<ContestProblemVO[]>(() => {
  if (!contest.value?.problems) return []
  return [...contest.value.problems].sort((a, b) => a.displayOrder - b.displayOrder)
})

// ---- 题面与附件缓存（切题不重建组件、不退出全屏） ----
const problemCache = new Map<string, ProblemVO>()
const attachmentCache = new Map<string, ProblemAttachmentVO[]>()
const activePid = ref('')
const problemLoading = ref(false)
const problemError = ref('')
const currentProblem = ref<ProblemVO | null>(null)
const currentAttachments = ref<ProblemAttachmentVO[]>([])

const activeContestProblem = computed(() =>
  orderedProblems.value.find((p) => p.pid === activePid.value) ?? null,
)
const activeIndex = computed(() =>
  orderedProblems.value.findIndex((p) => p.pid === activePid.value),
)
const isProgram = computed(
  () => !!currentProblem.value && currentProblem.value.type !== 'objective' && currentProblem.value.type !== 'answer',
)
const currentContentWithHint = computed(() =>
  injectAntiAiHint(currentProblem.value?.content ?? '', currentProblem.value?.antiAiHint),
)

function problemLetter(index: number, fallbackOrder: number): string {
  if (index >= 0 && index < 26) return String.fromCharCode(65 + index)
  return String(fallbackOrder)
}

async function fetchProblem(pid: string) {
  if (!pid || !contest.value) return
  problemError.value = ''
  const cached = problemCache.get(pid)
  if (cached) {
    currentProblem.value = cached
    currentAttachments.value = attachmentCache.get(pid) ?? []
    return
  }
  problemLoading.value = true
  try {
    const prob = await getProblemByPid(pid, contest.value.id)
    problemCache.set(pid, prob)
    let atts: ProblemAttachmentVO[] = []
    try {
      atts = await listProblemAttachments(prob.id)
    } catch {
      atts = []
    }
    attachmentCache.set(pid, atts)
    if (activePid.value === pid) {
      currentProblem.value = prob
      currentAttachments.value = atts
    }
  } catch {
    if (activePid.value === pid) {
      currentProblem.value = null
      currentAttachments.value = []
      problemError.value = '题目加载失败，可能暂不可见或网络异常。'
    }
  } finally {
    if (activePid.value === pid) problemLoading.value = false
  }
}

function selectProblem(pid: string) {
  if (!pid || pid === activePid.value) return
  activePid.value = pid
  void router.replace({ query: { ...route.query, pid } })
}

watch(activePid, (pid) => {
  if (pid && canViewProblems.value) {
    void fetchProblem(pid)
    void pushHeartbeat()
  }
})

function formatFileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

function downloadAttachment(att: ProblemAttachmentVO) {
  if (!currentProblem.value) return
  const token = localStorage.getItem(TOKEN_KEY) || ''
  const url = `/api/problems/${currentProblem.value.id}/attachments/${att.id}/download?token=${encodeURIComponent(token)}`
  const a = document.createElement('a')
  a.href = url
  a.download = att.filename || `attachment-${att.id}`
  a.rel = 'noopener'
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
}

// ---- 我的提交状态与进度 ----
const mySubs = ref<Record<string, ContestMySubmissionVO>>({})

async function loadMySubmissions() {
  if (!contest.value) return
  try {
    const data = await getMyContestSubmissions(contest.value.id)
    const map: Record<string, ContestMySubmissionVO> = {}
    for (const it of data.items) map[String(it.problemId)] = it
    mySubs.value = map
  } catch {
    // 忽略瞬时错误，保留旧状态
  }
}

function mySubOf(problemId: number): ContestMySubmissionVO | undefined {
  return mySubs.value[String(problemId)]
}

function problemStatusClass(p: ContestProblemVO): string {
  const it = mySubOf(p.problemId)
  if (!it || !it.displayMode) return 'is-idle'
  if (it.displayMode === 'ac') return 'is-ac'
  if (it.displayMode === 'score') {
    if (p.score > 0 && (it.score ?? 0) >= p.score) return 'is-ac'
    if ((it.score ?? 0) > 0) return 'is-partial'
    return 'is-attempted'
  }
  if (it.displayMode === 'blind') return 'is-blind'
  if (it.displayMode === 'attempts') return 'is-attempted'
  return 'is-idle'
}

function problemStatusText(p: ContestProblemVO): string {
  const it = mySubOf(p.problemId)
  if (!it || !it.displayMode) return '未开始'
  switch (it.displayMode) {
    case 'ac':
      return 'AC'
    case 'attempts':
      return `-${it.attempts}`
    case 'blind':
      return `已交(${it.attempts})`
    case 'score':
      return `${it.score ?? 0}分`
    default:
      return '未开始'
  }
}

const isOiRunning = computed(
  () => contest.value?.rule === 'oi' && contest.value?.status === 'running',
)

const progressInfo = computed(() => {
  const total = orderedProblems.value.length
  let done = 0
  for (const p of orderedProblems.value) {
    const it = mySubOf(p.problemId)
    if (!it) continue
    if (isOiRunning.value) {
      if (it.displayMode === 'blind' || it.recordId != null) done++
    } else if (
      it.displayMode === 'ac' ||
      (it.displayMode === 'score' && p.score > 0 && (it.score ?? 0) >= p.score)
    ) {
      done++
    }
  }
  return {
    label: isOiRunning.value ? '已提交' : '已通过',
    done,
    total,
  }
})

// ---- 实时倒计时 ----
const clockOffsetMs = ref(0)
const now = ref(Date.now())
let clockTimer: number | undefined
let heartbeatTimer: number | undefined

async function pushHeartbeat() {
  if (!contest.value || contest.value.status !== 'running' || !canViewProblems.value) return
  try {
    const res = await sendContestHeartbeat(contest.value.id, activePid.value || undefined)
    if (res?.serverTime) {
      const st = new Date(res.serverTime).getTime()
      if (!Number.isNaN(st)) {
        clockOffsetMs.value = st - Date.now()
        now.value = Date.now() + clockOffsetMs.value
      }
    }
  } catch {
    // 心跳失败静默忽略，下次重试
  }
}
let autoRefreshedEnd = false
let autoRefreshedStart = false

function pad2(n: number): string {
  return n < 10 ? `0${n}` : String(n)
}

function formatRemain(ms: number): string {
  const sec = Math.max(0, Math.floor(ms / 1000))
  const h = Math.floor(sec / 3600)
  const m = Math.floor((sec % 3600) / 60)
  const s = sec % 60
  return `${pad2(h)}:${pad2(m)}:${pad2(s)}`
}

const remainEndMs = computed(() => {
  if (!contest.value?.endAt) return null
  const t = new Date(contest.value.endAt).getTime()
  return Number.isNaN(t) ? null : t - now.value
})

const remainStartMs = computed(() => {
  if (!contest.value?.beginAt) return null
  const t = new Date(contest.value.beginAt).getTime()
  return Number.isNaN(t) ? null : t - now.value
})

const countdownText = computed(() => {
  if (!contest.value) return '--:--:--'
  if (contest.value.status === 'ended') return '已结束'
  if (contest.value.status === 'upcoming') {
    return remainStartMs.value != null ? `距开始 ${formatRemain(remainStartMs.value)}` : '未开始'
  }
  return remainEndMs.value != null ? formatRemain(remainEndMs.value) : '进行中'
})

const countdownTier = computed(() => {
  if (contest.value?.status !== 'running' || remainEndMs.value == null) return 'cd-normal'
  if (remainEndMs.value <= 5 * 60 * 1000) return 'cd-danger'
  if (remainEndMs.value <= 15 * 60 * 1000) return 'cd-warn'
  return 'cd-normal'
})

// ---- 左侧题号栏折叠与分栏拖拽 ----
const RAIL_KEY = 'ojtime.arena.railCollapsed'
const SPLIT_KEY = 'ojtime.arena.splitRatio'

function loadRailCollapsed(): boolean {
  try {
    return localStorage.getItem(RAIL_KEY) === '1'
  } catch {
    return false
  }
}

function loadSplitRatio(): number {
  try {
    const raw = Number(localStorage.getItem(SPLIT_KEY))
    if (Number.isFinite(raw) && raw >= 28 && raw <= 72) return raw
  } catch {
    /* ignore */
  }
  return 46
}

const railCollapsed = ref(loadRailCollapsed())
function toggleRail() {
  railCollapsed.value = !railCollapsed.value
  try {
    localStorage.setItem(RAIL_KEY, railCollapsed.value ? '1' : '0')
  } catch {
    /* ignore */
  }
  void nextTick(() => window.dispatchEvent(new Event('resize')))
}

const splitRatio = ref<number>(loadSplitRatio())
const draggingSplit = ref(false)
const splitPaneRef = ref<HTMLElement | null>(null)
const splitGridStyle = computed(() => ({
  '--arena-left': `${splitRatio.value}fr`,
  '--arena-right': `${100 - splitRatio.value}fr`,
}))

let onSplitMove: ((ev: PointerEvent) => void) | null = null
let onSplitUp: (() => void) | null = null

function stopSplitDrag() {
  if (onSplitMove) window.removeEventListener('pointermove', onSplitMove)
  if (onSplitUp) window.removeEventListener('pointerup', onSplitUp)
  onSplitMove = null
  onSplitUp = null
  draggingSplit.value = false
}

function startSplitDrag(e: PointerEvent) {
  const grid = splitPaneRef.value
  if (!grid) return
  e.preventDefault()
  stopSplitDrag()
  draggingSplit.value = true
  onSplitMove = (ev: PointerEvent) => {
    const rect = grid.getBoundingClientRect()
    if (rect.width <= 0) return
    const pct = ((ev.clientX - rect.left) / rect.width) * 100
    splitRatio.value = Math.round(Math.min(72, Math.max(28, pct)) * 10) / 10
  }
  onSplitUp = () => {
    stopSplitDrag()
    try {
      localStorage.setItem(SPLIT_KEY, String(splitRatio.value))
    } catch {
      /* ignore */
    }
    window.dispatchEvent(new Event('resize'))
  }
  window.addEventListener('pointermove', onSplitMove)
  window.addEventListener('pointerup', onSplitUp)
}

function resetSplitRatio() {
  splitRatio.value = 46
  try {
    localStorage.setItem(SPLIT_KEY, '46')
  } catch {
    /* ignore */
  }
  window.dispatchEvent(new Event('resize'))
}

// ---- IDE / 弹窗 / 抽屉 ----
const ideRef = ref<InstanceType<typeof ProblemIdePanel> | null>(null)
const announceOpen = ref(false)
const subDialogRef = ref<InstanceType<typeof ContestSubmissionsDialog> | null>(null)
const detailDialogRef = ref<InstanceType<typeof RecordDetailDialog> | null>(null)

function onRunSample(input: string) {
  if (!isProgram.value) return
  ideRef.value?.runSample(input)
}

function openSubmissions() {
  if (!contest.value) return
  subDialogRef.value?.open(contest.value.id, contest.value.title)
}

function openRecordDetail(problemId: number) {
  const it = mySubOf(problemId)
  if (!it || it.recordId == null) return
  detailDialogRef.value?.open(it.recordId)
}

// ---- 全屏控制 ----
const isFullscreen = ref(!!document.fullscreenElement)
const guardStatus = ref({ active: false, isFullscreen: false, count: 0, flagged: false })
const guardActiveForStudent = computed(
  () =>
    !!contest.value &&
    contest.value.screenSwitchMonitor === true &&
    contest.value.status === 'running' &&
    !isStaff.value &&
    !canManage.value,
)

function onFullscreenChange() {
  isFullscreen.value = !!document.fullscreenElement
}

async function toggleFullscreen() {
  try {
    if (document.fullscreenElement) {
      if (guardActiveForStudent.value) return
      await document.exitFullscreen()
    } else {
      await document.documentElement.requestFullscreen()
    }
  } catch {
    ElMessage.warning('浏览器未能切换全屏，请检查全屏权限')
  }
}

async function handleExit() {
  if (!contest.value) {
    void router.push('/contests')
    return
  }
  if (guardActiveForStudent.value) {
    try {
      await ElMessageBox.confirm(
        '当前比赛正在进行中，确认退出竞赛工作区返回比赛详情吗？',
        '退出竞赛模式',
        { confirmButtonText: '确认退出', cancelButtonText: '继续作答', type: 'warning' },
      )
    } catch {
      return
    }
  }
  void router.push(`/contests/${contest.value.id}`)
}

// ---- 数据加载 ----
async function loadContest() {
  if (!contestId.value) {
    loadError.value = '无效的比赛编号'
    return
  }
  loading.value = true
  loadError.value = ''
  try {
    contest.value = await getContest(contestId.value)
    if (contest.value.serverTime) {
      const st = new Date(contest.value.serverTime).getTime()
      if (!Number.isNaN(st)) {
        clockOffsetMs.value = st - Date.now()
        now.value = Date.now() + clockOffsetMs.value
      }
    }
    if (canViewProblems.value) {
      void pushHeartbeat()
      await loadMySubmissions()
      const qPid = typeof route.query.pid === 'string' ? route.query.pid : ''
      const matched = orderedProblems.value.find((p) => p.pid === qPid)
      const targetPid = matched?.pid ?? (orderedProblems.value.some((p) => p.pid === activePid.value) ? activePid.value : orderedProblems.value[0]?.pid ?? '')
      if (targetPid) {
        if (activePid.value === targetPid) {
          void fetchProblem(targetPid)
        } else {
          activePid.value = targetPid
        }
      }
    }
  } catch {
    loadError.value = '比赛加载失败，请返回比赛详情页重试。'
  } finally {
    loading.value = false
  }
}

function statusTagType(status: string): 'success' | 'primary' | 'info' {
  if (status === 'running') return 'success'
  if (status === 'upcoming') return 'primary'
  return 'info'
}

function statusText(status: string): string {
  if (status === 'running') return '进行中'
  if (status === 'upcoming') return '未开始'
  if (status === 'ended') return '已结束'
  return status
}

watch(contestId, () => {
  problemCache.clear()
  attachmentCache.clear()
  currentProblem.value = null
  currentAttachments.value = []
  activePid.value = ''
  autoRefreshedEnd = false
  autoRefreshedStart = false
  void loadContest()
})

watchEffect(() => {
  if (contest.value) {
    const p = activeContestProblem.value
    document.title = p
      ? `${p.pid} · ${contest.value.title} · 竞赛模式 · OJTime`
      : `${contest.value.title} · 竞赛模式 · OJTime`
  }
})

onMounted(() => {
  void loadContest()
  document.addEventListener('fullscreenchange', onFullscreenChange)
  clockTimer = window.setInterval(() => {
    now.value = Date.now() + clockOffsetMs.value
    if (contest.value?.status === 'running' && remainEndMs.value != null && remainEndMs.value <= 0 && !autoRefreshedEnd) {
      autoRefreshedEnd = true
      void loadContest()
    }
    if (contest.value?.status === 'upcoming' && remainStartMs.value != null && remainStartMs.value <= 0 && !autoRefreshedStart) {
      autoRefreshedStart = true
      void loadContest()
    }
  }, 1000)
  heartbeatTimer = window.setInterval(() => {
    void pushHeartbeat()
  }, 30_000)
})

onBeforeUnmount(() => {
  stopSplitDrag()
  document.removeEventListener('fullscreenchange', onFullscreenChange)
  if (clockTimer !== undefined) window.clearInterval(clockTimer)
  if (heartbeatTimer !== undefined) window.clearInterval(heartbeatTimer)
})
</script>

<template>
  <div class="arena-root" :class="{ 'is-dragging': draggingSplit }">
    <!-- 顶部竞赛状态栏（48px） -->
    <header class="arena-topbar">
      <div class="arena-top-left">
        <button
          class="arena-icon-btn"
          :title="railCollapsed ? '展开题目栏' : '收起题目栏'"
          @click="toggleRail"
        >
          <el-icon><Expand v-if="railCollapsed" /><Fold v-else /></el-icon>
        </button>
        <span class="arena-contest-title" :title="contest?.title || '竞赛工作区'">
          {{ contest?.title || '竞赛工作区' }}
        </span>
        <el-tag v-if="contest && !isHomework" size="small" effect="plain">
          {{ contestRuleLabel(contest.rule) }}
        </el-tag>
        <el-tag v-if="contest" size="small" :type="statusTagType(contest.status)">
          {{ statusText(contest.status) }}
        </el-tag>
        <el-tag v-if="pasteBlocked" size="small" type="warning" effect="plain">
          禁粘贴
        </el-tag>
        <el-tag v-if="allowedLangList.length" size="small" type="info" effect="plain">
          限 {{ allowedLangList.map((s) => s.toUpperCase()).join('/') }}
        </el-tag>
      </div>

      <div v-if="contest" class="arena-top-center">
        <div class="arena-pill" :class="countdownTier" title="比赛倒计时">
          <el-icon><Clock /></el-icon>
          <span class="oj-num">{{ countdownText }}</span>
        </div>
        <div v-if="canViewProblems" class="arena-pill arena-progress" title="完成进度">
          <span>{{ progressInfo.label }}</span>
          <strong class="oj-num">{{ progressInfo.done }} / {{ progressInfo.total }}</strong>
        </div>
      </div>

      <div class="arena-top-right">
        <el-button v-if="contest" size="small" :icon="Bell" @click="announceOpen = true">
          公告
        </el-button>
        <el-button v-if="contest" size="small" :icon="List" @click="openSubmissions">
          提交记录
        </el-button>
        <el-tag
          v-if="guardActiveForStudent && isFullscreen"
          size="small"
          :type="guardStatus.flagged ? 'danger' : 'success'"
          effect="dark"
        >
          防切屏监控 · {{ guardStatus.count }} 次
        </el-tag>
        <el-button
          v-else
          size="small"
          :icon="FullScreen"
          @click="toggleFullscreen"
        >
          {{ isFullscreen ? '退出全屏' : '全屏' }}
        </el-button>
        <el-button size="small" :icon="SwitchButton" @click="handleExit">
          退出
        </el-button>
      </div>
    </header>

    <!-- 主工作区 -->
    <div v-loading="loading" class="arena-body">
      <div v-if="loadError" class="arena-gate">
        <div class="arena-gate-card">
          <h3>{{ loadError }}</h3>
          <el-button type="primary" @click="router.push(`/contests/${contestId}`)">返回比赛详情</el-button>
        </div>
      </div>

      <div v-else-if="contest && !canViewProblems" class="arena-gate">
        <div class="arena-gate-card">
          <el-icon class="gate-icon"><Lock /></el-icon>
          <h3>{{ contest.status === 'upcoming' ? '比赛尚未开始' : '暂不可进入竞赛工作区' }}</h3>
          <p v-if="contest.status === 'upcoming'" class="gate-desc">
            {{ countdownText }}，开始后将自动开放题目。
          </p>
          <p v-else class="gate-desc">
            请先报名并确认已参与本场比赛后再进入作答。
          </p>
          <el-button type="primary" @click="router.push(`/contests/${contest.id}`)">返回比赛详情</el-button>
        </div>
      </div>

      <div v-else-if="contest && orderedProblems.length === 0" class="arena-gate">
        <div class="arena-gate-card">
          <h3>本场比赛暂无题目</h3>
          <el-button type="primary" @click="router.push(`/contests/${contest.id}`)">返回比赛详情</el-button>
        </div>
      </div>

      <template v-else-if="contest">
        <!-- 左侧可折叠题目栏 -->
        <aside class="arena-rail" :class="{ 'is-collapsed': railCollapsed }">
          <div class="rail-head">
            <span v-if="!railCollapsed" class="rail-title">比赛题目</span>
            <span class="rail-count oj-num">{{ orderedProblems.length }}</span>
          </div>
          <div class="rail-list">
            <div
              v-for="(p, idx) in orderedProblems"
              :key="p.pid"
              class="rail-item"
              :class="[{ 'is-active': p.pid === activePid }, problemStatusClass(p)]"
              :title="`${problemLetter(idx, p.displayOrder)}. ${p.title}（${problemStatusText(p)}）`"
              @click="selectProblem(p.pid)"
            >
              <span class="rail-badge oj-num">{{ problemLetter(idx, p.displayOrder) }}</span>
              <div v-if="!railCollapsed" class="rail-meta">
                <div class="rail-prob-title">{{ p.title }}</div>
                <div class="rail-prob-sub">
                  <span class="rail-pid oj-num">{{ p.pid }}</span>
                  <button
                    v-if="mySubOf(p.problemId)?.recordId != null"
                    type="button"
                    class="rail-status-btn"
                    title="点击查看代表提交"
                    @click.stop="openRecordDetail(p.problemId)"
                  >
                    {{ problemStatusText(p) }}
                  </button>
                  <span v-else class="rail-status-text">{{ problemStatusText(p) }}</span>
                </div>
              </div>
            </div>
          </div>
        </aside>

        <!-- 中右可拖拽分栏 -->
        <div ref="splitPaneRef" class="arena-split" :style="splitGridStyle">
          <!-- 左：题面区 -->
          <section v-loading="problemLoading" class="arena-stmt-pane">
            <div v-if="problemError" class="arena-pane-empty">
              <p>{{ problemError }}</p>
              <el-button size="small" @click="fetchProblem(activePid)">重试</el-button>
            </div>
            <template v-else-if="currentProblem">
              <header class="stmt-head">
                <div class="stmt-title-row">
                  <span class="stmt-letter oj-num">
                    {{ problemLetter(activeIndex, activeContestProblem?.displayOrder ?? 1) }}
                  </span>
                  <span class="stmt-pid oj-num">#{{ currentProblem.pid }}</span>
                  <h1 class="stmt-title">{{ currentProblem.title }}</h1>
                </div>
                <div class="stmt-limits">
                  <el-tag v-if="activeContestProblem" size="small" effect="plain">
                    {{ activeContestProblem.score }} 分
                  </el-tag>
                  <el-tag v-if="isProgram" size="small" type="info" effect="plain">
                    时间 {{ formatTimeMs(currentProblem.timeMs) }}
                  </el-tag>
                  <el-tag v-if="isProgram" size="small" type="info" effect="plain">
                    内存 {{ formatMemoryKb(currentProblem.memoryKb) }}
                  </el-tag>
                </div>
              </header>

              <div v-if="currentAttachments.length" class="stmt-attachments">
                <div class="att-head">
                  <el-icon><Paperclip /></el-icon>
                  <span>附件（{{ currentAttachments.length }}）</span>
                </div>
                <div class="att-list">
                  <button
                    v-for="att in currentAttachments"
                    :key="att.id"
                    type="button"
                    class="att-item"
                    @click="downloadAttachment(att)"
                  >
                    <span>{{ att.filename }}</span>
                    <span class="att-size oj-num">{{ formatFileSize(att.sizeBytes) }}</span>
                  </button>
                </div>
              </div>

              <div class="stmt-content">
                <MarkdownView
                  :content="currentContentWithHint"
                  @run-sample="isProgram && userStore.isLoggedIn ? onRunSample : undefined"
                />
              </div>
            </template>
          </section>

          <!-- 分栏拖拽条 -->
          <div
            class="arena-splitter"
            title="拖动调整左右宽度，双击重置"
            @pointerdown="startSplitDrag"
            @dblclick="resetSplitRatio"
          />

          <!-- 右：IDE 区 -->
          <section class="arena-ide-pane">
            <ProblemIdePanel
              v-if="currentProblem && isProgram"
              ref="ideRef"
              :problem="currentProblem"
              :contest-id="contest.id"
              :contest-arena="true"
              :allowed-languages="allowedLangList"
              :disable-paste="pasteBlocked"
              @submitted="loadMySubmissions"
              @paste-blocked="onPasteBlocked"
            />
            <div v-else-if="currentProblem && !isProgram" class="arena-pane-empty">
              <p>本题为非编程题，请前往题目页面完成作答。</p>
              <el-button
                type="primary"
                @click="router.push({ path: `/problems/${currentProblem.pid}`, query: { contestId: contest.id } })"
              >
                打开题目页面
              </el-button>
            </div>
            <div v-else class="arena-pane-empty">请选择左侧题目开始作答</div>
          </section>
        </div>
      </template>
    </div>

    <!-- 公告抽屉 -->
    <el-drawer
      v-model="announceOpen"
      title="比赛公告 / 文件"
      size="min(92vw, 560px)"
      append-to-body
    >
      <ContestAnnouncePanel v-if="contest" :contest-id="contest.id" :can-manage="canManage" />
    </el-drawer>

    <!-- 提交记录弹窗 -->
    <ContestSubmissionsDialog ref="subDialogRef" :can-rejudge="false" />

    <!-- 单条记录详情弹窗 -->
    <RecordDetailDialog ref="detailDialogRef" />

    <!-- 防切屏监控 -->
    <ContestScreenGuard
      v-if="contest"
      :contest-id="contest.id"
      :enabled="contest.screenSwitchMonitor === true"
      :running="contest.status === 'running'"
      :limit="contest.screenSwitchLimit ?? 3"
      :problem-pid="activePid"
      :exempt="isStaff || canManage"
      :hide-bar="true"
      @status="guardStatus = $event"
    />
  </div>
</template>

<style scoped>
.arena-root {
  display: flex;
  flex-direction: column;
  height: 100vh;
  width: 100vw;
  overflow: hidden;
  background: var(--oj-bg, #f5f7fa);
  color: var(--oj-text, #1f2937);
}
.arena-root.is-dragging {
  user-select: none;
  cursor: col-resize;
}

/* ===== 顶栏 ===== */
.arena-topbar {
  flex: none;
  height: 48px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 0 12px;
  background: var(--oj-card-bg, #fff);
  border-bottom: 1px solid var(--oj-border, #e5e7eb);
  z-index: 20;
}
.arena-top-left,
.arena-top-center,
.arena-top-right {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.arena-top-left { flex: 1 1 auto; }
.arena-top-center { flex: 0 0 auto; }
.arena-top-right { flex: 1 1 auto; justify-content: flex-end; }

.arena-icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border: 1px solid var(--oj-border, #e5e7eb);
  border-radius: 4px;
  background: transparent;
  color: var(--oj-text, #1f2937);
  cursor: pointer;
}
.arena-icon-btn:hover {
  background: var(--el-fill-color-light);
  color: var(--el-color-primary);
}
.arena-contest-title {
  font-size: 14px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 320px;
}

.arena-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 12px;
  border-radius: 999px;
  font-size: 13px;
  font-weight: 600;
  background: var(--el-fill-color-light);
  color: var(--oj-text, #1f2937);
  white-space: nowrap;
}
.arena-pill.cd-warn {
  background: #fef3c7;
  color: #b45309;
}
.arena-pill.cd-danger {
  background: #fee2e2;
  color: #b91c1c;
}
.arena-progress {
  font-weight: 500;
  color: var(--oj-text-muted, #4b5563);
}
.arena-progress strong {
  color: var(--oj-text, #1f2937);
}

/* ===== 主体 ===== */
.arena-body {
  flex: 1 1 auto;
  min-height: 0;
  display: flex;
  overflow: hidden;
}

/* ===== 门禁/空态 ===== */
.arena-gate {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}
.arena-gate-card {
  max-width: 420px;
  width: 100%;
  padding: 32px 28px;
  border: 1px solid var(--oj-border, #e5e7eb);
  border-radius: 10px;
  background: var(--oj-card-bg, #fff);
  text-align: center;
}
.gate-icon {
  font-size: 36px;
  color: var(--el-color-warning);
  margin-bottom: 10px;
}
.gate-desc {
  color: var(--oj-text-muted, #6b7280);
  font-size: 14px;
  line-height: 1.6;
  margin: 8px 0 20px;
}

/* ===== 左侧题目栏 ===== */
.arena-rail {
  flex: 0 0 220px;
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: var(--oj-card-bg, #fff);
  border-right: 1px solid var(--oj-border, #e5e7eb);
  overflow: hidden;
}
.arena-rail.is-collapsed {
  flex: 0 0 58px;
}
.rail-head {
  flex: none;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  border-bottom: 1px solid var(--oj-border, #e5e7eb);
  font-size: 12px;
  color: var(--oj-text-muted, #6b7280);
}
.arena-rail.is-collapsed .rail-head {
  justify-content: center;
}
.rail-title { font-weight: 600; }
.rail-list {
  flex: 1 1 auto;
  overflow-y: auto;
  padding: 6px;
}
.rail-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px;
  border-radius: 6px;
  cursor: pointer;
  margin-bottom: 4px;
  border: 1px solid transparent;
  transition: background-color 0.15s, border-color 0.15s;
}
.arena-rail.is-collapsed .rail-item {
  justify-content: center;
  padding: 8px 4px;
}
.rail-item:hover {
  background: var(--el-fill-color-light);
}
.rail-item.is-active {
  background: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-5);
}

.rail-badge {
  flex: 0 0 28px;
  height: 28px;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 700;
  background: var(--el-fill-color);
  color: var(--oj-text-muted, #6b7280);
}
.rail-item.is-ac .rail-badge {
  background: #dcfce7;
  color: #15803d;
}
.rail-item.is-partial .rail-badge {
  background: #fef3c7;
  color: #b45309;
}
.rail-item.is-blind .rail-badge {
  background: #dbeafe;
  color: #1d4ed8;
}
.rail-item.is-attempted .rail-badge {
  background: #fee2e2;
  color: #b91c1c;
}

.rail-meta {
  flex: 1 1 auto;
  min-width: 0;
}
.rail-prob-title {
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.rail-prob-sub {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 2px;
  font-size: 11px;
  color: var(--oj-text-muted, #6b7280);
}
.rail-status-btn {
  border: none;
  padding: 0 4px;
  background: transparent;
  font-size: 11px;
  font-weight: 600;
  color: var(--el-color-primary);
  cursor: pointer;
}
.rail-item.is-ac .rail-status-btn,
.rail-item.is-ac .rail-status-text { color: #15803d; }
.rail-item.is-partial .rail-status-btn,
.rail-item.is-partial .rail-status-text { color: #b45309; }
.rail-item.is-blind .rail-status-btn,
.rail-item.is-blind .rail-status-text { color: #1d4ed8; }
.rail-item.is-attempted .rail-status-btn,
.rail-item.is-attempted .rail-status-text { color: #b91c1c; }

/* ===== 中右拖拽分栏 ===== */
.arena-split {
  flex: 1 1 auto;
  min-width: 0;
  min-height: 0;
  display: grid;
  grid-template-columns: var(--arena-left, 46fr) 8px var(--arena-right, 54fr);
  overflow: hidden;
}
.arena-stmt-pane {
  min-width: 0;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 22px;
  background: var(--oj-card-bg, #fff);
}
.arena-splitter {
  position: relative;
  cursor: col-resize;
  background: var(--oj-bg, #f5f7fa);
  border-left: 1px solid var(--oj-border, #e5e7eb);
  border-right: 1px solid var(--oj-border, #e5e7eb);
}
.arena-splitter::after {
  content: '';
  position: absolute;
  top: 50%;
  left: 50%;
  width: 2px;
  height: 36px;
  transform: translate(-50%, -50%);
  border-radius: 2px;
  background: var(--oj-border, #cbd5e1);
}
.arena-splitter:hover::after {
  background: var(--el-color-primary);
}
.arena-ide-pane {
  min-width: 0;
  min-height: 0;
  height: 100%;
  overflow: hidden;
  padding: 6px;
  background: var(--oj-bg, #f5f7fa);
}

.stmt-head {
  padding-bottom: 12px;
  margin-bottom: 16px;
  border-bottom: 1px solid var(--oj-border, #e5e7eb);
}
.stmt-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.stmt-letter {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 26px;
  height: 26px;
  border-radius: 6px;
  font-size: 14px;
  font-weight: 700;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
}
.stmt-pid {
  font-size: 13px;
  color: var(--oj-text-muted, #6b7280);
}
.stmt-title {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
  line-height: 1.35;
}
.stmt-limits {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 10px;
}

.stmt-attachments {
  margin-bottom: 16px;
  padding: 10px 12px;
  border: 1px solid var(--oj-border, #e5e7eb);
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
}
.att-head {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  margin-bottom: 6px;
}
.att-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.att-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border: 1px solid var(--oj-border, #e5e7eb);
  border-radius: 4px;
  background: var(--oj-card-bg, #fff);
  color: var(--el-color-primary);
  font-size: 12px;
  cursor: pointer;
}
.att-item:hover {
  border-color: var(--el-color-primary);
}
.att-size {
  color: var(--oj-text-muted, #6b7280);
}

.arena-stmt-pane :deep(.oj-ai-hint) {
  display: block;
  margin: 0;
  padding: 0;
  width: 1px;
  height: 1px;
  overflow: hidden;
  font-size: 1px;
  line-height: 1px;
  color: transparent;
  opacity: 0.01;
  user-select: text;
  -webkit-user-select: text;
  pointer-events: none;
  word-break: break-all;
}

.arena-pane-empty {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
  color: var(--oj-text-muted, #6b7280);
  font-size: 14px;
  text-align: center;
}
</style>
