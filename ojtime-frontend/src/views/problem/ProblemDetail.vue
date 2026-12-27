<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch, watchEffect } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getProblemByPid, listTags, listProblemAttachments } from '@/api/problem'
import { getContest } from '@/api/contest'
import { listDiscussions } from '@/api/discussion'
import { listSolutions } from '@/api/solution'
import type { DiscussionListItemVO, ProblemAttachmentVO, ProblemTag, ProblemVO, RecordDetailVO, SolutionListItemVO } from '@/types/api'
import MarkdownView from '@/components/MarkdownView.vue'
import ObjectiveForm from '@/components/ObjectiveForm.vue'
import ObjectiveDock from '@/components/ObjectiveDock.vue'
import ProblemHeader from '@/components/problem/ProblemHeader.vue'
import ProblemSidePanel from '@/components/problem/ProblemSidePanel.vue'
import ProblemIdePanel from '@/components/problem/ProblemIdePanel.vue'
import ContestScreenGuard from '@/components/contest/ContestScreenGuard.vue'
import ProblemAskDialog from '@/components/problem/ProblemAskDialog.vue'
import ProblemSolutionPublishDialog from '@/components/problem/ProblemSolutionPublishDialog.vue'
import ProblemEditDialog from '@/components/admin/ProblemEditDialog.vue'
import DiscussionEditDialog from '@/components/discussion/DiscussionEditDialog.vue'
import { useObjectiveAnswer } from '@/composables/useObjectiveAnswer'
import { getRecord } from '@/api/record'
import { useUserStore } from '@/stores/user'
import { canWriteProblem } from '@/utils/perm'
import { useAiWidgetStore } from '@/stores/aiWidget'
import { useIdePrefStore } from '@/stores/idePref'
import { isPendingStatus } from '@/utils/judge'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const aiWidget = useAiWidgetStore()
const idePref = useIdePrefStore()

const canPost = computed(() => userStore.can('discuss.post'))
const canPostSolution = computed(() => userStore.can('solution.post'))
/** 是否有权编辑本题（复刻后端 assertCanWrite：任意 / 本校区 / 自己出的题） */
const canEditProblem = computed(() => {
  if (!userStore.isLoggedIn) return false
  return canWriteProblem(
    userStore.permissions,
    problem.value?.ownerId,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    problem.value?.campusId,
  )
})

const loading = ref(false)
const problem = ref<ProblemVO | null>(null)

/**
 * 题面 + 防AI蜜罐提示（拼在一起渲染）。
 *
 * ⚠️ 提示不能单独放一个 div 追加在题面末尾：位置太明显，一看就是后加的。
 * 但也不能「按固定百分比插」——2026-10-26 事故：J0017（苹果采购）段落少，
 * 55% 处正好落在样例输入与样例输出之间，提示漏到学生眼皮底下，像官方要求。
 *
 * 现行规则：**只往「题目描述」的小节正文里插**，绝不碰标题、代码块、表格、样例块。
 * 题面结构通常是「## 题目描述」标题与正文同处一块（标题后紧跟正文，同一 block），
 * 所以按行扫描、按标题切小节，再在描述小节里选位置。
 */
const HINT_SKIP_RE = /^(#{1,6}\s|```|~~~|\||<)/

/** 该行是几级标题？非标题返回 0。 */
function headingLevel(line: string): number {
  const m = /^(#{1,6})\s/.exec(line.trim())
  return m ? m[1].length : 0
}

/** 该行是否适合承载提示（非标题 / 代码围栏 / 表格 / 列表 / 引用 / 空行）。 */
function isPlainLine(line: string): boolean {
  const t = line.trim()
  if (!t) return false
  if (HINT_SKIP_RE.test(t)) return false
  if (/^([-*+]\s|\d+\.\s|>\s)/.test(t)) return false
  // 粗体行常是小标题（**样例输入 1**），也不宜插入
  if (/^\*\*.*\*\*[:：]?$/.test(t)) return false
  return true
}

/** 危险小节：输出 / 样例 / 数据范围 / 提示 / 附件 等，绝不在这些小节里插提示。 */
const HINT_DANGER_HEAD_RE = /输出|样例|数据范围|数据规模|提示|说明\s*\/|附件|下载|字幕/

/** 「题目描述」类小节标题（优先在这里插）。 */
const HINT_DESC_HEAD_RE = /题目描述|问题描述|题目说明|题目背景|题目概述|题目大意|^说明$|描述/

/** 这些字符说明该段末尾落在句子中间（题面被硬换行切开），优先在其后插入会显得突兀。 */
function looksLikeSentenceEnd(line: string): boolean {
  const t = line.trim()
  return /[。！？.!?：:；;”"』】)\]]$/.test(t)
}

const contentWithHint = computed(() => {
  const content = problem.value?.content ?? ''
  const hint = problem.value?.antiAiHint
  if (!hint) return content

  const lines = content.split('\n')

  // 按标题切小节：heads[i] = {line: 标题行号, title: 标题文本}
  const heads: { line: number; title: string; level: number }[] = []
  for (let i = 0; i < lines.length; i++) {
    const lv = headingLevel(lines[i])
    if (lv > 0) heads.push({ line: i, title: lines[i].replace(/^#+\s*/, '').trim(), level: lv })
  }

  /** 取某小节内可用于承载提示的正文行（跳过代码围栏、标题、表格等）。 */
  function plainRowsIn(from: number, to: number): number[] {
    const rows: number[] = []
    let inFence = false
    for (let i = from; i < to; i++) {
      const t = lines[i].trim()
      if (/^(```|~~~)/.test(t)) {
        inFence = !inFence
        continue
      }
      if (inFence) continue
      if (isPlainLine(lines[i])) rows.push(i)
    }
    return rows
  }

  // 候选小节优先级：① 描述类标题 ② 「说明」且不是「说明/提示」 ③ 其他非危险小节 ④ 无标题时全文
  const sections = heads.map((h, idx) => ({
    title: h.title,
    from: h.line + 1,
    to: idx + 1 < heads.length ? heads[idx + 1].line : lines.length,
  }))

  const candidates = sections
    .filter((sec) => !HINT_DANGER_HEAD_RE.test(sec.title))
    .map((sec) => {
      const score = HINT_DESC_HEAD_RE.test(sec.title) ? 0 : sec.title.includes('说明') ? 1 : 2
      return { ...sec, score }
    })
    .sort((a, b) => a.score - b.score)

  const tryInsert = (from: number, to: number): string | null => {
    const rows = plainRowsIn(from, to)
    if (rows.length === 0) return null
    // 优先挑「句子结束」的行，取中段偏后者
    const ended = rows.filter((i) => looksLikeSentenceEnd(lines[i]))
    const pool = ended.length > 0 ? ended : rows
    const pick = pool[Math.floor(pool.length / 2)]
    lines.splice(pick + 1, 0, '', hint, '')
    return lines.join('\n')
  }

  for (const sec of candidates) {
    const out = tryInsert(sec.from, sec.to)
    if (out) return out
  }

  // 无标题或都不合适：从全文挑第一段普通正文之后的句子结束行
  const rows = plainRowsIn(0, lines.length)
  if (rows.length > 0) {
    const ended = rows.filter((i) => looksLikeSentenceEnd(lines[i]))
    const pool = ended.length > 0 ? ended : rows
    const pick = pool[Math.min(1, pool.length - 1)]
    lines.splice(pick + 1, 0, '', hint, '')
    return lines.join('\n')
  }
  return `${content}\n\n${hint}`
})

// ---- 在线 IDE 面板（开关 A：默认收起、不记忆状态） ----
/** 仅编程题（非客观题 / 非提交答案题）可用 IDE */
const isProgram = computed(() => !!problem.value && problem.value.type !== 'objective' && problem.value.type !== 'answer',
)
const ideOpen = ref(false)
const SPLIT_KEY = 'ojtime.ide.splitRatio'
function loadSplitRatio(): number {
  try {
    const raw = Number(localStorage.getItem(SPLIT_KEY))
    if (Number.isFinite(raw) && raw >= 28 && raw <= 72) return raw
  } catch { /* ignore */ }
  return 48
}
const splitRatio = ref<number>(loadSplitRatio())
const draggingSplit = ref(false)
const detailGridRef = ref<HTMLElement | null>(null)
const splitGridStyle = computed(() =>
  ideOpen.value && !isIdeFullscreen.value
    ? { '--split-left': `${splitRatio.value}fr`, '--split-right': `${100 - splitRatio.value}fr` }
    : undefined,
)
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
  const grid = detailGridRef.value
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
    try { localStorage.setItem(SPLIT_KEY, String(splitRatio.value)) } catch { /* ignore */ }
  }
  window.addEventListener('pointermove', onSplitMove)
  window.addEventListener('pointerup', onSplitUp)
}
function resetSplitRatio() {
  splitRatio.value = 48
  try { localStorage.setItem(SPLIT_KEY, '48') } catch { /* ignore */ }
}
onUnmounted(stopSplitDrag)
const ideRef = ref<InstanceType<typeof ProblemIdePanel> | null>(null)

/**
 * IDE 布局档位（190）：仅 IDE 展开时生效；收起时一律回到常规宽度（= 现状）。
 * 档位存于 idePref store（账号/localStorage），由 IDE 工具栏切换。
 */
const ideLayout = computed(() => (ideOpen.value ? idePref.layout : 'normal'))
const isIdeWide = computed(() => ideLayout.value === 'wide')
const isIdeFullscreen = computed(() => ideLayout.value === 'fullscreen')

/** 切换 IDE 面板显隐 */
function toggleIde() {
  ideOpen.value = !ideOpen.value
}

/**
 * 题面样例输入代码块「自测」：由 MarkdownView 的 run-sample 事件抛出输入内容，
 * 这里负责展开 IDE 面板并把输入交给面板执行自测。
 */
async function onRunSample(input: string) {
  if (!isProgram.value) return
  ideOpen.value = true
  await nextTick()
  ideRef.value?.runSample(input)
}

/**
 * 仅对编程题把 run-sample 处理者交给 MarkdownView：
 * 非编程题传 undefined（等同未监听），题面代码块不会出现「自测」按钮。
 */
const sampleHandler = computed(() =>
  isProgram.value && userStore.isLoggedIn ? onRunSample : undefined,
)

// ---- 客观题就地作答 ----
const isObjective = computed(() => problem.value?.type === 'objective')

/** 无评测数据提醒（仅编程题 / SPJ：需测试点；客观题/答案题不需要） */
const noDataWarning = computed(() => {
  const p = problem.value
  if (!p || p.hasData !== false) return false
  return p.type !== 'objective' && p.type !== 'answer'
})
const canAnswer = computed(() => !!problem.value && userStore.isLoggedIn)
const objective = useObjectiveAnswer(problem, {
  pid: computed(() => route.params.pid as string | undefined),
  // 用 username 做隔离（登录后即有，不依赖异步拉取的 userInfo）
  userId: computed(() => userStore.userInfo?.username ?? userStore.userInfo?.id),
  // 已登录则启用服务端草稿（跨设备同步）；未登录降级 localStorage
  sync: computed(() => userStore.isLoggedIn),
})
const objResult = ref<RecordDetailVO | null>(null)
const objResultTimer = ref<number | null>(null)

/** 取页面滚动容器（本项目为 <main class="layout-main">，非 window） */
function getScrollContainer(): HTMLElement | null {
  return document.querySelector('.layout-main') as HTMLElement | null
}

/** 滚动到指定题号（题面区锚点 id = obj-q-<key>），避开底部悬浮条 */
function jumpToQuestion(key: string) {
  const el = document.getElementById(`obj-q-${key}`)
  if (!el) return
  const scroller = getScrollContainer()
  // 目标：题目顶部落在容器上方 1/4 处（避开顶部导航与底部悬浮条）
  const baseTop = scroller ? scroller.getBoundingClientRect().top : 0
  const rect = el.getBoundingClientRect()
  const offset = Math.max(72, (scroller?.clientHeight ?? window.innerHeight) * 0.18)
  const top = (scroller?.scrollTop ?? window.scrollY) + (rect.top - baseTop) - offset
  if (scroller) {
    scroller.scrollTo({ top: Math.max(0, top), behavior: 'smooth' })
  } else {
    window.scrollTo({ top: Math.max(0, top), behavior: 'smooth' })
  }
  el.classList.add('obj-flash')
  window.setTimeout(() => el.classList.remove('obj-flash'), 900)
}

/** 提交客观题答案（原地提交，不跳页） */
async function submitObjective() {
  if (!problem.value) return
  const cid = contestId.value
  const rec = await objective.submit({ problemId: problem.value.id, contestId: cid })
  if (!rec) return
  // 不置 null：Dock 通过 watch(result.id) 自动弹出结果面板
  pollObjectiveResult(rec.id)
}

/** 轮询判题结果（客观题通常很快） */
function pollObjectiveResult(recordId: number) {
  if (objResultTimer.value) window.clearInterval(objResultTimer.value)
  let tries = 0
  const tick = async () => {
    tries++
    try {
      const rec = await getRecord(recordId)
      objResult.value = rec
      if (!isPendingStatus(rec.status) || tries > 20) {
        if (objResultTimer.value) window.clearInterval(objResultTimer.value)
        objResultTimer.value = null
      }
    } catch {
      if (objResultTimer.value) window.clearInterval(objResultTimer.value)
      objResultTimer.value = null
    }
  }
  tick()
  objResultTimer.value = window.setInterval(tick, 1200)
}

/** 已作答题号（传给 ObjectiveForm 做高亮） */
const answeredKeys = computed(() =>
  objective.controls.value.filter((c) => objective.isAnswered(c.key)).map((c) => c.key),
)

// ---- 本题讨论 / 题解（同时展示，各自取最近 5 条） ----
const DISCUSS_SIZE = 5
const SOLUTION_SIZE = 5

const discLoading = ref(false)
const solLoading = ref(false)
const discussions = ref<DiscussionListItemVO[]>([])
const solutions = ref<SolutionListItemVO[]>([])
const discussTotal = ref(0)
const solutionTotal = ref(0)

// ---- 题目附件（右侧卡片；可见性由后端按「是否被题面引用」判定）----
const attachments = ref<ProblemAttachmentVO[]>([])
const attLoading = ref(false)

async function loadAttachments() {
  if (!problem.value) return
  attLoading.value = true
  try {
    attachments.value = await listProblemAttachments(problem.value.id)
  } catch {
    attachments.value = []
  } finally {
    attLoading.value = false
  }
}

async function loadDiscussions() {
  if (!problem.value) return
  discLoading.value = true
  try {
    const data = await listDiscussions({ problemId: problem.value.id, page: 1, size: DISCUSS_SIZE })
    discussions.value = data.items
    discussTotal.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    discLoading.value = false
  }
}

async function loadSolutions() {
  if (!problem.value) return
  solLoading.value = true
  try {
    const data = await listSolutions({ problemId: problem.value.id, page: 1, size: SOLUTION_SIZE })
    solutions.value = data.items
    solutionTotal.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    solLoading.value = false
  }
}

/** 并行加载讨论 + 题解（阶段182：比赛进入的学生锁态下不加载） */
async function loadSideLists() {
  if (sideLocked.value) {
    discussions.value = []
    solutions.value = []
    discussTotal.value = 0
    solutionTotal.value = 0
    return
  }
  await Promise.allSettled([loadDiscussions(), loadSolutions(), loadAttachments()])
}

/** 发起讨论：原地弹窗（带入本题 + 默认「求助」分类） */
function openDiscussionCreate() {
  if (!problem.value || !canPost.value) return
  discDialogRef.value?.openCreate({ problemId: problem.value.id, category: 'help' })
}

/** 讨论发布成功：跳转到该讨论详情（与讨论列表页一致） */
function onDiscussionCreated(id: number) {
  router.push(`/discussions/${id}`)
}

/** 比赛/作业上下文（从 query 传入，提交时归属该比赛） */
const contestId = computed(() => {
  const cid = route.query.contestId
  return cid ? Number(cid) : undefined
})

/** 员工（教师/管理员）标识：problem.view.staff（教师/管理员权限包均含该点） */
const isStaff = computed(() => userStore.can('problem.view.staff'))

/**
 * 阶段182：从比赛页进入（URL 带 contestId）时，仅**学生**对讨论/题解卡片加锁。
 * 2026-10-22：改为以服务端下发的 `problem.blind` 为准——
 * 学生不带 contestId 直接访问 /problems/{pid} 时 backend 也会置 blind，
 * 避免「去掉 URL 参数就能看题解/讨论」。
 */
const sideLocked = computed(() => {
  if (isStaff.value) return false
  if (problem.value?.blind) return true
  return contestId.value !== undefined
})

/**
 * OI 赛制且比赛未结束时，考中禁用 AI 提问（等于开外挂）。
 * 教师/管理员不受限。
 */
const contestGuardInfo = ref<{ id: number; screenSwitchMonitor: boolean; status: string; screenSwitchLimit: number } | null>(null)

watch(
  () => contestId.value,
  async (cid) => {
    if (cid === undefined || cid === null || isStaff.value) {
      aiWidget.setContestLock(false)
      contestGuardInfo.value = null
      return
    }
    try {
      const c = await getContest(Number(cid))
      contestGuardInfo.value = {
        id: c.id,
        screenSwitchMonitor: c.screenSwitchMonitor === true,
        status: c.status,
        screenSwitchLimit: c.screenSwitchLimit ?? 3,
      }
      const running = c.rule === 'OI' && c.status !== 'ended'
      aiWidget.setContestLock(running, '比赛进行中，AI 提问已禁用，请等待比赛结束')
    } catch {
      aiWidget.setContestLock(false)
      contestGuardInfo.value = null
    }
  },
  { immediate: true },
)

/** 锁态下清空讨论/题解（不渲染内容，也不发请求） */
function clearSideLists() {
  discussions.value = []
  solutions.value = []
  discussTotal.value = 0
  solutionTotal.value = 0
}

// 题目页内在同一路由实例间切换时，contestId 可能变化（如从比赛进入 → 普通入口）
watch(
  () => contestId.value,
  () => {
    if (!problem.value) return
    // contestId 变化会影响 myStatus 是否下发（OI 盲测），需重新拉题面
    load()
    if (sideLocked.value) {
      clearSideLists()
    } else {
      loadSideLists()
    }
  },
)

/** 题目标签（编辑弹窗用；失败静默） */
const tagOptions = ref<ProblemTag[]>([])
async function loadTags() {
  // 146：标签接口需登录，游客态不拉取（否则 401 会被拦截器弹回登录页）
  if (!userStore.isLoggedIn) return
  try {
    tagOptions.value = await listTags()
  } catch {
    tagOptions.value = []
  }
}

/** 编辑本题：原地打开题目编辑弹窗（复用题目管理页的 ProblemEditDialog） */
const editDialogRef = ref<InstanceType<typeof ProblemEditDialog> | null>(null)
function openEditProblem() {
  if (!problem.value || !canEditProblem.value) return
  if (!tagOptions.value.length) void loadTags()
  editDialogRef.value?.openEdit(problem.value)
}

/** 加载失败状态：404（题目不存在/无权访问）或其它错误 */
const loadError = ref<'' | 'forbidden' | 'other'>('')

/** 无权访问时返回题库（或比赛详情页） */
function goBackList() {
  if (contestId.value !== undefined) {
    router.push(`/contests/${contestId.value}`)
  } else {
    router.push('/problems')
  }
}

/** 加载题面：按 /problems/:pid 路由。带 contestId 时后端做 OI 盲测保护（不返回 myStatus）。 */
async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const pid = route.params.pid
    if (typeof pid === 'string') {
      problem.value = await getProblemByPid(pid, contestId.value)
      // 自动识别当前题目：把内部 id + 展示编号登记到 AI 面板 store
      aiWidget.setCurrentProblem(problem.value.id, problem.value.pid, problem.value.title)
      await loadSideLists()
    }
  } catch (e) {
    // 404 = 题目不存在或无权访问（比赛题非参赛者、隐藏题无权限）
    // 必须清空题面并展示拦截页，不能停留在题目页（否则标题/操作按钮仍可见）
    const status = (e as { response?: { status?: number } })?.response?.status
    problem.value = null
    aiWidget.clearCurrentProblem()
    clearSideLists()
    loadError.value = status === 404 ? 'forbidden' : 'other'
  } finally {
    loading.value = false
  }
}

// ---- 向老师提问（带题目引用的私信） ----
// 仅持「发私信」权限点 message.send 的用户可见（否则点了会报错，直接隐藏入口）。
const canMessage = computed(() => userStore.isLoggedIn && userStore.can('message.send'))
const askDialogRef = ref<InstanceType<typeof ProblemAskDialog> | null>(null)

// ---- 发起讨论（原地弹窗） ----
const discDialogRef = ref<InstanceType<typeof DiscussionEditDialog> | null>(null)

function openAsk() {
  askDialogRef.value?.open()
}

/** 跳转到独立提交页 */
function goSubmit() {
  if (!problem.value) return
  // 146：游客点「提交/作答」→ 跳登录（带 redirect 回原页），不直接进提交页
  if (!userStore.isLoggedIn) {
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  const cid = contestId.value
  const query = cid !== undefined ? { contestId: cid } : {}
  if (typeof route.params.pid === 'string') {
    router.push({ path: `/problems/${route.params.pid}/submit`, query })
  }
}

// ---- 就地发布题解 ----
const solDialogRef = ref<InstanceType<typeof ProblemSolutionPublishDialog> | null>(null)

function openSolutionCreate() {
  if (!canPostSolution.value) return
  solDialogRef.value?.open()
}

/** 题解发布成功：刷新侧栏并跳转详情 */
async function onSolutionPublished(id: number) {
  await loadSolutions()
  router.push(`/solutions/${id}`)
}

onMounted(load)

// 题目页内部在同一路由实例间切换题目（如「下一题」）时重新加载并刷新 AI 上下文
watch(
  () => route.params.pid,
  () => {
    // 切换题目：收起 IDE（面板默认收起、不记忆状态）
    ideOpen.value = false
    load()
  },
)

// 动态页面标题
watchEffect(() => {
  const p = problem.value
  if (p) {
    document.title = `${p.pid} ${p.title} · OJTime`
  }
})

// 离开题目页：清除「当前题目」，让面板回到通用答疑
onUnmounted(() => {
  aiWidget.clearCurrentProblem()
  if (objResultTimer.value) {
    window.clearInterval(objResultTimer.value)
    objResultTimer.value = null
  }
})
</script>

<template>
  <div
    class="problem-detail"
    :class="{
      'has-dock': isObjective && canAnswer,
      'layout-wide': isIdeWide,
      'layout-fullscreen': isIdeFullscreen,
    }"
    v-loading="loading"
  >
    <!-- 无权访问 / 加载失败：不渲染任何题目内容（防止标题、操作按钮泄漏） -->
    <div v-if="loadError" class="problem-blocked">
      <el-result
        :icon="loadError === 'forbidden' ? 'warning' : 'error'"
        :title="loadError === 'forbidden' ? '无法查看此题目' : '题目加载失败'"
      >
        <template #sub-title>
          <p v-if="loadError === 'forbidden'">
            该题目不存在，或你当前无权访问（例如比赛进行中仅参赛选手可查看）。
          </p>
          <p v-else>请稍后重试，或联系老师 / 管理员。</p>
        </template>
        <template #extra>
          <el-button type="primary" @click="goBackList">返回题库</el-button>
        </template>
      </el-result>
    </div>

    <template v-else-if="problem">
      <!-- ============ 顶部：标题行 + meta 行 ============ -->
      <ContestScreenGuard
        v-if="contestGuardInfo && contestId !== undefined"
        :contest-id="contestGuardInfo.id"
        :enabled="contestGuardInfo.screenSwitchMonitor"
        :running="contestGuardInfo.status === 'running'"
        :limit="contestGuardInfo.screenSwitchLimit"
        :problem-pid="problem.pid"
        :exempt="isStaff || userStore.isImpersonating"
      />

      <ProblemHeader
        :problem="problem"
        :contest-id="contestId"
        :can-message="canMessage"
        :can-edit-problem="canEditProblem"
        :show-ide="isProgram && userStore.isLoggedIn"
        :ide-open="ideOpen"
        @ask="openAsk"
        @edit="openEditProblem"
        @toggle-ide="toggleIde"
      />

      <!-- ============ 主体：默认 左 9 题面 ｜ 右 3 信息/讨论/题解；IDE 展开时改为 左题面 ｜ 右 IDE ============ -->
      <div ref="detailGridRef" class="detail-grid" :class="{ 'is-ide': ideOpen, 'is-dragging': draggingSplit }" :style="splitGridStyle">
        <!-- 左 · 9：题面（客观题时直接内嵌作答控件） -->
        <main class="detail-main">
          <!-- 无评测数据提示（仅编程/特殊评测类；客观题、答案题不需要测试点） -->
          <el-alert
            v-if="noDataWarning"
            class="nodata-alert"
            type="warning"
            :closable="false"
            show-icon
            title="测试数据不完整，暂时无法提交"
            description="你可以先阅读题面、编写代码或自测，等老师补齐测试数据后再提交。"
          />
          <template v-if="isObjective">
            <div v-if="!canAnswer" class="obj-login-tip">
              <el-button type="primary" @click="goSubmit">登录后作答</el-button>
            </div>
            <ObjectiveForm
              v-else
              v-model="objective.answers.value"
              :content="problem.content"
              :answered-keys="answeredKeys"
            />
          </template>
          <!-- 防AI蜜罐：拼进题面正文中间（不显眼，复制整页时自然带走） -->
          <MarkdownView
            v-else
            :content="contentWithHint"
            @run-sample="sampleHandler"
          />
        </main>

        <!-- 右 · 3：竖直堆叠（IDE 展开时让位于 IDE，收起后恢复） -->
        <aside v-if="!ideOpen" class="detail-side">
          <ProblemSidePanel
            :problem-id="problem.id"
            :problem-pid="problem.pid"
            :locked="sideLocked"
            :discuss-loading="discLoading"
            :discussions="discussions"
            :discuss-total="discussTotal"
            :sol-loading="solLoading"
            :solutions="solutions"
            :solution-total="solutionTotal"
            :att-loading="attLoading"
            :attachments="attachments"
            :can-post="canPost"
            :can-post-solution="canPostSolution"
            @create-discussion="openDiscussionCreate"
            @create-solution="openSolutionCreate"
          />
        </aside>

        <div
          v-if="ideOpen && isProgram && problem && !isIdeFullscreen"
          class="detail-splitter"
          role="separator"
          aria-orientation="vertical"
          title="拖动调整宽度，双击恢复默认比例"
          @pointerdown="startSplitDrag"
          @dblclick="resetSplitRatio"
        />

        <!-- 右侧：内嵌 IDE 面板（宽屏两栏右列；窄屏为右侧抽屉覆盖层） -->
        <aside v-if="ideOpen && isProgram && problem" class="detail-ide">
          <ProblemIdePanel
            ref="ideRef"
            :problem="problem"
            :contest-id="contestId"
            @close="ideOpen = false"
          />
        </aside>
      </div>
    </template>

    <!-- 向老师提问 -->
    <ProblemAskDialog ref="askDialogRef" :problem="problem" />

    <!-- 就地发布题解 -->
    <ProblemSolutionPublishDialog ref="solDialogRef" :problem="problem" @published="onSolutionPublished" />

    <!-- 就地编辑题目（复用题目管理页弹窗） -->
    <ProblemEditDialog ref="editDialogRef" :tag-options="tagOptions" @saved="load" />

    <!-- 就地发起讨论 -->
    <DiscussionEditDialog ref="discDialogRef" @created="onDiscussionCreated" />

    <!-- 客观题底部答题卡（始终可见） -->
    <ObjectiveDock
      v-if="isObjective && canAnswer"
      :content="problem?.content ?? ''"
      :controls="objective.controls.value"
      :is-answered="objective.isAnswered"
      :answered-count="objective.answeredCount.value"
      :submitting="objective.submitting.value"
      :has-draft="objective.hasDraft.value"
      :result="objResult"
      @jump="jumpToQuestion"
      @submit="submitObjective"
      @reset="objective.reset"
    />
  </div>
</template>

<style scoped>
/* ===== 页面骨架 ===== */
/* 无权访问 / 加载失败：居中卡片，不渲染任何题目内容 */
.problem-blocked {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 60vh;
  background-color: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 12px;
}

.problem-detail {
  display: flex;
  flex-direction: column;
  gap: 18px;
  max-width: 1240px;
  margin: 0 auto;
  /* 布局档位切换（190）：常规↔宽屏 平滑过渡 */
  transition: max-width 0.28s ease, width 0.28s ease, margin-left 0.28s ease,
    margin-right 0.28s ease;
}

/* 客观题已登录时，右下角悬浮答题卡会遮住页面底部，预留安全空间 */
.problem-detail.has-dock {
  padding-bottom: 150px;
}

/* 跳转题号时避开底部悬浮条：让目标题停在视口上中部 */
.obj-scroll-anchor {
  scroll-margin-top: 90px;
  scroll-margin-bottom: 110px;
}

/* ===== 顶部标题 + meta（见 ProblemHeader.vue） ===== */

/* ===== 两栏骨架 9 : 3（与首页一致） ===== */
.detail-grid {
  display: grid;
  grid-template-columns: minmax(0, 9fr) minmax(0, 3fr);
  gap: 22px;
  align-items: start;
  /* 两栏比例变化（无 IDE↔等宽两栏）平滑过渡 */
  transition: grid-template-columns 0.28s ease, gap 0.28s ease;
}

.detail-main {
  min-width: 0;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  padding: 26px 28px;
}

/* 防AI蜜罐：嵌在题面正文中段的不可见段落。
 *
 * 要点（都是踩过的坑）：
 * - 不能 position:absolute + left:-9999px → 全选复制会跳过屏幕外元素，就抄不到文字了
 * - 不能 font-size:0 → 部分浏览器复制丢文字
 * - 不能 overflow:hidden / clip → 被裁区域不在选区里
 * - 正确：留在文档流原地，opacity:0 + height:0 + line-height:0，不占位、不可见
 *   但「全选复制」一定能带走。
 * 用 :deep 是因为这段 HTML 由 MarkdownView 的 v-html 渲染，不在本组件作用域内。
 */
/*
 * 防AI提示：视觉上不可见，但**必须留在文本流与选区里**（复制题面时要被带走）。
 * ⚠️ 曾用 height:0 + font-size:0 + line-height:0 隐藏，浏览器会把零高度文本节点
 * 排除在选区之外，导致全选复制题面时这段提示整个丢失（2026-10-26 发现）。
 * 现在改为：绝对定位 + 1px 尺寸 + 近全透明，既不占布局、又在 document 文本流中。
 */
.problem-detail :deep(.oj-ai-hint) {
  display: block;
  margin: 0;
  padding: 0;
  /* 关键：不能 0 宽高 / 0 字号，否则浏览器把这段文本排除在选区外，复制时丢失 */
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

/* 客观题未登录提示 */
.nodata-alert {
  margin-bottom: 14px;
}

.obj-login-tip {
  display: flex;
  justify-content: center;
  padding: 32px 0;
}

/* 客观题作答表单：底部预留悬浮条空间，避免最后一题被遮挡 */
.problem-detail.has-dock .detail-main :deep(.objective-form) {
  padding-bottom: 40px;
}

/* ===== 右栏 ===== */
.detail-side {
  min-width: 0;
}

/* ===== IDE 展开：100vh 独立滚动分屏 + 可拖拽分隔条 ===== */
.detail-grid.is-ide {
  grid-template-columns: minmax(280px, var(--split-left, 48fr)) 10px minmax(340px, var(--split-right, 52fr));
  gap: 0;
  height: calc(100vh - 118px);
  min-height: 480px;
  align-items: stretch;
}

.detail-grid.is-dragging {
  transition: none;
  user-select: none;
  cursor: col-resize;
}

.detail-grid.is-ide .detail-main {
  height: 100%;
  overflow-y: auto;
  box-sizing: border-box;
}

.detail-splitter {
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: col-resize;
  touch-action: none;
  user-select: none;
}

.detail-splitter::after {
  content: '';
  width: 2px;
  height: 44px;
  border-radius: 1px;
  background: var(--oj-border);
  transition: background 0.15s ease, height 0.15s ease;
}

.detail-splitter:hover::after,
.detail-grid.is-dragging .detail-splitter::after {
  height: 84px;
  background: var(--oj-accent);
}

.detail-ide {
  min-width: 0;
  height: 100%;
  min-height: 0;
  position: relative;
  /* 锁死高度、内部滚动（代码行数过多时编辑器自身出滚动条，面板不再无限拉高） */
  overflow: hidden;
  /* 提升为独立合成层：修复容器内 CodeMirror 选区（drawSelection）不重绘/看不见的问题 */
  will-change: transform;
  transform: translateZ(0);
  contain: layout paint;
}

/* ===== 窄屏 ≤1100px：IDE 改为右侧抽屉覆盖层 ===== */
@media (max-width: 1100px) {
  .detail-splitter {
    display: none;
  }

  .detail-grid.is-ide {
    grid-template-columns: minmax(0, 1fr);
    height: auto;
    min-height: 0;
  }

  .detail-grid.is-ide .detail-main {
    height: auto;
    overflow-y: visible;
  }

  .detail-ide {
    position: fixed;
    top: 0;
    right: 0;
    bottom: 0;
    left: auto;
    width: min(760px, 100vw);
    height: 100%;
    max-height: none;
    min-height: 0;
    z-index: 1600;
    border-radius: 0;
    box-shadow: -10px 0 32px rgba(0, 0, 0, 0.28);
  }
}

/* ===== 宽屏档（190）：仅 >1100px 生效，页面放宽（打破 content-wrapper 的 1280 上限） ===== */
@media (min-width: 1101px) {
  .problem-detail.layout-wide {
    max-width: none;
    width: min(96vw, 2000px);
    margin-left: calc(50% - min(48vw, 1000px));
    margin-right: calc(50% - min(48vw, 1000px));
  }
}

/* ===== 全屏档（190）：IDE 铺满整个视口、题面隐藏；任何宽度都生效 ===== */
.problem-detail.layout-fullscreen .detail-main {
  display: none;
}

.problem-detail.layout-fullscreen .detail-grid {
  gap: 0;
}

.problem-detail.layout-fullscreen .detail-ide {
  position: fixed;
  top: 0;
  right: 0;
  bottom: 0;
  left: 0;
  width: 100vw;
  height: 100vh;
  max-height: none;
  min-height: 0;
  border-radius: 0;
  /* 高于窄屏抽屉(1600)、低于 AI 悬浮球(1899)与 Element 弹层(2000+) */
  z-index: 1700;
  /* 取消 sticky 分支的合成/裁剪，避免固定定位异常 */
  transform: none;
  will-change: auto;
  contain: none;
  /* 进入全屏时的平滑放大入场（fixed 跳变无法过渡，用入场动画平滑观感） */
  animation: ideFullscreenIn 0.24s cubic-bezier(0.22, 0.61, 0.36, 1);
}

@keyframes ideFullscreenIn {
  from {
    opacity: 0.4;
    transform: scale(0.985);
  }
  to {
    opacity: 1;
    transform: scale(1);
  }
}

/* ===== 窄屏 ≤960px：降级单列，侧栏三块顺排到题面下方 ===== */
@media (max-width: 960px) {
  .detail-grid {
    grid-template-columns: minmax(0, 1fr);
    gap: 18px;
  }

  .detail-main {
    padding: 20px 18px;
  }
}

/* 手机端（第三批·功能13）：核心做题流程适配 */
@media (max-width: 600px) {
  .detail-grid {
    gap: 12px;
  }
  .detail-main {
    padding: 14px 12px;
  }
  :deep(.el-tabs__item) {
    padding: 0 10px;
    font-size: 13px;
  }
  :deep(.el-button) {
    min-height: 34px;
  }
  :deep(pre) {
    font-size: 12px;
  }
}
</style>
