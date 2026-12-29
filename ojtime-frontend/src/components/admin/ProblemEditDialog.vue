<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { QuestionFilled } from '@element-plus/icons-vue'
import { useDialogDraft } from '@/composables/useDialogDraft'
import {
  createProblem,
  getProblemByPid,
  setProblemTags,
  updateProblem,
} from '@/api/problem'
import type { ProblemListItemVO, ProblemTag, ProblemVO } from '@/types/api'
import ObjectiveAnswersEditor from '@/components/admin/ObjectiveAnswersEditor.vue'
import ProblemDataPanel from '@/components/admin/ProblemDataPanel.vue'
import ProblemAttachments from '@/components/problem/ProblemAttachments.vue'
import { useUserStore } from '@/stores/user'
import { limitOf } from '@/composables/useContentLimits'
import { answerYamlToJson, answersJsonToYaml } from '@/utils/objective'
import { DIFFICULTY_LEVELS } from '@/utils/format'
import { canEditProblemData, canWriteProblem } from '@/utils/perm'

const userStore = useUserStore()
const delegatedEditor = computed(() => userStore.can('problem.contribute.campus')
  && !userStore.can(['problem.edit.any', 'problem.edit.campus', 'identity.teacher']))

const MarkdownEditor = defineAsyncComponent(() => import('@/components/MarkdownEditor.vue'))

const props = defineProps<{
  /** 可选标签（全量），内部按分类分组展示 */
  tagOptions: ProblemTag[]
}>()

const emit = defineEmits<{
  (e: 'saved'): void
}>()

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

/** 当前激活的页签：basic=基本信息，data=测试数据 */
const activeTab = ref('basic')
/** 被编辑题目的 owner id、校区 id 与总分（供「测试数据」tab 判定权限/默认分配） */
const editingOwnerId = ref<number | null>(null)
const editingCampusId = ref<number | null>(null)
const editingTotalScore = ref<number | null>(null)

/** 测试数据内嵌面板 */
const dataPanelRef = ref<InstanceType<typeof ProblemDataPanel> | null>(null)

/** 本题是否可写（复刻后端 assertCanWrite：任意 / 本校区 / 自己的） */
const canWriteProblemRow = computed(() =>
  canWriteProblem(
    userStore.permissions,
    editingOwnerId.value,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    editingCampusId.value,
  ),
)

/** 「测试数据」tab 是否可用：仅编辑已有题目，且可编辑该题测试数据 */
const canEnterDataTab = computed(
  () =>
    editingId.value != null &&
    canEditProblemData(
      userStore.permissions,
      editingOwnerId.value,
      userStore.userInfo?.id,
      userStore.userInfo?.campusId,
      editingCampusId.value,
    ),
)

/** 「附件」tab 是否可用：仅编辑已有题目，且可写本题 */
const canEditAttachments = computed(
  () => editingId.value != null && canWriteProblemRow.value,
)

/** 切到「测试数据」tab 时懒加载数据；切走不影响基本信息表单 */
async function onTabChange(name: string | number) {
  if (name !== 'data' || !canEnterDataTab.value || editingId.value == null) return
  await nextTick()
  dataPanelRef.value?.open({
    id: editingId.value,
    ownerId: editingOwnerId.value,
    campusId: editingCampusId.value,
    totalScore: editingTotalScore.value,
  })
}

const DEFAULT_MEMORY_MB = 256
const DEFAULT_TOTAL_SCORE = 100
const DEFAULT_NORMAL_PROBLEM_TEMPLATE = `## 题目描述



## 输入格式



## 输出格式



## 样例

\`\`\`input1

\`\`\`

\`\`\`output1

\`\`\`

## 提示与说明
`

const form = reactive({
  pid: '',
  title: '',
  difficulty: 1,
  timeMs: 1000,
  memoryMb: DEFAULT_MEMORY_MB,
  totalScore: DEFAULT_TOTAL_SCORE,
  type: 'normal',
  isPublic: true,
  content: '',
  tagIds: [] as number[],
  /** 客观题标准答案（YAML 编辑文本） */
  objectiveAnswersYaml: '',
  /** 防AI蜜罐变量名（空 = 使用全局默认） */
  antiAiVar: '',
})

/** 标签维度展示顺序（与后端 TagCategories / 题库页一致）；「整体替换」后为规范标签库四维度 */
const TAG_CATEGORY_ORDER: { value: string; label: string }[] = [
  { value: 'knowledge', label: '知识点' },
  { value: 'source', label: '来源 / 赛事' },
  { value: 'type', label: '题型' },
  { value: 'year', label: '年份' },
]

/** 可挂载选项：仅叶子标签（标签库规则：题目只挂叶子） */
const leafOptions = computed(() => props.tagOptions.filter((t) => t.isLeaf !== false))

/** 标签按维度分组（optgroup 渲染），空维度不输出 */
const groupedTags = computed(() =>
  TAG_CATEGORY_ORDER.map((c) => ({
    ...c,
    tags: leafOptions.value.filter((t) => t.dimension === c.value),
  })).filter((g) => g.tags.length > 0),
)

const rules: FormRules = {
  pid: [{ required: true, message: '请填写题目编号', trigger: 'blur' }],
  title: [{ required: true, message: '请填写标题', trigger: 'blur' }],
  timeMs: [{ required: true, message: '请填写时限', trigger: 'blur' }],
  memoryMb: [{ required: true, message: '请填写内存限制', trigger: 'blur' }],
  totalScore: [{ required: true, message: '请填写总分', trigger: 'blur' }],
}

// 字数限制（阶段143）
const problemTitleMax = computed(() => limitOf('limit.problem.title'))
const problemContentMax = computed(() => limitOf('limit.problem.content'))

/** 标签名 → 标签 id（编辑回填用） */
function tagIdsFromNames(names: string[]): number[] {
  const map = new Map(props.tagOptions.map((t) => [t.name, t.id]))
  return names.map((n) => map.get(n)).filter((x): x is number => x !== undefined)
}

function resetForm() {
  form.pid = ''
  form.title = ''
  form.difficulty = 1
  form.timeMs = 1000
  form.memoryMb = DEFAULT_MEMORY_MB
  form.totalScore = DEFAULT_TOTAL_SCORE
  form.type = 'normal'
  form.isPublic = true
  form.content = ''
  form.tagIds = []
  form.objectiveAnswersYaml = ''
  form.antiAiVar = ''
  formRef.value?.clearValidate()
}

// 草稿 key：区分创建模式 / 编辑模式（编辑模式带上题目 id）
const draftKey = computed(() =>
  dialogMode.value === 'create' ? 'problem-create' : `problem-edit-${editingId.value ?? 'new'}`,
)

const { clearDraft } = useDialogDraft({
  visible: dialogVisible,
  form,
  key: draftKey,
  debounceMs: 600,
})

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  editingOwnerId.value = null
  editingCampusId.value = null
  editingTotalScore.value = null
  activeTab.value = 'basic'
  resetForm()
  form.content = DEFAULT_NORMAL_PROBLEM_TEMPLATE
  dialogVisible.value = true
}

function openEdit(row: ProblemListItemVO) {
  dialogMode.value = 'edit'
  editingId.value = row.id
  editingOwnerId.value = row.ownerId ?? null
  editingCampusId.value = row.campusId ?? null
  editingTotalScore.value = row.totalScore && row.totalScore > 0 ? row.totalScore : null
  activeTab.value = 'basic'
  resetForm()
  form.pid = row.pid
  form.title = row.title
  form.difficulty = row.difficulty
  form.timeMs = row.timeMs
  form.memoryMb = Math.max(1, Math.round(row.memoryKb / 1024))
  form.totalScore = row.totalScore && row.totalScore > 0 ? row.totalScore : DEFAULT_TOTAL_SCORE
  form.type =
    row.type === 'spj'
      ? 'spj'
      : row.type === 'interactive'
        ? 'interactive'
        : row.type === 'grader'
          ? 'grader'
          : row.type === 'objective'
            ? 'objective'
            : row.type === 'answer'
              ? 'answer'
            : 'normal'
  form.tagIds = tagIdsFromNames(row.tags ?? [])
  // isPublic / content 需详情接口补齐
  getProblemByPidForEdit(row.pid)
  dialogVisible.value = true
}

/** 编辑时拉取详情，补齐 isPublic / content */
async function getProblemByPidForEdit(pid: string) {
  try {
    const detail = await getProblemByPid(pid)
    fillFromDetail(detail)
  } catch {
    // 拉不到详情不阻塞编辑（仍可用列表字段）
  }
}

function fillFromDetail(detail: ProblemVO) {
  if (editingId.value !== detail.id) return
  form.isPublic = detail.isPublic
  form.totalScore = detail.totalScore && detail.totalScore > 0 ? detail.totalScore : DEFAULT_TOTAL_SCORE
  form.content = detail.content ?? ''
  form.antiAiVar = detail.antiAiVar ?? ''
  // 客观题：把存储的 JSON 答案转成 YAML 编辑文本
  form.objectiveAnswersYaml = answersJsonToYaml(detail.objectiveAnswers)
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
  // 字数限制（阶段143）
  if (form.title.length > problemTitleMax.value || form.content.length > problemContentMax.value) {
    ElMessage.warning('内容超出字数上限，请删减后再保存')
    return
  }

  // 客观题：校验并转换答案 YAML → JSON
  let objectiveAnswers: string | undefined
  if (form.type === 'objective') {
    if (!form.objectiveAnswersYaml.trim()) {
      ElMessage.error('客观题必须填写标准答案（判题配置）')
      return
    }
    try {
      objectiveAnswers = answerYamlToJson(form.objectiveAnswersYaml)
    } catch (e) {
      ElMessage.error('判题配置有误：' + (e as Error).message)
      return
    }
  }

  saving.value = true
  try {
    const payload = {
      pid: form.pid,
      title: form.title,
      difficulty: form.difficulty,
      timeMs: form.timeMs,
      memoryKb: Math.round(form.memoryMb * 1024),
      totalScore: Math.max(1, Math.round(form.totalScore)),
      type: form.type,
      content: form.content,
      isPublic: delegatedEditor.value ? undefined : form.isPublic,
      antiAiVar: form.antiAiVar || undefined,
      ...(objectiveAnswers !== undefined ? { objectiveAnswers } : {}),
    }
    if (dialogMode.value === 'create') {
      const created = await createProblem(payload)
      editingId.value = created.id
      await applyTags(created.id)
      ElMessage.success('创建成功')
    } else if (editingId.value != null) {
      await updateProblem(editingId.value, payload)
      await applyTags(editingId.value)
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

/** 保存后同步标签（全量覆盖） */
async function applyTags(problemId: number) {
  if (!userStore.can('problem.tag')) return
  try {
    await setProblemTags(problemId, form.tagIds)
  } catch {
    // 标签设置失败不阻塞主流程
  }
}

defineExpose({ openCreate, openEdit })
</script>

<template>
  <!-- 新建 / 编辑 dialog -->
  <el-dialog
    v-model="dialogVisible"
    :title="dialogMode === 'create' ? '新建题目' : '编辑题目'"
    width="1200px"
    destroy-on-close
  >
    <el-tabs v-model="activeTab" class="edit-tabs" @tab-change="onTabChange">
      <el-tab-pane label="基本信息" name="basic">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
      <el-row :gutter="12">
        <el-col :span="8">
          <el-form-item label="编号" prop="pid">
            <el-input v-model="form.pid" placeholder="如 1001" />
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="难度">
            <el-select
              v-model="form.difficulty"
              placeholder="选择难度（1–10）"
              clearable
              style="width: 100%"
            >
              <el-option
                v-for="d in DIFFICULTY_LEVELS"
                :key="d.value"
                :label="d.label"
                :value="d.value"
              />
            </el-select>
          </el-form-item>
        </el-col>
      </el-row>
      <el-form-item label="标题" prop="title">
        <el-input v-model="form.title" placeholder="题目标题" :maxlength="problemTitleMax" show-word-limit />
      </el-form-item>
      <el-row :gutter="12">
        <el-col :span="8">
          <el-form-item label="时限(ms)" prop="timeMs">
            <el-input-number v-model="form.timeMs" :min="1" :step="100" controls-position="right" />
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="内存(MB)" prop="memoryMb">
            <el-input-number v-model="form.memoryMb" :min="1" :step="64" controls-position="right" />
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="总分" prop="totalScore">
            <el-input-number v-model="form.totalScore" :min="1" :step="10" controls-position="right" />
            <span class="hint">按测试点平均分配（余数给后点）</span>
          </el-form-item>
        </el-col>
      </el-row>
      <el-row :gutter="12">
        <el-col :span="8">
          <el-form-item label="类型">
            <el-select v-model="form.type" class="w-full">
              <el-option label="普通 (normal)" value="normal" />
              <el-option label="Special Judge (spj)" value="spj" />
              <el-option label="交互题 (interactive)" value="interactive" />
              <el-option label="函数式交互题 (grader)" value="grader" />
              <el-option label="客观题 (objective)" value="objective" />
              <el-option label="提交答案 (answer)" value="answer" />
            </el-select>
          </el-form-item>
        </el-col>
      </el-row>
      <el-form-item v-if="!delegatedEditor" label="公开">
        <el-switch v-model="form.isPublic" />
        <span class="hint">关闭后仅教师/管理员可见</span>
      </el-form-item>
      <el-form-item label="防AI变量">
        <el-input v-model="form.antiAiVar" placeholder="留空则使用全局默认（answer_buffer）" clearable style="max-width: 360px" />
        <span class="hint">在题面中埋入该变量名，AI 生成的代码若包含此变量则判定为作弊</span>
      </el-form-item>
      <el-form-item v-if="userStore.can('problem.tag')" label="标签">
        <el-select
          v-model="form.tagIds"
          multiple
          clearable
          filterable
          collapse-tags
          collapse-tags-tooltip
          placeholder="搜索或选择标签（按知识点/来源/题型/年份分组）"
          class="w-full"
        >
          <el-option-group v-for="g in groupedTags" :key="g.value" :label="g.label">
            <el-option v-for="t in g.tags" :key="t.id" :label="t.name" :value="t.id" />
          </el-option-group>
        </el-select>
        <div class="tag-hint">共 {{ leafOptions.length }} 个叶子标签（按维度分组），输入名称可直接筛选；题目只挂叶子</div>
      </el-form-item>
      <el-form-item label="题面">
        <MarkdownEditor
          v-model="form.content"
          placeholder="题面 markdown（支持 # 标题、代码块、公式等）"
          :rows="12"
          :maxlength="problemContentMax"
        />
      </el-form-item>

      <!-- 判题配置（客观题：标准答案 YAML） -->
      <el-form-item v-if="form.type === 'objective'" label="判题配置">
        <ObjectiveAnswersEditor v-model="form.objectiveAnswersYaml" :content="form.content" />
      </el-form-item>
    </el-form>
      </el-tab-pane>

      <el-tab-pane name="data" :disabled="!canEnterDataTab">
        <template #label>
          <span class="tab-label">
            测试数据
            <el-tooltip
              v-if="editingId == null"
              content="保存题目后可管理测试数据"
              placement="top"
            >
              <el-icon class="tab-help"><QuestionFilled /></el-icon>
            </el-tooltip>
          </span>
        </template>
        <ProblemDataPanel v-if="canEnterDataTab" ref="dataPanelRef" />
        <el-empty
          v-else-if="editingId != null"
          description="无测试数据管理权限"
          :image-size="80"
        />
      </el-tab-pane>

      <el-tab-pane name="attach" :disabled="!canEditAttachments">
        <template #label>
          <span class="tab-label">
            附件
            <el-tooltip
              v-if="editingId == null"
              content="保存题目后可管理附件"
              placement="top"
            >
              <el-icon class="tab-help"><QuestionFilled /></el-icon>
            </el-tooltip>
          </span>
        </template>
        <ProblemAttachments v-if="canEditAttachments" :problem-id="editingId" manage />
        <el-empty
          v-else-if="editingId != null"
          description="无附件管理权限"
          :image-size="80"
        />
      </el-tab-pane>
    </el-tabs>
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

.hint {
  color: #909399;
  font-size: 13px;
  margin-left: 8px;
}

.tag-hint {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
  line-height: 1.4;
}

/* 「测试数据」tab 标题及其新建态提示图标 */
.tab-label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.tab-help {
  color: var(--el-text-color-placeholder);
  cursor: help;
}
</style>
