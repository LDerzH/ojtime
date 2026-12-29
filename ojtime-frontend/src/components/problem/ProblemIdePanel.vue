<script setup lang="ts">
/**
 * 题面内嵌在线 IDE 面板。
 *
 * 组成：语言/编译选项工具栏 + CodeMirror 代码编辑器 + 自测输入区 + 结果区。
 * - 「提交」：复用 api/record 的 submitCode，结果**内联**展示（不跳转独立提交页），
 *   轮询至终态；AC 时弹出现有 AcCelebrate 庆祝效果。
 * - 「自测/运行」：调用 api/problem 的 runCode（POST /api/problems/{pid}/run），
 *   在结果区展示 stdout / stderr / 状态 / 耗时。
 *
 * 面板自身持有代码与语言状态；父组件（题目页）通过 `runSample(input)` 方法，
 * 把题面样例输入代码块的内容抛进来执行自测（见 MarkdownView 的 run-sample 事件）。
 */
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { ArrowDown, ArrowUp, Close, DocumentCopy, FullScreen, Grid, Monitor, Setting, VideoPlay } from '@element-plus/icons-vue'
import StatusTag from '@/components/StatusTag.vue'
import AcCelebrate from '@/components/AcCelebrate.vue'
import { runCode } from '@/api/problem'
import { getRecord, submitCode } from '@/api/record'
import { getCodeDraft, saveCodeDraft } from '@/api/codeDraft'
import { useSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'
import {
  useIdePrefStore,
  FONT_FAMILY_OPTIONS,
  IDE_THEME_OPTIONS,
  FONT_SIZE_MIN,
  FONT_SIZE_MAX,
  FONT_SIZE_STEP,
  TEMPLATE_LANGUAGES,
} from '@/stores/idePref'
import type { IdeLayout, IdeTheme } from '@/api/uiPref'
import type { ProblemVO, RecordDetailVO, RunCodeResult } from '@/types/api'
import { isPendingStatus } from '@/utils/judge'
import { formatMemoryKb, formatTimeMs } from '@/utils/format'
import type { StudioStandard as Standard } from '@/types/studio'

const CodeEditor = defineAsyncComponent(() => import('@/components/CodeEditor.vue'))
const StudioDebugPanel = defineAsyncComponent(() => import('./StudioDebugPanel.vue'))

const props = defineProps<{
  problem: ProblemVO
  /** 比赛/作业上下文（从 query 传入，提交时归属） */
  contestId?: number
  /** 竞赛工作区模式：隐藏常规/宽屏/全屏布局切换与关闭按钮 */
  contestArena?: boolean
  /** 比赛已开启竞赛模式时豁免学生备赛状态限制，允许直接使用 IDE 提交 */
  bypassContestMode?: boolean
  /** 允许提交的语言列表（为空则不限制） */
  allowedLanguages?: string[]
  /** 是否禁止在编辑器中粘贴代码 */
  disablePaste?: boolean
}>()

const emit = defineEmits<{
  /** 收起 IDE 面板 */
  (e: 'close'): void
  /** 代码提交或判题完成时通知父级刷新题目状态 */
  (e: 'submitted', record: RecordDetailVO): void
  /** 竞赛禁止粘贴时触发，供父级上报监考日志 */
  (e: 'paste-blocked'): void
}>()

const settingsStore = useSettingsStore()
const userStore = useUserStore()

/** 是否处于备赛状态：备赛学生不能用在线 IDE 直接提交（但竞赛模式比赛豁免） */
const isContestMode = computed(
  () => !props.contestArena && !props.bypassContestMode && userStore.userInfo?.contestMode === true,
)

/** 是否编程题（客观题 / 答案题不适用代码草稿） */
const isProgrammingProblem = computed(
  () => props.problem && props.problem.type !== 'objective' && props.problem.type !== 'answer',
)

/** 是否可以自动保存服务端草稿（登录 + 编程题 + 有题目） */
const canAutoSave = computed(
  () => userStore.isLoggedIn && isProgrammingProblem.value && !!props.problem?.id,
)

// ---- 在线 IDE 可调设置（184）：字号 / 字体 / 主题，跨设备存账号 ----
const idePref = useIdePrefStore()
const prefFontSize = computed<number>({
  get: () => idePref.fontSize,
  set: (v) => idePref.setFontSize(Number(v)),
})
const prefFontFamily = computed<string>({
  get: () => idePref.fontFamily,
  set: (v) => idePref.setFontFamily(v),
})
const prefTheme = computed<IdeTheme>({
  get: () => idePref.theme,
  set: (v) => idePref.setTheme(v),
})

// ---- 布局档位（190）：常规 / 宽屏 / 全屏，跨设备存账号 ----
const prefLayout = computed<IdeLayout>({
  get: () => idePref.layout,
  set: (v) => idePref.setLayout(v),
})

/** 布局切换后，容器尺寸变化 → 派发 resize，让 CodeMirror 重测量重绘。 */
watch(
  () => idePref.layout,
  () => {
    void nextTick(() => {
      window.dispatchEvent(new Event('resize'))
    })
  },
)

/** 全屏档下按 Esc 退出全屏（回到进入全屏前的档）。 */
function onKeydown(e: KeyboardEvent) {
  if (props.contestArena) return
  if (e.key === 'Escape' && idePref.layout === 'fullscreen') {
    idePref.exitFullscreen()
  }
}

// ---- 代码模板（186）：切换语言查看/编辑各语言模板 ----
// 187：改为「编辑草稿 + 确认生效」——文本框只改本地草稿，点「确认」才写入并保存。
const tplLang = ref('cpp')
const tplDraft = ref<string>('')
const tplSaved = ref<string>('')

/** 从 store 读取当前语言的模板文本（用于初始化草稿 / 判断是否有未保存改动）。 */
function currentTpl(): string {
  return idePref.templateFor(tplLang.value)
}
/** 把草稿同步为已保存值。 */
function syncTplDraft() {
  tplSaved.value = currentTpl()
  tplDraft.value = tplSaved.value
}
// 切换语言 / 面板首次打开时，重置草稿
watch(tplLang, syncTplDraft)
watch(
  () => idePref.codeTemplates,
  () => { if (!tplDirty.value) syncTplDraft() },
  { deep: true },
)

const tplDirty = computed(() => tplDraft.value !== tplSaved.value)

function applyTpl() {
  idePref.setCodeTemplate(tplLang.value, tplDraft.value)
  tplSaved.value = tplDraft.value
  ElMessage.success('模板已保存')
}
function resetTpl() {
  idePref.resetCodeTemplate(tplLang.value)
  syncTplDraft()
}

/**
 * 模板文本框内按 Tab：插入缩进（不跳焦点）。
 * 默认插入 4 个空格（多数编程习惯）；按住 Shift → 不缩进（保持默认行为，走浏览器）本题统一插入空格。
 */
function onTplTab(e: Event) {
  const el = e.target as HTMLTextAreaElement | null
  if (!el || el.tagName !== 'TEXTAREA') return
  const indent = '    ' // 4 spaces
  const start = el.selectionStart ?? 0
  const end = el.selectionEnd ?? 0
  const val = el.value
  const next = val.slice(0, start) + indent + val.slice(end)
  tplDraft.value = next
  // 光标放到插入内容之后
  const pos = start + indent.length
  requestAnimationFrame(() => {
    el.selectionStart = el.selectionEnd = pos
  })
}

/** 按题目持久化 IDE 草稿（代码 + 语言 + 标准/-O2），关闭面板/切题/刷新都不丢 */
interface IdeDraft {
  code: string
  language: string
  cppStd?: string
  cppOptimize?: boolean
  updatedAt?: number
}
function draftKey(pid: string | undefined): string | null {
  if (!pid) return null
  const uid = userStore.userInfo?.id ?? 'guest'
  const cid = props.contestId ?? 0
  return `oj-ide-draft:${uid}:${cid}:${pid}`
}
function loadDraft(pid: string | undefined): IdeDraft | null {
  const k = draftKey(pid)
  if (!k) return null
  try {
    const raw = localStorage.getItem(k)
    return raw ? (JSON.parse(raw) as IdeDraft) : null
  } catch {
    return null
  }
}

const language = ref('cpp')
const code = ref('')
const cppStd = ref(settingsStore.cppDefaultStd)
const cppOptimize = ref(settingsStore.cppDefaultOptimize)

/** 持久化当前草稿（同步，失败静默）。 */
function saveDraft() {
  const k = draftKey(props.problem?.pid)
  if (!k) return
  try {
    const d: IdeDraft = {
      code: code.value,
      language: language.value,
      cppStd: cppStd.value,
      cppOptimize: cppOptimize.value,
      updatedAt: Date.now(),
    }
    localStorage.setItem(k, JSON.stringify(d))
  } catch {
    // 容量超限等 → 忽略
  }
}

/** 按题目恢复草稿；无草稿则回到设置默认。 */
function restoreDraft() {
  const d = loadDraft(props.problem?.pid)
  if (d) {
    code.value = d.code ?? ''
    language.value = d.language || 'cpp'
    cppStd.value = d.cppStd || settingsStore.cppDefaultStd
    cppOptimize.value = d.cppOptimize ?? settingsStore.cppDefaultOptimize
  } else {
    code.value = ''
    language.value = 'cpp'
    cppStd.value = settingsStore.cppDefaultStd
    cppOptimize.value = settingsStore.cppDefaultOptimize
  }
}

/** 编辑器为空时按语言填入模板（绝不覆盖已有代码/草稿）。 */
function applyTemplateIfEmpty(lang: string) {
  if (code.value.trim()) return
  const tpl = idePref.templateFor(lang)
  if (tpl) code.value = tpl
}

watch([code, language, cppStd, cppOptimize], saveDraft)

// ---- 服务端草稿（201）：防抖自动保存 + 切题/关面板/切后台/刷新时强制存 + 跨设备恢复 ----
let serverSaveTimer: number | undefined
let serverDraftSeq = 0

function clearServerSaveTimer() {
  if (serverSaveTimer !== undefined) {
    window.clearTimeout(serverSaveTimer)
    serverSaveTimer = undefined
  }
}

function scheduleServerAutoSave() {
  clearServerSaveTimer()
  if (!canAutoSave.value || !code.value.trim()) return
  serverSaveTimer = window.setTimeout(() => {
    serverSaveTimer = undefined
    forceSaveDraft()
  }, 12_000)
}

watch(code, scheduleServerAutoSave)

async function restoreServerDraft() {
  if (!canAutoSave.value || !props.problem?.id) return
  const targetPid = props.problem.id
  const targetLang = language.value
  const localSnap = loadDraft(props.problem.pid)
  const localUpdatedAt = localSnap?.updatedAt ?? 0
  const localCode = code.value
  const seq = ++serverDraftSeq
  try {
    const server = await getCodeDraft(targetPid, targetLang)
    if (seq !== serverDraftSeq || props.problem?.id !== targetPid || language.value !== targetLang) return
    if (!server?.code || !server.code.trim()) return
    const serverUpdatedAt = server.updatedAt ? new Date(server.updatedAt).getTime() : 0
    const userHasNotTyped = code.value === localCode
    if (!userHasNotTyped) return
    if (!localCode.trim() || (serverUpdatedAt > 0 && serverUpdatedAt > localUpdatedAt)) {
      code.value = server.code
    }
  } catch {
    // 静默：服务端草稿拉取失败不影响本地编辑
  }
}

// ---- 服务端草稿（201）：切题/关面板/切后台/刷新时强制存一次 ----
/** 强制保存服务端草稿（fire-and-forget） */
function forceSaveDraft() {
  forceSaveDraftFor(props.problem?.id, code.value, language.value)
}

/** 指定题/语言/代码强制保存（fire-and-forget）；用于切题时存「旧题」 */
function forceSaveDraftFor(pid: number | undefined | null, codeVal: string, lang: string) {
  if (!canAutoSave.value || !pid || !codeVal.trim()) return
  saveCodeDraft(pid, lang, codeVal).catch(() => {
    // 静默：草稿保存失败不影响使用
  })
}

/** 页面切到后台时强制保存 */
function onVisibilityChange() {
  if (document.visibilityState === 'hidden') {
    forceSaveDraft()
  }
}

watch(language, () => {
  applyTemplateIfEmpty(language.value)
})

const isCpp = computed(() => language.value === 'cpp')
const cppStdOptions = computed(() => settingsStore.cppAllowedStds)
const studioStandard = computed<Standard | null>(() => {
  const standard = cppStd.value
  return standard === 'c++14' || standard === 'c++17' || standard === 'c++20' ? standard : null
})
const canCheckStudio = computed(() => userStore.isLoggedIn
  && isProgrammingProblem.value && !props.problem.blind)
const studioAvailable = ref(false)
const studioOpen = ref(false)
const studioBreakpoints = ref<number[]>([])
const studioLine = ref<number | null>(null)

watch([canCheckStudio, () => props.problem.pid, () => props.contestId, () => userStore.token], async ([allowed, pid, contestId, token], _, cleanup) => {
  studioAvailable.value = false
  studioOpen.value = false
  if (!allowed || !pid) return
  const controller = new AbortController()
  cleanup(() => controller.abort())
  const qs = contestId != null ? '?contestId=' + encodeURIComponent(String(contestId)) : ''
  try {
    const response = await fetch('/api/studio/' + encodeURIComponent(pid) + '/availability' + qs, {
      headers: { Authorization: 'Bearer ' + token }, signal: controller.signal, cache: 'no-store',
    })
    if (!response.ok) return
    const result = await response.json()
    if (!controller.signal.aborted) studioAvailable.value = result.enabled === true
  } catch {
    // The IDE remains available while Studio is offline.
  }
}, { immediate: true })

watch([isCpp, studioStandard], ([isCppNow, standard]) => {
  if (!isCppNow || !standard) studioOpen.value = false
})
type DrawerTab = 'input' | 'result' | 'debug'
const DRAWER_HEIGHT_KEY = 'ojtime.ide.drawerHeight'
function loadDrawerHeight(): number {
  try {
    const raw = Number(localStorage.getItem(DRAWER_HEIGHT_KEY))
    if (Number.isFinite(raw) && raw >= 140 && raw <= 520) return raw
  } catch { /* ignore */ }
  return 240
}
const drawerOpen = ref(false)
const drawerTab = ref<DrawerTab>('input')
const drawerHeight = ref<number>(loadDrawerHeight())
const draggingDrawer = ref(false)
const idePanelRef = ref<HTMLElement | null>(null)
let onDrawerMove: ((ev: PointerEvent) => void) | null = null
let onDrawerUp: (() => void) | null = null

function openDrawer(tab: DrawerTab) {
  drawerTab.value = tab
  drawerOpen.value = true
}

function toggleDrawer() {
  drawerOpen.value = !drawerOpen.value
}

function openStudioDrawer() {
  if (!studioOpen.value) {
    studioOpen.value = true
  } else {
    openDrawer('debug')
  }
}

function stopDrawerDrag() {
  if (onDrawerMove) window.removeEventListener('pointermove', onDrawerMove)
  if (onDrawerUp) window.removeEventListener('pointerup', onDrawerUp)
  onDrawerMove = null
  onDrawerUp = null
  draggingDrawer.value = false
}

function startDrawerDrag(e: PointerEvent) {
  const panel = idePanelRef.value
  if (!panel) return
  e.preventDefault()
  stopDrawerDrag()
  draggingDrawer.value = true
  const startY = e.clientY
  const startH = drawerHeight.value
  const maxH = Math.max(240, Math.floor(panel.getBoundingClientRect().height * 0.65))
  onDrawerMove = (ev: PointerEvent) => {
    const next = startH + (startY - ev.clientY)
    drawerHeight.value = Math.round(Math.min(maxH, Math.max(140, next)))
  }
  onDrawerUp = () => {
    stopDrawerDrag()
    try { localStorage.setItem(DRAWER_HEIGHT_KEY, String(drawerHeight.value)) } catch { /* ignore */ }
  }
  window.addEventListener('pointermove', onDrawerMove)
  window.addEventListener('pointerup', onDrawerUp)
}

watch(studioOpen, (open) => {
  if (open) {
    if (drawerHeight.value < 260) drawerHeight.value = 260
    openDrawer('debug')
  } else {
    studioBreakpoints.value = []
    studioLine.value = null
    if (drawerTab.value === 'debug') {
      drawerTab.value = lastAction.value ? 'result' : 'input'
    }
  }
})

const languageOptions = [
  { value: 'cpp', label: 'C++ (cpp)' },
  { value: 'python', label: 'Python (python)' },
  { value: 'java', label: 'Java (java)' },
]

const filteredLanguageOptions = computed(() => {
  const allowed = props.allowedLanguages
  if (!allowed || allowed.length === 0) return languageOptions
  const set = new Set(allowed.map((s) => s.trim().toLowerCase()))
  const matched = languageOptions.filter((opt) => set.has(opt.value))
  return matched.length ? matched : languageOptions
})

watch(
  filteredLanguageOptions,
  (opts) => {
    if (!opts.some((o) => o.value === language.value)) {
      language.value = opts[0].value
    }
  },
  { immediate: true },
)

function onEditorPaste(e: ClipboardEvent) {
  if (!props.disablePaste) return
  e.preventDefault()
  ElMessage.warning('本场比赛已禁止粘贴代码，该操作已记入监考日志')
  emit('paste-blocked')
}

// ---- 结果区：区分「自测」与「提交」两种来源 ----
const lastAction = ref<'run' | 'submit' | null>(null)

// ---- 自测 ----
const runInput = ref('')
const running = ref(false)
const runResult = ref<RunCodeResult | null>(null)
const runError = ref('')

// ---- 提交 ----
const submitting = ref(false)
const submitRecord = ref<RecordDetailVO | null>(null)
const showCelebrate = ref(false)
/** 本次会话已庆祝过的记录 id，避免轮询重复弹窗 */
const celebratedIds = new Set<number>()
let pollTimer: number | undefined

const submitPending = computed(
  () => !!submitRecord.value && isPendingStatus(submitRecord.value.status),
)

/** 自测状态色调（后端 RunStatus：OK / CE / RE / TLE / MLE / SE） */
function runTone(status: string | null | undefined): 'success' | 'danger' | 'warning' | 'info' {
  switch ((status ?? '').toUpperCase()) {
    case 'OK':
      return 'success'
    case 'CE':
    case 'RE':
      return 'danger'
    case 'TLE':
    case 'MLE':
      return 'warning'
    default:
      return 'info'
  }
}

/** 自测状态中文说明（后端只给定机读状态，这里补一层可读文案） */
function runStatusText(status: string | null | undefined): string {
  switch ((status ?? '').toUpperCase()) {
    case 'OK':
      return '运行结束'
    case 'CE':
      return '编译失败'
    case 'RE':
      return '运行时错误'
    case 'TLE':
      return '超时'
    case 'MLE':
      return '内存超限'
    case 'SE':
      return '系统错误'
    default:
      return status || '—'
  }
}

/** 是否并发受限错误（后端自测每用户并发 1 / box 槽位池满时返回 HTTP 429） */
function isConcurrencyError(e: unknown): boolean {
  const resp = (e as { response?: { status?: number; data?: { message?: string } } })?.response
  if (resp?.status === 429) return true
  const msg = resp?.data?.message ?? (e instanceof Error ? e.message : '')
  return /并发|繁忙|在运行|稍后|再试|busy|concurren|rate\s*limit|too\s*many/i.test(msg)
}

/** 自测/运行：编译并运行当前代码 */
async function doRun() {
  if (running.value) return
  if (!code.value.trim()) {
    ElMessage.warning('请先输入代码')
    return
  }
  running.value = true
  runError.value = ''
  lastAction.value = 'run'
  openDrawer('result')
  try {
    runResult.value = await runCode(props.problem.pid, {
      language: language.value,
      code: code.value,
      input: runInput.value,
      ...(props.contestId != null ? { contestId: props.contestId } : {}),
      ...(language.value === 'cpp'
        ? { cppStd: cppStd.value, optimize: cppOptimize.value }
        : {}),
    })
  } catch (e) {
    runResult.value = null
    runError.value = isConcurrencyError(e)
      ? '当前自测请求过于频繁（后端限制并发为 1），请稍候再试。'
      : '自测失败，请稍后重试。'
  } finally {
    running.value = false
  }
}

/** 供父组件调用：用题面样例输入执行自测（会自动填入输入框并聚焦结果） */
function runSample(input: string) {
  runInput.value = input
  void doRun()
}

/** 提交代码（结果内联展示，不跳转） */
async function doSubmit() {
  if (submitting.value || props.problem.hasData === false) return
  if (isContestMode.value) {
    ElMessage.warning('备赛模式下请回题目页使用「文件夹上传」提交')
    return
  }
  if (!code.value.trim()) {
    ElMessage.warning('请先输入代码')
    return
  }
  submitting.value = true
  lastAction.value = 'submit'
  openDrawer('result')
  try {
    const rec = await submitCode({
      problemId: props.problem.id,
      contestId: props.contestId,
      language: language.value,
      code: code.value,
      ...(language.value === 'cpp'
        ? { std: cppStd.value, optimize: cppOptimize.value }
        : {}),
    })
    submitRecord.value = rec
    emit('submitted', rec)
    if (rec.aiCanceled) ElMessage.warning('命中 AI 违规规则，本次提交已取消评测')
    else ElMessage.success('提交成功，正在判题…')
    scheduleIfPending()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    submitting.value = false
  }
}

/** 判题中则轮询至终态 */
function scheduleIfPending() {
  stopPolling()
  if (submitRecord.value && isPendingStatus(submitRecord.value.status)) {
    pollTimer = window.setInterval(async () => {
      const id = submitRecord.value?.id
      if (id === undefined) return
      try {
        const prev = submitRecord.value?.status
        submitRecord.value = await getRecord(id)
        if (!isPendingStatus(submitRecord.value.status)) {
          stopPolling()
          emit('submitted', submitRecord.value)
          if (prev !== 'AC') maybeCelebrate()
        }
      } catch {
        stopPolling()
      }
    }, 2000)
  }
}

function stopPolling() {
  if (pollTimer !== undefined) {
    window.clearInterval(pollTimer)
    pollTimer = undefined
  }
}

/** 判定为 AC 时弹庆祝窗（同一记录只弹一次） */
function maybeCelebrate() {
  const r = submitRecord.value
  if (!r || r.status !== 'AC') return
  if (celebratedIds.has(r.id)) return
  celebratedIds.add(r.id)
  showCelebrate.value = true
}

/** 复制自测输出 */
async function copyText(text: string) {
  if (!text) return
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
    } else {
      const ta = document.createElement('textarea')
      ta.value = text
      ta.style.position = 'fixed'
      ta.style.opacity = '0'
      document.body.appendChild(ta)
      ta.select()
      document.execCommand('copy')
      document.body.removeChild(ta)
    }
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择内容复制')
  }
}

/** 切换题目时重置面板状态 */
function reset() {
  code.value = ''
  runInput.value = ''
  runResult.value = null
  runError.value = ''
  submitRecord.value = null
  lastAction.value = null
  showCelebrate.value = false
  stopPolling()
}

watch(
  () => props.problem.id,
  (newId, oldId) => {
    // 切题前先把「上一题」强制存一下（用旧题 id + 当前代码，此时 code 还是旧题的）
    if (oldId && oldId !== newId) {
      forceSaveDraftFor(oldId, code.value, language.value)
    }
    clearServerSaveTimer()
    reset()
    restoreDraft()
    applyTemplateIfEmpty(language.value)
    void restoreServerDraft()
  },
)

onMounted(async () => {
  restoreDraft()
  await idePref.ensureLoaded()
  applyTemplateIfEmpty(language.value)
  void restoreServerDraft()
  window.addEventListener('keydown', onKeydown)
  document.addEventListener('visibilitychange', onVisibilityChange)
  window.addEventListener('beforeunload', forceSaveDraft)
})

onBeforeUnmount(() => {
  clearServerSaveTimer()
  stopDrawerDrag()
  stopPolling()
  window.removeEventListener('keydown', onKeydown)
  document.removeEventListener('visibilitychange', onVisibilityChange)
  window.removeEventListener('beforeunload', forceSaveDraft)
  // 组件卸载前强制存一次（fire-and-forget）
  forceSaveDraft()
})

defineExpose({ runSample })
</script>

<template>
  <div ref="idePanelRef" class="ide-panel" :class="{ 'is-drawer-dragging': draggingDrawer }">
    <!-- ===== 头部 ===== -->
    <div class="ide-head">
      <el-icon class="ide-head-icon"><Monitor /></el-icon>
      <span class="ide-title">{{ contestArena ? '竞赛 IDE' : '在线 IDE' }}</span>
      <span v-if="problem.pid" class="ide-pid oj-num">#{{ problem.pid }}</span>
      <span class="ide-spacer" />
      <el-radio-group
        v-if="!contestArena"
        v-model="prefLayout"
        size="small"
        class="ide-layout-head"
      >
        <el-radio-button value="normal" title="常规布局">
          <el-icon><Grid /></el-icon>
        </el-radio-button>
        <el-radio-button value="wide" title="宽屏布局">
          <el-icon><Monitor /></el-icon>
        </el-radio-button>
        <el-radio-button value="fullscreen" title="全屏（Esc 退出）">
          <el-icon><FullScreen /></el-icon>
        </el-radio-button>
      </el-radio-group>
      <button v-if="!contestArena" class="ide-close" title="收起 IDE" @click="emit('close')">
        <el-icon><Close /></el-icon>
      </button>
    </div>

    <!-- ===== 工具栏 ===== -->
    <div class="ide-toolbar">
      <el-select v-model="language" size="small" class="ide-lang">
        <el-option
          v-for="opt in filteredLanguageOptions"
          :key="opt.value"
          :label="opt.label"
          :value="opt.value"
        />
      </el-select>
      <template v-if="isCpp">
        <el-select v-model="cppStd" size="small" class="ide-std" title="C++ 编译标准">
          <el-option v-for="s in cppStdOptions" :key="s" :label="s" :value="s" />
        </el-select>
        <el-checkbox v-model="cppOptimize" size="small" class="ide-o2">-O2</el-checkbox>
      </template>
      <span class="ide-spacer" />
      <el-button
        v-if="studioAvailable && isCpp && studioStandard"
        size="small"
        :aria-expanded="studioOpen"
        @click="studioOpen = !studioOpen"
      >
        {{ studioOpen ? '收起 Studio' : 'Studio 调试' }}
      </el-button>
      <el-button
        size="small"
        :icon="VideoPlay"
        :loading="running"
        :disabled="running"
        @click="doRun"
      >
        自测
      </el-button>
      <el-button
        size="small"
        type="primary"
        :loading="submitting"
        :disabled="submitting || running || isContestMode || problem.hasData === false"
        @click="doSubmit"
      >
        提交
      </el-button>
      <span v-if="isContestMode" class="ide-contest-tip">
        备赛模式：请回题目页按「文件夹上传」方式提交
      </span>
      <el-popover placement="bottom-end" :width="360" trigger="click" @show="syncTplDraft">
        <template #reference>
          <button class="ide-settings" type="button" title="编辑器设置（字号 / 字体 / 主题 / 代码模板）">
            <el-icon><Setting /></el-icon>
          </button>
        </template>
        <div class="ide-pref">
          <div class="ide-pref-title">编辑器设置</div>
          <div class="ide-pref-row">
            <span class="ide-pref-label">默认展开</span>
            <el-switch
              :model-value="idePref.defaultOpen"
              size="small"
              active-text="开"
              inactive-text="关"
              @change="(v: any) => idePref.setDefaultOpen(!!v)"
            />
          </div>
          <div class="ide-pref-row">
            <span class="ide-pref-label">字号</span>
            <el-input-number
              v-model="prefFontSize"
              :min="FONT_SIZE_MIN"
              :max="FONT_SIZE_MAX"
              :step="FONT_SIZE_STEP"
              size="small"
              controls-position="right"
              class="ide-pref-input"
            >
              <template #suffix><span class="ide-pref-unit">px</span></template>
            </el-input-number>
          </div>
          <div class="ide-pref-row">
            <span class="ide-pref-label">字体</span>
            <el-select v-model="prefFontFamily" size="small" class="ide-pref-input">
              <el-option
                v-for="opt in FONT_FAMILY_OPTIONS"
                :key="opt.value"
                :label="opt.label"
                :value="opt.value"
              />
            </el-select>
          </div>
          <div class="ide-pref-row">
            <span class="ide-pref-label">主题</span>
            <el-select v-model="prefTheme" size="small" class="ide-pref-input">
              <el-option
                v-for="opt in IDE_THEME_OPTIONS"
                :key="opt.value"
                :label="opt.label"
                :value="opt.value"
              />
            </el-select>
          </div>

          <div class="ide-pref-subtitle">代码模板</div>
          <div class="ide-pref-row">
            <span class="ide-pref-label">语言</span>
            <el-select v-model="tplLang" size="small" class="ide-pref-input">
              <el-option
                v-for="l in TEMPLATE_LANGUAGES"
                :key="l.value"
                :label="l.label"
                :value="l.value"
              />
            </el-select>
          </div>
          <el-input
            v-model="tplDraft"
            type="textarea"
            :rows="6"
            resize="none"
            spellcheck="false"
            class="ide-pref-tpl"
            placeholder="此语言的初始代码模板…"
            @keydown.tab.prevent="onTplTab"
          />
          <div class="ide-pref-row ide-pref-tpl-actions">
            <el-button size="small" text @click="resetTpl">恢复默认</el-button>
            <span class="ide-pref-hint">编辑器为空时自动填入</span>
            <el-button
              size="small"
              type="primary"
              :disabled="!tplDirty"
              style="margin-left:auto"
              @click="applyTpl"
            >
              确认
            </el-button>
          </div>

          <div class="ide-pref-tip">设置与模板随账号保存，换设备登录依然生效</div>
        </div>
      </el-popover>
    </div>

    <!-- ===== 编辑器 ===== -->
    <div class="ide-editor" @paste.capture="onEditorPaste">
      <CodeEditor
        v-model="code"
        :language="language"
        placeholder="在此粘贴你的代码…"
        aria-label="代码编辑器"
        :font-size="idePref.fontSize"
        :font-family="idePref.fontFamilyCss"
        :theme-override="idePref.theme"
        :debug-gutter="studioOpen"
        :debug-line="studioLine"
        @breakpoints="studioBreakpoints = $event"
      />
    </div>

    <!-- ===== 统一可折叠/拖拽底部控制台抽屉 ===== -->
    <div class="ide-drawer">
      <div
        v-if="drawerOpen"
        class="ide-vsplit"
        role="separator"
        aria-orientation="horizontal"
        title="拖动调整控制台高度"
        @pointerdown="startDrawerDrag"
      />
      <div class="ide-drawer-bar">
        <div class="ide-drawer-tabs">
          <button
            type="button"
            class="ide-dtab"
            :class="{ 'is-active': drawerOpen && drawerTab === 'input' }"
            @click="openDrawer('input')"
          >
            自测输入<span v-if="runInput.trim()" class="ide-dtab-dot" />
          </button>
          <button
            type="button"
            class="ide-dtab"
            :class="{ 'is-active': drawerOpen && drawerTab === 'result' }"
            @click="openDrawer('result')"
          >
            运行结果
            <span v-if="lastAction === 'run' && runResult?.status" class="ide-dtab-badge">{{ runResult.status }}</span>
            <span v-else-if="lastAction === 'submit' && submitRecord?.status" class="ide-dtab-badge">{{ submitRecord.status }}</span>
          </button>
          <button
            v-if="(studioAvailable && isCpp && studioStandard) || studioOpen"
            type="button"
            class="ide-dtab"
            :class="{ 'is-active': drawerOpen && drawerTab === 'debug' }"
            @click="openStudioDrawer"
          >
            GDB 调试<span v-if="studioOpen" class="ide-dtab-dot" />
          </button>
        </div>
        <button type="button" class="ide-drawer-toggle" :title="drawerOpen ? '收起控制台' : '展开控制台'" @click="toggleDrawer">
          <span>{{ drawerOpen ? '收起' : '展开' }}</span>
          <el-icon><ArrowDown v-if="drawerOpen" /><ArrowUp v-else /></el-icon>
        </button>
      </div>

      <div v-show="drawerOpen" class="ide-drawer-body" :style="{ height: drawerHeight + 'px' }">
        <!-- 自测输入 -->
        <div v-show="drawerTab === 'input'" class="ide-run">
          <div class="ide-run-head">
            <span class="ide-run-label">标准输入 (stdin)</span>
            <el-button v-if="runInput" size="small" text @click="runInput = ''">清空</el-button>
          </div>
          <el-input
            v-model="runInput"
            type="textarea"
            :rows="5"
            resize="none"
            spellcheck="false"
            placeholder="在此输入自定义测试数据，点击「自测」运行…"
            class="ide-run-input"
          />
        </div>

        <!-- 运行结果（自测 / 提交 共用） -->
        <div v-show="drawerTab === 'result'" class="ide-result">
          <p v-if="!lastAction" class="ide-empty">点击上方「自测」或「提交」查看运行结果</p>
          <template v-else-if="lastAction === 'run'">
            <div class="ide-result-head">
              <span class="ide-result-title">自测结果</span>
              <template v-if="runResult">
                <el-tag :type="runTone(runResult.status)" size="small" effect="plain">
                  {{ runResult.status || '—' }}
                </el-tag>
                <span class="ide-meta">{{ runStatusText(runResult.status) }}</span>
                <span class="ide-meta">用时 {{ formatTimeMs(runResult.timeMs) }}</span>
                <span class="ide-meta">内存 {{ formatMemoryKb(runResult.memoryKb) }}</span>
              </template>
            </div>

            <el-alert
              v-if="runError"
              :title="runError"
              type="warning"
              :closable="false"
              show-icon
            />
            <template v-else-if="runResult">
              <div v-if="runResult.compileMessage" class="ide-out is-err ide-compile-msg">
                <div class="ide-out-head"><span>编译信息</span></div>
                <pre class="ide-out-body">{{ runResult.compileMessage }}</pre>
              </div>
              <div class="ide-out">
                <div class="ide-out-head">
                  <span>标准输出 (stdout)</span>
                  <span v-if="runResult.truncated" class="ide-trunc">超出 64KB，已截断</span>
                  <el-button
                    v-if="runResult.stdout"
                    size="small"
                    text
                    :icon="DocumentCopy"
                    @click="copyText(runResult.stdout)"
                  >
                    复制
                  </el-button>
                </div>
                <pre class="ide-out-body">{{ runResult.stdout || '（无输出）' }}</pre>
              </div>
              <div v-if="runResult.stderr" class="ide-out is-err">
                <div class="ide-out-head"><span>标准错误 (stderr)</span></div>
                <pre class="ide-out-body">{{ runResult.stderr }}</pre>
              </div>
            </template>
          </template>

          <template v-else>
            <div v-if="submitRecord" class="ide-submit">
              <div class="ide-result-head">
                <span class="ide-result-title">提交结果</span>
                <StatusTag :status="submitRecord.status" />
                <span class="ide-meta">得分 {{ submitRecord.score }}</span>
                <span class="ide-meta">用时 {{ formatTimeMs(submitRecord.timeMs) }}</span>
                <span class="ide-meta">内存 {{ formatMemoryKb(submitRecord.memoryKb) }}</span>
                <span class="ide-spacer" />
                <router-link class="ide-detail" :to="`/records/${submitRecord.id}`">
                  详情 →
                </router-link>
              </div>
              <div v-if="submitPending" class="ide-pending">判题中，请稍候…</div>
              <div v-if="submitRecord.compilerMsg" class="ide-out is-err ide-compile-msg">
                <div class="ide-out-head"><span>编译错误</span></div>
                <pre class="ide-out-body">{{ submitRecord.compilerMsg }}</pre>
              </div>
            </div>
          </template>
        </div>

        <!-- Studio GDB 调试（保持挂载避免切标签断会话） -->
        <StudioDebugPanel
          v-if="studioOpen && studioStandard"
          v-show="drawerTab === 'debug'"
          :key="problem.pid + ':' + (contestId ?? '') + ':' + userStore.userInfo?.id"
          :pid="problem.pid"
          :contest-id="contestId"
          :login-token="userStore.token"
          :source="code"
          :standard="studioStandard"
          :stdin="runInput"
          :breakpoints="studioBreakpoints"
          @highlight="studioLine = $event"
        />
      </div>
    </div>

    <!-- AC 庆祝（复用现有组件） -->
    <AcCelebrate
      v-if="showCelebrate"
      :pid="problem.pid"
      :duration="3000"
      @close="showCelebrate = false"
    />
  </div>
</template>

<style scoped>
.ide-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  overflow: hidden;
}

/* ===== 头部 ===== */
.ide-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  border-bottom: 1px solid var(--oj-border);
  background: var(--el-fill-color-light);
}

.ide-head-icon {
  color: var(--oj-accent);
}

.ide-title {
  font-weight: 600;
  font-size: 14px;
}

.ide-pid {
  color: var(--oj-text-muted);
  font-size: 12px;
}

.ide-spacer {
  flex: 1;
}

.ide-close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background: var(--oj-card-bg);
  color: var(--oj-text-muted);
  cursor: pointer;
  transition: all 0.15s ease;
}

.ide-close:hover {
  color: var(--oj-danger);
  border-color: var(--oj-danger);
}

/* 标题栏布局切换（纯图标，紧凑、居中） */
.ide-layout-head {
  margin-right: 8px;
  height: 26px;
  display: inline-flex;
}
.ide-layout-head :deep(.el-radio-button__inner) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 26px;
  padding: 0;
  font-size: 15px;
  color: var(--oj-text-muted);
  background: var(--oj-card-bg);
  border-color: var(--oj-border);
  transition: background 0.18s ease, color 0.18s ease, border-color 0.18s ease;
}
.ide-layout-head :deep(.el-radio-button__inner .el-icon) {
  margin: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.ide-layout-head :deep(.el-radio-button__inner:hover) {
  color: var(--oj-primary);
}
.ide-layout-head :deep(.el-radio-button.is-active .el-radio-button__inner) {
  background: var(--oj-primary);
  color: #fff;
  border-color: var(--oj-primary);
}

/* ===== 工具栏 ===== */
.ide-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  border-bottom: 1px solid var(--oj-border);
  flex-wrap: wrap;
}

.ide-lang {
  width: 132px;
}

.ide-std {
  width: 104px;
}

.ide-o2 {
  margin-right: 0;
}

/* ===== 设置（齿轮）按钮 ===== */
.ide-contest-tip {
  margin-left: 8px;
  font-size: 12px;
  color: #1f6feb;
}

.ide-settings {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background: var(--oj-card-bg);
  color: var(--oj-text-muted);
  cursor: pointer;
  transition: all 0.15s ease;
}

.ide-settings:hover {
  color: var(--oj-accent);
  border-color: var(--oj-accent);
}

/* ===== 编辑器 ===== */
.ide-editor {
  /* flex-basis 用 0 而非 auto：避免以内容高度为基准被长代码顶大（长代码在编辑器内部滚动） */
  flex: 1 1 0;
  min-height: 0;
  display: flex;
  overflow: hidden;
  padding: 10px 12px;
}

.ide-editor > :deep(.oj-code-editor) {
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
}

/* ===== 统一可折叠/拖拽底部控制台抽屉 ===== */
.ide-panel.is-drawer-dragging {
  user-select: none;
  cursor: row-resize;
}

.ide-drawer {
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  border-top: 1px solid var(--oj-border);
  background: var(--oj-card-bg);
}

.ide-vsplit {
  height: 6px;
  cursor: row-resize;
  display: flex;
  align-items: center;
  justify-content: center;
  touch-action: none;
}

.ide-vsplit::after {
  content: '';
  width: 44px;
  height: 2px;
  border-radius: 1px;
  background: var(--oj-border);
  transition: background 0.15s ease, width 0.15s ease;
}

.ide-vsplit:hover::after,
.ide-panel.is-drawer-dragging .ide-vsplit::after {
  width: 80px;
  background: var(--oj-accent);
}

.ide-drawer-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  height: 34px;
  padding: 0 10px;
  border-bottom: 1px solid var(--oj-border);
  background: var(--el-fill-color-light);
}

.ide-drawer-tabs {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
  overflow-x: auto;
}

.ide-dtab {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 26px;
  padding: 0 10px;
  border: 1px solid transparent;
  border-radius: 3px;
  background: transparent;
  color: var(--oj-text-secondary);
  font-size: 12px;
  cursor: pointer;
  white-space: nowrap;
  transition: color 0.15s ease, background 0.15s ease, border-color 0.15s ease;
}

.ide-dtab:hover {
  color: var(--oj-text);
  background: var(--oj-card-bg);
}

.ide-dtab.is-active {
  color: var(--oj-accent);
  font-weight: 600;
  border-color: var(--oj-border);
  background: var(--oj-card-bg);
}

.ide-dtab-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--oj-accent);
}

.ide-dtab-badge {
  font-size: 11px;
  font-family: var(--oj-font-mono);
  color: var(--oj-text-muted);
}

.ide-drawer-toggle {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  height: 24px;
  padding: 0 8px;
  border: 1px solid transparent;
  border-radius: 3px;
  background: transparent;
  color: var(--oj-text-muted);
  font-size: 12px;
  cursor: pointer;
  white-space: nowrap;
}

.ide-drawer-toggle:hover {
  color: var(--oj-text);
  border-color: var(--oj-border);
}

.ide-drawer-body {
  overflow-y: auto;
  min-height: 0;
  background: var(--oj-card-bg);
}

.ide-empty {
  margin: 0;
  padding: 20px 12px;
  text-align: center;
  font-size: 12px;
  color: var(--oj-text-muted);
}

/* ===== 自测输入 ===== */
.ide-run {
  padding: 10px 12px;
}

.ide-run-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
}

.ide-run-label {
  font-size: 12px;
  color: var(--oj-text-secondary);
}

.ide-run-input :deep(textarea) {
  font-family: var(--oj-font-mono);
  font-size: 13px;
  line-height: 1.5;
}

/* ===== 结果区 ===== */
.ide-result {
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

/* 子块不允许被压缩：否则输出内容多时外层滚动条失效，stderr 会被顶到可视区外且滚不到 */
.ide-result > * {
  flex: 0 0 auto;
  min-height: 0;
}

.ide-result-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.ide-result-title {
  font-weight: 600;
  font-size: 13px;
}

.ide-meta {
  font-size: 12px;
  color: var(--oj-text-secondary);
}

.ide-detail {
  font-size: 12px;
  color: var(--oj-accent);
  text-decoration: none;
  white-space: nowrap;
}

.ide-pending {
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.ide-out {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background: var(--oj-card-bg);
  overflow: hidden;
}

.ide-out.is-err {
  border-color: var(--oj-danger);
}

.ide-out-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 8px;
  font-size: 12px;
  color: var(--oj-text-secondary);
  background: var(--el-fill-color-light);
  border-bottom: 1px solid var(--oj-border);
}

.ide-out-body {
  margin: 0;
  padding: 8px;
  font-family: var(--oj-font-mono);
  font-size: 12.5px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 20vh;
  overflow: auto;
}

.ide-out.is-err .ide-out-body {
  color: var(--oj-danger);
}

.ide-trunc {
  margin-left: 8px;
  color: var(--oj-warning);
}

/* 多行文本的 alert（编译信息）保留换行 */
.ide-alert-pre :deep(.el-alert__description) {
  white-space: pre-wrap;
  font-family: var(--oj-font-mono);
  font-size: 12.5px;
}

/* 编译信息/错误：可滚动代码块（长内容不再被截断遮挡），红色调区分错误 */
.ide-compile-msg .ide-out-head {
  color: var(--el-color-danger);
  font-weight: 600;
}
.ide-compile-msg .ide-out-body {
  max-height: 260px;
  overflow: auto;
  white-space: pre;
  color: var(--el-color-danger);
}
</style>

<!-- 设置弹层内容：el-popover 默认 teleport 到 body，故用非 scoped 样式（.ide-pref 前缀防冲突） -->
<style>
.ide-pref {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ide-pref-title {
  font-weight: 600;
  font-size: 13px;
  color: var(--oj-text);
}

.ide-pref-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ide-pref-label {
  flex: 0 0 40px;
  font-size: 13px;
  color: var(--oj-text-secondary);
}

/* 三行控件（数字输入 / 两个下拉）统一占满控件列，左对齐且右缘一致 */
.ide-pref-input {
  flex: 1;
  min-width: 0;
  width: 100%;
}

/* “px” 作为数字输入框的**内嵌后缀**（从 #suffix 插槽渲染），不再游离在框外 */
.ide-pref-unit {
  font-size: 12px;
  line-height: 1;
  white-space: nowrap;
  color: var(--oj-text-muted);
}

/* 数值紧靠右侧单位“px”（取消默认的居中，避免数字与单位间出现大片空白） */
.ide-pref .el-input-number .el-input__inner {
  text-align: right;
}

/* 步进按钮收敛：去掉厚重底色块与分割线，做成与输入框同底的轻量控件，悬停才显色 */
.ide-pref .el-input-number .el-input-number__increase,
.ide-pref .el-input-number .el-input-number__decrease {
  background: transparent;
  border: none;
  color: var(--oj-text-muted);
  transition: color 0.15s ease, background-color 0.15s ease;
}

.ide-pref .el-input-number .el-input-number__increase:hover,
.ide-pref .el-input-number .el-input-number__decrease:hover {
  background: var(--el-fill-color-light);
  color: var(--oj-accent);
}

.ide-pref-tip {
  font-size: 12px;
  color: var(--oj-text-muted);
  border-top: 1px solid var(--oj-border);
  padding-top: 8px;
}

/* 代码模板区（186） */
.ide-pref-subtitle {
  font-weight: 600;
  font-size: 13px;
  color: var(--oj-text);
  border-top: 1px solid var(--oj-border);
  padding-top: 10px;
}

.ide-pref-tpl .el-textarea__inner {
  font-family: var(--oj-font-mono);
  font-size: 12.5px;
  line-height: 1.5;
}

.ide-pref-tpl-actions {
  justify-content: space-between;
}

.ide-pref-hint {
  font-size: 12px;
  color: var(--oj-text-muted);
}
</style>
