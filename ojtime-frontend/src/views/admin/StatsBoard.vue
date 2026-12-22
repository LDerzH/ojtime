<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Download, Refresh } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { listClazz } from '@/api/clazz'
import { listTraining } from '@/api/training'
import { getClazzOverview, getStudentStats, getTrainingMatrix } from '@/api/stats'
import { exportRecordsBlob } from '@/api/batch'
import { useUserStore } from '@/stores/user'
import { downloadBlob, todayStamp } from '@/utils/download'
import RLink from '@/components/RLink.vue'
import type {
  ClazzListItemVO,
  StatsOverviewRow,
  StatsStudentDetail,
  StatsTrainingMatrix,
  TrainingListItemVO,
} from '@/types/api'
import StatusTag from '@/components/StatusTag.vue'
import { formatDateTime } from '@/utils/format'

const router = useRouter()
const userStore = useUserStore()

// ---------------------------------------------------------------------------
// 导出成绩 Excel（阶段100 并入，权限 record.view.staff）
// ---------------------------------------------------------------------------
const exportingRecords = ref(false)

async function handleExportRecords() {
  exportingRecords.value = true
  try {
    const blob = await exportRecordsBlob()
    downloadBlob(blob, `提交记录导出-${todayStamp()}.xlsx`)
    ElMessage.success('提交记录已导出')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    exportingRecords.value = false
  }
}

// ---------------------------------------------------------------------------
// 顶部：班级选择
// ---------------------------------------------------------------------------

const clazzList = ref<ClazzListItemVO[]>([])
const clazzLoading = ref(false)
const clazzId = ref<number | null>(null)

const tab = ref<'overview' | 'matrix'>('overview')

async function loadClazzList() {
  clazzLoading.value = true
  try {
    const data = await listClazz({ page: 1, size: 100 })
    clazzList.value = data.items
    if (clazzId.value == null && data.items.length > 0) {
      clazzId.value = data.items[0].id
    }
  } catch {
    clazzList.value = []
  } finally {
    clazzLoading.value = false
  }
}

// ---------------------------------------------------------------------------
// 班级概览
// ---------------------------------------------------------------------------

const overviewLoading = ref(false)
const overviewRows = ref<StatsOverviewRow[]>([])
const searchKeyword = ref('')

const filteredRows = computed(() => {
  const kw = searchKeyword.value.trim().toLowerCase()
  if (!kw) return overviewRows.value
  return overviewRows.value.filter(
    (r) =>
      r.username.toLowerCase().includes(kw) ||
      (r.realname ?? '').toLowerCase().includes(kw),
  )
})

async function loadOverview() {
  if (clazzId.value == null) {
    overviewRows.value = []
    return
  }
  overviewLoading.value = true
  try {
    overviewRows.value = await getClazzOverview(clazzId.value)
  } catch {
    overviewRows.value = []
  } finally {
    overviewLoading.value = false
  }
}

function rateText(rate: number) {
  if (!rate) return '0%'
  return `${(rate * 100).toFixed(1)}%`
}

function onOverviewRowClick(row: StatsOverviewRow) {
  openStudent(row.userId)
}

// ---------------------------------------------------------------------------
// 题单矩阵
// ---------------------------------------------------------------------------

const trainingList = ref<TrainingListItemVO[]>([])
const trainingLoading = ref(false)
const trainingId = ref<number | null>(null)

const matrixLoading = ref(false)
const matrix = ref<StatsTrainingMatrix | null>(null)

/** 与当前班级相关的题单：下发到该班 或 全体可见 */
const classTrainings = computed(() => {
  if (clazzId.value == null) return trainingList.value
  const related = trainingList.value.filter(
    (t) => t.clazzId === clazzId.value || t.isPublic,
  )
  return related.length > 0 ? related : trainingList.value
})

async function loadTrainingList() {
  trainingLoading.value = true
  try {
    const data = await listTraining({ page: 1, size: 100 })
    trainingList.value = data.items
  } catch {
    trainingList.value = []
  } finally {
    trainingLoading.value = false
  }
}

async function loadMatrix() {
  if (clazzId.value == null || trainingId.value == null) {
    matrix.value = null
    return
  }
  matrixLoading.value = true
  try {
    matrix.value = await getTrainingMatrix(clazzId.value, trainingId.value)
  } catch {
    matrix.value = null
  } finally {
    matrixLoading.value = false
  }
}

interface MatrixRow {
  studentId: number
  username: string
  realname: string | null
}

const matrixRows = computed<MatrixRow[]>(
  () =>
    matrix.value?.students.map((s) => ({
      studentId: s.id,
      username: s.username,
      realname: s.realname,
    })) ?? [],
)

function cellOf(row: MatrixRow, problemId: number) {
  return matrix.value?.cells?.[String(row.studentId)]?.[String(problemId)] ?? null
}

function cellGlyph(row: MatrixRow, problemId: number) {
  const c = cellOf(row, problemId)
  if (!c) return '·'
  return c.solved ? '✅' : c.attempts > 0 ? '⚠️' : '·'
}

function cellClass(row: MatrixRow, problemId: number) {
  const c = cellOf(row, problemId)
  if (c?.solved) return 'mx-ac'
  if (c && c.attempts > 0) return 'mx-warn'
  return 'mx-none'
}

function cellTip(row: MatrixRow, problemId: number) {
  const c = cellOf(row, problemId)
  if (!c) return '未做'
  if (c.solved) return `已 AC · 共 ${c.attempts} 次提交`
  return c.attempts > 0 ? `尝试 ${c.attempts} 次，尚未 AC` : '未做'
}

// ---------------------------------------------------------------------------
// 学生详情抽屉
// ---------------------------------------------------------------------------

const drawerVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<StatsStudentDetail | null>(null)

async function openStudent(userId: number) {
  drawerVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await getStudentStats(userId)
  } catch {
    detail.value = null
  } finally {
    detailLoading.value = false
  }
}

function goProblem(pid: string | null | undefined) {
  if (pid) router.push(`/problems/${pid}`)
}

// ---------------------------------------------------------------------------
// 生命周期 / 联动
// ---------------------------------------------------------------------------

watch(clazzId, () => {
  searchKeyword.value = ''
  trainingId.value = null
  matrix.value = null
  loadOverview()
})

watch(trainingId, () => {
  loadMatrix()
})

onMounted(async () => {
  await Promise.all([loadClazzList(), loadTrainingList()])
  if (clazzId.value != null) {
    await loadOverview()
  }
})

function refresh() {
  if (tab.value === 'overview') {
    loadOverview()
  } else {
    loadMatrix()
  }
}
</script>

<template>
  <div class="stats-board">
    <div class="page-head">
      <div class="oj-eyebrow">teacher.stats</div>
      <h1 class="page-title">进度看板</h1>
    </div>

    <el-card shadow="never">
      <div class="toolbar">
        <div class="filter-bar">
          <span class="filter-label">班级</span>
          <el-select
            v-model="clazzId"
            placeholder="请选择班级"
            :loading="clazzLoading"
            class="clazz-select"
          >
            <el-option
              v-for="c in clazzList"
              :key="c.id"
              :label="c.name"
              :value="c.id"
            />
          </el-select>
        </div>
        <div class="toolbar-actions">
          <el-button
            v-if="userStore.can('record.view.staff')"
            :icon="Download"
            :loading="exportingRecords"
            @click="handleExportRecords"
          >
            导出成绩 Excel
          </el-button>
          <el-button :icon="Refresh" @click="refresh">刷新</el-button>
        </div>
      </div>

      <el-empty v-if="!clazzLoading && clazzList.length === 0" description="没有可见的班级" />

      <el-tabs v-else v-model="tab" class="stats-tabs">
        <!-- 班级概览 -->
        <el-tab-pane label="班级概览" name="overview">
          <div class="sub-toolbar">
            <el-input
              v-model="searchKeyword"
              placeholder="搜索用户名 / 姓名"
              clearable
              class="search-input"
            />
            <span class="count-hint">共 {{ overviewRows.length }} 名学生</span>
          </div>

          <el-table
            v-loading="overviewLoading"
            :data="filteredRows"
            stripe
            class="clickable-table"
            @row-click="onOverviewRowClick"
          >
            <el-table-column prop="username" label="用户名" min-width="130" sortable>
          <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.username" fallback="—" plain /></template>
        </el-table-column>
            <el-table-column label="姓名" min-width="110">
              <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.realname || '-'" plain /></template>
            </el-table-column>
            <el-table-column prop="acCount" label="AC" width="90" align="right" sortable />
            <el-table-column prop="submitCount" label="提交" width="90" align="right" sortable />
            <el-table-column label="通过率" width="110" align="right" sortable sort-by="rate">
              <template #default="{ row }">{{ rateText(row.rate) }}</template>
            </el-table-column>
            <el-table-column prop="weekAc" label="本周 AC" width="100" align="right" sortable />
            <el-table-column label="最近提交" min-width="170">
              <template #default="{ row }">
                {{ row.lastSubmitAt ? formatDateTime(row.lastSubmitAt) : '-' }}
              </template>
            </el-table-column>
            <el-table-column label="操作" width="100" align="center">
              <template #default="{ row }">
                <el-button size="small" text type="primary" @click.stop="openStudent(row.userId)">
                  详情
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 题单矩阵 -->
        <el-tab-pane label="题单矩阵" name="matrix">
          <div class="sub-toolbar">
            <span class="filter-label">题单</span>
            <el-select
              v-model="trainingId"
              placeholder="请选择题单"
              :loading="trainingLoading"
              class="training-select"
            >
              <el-option
                v-for="t in classTrainings"
                :key="t.id"
                :label="t.title"
                :value="t.id"
              />
            </el-select>
            <span class="legend">
              <span class="legend-item"><span class="mx-ac">✅</span> 已 AC</span>
              <span class="legend-item"><span class="mx-warn">⚠️</span> 尝试未 AC</span>
              <span class="legend-item"><span class="mx-none">·</span> 未做</span>
            </span>
          </div>

          <el-empty
            v-if="trainingId == null"
            description="请选择一个题单以查看完成矩阵"
          />
          <el-table
            v-else
            v-loading="matrixLoading"
            :data="matrixRows"
            border
            class="matrix-table"
          >
            <el-table-column label="学生" min-width="150" fixed>
              <template #default="{ row }">
                <div class="stu-cell">
                  <span class="stu-name"><UserName :user-id="row.userId" :name="row.realname || row.username" plain /></span>
                  <span class="stu-user"><UserName :user-id="row.userId" :name="row.username" plain /></span>
                </div>
              </template>
            </el-table-column>
            <!-- @vue-generic {MatrixRow} -->
            <el-table-column
              v-for="p in matrix?.problems ?? []"
              :key="p.id"
              :label="p.pid"
              width="76"
              align="center"
            >
              <template #header>
                <el-tooltip :content="p.title" placement="top">
                  <span class="col-head">{{ p.pid }}</span>
                </el-tooltip>
              </template>
              <template #default="{ row }">
                <el-tooltip :content="cellTip(row, p.id)" placement="top">
                  <span class="mx-cell" :class="cellClass(row, p.id)">
                    {{ cellGlyph(row, p.id) }}
                  </span>
                </el-tooltip>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 学生详情抽屉 -->
    <el-drawer
      v-model="drawerVisible"
      size="60%"
      destroy-on-close
    >
      <template #header="{ titleId, titleClass }">
        <span :id="titleId" :class="titleClass">
          <template v-if="detail"><UserName :user-id="detail.userId" :name="detail.realname || detail.username" plain /> 的进度</template>
          <template v-else>学生详情</template>
        </span>
      </template>
      <div v-loading="detailLoading" class="detail">
        <template v-if="detail">
          <div class="detail-head">
            <span class="detail-name"><UserName :user-id="detail.userId" :name="detail.realname || detail.username" plain /></span>
            <span class="detail-user">@<UserName :user-id="detail.userId" :name="detail.username" plain /></span>
          </div>

          <section class="detail-section">
            <h4 class="section-title">
              已 AC 题目（{{ detail.solvedProblems.length }}）
            </h4>
            <div v-if="detail.solvedProblems.length" class="tag-wrap">
              <el-tag
                v-for="p in detail.solvedProblems"
                :key="p.id"
                size="small"
                type="success"
                effect="plain"
                class="prob-tag"
                @click="goProblem(p.pid)"
              >
                {{ p.pid }} · {{ p.title }}
              </el-tag>
            </div>
            <el-empty v-else description="暂无 AC 题目" :image-size="60" />
          </section>

          <section class="detail-section">
            <h4 class="section-title">卡点（同题多次 WA 且未 AC）</h4>
            <el-table v-if="detail.stuck.length" :data="detail.stuck" size="small" stripe>
              <el-table-column prop="pid" label="编号" width="110" />
              <el-table-column label="题目" min-width="200">
                <template #default="{ row }">
                  <RLink :to="`/problems/${row.pid}`">
                    {{ row.title }}
                  </RLink>
                </template>
              </el-table-column>
              <el-table-column prop="waCount" label="WA 次数" width="100" align="right" />
            </el-table>
            <el-empty v-else description="没有卡住的题目" :image-size="60" />
          </section>

          <section class="detail-section">
            <h4 class="section-title">近期提交（最近 {{ detail.recent.length }} 条）</h4>
            <el-table v-if="detail.recent.length" :data="detail.recent" size="small" stripe>
              <el-table-column label="题目" min-width="220">
                <template #default="{ row }">
                  <RLink
                    v-if="row.problemPid"
                    :to="`/problems/${row.problemPid}`"
                  >
                    {{ row.problemPid }} · {{ row.problemTitle }}
                  </RLink>
                  <span v-else>题目 #{{ row.problemId }}</span>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="110" align="center">
                <template #default="{ row }"><StatusTag :status="row.status" /></template>
              </el-table-column>
              <el-table-column prop="language" label="语言" width="90" align="center" />
              <el-table-column label="时间" width="160">
                <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
              </el-table-column>
            </el-table>
            <el-empty v-else description="暂无提交" :image-size="60" />
          </section>
        </template>
        <el-empty v-else-if="!detailLoading" description="加载失败或无权查看" />
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.page-head {
  margin-bottom: 16px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.filter-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.filter-label {
  color: var(--oj-text-secondary);
  font-size: 14px;
}

.clazz-select {
  width: 240px;
}

.toolbar-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.training-select {
  width: 280px;
}

.stats-tabs {
  margin-top: 4px;
}

.sub-toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}

.search-input {
  width: 240px;
}

.count-hint {
  color: var(--oj-text-muted);
  font-size: 13px;
}

.clickable-table :deep(.el-table__row) {
  cursor: pointer;
}

/* 题单矩阵 */
.matrix-table :deep(.cell) {
  padding: 4px 6px;
}

.col-head {
  font-family: var(--oj-font-mono);
  font-size: 12px;
}

.stu-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}

.stu-name {
  color: var(--oj-text);
}

.stu-user {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.mx-cell {
  display: inline-block;
  font-size: 15px;
  line-height: 1;
}

.mx-ac {
  color: var(--oj-success);
}

.mx-warn {
  color: var(--oj-warning);
}

.mx-none {
  color: var(--oj-text-muted);
  opacity: 0.5;
}

.legend {
  display: inline-flex;
  gap: 14px;
  margin-left: auto;
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

/* 学生详情 */
.detail {
  min-height: 160px;
}

.detail-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 16px;
}

.detail-name {
  font-family: var(--oj-font-serif);
  font-size: 20px;
  color: var(--oj-text);
}

.detail-user {
  font-family: var(--oj-font-mono);
  color: var(--oj-text-muted);
  font-size: 13px;
}

.detail-section {
  margin-bottom: 22px;
}

.section-title {
  margin: 0 0 10px;
  font-size: 15px;
  color: var(--oj-text);
  border-left: 3px solid var(--oj-accent);
  padding-left: 8px;
}

.tag-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.prob-tag {
  cursor: pointer;
}
</style>
