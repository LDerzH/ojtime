<script setup lang="ts">
/**
 * OJTime Contest P2 —— 赛后成绩分析与个人报告面板。
 *
 * 直接基于现有 GET /api/contests/{id}/ranking 数据在前端聚合计算：
 * - 4 个核心 KPI（参赛人数、均分/中位数、满分/最高分、总提交与通过率）
 * - 个人成绩报告（学生自动看自己；教师可下拉切换任意学生）
 * - 每题通过率 / 均分 / 尝试人数 / 首杀 / 赛后补交统计
 * - 得分/过题分布（纯 CSS 横向条形图，兼容 Win7 + Chrome 109 与深色模式）
 * - 班级整体对比 + CSV 导出
 */
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import { getContestRanking } from '@/api/contest'
import RecordDetailDialog from '@/components/contest/RecordDetailDialog.vue'
import type {
  ContestDetailVO,
  RankingCellVO,
  RankingProblemVO,
  RankingRowVO,
  RankingVO,
} from '@/types/api'
import { contestRuleLabel, formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'

const props = defineProps<{
  contest: ContestDetailVO
  active: boolean
  isStaff: boolean
}>()

const router = useRouter()
const userStore = useUserStore()

const loading = ref(false)
const loaded = ref(false)
const ranking = ref<RankingVO | null>(null)
const errorMsg = ref('')
const selectedStudentId = ref<number | null>(null)
const detailRef = ref<InstanceType<typeof RecordDetailDialog> | null>(null)

const isAcm = computed(() => (ranking.value?.rule || props.contest.rule || '').toUpperCase() === 'ACM')
const studentRows = computed<RankingRowVO[]>(() => (ranking.value?.rows ?? []).filter((r) => !r.teacher))
const problems = computed<RankingProblemVO[]>(() =>
  [...(ranking.value?.problems ?? [])].sort((a, b) => a.displayOrder - b.displayOrder),
)
const totalFullScore = computed(() => problems.value.reduce((acc, p) => acc + (p.score || 0), 0))

function problemLetter(idx: number, order: number): string {
  return idx >= 0 && idx < 26 ? String.fromCharCode(65 + idx) : String(order)
}

function cellOf(row: RankingRowVO, problemId: number): RankingCellVO | undefined {
  return row.cells.find((c) => c.problemId === problemId)
}

function isCellPassed(cell: RankingCellVO | undefined, fullScore: number): boolean {
  if (!cell) return false
  if (cell.solved === true) return true
  if (!isAcm.value && fullScore > 0 && (cell.earnedScore ?? cell.score ?? 0) >= fullScore) return true
  return false
}

function cellScore(cell: RankingCellVO | undefined): number {
  if (!cell) return 0
  return cell.earnedScore ?? cell.score ?? 0
}

function displayName(r: RankingRowVO): string {
  const base = r.realname ? `${r.realname} (${r.username})` : r.username
  return r.cultureClass ? `${base} · ${r.cultureClass}` : base
}

const unfinishedRows = computed(() =>
  studentRows.value.filter((r) =>
    problems.value.every((p) => (cellOf(r, p.problemId)?.attempts ?? 0) === 0),
  ),
)

async function copyUnfinishedList() {
  if (!unfinishedRows.value.length) return
  const lines = unfinishedRows.value.map((r) => {
    const name = r.realname || r.username
    const cls = [r.cultureClass, r.clazzName].filter(Boolean).join(' / ')
    return cls ? `${name}（${cls}）` : name
  })
  const text = lines.join('\n')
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
    ElMessage.success(`已复制 ${lines.length} 人未交名单`)
  } catch {
    ElMessage.warning('复制失败，请检查浏览器剪贴板权限')
  }
}

// ---- KPI 指标 ----
const kpis = computed(() => {
  const rows = studentRows.value
  const n = rows.length
  const totalProbCount = problems.value.length
  let activeCount = 0
  let totalSubmissions = 0
  let totalPassedPairs = 0
  let fullCount = 0
  const values: number[] = []

  for (const r of rows) {
    let userSub = 0
    for (const p of problems.value) {
      const c = cellOf(r, p.problemId)
      const att = c?.attempts ?? 0
      userSub += att
      if (isCellPassed(c, p.score)) totalPassedPairs++
    }
    if (userSub > 0) activeCount++
    totalSubmissions += userSub
    const v = isAcm.value ? r.solvedCount : r.totalScore
    values.push(v)
    if (isAcm.value ? (totalProbCount > 0 && r.solvedCount >= totalProbCount) : (totalFullScore.value > 0 && r.totalScore >= totalFullScore.value)) {
      fullCount++
    }
  }

  values.sort((a, b) => a - b)
  const avg = n > 0 ? values.reduce((a, b) => a + b, 0) / n : 0
  const median = n === 0 ? 0 : (n % 2 === 1 ? values[(n - 1) / 2] : (values[n / 2 - 1] + values[n / 2]) / 2)
  const maxVal = n > 0 ? values[n - 1] : 0
  const overallPassRate = n > 0 && totalProbCount > 0 ? (totalPassedPairs / (n * totalProbCount)) * 100 : 0

  return {
    n,
    activeCount,
    avg: avg.toFixed(1),
    median: median.toFixed(1),
    maxVal,
    fullCount,
    totalSubmissions,
    overallPassRate: overallPassRate.toFixed(1),
  }
})

// ---- 每题统计 ----
interface ProblemStat {
  problemId: number
  letter: string
  pid: string
  title: string
  fullScore: number
  passedCount: number
  passRate: number
  avgScore: number
  attemptedUsers: number
  totalSubmissions: number
  firstAcText: string
  afterImproved: number
}

const problemStats = computed<ProblemStat[]>(() => {
  const rows = studentRows.value
  const n = rows.length
  return problems.value.map((p, idx) => {
    let passedCount = 0
    let attemptedUsers = 0
    let totalSubmissions = 0
    let scoreSum = 0
    let afterImproved = 0

    for (const r of rows) {
      const c = cellOf(r, p.problemId)
      if (!c) continue
      if (c.attempts > 0) attemptedUsers++
      totalSubmissions += c.attempts ?? 0
      scoreSum += cellScore(c)
      if (isCellPassed(c, p.score)) passedCount++
      if (c.afterContestScore != null && c.afterContestScore > cellScore(c)) afterImproved++
    }

    const firstAcUid = p.studentFirstAcUserId ?? p.firstAcUserId
    let firstAcText = '—'
    if (firstAcUid != null) {
      const u = rows.find((r) => r.userId === firstAcUid)
      const acMin = u ? cellOf(u, p.problemId)?.lastAcMinutes ?? cellOf(u, p.problemId)?.solvedMinutes : null
      firstAcText = u ? `${u.realname || u.username}${acMin != null ? ` (${acMin}m)` : ''}` : `#${firstAcUid}`
    }

    return {
      problemId: p.problemId,
      letter: problemLetter(idx, p.displayOrder),
      pid: p.pid,
      title: p.title,
      fullScore: p.score,
      passedCount,
      passRate: n > 0 ? Math.round((passedCount / n) * 1000) / 10 : 0,
      avgScore: n > 0 ? Math.round((scoreSum / n) * 10) / 10 : 0,
      attemptedUsers,
      totalSubmissions,
      firstAcText,
      afterImproved,
    }
  })
})

const problemStatMap = computed(() => new Map(problemStats.value.map((s) => [s.problemId, s])))

// ---- 个人报告 ----
const activeReportRow = computed<RankingRowVO | null>(() => {
  const rows = studentRows.value
  if (!rows.length) return null
  if (props.isStaff) {
    if (selectedStudentId.value != null) {
      return rows.find((r) => r.userId === selectedStudentId.value) ?? rows[0]
    }
    return rows[0]
  }
  const myId = userStore.userInfo?.id
  return rows.find((r) => r.userId === myId) ?? null
})

const activeReportSummary = computed(() => {
  const r = activeReportRow.value
  if (!r) return null
  const n = studentRows.value.length
  const idx = studentRows.value.findIndex((x) => x.userId === r.userId)
  const rankNum = idx >= 0 ? idx + 1 : r.rank
  const beatPct = n > 1 ? Math.round(((n - rankNum) / (n - 1)) * 100) : 100
  const myVal = isAcm.value ? r.solvedCount : r.totalScore
  const diff = myVal - Number(kpis.value.avg)
  return {
    rankNum,
    totalUsers: n,
    beatPct,
    myVal,
    diffText: `${diff >= 0 ? '+' : ''}${diff.toFixed(1)}`,
    diffPositive: diff >= 0,
  }
})

interface PersonalProbRow {
  problemId: number
  letter: string
  pid: string
  title: string
  fullScore: number
  myScoreText: string
  passed: boolean
  avgCompare: string
  attempts: number
  acMinutesText: string
  recordId: number | null
}

const personalProbRows = computed<PersonalProbRow[]>(() => {
  const r = activeReportRow.value
  if (!r) return []
  return problems.value.map((p, idx) => {
    const c = cellOf(r, p.problemId)
    const stat = problemStatMap.value.get(p.problemId)
    const passed = isCellPassed(c, p.score)
    let myScoreText = '未提交'
    if (c && (c.attempts > 0 || c.earnedScore != null || c.solved != null)) {
      myScoreText = isAcm.value
        ? (passed ? 'AC' : `未通过 (-${c.attempts})`)
        : `${cellScore(c)} / ${p.score}`
    }
    const acMin = c?.lastAcMinutes ?? c?.solvedMinutes
    return {
      problemId: p.problemId,
      letter: problemLetter(idx, p.displayOrder),
      pid: p.pid,
      title: p.title,
      fullScore: p.score,
      myScoreText,
      passed,
      avgCompare: isAcm.value
        ? `通过率 ${stat?.passRate ?? 0}%`
        : `均分 ${stat?.avgScore ?? 0} / ${p.score}`,
      attempts: c?.attempts ?? 0,
      acMinutesText: passed && acMin != null ? `${acMin} min` : '—',
      recordId: c?.lastAcId ?? c?.lastSubmitId ?? c?.afterContestRecordId ?? null,
    }
  })
})

// ---- 得分 / 过题分布 ----
interface DistBucket {
  label: string
  count: number
  pct: number
  barClass: string
}

const distribution = computed<DistBucket[]>(() => {
  const rows = studentRows.value
  const n = rows.length
  if (isAcm.value) {
    const maxP = problems.value.length
    const buckets: DistBucket[] = []
    for (let k = maxP; k >= 0; k--) {
      const count = rows.filter((r) => r.solvedCount === k).length
      buckets.push({
        label: `${k} 题`,
        count,
        pct: n > 0 ? Math.round((count / n) * 1000) / 10 : 0,
        barClass: k === maxP && maxP > 0 ? 'bar-success' : k > 0 ? 'bar-primary' : 'bar-muted',
      })
    }
    return buckets
  }
  const full = totalFullScore.value || 100
  const defs = [
    { label: '满分 (100%)', barClass: 'bar-success', match: (s: number) => s >= full },
    { label: '优秀 (80%–99%)', barClass: 'bar-primary', match: (s: number) => s < full && s >= full * 0.8 },
    { label: '良好 (60%–79%)', barClass: 'bar-info', match: (s: number) => s < full * 0.8 && s >= full * 0.6 },
    { label: '部分分 (1%–59%)', barClass: 'bar-warning', match: (s: number) => s > 0 && s < full * 0.6 },
    { label: '0 分', barClass: 'bar-muted', match: (s: number) => s <= 0 },
  ]
  return defs.map((d) => {
    const count = rows.filter((r) => d.match(r.totalScore)).length
    return {
      label: d.label,
      count,
      pct: n > 0 ? Math.round((count / n) * 1000) / 10 : 0,
      barClass: d.barClass,
    }
  })
})

// ---- 班级整体对比 ----
interface ClassStat {
  clazzName: string
  count: number
  avgVal: number
  maxVal: number
  fullCount: number
  passRate: number
}

const hasClassData = computed(() => studentRows.value.some((r) => !!r.clazzName))

const classStats = computed<ClassStat[]>(() => {
  const map = new Map<string, RankingRowVO[]>()
  for (const r of studentRows.value) {
    const key = r.clazzName || '未分班'
    const list = map.get(key) ?? []
    list.push(r)
    map.set(key, list)
  }
  const totalProb = problems.value.length
  const fullScore = totalFullScore.value
  const out: ClassStat[] = []
  for (const [clazzName, list] of map.entries()) {
    const count = list.length
    const vals = list.map((r) => (isAcm.value ? r.solvedCount : r.totalScore))
    const avgVal = vals.reduce((a, b) => a + b, 0) / count
    const maxVal = Math.max(...vals)
    const fullCount = list.filter((r) =>
      isAcm.value ? totalProb > 0 && r.solvedCount >= totalProb : fullScore > 0 && r.totalScore >= fullScore,
    ).length
    let passedPairs = 0
    for (const r of list) {
      for (const p of problems.value) {
        if (isCellPassed(cellOf(r, p.problemId), p.score)) passedPairs++
      }
    }
    const passRate = totalProb > 0 ? (passedPairs / (count * totalProb)) * 100 : 0
    out.push({
      clazzName,
      count,
      avgVal: Math.round(avgVal * 10) / 10,
      maxVal,
      fullCount,
      passRate: Math.round(passRate * 10) / 10,
    })
  }
  out.sort((a, b) => b.avgVal - a.avgVal)
  return out
})

function exportCsv() {
  const rows = studentRows.value
  if (!rows.length) return
  const probHeaders = problems.value.map((p, i) => `${problemLetter(i, p.displayOrder)}(${p.pid})`)
  const header = ['排名', '用户名', '姓名', '文化课班级', '教学班', isAcm.value ? '过题数' : '总分', '罚时', ...probHeaders]
  const data = rows.map((r) => [
    r.rank,
    r.username,
    r.realname || '',
    r.cultureClass || '',
    r.clazzName || '',
    isAcm.value ? r.solvedCount : r.totalScore,
    r.penalty,
    ...problems.value.map((p) => {
      const c = cellOf(r, p.problemId)
      if (!c) return ''
      return isAcm.value ? (c.solved ? 'AC' : `-${c.attempts}`) : cellScore(c)
    }),
  ])
  const csv = [header, ...data]
    .map((line) => line.map((v) => `"${String(v).replace(/"/g, '""')}"`).join(','))
    .join('\n')
  const blob = new Blob(['\uFEFF' + csv], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `contest-${props.contest.id}-analytics.csv`
  a.click()
  URL.revokeObjectURL(url)
}

async function load(force = false) {
  if (!props.contest?.id) return
  if (loaded.value && !force) return
  loading.value = true
  errorMsg.value = ''
  try {
    ranking.value = await getContestRanking(props.contest.id)
    loaded.value = true
    if (props.isStaff && selectedStudentId.value == null && studentRows.value.length > 0) {
      selectedStudentId.value = studentRows.value[0].userId
    }
  } catch {
    errorMsg.value = '暂无法加载成绩分析数据（可能榜单未开放或权限不足）。'
  } finally {
    loading.value = false
  }
}

watch(
  () => [props.contest.id, props.active] as const,
  ([, isActive]) => {
    if (isActive) void load()
  },
  { immediate: true },
)
</script>

<template>
  <div class="analytics-panel" v-loading="loading">
    <div class="analytics-head">
      <div class="analytics-meta">
        <el-tag size="small" effect="plain">{{ contestRuleLabel(ranking?.rule || contest.rule) }}</el-tag>
        <span v-if="ranking?.generatedAt" class="meta-text">
          统计更新：{{ formatDateTime(ranking.generatedAt) }}
        </span>
      </div>
      <div class="analytics-actions">
        <el-button size="small" @click="load(true)">刷新</el-button>
        <el-button v-if="isStaff" size="small" :disabled="!unfinishedRows.length" @click="copyUnfinishedList">
          复制未交名单 ({{ unfinishedRows.length }})
        </el-button>
        <el-button size="small" :disabled="!studentRows.length" @click="exportCsv">导出分析 CSV</el-button>
        <el-button size="small" type="primary" plain @click="router.push(`/contests/${contest.id}/ranking`)">
          完整榜单
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="errorMsg"
      type="warning"
      :closable="false"
      show-icon
      :title="errorMsg"
    />
    <el-alert
      v-else-if="ranking?.frozen && !isStaff"
      type="info"
      :closable="false"
      show-icon
      title="榜单封榜/隐藏中，比赛结束后将自动展示完整成绩分析"
    />
    <template v-else-if="ranking">
      <!-- 4 个 KPI 卡片 -->
      <div class="kpi-grid">
        <div class="kpi-card">
          <div class="kpi-label">参赛选手</div>
          <div class="kpi-value oj-num">{{ kpis.n }}</div>
          <div class="kpi-sub">有效提交 {{ kpis.activeCount }} 人</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-label">{{ isAcm ? '平均过题 / 中位数' : '平均分 / 中位数' }}</div>
          <div class="kpi-value oj-num">{{ kpis.avg }}</div>
          <div class="kpi-sub">中位数 {{ kpis.median }}{{ isAcm ? ' 题' : ' 分' }}</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-label">{{ isAcm ? '全 AC 人数' : '满分人数' }}</div>
          <div class="kpi-value oj-num">{{ kpis.fullCount }}</div>
          <div class="kpi-sub">最高 {{ kpis.maxVal }}{{ isAcm ? ' 题' : ` / ${totalFullScore} 分` }}</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-label">总体通过率</div>
          <div class="kpi-value oj-num">{{ kpis.overallPassRate }}%</div>
          <div class="kpi-sub">累计提交 {{ kpis.totalSubmissions }} 次</div>
        </div>
      </div>

      <!-- 个人成绩报告 -->
      <section v-if="activeReportRow && activeReportSummary" class="report-card">
        <div class="section-head">
          <h4 class="sub-title">个人成绩报告</h4>
          <el-select
            v-if="isStaff"
            v-model="selectedStudentId"
            size="small"
            filterable
            class="student-select"
            placeholder="选择选手"
          >
            <el-option
              v-for="r in studentRows"
              :key="r.userId"
              :value="r.userId"
              :label="`#${r.rank} ${displayName(r)}`"
            />
          </el-select>
        </div>

        <div class="personal-summary">
          <div class="ps-item">
            <span class="ps-label">选手</span>
            <strong>{{ displayName(activeReportRow) }}</strong>
          </div>
          <div class="ps-item">
            <span class="ps-label">排名</span>
            <strong class="oj-num">第 {{ activeReportSummary.rankNum }} / {{ activeReportSummary.totalUsers }} 名</strong>
            <span class="ps-hint">超越 {{ activeReportSummary.beatPct }}% 选手</span>
          </div>
          <div class="ps-item">
            <span class="ps-label">{{ isAcm ? '过题数' : '总分' }}</span>
            <strong class="oj-num">{{ activeReportSummary.myVal }}{{ isAcm ? ' 题' : ` / ${totalFullScore}` }}</strong>
            <span :class="['ps-hint', activeReportSummary.diffPositive ? 'is-pos' : 'is-neg']">
              较均分 {{ activeReportSummary.diffText }}
            </span>
          </div>
        </div>

        <el-table :data="personalProbRows" size="small" stripe>
          <el-table-column label="题号" width="115">
            <template #default="{ row }">
              <strong class="oj-num">{{ row.letter }}</strong>
              <span class="pid-muted"> #{{ row.pid }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="title" label="题目" min-width="180" show-overflow-tooltip />
          <!-- @vue-generic {PersonalProbRow} -->
          <el-table-column label="个人成绩" width="120" align="center">
            <template #default="{ row }">
              <el-tag :type="row.passed ? 'success' : row.attempts > 0 ? 'warning' : 'info'" size="small" effect="plain">
                {{ row.myScoreText }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="avgCompare" label="全场对比" width="140" align="center" />
          <el-table-column prop="attempts" label="提交次数" width="85" align="center" />
          <el-table-column prop="acMinutesText" label="首次 AC 用时" width="110" align="center" />
          <!-- @vue-generic {PersonalProbRow} -->
          <el-table-column label="操作" width="90" align="center">
            <template #default="{ row }">
              <el-button
                v-if="row.recordId != null"
                size="small"
                text
                type="primary"
                @click="detailRef?.open(row.recordId)"
              >
                看代码
              </el-button>
              <span v-else class="pid-muted">—</span>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <!-- 每题统计 -->
      <section class="analytics-section">
        <h4 class="sub-title">每题通过率与得分统计</h4>
        <el-table :data="problemStats" size="small" stripe empty-text="暂无题目数据">
          <el-table-column label="题号" width="115">
            <template #default="{ row }">
              <strong class="oj-num">{{ row.letter }}</strong>
              <span class="pid-muted"> #{{ row.pid }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="title" label="题目" min-width="180" show-overflow-tooltip />
          <el-table-column prop="fullScore" label="满分" width="70" align="right" />
          <el-table-column prop="passedCount" label="通过人数" width="85" align="center" />
          <!-- @vue-generic {ProblemStat} -->
          <el-table-column label="通过率" width="150">
            <template #default="{ row }">
              <el-progress
                :percentage="Math.min(100, row.passRate)"
                :stroke-width="8"
                :status="row.passRate >= 60 ? 'success' : row.passRate >= 30 ? 'warning' : undefined"
              />
            </template>
          </el-table-column>
          <el-table-column v-if="!isAcm" prop="avgScore" label="平均分" width="85" align="right" />
          <el-table-column prop="attemptedUsers" label="尝试人数" width="85" align="center" />
          <el-table-column prop="totalSubmissions" label="总提交" width="80" align="center" />
          <el-table-column prop="firstAcText" label="首杀 (First AC)" min-width="135" show-overflow-tooltip />
          <el-table-column v-if="!isAcm" prop="afterImproved" label="赛后补交↑" width="90" align="center" />
        </el-table>
      </section>

      <!-- 得分分布 -->
      <section class="analytics-section">
        <h4 class="sub-title">{{ isAcm ? '过题数分布' : '得分分布' }}</h4>
        <div class="dist-list">
          <div v-for="b in distribution" :key="b.label" class="dist-row">
            <span class="dist-label">{{ b.label }}</span>
            <div class="dist-track">
              <div class="dist-fill" :class="b.barClass" :style="{ width: `${b.pct}%` }" />
            </div>
            <span class="dist-val oj-num">{{ b.count }} 人 ({{ b.pct }}%)</span>
          </div>
        </div>
      </section>

      <!-- 班级整体对比 -->
      <section v-if="hasClassData" class="analytics-section">
        <h4 class="sub-title">班级整体对比</h4>
        <el-table :data="classStats" size="small" stripe>
          <el-table-column prop="clazzName" label="班级" min-width="160" />
          <el-table-column prop="count" label="参赛人数" width="90" align="center" />
          <el-table-column prop="avgVal" :label="isAcm ? '平均过题' : '平均分'" width="100" align="right" />
          <el-table-column prop="maxVal" :label="isAcm ? '最高过题' : '最高分'" width="100" align="right" />
          <el-table-column prop="fullCount" :label="isAcm ? '全 AC' : '满分人数'" width="90" align="center" />
          <!-- @vue-generic {ClassStat} -->
          <el-table-column label="平均通过率" width="150">
            <template #default="{ row }">
              <el-progress :percentage="Math.min(100, row.passRate)" :stroke-width="8" />
            </template>
          </el-table-column>
        </el-table>
      </section>
    </template>

    <RecordDetailDialog ref="detailRef" />
  </div>
</template>

<style scoped>
.analytics-panel { min-height: 200px; }
.analytics-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 16px;
}
.analytics-meta { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.meta-text { font-size: 13px; color: var(--oj-text-muted); }
.analytics-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 18px;
}
@media (max-width: 900px) {
  .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
.kpi-card {
  padding: 14px 16px;
  border: 1px solid var(--oj-border);
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
}
.kpi-label { font-size: 12px; color: var(--oj-text-muted); margin-bottom: 4px; }
.kpi-value { font-size: 26px; font-weight: 700; line-height: 1.2; color: var(--oj-text); }
.kpi-sub { font-size: 12px; color: var(--oj-text-muted); margin-top: 4px; }

.report-card,
.analytics-section {
  margin-top: 20px;
}
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}
.sub-title { margin: 0 0 10px; font-size: 14px; font-weight: 600; }
.section-head .sub-title { margin: 0; }
.student-select { width: 240px; }

.personal-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 20px;
  padding: 12px 16px;
  margin-bottom: 12px;
  border: 1px solid var(--oj-border);
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
}
.ps-item { display: flex; align-items: baseline; gap: 8px; flex-wrap: wrap; }
.ps-label { font-size: 12px; color: var(--oj-text-muted); }
.ps-hint { font-size: 12px; color: var(--oj-text-muted); }
.ps-hint.is-pos { color: var(--el-color-success); }
.ps-hint.is-neg { color: var(--el-color-warning); }
.pid-muted { color: var(--oj-text-muted); font-size: 12px; }

.dist-list { display: flex; flex-direction: column; gap: 10px; }
.dist-row { display: flex; align-items: center; gap: 12px; }
.dist-label { flex: 0 0 120px; font-size: 13px; color: var(--oj-text); }
.dist-track {
  flex: 1 1 auto;
  height: 16px;
  border-radius: 999px;
  background: var(--el-fill-color);
  overflow: hidden;
}
.dist-fill { height: 100%; border-radius: 999px; transition: width 0.25s ease; }
.dist-fill.bar-success { background: var(--el-color-success); }
.dist-fill.bar-primary { background: var(--el-color-primary); }
.dist-fill.bar-info { background: #3b82f6; }
.dist-fill.bar-warning { background: var(--el-color-warning); }
.dist-fill.bar-muted { background: var(--el-color-info-light-5); }
.dist-val { flex: 0 0 110px; font-size: 12px; color: var(--oj-text-muted); text-align: right; }
</style>
