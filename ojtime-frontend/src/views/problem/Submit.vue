<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft } from '@element-plus/icons-vue'
import { getProblemByPid } from '@/api/problem'
import { getContest } from '@/api/contest'
import { submitCode, submitContestMode } from '@/api/record'
import { getCodeDraft, saveCodeDraft } from '@/api/codeDraft'
import { useSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'
import { useIdePrefStore } from '@/stores/idePref'
import type { ProblemVO } from '@/types/api'
import MarkdownView from '@/components/MarkdownView.vue'
import ObjectiveForm from '@/components/ObjectiveForm.vue'
import { limitOf } from '@/composables/useContentLimits'
import { formatMemoryKb, formatTimeMs } from '@/utils/format'
import { cleanObjectiveMarkdown } from '@/utils/objective'
import { useObjectiveAnswer } from '@/composables/useObjectiveAnswer'
import { useGoBack } from '@/composables/useGoBack'

const CodeEditor = defineAsyncComponent(() => import('@/components/CodeEditor.vue'))
const ContestModeUpload = defineAsyncComponent(() => import('@/components/ContestModeUpload.vue'))

const route = useRoute()
const router = useRouter()
const { goBack } = useGoBack(
  typeof route.params.pid === 'string' ? `/problems/${route.params.pid}` : '/problems',
)

const loading = ref(false)
const submitting = ref(false)
const problem = ref<ProblemVO | null>(null)

const settingsStore = useSettingsStore()
const userStore = useUserStore()
const idePref = useIdePrefStore()

const language = ref('cpp')
const code = ref('')

// 字数限制（阶段143）：提交代码按字符数单独限
const recordCodeMax = computed(() => limitOf('limit.record.code'))
const codeOver = computed(() => code.value.length > recordCodeMax.value)

/** C++ 编译标准（仅 cpp 语言生效；选项来自后台 judge.cpp.allowedStds） */
const cppStd = ref('')
/** C++ 是否开启 -O2（仅 cpp 语言生效；默认取后台 judge.cpp.defaultOptimize） */
const cppOptimize = ref(true)

/** 提交答案题（answer）的答案文件行（阶段64：多文件提交） */
interface AnswerFileRow {
  name: string
  content: string
}

/** 提交答案题（answer）的答案文件列表（默认一个空文件，保持单文本提交的可读性） */
const answerFiles = ref<AnswerFileRow[]>([{ name: '', content: '' }])

/** 新增一个答案文件（最多 20 个，与后端上限一致） */
function addAnswerFile() {
  if (answerFiles.value.length >= 20) {
    ElMessage.warning('最多 20 个答案文件')
    return
  }
  answerFiles.value.push({ name: '', content: '' })
}

/** 删除指定答案文件（至少保留一个） */
function removeAnswerFile(index: number) {
  if (answerFiles.value.length <= 1) {
    ElMessage.warning('至少保留一个答案文件')
    return
  }
  answerFiles.value.splice(index, 1)
}

/** 客观题作答（含服务端草稿跨设备同步 + localStorage 离线兜底，复用统一 composable） */
const objective = useObjectiveAnswer(problem, {
  pid: computed(() => route.params.pid as string | undefined),
  userId: computed(() => userStore.userInfo?.username ?? userStore.userInfo?.id),
  // 已登录启用服务端草稿；未登录降级 localStorage
  sync: computed(() => userStore.isLoggedIn),
})

const isObjective = computed(() => problem.value?.type === 'objective')
const isAnswer = computed(() => problem.value?.type === 'answer')

/** 是否处于比赛模式（备赛状态）：仅编程题生效，客观题/提交答案题不走比赛模式 */
const isContestMode = computed(
  () => !isObjective.value && !isAnswer.value && !!userStore.userInfo?.contestMode,
)

/** 是否展示 C++ 编译参数：普通/SPJ 编程题 + 选中 cpp */
const isCpp = computed(() => !isObjective.value && !isAnswer.value && language.value === 'cpp')

/** C++ 标准下拉选项（来自后台设置） */
const cppStdOptions = computed(() => settingsStore.cppAllowedStds)

/** 只读题面（客观题去掉控件标记与选项列表，右侧表单内会完整渲染） */
const readableContent = computed(() =>
  isObjective.value ? cleanObjectiveMarkdown(problem.value?.content ?? '') : problem.value?.content,
)

/** 比赛/作业上下文（从 query 传入，提交时归属该比赛） */
const contestId = computed(() => {
  const cid = route.query.contestId
  return cid ? Number(cid) : undefined
})

const contestKind = ref<'contest' | 'homework'>('contest')
const contestTitle = ref('')

watch(
  contestId,
  async (cid) => {
    if (cid === undefined) {
      contestKind.value = 'contest'
      contestTitle.value = ''
      return
    }
    try {
      const c = await getContest(cid)
      contestKind.value = c.kind === 'homework' ? 'homework' : 'contest'
      contestTitle.value = c.title
    } catch {
      contestKind.value = 'contest'
      contestTitle.value = ''
    }
  },
  { immediate: true },
)

const languageOptions = [
  { value: 'cpp', label: 'C++ (cpp)' },
  { value: 'python', label: 'Python (python)' },
  { value: 'java', label: 'Java (java)' },
]

/** 加载完整题面 */
async function load() {
  loading.value = true
  try {
    const pid = route.params.pid
    if (typeof pid === 'string') {
      problem.value = await getProblemByPid(pid)
    }
  } catch (e) {
    // 404 = 题目不存在或无权访问：清空题目并直接跳回题库/比赛页
    const status = (e as { response?: { status?: number } })?.response?.status
    problem.value = null
    if (status === 404) {
      ElMessage.error('该题目不存在，或你当前无权访问')
      const cid = route.query.contestId
      router.replace(cid ? `/contests/${cid}` : '/problems')
      loading.value = false
      return
    }
  } finally {
    loading.value = false
  }
  // 初始化 C++ 编译参数默认值（设置未就绪时 store 已含默认兜底）
  cppStd.value = settingsStore.cppDefaultStd
  cppOptimize.value = settingsStore.cppDefaultOptimize
  // 确保 IDE 偏好（含 186 代码模板）已加载后再拉草稿
  await idePref.ensureLoaded()
  // 加载代码草稿（仅登录用户；编程题才有）
  await loadCodeDraft()
  applyTemplateIfEmpty(language.value)
}

// ---------------------------------------------------------------------
// 代码草稿（跨设备）：按题 + 语言保存/恢复，记住上次提交的代码
// ---------------------------------------------------------------------
let draftHydrated = false
let draftTimer: ReturnType<typeof setTimeout> | null = null

/** 加载当前题 + 当前语言的代码草稿（登录时才拉）。 */
async function loadCodeDraft() {
  draftHydrated = false
  if (!userStore.isLoggedIn || !problem.value || isObjective.value || isAnswer.value) return
  try {
    const d = await getCodeDraft(problem.value.id, language.value)
    // 仅当当前编辑器为空（未手动输入）时才回填，避免覆盖用户正在输的内容
    if (d && d.code && !code.value.trim()) {
      code.value = d.code
    }
  } catch {
    /* 静默：草稿拉取失败不影响提交 */
  } finally {
    draftHydrated = true
  }
}

/** 节流保存当前代码草稿（编程题 + 登录 + 已水合）。 */
function scheduleSaveCodeDraft() {
  if (!draftHydrated || !userStore.isLoggedIn || !problem.value || isObjective.value || isAnswer.value) return
  if (draftTimer) clearTimeout(draftTimer)
  const pid = problem.value.id
  const lang = language.value
  const val = code.value
  draftTimer = setTimeout(() => {
    saveCodeDraft(pid, lang, val).catch(() => {
      /* 静默：草稿保存失败不影响使用 */
    })
  }, 800)
}

/** 编辑器为空时按语言填入模板（绝不覆盖已有代码/草稿）；客观题/答案题不适用。 */
function applyTemplateIfEmpty(lang: string) {
  if (isObjective.value || isAnswer.value) return
  if (code.value.trim()) return
  const tpl = idePref.templateFor(lang)
  if (tpl) code.value = tpl
}

// 代码变化 → 节流存草稿
watch(code, () => scheduleSaveCodeDraft())
// 切换语言 → 重新加载该语言的草稿；无草稿且编辑器为空则填入该语言模板
watch(language, async () => {
  await loadCodeDraft()
  applyTemplateIfEmpty(language.value)
})

/** 提交编程题代码 */
async function submitCodeAnswer() {
  if (!problem.value) return
  if (!code.value.trim()) {
    ElMessage.warning('请先输入代码')
    return
  }
  if (codeOver.value) {
    ElMessage.warning('代码超出字数上限（最多 ' + recordCodeMax.value + ' 字），请删减后再提交')
    return
  }
  submitting.value = true
  try {
    const record = await submitCode({
      problemId: problem.value.id,
      contestId: contestId.value,
      language: language.value,
      code: code.value,
      ...(language.value === 'cpp'
        ? { std: cppStd.value, optimize: cppOptimize.value }
        : {}),
    })
    // 提交前确保草稿已存（记住最后一次提交的代码）
    saveCodeDraft(problem.value.id, language.value, code.value).catch(() => {})
    if (record.aiCanceled) ElMessage.warning('命中 AI 违规规则，本次提交已取消评测')
    else ElMessage.success('提交成功，正在判题…')
    router.push(`/records/${record.id}`)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    submitting.value = false
  }
}

/** 提交客观题答案（YAML）——未作答提醒 / 提交 / 清草稿均由 composable 处理 */
async function submitObjective() {
  if (!problem.value) return
  submitting.value = true
  try {
    const record = await objective.submit({
      problemId: problem.value.id,
      contestId: contestId.value,
    })
    if (record) {
      router.push(`/records/${record.id}`)
    }
  } finally {
    submitting.value = false
  }
}

/** 提交答案题的答案文件（language=answer，不编译不运行；每个测试点命中任一文件即通过） */
async function submitAnswer() {
  if (!problem.value) return
  const files = answerFiles.value
    .filter((f) => f.content.trim() !== '')
    .map((f) => ({ name: f.name.trim() || undefined, content: f.content }))
  if (files.length === 0) {
    ElMessage.warning('请至少填写一个答案文件')
    return
  }
  submitting.value = true
  try {
    const record = await submitCode({
      problemId: problem.value.id,
      contestId: contestId.value,
      language: 'answer',
      files,
    })
    ElMessage.success('提交成功，正在判题…')
    router.push(`/records/${record.id}`)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    submitting.value = false
  }
}

/** 比赛模式提交：上传 zip 包（文件夹/zip） */
async function submitContestModeFile(file: File) {
  if (!problem.value) return
  submitting.value = true
  try {
    const record = await submitContestMode({
      file,
      problemId: problem.value.id,
      contestId: contestId.value,
      std: cppStd.value,
      optimize: cppOptimize.value,
    })
    if (record.aiCanceled) ElMessage.warning('命中 AI 违规规则，本次提交已取消评测')
    else ElMessage.success('提交成功，正在判题…')
    router.push(`/records/${record.id}`)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    submitting.value = false
  }
}

function handleSubmit() {
  if (isObjective.value) submitObjective()
  else if (isAnswer.value) submitAnswer()
  else if (isContestMode.value) return // 比赛模式由上传组件内按钮触发
  else submitCodeAnswer()
}

onMounted(load)
onMounted(() => {
  void idePref.ensureLoaded()
})
</script>

<template>
  <div class="submit-page" v-loading="loading">
    <div v-if="problem" class="submit-layout">
      <!-- 左侧：题面 -->
      <div class="problem-pane">
        <div class="problem-pane-header">
          <el-button class="submit-back-btn" text :icon="ArrowLeft" @click="goBack">
            返回
          </el-button>
          <h2 class="problem-title">{{ problem.title }}</h2>
        </div>
        <div class="problem-meta">
          <el-tag size="small" type="warning" effect="plain">难度 {{ problem.difficulty }}</el-tag>
          <el-tag v-if="problem.type === 'spj'" size="small" type="danger" effect="plain">Special Judge</el-tag>
          <el-tag v-if="problem.type === 'interactive'" size="small" type="warning" effect="plain">交互题</el-tag>
          <el-tag v-if="problem.type === 'objective'" size="small" type="success" effect="plain">客观题</el-tag>
          <el-tag v-if="isAnswer" size="small" type="primary" effect="plain">提交答案</el-tag>
          <el-tag v-for="t in problem.tags" :key="t" size="small" type="info" effect="plain">{{ t }}</el-tag>
          <span v-if="!isObjective && !isAnswer" class="meta-text">{{ formatTimeMs(problem.timeMs) }}</span>
          <span v-if="!isObjective && !isAnswer" class="meta-text">{{ formatMemoryKb(problem.memoryKb) }}</span>
          <el-tag v-if="contestId !== undefined" size="small" :type="contestKind === 'homework' ? 'warning' : 'danger'" effect="dark">{{ contestKind === 'homework' ? '作业' : '比赛' }}：{{ contestTitle || `#${contestId}` }}</el-tag>
        </div>
        <el-divider />
        <div class="problem-content">
          <MarkdownView :content="readableContent" :anti-ai-hint="problem.antiAiHint" />
        </div>
      </div>

      <!-- 右侧：代码编辑器 / 客观题作答表单 + 提交 -->
      <div class="editor-pane">
        <!-- 客观题 -->
        <template v-if="isObjective">
          <div class="editor-toolbar">
            <el-tag type="info" effect="plain">客观题作答</el-tag>
            <div class="toolbar-spacer" />
            <el-button type="primary" :loading="submitting" @click="handleSubmit">提交答案</el-button>
          </div>
          <div class="objective-scroll">
            <ObjectiveForm v-model="objective.answers.value" :content="problem.content" />
          </div>
        </template>

        <!-- 提交答案题：可添加多个答案文件（每个测试点命中任一文件即通过） -->
        <template v-else-if="isAnswer">
          <div class="editor-toolbar">
            <el-tag type="primary" effect="plain">提交答案</el-tag>
            <span class="answer-hint">可提交多个答案文件：每个测试点命中任一文件即通过</span>
            <div class="toolbar-spacer" />
            <el-button type="primary" :loading="submitting" @click="handleSubmit">提交答案</el-button>
          </div>
          <div class="answer-files">
            <div v-for="(f, i) in answerFiles" :key="i" class="answer-file">
              <div class="answer-file-head">
                <el-input
                  v-model="f.name"
                  placeholder="文件名（可选，如 answer1.txt）"
                  maxlength="128"
                  class="answer-file-name"
                />
                <el-button
                  text
                  type="danger"
                  :disabled="answerFiles.length <= 1"
                  @click="removeAnswerFile(i)"
                >删除</el-button>
              </div>
              <el-input
                v-model="f.content"
                type="textarea"
                :rows="8"
                :placeholder="`答案文件 ${i + 1} 的内容…`"
                class="answer-file-content"
                spellcheck="false"
                resize="none"
              />
            </div>
            <el-button class="answer-add" @click="addAnswerFile">+ 添加答案文件</el-button>
          </div>
        </template>

        <el-alert v-else-if="problem.hasData === false" type="warning" show-icon :closable="false"
          title="测试数据不完整，暂时无法提交" description="可返回题面使用 IDE 编写代码或自测。" />

        <!-- 比赛模式（备赛状态）：文件夹/zip 上传 -->
        <template v-else-if="isContestMode">
          <ContestModeUpload
            :problem="problem"
            :contest-id="contestId"
            :submitting="submitting"
            @submit="submitContestModeFile"
          />
        </template>

        <!-- 编程题 -->
        <template v-else>
          <div class="editor-toolbar">
            <el-select v-model="language" class="lang-select">
              <el-option
                v-for="opt in languageOptions"
                :key="opt.value"
                :label="opt.label"
                :value="opt.value"
              />
            </el-select>
            <template v-if="isCpp">
              <el-select v-model="cppStd" class="std-select" title="C++ 编译标准">
                <el-option v-for="s in cppStdOptions" :key="s" :label="s" :value="s" />
              </el-select>
              <el-checkbox v-model="cppOptimize" class="o2-checkbox">开启 -O2</el-checkbox>
            </template>
            <div class="toolbar-spacer" />
            <el-button type="primary" :loading="submitting" :disabled="codeOver" @click="handleSubmit">提交</el-button>
          </div>
          <!-- 代码编辑器（CodeMirror 6）：语言跟随下拉实时切换，高度撑满右侧面板 -->
          <CodeEditor
            v-model="code"
            :language="language"
            placeholder="在此粘贴你的代码…"
            aria-label="代码编辑器"
            class="code-editor"
            :font-size="idePref.fontSize"
            :font-family="idePref.fontFamilyCss"
            :theme-override="idePref.theme"
          />
          <div class="code-count" :class="{ 'is-over': codeOver }">
            已输入 {{ code.length }} / {{ recordCodeMax }} 字<span v-if="codeOver">（已超出，请删减后再提交）</span>
          </div>
        </template>
      </div>
    </div>
  </div>
</template>

<style scoped>
.submit-page {
  height: 100%;
}

.submit-layout {
  display: flex;
  height: 100%;
  gap: 0;
  overflow: hidden;
}

/* 左侧题面 */
.problem-pane {
  flex: 0 0 45%;
  display: flex;
  flex-direction: column;
  border-right: 1px solid var(--oj-border);
  padding: 0 16px;
  overflow: hidden;
}

.problem-pane-header {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-top: 12px;
}

.submit-back-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 8px;
  color: var(--el-text-color-primary);
  font-size: 14px;
  border-radius: 4px;
  transition: background-color 0.15s, color 0.15s;
  text-decoration: none;
}
.submit-back-btn:hover {
  background-color: var(--el-fill-color-light);
  color: var(--el-color-primary);
  text-decoration: none;
}

.problem-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
}

.problem-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 8px;
}

.meta-text {
  color: var(--oj-text-secondary);
  font-size: 13px;
}

.problem-content {
  flex: 1;
  overflow-y: auto;
  padding-right: 8px;
}

/* 右侧编辑器/作答 */
.editor-pane {
  flex: 1;
  display: flex;
  flex-direction: column;
  padding: 12px 16px;
  min-width: 0;
}

.editor-toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
  /* 窄屏下拉框/复选框/提交按钮换行，避免提交按钮被裁切（阶段167） */
  flex-wrap: wrap;
}

.toolbar-spacer {
  flex: 1;
}

.lang-select {
  width: 160px;
}

.std-select {
  width: 120px;
}

.o2-checkbox {
  flex-shrink: 0;
}

.code-editor {
  flex: 1;
  min-height: 0;
}

.code-count {
  flex-shrink: 0;
  padding: 4px 8px;
  font-size: 12px;
  text-align: right;
  color: var(--oj-text-muted);
}

.code-count.is-over {
  color: #f56c6c;
  font-weight: 600;
}

/* 提交答案题仍为普通文本域，保留等宽字体与撑满高度 */
.code-editor :deep(textarea) {
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  font-size: 13px;
  line-height: 1.6;
  height: 100%;
}

.objective-scroll {
  flex: 1;
  overflow-y: auto;
  padding-right: 8px;
}

/* 提交答案题：多答案文件列表 */
.answer-hint {
  font-size: 12px;
  color: var(--oj-text-secondary);
}

.answer-files {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding-right: 8px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.answer-file {
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  padding: 10px;
  background-color: var(--oj-card-bg);
}

.answer-file-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}

.answer-file-name {
  flex: 1;
}

.answer-file-content :deep(textarea) {
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  font-size: 13px;
  line-height: 1.6;
}

.answer-add {
  align-self: flex-start;
}
</style>
