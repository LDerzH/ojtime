<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { ArrowDown, ArrowUp, Delete } from '@element-plus/icons-vue'
import { createTraining, getTraining, updateTraining } from '@/api/training'
import { listClazz } from '@/api/clazz'
import { listProblems } from '@/api/problem'
import { problemOptionLabel, type ProblemOption } from '@/utils/problemOption'
import type { ClazzListItemVO, TrainingVisibility } from '@/types/api'
import { limitOf } from '@/composables/useContentLimits'
import { useDialogDraft } from '@/composables/useDialogDraft'
import { useUserStore } from '@/stores/user'

const emit = defineEmits<{
  (e: 'saved'): void
}>()

// ---------------------------------------------------------------------------
// 新建 / 编辑 dialog
// ---------------------------------------------------------------------------

interface TrainingProblemDraft {
  problemId: number
  pid: string
  title: string
}

const user = useUserStore()
const canAssignClass = computed(() => user.can('training.create'))
const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  title: '',
  description: '',
  visibility: 'clazz' as TrainingVisibility,
  clazzId: null as number | null,
  problems: [] as TrainingProblemDraft[],
})

const rules: FormRules = {
  title: [{ required: true, message: '请填写标题', trigger: 'blur' }],
}

// 字数限制（阶段143）
const titleMax = computed(() => limitOf('limit.training.title'))
const descMax = computed(() => limitOf('limit.training.description'))

// 草稿：区分创建/编辑模式
const draftKey = computed(() =>
  dialogMode.value === 'create' ? 'training-create' : `training-edit-${editingId.value ?? 'new'}`,
)

const { clearDraft } = useDialogDraft({
  visible: dialogVisible,
  form,
  key: draftKey,
  debounceMs: 600,
})

// 班级选项（懒加载一次）
const clazzOptions = ref<ClazzListItemVO[]>([])
let clazzLoaded = false

async function loadClazzOptions() {
  if (!canAssignClass.value || clazzLoaded) return
  try {
    const data = await listClazz({ page: 1, size: 100 })
    clazzOptions.value = data.items
  } catch {
    clazzOptions.value = []
  } finally {
    clazzLoaded = true
  }
}

const problemOptions = ref<(ProblemOption & { id: number })[]>([])
const problemSearchLoading = ref(false)

async function searchProblems(kw: string) {
  if (!kw) {
    problemOptions.value = []
    return
  }
  problemSearchLoading.value = true
  try {
    const data = await listProblems({ keyword: kw, size: 20, isPublic: user.can('problem.view.staff') ? undefined : true })
    problemOptions.value = data.items
  } catch {
    problemOptions.value = []
  } finally {
    problemSearchLoading.value = false
  }
}

function onPickProblem(id: number) {
  const p = problemOptions.value.find((o) => o.id === id)
  if (!p) return
  if (form.problems.some((x) => x.problemId === id)) {
    ElMessage.warning('该题已在列表中')
    return
  }
  form.problems.push({ problemId: id, pid: p.pid, title: p.title })
}

function removeProblem(idx: number) {
  form.problems.splice(idx, 1)
}

function moveProblem(idx: number, dir: -1 | 1) {
  const target = idx + dir
  if (target < 0 || target >= form.problems.length) return
  const arr = form.problems
  const tmp = arr[idx]
  arr[idx] = arr[target]
  arr[target] = tmp
}

function resetForm() {
  form.title = ''
  form.description = ''
  form.visibility = canAssignClass.value ? 'clazz' : 'private'
  form.clazzId = null
  form.problems = []
  formRef.value?.clearValidate()
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  resetForm()
  dialogVisible.value = true
  loadClazzOptions()
}

async function openEdit(id: number) {
  dialogMode.value = 'edit'
  editingId.value = id
  resetForm()
  dialogVisible.value = true
  loadClazzOptions()
  try {
    const d = await getTraining(id)
    if (editingId.value !== d.id) return
    form.title = d.title
    form.description = d.description ?? ''
    form.visibility = d.visibility ?? (d.isPublic ? 'public' : d.clazzId != null ? 'clazz' : 'private')
    if (!canAssignClass.value && form.visibility === 'clazz') form.visibility = 'private'
    form.clazzId = d.clazzId
    form.problems = [...d.problems]
      .sort((a, b) => a.sortOrder - b.sortOrder)
      .map((p) => ({ problemId: p.problemId, pid: p.pid, title: p.title }))
  } catch {
    // 忽略
  }
}

function handleCancel() {
  clearDraft()
  dialogVisible.value = false
}

async function handleSave() {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  if (form.visibility === 'clazz' && form.clazzId == null) {
    ElMessage.warning('可见范围为「下发班级」时，请选择班级')
    return
  }
  saving.value = true
  try {
    const problems = form.problems.map((p, i) => ({ problemId: p.problemId, sortOrder: i + 1 }))
    const payload = {
      title: form.title,
      description: form.description,
      visibility: form.visibility,
      isPublic: form.visibility === 'public',
      clazzId: form.visibility === 'clazz' ? form.clazzId : null,
      problems,
    }
    if (dialogMode.value === 'create') {
      await createTraining(payload)
      ElMessage.success('创建成功')
    } else if (editingId.value != null) {
      await updateTraining(editingId.value, payload)
      ElMessage.success('保存成功')
    }
    clearDraft()
    dialogVisible.value = false
    emit('saved')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

defineExpose({ openCreate, openEdit })
</script>

<template>
  <!-- 新建 / 编辑 dialog -->
  <el-dialog
    v-model="dialogVisible"
    :title="dialogMode === 'create' ? '新建题单' : '编辑题单'"
    width="760px"
    destroy-on-close
  >
    <el-alert
      v-if="dialogMode === 'create'"
      class="training-create-notice"
      title="请认真创建题单"
      description="题单用于学习、练习和教学。请使用清晰的标题，选择符合主题的题目。请勿创建用于玩笑、灌水或发布无关内容的题单。"
      type="warning"
      show-icon
      :closable="false"
    />
    <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
      <el-form-item label="标题" prop="title">
        <el-input v-model="form.title" placeholder="题单标题" :maxlength="titleMax" show-word-limit />
      </el-form-item>
      <el-form-item label="描述">
        <el-input v-model="form.description" type="textarea" :rows="2" placeholder="题单描述" :maxlength="descMax" show-word-limit />
      </el-form-item>
      <el-row :gutter="12">
        <el-col :span="16">
          <el-form-item label="可见范围">
            <el-radio-group v-model="form.visibility">
              <el-radio-button value="public">全体可见</el-radio-button>
              <el-radio-button v-if="canAssignClass" value="clazz">下发班级</el-radio-button>
              <el-radio-button value="private">仅自己可见</el-radio-button>
            </el-radio-group>
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item v-if="form.visibility === 'clazz'" label="班级">
            <el-select v-model="form.clazzId" placeholder="选择班级" class="w-full">
              <el-option v-for="c in clazzOptions" :key="c.id" :label="c.name" :value="c.id" />
            </el-select>
          </el-form-item>
        </el-col>
      </el-row>

      <el-divider content-position="left">题目列表（按顺序练习）</el-divider>
      <div class="problem-picker">
        <el-select
          filterable
          remote
          reserve-keyword
          :remote-method="searchProblems"
          :loading="problemSearchLoading"
          placeholder="搜索题目并添加"
          class="picker-select"
          @change="onPickProblem"
        >
          <el-option
            v-for="p in problemOptions"
            :key="p.id"
            :label="problemOptionLabel(p)"
            :disabled="!!p.dataIssue"
            :value="p.id"
          />
        </el-select>
      </div>
      <el-table :data="form.problems" size="small" class="problem-table">
        <el-table-column type="index" label="#" width="60" align="center" />
        <el-table-column prop="pid" label="编号" width="110" />
        <el-table-column prop="title" label="题目" min-width="260" />
        <el-table-column label="操作" width="150" align="center">
          <template #default="{ $index }">
            <el-button size="small" text :icon="ArrowUp" @click="moveProblem($index, -1)" />
            <el-button size="small" text :icon="ArrowDown" @click="moveProblem($index, 1)" />
            <el-button size="small" text type="danger" :icon="Delete" @click="removeProblem($index)" />
          </template>
        </el-table-column>
      </el-table>
    </el-form>
    <template #footer>
      <el-button @click="handleCancel">取消</el-button>
      <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.training-create-notice { margin-bottom: 16px; }
.w-full {
  width: 100%;
}

.problem-picker {
  margin-bottom: 12px;
}

.picker-select {
  width: 100%;
}

.problem-table {
  width: 100%;
}
</style>
