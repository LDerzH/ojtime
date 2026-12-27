<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowDown, Download, Plus, Refresh, Search, Upload } from '@element-plus/icons-vue'
import { getGrades, listUsers, updateUser, getUserDetail } from '@/api/adminUser'
import { exportUsersBlob } from '@/api/batch'
import { listEnabledGrades } from '@/api/grade'
import { listRoles } from '@/api/role'
import { fillRealname } from '@/api/realname'
import { listClazz } from '@/api/clazz'
import { listEnabledCampuses } from '@/api/campus'
import type {
  AdminUserUpdateRequest, AdminUserVO, AdminUserDetailVO, BatchGradeResultVO, BatchRolesResultVO,
  CampusVO, ClazzListItemVO, GradeVO, RoleVO,
} from '@/types/api'
import { useUserStore } from '@/stores/user'
import { useListQuery } from '@/composables/useListQuery'
import UserBatchGradeDialog from '@/components/admin/UserBatchGradeDialog.vue'
import UserBatchGradeResultDialog from '@/components/admin/UserBatchGradeResultDialog.vue'
import UserBatchRoleDialog from '@/components/admin/UserBatchRoleDialog.vue'
import UserBatchRoleResultDialog from '@/components/admin/UserBatchRoleResultDialog.vue'
import UserCreateDialog from '@/components/admin/UserCreateDialog.vue'
import UserResetPasswordDialog from '@/components/admin/UserResetPasswordDialog.vue'
import UserRenameDialog from '@/components/admin/UserRenameDialog.vue'
import UserRoleAssignDialog from '@/components/admin/UserRoleAssignDialog.vue'
import CampusStudentGrantDialog from '@/components/admin/CampusStudentGrantDialog.vue'
import UserImportDialog from '@/components/admin/UserImportDialog.vue'
import MuteUserDialog from '@/components/admin/MuteUserDialog.vue'
import MarkdownView from '@/components/MarkdownView.vue'
import { downloadBlob, todayStamp } from '@/utils/download'

const userStore = useUserStore()

// 列表 / 筛选（状态进 URL，返回时保留筛选/分页）
const loading = ref(false)
const items = ref<AdminUserVO[]>([])
const total = ref(0)
const route = useRoute()
const router = useRouter()
// URL 短名：page, size, kw(关键字), gradeId, clazzId, roleId, unverified
const { state, reset: resetQuery } = useListQuery({
  defaults: {
    page: 1, size: 20, kw: '',
    // 年级筛选（阶段97）：按年级字典 id 过滤（原年级文本列已停用）
    gradeId: undefined as number | undefined,
    clazzId: undefined as number | undefined,
    roleId: undefined as number | undefined,
    // 多校区 R7：按校区筛选（>1 个校区时才显示下拉）
    campusId: undefined as number | undefined,
    unverified: false,
  },
  debounceKeys: ['kw'],
})
const gradeOptions = ref<string[]>([])
const clazzOptions = ref<ClazzListItemVO[]>([])
const roleOptions = ref<RoleVO[]>([])
const campusOptions = ref<CampusVO[]>([])
const fullRoleAccess = computed(() => userStore.can('role.manage'))
const canAssignRole = computed(() => fullRoleAccess.value || userStore.can('user.role.assign'))
const assignableRoles = computed(() => roleOptions.value.filter(role =>
  role.name !== '审核组（已停用）' && (fullRoleAccess.value || ['学生', '受限学生'].includes(role.name)),
))
/** 年级字典（带 id，与「年级班级」管理页同源；行内编辑与筛选联动用） */
const gradeDict = ref<GradeVO[]>([])

async function loadGrades() {
  try { gradeOptions.value = await getGrades() } catch { /* 拦截器统一提示 */ }
}
async function loadGradeDict() {
  try { gradeDict.value = await listEnabledGrades() } catch { /* 拦截器统一提示 */ }
}
async function loadClazzOptions() {
  try { clazzOptions.value = (await listClazz({ page: 1, size: 100 })).items } catch { /* 拦截器统一提示 */ }
}
async function loadRoleOptions() {
  try { roleOptions.value = await listRoles() } catch { /* 拦截器统一提示 */ }
}
async function loadCampuses() {
  try { campusOptions.value = await listEnabledCampuses() } catch { /* 拦截器统一提示 */ }
}
/** 多校区 R7：多于 1 个校区才显示校区选择（单校区行为不变） */
const multiCampus = computed(() => campusOptions.value.length > 1)
async function load() {
  loading.value = true
  try {
    const data = await listUsers({
      page: state.page, size: state.size, keyword: state.kw || undefined,
      gradeId: state.gradeId, clazzId: state.clazzId, roleId: state.roleId,
      campusId: state.campusId,
      unverified: state.unverified || undefined,
    })
    items.value = data.items
    total.value = data.total
  } catch { /* 拦截器统一提示 */ } finally { loading.value = false }
}
function handleSearch() { state.page = 1; load() }
function handleReset() {
  resetQuery()
  load()
}

/** 筛选栏：年级下拉选项（多校区 R7：选了校区 → 只列该校区的年级） */
const filterGradeOptions = computed(() => {
  if (state.campusId == null) return gradeDict.value
  return gradeDict.value.filter((g) => g.campusId == null || g.campusId === state.campusId)
})
/** 筛选栏：班级下拉选项（选中年级 → 只列该年级下的班；年级清空 → 全部班级） */
const filteredClazzOptions = computed(() => {
  let list = clazzOptions.value
  if (state.campusId != null) {
    list = list.filter((c) => c.campusId == null || c.campusId === state.campusId)
  }
  if (state.gradeId == null) return list
  return list.filter((c) => c.gradeId === state.gradeId)
})
/** 多校区 R7：校区筛选变化 → 清掉不属于该校区的年级/班级，再触发查询 */
function handleCampusFilterChange() {
  if (state.gradeId != null && !filterGradeOptions.value.some((g) => g.id === state.gradeId)) {
    state.gradeId = undefined
  }
  if (state.clazzId != null && !filteredClazzOptions.value.some((c) => c.id === state.clazzId)) {
    state.clazzId = undefined
  }
  handleSearch()
}
/** 年级变化：已选班级若不属于新年级 → 清空，再触发查询 */
function handleGradeChange() {
  if (state.clazzId != null && !filteredClazzOptions.value.some((c) => c.id === state.clazzId)) {
    state.clazzId = undefined
  }
  handleSearch()
}

// 行内编辑（实名 / 年级 / 班级 / 状态）
const editingId = ref<number | null>(null)
const savingId = ref<number | null>(null)
const editForm = reactive({
  realname: '', cultureClass: '', gradeId: undefined as number | undefined,
  status: 0, clazzId: undefined as number | undefined,
  // 多校区 R7：校区 + 改校区时是否同时清空年级/班级（默认清空）
  campusId: undefined as number | undefined,
  clearPlacement: true,
})

/** 多校区 R7：编辑中的行是否改了校区 */
const campusDirty = computed(() => {
  const row = items.value.find((x) => x.id === editingId.value)
  return !!row && editForm.campusId != null && editForm.campusId !== row.campusId
})

/** 行内编辑：年级下拉选项（按所选校区联动） */
const editGradeOptions = computed(() => {
  if (editForm.campusId == null) return gradeDict.value
  return gradeDict.value.filter((g) => g.campusId == null || g.campusId === editForm.campusId)
})

/** 多校区 R7：行内改校区 —— 清空勾选时同时清掉年级/班级；保留时把不属于新校区的选择清掉 */
function handleEditCampusChange() {
  if (editForm.clearPlacement) {
    editForm.gradeId = undefined
    editForm.clazzId = undefined
    return
  }
  if (editForm.gradeId != null && !editGradeOptions.value.some((g) => g.id === editForm.gradeId)) {
    editForm.gradeId = undefined
  }
  if (editForm.clazzId != null && !editClazzOptions.value.some((c) => c.id === editForm.clazzId)) {
    editForm.clazzId = undefined
  }
}

/** 多校区 R7：勾上「同时清空」→ 立刻清掉表单里的年级/班级选择 */
function handleEditClearPlacementChange(val: boolean | string | number) {
  if (val) {
    editForm.gradeId = undefined
    editForm.clazzId = undefined
  }
}

/** 行内编辑：班级下拉选项（按所选校区 / 年级联动） */
const editClazzOptions = computed(() => {
  let list = clazzOptions.value
  if (editForm.campusId != null) {
    list = list.filter((c) => c.campusId == null || c.campusId === editForm.campusId)
  }
  if (!editForm.gradeId) return list
  return list.filter((c) => c.gradeId === editForm.gradeId)
})
/** 按年级名取字典 id（兼容仅存 grade 文本的旧数据） */
function gradeIdOfName(name?: string | null): number | undefined {
  if (!name) return undefined
  return gradeDict.value.find((g) => g.name === name)?.id
}
/** 按年级 id 取名称（年级列展示兜底：grade 文本为空时用字典名） */
function gradeNameOf(id?: number | null): string {
  if (id == null) return ''
  return gradeDict.value.find((g) => g.id === id)?.name ?? ''
}
function startEdit(row: AdminUserVO) {
  editingId.value = row.id
  editForm.realname = row.realname ?? ''
  editForm.cultureClass = row.cultureClass ?? ''
  editForm.gradeId = row.gradeId ?? gradeIdOfName(row.grade)
  editForm.status = row.status
  editForm.clazzId = row.clazzIds && row.clazzIds.length ? row.clazzIds[0] : undefined
  editForm.campusId = row.campusId ?? undefined
  editForm.clearPlacement = true
}
/** 年级变化：已选班级若不属于新年级 → 清空（年级改由 gradeId 提交给后端） */
function handleEditGradeChange() {
  if (editForm.clazzId != null && !editClazzOptions.value.some((c) => c.id === editForm.clazzId)) {
    editForm.clazzId = undefined
  }
}
function cancelEdit() { editingId.value = null }

// ---------------- 代实名（管理员替用户填写实名，直接通过） ----------------
const realnameDialogVisible = ref(false)
const realnameSaving = ref(false)
const realnameForm = reactive({
  userId: 0,
  username: '',
  realname: '',
  cultureClass: '',
  isStaff: false,
  gradeId: undefined as number | undefined,
  clazzId: undefined as number | undefined,
})

/** 代实名：班级下拉选项（按所选年级联动） */
const realnameClazzOptions = computed(() => {
  if (!realnameForm.gradeId) return clazzOptions.value
  return clazzOptions.value.filter((c) => c.gradeId === realnameForm.gradeId)
})

// ---------------- 行操作（编辑 + 更多下拉，同一行） ----------------
function onRowCommand(command: string, row: AdminUserVO) {
  switch (command) {
    case 'realname': openRealnameDialog(row); break
    case 'reset': openResetDialog(row); break
    case 'rename': openRenameDialog(row); break
    case 'role': openRoleDialog(row); break
    case 'community': communityDialogRef.value?.open(row); break
    case 'mute': openMuteDialog(row); break
  }
}

// ---------------- 用户详情弹窗（点用户名） ----------------
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<AdminUserDetailVO | null>(null)

/** ISO 时间 → 本地可读（空值 → —） */
function fmtTime(s: string | null | undefined): string {
  if (!s) return '—'
  try { return new Date(s).toLocaleString('zh-CN', { hour12: false }) } catch { return s }
}

/**
 * 打开该用户的个人主页（/user/:id）。
 * 管理员在用户管理里想看看这个人在站内的实际主页（题解、提交、简介等）时用。
 */
function gotoUserProfile() {
  const id = detail.value?.id
  if (!id) return
  detailVisible.value = false
  const target = `/user/${id}`
  // 在新标签页打开，避免把后台页面的筛选/分页状态冲掉
  const win = window.open(target, '_blank')
  if (!win) {
    router.push(target)
  }
}

async function openUserDetail(row: AdminUserVO) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await getUserDetail(row.id)
  } catch { /* 拦截器统一提示 */ } finally {
    detailLoading.value = false
  }
}

// ---------------- 代实名弹窗 ----------------
function openRealnameDialog(row: AdminUserVO) {
  realnameForm.userId = row.id
  realnameForm.username = row.username
  realnameForm.realname = row.realname ?? ''
  realnameForm.cultureClass = row.cultureClass ?? ''
  realnameForm.isStaff = !!row.isTeacher
  realnameForm.gradeId = row.gradeId ?? gradeIdOfName(row.grade)
  realnameForm.clazzId = row.clazzIds && row.clazzIds.length ? row.clazzIds[0] : undefined
  realnameDialogVisible.value = true
}

function onRealnameGradeChange() {
  if (realnameForm.clazzId != null && !realnameClazzOptions.value.some((c) => c.id === realnameForm.clazzId)) {
    realnameForm.clazzId = undefined
  }
}

async function submitRealnameFill() {
  if (!realnameForm.realname.trim()) {
    ElMessage.warning('请填写真实姓名')
    return
  }
  // 教师/管理员无年级；学生必须选年级
  if (!realnameForm.isStaff && !realnameForm.gradeId) {
    ElMessage.warning('请选择年级')
    return
  }
  realnameSaving.value = true
  try {
    await fillRealname(realnameForm.userId, {
      realname: realnameForm.realname.trim(),
      cultureClass: realnameForm.isStaff ? undefined : realnameForm.cultureClass.trim(),
      gradeId: realnameForm.isStaff ? undefined : realnameForm.gradeId,
      clazzId: realnameForm.isStaff ? undefined : realnameForm.clazzId,
    })
    ElMessage.success('已替该用户完成实名认证')
    realnameDialogVisible.value = false
    load()
  } catch { /* 拦截器统一提示 */ } finally {
    realnameSaving.value = false
  }
}
async function saveEdit(row: AdminUserVO) {
  if (editingId.value == null) return
  savingId.value = row.id
  try {
    const payload: AdminUserUpdateRequest = {
      realname: editForm.realname, gradeId: editForm.gradeId, status: editForm.status,
    }
    if (!row.isStaff) {
      payload.cultureClass = editForm.cultureClass.trim()
    }
    // 多校区 R7：改了校区 → 一并提交校区 + 是否同时清空年级/班级
    if (campusDirty.value && editForm.campusId != null) {
      payload.campusId = editForm.campusId
      payload.clearPlacement = editForm.clearPlacement
    }
    // 学生：可改 / 清空班级（0 = 清空）；教师/管理员的班级只读，不动
    if (!row.isStaff) {
      payload.clazzId = editForm.clazzId ?? 0
    }
    const updated = await updateUser(row.id, payload)
    // 就地更新，避免整页刷新
    const idx = items.value.findIndex((x) => x.id === row.id)
    if (idx >= 0) items.value[idx] = { ...items.value[idx], ...updated }
    ElMessage.success('已保存')
    editingId.value = null
    loadGrades() // 年级取值可能新增，刷新下拉
  } catch { /* 拦截器统一提示 */ } finally { savingId.value = null }
}

// 勾选态 / 批量操作编排
const selectedRows = ref<AdminUserVO[]>([])
const batchGradeBusy = ref(false) // 由子组件 busy 事件同步，用于工具栏按钮 loading
function handleSelectionChange(rows: AdminUserVO[]) { selectedRows.value = rows }
const selectedCount = computed(() => selectedRows.value.length)
/** 是否显示批量类按钮（勾选用户且具备 user.manage 时） */
const showBatchActions = computed(() => selectedCount.value > 0 && userStore.can('user.manage'))
/** 是否显示批量设置角色按钮 */
const showBatchRole = computed(() =>
  selectedCount.value > 0 && canAssignRole.value
)

const batchGradeDialogRef = ref<InstanceType<typeof UserBatchGradeDialog>>()
const batchGradeResultRef = ref<InstanceType<typeof UserBatchGradeResultDialog>>()
const batchRoleDialogRef = ref<InstanceType<typeof UserBatchRoleDialog>>()
const batchRoleResultRef = ref<InstanceType<typeof UserBatchRoleResultDialog>>()
const createDialogRef = ref<InstanceType<typeof UserCreateDialog>>()
const resetDialogRef = ref<InstanceType<typeof UserResetPasswordDialog>>()
const renameDialogRef = ref<InstanceType<typeof UserRenameDialog>>()
const roleDialogRef = ref<InstanceType<typeof UserRoleAssignDialog>>()
const communityDialogRef = ref<InstanceType<typeof CampusStudentGrantDialog>>()
const canAssignCommunity = computed(() => userStore.can(['role.manage', 'student.community.assign']))
function canManageStudentCommunity(row: AdminUserVO) {
  return canAssignCommunity.value && !row.isOwner && !row.isSystem
    && (row.roles ?? []).some(role => role.name === '学生')
    && !(row.roles ?? []).some(role => role.name === '受限学生')
}
const importDialogRef = ref<InstanceType<typeof UserImportDialog>>()
const muteDialogRef = ref<InstanceType<typeof MuteUserDialog>>()

function openBatchGradeDialog() {
  if (selectedRows.value.length === 0) { ElMessage.warning('请先勾选用户'); return }
  batchGradeDialogRef.value?.open(selectedRows.value)
}
function onBatchGradeSuccess(res: BatchGradeResultVO) {
  batchGradeResultRef.value?.open(res)
  loadGrades()
  load()
}
function openBatchRoleDialog() {
  if (selectedRows.value.length === 0) { ElMessage.warning('请先勾选用户'); return }
  batchRoleDialogRef.value?.open(selectedRows.value)
}
function onBatchRoleSuccess(res: BatchRolesResultVO) {
  batchRoleResultRef.value?.open(res)
  load()
}
function openCreateDialog() { createDialogRef.value?.open() }
function onCreateSuccess() { load(); loadGrades() }
function openResetDialog(row: AdminUserVO) {
  if (row.isOwner || row.isSystem) { ElMessage.warning('受保护账号（站点所有者/系统账号）不可被他人重置密码'); return }
  resetDialogRef.value?.open(row)
}
/** 145：管理员修改用户名（不扣费 / 无冷却） */
function openRenameDialog(row: AdminUserVO) {
  if (row.isOwner || row.isSystem) { ElMessage.warning('受保护账号（站点所有者/系统账号）不可修改用户名'); return }
  renameDialogRef.value?.open(row)
}
/** 改名成功：就地更新该行（新用户名立即显示） */
function onRenameSuccess(updated: AdminUserVO) {
  const idx = items.value.findIndex((x) => x.id === updated.id)
  if (idx >= 0) items.value[idx] = { ...items.value[idx], ...updated }
}
function openRoleDialog(row: AdminUserVO) {
  if (row.isOwner || row.isSystem) { ElMessage.warning('受保护账号（站点所有者/系统账号）权限恒为全量，不可修改角色'); return }
  roleDialogRef.value?.open(row)
}
function onRoleAssignSuccess() { load() }
function openImportDialog() { importDialogRef.value?.open() }
function onImportSuccess() { load(); loadGrades() }
/** 阶段99：从名册直接禁言该用户（权限 mute.apply） */
function openMuteDialog(row: AdminUserVO) {
  muteDialogRef.value?.open({ id: row.id, username: row.username })
}

// 导出用户 Excel（阶段100 并入，权限 user.view）
const exportingUsers = ref(false)

async function handleExportUsers() {
  exportingUsers.value = true
  try {
    const blob = await exportUsersBlob()
    downloadBlob(blob, `用户导出-${todayStamp()}.xlsx`)
    ElMessage.success('用户数据已导出')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    exportingUsers.value = false
  }
}

function roleTagColor(name: string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (name === '管理员') return 'danger'
  if (name === '教师') return 'warning'
  if (name === '学生') return 'info'
  return 'primary'
}
function rowClassName({ row }: { row: AdminUserVO }): string {
  return row.realname ? '' : 'row-unverified'
}

onMounted(() => { loadGrades(); loadGradeDict(); loadClazzOptions(); loadRoleOptions(); loadCampuses(); load() })

// URL query 变化（前进 / 后退 / 筛选同步）→ 重新加载
watch(() => route.query, load, { deep: true })
</script>

<template>
  <div class="user-manage">
    <el-card shadow="never">
      <!-- 第一行：筛选条件（右端：搜索 / 重置） -->
      <div class="filter-bar">
        <div class="filter-fields">
          <el-input
            v-model="state.kw" placeholder="搜索用户名 / 实名" clearable
            class="filter-keyword" @keyup.enter="handleSearch"
          />
          <el-select
            v-if="multiCampus" v-model="state.campusId" placeholder="校区" clearable
            class="filter-select" @change="handleCampusFilterChange"
          >
            <el-option v-for="c in campusOptions" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
          <el-select
            v-model="state.gradeId" placeholder="年级" clearable class="filter-select"
            @change="handleGradeChange"
          >
            <el-option v-for="g in filterGradeOptions" :key="g.id" :label="g.name" :value="g.id" />
          </el-select>
          <el-select
            v-model="state.clazzId" placeholder="班级" clearable filterable
            class="filter-select" @change="handleSearch"
          >
            <el-option v-for="c in filteredClazzOptions" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
          <el-select
            v-model="state.roleId" placeholder="角色" clearable filterable
            class="filter-role" @change="handleSearch"
          >
            <el-option v-for="r in roleOptions" :key="r.id" :label="r.name" :value="r.id" />
          </el-select>
          <el-checkbox v-model="state.unverified" @change="handleSearch">只看未实名</el-checkbox>
        </div>
        <div class="filter-actions">
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
      </div>

      <!-- 第二行：操作区（左：已选；右：整组按钮，不换行） -->
      <div class="action-bar">
        <span v-if="selectedCount > 0" class="batch-info">
          已选 <b class="oj-num">{{ selectedCount }}</b> 人
        </span>
        <div class="action-buttons">
          <el-button
            v-if="userStore.can('user.view')"
            :icon="Download"
            :loading="exportingUsers"
            @click="handleExportUsers"
          >
            导出 Excel
          </el-button>
          <el-button v-if="showBatchActions" :loading="batchGradeBusy" @click="openBatchGradeDialog">
            批量设年级
          </el-button>
          <el-button v-if="showBatchRole" @click="openBatchRoleDialog">批量设置角色</el-button>
          <el-button
            v-if="userStore.can('user.manage')" type="primary" :icon="Plus"
            @click="openCreateDialog"
          >添加用户</el-button>
          <el-button v-if="userStore.can('user.manage')" :icon="Upload" @click="openImportDialog">
            批量导入
          </el-button>
        </div>
      </div>

      <el-table
        v-loading="loading" :data="items" stripe style="width: 100%"
        :row-class-name="rowClassName" @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="46" />
        <!-- @vue-generic {AdminUserVO} -->
        <el-table-column label="用户名" min-width="110" show-overflow-tooltip>
          <template #default="{ row }">
            <UserName :user-id="row.id" :name="row.username" class="oj-num username-cell" plain />
            <el-tag v-if="row.isOwner" size="small" type="danger" effect="plain" class="owner-tag">
              所有者
            </el-tag>
            <el-tag v-else-if="row.isSystem" size="small" type="warning" effect="plain" class="owner-tag">
              系统账号
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="实名" min-width="88" show-overflow-tooltip>
          <template #default="{ row }">
            <el-input v-if="editingId === row.id" v-model="editForm.realname" size="small" placeholder="实名" />
            <template v-else>
              <span v-if="row.realname"><UserName :user-id="row.id" :name="row.realname" plain /></span>
              <el-tag v-else size="small" type="warning" effect="plain">未实名</el-tag>
            </template>
          </template>
        </el-table-column>
        <el-table-column v-if="multiCampus" label="校区" min-width="130">
          <template #default="{ row }">
            <template v-if="editingId === row.id && multiCampus">
              <el-select
                v-model="editForm.campusId" size="small" placeholder="校区"
                class="campus-edit-select" @change="handleEditCampusChange"
              >
                <el-option v-for="c in campusOptions" :key="c.id" :label="c.name" :value="c.id" />
              </el-select>
              <el-checkbox
                v-if="campusDirty" v-model="editForm.clearPlacement" size="small"
                class="campus-clear-check" @change="handleEditClearPlacementChange"
              >
                同时清空年级/班级
              </el-checkbox>
            </template>
            <span v-else-if="row.campusName">{{ row.campusName }}</span>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="年级" width="86">
          <template #default="{ row }">
            <el-select
              v-if="editingId === row.id" v-model="editForm.gradeId" size="small" placeholder="年级"
              filterable clearable :disabled="campusDirty && editForm.clearPlacement"
              @change="handleEditGradeChange"
            >
              <el-option v-for="g in editGradeOptions" :key="g.id" :label="g.name" :value="g.id" />
            </el-select>
            <span v-else>{{ row.grade || gradeNameOf(row.gradeId) || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="教学班" min-width="96">
          <template #default="{ row }">
            <template v-if="editingId === row.id">
              <el-select
                v-if="!row.isStaff" v-model="editForm.clazzId" size="small" placeholder="班级"
                filterable clearable class="clazz-edit-select"
                :disabled="campusDirty && editForm.clearPlacement"
              >
                <el-option v-for="c in editClazzOptions" :key="c.id" :label="c.name" :value="c.id" />
              </el-select>
              <el-tooltip v-else content="教师/管理员的班级请在「年级班级」中管理" placement="top">
                <span class="muted staff-clazz-readonly">教师/管理员班级只读</span>
              </el-tooltip>
            </template>
            <template v-else>
              <span v-if="row.clazzNames && row.clazzNames.length">{{ row.clazzNames.join('、') }}</span>
              <span v-else class="muted">-</span>
            </template>
          </template>
        </el-table-column>
        <el-table-column label="文化课班级" min-width="104" show-overflow-tooltip>
          <template #default="{ row }">
            <template v-if="editingId === row.id">
              <el-input v-if="!row.isStaff" v-model="editForm.cultureClass" size="small" maxlength="32" placeholder="如 高一3班" />
              <span v-else class="muted">-</span>
            </template>
            <template v-else>
              <span v-if="row.cultureClass">{{ row.cultureClass }}</span>
              <span v-else class="muted">-</span>
            </template>
          </template>
        </el-table-column>
        <el-table-column label="角色" min-width="110" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.isOwner" class="owner-role-note">
              <el-tooltip content="站点所有者权限恒为全量，不受角色影响、不可修改" placement="top">
                <el-tag size="small" type="danger" effect="plain">站点所有者</el-tag>
              </el-tooltip>
            </span>
            <span v-else-if="row.isSystem" class="owner-role-note">
              <el-tooltip content="系统账号权限恒为全量，不受角色影响、不可修改" placement="top">
                <el-tag size="small" type="warning" effect="plain">系统账号</el-tag>
              </el-tooltip>
            </span>
            <span v-else-if="row.roles && row.roles.length" class="role-tags">
              <el-tag
                v-for="r in row.roles" :key="r.id" size="small" effect="plain"
                :type="roleTagColor(r.name)"
              >
                {{ r.name }}
              </el-tag>
            </span>
            <span v-else class="muted">未分配</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="80" align="center">
          <template #default="{ row }">
            <el-select v-if="editingId === row.id" v-model="editForm.status" size="small">
              <el-option label="正常" :value="0" />
              <el-option label="禁用" :value="1" />
            </el-select>
            <el-tag v-else size="small" :type="row.status === 0 ? 'success' : 'info'" effect="plain">
              {{ row.status === 0 ? '正常' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="创建" width="96">
          <template #default="{ row }">{{ (row.createdAt || '').slice(0, 10) }}</template>
        </el-table-column>
        <!-- @vue-generic {AdminUserVO} -->
        <el-table-column label="操作" width="195" fixed="right" class-name="row-op-cell">
          <template #default="{ row }">
            <template v-if="editingId === row.id">
              <el-button size="small" type="primary" :loading="savingId === row.id" @click="saveEdit(row)">
                保存
              </el-button>
              <el-button size="small" @click="cancelEdit">取消</el-button>
            </template>
            <template v-else-if="userStore.can('user.manage') || canAssignRole">
              <template v-if="userStore.can('user.manage')">
                <el-button size="small" @click="startEdit(row)">编辑</el-button>
              </template>
              <el-dropdown trigger="click" class="row-more" @command="(c: string) => onRowCommand(c, row)">
                <el-button size="small">更多<el-icon class="el-icon--right"><ArrowDown /></el-icon></el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item v-if="userStore.can('realname.review') || userStore.can('user.manage')" command="realname">实名认证</el-dropdown-item>
                    <el-dropdown-item v-if="userStore.can('user.manage')" command="reset" :disabled="row.isOwner || row.isSystem">重置密码</el-dropdown-item>
                    <el-dropdown-item v-if="userStore.can('user.manage')" command="rename" :disabled="row.isOwner || row.isSystem">修改用户名</el-dropdown-item>
                    <el-dropdown-item v-if="canAssignRole" command="role" :disabled="row.isOwner || row.isSystem">设置角色</el-dropdown-item>
                    <el-dropdown-item v-if="canManageStudentCommunity(row)" command="community">分配社区协作权限</el-dropdown-item>
                    <el-dropdown-item v-if="userStore.can('mute.apply')" command="mute" divided>禁言</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </template>
            <template v-else-if="userStore.can('mute.apply')">
              <el-button size="small" @click="openMuteDialog(row)">禁言</el-button>
            </template>
            <el-button v-if="editingId !== row.id" size="small" link type="primary" @click="openUserDetail(row)">
              详情
            </el-button>

          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="state.page" v-model:page-size="state.size" :total="total"
          :page-sizes="[10, 20, 50, 100]" layout="total, sizes, prev, pager, next, jumper"
          @current-change="load" @size-change="handleSearch"
        />
      </div>
    </el-card>

    <!-- 添加用户 dialog（阶段38） -->
    <UserCreateDialog ref="createDialogRef" @success="onCreateSuccess" />
    <!-- 重置密码 dialog -->
    <UserResetPasswordDialog ref="resetDialogRef" />
    <!-- 改名 dialog（145） -->
    <UserRenameDialog ref="renameDialogRef" @success="onRenameSuccess" />
    <!-- 角色分配 dialog（阶段31） -->
    <UserRoleAssignDialog ref="roleDialogRef" :role-options="assignableRoles" :limited="!fullRoleAccess" @success="onRoleAssignSuccess" />
    <CampusStudentGrantDialog ref="communityDialogRef" />
    <!-- 批量设年级 dialog（阶段42：由行内改为按钮弹窗，纳入操作区） -->
    <UserBatchGradeDialog
      ref="batchGradeDialogRef" :grade-options="gradeOptions"
      @success="onBatchGradeSuccess" @busy="batchGradeBusy = $event"
    />
    <!-- 批量设置角色 dialog（阶段42） -->
    <UserBatchRoleDialog ref="batchRoleDialogRef" :role-options="assignableRoles" :limited="!fullRoleAccess" @success="onBatchRoleSuccess" />
    <!-- 批量设置角色结果 -->
    <UserBatchRoleResultDialog ref="batchRoleResultRef" />
    <!-- 批量设年级结果 -->
    <UserBatchGradeResultDialog ref="batchGradeResultRef" />
    <!-- 批量导入 dialog（阶段37） -->
    <UserImportDialog ref="importDialogRef" @success="onImportSuccess" />
    <!-- 禁言 dialog（阶段99） -->
    <MuteUserDialog ref="muteDialogRef" />

    <!-- 用户详情（点用户名弹窗，只读） -->
    <el-dialog v-model="detailVisible" title="用户信息" width="560px" append-to-body>
      <div v-loading="detailLoading" class="ud-body">
        <template v-if="detail">
          <div class="ud-group">
            <div class="ud-group-title">账号</div>
            <div class="ud-row"><span class="ud-k">ID</span><span class="ud-v oj-num">{{ detail.id }}</span></div>
            <div class="ud-row"><span class="ud-k">用户名</span><span class="ud-v oj-num"><UserName :user-id="detail.id" :name="detail.username" plain /></span>
              <el-tag v-if="detail.isOwner" size="small" type="danger" effect="plain">所有者</el-tag>
              <el-tag v-else-if="detail.isSystem" size="small" type="warning" effect="plain">系统账号</el-tag>
            </div>
            <div class="ud-row"><span class="ud-k">邮箱</span><span class="ud-v">{{ detail.email || '—' }}</span></div>
            <div class="ud-row"><span class="ud-k">状态</span><span class="ud-v">
              <el-tag :type="detail.status === 0 ? 'success' : 'info'" size="small" effect="plain">{{ detail.status === 0 ? '正常' : '禁用' }}</el-tag>
            </span></div>
            <div class="ud-row"><span class="ud-k">注册时间</span><span class="ud-v">{{ fmtTime(detail.createdAt) }}</span></div>
            <div class="ud-row"><span class="ud-k">最后登录</span><span class="ud-v">{{ fmtTime(detail.lastLoginAt) }}</span></div>
          </div>
          <div class="ud-group">
            <div class="ud-group-title">身份</div>
            <div class="ud-row"><span class="ud-k">真实姓名</span><span class="ud-v"><UserName :user-id="detail.id" :name="detail.realname" fallback="—" plain /></span></div>
            <div class="ud-row"><span class="ud-k">实名状态</span><span class="ud-v">{{ detail.realnameStatusLabel }}</span></div>
            <div class="ud-row"><span class="ud-k">年级</span><span class="ud-v">{{ detail.grade || '—' }}</span></div>
            <div class="ud-row"><span class="ud-k">教学班</span><span class="ud-v">{{ detail.clazzNames.length ? detail.clazzNames.join('、') : '—' }}</span></div>
            <div class="ud-row"><span class="ud-k">文化课班级</span><span class="ud-v">{{ detail.cultureClass || '—' }}</span></div>
            <div class="ud-row"><span class="ud-k">角色</span><span class="ud-v">
              <template v-if="detail.roles.length"><el-tag v-for="r in detail.roles" :key="r" size="small" effect="plain" style="margin-right:4px">{{ r }}</el-tag></template>
              <span v-else>未分配</span>
            </span></div>
          </div>
          <div class="ud-group">
            <div class="ud-group-title">数据统计</div>
            <div class="ud-grid">
              <div class="ud-cell"><div class="ud-cell-num oj-num">{{ detail.coinBalance ?? 0 }}</div><div class="ud-cell-label">哇点余额</div></div>
              <div class="ud-cell"><div class="ud-cell-num oj-num">{{ detail.coinTotal ?? 0 }}</div><div class="ud-cell-label">累计获得</div></div>
              <div class="ud-cell"><div class="ud-cell-num oj-num">{{ detail.submitCount }}</div><div class="ud-cell-label">提交总数</div></div>
              <div class="ud-cell"><div class="ud-cell-num oj-num">{{ detail.acceptedCount }}</div><div class="ud-cell-label">通过次数</div></div>
              <div class="ud-cell"><div class="ud-cell-num oj-num">{{ detail.solvedCount }}</div><div class="ud-cell-label">已解题目</div></div>
              <div class="ud-cell"><div class="ud-cell-num oj-num">{{ detail.checkinDays }}</div><div class="ud-cell-label">签到天数</div></div>
              <div class="ud-cell"><div class="ud-cell-num oj-num">{{ detail.checkinContinuous }}</div><div class="ud-cell-label">连续签到</div></div>
              <div class="ud-cell"><div class="ud-cell-num oj-num">{{ detail.aiCreditRemain }}</div><div class="ud-cell-label">AI 兑换余额</div></div>
              <div class="ud-cell"><div class="ud-cell-num oj-num">{{ detail.badgeCount }}</div><div class="ud-cell-label">徽章数</div></div>
            </div>
          </div>
          <div class="ud-group" v-if="detail.signature || detail.renameCount">
            <div class="ud-group-title">其他</div>
            <div class="ud-row" v-if="detail.signature"><span class="ud-k">签名</span><span class="ud-v"><MarkdownView :content="detail.signature" /></span></div>
            <div class="ud-row"><span class="ud-k">改名次数</span><span class="ud-v oj-num">{{ detail.renameCount ?? 0 }}</span></div>
          </div>
        </template>
      </div>
      <template #footer>
        <el-button
          type="primary"
          plain
          :disabled="!detail"
          @click="gotoUserProfile"
        >查看个人主页</el-button>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 代实名 dialog：管理员替用户填写实名并直接通过 -->
    <el-dialog v-model="realnameDialogVisible" title="替 TA 实名认证" width="440px" append-to-body>
      <div class="rn-target">目标用户：<b><UserName :user-id="realnameForm.userId" :name="realnameForm.username" plain /></b>（ID {{ realnameForm.userId }}）</div>
      <el-form label-width="88px" label-position="left">
        <el-form-item label="真实姓名" required>
          <el-input v-model="realnameForm.realname" placeholder="真实姓名" maxlength="64" />
        </el-form-item>
        <template v-if="!realnameForm.isStaff">
          <el-form-item label="年级" required>
            <el-select v-model="realnameForm.gradeId" placeholder="选择年级" filterable style="width: 100%" @change="onRealnameGradeChange">
              <el-option v-for="g in gradeDict" :key="g.id" :label="g.name" :value="g.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="教学班">
            <el-select v-model="realnameForm.clazzId" placeholder="可选" filterable clearable style="width: 100%">
              <el-option
                v-for="c in realnameClazzOptions" :key="c.id" :label="c.name" :value="c.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="文化课班级">
            <el-input v-model="realnameForm.cultureClass" placeholder="选填，如 高一3班" maxlength="32" />
          </el-form-item>
        </template>
        <el-alert v-else type="info" :closable="false" show-icon class="rn-staff-tip"
          title="教师 / 管理员无年级属性，仅需填写真实姓名；其任教班级请在「年级班级」中管理。" />
      </el-form>
      <p class="rn-tip">提交后该用户直接变为「已实名」，无需 TA 再操作。</p>
      <template #footer>
        <el-button @click="realnameDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="realnameSaving" @click="submitRealnameFill">提交</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
/* 第一行：筛选条件（左字段组 + 右搜索/重置；仅整组换行，避免单元素孤立） */
.filter-bar {
  display: flex;
  align-items: center;
  gap: 8px 12px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}

.filter-fields {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.filter-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
  flex-wrap: nowrap;
}

.filter-keyword {
  width: 170px;
}

.filter-select {
  width: 130px;
}

.filter-role {
  width: 130px;
}

/* 第二行：操作区（左：已选提示；右：整组按钮靠右，不换行） */
.action-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.action-buttons {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
  flex-wrap: nowrap;
}

.batch-info {
  color: var(--oj-text-secondary);
  font-size: 14px;
}

.username-cell {
  font-weight: 600;
}

.owner-tag {
  margin-left: 6px;
}

.owner-role-note {
  display: inline-flex;
  align-items: center;
}

.muted {
  color: var(--oj-text-muted);
}

.clazz-edit-select {
  width: 100%;
}

.staff-clazz-readonly {
  font-size: 12px;
}

/* 多校区 R7：行内改校区（下拉 + 「同时清空年级/班级」勾选） */
.campus-edit-select {
  width: 100%;
}

.campus-clear-check {
  margin-top: 2px;
  height: auto;
}

.role-tags {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 4px;
}

/* 操作列：「编辑」+「更多」下拉强制同一行不换行 */
.row-more {
  margin-left: 8px;
  vertical-align: middle;
}
:deep(.el-table .row-op-cell) .cell {
  display: flex;
  align-items: center;
  flex-wrap: nowrap;
}

.rn-target {
  margin-bottom: 16px;
  font-size: 13px;
  color: var(--oj-text-muted);
}

/* 用户详情弹窗 */
.ud-body {
  min-height: 120px;
}
.ud-group + .ud-group {
  margin-top: 16px;
}
.ud-group-title {
  font-family: var(--oj-font-serif);
  font-weight: 700;
  font-size: 14px;
  color: var(--oj-text);
  padding-bottom: 6px;
  margin-bottom: 8px;
  border-bottom: 1px dashed var(--oj-border-dashed);
}
.ud-row {
  display: flex;
  align-items: baseline;
  gap: 8px;
  padding: 4px 0;
  font-size: 13.5px;
}
.ud-k {
  flex-shrink: 0;
  width: 72px;
  color: var(--oj-text-muted);
}
.ud-v {
  color: var(--oj-text);
  word-break: break-word;
}
.ud-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;
}
.ud-cell {
  text-align: center;
  padding: 10px 4px;
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  background: var(--oj-bg);
}
.ud-cell-num {
  font-size: 18px;
  font-weight: 700;
  color: var(--oj-accent);
}
.ud-cell-label {
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.rn-tip {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

/* 未实名行高亮 */
:deep(.el-table .row-unverified > td.el-table__cell) {
  background-color: var(--el-color-warning-light-9);
}
:deep(.el-table .row-unverified.el-table__row--striped > td.el-table__cell) {
  background-color: var(--el-color-warning-light-9);
}
</style>
