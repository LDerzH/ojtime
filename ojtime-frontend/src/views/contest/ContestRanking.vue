<script setup lang="ts">
import CompactRankingRows from '@/components/ranking/CompactRankingRows.vue'
import { useCompactLayout } from '@/composables/useCompactLayout'
import UserName from '@/components/UserName.vue'
import ContestSubmissionsDialog from '@/components/contest/ContestSubmissionsDialog.vue'
import { ElMessage } from 'element-plus'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { isAxiosError } from 'axios'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Download, Refresh, Timer, Loading, Setting } from '@element-plus/icons-vue'
import { listEnabledCampuses } from '@/api/campus'
import { getContestRanking, getContestAiAnalysisList, generateContestAiAnalysis, getContestAiAnalysisTask, getContestAiAnalysisDetail } from '@/api/contest'
import type { RankingCellVO, RankingRowVO, RankingVO, ContestAiAnalysisListItemVO, ContestAiAnalysisDetailVO, ContestAiAnalysisTaskVO } from '@/types/api'
import { rankDisplayName, formatDateTime, contestRuleLabel } from '@/utils/format'
import RLink from '@/components/RLink.vue'
import { useGoBack } from '@/composables/useGoBack'
import { useSettingsStore } from '@/stores/settings'
import { activeContestNavKind } from '@/composables/useContestNavKind'

const route = useRoute()
const compact = useCompactLayout()
const router = useRouter()
const { goBack } = useGoBack(route.meta.kind === 'homework' ? `/homework/${route.params.id}` : `/contests/${route.params.id}`)
const settingsStore = useSettingsStore()

/** 榜单 AI 分析功能是否开启 */
const aiAnalysisEnabled = computed(() => settingsStore.settings['ai.contestAnalysisEnabled'] !== 'false')

const loading = ref(false)
const ranking = ref<RankingVO | null>(null)

/** 榜单视图：total（总榜，所有题一列排开）/ problem（单题榜，选一道题看该题排名） */
const viewMode = ref<'total' | 'problem'>('total')
/** 单题榜当前选中的题目（内部 problemId） */
const selectedProblemId = ref<number | null>(null)

const isAcm = () => ranking.value?.kind !== 'homework' && ranking.value?.rule === 'ACM'
/** 是否作业（作业榜单不展示赛制/罚时/封榜） */
const isHomework = computed(() => ranking.value?.kind === 'homework')

watch(() => ranking.value?.kind, (kind) => {
  if (!kind) return
  const normalized = kind === 'homework' ? 'homework' : 'contest'
  activeContestNavKind.value = normalized
  if (normalized === 'homework' && route.name === 'contest-ranking') {
    void router.replace({ name: 'homework-ranking', params: { id: route.params.id }, query: route.query, hash: route.hash })
  } else if (normalized === 'contest' && route.name === 'homework-ranking') {
    void router.replace({ name: 'contest-ranking', params: { id: route.params.id }, query: route.query, hash: route.hash })
  }
}, { immediate: true })

onBeforeUnmount(() => {
  activeContestNavKind.value = null
})

const showTeachers = ref(false)
// 校区（多校区改造 R5）：不选 = 总榜；选了 = 校区榜（后端按 users.campus_id 过滤）
const campuses = ref<{ id: number; name: string }[]>([])
const campusFilter = ref<number | ''>('')

const clazzFilter = ref<number | ''>('')
const groupFilter = ref<number | '' | 'ungrouped'>('')
const clazzOptions = computed(() => {
  if (ranking.value?.clazzOptions) return ranking.value.clazzOptions
  const classes = new Map<number, string>()
  for (const row of ranking.value?.rows ?? []) {
    if (!row.teacher && row.clazzId != null && row.clazzName) classes.set(row.clazzId, row.clazzName)
  }
  return Array.from(classes, ([id, name]) => ({ id, name }))
    .sort((a, b) => a.name.localeCompare(b.name, 'zh-Hans-CN'))
})
const groupOptions = computed(() => clazzFilter.value === ''
  ? []
  : ranking.value?.clazzGroups?.[clazzFilter.value] ?? [])

watch(clazzFilter, () => { groupFilter.value = '' })

const filteredRows = computed<RankingRowVO[]>(() => {
  const allRows = ranking.value?.rows ?? []
  const rows = showTeachers.value
    ? allRows
    : allRows.filter(row => !row.teacher).map((row, index) => ({ ...row, rank: index + 1 }))
  const clazzId = clazzFilter.value
  if (clazzId === '') return rows
  return rows.filter(row => {
    if (row.teacher || row.clazzId !== clazzId) return false
    if (groupFilter.value === 'ungrouped') return row.groupId == null
    return groupFilter.value === '' || row.groupId === groupFilter.value
  })
})

const loadError = ref<'denied' | 'failed' | null>(null)
let latestLoad = 0
async function load() {
  const sequence = ++latestLoad
  loadError.value = null
  loading.value = true
  try {
    const data = await getContestRanking(
      Number(route.params.id),
      campusFilter.value === '' ? undefined : Number(campusFilter.value),
    )
    if (sequence !== latestLoad) return
    ranking.value = data
    // 默认选中第一题
    if (ranking.value.problems.length && selectedProblemId.value == null) {
      selectedProblemId.value = ranking.value.problems[0].problemId
    }
    // 筛选值失效时重置为「全部」（阶段184）
    if (clazzFilter.value !== '' && !clazzOptions.value.some(clazz => clazz.id === clazzFilter.value)) {
      clazzFilter.value = ''
    }
    if (groupFilter.value !== '' && (!groupOptions.value.length ||
      (groupFilter.value !== 'ungrouped' && !groupOptions.value.some(group => group.id === groupFilter.value)))) {
      groupFilter.value = ''
    }
  } catch (error) {
    if (sequence !== latestLoad) return
    ranking.value = null
    loadError.value = isAxiosError(error) && error.response?.status === 403 ? 'denied' : 'failed'
  } finally {
    if (sequence === latestLoad) loading.value = false
  }
}

/** 总榜单题文案 */
/** 大字分数：AC 显示满分（绿）；非 AC 显示实际得分（红）。未提交显示 '-'。
 *  有赛后补交得分时显示「赛内分/赛后分」格式（如 80/100）。 */
function cellBigScore(cell: RankingCellVO): string | number {
  // 阶段191：赛内无提交、只有赛后补交 → 显示「-/补交分」（赛内没成绩，用 - 而不是 0）
  if (!cell.attempts) {
    if (cell.afterContestScore != null) return `-/${cell.afterContestScore}`
    return '-'
  }
  const earned = cell.solved ? (cell.score ?? 100) : (cell.earnedScore ?? 0)
  if (cell.afterContestScore != null && cell.afterContestScore > earned) {
    return `${earned}/${cell.afterContestScore}`
  }
  return earned
}

/** 该格应跳转的记录 id：AC → 最后一次 AC，否则最后一次提交。
 *
 * 赛内无提交、只有赛后补交的格子没有 lastSubmitId / lastAcId，
 * 这时退回用 afterContestRecordId，保证格子仍可点开查看提交记录。
 */
function cellLinkId(cell: RankingCellVO): number | null {
  if (cell.solved && cell.lastAcId) return cell.lastAcId
  if (cell.lastSubmitId) return cell.lastSubmitId
  return cell.afterContestRecordId ?? null
}

/** 小字：该格「分数对应提交」的用时（分钟）。与跳转规则一致：AC→lastAcMinutes，否则→lastSubmitMinutes。 */
function cellTime(cell: RankingCellVO): string {
  const min = cell.solved ? cell.lastAcMinutes : cell.lastSubmitMinutes
  if (min == null) return ''
  return `${min}min`
}

/** 总榜单题着色
 *
 * 一血（每题第一个 AC 的人）：额外加 `cell-first-ac`，背景染成浅绿。
 * 需要 row 和题目下标，因为一血信息在表头 problems[i].firstAcUserId 上。
 */
function cellClass(cell: RankingCellVO, row?: RankingRowVO, idx?: number): string {
  const base = !cell.attempts
    ? cell.afterContestScore != null
      ? 'cell-wa'
      : 'cell-none'
    : cell.solved
      ? 'cell-ac'
      : 'cell-wa'
  return isFirstAc(row, idx) ? `${base} cell-first-ac` : base
}

function firstAcUserId(idx: number) {
  const problem = ranking.value?.problems[idx]
  if (showTeachers.value) return problem?.firstAcUserId
  return problem?.studentFirstAcUserId === undefined ? problem?.firstAcUserId : problem.studentFirstAcUserId
}

/** 该格子是否是当前榜单中本题第一个 AC。 */
function isFirstAc(row?: RankingRowVO, idx?: number): boolean {
  return Boolean(row && idx != null && row.cells[idx]?.solved && firstAcUserId(idx) === row.userId)
}

/**
 * el-table 的 cell-class-name 回调：给「一血」所在单元格打上 is-first-ac 类，
 * 让背景色能铺满整个 td（.cell 自身是 inline-flex，只包住文字）。
 *
 * 题目列的 label 是单字母 A/B/C…（表头用 String.fromCharCode(65+idx) 生成），
 * 据此反查题目下标最稳（题目列没绑 property）。
 */
function tableCellClassName({
  row,
  column,
}: {
  row: RankingRowVO
  column: { label?: string }
}): string {
  const label = column.label
  if (!label || label.length !== 1) return ''
  const idx = label.charCodeAt(0) - 65
  if (idx < 0 || idx > 25) return ''
  return isFirstAc(row, idx) ? 'is-first-ac' : ''
}

/** 总榜单题提交状态文本（悬停提示） */
function cellTitle(cell: RankingCellVO): string {
  if (!cell.attempts) {
    if (cell.afterContestScore != null) {
      return `赛内未提交，赛后补交：${cell.afterContestScore} 分（不计入比赛成绩）`
    }
    return '未提交'
  }
  const status = cell.status ? `（${cell.status}）` : ''
  const earned = cell.solved ? (cell.score ?? 100) : (cell.earnedScore ?? 0)
  let afterInfo = ''
  if (cell.afterContestScore != null && cell.afterContestScore > earned) {
    afterInfo = `，赛后补交：${cell.afterContestScore} 分`
  }
  if (cell.solved) {
    return `已通过${status}，提交 ${cell.attempts} 次` + (isAcm() ? `，用时 ${cell.solvedMinutes ?? 0} 分钟` : '') + afterInfo
  }
  return `未通过${status}，已提交 ${cell.attempts} 次，得分 ${cell.earnedScore ?? 0}${afterInfo}`
}

// ---------------------------------------------------------------------------
// 单题榜（由总榜数据按所选题目在本地重排，复用同一份数据 → 封榜快照自动生效）
// ---------------------------------------------------------------------------

interface SingleRow {
  rank: number
  userId: number
  username: string
  realname: string
  teacher?: boolean
  clazzName?: string | null
  cell: RankingCellVO
}

function singleCellClassName({
  row,
  column,
}: {
  row: SingleRow
  column: { label?: string }
}): string {
  if (column.label !== (isAcm() ? '状态' : '得分') || !row.cell.solved) return ''
  const idx = ranking.value?.problems.findIndex(problem => problem.problemId === selectedProblemId.value) ?? -1
  return firstAcUserId(idx) === row.userId ? 'is-first-ac' : ''
}

/** 单题榜是否只看有效提交者（有提交才上榜） */
const singleRows = computed<SingleRow[]>(() => {
  const rk = ranking.value
  if (!rk || selectedProblemId.value == null) return []
  const idx = rk.problems.findIndex((p) => p.problemId === selectedProblemId.value)
  if (idx < 0) return []
  const acm = isAcm()

  const items = filteredRows.value
    .map((r: RankingRowVO) => ({ r, cell: r.cells[idx] }))
    .filter((x) => x.cell && x.cell.attempts)

  items.sort((a, b) => {
    const ca = a.cell
    const cb = b.cell
    if (acm) {
      const sa = ca.solved ? 0 : 1
      const sb = cb.solved ? 0 : 1
      if (sa !== sb) return sa - sb
      if (ca.solved && cb.solved) {
        const ma = ca.solvedMinutes ?? 1e9
        const mb = cb.solvedMinutes ?? 1e9
        if (ma !== mb) return ma - mb
      }
      return (ca.attempts ?? 0) - (cb.attempts ?? 0)
    }
    const ea = ca.earnedScore ?? 0
    const eb = cb.earnedScore ?? 0
    if (ea !== eb) return eb - ea
    const ma = ca.solvedMinutes ?? 1e9
    const mb = cb.solvedMinutes ?? 1e9
    if (ma !== mb) return ma - mb
    return (ca.attempts ?? 0) - (cb.attempts ?? 0)
  })

  return items.map((x, i) => ({
    rank: i + 1,
    userId: x.r.userId,
    username: x.r.username,
    realname: x.r.realname,
    teacher: x.r.teacher,
    clazzName: x.r.clazzName,
    cell: x.cell,
  }))
})

/** 单题：分数或状态 */
function singleResult(row: SingleRow): string {
  const cell = row.cell
  if (isAcm()) {
    return cell.solved ? '通过' : cell.status || '未通过'
  }
  const earned = cell.earnedScore ?? 0
  if (cell.afterContestScore != null && cell.afterContestScore > earned) {
    return `${earned}/${cell.afterContestScore}`
  }
  return `${earned}`
}

function singleResultClass(row: SingleRow): string {
  const cell = row.cell
  if (isAcm()) {
    return cell.solved ? 'cell-ac' : 'cell-wa'
  }
  return (cell.earnedScore ?? 0) > 0 ? 'cell-partial' : 'cell-wa'
}

/** 单题：用时 */
function singleMinutes(row: SingleRow): string {
  const m = row.cell.solvedMinutes
  return m == null ? '—' : `${m} 分`
}

/** 当前选中题的表头（字母 + 题号标题），用于单题榜标题 */
const selectedProblemLabel = computed(() => {
  const rk = ranking.value
  if (!rk || selectedProblemId.value == null) return ''
  const idx = rk.problems.findIndex((p) => p.problemId === selectedProblemId.value)
  if (idx < 0) return ''
  const p = rk.problems[idx]
  return `${String.fromCharCode(65 + idx)} · ${p.pid} ${p.title}`
})

// ---------------------------------------------------------------------------
// 导出 Excel（总榜当前数据，前端 xlsx 生成 .xlsx）
// ---------------------------------------------------------------------------
async function exportExcel() {
  const rk = ranking.value
  if (!rk) return
  const acm = rk.rule === 'ACM' && rk.kind !== 'homework'
  const headers = ['全榜名次', '用户名', '姓名', '班级', ...rk.problems.map((p, i) => `${String.fromCharCode(65 + i)}(${p.pid})`)]
  if (acm) headers.push('解题数', '罚时')
  else if (rk.kind === 'homework') headers.push('解题数', '总分')
  else headers.push('总分')

  const aoa: (string | number)[][] = [headers]
  for (const row of filteredRows.value) {
    const cells = rk.problems.map((_, i) => {
      const c = row.cells[i]
      if (!c) return '-'
      if (!c.attempts) {
        // 阶段191：赛内无提交、仅赛后补交
        if (!acm && c.afterContestScore != null) return `-/${c.afterContestScore}`
        return '-'
      }
      if (acm) return c.solved ? `${c.attempts}/${c.solvedMinutes ?? 0}` : `-${c.attempts}`
      const earned = c.earnedScore ?? 0
      if (c.afterContestScore != null && c.afterContestScore > earned) {
        return `${earned}/${c.afterContestScore}`
      }
      return `${earned}`
    })
    const line: (string | number)[] = [
      row.rank,
      row.username ?? '',
      row.realname || '',
      row.clazzName || '',
      ...cells,
    ]
    if (acm) line.push(row.solvedCount, row.penalty)
    else if (rk.kind === 'homework') line.push(row.solvedCount, row.totalScore)
    else line.push(row.totalScore)
    aoa.push(line)
  }

  const XLSX = await import('xlsx')
  const ws = XLSX.utils.aoa_to_sheet(aoa)
  ws['!cols'] = headers.map((h) => ({ wch: h.length > 8 ? 16 : 10 }))
  const wb = XLSX.utils.book_new()
  XLSX.utils.book_append_sheet(wb, ws, '榜单')
  XLSX.writeFile(wb, `榜单-${rk.contestId}.xlsx`)
}

watch(campusFilter, () => {
  load()
})

async function loadCampuses() {
  try {
    campuses.value = await listEnabledCampuses()
  } catch {
    campuses.value = []
  }
}

onMounted(loadCampuses)

watch(() => route.params.id, () => {
  ranking.value = null
  selectedProblemId.value = null
  showTeachers.value = false
  clazzFilter.value = ''
  groupFilter.value = ''
  campusFilter.value = ''
  load()
}, { immediate: true })

// ---------------------------------------------------------------------------
// AI 分析弹窗
// ---------------------------------------------------------------------------

const aiDialogVisible = ref(false)
const aiListLoading = ref(false)
const aiGenerating = ref(false)
const aiGenerationTask = ref<ContestAiAnalysisTaskVO | null>(null)
const aiList = ref<ContestAiAnalysisListItemVO[]>([])

/** AI 弹窗班级筛选 */
const aiClazzFilter = ref<number | ''>('')
/** AI 弹窗学生筛选（userId） */
const aiStudentFilter = ref<number | null>(null)
/** 是否强制重新生成 */
const aiForceRegenerate = ref(false)

const aiSubmissions = ref<InstanceType<typeof ContestSubmissionsDialog> | null>(null)
const showClassSummary = ref(false)
const summaryHighlights = ref<number[]>([])

const aiClazzOptions = computed(() => {
  const classes = new Map<number, string>()
  for (const row of aiList.value) {
    for (const clazz of row.classes) classes.set(clazz.id, clazz.name)
  }
  return [...classes].map(([id, name]) => ({ id, name }))
    .sort((a, b) => a.name.localeCompare(b.name, 'zh-Hans-CN'))
})

const aiClassRows = computed(() => aiList.value.filter(
  (row) => aiClazzFilter.value === '' || row.classes.some((clazz) => clazz.id === aiClazzFilter.value),
))

const aiStudentOptions = computed(() => aiClassRows.value.map((row) => ({
  value: row.userId,
  label: rankDisplayName(row),
})))

const aiFilteredList = computed(() => aiClassRows.value.filter(
  (row) => aiStudentFilter.value == null || row.userId === aiStudentFilter.value,
))

watch(aiClazzFilter, () => {
  aiStudentFilter.value = null
  summaryHighlights.value = []
})

const classSummary = computed(() => {
  const rows = aiClassRows.value
  if (!rows.length) return ''
  const scope = aiClazzOptions.value.find((option) => option.id === aiClazzFilter.value)?.name ?? '全部参赛学生'
  const problems = ranking.value?.problems ?? []
  const participated = rows.filter((row) => row.attemptedProblemIds.length > 0)
  const fullyCompleted = rows.filter((row) => row.problemCount > 0 && row.completedProblemIds.length === row.problemCount)
  const completionLabel = isAcm() ? '通过' : '满分'
  const lines = [
    `${scope} · ${isHomework.value ? '作业' : '比赛'}讲评`,
    `本场共 ${rows.length} 名学生，${participated.length} 人有有效赛内判题记录，${rows.length - participated.length} 人暂无，${fullyCompleted.length} 人全部题目${completionLabel}。`,
  ]
  const problemStats = problems.map((problem) => ({
    label: `[${problem.pid}] ${problem.title}`,
    attempted: rows.filter((row) => row.attemptedProblemIds.includes(problem.problemId)).length,
    completed: rows.filter((row) => row.completedProblemIds.includes(problem.problemId)).length,
  }))
  if (problemStats.length) {
    lines.push('', '逐题完成情况', ...problemStats.map((problem) =>
      `${problem.label}：${problem.attempted} 人提交，${problem.completed} 人${completionLabel}。`))
  }
  const review = [...problemStats].sort((a, b) =>
    (b.attempted - b.completed) - (a.attempted - a.completed),
  )[0]
  if (review && review.attempted > review.completed) {
    lines.push('', `建议优先讲评 ${review.label}，有 ${review.attempted - review.completed} 人尝试后尚未${completionLabel}。`)
  }
  const exemplar = fullyCompleted[0] ?? participated.find((row) => row.completedProblemIds.length > 0)
  const followUp = participated.find((row) => !row.completedProblemIds.length) ??
    rows.find((row) => !row.attemptedProblemIds.length)
  if (exemplar) {
    lines.push(`可表扬 ${rankDisplayName(exemplar)}，本场${completionLabel} ${exemplar.completedProblemIds.length}/${exemplar.problemCount} 题，可请该生分享一道题的解题思路。`)
  }
  if (followUp) {
    lines.push(followUp.attemptedProblemIds.length
      ? `建议单独跟进 ${rankDisplayName(followUp)}，本场尝试 ${followUp.attemptedProblemIds.length} 题，尚无${completionLabel}题目，可结合提交定位卡点。`
      : `建议单独向 ${rankDisplayName(followUp)} 了解情况，本场暂无有效赛内判题记录。`)
  }
  const highlights = rows.filter((row) => summaryHighlights.value.includes(row.userId))
  if (highlights.length) {
    lines.push('', '指定学生点评', ...highlights.map((row) =>
      `${rankDisplayName(row)}：尝试 ${row.attemptedProblemIds.length} 题，${completionLabel} ${row.completedProblemIds.length}/${row.problemCount} 题。${row.overallComment ? ` 评语摘要：${row.overallComment}` : ''}`))
  }
  return lines.join('\n')
})

async function copyClassSummary() {
  try {
    await navigator.clipboard.writeText(classSummary.value)
    ElMessage.success('讲评已复制')
  } catch {
    ElMessage.warning('无法访问剪贴板，请选中讲评文字手动复制')
  }
}

function showAiSubmissions(item: ContestAiAnalysisListItemVO) {
  aiSubmissions.value?.open(Number(route.params.id), rankDisplayName(item), item.userId)
}

/** 展开行的 userId 集合 */
const aiExpandedRows = ref<Set<number>>(new Set())
/** 正在加载详情的 userId */
const aiDetailLoading = ref<Set<number>>(new Set())
/** 已加载的详情缓存 */
const aiDetailCache = ref<Map<number, ContestAiAnalysisDetailVO>>(new Map())

async function openAiDialog() {
  aiDialogVisible.value = true
  aiClazzFilter.value = ''
  aiStudentFilter.value = null
  aiForceRegenerate.value = false
  showClassSummary.value = false
  summaryHighlights.value = []
  aiExpandedRows.value.clear()
  aiDetailCache.value.clear()
  await loadAiList()
}

async function loadAiList() {
  if (!ranking.value) return
  aiListLoading.value = true
  try {
    aiList.value = await getContestAiAnalysisList(Number(route.params.id))
  } catch {
    aiList.value = []
  } finally {
    aiListLoading.value = false
  }
}

async function generateAiAnalysis() {
  if (!ranking.value) return
  aiGenerating.value = true
  try {
    const userIds = aiFilteredList.value.map((row) => row.userId)
    if (userIds.length === 0) {
      ElMessage.warning('当前筛选条件下没有学生')
      return
    }
    const contestId = Number(route.params.id)
    let task = await generateContestAiAnalysis(contestId, {
      userIds,
      forceRegenerate: aiForceRegenerate.value,
    })
    aiGenerationTask.value = task
    while (task.status === 'running') {
      await new Promise((resolve) => window.setTimeout(resolve, 2500))
      task = await getContestAiAnalysisTask(contestId, task.taskId)
      aiGenerationTask.value = task
    }
    aiDetailCache.value.clear()
    aiExpandedRows.value.clear()
    await loadAiList()
    showClassSummary.value = true
    if (task.failed > 0) {
      ElMessage.warning(`分析完成：成功 ${task.succeeded} 人，失败 ${task.failed} 人。可筛选失败学生后重试。`)
    } else {
      ElMessage.success(`学情分析已完成，共 ${task.succeeded} 人`)
    }
  } finally {
    aiGenerating.value = false
    aiGenerationTask.value = null
  }
}

async function toggleAiRow(userId: number) {
  if (aiExpandedRows.value.has(userId)) {
    aiExpandedRows.value.delete(userId)
    return
  }
  aiExpandedRows.value.add(userId)
  // 如果没有缓存则加载详情
  if (!aiDetailCache.value.has(userId)) {
    await loadAiDetail(userId)
  }
}

async function loadAiDetail(userId: number) {
  if (aiDetailLoading.value.has(userId)) return
  aiDetailLoading.value.add(userId)
  try {
    const detail = await getContestAiAnalysisDetail(Number(route.params.id), userId)
    aiDetailCache.value.set(userId, detail)
  } finally {
    aiDetailLoading.value.delete(userId)
  }
}

function aiScoreColor(score: number): string {
  if (score >= 85) return 'var(--el-color-success)'
  if (score >= 60) return 'var(--el-color-warning)'
  return 'var(--el-color-danger)'
}

function aiStatusText(item: ContestAiAnalysisListItemVO): string {
  if (item.analyzed) return '已生成'
  return '未生成'
}
</script>

<template>
  <div class="contest-ranking" v-loading="loading">
    <template v-if="ranking">
      <el-card shadow="never">
        <div class="ranking-header">
          <div class="ranking-title-row">
            <el-button text :icon="ArrowLeft" @click="goBack">返回</el-button>
            <h3 class="ranking-title">榜单</h3>
            <el-tag v-if="!isHomework" size="small" :type="isAcm() ? 'primary' : 'warning'" effect="plain">
              {{ contestRuleLabel(ranking.rule) }}
            </el-tag>
            <span class="generated-at">生成于 {{ formatDateTime(ranking.generatedAt) }}</span>
          </div>
          <div class="ranking-actions">
            <el-button v-if="aiAnalysisEnabled && ranking.canViewAnalysis" type="primary" plain @click="openAiDialog">🤖 {{ isHomework ? 'AI学情分析' : 'AI比赛分析' }}</el-button>
            <el-button :icon="Download" @click="exportExcel">导出</el-button>
            <el-button :icon="Refresh" @click="load">刷新</el-button>
          </div>
        </div>

        <!-- 视图切换：总榜 / 单题榜 -->
        <div v-if="ranking.problems.length || ranking.rows.length" class="view-switch">
          <el-radio-group v-if="ranking.problems.length" v-model="viewMode" size="small">
            <el-radio-button value="total">总榜</el-radio-button>
            <el-radio-button value="problem">单题榜</el-radio-button>
          </el-radio-group>
          <el-select
            v-if="ranking.problems.length && viewMode === 'problem'"
            v-model="selectedProblemId"
            size="small"
            class="problem-select"
            placeholder="选择题目"
          >
            <el-option
              v-for="(p, idx) in ranking.problems"
              :key="p.problemId"
              :label="`${String.fromCharCode(65 + idx)} · ${p.pid} ${p.title}`"
              :value="p.problemId"
            />
          </el-select>
          <div class="ranking-display-settings">
            <el-popover trigger="click" placement="bottom-end" :width="140" popper-class="ranking-display-popover">
              <template #reference>
                <el-button size="small" :icon="Setting" :type="showTeachers ? 'primary' : 'default'" plain>
                  显示设置
                </el-button>
              </template>
              <el-switch
                v-model="showTeachers"
                size="small"
                active-text="显示教师"
                aria-label="显示教师"
              />
            </el-popover>
          </div>
        </div>

        <div v-if="ranking.problems.length || ranking.rows.length" class="clazz-filter">
          <template v-if="campuses.length > 1">
            <span class="clazz-filter-label">校区</span>
            <el-select
              v-model="campusFilter"
              size="small"
              class="clazz-select"
              aria-label="筛选校区（校区榜）"
              placeholder="总榜（全部校区）"
              :value-on-clear="''"
              clearable
            >
              <el-option label="总榜（全部校区）" value="" />
              <el-option v-for="c in campuses" :key="c.id" :label="c.name" :value="c.id" />
            </el-select>
          </template>
          <template v-if="clazzOptions.length">
            <span class="clazz-filter-label">班级</span>
            <el-select
              v-model="clazzFilter"
              size="small"
              class="clazz-select"
              aria-label="筛选班级"
              placeholder="全部班级"
              :value-on-clear="''"
              clearable
            >
              <el-option label="全部班级" value="" />
              <el-option v-for="clazz in clazzOptions" :key="clazz.id" :label="clazz.name" :value="clazz.id" />
            </el-select>
            <template v-if="groupOptions.length">
              <span class="clazz-filter-label">小组</span>
              <el-select
                v-model="groupFilter"
                size="small"
                class="group-select"
                aria-label="筛选小组"
                placeholder="全部小组"
                :value-on-clear="''"
                clearable
              >
                <el-option label="全部小组" value="" />
                <el-option v-for="group in groupOptions" :key="group.id" :label="group.name" :value="group.id" />
                <el-option label="未分组" value="ungrouped" />
              </el-select>
            </template>
          </template>
          <span class="clazz-filter-count">共 {{ filteredRows.length }} 人</span>
        </div>
      </el-card>

      <el-alert
        v-if="!isHomework && ranking.frozen && ranking.freezeAt"
        type="warning"
        class="freeze-bar"
        :closable="false"
        show-icon
      >
        <template #title>⏳ 已封榜 · 榜单冻结在 {{ formatDateTime(ranking.freezeAt) }}</template>
        <div class="freeze-bar-sub">
          封榜后的新提交不再计入榜单，{{ ranking.unfreezeAt ? formatDateTime(ranking.unfreezeAt) + ' ' : '' }}比赛结束后自动解封，显示最终榜单。
        </div>
      </el-alert>

      <el-card v-if="!isHomework && ranking.frozen && !ranking.freezeAt" shadow="never" class="table-card frozen-card">
        <el-empty description="⏳ 封榜中 · 比赛结束后揭晓">
          <template #image>
            <el-icon class="frozen-icon"><Timer /></el-icon>
          </template>
          <div class="frozen-text">比赛进行中，榜单已封榜，比赛结束后自动揭晓</div>
        </el-empty>
      </el-card>

      <!-- 总榜 -->
      <el-card v-else-if="viewMode === 'total'" shadow="never" class="table-card">
        <template v-if="compact">
          <p v-if="!filteredRows.length" class="empty-line">{{ ranking.rows.length ? '当前筛选下没有上榜记录' : '暂无上榜记录' }}</p>
          <CompactRankingRows v-else :rows="filteredRows" rank-label="全榜名次">
            <template #result="{ row }">
              <strong v-if="!isAcm()">{{ row.totalScore }} 分</strong>
              <template v-else><strong>通过 {{ row.solvedCount }} 题</strong><small>罚时 {{ row.penalty }}</small></template>
            </template>
            <template #detail="{ row }">
              <div v-if="ranking.problems.length" class="compact-scores">
                <div v-for="(p, idx) in ranking.problems" :key="p.problemId" class="compact-score"
                  :class="row.cells[idx] ? cellClass(row.cells[idx], row, idx) : 'cell-none'">
                  <RLink :to="`/problems/${p.pid}?contestId=${route.params.id}`" class="score-problem"
                    :aria-label="p.pid + ' ' + p.title" :title="p.title">{{ String.fromCharCode(65 + idx) }}</RLink>
                  <template v-if="row.cells[idx]">
                    <RLink v-if="cellLinkId(row.cells[idx])" :to="`/records/${cellLinkId(row.cells[idx])}`"
                      class="cell-score" :title="cellTitle(row.cells[idx])">{{ cellBigScore(row.cells[idx]) }}</RLink>
                    <span v-else class="cell-score" :title="cellTitle(row.cells[idx])">{{ cellBigScore(row.cells[idx]) }}</span>
                    <span v-if="cellTime(row.cells[idx])" class="cell-time">{{ cellTime(row.cells[idx]) }}</span>
                  </template>
                  <span v-else class="cell-score">—</span>
                </div>
              </div>
            </template>
          </CompactRankingRows>
        </template>
        <el-table v-else class="ranking-total-table" :empty-text="ranking.rows.length ? '当前筛选下没有上榜记录' : '暂无上榜记录'" :data="filteredRows" stripe border size="small" :cell-class-name="tableCellClassName">
          <el-table-column prop="rank" label="全榜名次" width="90" align="center" fixed="left" />
          <!-- @vue-generic {RankingRowVO} -->
          <el-table-column label="用户" min-width="120" fixed="left" show-overflow-tooltip>
            <template #default="{ row }">
              <UserName class="ranking-user-link" :user-id="row.userId" :name="rankDisplayName(row)" hide-badges />
              <el-tag v-if="row.teacher" class="teacher-tag" size="small" type="info" effect="plain">教师</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="班级" min-width="130" :fixed="isAcm() ? false : 'left'" show-overflow-tooltip>
            <template #default="{ row }">
              <span v-if="row.clazzName">{{ row.clazzName }}</span>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column v-if="!isAcm()" prop="totalScore" label="总分" width="90" align="center" fixed="left">
            <template #default="{ row }">
              <span class="ranking-total-score">{{ row.totalScore }}</span>
            </template>
          </el-table-column>

          <!-- @vue-generic {RankingRowVO} -->
          <el-table-column
            v-for="(p, idx) in ranking.problems"
            :key="p.problemId"
            :label="String.fromCharCode(65 + idx)"
            width="90"
            align="center"
          >
            <template #header>
              <el-tooltip :content="`#${p.pid} ${p.title}（${p.score} 分）`" placement="top">
                <RLink :to="`/problems/${p.pid}?contestId=${route.params.id}`" class="problem-header">
                  {{ String.fromCharCode(65 + idx) }}
                </RLink>
              </el-tooltip>
            </template>
            <template #default="{ row }">
              <el-tooltip v-if="row.cells[idx]" :content="cellTitle(row.cells[idx])" placement="top">
                <RLink
                  v-if="cellLinkId(row.cells[idx])"
                  :to="`/records/${cellLinkId(row.cells[idx])}`"
                  class="cell-link"
                  stop
                >
                  <span :class="['cell', cellClass(row.cells[idx], row, idx)]">
                    <span class="cell-score">{{ cellBigScore(row.cells[idx]) }}</span>
                    <span v-if="cellTime(row.cells[idx])" class="cell-time">{{ cellTime(row.cells[idx]) }}</span>
                  </span>
                </RLink>
                <span v-else :class="['cell', cellClass(row.cells[idx], row, idx)]">
                  <span class="cell-score">{{ cellBigScore(row.cells[idx]) }}</span>
                </span>
              </el-tooltip>
            </template>
          </el-table-column>

          <template v-if="isAcm()">
            <el-table-column prop="solvedCount" label="解题数" width="90" align="center" />
            <el-table-column v-if="!isHomework" prop="penalty" label="罚时" width="90" align="center" />
          </template>
        </el-table>
      </el-card>

      <!-- 单题榜 -->
      <el-card v-else shadow="never" class="table-card">
        <div class="single-title">{{ selectedProblemLabel }}</div>
        <CompactRankingRows v-if="compact" :rows="singleRows" :rank-label="clazzFilter ? '筛选内单题名次' : '单题名次'">
          <template #result="{ row }">
            <div :class="singleResultClass(row)">
              <RLink v-if="cellLinkId(row.cell)" :to="`/records/${cellLinkId(row.cell)}`" class="cell-score">
                {{ singleResult(row) }}{{ isAcm() ? '' : ' 分' }}
              </RLink>
              <strong v-else class="cell-score">{{ singleResult(row) }}{{ isAcm() ? '' : ' 分' }}</strong>
            </div>
            <small>提交 {{ row.cell.attempts }} 次 · {{ singleMinutes(row) }}</small>
          </template>
        </CompactRankingRows>
        <el-table v-else :data="singleRows" stripe border size="small" :cell-class-name="singleCellClassName">
          <el-table-column prop="rank" :label="clazzFilter ? '筛选内单题名次' : '单题名次'" width="125" align="center" />
          <!-- @vue-generic {SingleRow} -->
          <el-table-column label="用户" min-width="160">
            <template #default="{ row }">
              <UserName class="ranking-user-link" :user-id="row.userId" :name="rankDisplayName(row)" hide-badges />
              <el-tag v-if="row.teacher" class="teacher-tag" size="small" type="info" effect="plain">教师</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="班级" min-width="130" show-overflow-tooltip>
            <template #default="{ row }">
              <span v-if="row.clazzName">{{ row.clazzName }}</span>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <!-- @vue-generic {SingleRow} -->
          <el-table-column :label="isAcm() ? '状态' : '得分'" width="110" align="center">
            <template #default="{ row }">
              <span :class="['cell', singleResultClass(row)]">{{ singleResult(row) }}</span>
            </template>
          </el-table-column>
          <!-- @vue-generic {SingleRow} -->
          <el-table-column label="用时" width="110" align="center">
            <template #default="{ row }">
              <span class="muted">{{ singleMinutes(row) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="提交次数" width="110" align="center">
            <template #default="{ row }">
              <span class="oj-num">{{ row.cell.attempts }}</span>
            </template>
          </el-table-column>
        </el-table>
        <div v-if="!singleRows.length" class="empty-line">该题暂无提交</div>
      </el-card>
    </template>

    <el-result v-else-if="loadError" :icon="loadError === 'denied' ? 'info' : 'warning'"
      :title="loadError === 'denied' ? '无权查看此榜单' : '榜单加载失败'"
      :sub-title="loadError === 'denied' ? '仅对参与者、关联班级成员和有权限的管理人员开放' : '请检查网络后重试'">
      <template #extra>
        <el-button @click="router.push(`/contests/${route.params.id}`)">返回作业或比赛</el-button>
        <el-button v-if="loadError === 'failed'" type="primary" @click="load">重试</el-button>
      </template>
    </el-result>

    <!-- AI 分析弹窗 -->
    <el-dialog
      v-model="aiDialogVisible"
      :title="`🤖 AI ${isHomework ? '学情分析' : '比赛分析'}`"
      width="900px"
      top="6vh"
      append-to-body
      destroy-on-close
    >
      <div class="ai-dialog-body" v-loading="aiListLoading">
        <!-- 顶部筛选栏 -->
        <div class="ai-toolbar">
          <div class="ai-filter-row">
            <el-select
              v-model="aiClazzFilter"
              size="default"
              placeholder="全部班级"
              clearable
              class="ai-filter-select"
            >
              <el-option label="全部班级" value="" />
              <el-option v-for="c in aiClazzOptions" :key="c.id" :label="c.name" :value="c.id" />
            </el-select>

            <el-select
              v-model="aiStudentFilter"
              size="default"
              placeholder="选择学生"
              filterable
              clearable
              class="ai-filter-student"
            >
              <el-option
                v-for="s in aiStudentOptions"
                :key="s.value"
                :label="s.label"
                :value="s.value"
              />
            </el-select>

            <el-checkbox v-model="aiForceRegenerate">强制重新生成</el-checkbox>
            <el-button :disabled="!aiClassRows.length" @click="showClassSummary = !showClassSummary">
              {{ showClassSummary ? '收起讲评' : '全班讲评' }}
            </el-button>

            <el-button
              type="primary"
              :loading="aiGenerating"
              :disabled="aiListLoading || !aiFilteredList.length"
              @click="generateAiAnalysis"
            >
              {{ aiGenerating ? '生成中...' : (isHomework ? '生成学情分析' : '生成比赛分析') }}
            </el-button>
          </div>
          <div class="ai-stats">
            共 {{ aiFilteredList.length }} 人，已生成 {{ aiFilteredList.filter((i) => i.analyzed).length }} 份
            <span v-if="aiGenerating && aiGenerationTask">
              · 正在生成 {{ aiGenerationTask.completed }}/{{ aiGenerationTask.total }}，成功 {{ aiGenerationTask.succeeded }}，失败 {{ aiGenerationTask.failed }}
            </span>
          </div>
        </div>

        <section v-if="showClassSummary && classSummary" class="ai-class-summary">
          <div class="ai-filter-row">
            <el-select v-model="summaryHighlights" multiple filterable clearable
              placeholder="选择要单独点评的学生" class="ai-filter-student">
              <el-option v-for="student in aiStudentOptions" :key="student.value"
                :label="student.label" :value="student.value" />
            </el-select>
            <el-button @click="copyClassSummary">复制讲评</el-button>
          </div>
          <div class="ai-summary-text">{{ classSummary }}</div>
        </section>

        <!-- 学生列表 -->
        <div class="ai-list">
          <div v-if="!aiFilteredList.length" class="ai-empty">
            <el-empty description="暂无学生数据" />
          </div>

          <div
            v-for="item in aiFilteredList"
            :key="item.userId"
            class="ai-list-item"
            :class="{ 'is-expanded': aiExpandedRows.has(item.userId) }"
            @click="toggleAiRow(item.userId)"
          >
            <div class="ai-row-main">
              <div class="ai-rank">
                <span class="ai-rank-num">{{ item.rank ?? '—' }}</span>
              </div>
              <div class="ai-user-info">
                <div class="ai-user-name">
                  <UserName :user-id="item.userId" :name="rankDisplayName(item)" plain />
                  <span v-if="item.clazzName" class="ai-user-clazz">{{ item.clazzName }}</span>
                </div>
                <div class="ai-user-score">
                  尝试 {{ item.attemptedProblemIds.length }} 题 ·
                  {{ isAcm() ? '通过' : '满分' }} {{ item.completedProblemIds.length }}/{{ item.problemCount }} 题
                  <span v-if="!isAcm()"> · 得分率 {{ item.scoreRate.toFixed(1) }}%</span>
                </div>
              </div>
              <div class="ai-status">
                <el-tag
                  size="small"
                  :type="item.analyzed ? 'success' : 'info'"
                  effect="plain"
                >
                  {{ aiStatusText(item) }}
                </el-tag>
              </div>
              <div v-if="item.analyzed && item.model && item.overallScore != null" class="ai-score-badge">
                <span class="ai-score-num" :style="{ color: aiScoreColor(item.overallScore) }">
                  {{ item.overallScore }}
                </span>
                <span class="ai-score-label">分</span>
              </div>
              <el-button size="small" @click.stop="showAiSubmissions(item)">全部提交</el-button>
              <div class="ai-expand-icon">
                <el-icon :class="{ 'is-rotated': aiExpandedRows.has(item.userId) }">
                  <el-icon-arrow-down />
                </el-icon>
              </div>
            </div>

            <!-- 展开详情 -->
            <div v-if="aiExpandedRows.has(item.userId)" class="ai-row-detail">
              <div v-if="aiDetailLoading.has(item.userId)" class="ai-detail-loading">
                <el-icon class="is-loading"><Loading /></el-icon>
                加载分析详情...
              </div>
              <div v-else-if="aiDetailCache.get(item.userId)" class="ai-detail-content">
                <div class="ai-detail-section">
                  <div class="ai-detail-title">整体评价</div>
                  <div class="ai-detail-text">
                    {{ aiDetailCache.get(item.userId)!.overallComment }}
                  </div>
                </div>

                <div class="ai-detail-section">
                  <div class="ai-detail-title">逐题分析</div>
                  <div class="ai-problem-list">
                    <div
                      v-for="(p, idx) in aiDetailCache.get(item.userId)!.problemDetails"
                      :key="idx"
                      class="ai-problem-item"
                    >
                      <div class="ai-problem-head">
                        <span class="ai-problem-letter">{{ String.fromCharCode(65 + idx) }}</span>
                        <span class="ai-problem-name">{{ p.title }}</span>
                        <el-tag v-if="p.submissionCount != null" size="small"
                          :type="p.completed ? 'success' : 'info'">
                          {{ p.submissionCount === 0 ? '无有效提交' : `${p.submissionCount} 次提交 · ${p.completed ? '已完成' : '未完成'}` }}
                        </el-tag>
                        <span
                          class="ai-problem-score"
                          :style="{ color: aiScoreColor(Math.round((p.score / p.fullScore) * 100)) }"
                        >
                          {{ p.score }}/{{ p.fullScore }}
                        </span>
                      </div>
                      <div v-if="p.submissionCount !== 0" class="ai-problem-body">
                        <div class="ai-problem-row">
                          <span class="ai-problem-label">代码风格：</span>
                          <span>{{ p.codeStyle }}</span>
                        </div>
                        <div class="ai-problem-row">
                          <span class="ai-problem-label">算法思路：</span>
                          <span>{{ p.algorithmUsed }}</span>
                        </div>
                        <div class="ai-problem-row">
                          <span class="ai-problem-label">错误分析：</span>
                          <span>{{ p.errorAnalysis }}</span>
                        </div>
                        <div class="ai-problem-row">
                          <span class="ai-problem-label">改进建议：</span>
                          <span>{{ p.improvement }}</span>
                        </div>
                      </div>
                    </div>
                  </div>
                </div>

                <div class="ai-detail-section">
                  <div class="ai-detail-title">知识点掌握总结</div>
                  <div class="ai-detail-text">{{ aiDetailCache.get(item.userId)!.knowledgeSummary }}</div>
                </div>

                <div class="ai-detail-section">
                  <div class="ai-detail-title">教学建议</div>
                  <div class="ai-detail-text">{{ aiDetailCache.get(item.userId)!.teachingAdvice }}</div>
                </div>

                <div v-if="aiDetailCache.get(item.userId)!.model" class="ai-detail-foot">
                  模型：{{ aiDetailCache.get(item.userId)!.model }}
                  <span v-if="aiDetailCache.get(item.userId)!.tokensUsed">
                    · 消耗约 {{ aiDetailCache.get(item.userId)!.tokensUsed }} tokens
                  </span>
                </div>
              </div>
              <div v-else class="ai-detail-empty">
                该学生暂未生成分析报告，点击上方「生成分析」按钮开始生成
              </div>
            </div>
          </div>
        </div>
      </div>
    </el-dialog>
    <ContestSubmissionsDialog ref="aiSubmissions" />
  </div>
</template>

<style scoped>
.ai-class-summary {
  margin: 0 0 16px;
  padding: 14px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
}
.ai-summary-text {
  margin-top: 10px;
  white-space: pre-wrap;
  line-height: 1.65;
}

.ranking-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.ranking-actions {
  display: flex;
  gap: 8px;
}

.ranking-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ranking-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
}

.generated-at {
  color: var(--oj-text-muted);
  font-size: 13px;
}

.view-switch {
  display: flex;
  align-items: center;
  gap: 8px 12px;
  margin-top: 14px;
  flex-wrap: wrap;
}

.ranking-display-settings {
  margin-inline-start: auto;
}

.clazz-filter {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 12px;
  flex-wrap: wrap;
}

.clazz-filter-label {
  color: var(--oj-text-secondary);
  font-size: 13px;
}

.teacher-tag {
  margin-inline-start: 6px;
}

.clazz-select {
  width: 220px;
  max-width: 100%;
}

.group-select {
  width: 160px;
  max-width: 100%;
}

.clazz-filter-count {
  color: var(--oj-text-muted);
  font-size: 12.5px;
}

.problem-select {
  width: 260px;
  max-width: 100%;
}

.table-card {
  margin-top: 16px;
}

.single-title {
  margin-bottom: 10px;
  font-size: 14px;
  font-weight: 600;
  color: var(--oj-text);
}

.freeze-bar {
  margin-top: 16px;
}

.freeze-bar-sub {
  font-size: 13px;
  color: var(--el-color-warning-dark-2);
}

.frozen-card {
  padding: 24px 0;
}

.frozen-icon {
  font-size: 48px;
  line-height: 1;
  color: var(--oj-text-muted);
}

.frozen-text {
  color: var(--oj-text-muted);
  font-size: 15px;
}

.problem-header {
  font-weight: 700;
}

.cell {
  display: inline-flex;
  flex-direction: column;
  align-items: center;
  line-height: 1.15;
}

.cell-link {
  display: inline-block;
}
.cell-link:hover .cell-score {
  text-decoration: underline;
  text-underline-offset: 2px;
}

.cell-score {
  font-weight: 700;
  font-size: 15px;
}

.cell-time {
  font-size: 11px;
  color: var(--oj-text-muted);
  white-space: nowrap;
}

.cell-ac .cell-score {
  color: var(--oj-success);
}

/* 一血（每题第一个 AC 的人）：铺满整个表格单元格的浅绿底色。
 *
 * `.cell` 本身是 inline-flex（只包住文字），直接给它背景只有文字那块。
 * 所以改用 :deep 选中所在列（第 idx 题对应第 idx+1 个题目列）的 td，
 * 让底色铺满整格；再给整格内容加轻微绿意。 */
:deep(.el-table td.is-first-ac) {
  background-color: #d4f4dd !important;
}

/* hover 时也保持绿底（el-table 默认 hover 会盖掉 td 背景） */
:deep(.el-table__body tr:hover > td.is-first-ac) {
  background-color: #c6efd2 !important;
}

.cell-first-ac .cell-score {
  font-weight: 700;
}

.cell-wa .cell-score {
  color: var(--oj-danger);
}

.cell-none .cell-score {
  color: var(--oj-text-muted);
}

.oj-num {
  font-variant-numeric: tabular-nums;
}

.muted {
  color: var(--oj-text-muted);
}

.ranking-total-table {
  font-size: 14px;
}

.ranking-total-table .cell-score {
  font-size: 16px;
}

.ranking-total-table .cell-time {
  font-size: 12px;
}

.ranking-total-score {
  font-size: 16px;
  font-weight: 600;
}

.ranking-user-link {
  color: var(--el-color-primary);
  font-weight: 500;
}
.ranking-user-link:hover {
  text-decoration: underline;
}

.empty-line {
  padding: 24px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}

/* AI 分析弹窗 */
.ai-dialog-body {
  max-height: 70vh;
  overflow-y: auto;
}

.ai-toolbar {
  margin-bottom: 16px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--oj-border);
}

.ai-filter-row {
  display: flex;
  gap: 10px;
  align-items: center;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.ai-filter-select {
  width: 200px;
}

.ai-filter-student {
  width: 220px;
}

.ai-stats {
  color: var(--oj-text-muted);
  font-size: 13px;
}

.ai-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ai-empty {
  padding: 40px 0;
}

.ai-list-item {
  border: 1px solid var(--oj-border);
  border-radius: 8px;
  cursor: pointer;
  transition: border-color 0.2s, background-color 0.2s;
  overflow: hidden;
}

.ai-list-item:hover {
  border-color: var(--oj-accent);
}

.ai-list-item.is-expanded {
  border-color: var(--oj-accent);
  background-color: var(--oj-card-bg);
}

.ai-row-main {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 12px 16px;
}

.ai-rank {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background: var(--oj-bg-hover);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.ai-rank-num {
  font-family: var(--oj-font-serif);
  font-size: 15px;
  font-weight: 600;
  color: var(--oj-text);
}

.ai-user-info {
  flex: 1;
  min-width: 0;
}

.ai-user-name {
  font-size: 14.5px;
  font-weight: 500;
  color: var(--oj-text);
}

.ai-user-clazz {
  margin-left: 8px;
  font-size: 12px;
  color: var(--oj-text-muted);
  font-weight: normal;
}

.ai-user-score {
  font-size: 12.5px;
  color: var(--oj-text-muted);
  margin-top: 2px;
}

.ai-status {
  flex-shrink: 0;
}

.ai-score-badge {
  display: flex;
  align-items: baseline;
  gap: 2px;
  flex-shrink: 0;
  min-width: 56px;
  justify-content: flex-end;
}

.ai-score-num {
  font-family: var(--oj-font-serif);
  font-size: 22px;
  font-weight: 700;
}

.ai-score-label {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.ai-expand-icon {
  flex-shrink: 0;
  color: var(--oj-text-muted);
  transition: transform 0.2s;
}

.ai-expand-icon.is-rotated {
  transform: rotate(180deg);
}

.ai-row-detail {
  padding: 0 16px 16px 66px;
  border-top: 1px dashed var(--oj-border);
  margin-top: -1px;
}

.ai-detail-loading {
  padding: 24px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.ai-detail-empty {
  padding: 20px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.ai-detail-content {
  padding-top: 14px;
}

.ai-detail-section {
  margin-bottom: 16px;
}

.ai-detail-section:last-of-type {
  margin-bottom: 12px;
}

.ai-detail-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--oj-text);
  margin-bottom: 8px;
  padding-left: 8px;
  border-left: 3px solid var(--oj-accent);
}

.ai-detail-text {
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--oj-text);
  white-space: pre-wrap;
  word-break: break-word;
}

.ai-problem-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ai-problem-item {
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  padding: 10px 14px;
  background-color: var(--oj-bg-hover);
}

.ai-problem-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}

.ai-problem-letter {
  width: 24px;
  height: 24px;
  border-radius: 4px;
  background: var(--oj-accent);
  color: white;
  font-size: 13px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.ai-problem-name {
  flex: 1;
  font-size: 13.5px;
  font-weight: 500;
  color: var(--oj-text);
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-problem-score {
  font-family: var(--oj-font-serif);
  font-size: 14px;
  font-weight: 600;
  flex-shrink: 0;
}

.ai-problem-body {
  font-size: 13px;
  line-height: 1.6;
  color: var(--oj-text);
}

.ai-problem-row {
  margin-bottom: 4px;
}

.ai-problem-row:last-child {
  margin-bottom: 0;
}

.ai-problem-label {
  color: var(--oj-text-muted);
  font-weight: 500;
}

.ai-detail-foot {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed var(--oj-border);
  font-size: 12px;
  color: var(--oj-text-muted);
  text-align: right;
}
.compact-scores { display: grid; grid-template-columns: repeat(auto-fill, minmax(61px, 1fr)); gap: 6px; margin-top: 12px; }
.compact-score { padding: 4px 1px 7px; display: flex; flex-direction: column; align-items: center; background: var(--el-fill-color-light); border-radius: 6px; line-height: 1.35; min-width: 0; overflow-wrap: anywhere; }
.compact-score.cell-first-ac { background: color-mix(in srgb, var(--oj-success) 13%, var(--el-bg-color)); }
.compact-score .cell-score { font-size: 13px; padding: 3px 0; }
.compact-score a { width: 100%; text-align: center; }
.score-problem { font-size: 12px; color: var(--oj-text-secondary); padding: 3px 0; }
@media (max-width: 820px) {
  .contest-ranking :deep(.el-card__body) { padding: 14px; }
  .ranking-header, .ranking-title-row, .ranking-actions { flex-wrap: wrap; gap: 8px; }
  .ranking-actions .el-button { margin: 0; }
  .ranking-actions { justify-content: flex-start; }
  .ranking-title-row .generated-at { font-size: 12px; }
  .clazz-filter { display: grid; grid-template-columns: auto minmax(0, 1fr); }
  .clazz-select, .group-select, .problem-select { width: 100%; min-width: 0; }
  .clazz-filter-count { grid-column: 1 / -1; }
  .single-title { overflow-wrap: anywhere; }
}
</style>
