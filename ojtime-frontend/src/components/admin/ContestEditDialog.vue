<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { ArrowDown, ArrowUp, Delete, WarningFilled } from '@element-plus/icons-vue'
import { createContest, getContest, updateContest } from '@/api/contest'
import { listClazz } from '@/api/clazz'
import { searchUsers } from '@/api/message'
import { listProblems } from '@/api/problem'
import { problemOptionLabel, type ProblemOption } from '@/utils/problemOption'
import type { ClazzListItemVO, UserSearchVO } from '@/types/api'
import { limitOf } from '@/composables/useContentLimits'
import { uploadFile } from '@/api/file'
import MarkdownEditor from '@/components/MarkdownEditor.vue'
import { useDialogDraft } from '@/composables/useDialogDraft'

const emit = defineEmits<{
  (e: 'saved'): void
}>()

// ---------------------------------------------------------------------------
// 新建 / 编辑 dialog
// ---------------------------------------------------------------------------

interface ContestProblemDraft {
  problemId: number
  pid: string
  title: string
  score: number
}

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const defaultKind = ref<'contest' | 'homework' | ''>('')
const saving = ref(false)
const formRef = ref<FormInstance>()

/** 编辑前的原始状态（阶段186：用于天梯提示） */
const originalEndAt = ref<Date | null>(null)
const originalLadderEnabled = ref(false)
const originalKind = ref<string>()
const originalAudience = ref<'class' | 'students' | null>(null)
const studentOptions = ref<UserSearchVO[]>([])
const searchingStudents = ref(false)
let studentSearchRequest = 0

const form = reactive({
  title: '',
  content: '',
  kind: '' as string,
  homeworkAudience: 'class' as 'class' | 'students',
  students: [] as UserSearchVO[],
  rule: 'IOI',
  beginAt: null as Date | null,
  endAt: null as Date | null,
  lockAt: null as Date | null,
  // 封榜配置：开关 + 绝对时间 / 相对结束前 N 分钟
  freezeEnabled: false,
  freezeMode: 'absolute' as 'absolute' | 'relative',
  lockMinutesBeforeEnd: 30,
  isPublic: true,
  /** 可见范围四档（多校区改造 R5）：public / school / campus / clazz */
  audience: 'public',
  allowRegister: false,
  problemPublic: false,
  hideProblems: true,
  allowLateSubmit: true,
  arenaEnabled: false,
  studioEnabled: false,
  screenSwitchMonitor: false,
  screenSwitchLimit: 3,
  allowCopyPaste: true,
  allowedLanguages: [] as string[],
  showRanking: true,
  clazzIds: [] as number[],
  problems: [] as ContestProblemDraft[],
  /** 横幅图片 URL（可空 → 默认样式横幅） */
  bannerUrl: '',
  /** 首页轮播专用横幅（可空 → 首页沿用 bannerUrl） */
  homeBannerUrl: '',
})

// 公开开关 ↔ 可见范围四档 联动（多校区改造 R5）：公开=public，关闭时默认 school
watch(() => form.audience, (v) => {
  if (v === 'public' && !form.isPublic) form.isPublic = true
  if (v !== 'public' && form.isPublic) form.isPublic = false
})
watch(() => form.isPublic, (v) => {
  if (v && form.audience !== 'public') form.audience = 'public'
  if (!v && form.audience === 'public') form.audience = 'school'
})
// 作业不支持竞赛模式、封榜和横幅：切换到作业时自动关闭并重置
watch(() => form.kind, (v) => {
  if (v === 'homework') {
    form.arenaEnabled = false
    form.studioEnabled = false
    form.screenSwitchMonitor = false
    form.allowCopyPaste = true
    form.allowedLanguages = []
    form.freezeEnabled = false
    form.lockAt = null
    form.bannerUrl = ''
    form.homeBannerUrl = ''
  }
})

const isHomework = computed(() => form.kind === 'homework')
const showKindSelect = computed(() => dialogMode.value === 'create' && !defaultKind.value)
const scopedHomework = computed(() => isHomework.value
  && (dialogMode.value === 'create' || originalKind.value === 'contest' || originalAudience.value !== null))
const selectableStudents = computed(() => [...new Map(
  [...form.students, ...studentOptions.value].map(student => [student.id, student]),
).values()])

async function searchStudents(keyword: string) {
  const request = ++studentSearchRequest
  studentOptions.value = []
  searchingStudents.value = Boolean(keyword.trim())
  if (!searchingStudents.value) return
  try {
    const results = await searchUsers(keyword.trim())
    if (request === studentSearchRequest) studentOptions.value = results
  } catch {
    // 错误提示由请求拦截器处理
  } finally {
    if (request === studentSearchRequest) searchingStudents.value = false
  }
}

const rules: FormRules = {
  title: [{ required: true, message: '请填写标题', trigger: 'blur' }],
  kind: [{ required: true, message: '请选择类型（比赛或作业）', trigger: 'change' }],
  beginAt: [{ required: true, message: '请选择开始时间', trigger: 'change' }],
  endAt: [{ required: true, message: '请选择结束时间', trigger: 'change' }],
}

// 字数限制（阶段143）
const titleMax = computed(() => limitOf('limit.contest.title'))

// 草稿：区分创建/编辑模式（及作业/比赛）
const draftKey = computed(() =>
  dialogMode.value === 'create'
    ? (defaultKind.value ? `contest-create-${defaultKind.value}` : 'contest-create')
    : `contest-edit-${editingId.value ?? 'new'}`,
)

const { clearDraft } = useDialogDraft({
  visible: dialogVisible,
  form,
  key: draftKey,
  debounceMs: 600,
  onRestored: (draft) => {
    // 把 JSON 序列化后的日期字符串转回 Date 对象
    const fields = ['beginAt', 'endAt', 'lockAt'] as const
    for (const f of fields) {
      const v = (draft as any)[f]
      if (typeof v === 'string') {
        ;(form as any)[f] = new Date(v)
      }
    }
    if (dialogMode.value === 'create' && defaultKind.value) {
      form.kind = defaultKind.value
    }
    // problems 数组里的字段都是简单类型，无需特殊处理
  },
})

// 班级范围选项（懒加载一次）
const clazzOptions = ref<ClazzListItemVO[]>([])
let clazzLoaded = false

// ---------------------------------------------------------------------------
// 横幅图片（比赛横幅轮播）：可填 URL，也可上传图片（/api/files）
// ---------------------------------------------------------------------------

const bannerUploading = ref(false)
/** 隐藏的 file input：由「上传图片」按钮点击触发选择文件 */
const bannerFileInput = ref<HTMLInputElement | null>(null)

function pickBannerImage() {
  if (bannerUploading.value) return
  bannerFileInput.value?.click()
}

// 首页轮播专用横幅（可选）：没传就用上面那张横幅
const homeBannerUploading = ref(false)
const homeBannerFileInput = ref<HTMLInputElement | null>(null)

function pickHomeBannerImage() {
  if (homeBannerUploading.value) return
  homeBannerFileInput.value?.click()
}

async function onHomeBannerUpload(e: Event) {
  const input = e.target as HTMLInputElement
  const f = input.files && input.files[0]
  input.value = ''
  if (!f) return
  homeBannerUploading.value = true
  try {
    const vo = await uploadFile(f, 'common')
    form.homeBannerUrl = vo.url
    ElMessage.success('首页横幅已上传')
  } catch {
    // 具体错误提示由 request 拦截器给出
  } finally {
    homeBannerUploading.value = false
  }
}

async function onBannerUpload(e: Event) {
  const input = e.target as HTMLInputElement
  const f = input.files && input.files[0]
  input.value = ''
  if (!f) return
  bannerUploading.value = true
  try {
    const vo = await uploadFile(f, 'common')
    form.bannerUrl = vo.url
    ElMessage.success('图片已上传')
  } catch {
    // 具体错误提示由 request 拦截器给出
  } finally {
    bannerUploading.value = false
  }
}

function clearBanner() {
  form.bannerUrl = ''
}

async function loadClazzOptions() {
  if (clazzLoaded) return
  try {
    const data = await listClazz({ page: 1, size: 100 })
    clazzOptions.value = data.items
  } catch {
    clazzOptions.value = []
  } finally {
    clazzLoaded = true
  }
}

// 题目选择器
const problemOptions = ref<(ProblemOption & { id: number })[]>([])
const problemSearchLoading = ref(false)

async function searchProblems(kw: string) {
  if (!kw) {
    problemOptions.value = []
    return
  }
  problemSearchLoading.value = true
  try {
    const data = await listProblems({ keyword: kw, size: 20 })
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
  form.problems.push({ problemId: id, pid: p.pid, title: p.title, score: 100 })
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
  form.content = ''
  form.kind = ''
  form.homeworkAudience = 'class'
  form.students = []
  originalKind.value = undefined
  originalAudience.value = null
  studentSearchRequest++
  studentOptions.value = []
  searchingStudents.value = false
  form.rule = 'IOI'
  form.beginAt = null
  form.endAt = null
  form.lockAt = null
  form.freezeEnabled = false
  form.freezeMode = 'absolute'
  form.lockMinutesBeforeEnd = 30
  form.isPublic = true
  form.audience = 'public'
  form.allowRegister = false
  form.problemPublic = false
  form.hideProblems = true
  form.allowLateSubmit = true
  form.arenaEnabled = false
  form.studioEnabled = false
  form.screenSwitchMonitor = false
  form.screenSwitchLimit = 3
  form.allowCopyPaste = true
  form.allowedLanguages = []
  form.showRanking = true
  form.clazzIds = []
  form.problems = []
  formRef.value?.clearValidate()
}

function openCreate(kind?: 'contest' | 'homework') {
  dialogMode.value = 'create'
  editingId.value = null
  defaultKind.value = kind ?? ''
  resetForm()
  if (kind) form.kind = kind
  dialogVisible.value = true
  loadClazzOptions()
}

async function openEdit(id: number) {
  dialogMode.value = 'edit'
  editingId.value = id
  defaultKind.value = ''
  resetForm()
  dialogVisible.value = true
  loadClazzOptions()
  try {
    const d = await getContest(id)
    if (editingId.value !== d.id) return
    form.title = d.title
    form.content = d.content ?? ''
    form.kind = d.kind === 'homework' ? 'homework' : 'contest'
    originalKind.value = form.kind
    originalAudience.value = d.homeworkAudience ?? null
    form.homeworkAudience = originalAudience.value ?? 'class'
    form.rule = ['ACM', 'OI', 'IOI', 'LEDO'].includes(d.rule) ? d.rule : 'ACM'
    form.beginAt = d.beginAt ? new Date(d.beginAt) : null
    form.endAt = d.endAt ? new Date(d.endAt) : null
    form.lockAt = d.lockAt ? new Date(d.lockAt) : null
    form.freezeEnabled = !!d.lockAt
    form.freezeMode = 'absolute'
    form.lockMinutesBeforeEnd = 30
    form.isPublic = d.isPublic
    form.audience = (d as { audience?: string }).audience
      || (d.kind === 'homework' ? 'clazz' : (d.isPublic ? 'public' : 'school'))
    form.allowRegister = d.allowRegister
    form.problemPublic = d.problemPublic
    form.hideProblems = d.hideProblems !== false
    form.allowLateSubmit = d.allowLateSubmit !== false
    form.arenaEnabled = form.kind !== 'homework' && d.arenaEnabled === true
    form.studioEnabled = d.studioEnabled === true
    form.screenSwitchMonitor = d.screenSwitchMonitor === true
    form.screenSwitchLimit = d.screenSwitchLimit ?? 3
    form.allowCopyPaste = d.allowCopyPaste !== false
    form.allowedLanguages = (d.allowedLanguages || '').split(',').map((s) => s.trim()).filter(Boolean)
    form.showRanking = d.showRanking !== false
    form.clazzIds = (d.clazzIds && d.clazzIds.length ? [...d.clazzIds] : (d.clazzId != null ? [d.clazzId] : []))
    originalEndAt.value = d.endAt ? new Date(d.endAt) : null
    originalLadderEnabled.value = d.ladderEnabled !== false
    form.bannerUrl = d.bannerUrl ?? ''
    form.homeBannerUrl = d.homeBannerUrl ?? ''
    form.problems = [...d.problems]
      .sort((a, b) => a.displayOrder - b.displayOrder)
      .map((p) => ({
        problemId: p.problemId,
        pid: p.pid,
        title: p.title,
        score: p.score,
      }))
  } catch {
    // 拉不到详情不阻塞编辑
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
  if (form.endAt && form.beginAt && form.endAt.getTime() <= form.beginAt.getTime()) {
    ElMessage.warning('结束时间需晚于开始时间')
    return
  }
  if (form.freezeEnabled && form.freezeMode === 'relative' && !form.endAt) {
    ElMessage.warning('相对封榜（结束前 N 分钟）需先设置结束时间')
    return
  }
  if (scopedHomework.value) {
    if (form.homeworkAudience === 'class' && !form.clazzIds.length) {
      ElMessage.warning('请至少选择一个作业班级')
      return
    }
    if (form.homeworkAudience === 'students' && !originalAudience.value && !form.students.length) {
      ElMessage.warning('请至少选择一位学生')
      return
    }
  }
  // 阶段186：已结束的天梯赛被延期，提示天梯不会自动更新
  if (dialogMode.value === 'edit' && originalLadderEnabled.value && originalEndAt.value) {
    const wasEnded = originalEndAt.value.getTime() <= Date.now()
    const extended = !!form.endAt && form.endAt.getTime() > originalEndAt.value.getTime()
    const nowStillRunning = !!form.endAt && form.endAt.getTime() > Date.now()
    if (wasEnded && extended && nowStillRunning) {
      try {
        await ElMessageBox.confirm(
          '该比赛此前已结束，天梯积分已按当时的成绩结算。延长比赛时间后，新产生的提交与新参加的选手不会自动计入天梯分。',
          '比赛延期提醒',
          { confirmButtonText: '继续保存', cancelButtonText: '取消', type: 'warning' },
        )
      } catch {
        return
      }
    }
  }
  saving.value = true
  try {
    const problems = form.problems.map((p, i) => ({
      problemId: p.problemId,
      score: p.score,
      displayOrder: i + 1,
    }))
    // 封榜配置：关闭 → freezeEnabled:false（后端清空）；绝对 → lockAt；相对 → lockMinutesBeforeEnd
    const freezePayload = (isHomework.value || !form.freezeEnabled)
      ? { freezeEnabled: false }
      : form.freezeMode === 'relative'
        ? { freezeEnabled: true, lockMinutesBeforeEnd: form.lockMinutesBeforeEnd }
        : {
            freezeEnabled: true,
            lockAt: form.lockAt ? form.lockAt.toISOString() : undefined,
          }
    const arena = form.kind !== 'homework' && form.arenaEnabled
    const payload = {
      title: form.title,
      content: form.content,
      kind: form.kind,
      rule: form.rule,
      beginAt: form.beginAt ? form.beginAt.toISOString() : undefined,
      endAt: form.endAt ? form.endAt.toISOString() : undefined,
      ...freezePayload,
      isPublic: !scopedHomework.value && form.audience === 'public',
      audience: scopedHomework.value ? 'clazz' : form.audience,
      allowRegister: !scopedHomework.value && form.allowRegister,
      problemPublic: form.problemPublic,
      hideProblems: form.hideProblems,
      allowLateSubmit: form.allowLateSubmit,
      arenaEnabled: arena,
      studioEnabled: arena ? form.studioEnabled : false,
      screenSwitchMonitor: arena ? form.screenSwitchMonitor : false,
      screenSwitchLimit: form.screenSwitchLimit,
      allowCopyPaste: arena ? form.allowCopyPaste : true,
      allowedLanguages: arena ? form.allowedLanguages.join(',') : '',
      showRanking: form.showRanking,
      ...(scopedHomework.value
        ? {
            homeworkAudience: form.homeworkAudience,
            clazzIds: form.homeworkAudience === 'class' ? form.clazzIds : [],
            ...(form.homeworkAudience === 'students' && dialogMode.value === 'create'
              ? { participantIds: form.students.map(student => student.id) }
              : {}),
          }
        : { clazzIds: form.isPublic ? undefined : form.clazzIds }),
      // 横幅图片：作业无横幅；空串 → 后端置 null（回默认样式）
      bannerUrl: isHomework.value ? '' : form.bannerUrl.trim(),
      // 首页轮播专用横幅：作业无横幅；空串 → 后端置 null（首页改用上面那张）
      homeBannerUrl: isHomework.value ? '' : form.homeBannerUrl.trim(),
      problems,
    }
    if (dialogMode.value === 'create') {
      await createContest(payload)
      ElMessage.success('创建成功')
    } else if (editingId.value != null) {
      await updateContest(editingId.value, payload)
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
    :title="form.kind === 'homework' ? (dialogMode === 'create' ? '布置作业' : '编辑作业') : form.kind === 'contest' ? (dialogMode === 'create' ? '新建比赛' : '编辑比赛') : (dialogMode === 'create' ? '新建比赛/作业' : '编辑比赛/作业')"
    width="820px"
    destroy-on-close
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
      <el-form-item label="标题" prop="title">
        <el-input v-model="form.title" :placeholder="isHomework ? '作业标题' : '比赛标题'" :maxlength="titleMax" show-word-limit />
      </el-form-item>
      <el-form-item :label="isHomework ? '作业说明' : '比赛说明'">
        <MarkdownEditor
          v-model="form.content"
          :placeholder="isHomework ? '作业说明 / 要求（支持 Markdown）' : '比赛说明 / 详情（支持 Markdown）：赛制、注意事项、时间安排等'"
          :rows="8"
        />
      </el-form-item>
      <el-form-item v-if="showKindSelect" label="类型" prop="kind" required>
        <el-select
          v-model="form.kind"
          :disabled="originalAudience !== null"
          class="w-full"
          placeholder="⚠️ 必须选择：比赛 还是 作业"
        >
          <el-option label="比赛（contest）—— 计入天梯榜" value="contest" />
          <el-option label="作业（homework）—— 不计天梯榜" value="homework" />
        </el-select>
        <div class="kind-tip">
          <el-icon><WarningFilled /></el-icon>
          <span>请<strong>严格选择</strong>：<strong>比赛</strong>会计入天梯榜；<strong>作业</strong>不计天梯。此选项影响天梯结算，请勿随意选错！</span>
        </div>
      </el-form-item>
      <el-row :gutter="12">
        <el-col :span="8">
          <el-form-item v-if="form.kind !== 'homework'" label="赛制">
            <el-select v-model="form.rule" class="w-full">
              <el-option label="ACM" value="ACM" />
              <el-option label="OI" value="OI" />
              <el-option label="IOI" value="IOI" />
              <el-option label="乐多" value="LEDO" />
            </el-select>
          </el-form-item>
        </el-col>
      </el-row>
      <el-form-item label="开始时间" prop="beginAt">
        <el-date-picker
          v-model="form.beginAt"
          type="datetime"
          placeholder="选择开始时间"
          format="YYYY-MM-DD HH:mm"
        />
      </el-form-item>
      <el-form-item label="结束时间" prop="endAt">
        <el-date-picker
          v-model="form.endAt"
          type="datetime"
          placeholder="选择结束时间"
          format="YYYY-MM-DD HH:mm"
        />
      </el-form-item>
      <el-form-item v-if="!isHomework" label="封榜">
        <div class="freeze-row">
          <el-switch v-model="form.freezeEnabled" />
          <template v-if="form.freezeEnabled">
            <el-radio-group v-model="form.freezeMode" size="small">
              <el-radio-button value="absolute">绝对时间</el-radio-button>
              <el-radio-button value="relative">结束前</el-radio-button>
            </el-radio-group>
            <el-date-picker
              v-if="form.freezeMode === 'absolute'"
              v-model="form.lockAt"
              type="datetime"
              placeholder="封榜时刻"
              format="YYYY-MM-DD HH:mm"
            />
            <template v-else>
              <el-input-number
                v-model="form.lockMinutesBeforeEnd"
                :min="0"
                :max="100000"
                size="small"
              />
              <span class="freeze-unit">分钟前（相对结束时间）</span>
            </template>
          </template>
          <span v-else class="freeze-hint">关闭（不封榜，榜单实时）</span>
        </div>
      </el-form-item>
      <el-row :gutter="12">
        <el-col v-if="!scopedHomework" :span="8">
          <el-form-item label="公开">
            <el-switch v-model="form.isPublic" />
          </el-form-item>
        </el-col>
        <el-col v-if="!scopedHomework" :span="8">
          <el-form-item label="可见范围">
            <el-select v-model="form.audience" size="small" style="width: 100%">
              <el-option label="公开（含游客）" value="public" />
              <el-option label="全校（登录学生）" value="school" />
              <el-option label="本校区" value="campus" />
              <el-option label="指定班级" value="clazz" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col v-if="!scopedHomework" :span="8">
          <el-form-item label="开放报名">
            <el-switch v-model="form.allowRegister" />
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="题面公开">
            <el-switch v-model="form.problemPublic" />
          </el-form-item>
        </el-col>
      </el-row>
      <el-row :gutter="12">
        <el-col :span="16">
          <el-form-item :label="isHomework ? '作业期间隐藏题目' : '比赛中隐藏题目'">
            <el-switch v-model="form.hideProblems" active-text="隐藏" inactive-text="显示" />
            <span class="hint-inline">{{ isHomework ? '开启后该作业的题在作业期间对学生从题库中隐藏（仍可从作业页进入）' : '开启后该比赛的题在比赛期间对学生从题库中隐藏（仍可从比赛页进入）' }}</span>
          </el-form-item>
        </el-col>
      </el-row>
      <el-row :gutter="12">
        <el-col :span="16">
          <el-form-item label="结束后允许补交">
            <el-switch v-model="form.allowLateSubmit" active-text="允许" inactive-text="禁止" />
            <span v-if="isHomework" class="hint-inline">开启后截止时间之后学生仍可补交；关闭则截止后直接拒绝提交</span>
            <span v-else class="hint-inline">开启后比赛结束后学生仍可提交（已报名 / 参赛班成员），但补交成绩<b>不计入比赛成绩</b>，仅在排名里显示为「赛内分/赛后分」；关闭则结束后直接拒绝提交</span>
          </el-form-item>
        </el-col>
      </el-row>
      <el-row v-if="!scopedHomework" :gutter="12">
        <el-col :span="12">
          <el-form-item label="赛中开放榜单">
            <el-switch v-model="form.showRanking" active-text="开放" inactive-text="隐藏" />
            <span class="hint-inline">隐藏后学生赛中不可查看榜单</span>
          </el-form-item>
        </el-col>
      </el-row>
      <el-row v-if="form.kind !== 'homework'" :gutter="12">
        <el-col :span="24">
          <el-form-item label="竞赛模式">
            <el-switch v-model="form.arenaEnabled" active-text="开启" inactive-text="关闭" />
            <span class="hint-inline">开启后显示「进入竞赛模式」入口，并可配置 Studio 调试、防切屏监控、禁止复制粘贴、限制编程语言等选项</span>
          </el-form-item>
        </el-col>
      </el-row>
      <div v-if="form.kind !== 'homework' && form.arenaEnabled" class="arena-options-box">
        <el-row :gutter="12">
          <el-col :span="24">
            <el-form-item label="Studio 调试">
              <el-switch v-model="form.studioEnabled" active-text="开启" inactive-text="关闭" />
              <span class="hint-inline">开启后，学生可在比赛/作业页面内使用在线 C++ 断点调试，减少切屏</span>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="24">
            <el-form-item label="防切屏监控">
              <el-switch v-model="form.screenSwitchMonitor" active-text="开启" inactive-text="关闭" />
              <span class="hint-inline">开启后学生需点击进入全屏作答，退出全屏或离开页面将记入监考日志（建议同时开启 Studio 调试）</span>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row v-if="form.screenSwitchMonitor" :gutter="12">
          <el-col :span="12">
            <el-form-item label="异常标红阈值">
              <el-input-number v-model="form.screenSwitchLimit" :min="0" :max="100" :step="1" />
              <span class="hint-inline">次（0 表示仅记录不标红）</span>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="24">
            <el-form-item label="允许复制粘贴">
              <el-switch v-model="form.allowCopyPaste" active-text="允许" inactive-text="禁止" />
              <span class="hint-inline">禁止后赛中粘贴代码将被拦截并记入监考日志</span>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="24">
            <el-form-item label="限制编程语言">
              <el-checkbox-group v-model="form.allowedLanguages">
                <el-checkbox value="cpp">C++</el-checkbox>
                <el-checkbox value="python">Python</el-checkbox>
                <el-checkbox value="java">Java</el-checkbox>
              </el-checkbox-group>
              <span class="hint-inline">不勾选表示不限制语言</span>
            </el-form-item>
          </el-col>
        </el-row>
      </div>
      <el-form-item v-if="scopedHomework" label="作业布置方式" required>
        <el-radio-group v-model="form.homeworkAudience" :disabled="originalAudience !== null">
          <el-radio-button value="class">按班级</el-radio-button>
          <el-radio-button v-if="dialogMode === 'create' || originalAudience === 'students'" value="students">指定学生</el-radio-button>
        </el-radio-group>
        <div class="hint-inline">作业仅向所选班级或学生开放，不开放自主报名。</div>
      </el-form-item>
      <el-form-item v-if="scopedHomework && form.homeworkAudience === 'students'" label="指定学生" :required="!originalAudience">
        <el-select v-if="!originalAudience" v-model="form.students" multiple filterable remote reserve-keyword
          value-key="id" :remote-method="searchStudents" :loading="searchingStudents" class="w-full"
          placeholder="搜索用户名或姓名">
          <el-option v-for="student in selectableStudents" :key="student.id" :value="student"
            :label="student.realname ? `${student.realname}（${student.username}）` : student.username" />
        </el-select>
        <span v-else>可在作业详情的「管理」页调整名单。</span>
      </el-form-item>
      <el-form-item v-if="!scopedHomework || form.homeworkAudience === 'class'" label="班级范围" :required="scopedHomework">
        <el-select
          v-model="form.clazzIds"
          multiple
          collapse-tags
          collapse-tags-tooltip
          clearable
          :disabled="!scopedHomework && form.isPublic"
          :placeholder="scopedHomework ? '至少选择一个班级' : (form.isPublic ? '公开比赛全站可见，无需限定班级' : '可选，可多选班级；指定后这些班成员可参与')"
          class="w-full"
        >
          <el-option
            v-for="c in clazzOptions"
            :key="c.id"
            :label="c.name"
            :value="c.id"
          />
        </el-select>
        <div v-if="!scopedHomework && form.isPublic" class="hint-inline" style="display:block;margin-top:4px;">
          当前为「公开」比赛，全站学生均可见，班级范围不生效。如需限定某个班，请关闭上方「公开」开关。
        </div>
        <div v-else-if="!scopedHomework" class="hint-inline" style="display:block;margin-top:4px;">
          当前为「非公开」比赛，仅所选班级成员与已加入的参赛者可见。
        </div>
      </el-form-item>

      <el-form-item v-if="!isHomework" label="横幅图片">
        <div class="banner-field">
          <el-input
            v-model="form.bannerUrl"
            placeholder="填写图片 URL，或点右侧上传"
            clearable
            :disabled="bannerUploading"
          />
          <input
            ref="bannerFileInput"
            type="file"
            accept="image/*"
            class="banner-file"
            @change="onBannerUpload"
          />
          <el-button :loading="bannerUploading" size="default" @click="pickBannerImage">
            {{ bannerUploading ? '上传中' : '上传图片' }}
          </el-button>
          <el-button v-if="form.bannerUrl" text @click="clearBanner">清除</el-button>
          <div class="banner-preview">
            <img v-if="form.bannerUrl" :src="form.bannerUrl" alt="横幅预览" />
          </div>
        </div>
        <div class="hint-inline" style="display:block;margin-top:4px;">
          不填则使用默认样式横幅（深色渐变 + 大标题）。首页与比赛页已统一比例并居中铺满显示，建议 1500 × 450 或 1200 × 400（约 3:1 ~ 3.5:1）。
        </div>
      </el-form-item>

      <el-form-item v-if="!isHomework" label="首页横幅">
        <div class="banner-field">
          <el-input
            v-model="form.homeBannerUrl"
            placeholder="留空则首页沿用上面那张横幅"
            clearable
            :disabled="homeBannerUploading"
          />
          <input
            ref="homeBannerFileInput"
            type="file"
            accept="image/*"
            class="banner-file"
            @change="onHomeBannerUpload"
          />
          <el-button :loading="homeBannerUploading" size="default" @click="pickHomeBannerImage">
            {{ homeBannerUploading ? '上传中' : '上传图片' }}
          </el-button>
          <el-button v-if="form.homeBannerUrl" text @click="form.homeBannerUrl = ''">清除</el-button>
          <div class="banner-preview">
            <img v-if="form.homeBannerUrl" :src="form.homeBannerUrl" alt="首页横幅预览" />
          </div>
        </div>
        <div class="hint-inline" style="display:block;margin-top:4px;">
          可选。想让首页轮播换一张构图不同的图，就在这里上传；首页区接近 3:1，建议 1200 × 400 左右。不填则首页沿用上面那张横幅。
        </div>
      </el-form-item>

      <el-divider content-position="left">题目与分值</el-divider>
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
        <el-table-column prop="title" label="题目" min-width="220" />
        <el-table-column label="分值" width="140">
          <template #default="{ row }">
            <el-input-number v-model="row.score" :min="1" :max="1000" controls-position="right" size="small" />
          </template>
        </el-table-column>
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
.w-full {
  width: 100%;
}

/* 横幅图片字段 */
.banner-field {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  width: 100%;
}

.banner-field .el-input {
  flex: 1 1 320px;
}

.banner-file {
  display: none;
}

.banner-preview img {
  display: block;
  max-width: 320px;
  max-height: 80px;
  border-radius: 6px;
  border: 1px solid var(--el-border-color-lighter);
  object-fit: cover;
}

.kind-tip {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 6px;
  padding: 6px 10px;
  background: var(--el-color-warning-light-9, #fdf6ec);
  border: 1px solid var(--el-color-warning-light-5, #f5dab1);
  border-radius: 4px;
  font-size: 12.5px;
  line-height: 1.5;
  color: var(--el-color-warning-dark-2, #b88230);
}
.kind-tip .el-icon {
  margin-top: 2px;
  flex-shrink: 0;
}
.kind-tip strong {
  color: var(--el-color-danger, #f56c6c);
}

.hint-inline {
  margin-left: 10px;
  font-size: 12.5px;
  color: var(--oj-text-muted, #909399);
}

.arena-options-box {
  margin: -4px 0 14px 12px;
  padding: 12px 14px 2px;
  border-left: 3px solid var(--el-color-primary);
  border-radius: 0 6px 6px 0;
  background: var(--el-fill-color-lighter);
}

.problem-picker {
  margin-bottom: 12px;
}

.freeze-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.freeze-unit {
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.freeze-hint {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.picker-select {
  width: 100%;
}

.problem-table {
  width: 100%;
}
</style>
