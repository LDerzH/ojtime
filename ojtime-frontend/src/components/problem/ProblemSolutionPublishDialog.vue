<script setup lang="ts">
import { confirmSolutionFormat } from '@/utils/solutionFormat'
import { computed, defineAsyncComponent, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { createSolution } from '@/api/solution'
import type { ProblemVO } from '@/types/api'
import { limitOf } from '@/composables/useContentLimits'
import { useDialogDraft } from '@/composables/useDialogDraft'


const SolutionBodyEditor = defineAsyncComponent(() => import('@/components/SolutionBodyEditor.vue'))

const props = defineProps<{
  problem: ProblemVO | null
}>()

const emit = defineEmits<{
  (e: 'published', id: number): void
}>()

const solDialogVisible = ref(false)
const solSubmitting = ref(false)
const solFormRef = ref()
const solForm = reactive({ title: '', content: '' })
const solRules = { title: [{ required: true, message: '请输入标题', trigger: 'blur' }] }

const solTitleMax = computed(() => limitOf('limit.solution.title'))
const solContentMax = computed(() => limitOf('limit.solution.content'))
const solOver = computed(
  () => solForm.title.length > solTitleMax.value || solForm.content.length > solContentMax.value,
)

// 草稿：按题目 id 区分
const solDraftKey = computed(() => `solution-publish-${props.problem?.id ?? 'new'}`)
const { clearDraft: clearSolDraft } = useDialogDraft({
  visible: solDialogVisible,
  form: solForm,
  key: solDraftKey,
  debounceMs: 600,
})

function open() {
  solForm.title = ''
  solForm.content = ''
  solDialogVisible.value = true
}

function handleCancel() {
  clearSolDraft()
  solDialogVisible.value = false
}

async function submitSolution() {
  if (!props.problem || !solFormRef.value) return
  try {
    await solFormRef.value.validate()
  } catch {
    return
  }
  if (!solForm.content.trim()) {
    ElMessage.warning('请输入题解正文')
    return
  }
  if (solOver.value) {
    ElMessage.warning('内容超出字数上限，请删减后再发布')
    return
  }
  if (!await confirmSolutionFormat(solForm.content)) return
  solSubmitting.value = true
  try {
    const created = await createSolution({
      problemId: props.problem.id,
      title: solForm.title.trim(),
      content: solForm.content,
    })
    if (created.status === 'approved') {
      ElMessage.success('题解已发布')
    } else {
      ElMessage.success('已提交，等待老师审核后显示')
    }
    clearSolDraft()
    solDialogVisible.value = false
    emit('published', created.id)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    solSubmitting.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <!-- 就地发布题解 -->
  <el-dialog
    v-model="solDialogVisible"
    title="发布题解"
    width="960px"
    top="6vh"
    destroy-on-close
  >
    <el-form ref="solFormRef" :model="solForm" :rules="solRules" label-width="72px">
      <el-form-item label="题目">
        <span class="sol-problem">{{ problem?.pid }} {{ problem?.title }}</span>
      </el-form-item>
      <el-form-item label="标题" prop="title">
        <el-input
          v-model="solForm.title"
          placeholder="一句话概括本题解法"
          :maxlength="solTitleMax"
          show-word-limit
        />
      </el-form-item>
      <el-form-item label="正文">
        <SolutionBodyEditor v-model="solForm.content" :maxlength="solContentMax" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="handleCancel">取消</el-button>
      <el-button type="primary" :loading="solSubmitting" :disabled="solOver" @click="submitSolution">发布</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
/* ===== 弹窗内 ===== */
.sol-problem {
  color: var(--oj-text-secondary);
  font-size: 14px;
}
</style>
