<script setup lang="ts">
import { computed, defineAsyncComponent, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { DISCUSSION_CATEGORIES, createDiscussion } from '@/api/discussion'
import type { DiscussionCategory } from '@/types/api'
import DiscussionBindingSelect from '@/components/DiscussionBindingSelect.vue'
import { limitOf } from '@/composables/useContentLimits'
import { useDialogDraft } from '@/composables/useDialogDraft'

// 编辑器体积较大，懒加载（不进主包）
const MarkdownEditor = defineAsyncComponent(() => import('@/components/MarkdownEditor.vue'))

const emit = defineEmits<{
  (e: 'created', id: number): void
}>()

/** 发帖上下文：题目页 / 比赛页 / 讨论列表页可带入 */
interface DiscussionDraftContext {
  problemId?: number | null
  contestId?: number | null
  category?: DiscussionCategory
}

const categoryOptions = DISCUSSION_CATEGORIES

const dialogVisible = ref(false)
const submitting = ref(false)
const formRef = ref()
const form = reactive<{
  title: string
  category: DiscussionCategory
  content: string
  problemId: number | null
  contestId: number | null
}>({
  title: '',
  category: 'help',
  content: '',
  problemId: null,
  contestId: null,
})

const rules = {
  title: [{ required: true, message: '请输入标题', trigger: 'blur' }],
}

const titleMax = computed(() => limitOf('limit.discussion.title'))
const contentMax = computed(() => limitOf('limit.discussion.content'))
/** 超出字数上限时禁用发布 */
const overLimit = computed(
  () => form.title.length > titleMax.value || form.content.length > contentMax.value,
)

// 草稿：区分绑定的题目/比赛上下文
const draftKey = computed(() => {
  const parts = ['discussion-create']
  if (form.problemId) parts.push(`p${form.problemId}`)
  if (form.contestId) parts.push(`c${form.contestId}`)
  return parts.join('-')
})

const { clearDraft } = useDialogDraft({
  visible: dialogVisible,
  form,
  key: draftKey,
  debounceMs: 600,
})

/**
 * 打开发帖弹窗。
 * 上下文带入规则与原讨论列表一致：比赛页 → 比赛 + 默认「复盘」；题目页 → 题目 + 默认「求助」。
 * 显式传入的 category 优先级最高。
 */
function openCreate(ctx: DiscussionDraftContext = {}) {
  form.title = ''
  form.content = ''
  form.problemId = ctx.problemId ?? null
  form.contestId = ctx.contestId ?? null
  if (ctx.contestId) {
    form.category = 'review'
  } else if (ctx.problemId) {
    form.category = 'help'
  } else {
    form.category = 'help'
  }
  if (ctx.category) {
    form.category = ctx.category
  }
  dialogVisible.value = true
}

function handleCancel() {
  clearDraft()
  dialogVisible.value = false
}

async function submitCreate() {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  if (!form.content.trim()) {
    ElMessage.warning('请输入正文内容')
    return
  }
  if (overLimit.value) {
    ElMessage.warning('内容超出字数上限，请删减后再发布')
    return
  }
  if (form.category === 'review' && !form.contestId) {
    ElMessage.warning('复盘帖必须关联一场比赛')
    return
  }
  submitting.value = true
  try {
    const created = await createDiscussion({
      title: form.title.trim(),
      content: form.content,
      category: form.category,
      problemId: form.problemId ?? undefined,
      contestId: form.contestId ?? undefined,
    })
    ElMessage.success('发布成功')
    clearDraft()
    dialogVisible.value = false
    emit('created', created.id)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    submitting.value = false
  }
}

defineExpose({ openCreate })
</script>

<template>
  <!-- 发布讨论弹窗 -->
  <el-dialog
    v-model="dialogVisible"
    title="发布讨论"
    width="960px"
    top="6vh"
    destroy-on-close
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-width="72px">
      <el-form-item label="标题" prop="title">
        <el-input
          v-model="form.title"
          placeholder="一句话说清问题或主题"
          :maxlength="titleMax"
          show-word-limit
        />
      </el-form-item>
      <el-form-item label="分类">
        <el-radio-group v-model="form.category">
          <el-radio-button
            v-for="c in categoryOptions"
            :key="c.value"
            :value="c.value"
          >
            {{ c.label }}
          </el-radio-button>
        </el-radio-group>
      </el-form-item>
      <DiscussionBindingSelect
        v-model:problem-id="form.problemId"
        v-model:contest-id="form.contestId"
        :category="form.category"
      />
      <el-form-item label="正文">
        <MarkdownEditor v-model="form.content" placeholder="支持 Markdown 与 $LaTeX$ 公式" :rows="12" :maxlength="contentMax" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="handleCancel">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="overLimit" @click="submitCreate">发布</el-button>
    </template>
  </el-dialog>
</template>
