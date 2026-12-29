<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Delete, Edit, Plus, Refresh, Search, User } from '@element-plus/icons-vue'
import {
  addClazzMembers,
  addClazzTeachers,
  createClazz,
  deleteClazz,
  getClazz,
  getClazzFeatureSettings,
  listClazz,
  removeClazzMember,
  updateClazz,
  updateClazzFeatureSettings,
  updateClazzMemberCultureClass,
  batchUpdateClazzMemberCultureClasses,
} from '@/api/clazz'
import ClazzGroupDialog from './ClazzGroupDialog.vue'
import { listEnabledGrades } from '@/api/grade'
import { listEnabledCampuses } from '@/api/campus'
import type { CampusVO, ClazzDetailVO, ClazzListItemVO, ClazzMemberVO, GradeVO } from '@/types/api'
import { formatDateTime, parseIdList } from '@/utils/format'
import { limitOf } from '@/composables/useContentLimits'
import { useUserStore } from '@/stores/user'
import { canWriteScoped } from '@/utils/perm'

const userStore = useUserStore()

// 行操作按钮显隐（复刻后端 assertCanWrite：本校区任意（校级可跨校区）/ 自己的）
const canCreateRow = () => userStore.can('clazz.create')
const CLAZZ_WRITE = { own: 'clazz.edit.own', any: 'clazz.edit.any', school: 'clazz.edit.school' }
const rowWritable = (row: ClazzListItemVO) =>
  canWriteScoped(
    userStore.permissions,
    row.ownerId,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    row.campusId,
    CLAZZ_WRITE,
  )
const canEditRow = (row: ClazzListItemVO) => rowWritable(row)
const canMemberRow = (row: ClazzListItemVO) => userStore.can('clazz.member') && rowWritable(row)
const canDeleteRow = (row: ClazzListItemVO) => userStore.can('clazz.delete') && rowWritable(row)

/** 当前编辑弹窗可写（用于功能开关显隐）：本校区任意 / 本人为 owner */
const canEditCurrent = computed(() =>
  canWriteScoped(
    userStore.permissions,
    editOwnerId.value,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    editCampusId.value,
    CLAZZ_WRITE,
  ),
)

const loading = ref(false)
const items = ref<ClazzListItemVO[]>([])
const total = ref(0)

const query = reactive({
  page: 1,
  size: 20,
  keyword: '',
  campusId: undefined as number | undefined,
})

// 校区筛选选项（多校区改造 R5b；仅启用中的校区）
const campuses = ref<CampusVO[]>([])

async function loadCampuses() {
  try {
    campuses.value = await listEnabledCampuses()
  } catch {
    campuses.value = []
  }
}

async function load() {
  loading.value = true
  try {
    const data = await listClazz({
      page: query.page,
      size: query.size,
      keyword: query.keyword || undefined,
      campusId: query.campusId,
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
  query.page = 1
  load()
}

function handleReset() {
  query.keyword = ''
  query.campusId = undefined
  query.page = 1
  load()
}

// ---------------------------------------------------------------------------
// 新建 / 编辑 dialog
// ---------------------------------------------------------------------------

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
/** 当前编辑弹窗对应班级的 owner id（用于功能开关的写权限判定） */
const editOwnerId = ref<number | null>(null)
/** 编辑中班级的校区 id（多校区 R8：判定 clazz.edit.any 是否在本校区） */
const editCampusId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

const featureOptions = [
  { key: 'shop', label: '商城 / 兑换' },
  { key: 'ai', label: 'AI 答疑' },
  { key: 'studioPractice', label: '练习区 Studio' },
  { key: 'duel', label: '双人对战' },
  { key: 'onlineIde', label: '在线 IDE' },
] as const
const classFeatures = ref<Record<string, boolean> | null>(null)
const aiTeacherId = ref<number | null>(null)
const aiTeachers = ref<{ id: number; label: string }[]>([])
let featureLoadId = 0
const savingFeatures = ref(false)

const form = reactive({
  name: '',
  description: '',
  gradeId: undefined as number | undefined,
})

// 字数限制（阶段143）
const clazzNameMax = computed(() => limitOf('limit.clazz.name'))
const clazzDescMax = computed(() => limitOf('limit.clazz.description'))

/** 年级下拉选项（阶段49） */
const grades = ref<GradeVO[]>([])

async function loadGrades() {
  try {
    grades.value = await listEnabledGrades()
  } catch {
    grades.value = []
  }
}

const rules: FormRules = {
  name: [{ required: true, message: '请填写班级名称', trigger: 'blur' }],
}

function resetForm() {
  form.name = ''
  form.description = ''
  form.gradeId = undefined
  classFeatures.value = null
  aiTeacherId.value = null
  aiTeachers.value = []
  featureLoadId++
  formRef.value?.clearValidate()
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  editOwnerId.value = userStore.userInfo?.id ?? null
  editCampusId.value = userStore.userInfo?.campusId ?? null
  resetForm()
  dialogVisible.value = true
}

async function openEdit(row: ClazzListItemVO) {
  dialogMode.value = 'edit'
  editingId.value = row.id
  editOwnerId.value = row.ownerId ?? null
  editCampusId.value = row.campusId ?? null
  resetForm()
  form.name = row.name
  form.description = row.description
  form.gradeId = row.gradeId ?? undefined
  dialogVisible.value = true
  const loadId = featureLoadId
  try {
    const [d, settings] = await Promise.all([
      getClazz(row.id),
      userStore.can('clazz.member') && canEditCurrent.value
        ? getClazzFeatureSettings(row.id).catch(() => null)
        : null,
    ])
    if (loadId !== featureLoadId) return
    form.description = d.description ?? ''
    form.gradeId = d.gradeId ?? undefined
    if (settings) {
      classFeatures.value = settings.features
      aiTeachers.value = d.members.filter(m => m.teacher).map(m => ({
        id: m.userId, label: m.realname || m.username,
      }))
      if (d.ownerId && d.ownerUsername && !aiTeachers.value.some(t => t.id === d.ownerId)) {
        aiTeachers.value.push({ id: d.ownerId, label: `${d.ownerUsername}（班主任）` })
      }
      aiTeacherId.value = aiTeachers.value.some(t => t.id === settings.aiTeacherId)
        ? settings.aiTeacherId ?? null : null
    }
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

async function handleSave() {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  saving.value = true
  try {
    const payload = {
      name: form.name,
      description: form.description,
    }
    if (dialogMode.value === 'create') {
      // 新建：未选年级传 null（不绑定）
      const created = await createClazz({ ...payload, gradeId: form.gradeId ?? null })
      editingId.value = created.id
      dialogMode.value = 'edit'
      ElMessage.success('创建成功')
    } else if (editingId.value != null) {
      // 编辑：未选年级传 0（后端语义 = 清空年级）
      await updateClazz(editingId.value, { ...payload, gradeId: form.gradeId ?? 0 })
      ElMessage.success('保存成功')
    }
    dialogVisible.value = false
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

/** 保存班级功能开关（班主任/管理员） */
async function handleSaveFeatures() {
  const id = editingId.value
  const loadId = featureLoadId
  const current = classFeatures.value
  if (id == null || !current || savingFeatures.value) return
  if (current.ai && aiTeacherId.value == null) {
    ElMessage.warning('请选择答疑教师')
    return
  }
  savingFeatures.value = true
  try {
    const values = Object.fromEntries(featureOptions.map(({ key }) => [key, current[key]]))
    values.communityWrite = current.communityWrite !== false
    const updated = await updateClazzFeatureSettings(id, { features: values, aiTeacherId: aiTeacherId.value })
    if (loadId === featureLoadId) {
      classFeatures.value = updated.features
      aiTeacherId.value = updated.aiTeacherId
    }
    ElMessage.success('功能开关已保存')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    savingFeatures.value = false
  }
}

async function handleDelete(row: ClazzListItemVO) {
  try {
    await ElMessageBox.confirm(`确定删除班级「${row.name}」吗？`, '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteClazz(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

// ---------------------------------------------------------------------------
// 成员管理 dialog
// ---------------------------------------------------------------------------

const memberDialogVisible = ref(false)
const showAddMembers = ref(false)
const groupDialogVisible = ref(false)
const memberClazzId = ref<number | null>(null)
/** 当前成员管理弹窗对应班级的 owner id（用于显隐添加/移除按钮） */
const memberOwnerId = ref<number | null>(null)
/** 成员管理目标班级的校区 id（多校区 R8） */
const memberCampusId = ref<number | null>(null)
const memberLoading = ref(false)
const members = ref<ClazzMemberVO[]>([])
/** 加学生（唯一班限制） */
const addIdsText = ref('')
const addingMembers = ref(false)
/** 加教师/管理员（须持身份标识点） */
const addTeacherIdsText = ref('')
const addingTeachers = ref(false)
/** 成员弹窗搜索筛选 */
const memberSearch = ref('')
const filteredMembers = computed(() => {
  const kw = memberSearch.value.trim().toLowerCase()
  if (!kw) return members.value
  return members.value.filter((m) =>
    [m.username, m.realname, m.cultureClass].some((v) => v?.toLowerCase().includes(kw)),
  )
})

/** 行内编辑成员文化课班级 */
const editingCultureUserId = ref<number | null>(null)
const cultureClassDraft = ref('')
const savingCultureUserId = ref<number | null>(null)
const cultureInputRef = ref<{ focus?: () => void } | null>(null)

function focusCultureInput() {
  void nextTick(() => {
    cultureInputRef.value?.focus?.()
  })
}

function startEditCultureClass(member: ClazzMemberVO) {
  if (member.teacher) return
  editingCultureUserId.value = member.userId
  cultureClassDraft.value = member.cultureClass ?? ''
  focusCultureInput()
}

function cancelEditCultureClass() {
  editingCultureUserId.value = null
  cultureClassDraft.value = ''
}

async function saveMemberCultureClass(member: ClazzMemberVO, advance = false) {
  if (memberClazzId.value == null || savingCultureUserId.value === member.userId) return
  savingCultureUserId.value = member.userId
  try {
    const res = await updateClazzMemberCultureClass(
      memberClazzId.value,
      member.userId,
      cultureClassDraft.value.trim(),
    )
    member.cultureClass = res.cultureClass ?? null
    ElMessage.success('已更新文化课班级')
    if (advance) {
      const list = filteredMembers.value
      const idx = list.findIndex((m) => m.userId === member.userId)
      const nextStudent = list.slice(idx + 1).find((m) => !m.teacher)
      if (nextStudent) {
        startEditCultureClass(nextStudent)
        return
      }
    }
    cancelEditCultureClass()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    savingCultureUserId.value = null
  }
}

/** 批量设置文化课班级弹窗 */
const batchCultureVisible = ref(false)
const batchCultureText = ref('')
const batchCultureSaving = ref(false)
const batchCultureSkipped = ref<string[]>([])

function openBatchCulture() {
  batchCultureText.value = ''
  batchCultureSkipped.value = []
  batchCultureVisible.value = true
}

async function submitBatchCulture() {
  if (memberClazzId.value == null || batchCultureSaving.value) return
  const lines = batchCultureText.value.split(/\r?\n/).map((l) => l.trim()).filter(Boolean)
  if (!lines.length) {
    ElMessage.warning('请粘贴至少一行「用户名/姓名 文化课班级」')
    return
  }
  const items: Array<{ key: string; cultureClass: string }> = []
  const localSkipped: string[] = []
  for (const line of lines) {
    const parts = line.split(/[\t,，]+/).map((p) => p.trim()).filter(Boolean)
    let key = ''
    let cultureClass = ''
    if (parts.length >= 2) {
      key = parts[0]
      cultureClass = parts.slice(1).join(' ')
    } else {
      const m = line.match(/^(\S+)\s+(.+)$/)
      if (m) {
        key = m[1].trim()
        cultureClass = m[2].trim()
      } else {
        localSkipped.push(`${line}：格式无效，请用空格/逗号/Tab 分隔`)
        continue
      }
    }
    items.push({ key, cultureClass })
  }
  if (!items.length) {
    batchCultureSkipped.value = localSkipped
    ElMessage.warning('没有可提交的有效行')
    return
  }
  batchCultureSaving.value = true
  try {
    const res = await batchUpdateClazzMemberCultureClasses(memberClazzId.value, items)
    batchCultureSkipped.value = [...localSkipped, ...res.skipped]
    ElMessage.success(`已更新 ${res.updated} 名学生${batchCultureSkipped.value.length ? `，跳过 ${batchCultureSkipped.value.length} 条` : ''}`)
    await loadMembers()
    if (!batchCultureSkipped.value.length) {
      batchCultureVisible.value = false
    }
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    batchCultureSaving.value = false
  }
}

/** 是否可管理该班成员：clazz.member 且（本校区任意（校级可跨校区）/ 本人） */
const canManageMembers = computed(
  () =>
    userStore.can('clazz.member') &&
    canWriteScoped(
      userStore.permissions,
      memberOwnerId.value,
      userStore.userInfo?.id,
      userStore.userInfo?.campusId,
      memberCampusId.value,
      CLAZZ_WRITE,
    ),
)

/** 成员身份文案（阶段68：按身份权限点判定，不再读 clazz_member.role） */
function memberRoleText(teacher: boolean) {
  return teacher ? '教师/管理员' : '学生'
}

async function openMembers(row: ClazzListItemVO) {
  memberClazzId.value = row.id
  memberOwnerId.value = row.ownerId ?? null
  memberCampusId.value = row.campusId ?? null
  addIdsText.value = ''
  addTeacherIdsText.value = ''
  memberSearch.value = ''
  showAddMembers.value = false
  cancelEditCultureClass()
  memberDialogVisible.value = true
  await loadMembers()
}

async function loadMembers() {
  if (memberClazzId.value == null) return
  memberLoading.value = true
  try {
    const d: ClazzDetailVO = await getClazz(memberClazzId.value)
    members.value = d.members
  } catch {
    members.value = []
  } finally {
    memberLoading.value = false
  }
}

async function doAddMembers() {
  if (memberClazzId.value == null) return
  const ids = parseIdList(addIdsText.value)
  if (ids.length === 0) {
    ElMessage.warning('请输入有效的用户 ID（多个可用逗号/换行分隔）')
    return
  }
  addingMembers.value = true
  try {
    const d = await addClazzMembers(memberClazzId.value, ids)
    members.value = d.members
    ElMessage.success('添加成功')
    addIdsText.value = ''
  } catch {
    // 错误提示由 request 拦截器统一弹出（含「已在某班 / 已在本班」等后端校验原因）
  } finally {
    addingMembers.value = false
  }
}

async function doAddTeachers() {
  if (memberClazzId.value == null) return
  const ids = parseIdList(addTeacherIdsText.value)
  if (ids.length === 0) {
    ElMessage.warning('请输入有效的教师用户 ID（多个可用逗号/换行分隔）')
    return
  }
  addingTeachers.value = true
  try {
    const d = await addClazzTeachers(memberClazzId.value, ids)
    members.value = d.members
    ElMessage.success('已添加任课教师')
    addTeacherIdsText.value = ''
  } catch {
    // 错误提示由 request 拦截器统一弹出（如「不是教师/管理员」）
  } finally {
    addingTeachers.value = false
  }
}

async function doRemoveMember(member: ClazzMemberVO) {
  if (memberClazzId.value == null) return
  try {
    await ElMessageBox.confirm(`确定将「${member.realname || member.username}」移出班级吗？`, '提示', {
      confirmButtonText: '移除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await removeClazzMember(memberClazzId.value, member.userId)
    ElMessage.success('已移除')
    await loadMembers()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

onMounted(() => {
  loadCampuses()
  load()
  loadGrades()
})
</script>

<template>
  <div class="clazz-manage">
    <el-card shadow="never">
      <div class="toolbar">
        <div class="filter-bar">
          <el-input
            v-model="query.keyword"
            placeholder="搜索班级名称"
            clearable
            class="filter-keyword"
            @keyup.enter="handleSearch"
          />
          <el-select
            v-if="campuses.length > 1"
            v-model="query.campusId"
            placeholder="全部校区"
            clearable
            class="filter-keyword"
            @change="handleSearch"
          >
            <el-option v-for="c in campuses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
        <el-button v-if="canCreateRow()" type="primary" :icon="Plus" @click="openCreate">新建班级</el-button>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="名称" min-width="180">
          <template #default="{ row }">{{ row.name }}</template>
        </el-table-column>
        <el-table-column label="简介" min-width="220">
          <template #default="{ row }">
            <span class="desc">{{ row.description || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="校区" width="120">
          <template #default="{ row }">
            <span v-if="row.campusName">{{ row.campusName }}</span>
            <span v-else class="desc">-</span>
          </template>
        </el-table-column>
        <el-table-column label="年级" width="120">
          <template #default="{ row }">
            <span v-if="row.gradeName">{{ row.gradeName }}</span>
            <span v-else class="desc">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="memberCount" label="人数" width="80" align="right" />
        <el-table-column prop="ownerUsername" label="创建者" width="130">
          <template #default="{ row }"><UserName :user-id="row.ownerId" :name="row.ownerUsername" plain /></template>
        </el-table-column>
        <el-table-column label="任课教师" min-width="160">
          <template #default="{ row }">
            <template v-if="row.teachers?.length">
              <span v-for="(teacher, index) in row.teachers" :key="teacher.userId">
                <span v-if="index">、</span><UserName :user-id="teacher.userId" :name="teacher.username" plain />
              </span>
            </template>
            <span v-else-if="row.teacherUsernames?.length">{{ row.teacherUsernames.join('、') }}</span>
            <span v-else class="desc">-</span>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <!-- @vue-generic {ClazzListItemVO} -->
        <el-table-column label="操作" width="340" fixed="right">
          <template #default="{ row }">
            <router-link :to="{ name: 'clazz-attendance', query: { clazz: row.id } }">
              <el-button size="small">考勤</el-button>
            </router-link>
            <el-button v-if="canEditRow(row)" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canMemberRow(row)" size="small" :icon="User" @click="openMembers(row)">成员</el-button>
            <!-- 2026-11-18 plan 未上线，勾选讲授按钮摘除：<el-button v-if="canTeachRow(row as ClazzListItemVO)" size="small" type="success" plain @click="openTaught(row as ClazzListItemVO)">勾选讲授</el-button> -->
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
          v-model:current-page="query.page"
          v-model:page-size="query.size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="load"
          @size-change="handleSearch"
        />
      </div>
    </el-card>

    <!-- 新建 / 编辑 dialog -->
    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新建班级' : '编辑班级'"
      width="520px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="班级名称" :maxlength="clazzNameMax" show-word-limit />
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="form.description" type="textarea" :rows="3" placeholder="班级简介" :maxlength="clazzDescMax" show-word-limit />
        </el-form-item>
        <el-form-item label="所属年级">
          <el-select v-model="form.gradeId" placeholder="选择年级（可选）" clearable class="w-full">
            <el-option v-for="g in grades" :key="g.id" :label="g.name" :value="g.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <div v-if="classFeatures" class="feature-box">
        <div class="feature-title">功能开关</div>
        <div v-for="option in featureOptions" :key="option.key" class="feature-row">
          <span class="feature-label">{{ option.label }}</span>
          <el-switch
            v-model="classFeatures[option.key]"
            :aria-label="option.label"
            :disabled="savingFeatures"
          />
        </div>
        <div class="feature-row">
          <span class="feature-label">题解与讨论只读</span>
          <el-switch
            :model-value="classFeatures.communityWrite === false"
            aria-label="题解与讨论只读"
            :disabled="savingFeatures"
            @update:model-value="classFeatures && (classFeatures.communityWrite = !$event)"
          />
        </div>
        <div v-if="classFeatures.ai" class="feature-row">
          <label class="feature-label" for="clazz-ai-teacher">答疑教师</label>
          <el-select
            id="clazz-ai-teacher"
            v-model="aiTeacherId"
            placeholder="选择本班教师"
            :disabled="savingFeatures"
          >
            <el-option v-for="teacher in aiTeachers" :key="teacher.id" :value="teacher.id" :label="teacher.label" />
          </el-select>
        </div>
        <p class="feature-hint">
          AI 答疑使用所选教师在「我的 AI 配置」里填写的模型。关闭双人对战后，学生仍可完成已开始的对局。开启只读后，学生可以浏览题解和讨论。
        </p>
        <el-button size="small" :loading="savingFeatures" @click="handleSaveFeatures">
          保存开关
        </el-button>
      </div>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 成员管理 dialog -->
    <el-dialog v-model="memberDialogVisible" title="成员管理" width="780px" destroy-on-close>
      <div v-if="canManageMembers" class="add-blocks">
        <div class="member-actions">
          <el-button :disabled="memberLoading" type="primary" plain @click="showAddMembers = !showAddMembers">
            {{ showAddMembers ? '收起添加' : '添加成员' }}
          </el-button>
          <el-button :disabled="memberLoading" @click="groupDialogVisible = true">小组管理</el-button>
          <el-button :disabled="memberLoading" @click="openBatchCulture">批量设置文化课班级</el-button>
        </div>
        <div v-if="showAddMembers" class="add-panel">
        <div class="add-row">
          <el-input
            v-model="addIdsText"
            type="textarea"
            :rows="2"
            placeholder="加学生：粘贴用户 ID，多个用逗号/换行/空格分隔（学生仅能在一个班）"
          />
          <el-button type="primary" :loading="addingMembers" class="add-btn" @click="doAddMembers">
            加学生
          </el-button>
        </div>
        <div class="add-row">
          <el-input
            v-model="addTeacherIdsText"
            type="textarea"
            :rows="2"
            placeholder="加教师/管理员：粘贴用户 ID（须持教师/管理员身份，可多班）"
          />
          <el-button type="warning" :loading="addingTeachers" class="add-btn" @click="doAddTeachers">
            加教师
          </el-button>
        </div>
        </div>
      </div>

      <el-input
        v-model="memberSearch"
        :prefix-icon="Search"
        clearable
        size="small"
        placeholder="搜索用户名 / 姓名 / 文化课班级"
        class="member-search"
      />
      <el-table v-loading="memberLoading" :data="filteredMembers" size="small" class="member-table">
        <el-table-column prop="userId" label="ID" width="80" />
        <el-table-column prop="username" label="用户名" min-width="130">
          <template #default="{ row }"><UserName :user-id="row.userId" :name="row.username" fallback="—" plain /></template>
        </el-table-column>
        <el-table-column prop="realname" label="姓名" min-width="110">
          <template #default="{ row }"><UserName :user-id="row.userId" :name="row.realname || '-'" plain /></template>
        </el-table-column>
        <!-- @vue-generic {ClazzMemberVO} -->
        <el-table-column label="文化课班级" prop="cultureClass" sortable min-width="170">
          <template #default="{ row }">
            <span v-if="row.teacher" class="desc">—</span>
            <template v-else-if="canManageMembers && editingCultureUserId === row.userId">
              <div class="culture-edit">
                <el-input
                  ref="cultureInputRef"
                  v-model="cultureClassDraft"
                  size="small"
                  maxlength="32"
                  placeholder="回车保存下一位"
                  @keyup.enter="saveMemberCultureClass(row, true)"
                  @keyup.esc="cancelEditCultureClass"
                />
                <el-button
                  size="small"
                  type="primary"
                  text
                  :loading="savingCultureUserId === row.userId"
                  @click="saveMemberCultureClass(row, false)"
                >
                  保存
                </el-button>
                <el-button size="small" text @click="cancelEditCultureClass">取消</el-button>
              </div>
            </template>
            <template v-else>
              <span
                :class="{ 'culture-clickable': canManageMembers }"
                :title="canManageMembers ? '点击编辑文化课班级' : undefined"
                @click="canManageMembers && startEditCultureClass(row)"
              >{{ row.cultureClass || '-' }}</span>
              <el-button
                v-if="canManageMembers"
                size="small"
                text
                type="primary"
                :icon="Edit"
                class="culture-edit-btn"
                title="编辑文化课班级"
                @click="startEditCultureClass(row)"
              />
            </template>
          </template>
        </el-table-column>
        <el-table-column label="角色" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.teacher ? 'warning' : 'info'" effect="plain">
              {{ memberRoleText(row.teacher) }}
            </el-tag>
          </template>
        </el-table-column>
        <!-- @vue-generic {ClazzMemberVO} -->
        <el-table-column label="操作" width="90" align="center">
          <template #default="{ row }">
            <el-button
              v-if="canManageMembers"
              size="small"
              type="danger"
              text
              :icon="Delete"
              @click="doRemoveMember(row)"
            >
              移除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <ClazzGroupDialog v-if="groupDialogVisible && memberClazzId != null" :clazz-id="memberClazzId"
      :members="members" @close="groupDialogVisible = false" />

    <el-dialog v-model="batchCultureVisible" title="批量设置文化课班级" width="520px" destroy-on-close>
      <p class="desc" style="margin: 0 0 8px">
        每行一条，格式：<code>用户名/姓名 文化课班级</code>（支持空格、逗号或 Tab 分隔；重名学生请用用户名或 ID）。
      </p>
      <el-input
        v-model="batchCultureText"
        type="textarea"
        :rows="8"
        placeholder="zhangsan 高一3班&#10;李四,高一5班"
      />
      <el-alert
        v-if="batchCultureSkipped.length"
        type="warning"
        :closable="false"
        style="margin-top: 10px"
        :title="`以下 ${batchCultureSkipped.length} 条未更新`"
      >
        <ul class="skipped-list">
          <li v-for="(msg, i) in batchCultureSkipped" :key="i">{{ msg }}</li>
        </ul>
      </el-alert>
      <template #footer>
        <el-button @click="batchCultureVisible = false">关闭</el-button>
        <el-button type="primary" :loading="batchCultureSaving" @click="submitBatchCulture">批量保存</el-button>
      </template>
    </el-dialog>

    <!-- 2026-11-18 plan 未上线，上课勾选弹窗摘除（后端部署齐后恢复）
    <TaughtCheckDialog
      v-if="taughtContext"
      ref="taughtDialog"
      :class-id="taughtContext.id"
      :class-name="taughtContext.name"
    />
    -->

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

.desc {
  color: var(--oj-text-secondary, var(--el-text-color-secondary));
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.w-full {
  width: 100%;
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

.member-table {
  width: 100%;
}

.feature-box {
  margin-top: 8px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.feature-title {
  font-weight: 600;
  margin-bottom: 8px;
}

.feature-row {
  display: flex;
  align-items: center;
  gap: 12px;
}

.feature-label {
  min-width: 80px;
  color: var(--oj-text-secondary, var(--el-text-color-secondary));
}

.feature-hint {
  margin-top: 6px;
  font-size: 12px;
  color: var(--oj-text-muted, var(--el-text-color-placeholder));
  line-height: 1.5;
}

.member-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.member-search {
  margin-bottom: 10px;
}

.skipped-list {
  margin: 4px 0 0;
  padding-left: 18px;
  font-size: 12px;
}

.culture-edit {
  display: flex;
  align-items: center;
  gap: 4px;
}

.culture-clickable {
  cursor: pointer;
}
.culture-clickable:hover {
  color: var(--el-color-primary);
}
.culture-edit-btn {
  margin-left: 4px;
  padding: 2px 4px;
  opacity: 0;
  transition: opacity 0.15s;
}
.member-table :deep(.el-table__row:hover) .culture-edit-btn {
  opacity: 1;
}
.add-panel {
  margin-top: 4px;
  padding: 10px 10px 0;
  border: 1px solid var(--oj-border, var(--el-border-color-lighter));
  border-radius: 4px;
}

.add-blocks {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 12px;
}
</style>
