<script setup lang="ts">
/**
 * 题目 360 档案（信息架构重构二期 A 批，路由 /admin/problem-360/:id）。
 *
 * 纯前端聚合页：以题为中心，把题面身份 / 测试数据 / checker 套件 / 附件 /
 * 题解 / 提交统计 / 讨论汇总到一页。后端零改动，全部走现成只读 GET 接口，
 * 不做任何写操作。
 *
 * 权限策略：路由沿用题目管理的 problem.create 权限点；页面内各数据块独立加载、
 * 独立 try/catch，无权限或接口失败的整块隐藏，绝不弹错、不留报错卡片。
 * 题解、讨论为公开只读接口，不做前端门禁（403/失败时同样整块隐藏）。
 *
 * 性能约定（二期 A 批返工）：
 * - 题目管理跳转时路由 query 带 pid，本页直接用 query.pid 调一次题面详情，
 *   不翻列表；query 缺失时才走最多 3 页的兜底解析，仍失败则明确提示。
 * - 首屏各数据块通过 Promise.allSettled 并行、独立容错；状态分布默认不请求，
 *   用户手动展开时才按状态并行计数。
 */
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  downloadProblemAttachment,
  getProblemByPid,
  getProblemChecker,
  getProblemData,
  getProblemGrader,
  getProblemInteractor,
  getProblemScorer,
  listProblemAttachments,
} from '@/api/problem'
import { resolveProblemListItemFallback, getProblemReferences } from '@/api/problem360'
import { listSolutions } from '@/api/solution'
import { listRecords } from '@/api/record'
import { categoryLabel, listDiscussions } from '@/api/discussion'
import { formatDateTime, formatMemoryKb, formatTimeMs } from '@/utils/format'
import { statusLabel, statusTagType } from '@/utils/judge'
import RLink from '@/components/RLink.vue'
import type {
  DiscussionListItemVO,
  ProblemAttachmentVO,
  ProblemCheckerVO,
  ProblemDataVO,
  ProblemReferenceVO,
  ProblemVO,
  RecordDetailVO,
  SolutionListItemVO,
} from '@/types/api'

const route = useRoute()
const userStore = useUserStore()

/** 目标题目数字主键（路由参数） */
const problemId = computed(() => Number(route.params.id))

/** 路由 query 携带的展示编号（题目管理跳转时必带）；缺失才走兜底翻页 */
const queryPid = computed(() => {
  const raw = route.query.pid
  return typeof raw === 'string' && raw.trim() ? raw.trim() : ''
})

/** 与题目管理路由同一权限点；后端数据类接口另有 requireStaff 兜底 */
const canProblem = computed(() => userStore.can('problem.create'))

// ---------------- 1. 身份卡（题面详情；query 无 pid 时 3 页兜底解析） ----------------
const identityLoading = ref(false)
const identityVisible = ref(false)
/** 兜底解析也找不到题目：页面给出明确入口提示，不再无限翻页 */
const identityMissing = ref(false)
const problem = ref<ProblemVO | null>(null)

// ---------------- 2. 测试数据摘要 ----------------
const dataLoading = ref(false)
const dataVisible = ref(false)
const problemData = ref<ProblemDataVO | null>(null)
/** checker / interactor / grader / scorer 四项配置状态，单项失败不影响其它项 */
const checkerStatuses = ref<{ key: string; label: string; vo: ProblemCheckerVO }[]>([])

// ---------------- 3. 附件 ----------------
const attachmentLoading = ref(false)
const attachmentVisible = ref(false)
const attachments = ref<ProblemAttachmentVO[]>([])
const downloadingId = ref<number | null>(null)

// ---------------- 4. 题解 ----------------
const solutionLoading = ref(false)
const solutionVisible = ref(false)
const solutions = ref<SolutionListItemVO[]>([])
const solutionTotal = ref(0)

// ---------------- 5. 提交统计 ----------------
const recordLoading = ref(false)
const recordVisible = ref(false)
const recordTotal = ref(0)
const recentRecords = ref<RecordDetailVO[]>([])
/** 各判题状态精确计数（默认不加载，用户展开分布时才按状态并行请求） */
const statusCounts = ref<{ status: string; count: number }[]>([])
const distributionLoaded = ref(false)
const distributionLoading = ref(false)

/** 后端实际存在的 7 个判题终态/系统态；CANCELED 是记录上的取消标记而非独立判题状态，单独说明 */
const DISTRIBUTION_STATUSES = ['AC', 'WA', 'TLE', 'MLE', 'RE', 'CE', 'SE'] as const

// ---------------- 6. 讨论 ----------------
const discussionLoading = ref(false)
const discussionVisible = ref(false)
const discussions = ref<DiscussionListItemVO[]>([])
const discussionTotal = ref(0)

// ---------------- 7. 反向引用（比赛 / 题单；2026-11-11 旧训练下线后训练节点不再展示） ----------------
const referenceLoading = ref(false)
const referenceVisible = ref(false)
const references = ref<ProblemReferenceVO | null>(null)
const referenceEmpty = computed(
  () =>
    !!references.value &&
    !references.value.contests.length &&
    !references.value.trainings.length,
)

// ---------------- 展示辅助 ----------------
const TYPE_META: Record<string, { label: string; tag: 'info' | 'danger' | 'success' | 'primary' | 'warning' }> = {
  spj: { label: 'SPJ', tag: 'danger' },
  interactive: { label: '交互题', tag: 'warning' },
  grader: { label: '函数式交互', tag: 'warning' },
  objective: { label: '客观题', tag: 'success' },
  answer: { label: '提交答案', tag: 'primary' },
  normal: { label: '普通题', tag: 'info' },
}

function typeMeta(t: string | null | undefined) {
  return (t && TYPE_META[t]) || { label: t || '—', tag: 'info' as const }
}

function solutionStatusTag(s: SolutionListItemVO['status']) {
  if (s === 'pending') return { text: '待审', type: 'warning' as const }
  if (s === 'rejected') return { text: '已驳回', type: 'danger' as const }
  return null
}

function formatSize(bytes: number | null | undefined): string {
  if (bytes == null) return '—'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

function fmtTime(s: string | null | undefined): string {
  return formatDateTime(s)
}

/** AC 数（精确，来自展开后 status=AC 过滤查询；未展开时为 0，页面不展示） */
const acCount = computed(() => statusCounts.value.find((s) => s.status === 'AC')?.count ?? 0)
const acRate = computed(() => {
  if (!recordTotal.value) return '—'
  return `${((acCount.value / recordTotal.value) * 100).toFixed(1)}%`
})
/** 分布只展示有量的状态，AC 置顶 */
const distribution = computed(() =>
  [...statusCounts.value]
    .filter((s) => s.count > 0)
    .sort((a, b) => (a.status === 'AC' ? -1 : b.status === 'AC' ? 1 : b.count - a.count)),
)

// ---------------- 数据加载（每块独立 try/catch，失败即隐藏不报错） ----------------
async function loadIdentity() {
  if (!canProblem.value) return
  identityLoading.value = true
  try {
    // 优先用路由 query 的 pid，一次请求取题面；query 缺失才走最多 3 页兜底
    let pid = queryPid.value
    if (!pid) {
      const item = await resolveProblemListItemFallback(problemId.value)
      if (!item) {
        identityMissing.value = true
        return
      }
      pid = item.pid
    }
    problem.value = await getProblemByPid(pid)
    identityVisible.value = true
  } catch {
    identityVisible.value = false
  } finally {
    identityLoading.value = false
  }
}

async function loadData() {
  if (!canProblem.value) return
  dataLoading.value = true
  try {
    problemData.value = await getProblemData(problemId.value)
    dataVisible.value = true
  } catch {
    dataVisible.value = false
  }
  // checker 套件四项相互独立，单项 403/异常不影响其它项展示
  const checks = [
    { key: 'checker', label: 'SPJ checker', fn: getProblemChecker },
    { key: 'interactor', label: '交互器 interactor', fn: getProblemInteractor },
    { key: 'grader', label: 'grader 包', fn: getProblemGrader },
    { key: 'scorer', label: '外部评分器 scorer', fn: getProblemScorer },
  ] as const
  const results = await Promise.allSettled(checks.map((c) => c.fn(problemId.value)))
  checkerStatuses.value = results.flatMap((r, i) =>
    r.status === 'fulfilled' && r.value ? [{ key: checks[i].key, label: checks[i].label, vo: r.value }] : [],
  )
  dataLoading.value = false
}

async function loadAttachments() {
  if (!canProblem.value) return
  attachmentLoading.value = true
  try {
    attachments.value = (await listProblemAttachments(problemId.value)) ?? []
    attachmentVisible.value = true
  } catch {
    attachmentVisible.value = false
  } finally {
    attachmentLoading.value = false
  }
}

async function loadSolutions() {
  // 公开只读接口，不做前端门禁
  solutionLoading.value = true
  try {
    const page = await listSolutions({ problemId: problemId.value, page: 1, size: 50 })
    solutions.value = page.items ?? []
    solutionTotal.value = page.total ?? 0
    solutionVisible.value = true
  } catch {
    solutionVisible.value = false
  } finally {
    solutionLoading.value = false
  }
}

/** 提交统计：首屏只发一次主查询，拿 total 总量与最近 10 条；状态分布按需加载 */
async function loadRecords() {
  if (!canProblem.value) return
  recordLoading.value = true
  try {
    const page = await listRecords({ problemId: problemId.value, page: 1, size: 10 })
    recordTotal.value = page.total ?? 0
    recentRecords.value = page.items ?? []
    recordVisible.value = true
  } catch {
    recordVisible.value = false
  } finally {
    recordLoading.value = false
  }
}

/** 懒加载状态分布：用户点击展开时，对 7 个实际状态并行各发一次 size=1 计数请求 */
async function loadDistribution() {
  if (distributionLoaded.value || distributionLoading.value) return
  distributionLoading.value = true
  try {
    const results = await Promise.allSettled(
      DISTRIBUTION_STATUSES.map((status) =>
        listRecords({ problemId: problemId.value, status, page: 1, size: 1 }),
      ),
    )
    statusCounts.value = results.map((r, i) => ({
      status: DISTRIBUTION_STATUSES[i],
      count: r.status === 'fulfilled' ? r.value.total ?? 0 : 0,
    }))
    distributionLoaded.value = true
  } finally {
    distributionLoading.value = false
  }
}

async function loadDiscussions() {
  // 公开只读接口；后端列表支持 problemId 精确过滤
  discussionLoading.value = true
  try {
    const page = await listDiscussions({ problemId: problemId.value, page: 1, size: 20 })
    discussions.value = page.items ?? []
    discussionTotal.value = page.total ?? 0
    discussionVisible.value = true
  } catch {
    discussionVisible.value = false
  } finally {
    discussionLoading.value = false
  }
}

/** 反向引用：独立 loading / 独立容错，失败整块隐藏，不拖垮其它卡片 */
async function loadReferences() {
  if (!canProblem.value) return
  referenceLoading.value = true
  try {
    references.value = await getProblemReferences(problemId.value)
    referenceVisible.value = true
  } catch {
    referenceVisible.value = false
  } finally {
    referenceLoading.value = false
  }
}

async function onDownload(row: ProblemAttachmentVO) {
  downloadingId.value = row.id
  try {
    const blob = await downloadProblemAttachment(problemId.value, row.id)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = row.filename || `attachment-${row.id}`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch {
    ElMessage.warning('附件下载失败，请稍后重试')
  } finally {
    downloadingId.value = null
  }
}

onMounted(() => {
  // 各卡片只依赖路由数字 id（身份卡内部自行解析 pid），首屏全部并行、独立容错
  void Promise.allSettled([
    loadIdentity(),
    loadData(),
    loadAttachments(),
    loadSolutions(),
    loadRecords(),
    loadDiscussions(),
    loadReferences(),
  ])
})
</script>

<template>
  <div class="problem-360">
    <div class="page-head">
      <RLink to="/admin/problems" class="back-link">
        <el-icon><ArrowLeft /></el-icon>
        返回题目管理
      </RLink>
      <h1 class="page-title">
        题目 360 档案
        <el-tag v-if="problem" size="small" effect="plain" class="pid-tag">{{ problem.pid }}</el-tag>
      </h1>
      <p class="page-sub">以题为中心聚合题面、测试数据、附件、题解、提交与讨论信息；无权限或加载失败的模块自动隐藏。</p>
    </div>

    <!-- query 缺 pid 且兜底 3 页仍解析不到：明确提示入口，不做无上限翻页 -->
    <el-alert
      v-if="identityMissing"
      type="warning"
      :closable="false"
      show-icon
      title="未能解析该题目"
      description="未从链接中获取到题目展示编号，且在题目列表前 3 页中未找到该题。请从「题目管理」列表点击对应题目的「档案」按钮进入。"
    />

    <!-- 1. 身份卡 -->
    <el-card v-if="identityVisible" v-loading="identityLoading" shadow="never" class="block identity-card">
      <template #header>
        <span class="block-title">题目身份</span>
        <RLink v-if="problem" :to="`/problems/${problem.pid}`" class="header-link">学生端题面 →</RLink>
      </template>
      <div v-if="problem" class="identity-grid">
        <div class="id-item span-2"><span class="id-label">标题</span><span class="id-value strong">{{ problem.title }}</span></div>
        <div class="id-item"><span class="id-label">展示编号</span><span class="id-value">{{ problem.pid }}</span></div>
        <div class="id-item"><span class="id-label">数字主键</span><span class="id-value">{{ problem.id }}</span></div>
        <div class="id-item"><span class="id-label">难度</span><span class="id-value">{{ problem.difficulty }}</span></div>
        <div class="id-item">
          <span class="id-label">类型</span>
          <el-tag size="small" :type="typeMeta(problem.type).tag" effect="plain">{{ typeMeta(problem.type).label }}</el-tag>
        </div>
        <div class="id-item">
          <span class="id-label">可见性</span>
          <el-tag size="small" :type="problem.isPublic ? 'success' : 'warning'" effect="plain">
            {{ problem.isPublic ? '公开' : '隐藏' }}
          </el-tag>
        </div>
        <div class="id-item">
          <span class="id-label">测试数据</span>
          <el-tag size="small" :type="problem.hasData ? 'success' : 'info'" effect="plain">
            {{ problem.hasData ? '已配置' : '未配置' }}
          </el-tag>
        </div>
        <div class="id-item"><span class="id-label">时限</span><span class="id-value">{{ formatTimeMs(problem.timeMs) }}</span></div>
        <div class="id-item"><span class="id-label">内存</span><span class="id-value">{{ formatMemoryKb(problem.memoryKb) }}</span></div>
        <div class="id-item"><span class="id-label">总分</span><span class="id-value">{{ problem.totalScore ?? 100 }}</span></div>
        <div class="id-item">
          <span class="id-label">所有者</span>
          <span class="id-value">
            <RLink v-if="problem.ownerId" :to="`/admin/user-360/${problem.ownerId}`" class="text-link">
              uid {{ problem.ownerId }}
            </RLink>
            <span v-else>—</span>
          </span>
        </div>
        <div class="id-item span-2">
          <span class="id-label">标签</span>
          <span class="id-value">
            <el-tag v-for="t in problem.tags" :key="t" size="small" effect="plain" class="role-tag">{{ t }}</el-tag>
            <span v-if="!problem.tags?.length">—</span>
          </span>
        </div>
        <div class="id-item"><span class="id-label">创建时间</span><span class="id-value">{{ fmtTime(problem.createdAt) }}</span></div>
        <div class="id-item"><span class="id-label">更新时间</span><span class="id-value">{{ fmtTime(problem.updatedAt) }}</span></div>
      </div>
    </el-card>

    <!-- 2. 测试数据摘要 -->
    <el-card v-if="dataVisible" v-loading="dataLoading" shadow="never" class="block">
      <template #header>
        <span class="block-title">测试数据摘要</span>
        <span class="block-extra">仅元信息，不含文件内容</span>
      </template>
      <div v-if="problemData" class="data-wrap">
        <div class="identity-grid">
          <div class="id-item"><span class="id-label">数据版本</span><span class="id-value">v{{ problemData.version }}</span></div>
          <div class="id-item"><span class="id-label">测试点数</span><span class="id-value strong">{{ problemData.caseCount }}</span></div>
          <div class="id-item"><span class="id-label">文件数</span><span class="id-value">{{ problemData.files?.length ?? 0 }}</span></div>
          <div class="id-item"><span class="id-label">子任务</span><span class="id-value">{{ problemData.subtasks?.length ? `${problemData.subtasks.length} 组` : '未配置' }}</span></div>
          <div class="id-item"><span class="id-label">逐点分数</span><span class="id-value">{{ problemData.caseScores?.length ? '已显式设置' : '按默认规则' }}</span></div>
          <div class="id-item"><span class="id-label">checker 类型</span><span class="id-value">{{ problemData.checkerType || '—' }}</span></div>
        </div>

        <div v-if="checkerStatuses.length" class="checker-grid">
          <div v-for="c in checkerStatuses" :key="c.key" class="checker-item" :class="{ on: c.vo.configured }">
            <span class="checker-name">{{ c.label }}</span>
            <el-tag size="small" :type="c.vo.configured ? 'success' : 'info'" effect="plain">
              {{ c.vo.configured ? `已配置 · ${formatSize(c.vo.sizeBytes)}` : '未配置' }}
            </el-tag>
          </div>
        </div>

        <el-table :data="problemData.fileInfos ?? []" size="small" stripe class="data-table">
          <el-table-column prop="name" label="文件名" min-width="200" show-overflow-tooltip />
          <el-table-column label="大小" width="120" align="right">
            <template #default="{ row }">{{ formatSize(row.size) }}</template>
          </el-table-column>
          <el-table-column label="行数" width="100" align="right">
            <template #default="{ row }">{{ row.lines ?? '—' }}</template>
          </el-table-column>
        </el-table>
      </div>
    </el-card>

    <!-- 3. 附件 -->
    <el-card v-if="attachmentVisible" v-loading="attachmentLoading" shadow="never" class="block">
      <template #header>
        <span class="block-title">附件</span>
        <span class="block-extra">共 {{ attachments.length }} 个</span>
      </template>
      <el-empty v-if="!attachments.length" description="该题暂无附件" :image-size="80" />
      <el-table v-else :data="attachments" size="small" stripe>
        <el-table-column prop="filename" label="文件名" min-width="220" show-overflow-tooltip />
        <el-table-column prop="ext" label="类型" width="90" />
        <el-table-column label="大小" width="110" align="right">
          <template #default="{ row }">{{ formatSize(row.sizeBytes) }}</template>
        </el-table-column>
        <el-table-column label="上传时间" width="170">
          <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="下载" width="90" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" :loading="downloadingId === row.id" @click="onDownload(row)">
              下载
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 4. 题解 -->
    <el-card v-if="solutionVisible" v-loading="solutionLoading" shadow="never" class="block">
      <template #header>
        <span class="block-title">题解</span>
        <span class="block-extra">共 {{ solutionTotal }} 篇，仅展示前 50 篇（含审核状态）</span>
      </template>
      <el-empty v-if="!solutions.length" description="该题暂无题解" :image-size="80" />
      <el-table v-else :data="solutions" size="small" stripe>
        <el-table-column label="标题" min-width="240">
          <template #default="{ row }">
            <RLink :to="`/solutions/${row.id}`" class="text-link">{{ row.title }}</RLink>
          </template>
        </el-table-column>
        <el-table-column label="作者" width="130">
          <template #default="{ row }">{{ row.authorName || '—' }}</template>
        </el-table-column>
        <el-table-column label="审核状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag v-if="solutionStatusTag(row.status)" size="small" :type="solutionStatusTag(row.status)!.type" effect="dark">
              {{ solutionStatusTag(row.status)!.text }}
            </el-tag>
            <span v-else>已通过</span>
          </template>
        </el-table-column>
        <el-table-column prop="views" label="浏览" width="90" align="right" />
        <el-table-column label="发布时间" width="170">
          <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 5. 提交统计 -->
    <el-card v-if="recordVisible" v-loading="recordLoading" shadow="never" class="block">
      <template #header>
        <span class="block-title">提交统计</span>
        <span class="block-extra">总提交数来自一次主查询；状态分布按需展开，最近提交展示前 10 条</span>
      </template>
      <div class="stat-row">
        <div class="stat-item"><span class="id-label">总提交数</span><span class="stat-num">{{ recordTotal }}</span></div>
      </div>

      <!-- 状态分布：默认不请求，点击展开才并行拉取 7 个状态的精确计数 -->
      <div v-if="!distributionLoaded" class="dist-trigger">
        <el-button size="small" plain :loading="distributionLoading" @click="loadDistribution">
          查看状态分布（AC 数 / 通过率 / 各状态计数）
        </el-button>
      </div>
      <div v-else v-loading="distributionLoading" class="dist-panel">
        <div class="stat-row">
          <div class="stat-item"><span class="id-label">AC 数</span><span class="stat-num ac">{{ acCount }}</span></div>
          <div class="stat-item"><span class="id-label">通过率</span><span class="stat-num">{{ acRate }}</span></div>
        </div>
        <div v-if="distribution.length" class="dist-row">
          <el-tag
            v-for="d in distribution"
            :key="d.status"
            size="small"
            :type="statusTagType(d.status)"
            effect="plain"
            class="dist-tag"
          >
            {{ statusLabel(d.status) }} {{ d.count }}
          </el-tag>
        </div>
        <el-alert
          type="info"
          :closable="false"
          show-icon
          class="dist-note"
          title="CANCELED（已取消成绩）是提交记录上的取消标记，不是独立判题状态，未计入上述分布。"
        />
      </div>
      <el-table :data="recentRecords" size="small" stripe class="data-table">
        <el-table-column label="时间" width="170">
          <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="提交人" width="140">
          <template #default="{ row }">{{ row.realname || row.username || `uid ${row.userId}` }}</template>
        </el-table-column>
        <el-table-column label="语言" width="90" prop="language" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag v-if="row.status" size="small" :type="statusTagType(row.status)">{{ statusLabel(row.status) }}</el-tag>
            <span v-else>—</span>
            <el-tag v-if="row.canceled" size="small" type="info" effect="plain" class="role-tag">已取消成绩</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="得分" width="80" align="right" prop="score" />
        <el-table-column label="详情" width="90" align="center">
          <template #default="{ row }">
            <RLink :to="`/records/${row.id}`" class="text-link">查看 →</RLink>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 6. 讨论 -->
    <el-card v-if="discussionVisible" v-loading="discussionLoading" shadow="never" class="block">
      <template #header>
        <span class="block-title">讨论</span>
        <span class="block-extra">共 {{ discussionTotal }} 帖，仅展示前 20 帖</span>
      </template>
      <el-empty v-if="!discussions.length" description="该题暂无讨论帖" :image-size="80" />
      <el-table v-else :data="discussions" size="small" stripe>
        <el-table-column label="标题" min-width="240">
          <template #default="{ row }">
            <RLink :to="`/discussions/${row.id}`" class="text-link">{{ row.title }}</RLink>
            <el-tag v-if="row.pinned" size="small" type="danger" effect="plain" class="role-tag">置顶</el-tag>
            <el-tag v-if="row.locked" size="small" type="info" effect="plain" class="role-tag">锁定</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="分类" width="110">
          <template #default="{ row }">{{ categoryLabel(row.category) }}</template>
        </el-table-column>
        <el-table-column label="作者" width="130" prop="authorName" />
        <el-table-column prop="replyCount" label="回复" width="80" align="right" />
        <el-table-column prop="views" label="浏览" width="90" align="right" />
        <el-table-column label="发帖时间" width="170">
          <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 7. 反向引用：比赛 / 题单（2026-11-11 旧训练系统下线，训练节点引用组已摘除，后端字段保留） -->
    <el-card v-if="referenceVisible" v-loading="referenceLoading" shadow="never" class="block">
      <template #header>
        <span class="block-title">反向引用</span>
        <span class="block-extra">该题在比赛 / 题单中的挂载情况</span>
      </template>
      <el-empty v-if="referenceEmpty" description="暂未被任何比赛或题单引用" :image-size="80" />
      <div v-else-if="references" class="ref-wrap">
        <div class="ref-group">
          <div class="ref-group-title">比赛 / 作业（{{ references.contests.length }}）</div>
          <div v-if="!references.contests.length" class="ref-empty">暂无引用</div>
          <div v-else class="ref-tags">
            <RLink
              v-for="c in references.contests"
              :key="`c-${c.id}`"
              :to="`/contests/${c.id}`"
              class="ref-link"
            >{{ c.title }}</RLink>
          </div>
        </div>
        <div class="ref-group">
          <div class="ref-group-title">训练题单（{{ references.trainings.length }}）</div>
          <div v-if="!references.trainings.length" class="ref-empty">暂无引用</div>
          <div v-else class="ref-tags">
            <RLink
              v-for="t in references.trainings"
              :key="`t-${t.id}`"
              :to="`/training/${t.id}`"
              class="ref-link"
            >{{ t.title }}</RLink>
          </div>
        </div>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.problem-360 {
  min-height: 100%;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.page-head {
  margin-bottom: 4px;
}

.back-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.back-link:hover {
  color: var(--oj-accent);
}

.page-title {
  margin: 8px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 24px;
  color: var(--oj-text);
  display: flex;
  align-items: center;
  gap: 10px;
}

.pid-tag {
  font-size: 13px;
}

.page-sub {
  margin: 8px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.block {
  border-color: var(--oj-border);
}

.block :deep(.el-card__header) {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
  padding: 12px 16px;
}

.block-title {
  font-family: var(--oj-font-serif);
  font-size: 17px;
  font-weight: 700;
  color: var(--oj-text);
}

.block-extra {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.header-link {
  margin-left: auto;
  font-size: 13px;
  color: var(--oj-accent);
}

.header-link:hover {
  text-decoration: underline;
  text-underline-offset: 2px;
}

/* 身份卡 */
.identity-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 12px 24px;
}

.id-item {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  font-size: 14px;
}

.id-item.span-2 {
  grid-column: span 2;
}

@media (max-width: 640px) {
  .id-item.span-2 {
    grid-column: span 1;
  }
}

.id-label {
  flex-shrink: 0;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.id-value {
  color: var(--oj-text);
  word-break: break-all;
}

.id-value.strong {
  font-weight: 700;
}

.id-sub {
  color: var(--oj-text-muted);
  font-size: 12px;
}

.role-tag {
  margin-right: 4px;
}

/* 测试数据 */
.data-wrap {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.checker-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 10px;
}

.checker-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 12px;
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  background-color: var(--oj-bg);
  font-size: 13px;
}

.checker-item.on {
  border-color: var(--oj-success);
}

.checker-name {
  color: var(--oj-text);
}

.data-table {
  margin-top: 2px;
}

/* 提交统计 */
.stat-row {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 12px;
}

.stat-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 120px;
  padding: 10px 14px;
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  background-color: var(--oj-bg);
}

.stat-num {
  font-size: 22px;
  font-weight: 700;
  color: var(--oj-text);
}

.stat-num.ac {
  color: var(--oj-success);
}

.dist-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}

.dist-tag {
  font-size: 13px;
}

.dist-trigger {
  margin-bottom: 12px;
}

.dist-panel {
  margin-bottom: 12px;
  padding: 12px;
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  background-color: var(--oj-bg);
}

.dist-note {
  margin-top: 4px;
}

/* 反向引用 */
.ref-wrap {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ref-group-title {
  font-size: 13px;
  font-weight: 700;
  color: var(--oj-text);
  margin-bottom: 8px;
}

.ref-empty {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.ref-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 12px;
}

.ref-link {
  font-size: 13px;
  color: var(--oj-accent);
}

.ref-link:hover {
  text-decoration: underline;
  text-underline-offset: 2px;
}

.ref-node-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ref-node-item {
  display: flex;
  gap: 10px;
  align-items: baseline;
  flex-wrap: wrap;
  font-size: 13px;
}

.ref-plan {
  color: var(--oj-text-muted);
  font-size: 12px;
}

.ref-text {
  color: var(--oj-text);
  font-size: 13px;
}

.text-link {
  font-size: 13px;
  color: var(--oj-accent);
}

.text-link:hover {
  text-decoration: underline;
  text-underline-offset: 2px;
}
</style>
