<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Edit, Plus, Refresh, RefreshRight, Search, Upload, Clock } from '@element-plus/icons-vue'
import { deleteProblem, getProblemByPid, listProblems, listTags } from '@/api/problem'
import { batchProblemDelete } from '@/api/batch'
import { rejudgeProblem } from '@/api/record'
import type { BatchResultVO, ProblemListItemVO, ProblemTag } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { formatDateTime, formatMemoryKb, formatTimeMs } from '@/utils/format'
import { canDeleteProblem, ownedAllowed } from '@/utils/perm'
import BatchResultPanel from '@/components/admin/BatchResultPanel.vue'
import ProblemEditDialog from '@/components/admin/ProblemEditDialog.vue'
import ProblemDataDialog from '@/components/admin/ProblemDataDialog.vue'
import ProblemCheckerDialog from '@/components/admin/ProblemCheckerDialog.vue'
import ProblemHistoryDialog from '@/components/admin/ProblemHistoryDialog.vue'

const route = useRoute()
const userStore = useUserStore()

const canInspectData = computed(() => userStore.can('problem.view.staff'))

/** 是否可重测（仅管理员 judge.rejudge） */
const canRejudge = computed(() => userStore.can('judge.rejudge'))

/** 批量删题权限点（与后端 /api/admin/batch/problem/delete 闸门一致） */
const canBatchDelete = computed(() => userStore.can(['problem.delete', 'problem.edit.any']))

// ---------------------------------------------------------------------------
// 行操作按钮显隐（与后端权限点一致，避免「看得见、点了 403」）
// ---------------------------------------------------------------------------

/** 是否可写该题（复刻后端 assertCanWrite：任意 / 自己的）。 */
function canWriteRow(row: ProblemListItemVO): boolean {
  return ownedAllowed(
    userStore.permissions,
    row.ownerId,
    userStore.userInfo?.id,
    'problem.edit.own',
    'problem.edit.any',
  )
}

/** 行「编辑」：可写该题（problem.edit.any，或 problem.edit.own + 本人）. */
function canEditRow(row: ProblemListItemVO): boolean {
  return canWriteRow(row)
}

/** 行「数据」：可查看员工信息（problem.view.staff），或可写该题且持有 problem.data. */
function canOpenDataRow(row: ProblemListItemVO): boolean {
  return (
    userStore.can('problem.view.staff') ||
    (userStore.can('problem.data') && canWriteRow(row))
  )
}

/** 行「checker / 交互器」：可查看员工信息，或可写该题且持有 problem.checker. */
function canOpenCheckerRow(row: ProblemListItemVO): boolean {
  return (
    userStore.can('problem.view.staff') ||
    (userStore.can('problem.checker') && canWriteRow(row))
  )
}

/** 行「删除」：problem.delete(+owner) 或 problem.delete.own(+owner)，复刻后端判定。 */
function canDeleteRow(row: ProblemListItemVO): boolean {
  return canDeleteProblem(userStore.permissions, row.ownerId, userStore.userInfo?.id)
}

const loading = ref(false)
const items = ref<ProblemListItemVO[]>([])
const total = ref(0)
let loadSequence = 0
const tagOptions = ref<ProblemTag[]>([])

const query = reactive({
  page: 1,
  size: 20,
  keyword: '',
  dataIssues: false,
  difficulty: undefined as number | undefined,
  /** 隐藏状态筛选：''=全部 / 'hidden'=已隐藏 / 'visible'=未隐藏 */
  hiddenStatus: '' as '' | 'hidden' | 'visible',
})

async function load() {
  const sequence = ++loadSequence
  loading.value = true
  try {
    const data = await listProblems({
      page: query.page,
      size: query.size,
      keyword: query.keyword || undefined,
      difficulty: query.difficulty,
      dataIssues: query.dataIssues || undefined,
      isPublic: query.hiddenStatus === 'hidden' ? false : query.hiddenStatus === 'visible' ? true : undefined,
    })
    if (sequence !== loadSequence) return
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    if (sequence === loadSequence) loading.value = false
  }
}

function handleSearch() {
  query.page = 1
  load()
}

function handleReset() {
  query.keyword = ''
  query.dataIssues = false
  query.difficulty = undefined
  query.hiddenStatus = ''
  query.page = 1
  load()
}

async function loadTags() {
  try {
    tagOptions.value = await listTags()
  } catch {
    // 忽略
  }
}

// ---------------------------------------------------------------------------
// 子组件引用（弹窗）
// ---------------------------------------------------------------------------

const editDialogRef = ref<InstanceType<typeof ProblemEditDialog> | null>(null)
const dataDialogRef = ref<InstanceType<typeof ProblemDataDialog> | null>(null)
const checkerDialogRef = ref<InstanceType<typeof ProblemCheckerDialog> | null>(null)
const interactorDialogRef = ref<InstanceType<typeof ProblemCheckerDialog> | null>(null)
const graderDialogRef = ref<InstanceType<typeof ProblemCheckerDialog> | null>(null)
const scorerDialogRef = ref<InstanceType<typeof ProblemCheckerDialog> | null>(null)
const historyDialogRef = ref<InstanceType<typeof ProblemHistoryDialog> | null>(null)

function openCreate() {
  editDialogRef.value?.openCreate()
}

function openEdit(row: ProblemListItemVO) {
  editDialogRef.value?.openEdit(row)
}

function openDataDialog(row: ProblemListItemVO) {
  dataDialogRef.value?.openDataDialog(row)
}

function openCheckerDialog(row: ProblemListItemVO) {
  checkerDialogRef.value?.open(row)
}

function openInteractorDialog(row: ProblemListItemVO) {
  interactorDialogRef.value?.open(row)
}

function openGraderDialog(row: ProblemListItemVO) {
  graderDialogRef.value?.open(row)
}

function openScorerDialog(row: ProblemListItemVO) {
  scorerDialogRef.value?.open(row)
}

function openHistory(row: ProblemListItemVO) {
  historyDialogRef.value?.open(row)
}

/** 题目类型展示：标签文案 + el-tag 颜色 */
function typeMeta(t: string): { label: string; tag: 'info' | 'danger' | 'success' | 'primary' | 'warning' } {
  switch (t) {
    case 'spj':
      return { label: 'SPJ', tag: 'danger' }
    case 'interactive':
      return { label: '交互题', tag: 'warning' }
    case 'grader':
      return { label: '函数式交互', tag: 'warning' }
    case 'objective':
      return { label: '客观题', tag: 'success' }
    case 'answer':
      return { label: '提交答案', tag: 'primary' }
    default:
      return { label: '普通', tag: 'info' }
  }
}

async function handleDelete(row: ProblemListItemVO) {
  try {
    await ElMessageBox.confirm(`确定删除题目「${row.title}」吗？删除后学生不可见。`, '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteProblem(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

// ---------------------------------------------------------------------------
// 批量删除（阶段100，并入本页）
// ---------------------------------------------------------------------------
const selectedProblems = ref<ProblemListItemVO[]>([])
const selectedProblemCount = computed(() => selectedProblems.value.length)
const batchDeleting = ref(false)
const batchDeleteResult = ref<BatchResultVO | null>(null)

function handleProblemSelectionChange(rows: ProblemListItemVO[]) {
  selectedProblems.value = rows
}

async function handleBatchDelete() {
  const ids = selectedProblems.value.map((r) => r.id)
  if (!ids.length) {
    ElMessage.warning('请先勾选要删除的题目')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认删除选中的 ${ids.length} 道题？删除为软删，学生将不可见。`,
      '批量删除确认',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  batchDeleting.value = true
  try {
    batchDeleteResult.value = await batchProblemDelete(ids)
    ElMessage.success('删除操作完成')
    selectedProblems.value = []
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    batchDeleting.value = false
  }
}

// ---------------------------------------------------------------------------
// 重测（整题）
// ---------------------------------------------------------------------------

/** 正在重测的题目 id（用于按钮 loading） */
const rejudgingId = ref<number | null>(null)

/** 整题重测：确认后重置该题全部提交记录（跳过判题中） */
async function handleRejudge(row: ProblemListItemVO) {
  const cnt = row.submitCount != null ? `全部 ${row.submitCount} 条` : '全部'
  try {
    await ElMessageBox.confirm(
      `将重测该题「${row.title}」${cnt}提交记录（含已 AC 的），判题中的记录会自动跳过。确定继续吗？`,
      '整题重测确认',
      { confirmButtonText: '开始重测', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  rejudgingId.value = row.id
  try {
    const res = await rejudgeProblem(row.id)
    const extra = res.skipped > 0 ? `，跳过 ${res.skipped} 条（判题中）` : ''
    ElMessage.success(`已提交重测：影响 ${res.affected} 条记录${extra}`)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    rejudgingId.value = null
  }
}

onMounted(async () => {
  load()
  loadTags()
  // 从题目页「编辑题目」跳来：?edit=<pid> 直接打开该题编辑弹窗
  const q = route.query.edit
  if (q != null && q !== '') {
    try {
      const d = await getProblemByPid(String(q))
      openEdit({
        id: d.id,
        pid: d.pid,
        title: d.title,
        difficulty: d.difficulty,
        timeMs: d.timeMs,
        memoryKb: d.memoryKb,
        type: d.type,
        isPublic: d.isPublic,
        tags: d.tags,
        updatedAt: d.updatedAt,
      } as ProblemListItemVO)
    } catch {
      // 拉不到就普通进列表
    }
  }
})
</script>

<template>
  <div class="problem-manage">
    <el-card shadow="never">
      <div class="toolbar">
        <div class="filter-bar">
          <el-input
            v-model="query.keyword"
            placeholder="搜索标题 / 编号"
            clearable
            class="filter-keyword"
            @keyup.enter="handleSearch"
          />
          <el-select
            v-model="query.difficulty"
            placeholder="全部难度"
            clearable
            class="filter-select"
          >
            <el-option v-for="d in 10" :key="d" :label="`难度 ${d}`" :value="d" />
          </el-select>
          <el-select
            v-model="query.hiddenStatus"
            placeholder="隐藏状态"
            clearable
            class="filter-select"
          >
            <el-option label="全部" value="" />
            <el-option label="已隐藏" value="hidden" />
            <el-option label="未隐藏" value="visible" />
          </el-select>
          <el-checkbox v-if="canInspectData" v-model="query.dataIssues" @change="handleSearch">
            仅显示测试数据异常
          </el-checkbox>
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
        <div class="toolbar-actions">
          <el-button
            v-if="selectedProblemCount > 0 && canBatchDelete"
            type="danger"
            :loading="batchDeleting"
            @click="handleBatchDelete"
          >
            批量删除（{{ selectedProblemCount }}）
          </el-button>
          <el-button v-if="userStore.can('problem.create')" type="primary" :icon="Plus" @click="openCreate">新建题目</el-button>
        </div>
      </div>

      <p v-if="query.dataIssues" class="data-issues-note">
        检查普通文本比对题的数据包是否缺失，以及可配对的测试点数量是否与登记一致。
      </p>
      <el-table
        v-loading="loading"
        :data="items"
        stripe
        @selection-change="handleProblemSelectionChange"
      >
        <el-table-column v-if="canBatchDelete" type="selection" width="46" />
        <el-table-column prop="pid" label="编号" width="100" />
        <el-table-column label="标题" min-width="260">
          <template #default="{ row }">
            <RouterLink :to="`/problems/${encodeURIComponent(row.pid)}`" target="_blank" class="admin-object-link" rel="noopener">{{ row.title }}</RouterLink>
            <el-tag v-if="row.dataIssue" size="small" type="danger" effect="plain" class="tag-hidden">
              {{ row.dataIssue }}
            </el-tag>
            <el-tag v-if="!row.isPublic" size="small" type="info" effect="plain" class="tag-hidden">
              已隐藏
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="难度" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.difficulty }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="typeMeta(row.type).tag" effect="plain">
              {{ typeMeta(row.type).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="公开" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.isPublic ? 'success' : 'warning'" effect="plain">
              {{ row.isPublic ? '是' : '否' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="时限" width="100" align="right">
          <template #default="{ row }">{{ formatTimeMs(row.timeMs) }}</template>
        </el-table-column>
        <el-table-column label="内存" width="100" align="right">
          <template #default="{ row }">{{ formatMemoryKb(row.memoryKb) }}</template>
        </el-table-column>
        <el-table-column label="更新时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="346" fixed="right">
          <template #default="{ row }">
            <el-button v-if="canEditRow(row)" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canOpenDataRow(row)" size="small" :icon="Upload" @click="openDataDialog(row)">数据</el-button>
            <el-button
              v-if="row.type === 'spj' && canOpenCheckerRow(row)"
              size="small"
              :icon="Upload"
              @click="openCheckerDialog(row)"
            >
              checker
            </el-button>
            <el-button
              v-if="row.type === 'interactive' && canOpenCheckerRow(row)"
              size="small"
              :icon="Upload"
              @click="openInteractorDialog(row)"
            >
              交互器
            </el-button>
            <el-button
              v-if="row.type === 'grader' && canOpenCheckerRow(row)"
              size="small"
              :icon="Upload"
              @click="openGraderDialog(row)"
            >
              grader
            </el-button>
            <el-button
              v-if="row.type === 'grader' && canOpenCheckerRow(row)"
              size="small"
              plain
              :icon="Upload"
              @click="openScorerDialog(row)"
            >
              scorer
            </el-button>
            <el-button
              v-if="canRejudge"
              size="small"
              type="warning"
              plain
              :icon="RefreshRight"
              :loading="rejudgingId === row.id"
              @click="handleRejudge(row)"
            >
              重测
            </el-button>
            <el-tooltip v-if="canRejudge" content="重测历史" placement="top" :show-after="200">
              <el-button size="small" plain :icon="Clock" class="btn-history" @click="openHistory(row)" />
            </el-tooltip>
            <el-button
              v-if="canDeleteRow(row)"
              size="small"
              type="danger"
              :icon="Delete"
              @click="handleDelete(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <BatchResultPanel :result="batchDeleteResult" unit="道题" />

      <div class="pager">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.size"
          :total="total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="load"
          @size-change="handleSearch"
        />
      </div>
    </el-card>

    <!-- 新建 / 编辑 dialog -->
    <ProblemEditDialog ref="editDialogRef" :tag-options="tagOptions" @saved="load" />

    <!-- 重测历史 dialog -->
    <ProblemHistoryDialog ref="historyDialogRef" />

    <!-- 测试数据 dialog -->
    <ProblemDataDialog ref="dataDialogRef" />

    <!-- checker dialog -->
    <ProblemCheckerDialog ref="checkerDialogRef" kind="checker" />

    <!-- interactor dialog（交互题） -->
    <ProblemCheckerDialog ref="interactorDialogRef" kind="interactor" />

    <!-- grader（函数式交互题）管理 -->
    <ProblemCheckerDialog ref="graderDialogRef" kind="grader" />

    <!-- scorer（外部评分器）管理 -->
    <ProblemCheckerDialog ref="scorerDialogRef" kind="scorer" />
  </div>
</template>

<style scoped>
.data-issues-note { margin: 0 0 12px; color: var(--oj-text-secondary); font-size: 13px; }
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 16px;
  flex-wrap: wrap;
  gap: 8px;
}

.filter-bar {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.filter-keyword {
  width: 260px;
}

.filter-select {
  width: 140px;
}

.toolbar-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.tag-hidden {
  margin-left: 8px;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
</style>
