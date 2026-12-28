<script setup lang="ts">
import RLink from '@/components/RLink.vue'
import UserName from '@/components/UserName.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Delete,
  Edit,
  Plus,
  Refresh,
  Search,
  User,
} from '@element-plus/icons-vue'
import {
  addContestParticipants,
  deleteContest,
  getContestParticipants,
  listContests,
} from '@/api/contest'
import type { ContestListItemVO, ParticipantVO } from '@/types/api'
import { formatDateTime, parseIdList, contestRuleLabel } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import { canWriteScoped } from '@/utils/perm'
import ContestEditDialog from '@/components/admin/ContestEditDialog.vue'
import { useListQuery } from '@/composables/useListQuery'

const route = useRoute()
const userStore = useUserStore()

const pageKind = computed<'homework' | 'contest'>(() =>
  route.meta.kind === 'homework' ? 'homework' : 'contest',
)
const isHomework = computed(() => pageKind.value === 'homework')

// 行操作按钮显隐（与后端一致：contest.delete 需再经 assertCanWrite；多校区 R8 按本校区判定）
const canCreateRow = () => userStore.can('contest.create')
const CONTEST_WRITE = { own: 'contest.edit.own', any: 'contest.edit.any', school: 'contest.edit.school' }
/** 该行是否可写（本校区任意（校级可跨校区）/ 本人是 owner） */
const canWriteRow = (row: ContestListItemVO) =>
  canWriteScoped(
    userStore.permissions,
    row.ownerId,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    row.campusId,
    CONTEST_WRITE,
  )
const canEditRow = (row: ContestListItemVO) => canWriteRow(row)
const canParticipantRow = () => userStore.can('contest.participant')
const canDeleteRow = (row: ContestListItemVO) => userStore.can('contest.delete') && canWriteRow(row)

const loading = ref(false)
const items = ref<ContestListItemVO[]>([])
const total = ref(0)

const { state, reset: resetQuery } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
    kw: '',
    status: '' as string,
  },
  debounceKeys: ['kw'],
})

const statusOptions = [
  { value: 'upcoming', label: '未开始' },
  { value: 'running', label: '进行中' },
  { value: 'ended', label: '已结束' },
]

function statusType(status: string) {
  if (status === 'running') return 'success'
  if (status === 'upcoming') return 'primary'
  return 'info'
}

function statusText(status: string) {
  if (status === 'running') return '进行中'
  if (status === 'upcoming') return '未开始'
  if (status === 'ended') return '已结束'
  return status
}

async function load() {
  loading.value = true
  try {
    const data = await listContests({
      page: state.page,
      size: state.size,
      keyword: state.kw || undefined,
      status: state.status || undefined,
      kind: pageKind.value,
    })
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  state.page = 1
  load()
}

function handleReset() {
  resetQuery()
}

// ---------------------------------------------------------------------------
// 新建 / 编辑 dialog（提取到 ContestEditDialog，供本页与比赛列表/详情页复用）
// ---------------------------------------------------------------------------

const editDialogRef = ref<InstanceType<typeof ContestEditDialog> | null>(null)

function openCreate() {
  editDialogRef.value?.openCreate(pageKind.value)
}

function openEdit(row: ContestListItemVO) {
  editDialogRef.value?.openEdit(row.id)
}

async function handleDelete(row: ContestListItemVO) {
  try {
    await ElMessageBox.confirm(`确定删除「${row.title}」吗？`, '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteContest(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

// ---------------------------------------------------------------------------
// 报名管理 dialog
// ---------------------------------------------------------------------------

const participantDialogVisible = ref(false)
const participantContestId = ref<number | null>(null)
const classHomeworkRoster = ref(false)
const participantLoading = ref(false)
const participants = ref<ParticipantVO[]>([])
const addIdsText = ref('')
const addingParticipants = ref(false)

async function openParticipants(row: ContestListItemVO) {
  participantContestId.value = row.id
  classHomeworkRoster.value = row.homeworkAudience === 'class'
  addIdsText.value = ''
  participantDialogVisible.value = true
  await loadParticipants()
}

async function loadParticipants() {
  if (participantContestId.value == null) return
  participantLoading.value = true
  try {
    participants.value = await getContestParticipants(participantContestId.value)
  } catch {
    participants.value = []
  } finally {
    participantLoading.value = false
  }
}

async function doAddParticipants() {
  if (participantContestId.value == null) return
  const ids = parseIdList(addIdsText.value)
  if (ids.length === 0) {
    ElMessage.warning('请输入有效的用户 ID（多个可用逗号/换行分隔）')
    return
  }
  addingParticipants.value = true
  try {
    await addContestParticipants(participantContestId.value, ids)
    ElMessage.success('添加成功')
    addIdsText.value = ''
    await loadParticipants()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    addingParticipants.value = false
  }
}

watch(pageKind, () => {
  state.page = 1
  load()
})

watch(() => route.query, (q, prev) => {
  if (q === prev) return
  load()
}, { deep: true })

onMounted(async () => {
  load()
  // 兼容入口：从其它页面跳来 ?create=1 直接打开新建弹窗（需有创建权限）
  if (route.query.create != null && userStore.can('contest.create')) {
    openCreate()
  }
  // 兼容入口：?edit=<id> 直接打开该比赛编辑弹窗
  const q = route.query.edit
  if (q != null && q !== '') {
    editDialogRef.value?.openEdit(Number(q))
  }
})
</script>

<template>
  <div class="contest-manage">
    <el-card shadow="never">
      <div class="toolbar">
        <div class="filter-bar">
          <el-input
            v-model="state.kw"
            placeholder="搜索标题"
            clearable
            class="filter-keyword"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="state.status" placeholder="全部状态" clearable class="filter-select">
            <el-option v-for="o in statusOptions" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
        <el-button v-if="canCreateRow()" type="primary" :icon="Plus" @click="openCreate">{{ isHomework ? '布置作业' : '新建比赛' }}</el-button>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="标题" min-width="200">
          <template #default="{ row }"><RLink :to="`${row.kind === 'homework' ? '/homework' : '/contests'}/${row.id}`" class="admin-object-link" target="_blank">{{ row.title }}</RLink></template>
        </el-table-column>
        <el-table-column v-if="!isHomework" label="赛制" width="80" align="center">
          <template #default="{ row }">{{ contestRuleLabel(row.rule) }}</template>
        </el-table-column>
        <el-table-column label="开始" width="150">
          <template #default="{ row }">{{ formatDateTime(row.beginAt) }}</template>
        </el-table-column>
        <el-table-column label="结束" width="150">
          <template #default="{ row }">{{ formatDateTime(row.endAt) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="problemCount" label="题数" width="70" align="right" />
        <el-table-column prop="participantCount" label="人数" width="70" align="right" />
        <!-- @vue-generic {ContestListItemVO} -->
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button v-if="canEditRow(row)" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canParticipantRow()" size="small" :icon="User" @click="openParticipants(row)">{{ row.kind === 'homework' ? '名单' : '报名' }}</el-button>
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

      <div class="pager">
        <el-pagination
          v-model:current-page="state.page"
          v-model:page-size="state.size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="load"
          @size-change="handleSearch"
        />
      </div>
    </el-card>

    <!-- 新建 / 编辑 dialog -->
    <ContestEditDialog ref="editDialogRef" @saved="load" />

    <!-- 报名管理 dialog -->
    <el-dialog v-model="participantDialogVisible" title="参与名单" width="640px" destroy-on-close>
      <p v-if="classHomeworkRoster">按班级布置的作业，可通过「编辑」调整班级范围。</p>
      <div v-else class="add-row">
        <el-input
          v-model="addIdsText"
          type="textarea"
          :rows="2"
          placeholder="批量添加参与者：粘贴用户 ID，多个用逗号/换行/空格分隔"
        />
        <el-button
          type="primary"
          :loading="addingParticipants"
          class="add-btn"
          @click="doAddParticipants"
        >
          批量添加
        </el-button>
      </div>

      <el-table v-loading="participantLoading" :data="participants" size="small" class="participant-table">
        <el-table-column prop="userId" label="ID" width="80" />
        <el-table-column prop="username" label="用户名" min-width="140">
          <template #default="{ row }"><UserName :user-id="row.userId" :name="row.username" fallback="—" plain /></template>
        </el-table-column>
        <el-table-column prop="realname" label="姓名" min-width="120">
          <template #default="{ row }"><UserName :user-id="row.userId" :name="row.realname || '-'" plain /></template>
        </el-table-column>
        <el-table-column label="来源" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.fromClazz" size="small" type="info" effect="plain">班级</el-tag>
            <el-tag v-else size="small" type="success" effect="plain">报名</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="submitCount" label="提交数" width="90" align="right" />
      </el-table>
    </el-dialog>
  </div>
</template>

<style scoped>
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
  width: 240px;
}

.filter-select {
  width: 140px;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.add-row {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  margin-bottom: 12px;
}

.add-btn {
  flex-shrink: 0;
}

.participant-table {
  width: 100%;
}
</style>
