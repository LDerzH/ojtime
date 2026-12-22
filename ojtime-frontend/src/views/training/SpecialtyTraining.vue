<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onUnmounted, ref, watch } from 'vue'
import { useVisibleRefresh } from '@/composables/useVisibleRefresh'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import MarkdownView from '@/components/MarkdownView.vue'
import request from '@/api/request'
import { listTags } from '@/api/problem'
import type { ProblemTag } from '@/types/api'
import SpecialtyProblemPicker from '@/components/SpecialtyProblemPicker.vue'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'

interface Training { id: number; title: string; description: string }
interface Stage { id: number; title: string; description: string; requiredAc: number }
interface Problem { pid: string | null; title: string; state: 'new' | 'history' | 'accepted' }
interface StageView { stage: Stage; state: 'locked' | 'open' | 'passed' | 'draft'; problems: Problem[] }
interface StageDraft {
  key: number
  title: string
  description: string
  requiredAc: number
  pids: string[]
  initialProblems: { pid: string; title: string }[]
}
interface Candidate { id: number; name: string; username: string }
interface ClassItem { id: number; name: string }
interface Submission { id: number; pid: string; status: string; createdAt: string }
interface Student { id: number; name: string; clazz: string; passed: number; total: number }

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const inAdmin = computed(() => route.name === 'admin-specialty-training')
const manage = computed(() => inAdmin.value || user.isTeacherIdentity)
const id = computed(() => Number(route.params.id) || 0)
const basePath = computed(() => inAdmin.value ? '/admin/specialty-training' : '/specialty-training')
const api = '/specialty-training'
const list = ref<Training[]>([])
const stageViews = ref<StageView[]>([])
const classes = ref<ClassItem[]>([])
const students = ref<Student[]>([])
const assignment = ref<number[]>([])
const assignmentMode = ref<'class' | 'student'>('class')
const studentClass = ref<number>()
const candidateStudents = ref<Candidate[]>([])
const selectedStudents = ref<number[]>([])
const candidatesLoading = ref(false)

watch(studentClass, async (clazz, _, onCleanup) => {
  let stale = false
  onCleanup(() => { stale = true })
  candidateStudents.value = []
  selectedStudents.value = []
  candidatesLoading.value = Boolean(clazz)
  if (!clazz) return
  try {
    const data = await request.get<unknown, Candidate[]>(`${api}/classes/${clazz}/students`)
    if (!stale) candidateStudents.value = data
  } catch {
    // 请求层显示错误。
  } finally {
    if (!stale) candidatesLoading.value = false
  }
})
const tags = ref<ProblemTag[]>([])
let tagsLoaded = false
let stageKey = 0

async function loadTags() {
  if (tagsLoaded) return
  try {
    tags.value = await listTags()
    tagsLoaded = true
  } catch {
    // 题号、题名搜索仍可用。
  }
}

const draft = ref({ title: '', description: '', stages: [] as StageDraft[] })
const editing = ref(false)
const loading = ref(false)
const busy = ref(false)
const failed = ref(false)
const locked = ref(false)
const studentSearch = ref('')
const detail = ref<StageView[]>([])
const detailName = ref('')
const selectedStudent = ref<number>()
const detailVisible = ref(false)
const detailLoading = ref(false)
const submissions = ref<Submission[]>([])
const submissionsVisible = ref(false)
const submissionsLoading = ref(false)

async function openStudent(student: Student) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = []
  selectedStudent.value = student.id
  detailName.value = student.name
  try {
    detail.value = await request.get<unknown, StageView[]>(`${api}/${id.value}/students/${student.id}`)
  } finally {
    detailLoading.value = false
  }
}

async function openSubmissions(stage: number, student?: number) {
  submissionsVisible.value = true
  submissionsLoading.value = true
  submissions.value = []
  try {
    submissions.value = await request.get<unknown, Submission[]>(`${api}/${id.value}/stages/${stage}/submissions`, {
      params: { student },
    })
  } finally {
    submissionsLoading.value = false
  }
}
const training = computed(() => list.value.find(item => item.id === id.value))
const passed = computed(() => stageViews.value.filter(item => item.state === 'passed').length)
const current = computed(() => stageViews.value.find(item => item.state === 'open'))
const filteredStudents = computed(() => students.value.filter(item =>
  [item.name, item.clazz].some(value => value.includes(studentSearch.value.trim()))))
let generation = 0
let refreshing = false

function stageHeading(index: number, name: string) {
  const label = name.trim()
  return /^第\s*\d+\s*关/.test(label) ? label : `第 ${index + 1} 关 · ${label}`
}

function addStage() {
  draft.value.stages.push({ key: ++stageKey, title: '', description: '', requiredAc: 1, pids: [], initialProblems: [] })
}

function moveStage(index: number, delta: number) {
  const items = draft.value.stages
  const target = index + delta
  if (target < 0 || target >= items.length) return
  const [item] = items.splice(index, 1)
  items.splice(target, 0, item)
}

function edit() {
  void loadTags()
  draft.value = {
    title: training.value?.title || '',
    description: training.value?.description || '',
    stages: stageViews.value.map(({ stage, problems }) => ({
      key: ++stageKey, title: stage.title, description: stage.description, requiredAc: stage.requiredAc,
      pids: problems.flatMap(problem => problem.pid ? [problem.pid] : []),
      initialProblems: problems.flatMap(({ pid, title }) => pid ? [{ pid, title }] : []),
    })),
  }
  if (!draft.value.stages.length) addStage()
  editing.value = true
}

async function reload() {
  const version = ++generation
  const selected = id.value
  const mode = manage.value
  loading.value = true
  failed.value = false
  editing.value = false
  stageViews.value = []
  students.value = []
  assignment.value = []
  studentClass.value = undefined
  selectedStudents.value = []
  try {
    const [items, stages, availableClasses, progress, assigned] = await Promise.all([
      request.get<unknown, Training[]>(api, { params: { manage: mode } }),
      selected ? request.get<unknown, StageView[]>(`${api}/${selected}/stages`, { params: { manage: mode } }) : [],
      mode && selected ? request.get<unknown, ClassItem[]>(`${api}/classes`) : [],
      mode && selected ? request.get<unknown, Student[]>(`${api}/${selected}/students`) : [],
      mode && selected ? request.get<unknown, boolean>(`${api}/${selected}/assigned`) : false,
    ])
    if (version !== generation) return
    list.value = items
    stageViews.value = stages
    classes.value = availableClasses
    students.value = progress
    locked.value = assigned
  } catch {
    if (version === generation) failed.value = true
  } finally {
    if (version === generation) loading.value = false
  }
}

async function refreshProgress() {
  if (!id.value || loading.value || busy.value || failed.value || document.hidden || refreshing) return
  refreshing = true
  const version = generation
  try {
    if (manage.value) {
      const data = await request.get<unknown, Student[]>(`${api}/${id.value}/students`)
      if (version === generation) students.value = data
    } else {
      const data = await request.get<unknown, StageView[]>(`${api}/${id.value}/stages`)
      if (version === generation) stageViews.value = data
    }
  } catch {
    // 用户可手动刷新。
  } finally {
    refreshing = false
  }
}

async function save() {
  busy.value = true
  try {
    const data = {
      title: draft.value.title,
      description: draft.value.description,
      stages: draft.value.stages.map(stage => ({
        title: stage.title, description: stage.description, requiredAc: stage.requiredAc,
        problemPids: stage.pids,
      })),
    }
    const saved = id.value
      ? await request.put<unknown, number>(`${api}/${id.value}`, data)
      : await request.post<unknown, number>(api, data)
    ElMessage.success('专项已保存')
    if (id.value === saved) await reload()
    else await router.push(`${basePath.value}/${saved}`)
  } finally {
    busy.value = false
  }
}

async function assign() {
  busy.value = true
  try {
    if (assignmentMode.value === 'student') {
      await request.post(`${api}/${id.value}/assign-students`, {
        clazzId: studentClass.value,
        studentIds: selectedStudents.value,
      })
      ElMessage.success('已分配给所选学生')
    } else {
      await request.post(`${api}/${id.value}/assign`, assignment.value)
      ElMessage.success('已分配给所选班级的当前学生')
    }
    await reload()
  } finally {
    busy.value = false
  }
}

watch([id, manage], reload, { immediate: true })
useVisibleRefresh(() => {
  if (!id.value || loading.value || failed.value || editing.value) return 0
  if (manage.value) return students.value.length > 0 ? 45_000 : 0
  // The student usually leaves this tab to solve a problem. Refresh on return.
  return current.value ? 90_000 : 0
}, refreshProgress)
onUnmounted(() => { ++generation })
</script>

<template>
  <section class="specialty" v-loading="loading">
    <RouterLink v-if="id" :to="basePath" class="back-link">返回专项列表</RouterLink>
    <div class="page-head">
      <div class="oj-eyebrow">training.specialty</div>
      <div class="head-row">
        <h1 class="page-title">{{ training?.title || (manage ? '专项训练管理' : '专项训练') }}</h1>
        <div class="head-actions">
          <el-button v-if="manage && !id && !editing" type="primary" @click="edit">新建专项</el-button>
          <el-button v-if="manage && id && !editing && !locked && !failed && !loading" @click="edit">编辑关卡</el-button>
        </div>
      </div>
    </div>
    <el-empty v-if="failed" description="专项不存在、没有访问权限，或加载失败">
      <el-button @click="reload">重试</el-button>
    </el-empty>
    <el-form v-else-if="editing" label-position="top" @submit.prevent="save">
      <el-form-item label="专项名称"><el-input v-model="draft.title" maxlength="255" /></el-form-item>
      <el-form-item label="专项简介"><el-input v-model="draft.description" type="textarea" /></el-form-item>
      <el-card v-for="(stage, index) in draft.stages" :key="stage.key" shadow="never" class="stage">
        <template #header>
          <div class="heading">
            <strong>第 {{ index + 1 }} 关</strong>
            <div>
              <el-button :disabled="!index" @click="moveStage(index, -1)">上移</el-button>
              <el-button :disabled="index === draft.stages.length - 1" @click="moveStage(index, 1)">下移</el-button>
              <el-button type="danger" plain @click="draft.stages.splice(index, 1)">删除</el-button>
            </div>
          </div>
        </template>
        <el-form-item label="关卡名称"><el-input v-model="stage.title" maxlength="255" /></el-form-item>
        <el-form-item label="关卡讲解（支持 Markdown）"><el-input v-model="stage.description" type="textarea" /></el-form-item>
        <el-form-item label="题库选题">
          <SpecialtyProblemPicker v-model="stage.pids" :tags="tags" :initial-problems="stage.initialProblems" />
        </el-form-item>
        <el-form-item label="须通过的不同题目数"><el-input-number v-model="stage.requiredAc" :min="1" :max="100" /></el-form-item>
      </el-card>
      <el-button :disabled="draft.stages.length >= 50" @click="addStage">添加关卡</el-button>
      <el-button @click="editing = false">取消</el-button>
      <el-button native-type="submit" type="primary" :loading="busy" :disabled="!draft.title.trim() || !draft.stages.length">保存专项</el-button>
    </el-form>
    <template v-else-if="!id">
      <el-empty v-if="!loading && !list.length" :description="manage ? '尚未建立专项' : '暂无分配给你的专项'" />
      <div v-for="item in list" :key="item.id" class="list-row">
        <RouterLink :to="`${basePath}/${item.id}`">{{ item.title }}</RouterLink>
        <p v-if="item.description">{{ item.description }}</p>
      </div>
    </template>
    <template v-else-if="training">
      <MarkdownView v-if="training.description" :content="training.description" />
      <div v-if="!manage" class="heading">
        <p>已通关 {{ passed }} / {{ stageViews.length }}<span v-if="current">，当前关卡 {{ current.stage.title }}</span></p>
        <el-button @click="refreshProgress">刷新进度</el-button>
      </div>
      <el-card v-for="(view, index) in stageViews" :key="view.stage.id" class="stage" shadow="never">
        <template #header>
          <strong>{{ stageHeading(index, view.stage.title) }}</strong>
          <el-tag v-if="!manage" class="status" :type="view.state === 'passed' ? 'success' : view.state === 'locked' ? 'info' : 'primary'">
            {{ view.state === 'passed' ? '已通关 · 可复练' : view.state === 'locked' ? '未解锁' : '已开放' }}
          </el-tag>
        </template>
        <template v-if="view.state !== 'locked'">
          <MarkdownView v-if="view.stage.description" :content="view.stage.description" />
          <p>通过任意 {{ view.stage.requiredAc }} 道不同题目<span v-if="!manage">（本关有效通过 {{ view.problems.filter(p => p.state === 'accepted').length }} 道）</span></p>
          <ul>
            <li v-for="(problem, position) in view.problems" :key="position">
              <RouterLink v-if="problem.pid" :to="`/problems/${encodeURIComponent(problem.pid)}`">{{ problem.pid }} {{ problem.title }}</RouterLink>
              <span v-else>{{ problem.title }}</span>
              <el-tag v-if="!manage" size="small" class="status" :type="problem.state === 'accepted' ? 'success' : 'info'">
                {{ problem.state === 'accepted' ? '专项 AC' : problem.state === 'history' ? '历史 AC，需重做' : '未通过' }}
              </el-tag>
            </li>
          </ul>
          <el-button v-if="!manage" text type="primary" @click="openSubmissions(view.stage.id)">本关提交</el-button>
        </template>
      </el-card>
      <template v-if="manage">
        <h2>分配专项</h2>
        <el-radio-group v-model="assignmentMode" :disabled="busy">
          <el-radio-button value="class">按班级</el-radio-button>
          <el-radio-button value="student">指定学生</el-radio-button>
        </el-radio-group>
        <div class="heading assignment-controls">
          <el-select v-if="assignmentMode === 'class'" v-model="assignment" multiple filterable placeholder="选择班级" style="flex: 1">
            <el-option v-for="clazz in classes" :key="clazz.id" :label="clazz.name" :value="clazz.id" />
          </el-select>
          <template v-else>
            <el-select v-model="studentClass" clearable filterable placeholder="选择学生所在班级" style="flex: 1">
              <el-option v-for="clazz in classes" :key="clazz.id" :label="clazz.name" :value="clazz.id" />
            </el-select>
            <el-select v-model="selectedStudents" multiple filterable :disabled="!studentClass"
              :loading="candidatesLoading" :multiple-limit="500" placeholder="按姓名或用户名选学生" style="flex: 2">
              <el-option v-for="student in candidateStudents" :key="student.id" :value="student.id"
                :label="student.name === student.username ? student.name : `${student.name}（${student.username}）`" />
            </el-select>
          </template>
          <el-button type="primary" :loading="busy"
            :disabled="assignmentMode === 'class' ? !assignment.length : !studentClass || !selectedStudents.length"
            @click="assign">分配专项</el-button>
        </div>
        <p>首次分配后关卡配置锁定。重复分配会保留已有进度。</p>
        <div class="heading"><h2>学生进度</h2><el-input v-model="studentSearch" placeholder="筛选学生或班级" clearable /></div>
        <el-table :data="filteredStudents">
          <!-- @vue-generic {Student} -->
          <el-table-column label="学生">
            <template #default="{ row }">
              <UserName :user-id="row.id" :name="row.name" plain />
              <el-button link type="primary" @click="openStudent(row)">查看进度</el-button>
            </template>
          </el-table-column>
          <el-table-column prop="clazz" label="班级" />
          <el-table-column label="已通关"><template #default="{ row }">{{ row.passed }} / {{ row.total }}</template></el-table-column>
        </el-table>
      </template>
    </template>
    <el-dialog v-model="detailVisible" width="min(640px, 94vw)">
      <template #header="{ titleId, titleClass }">
        <span :id="titleId" :class="titleClass"><UserName :user-id="selectedStudent" :name="detailName" plain /> 的专项进度</span>
      </template>
      <div v-loading="detailLoading">
        <div v-for="view in detail" :key="view.stage.id" class="stage">
          <strong>{{ view.stage.title }}</strong>
          <span class="status">{{ view.state === 'passed' ? '已通关' : view.state === 'open' ? '已开放' : '未解锁' }}</span>
          <p v-if="view.problems.length">专项 AC：{{ view.problems.filter(problem => problem.state === 'accepted').map(problem => problem.pid || problem.title).join('、') || '暂无' }}</p>
          <el-button v-if="view.state !== 'locked'" text type="primary" @click="openSubmissions(view.stage.id, selectedStudent)">本关提交</el-button>
        </div>
      </div>
    </el-dialog>
    <el-dialog v-model="submissionsVisible" title="本关最近提交" width="min(720px, 94vw)">
      <el-table v-loading="submissionsLoading" :data="submissions">
        <el-table-column label="提交" width="110">
          <template #default="{ row }">
            <RouterLink v-if="!manage" :to="`/records/${row.id}`">#{{ row.id }}</RouterLink>
            <span v-else>#{{ row.id }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="pid" label="题号" />
        <el-table-column prop="status" label="结果" />
        <el-table-column label="提交时间" min-width="150">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </section>
</template>

<style scoped>
.specialty { min-height: 160px; }
.page-head { margin-bottom: 20px; }
.head-row { display: flex; align-items: center; justify-content: space-between; gap: 16px; flex-wrap: wrap; }
.head-actions { display: flex; align-items: center; gap: 12px; flex-shrink: 0; }
.page-title { margin: 10px 0 0; font-size: 30px; font-weight: 700; color: var(--oj-text); }
.back-link { display: inline-block; margin-bottom: 12px; color: var(--el-text-color-secondary); font-size: 14px; text-decoration: none; }
.back-link:hover { color: var(--el-color-primary); }
.heading { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.heading :deep(.el-input) { max-width: 240px; }
.stage { margin: 12px 0; }
.assignment-controls { margin-top: 12px; }
.status { margin-inline-start: 8px; }
.list-row { padding: 14px 0; border-bottom: 1px solid var(--oj-border); }
.list-row p { white-space: pre-wrap; overflow-wrap: anywhere; }
li { margin: 8px 0; }
</style>
