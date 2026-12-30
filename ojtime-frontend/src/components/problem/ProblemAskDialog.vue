<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listStaff, sendMessage } from '@/api/message'
import type { ProblemVO, UserSearchVO } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { useDialogDraft } from '@/composables/useDialogDraft'

const props = defineProps<{
  problem: ProblemVO | null
}>()

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const askVisible = ref(false)
const askTeacherId = ref<number | null>(null)
const askLoading = ref(false)
const askForm = reactive({
  content: '',
})
const sending = ref(false)
const staff = ref<UserSearchVO[]>([])

function staffLabel(u: UserSearchVO): string {
  return u.realname ? `${u.realname}（${u.username}）` : u.username
}

/** 题目引用前缀（与私信页预填一致）：「关于题目 <pid>：」 */
function buildProblemPrefix(): string {
  if (!props.problem) return ''
  const label = props.problem.pid || `#${props.problem.id}`
  return label ? `关于题目 ${label}：` : ''
}

// 草稿：按题目 id 区分
const askDraftKey = computed(() => `problem-ask-${props.problem?.id ?? 'new'}`)
const { clearDraft: clearAskDraft } = useDialogDraft({
  visible: askVisible,
  form: askForm,
  key: askDraftKey,
  debounceMs: 500,
})

async function open() {
  if (!userStore.isLoggedIn) {
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  askVisible.value = true
  askTeacherId.value = null
  askForm.content = buildProblemPrefix()
  staff.value = []
  askLoading.value = true
  try {
    staff.value = await listStaff()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    askLoading.value = false
  }
}

function handleCancel() {
  clearAskDraft()
  askVisible.value = false
}

/** 原地发送私信（携带题目引用），不跳转 */
async function confirmAsk() {
  if (!props.problem) return
  const tid = askTeacherId.value
  if (!tid) {
    ElMessage.warning('请选择要提问的老师')
    return
  }
  const content = askForm.content.trim()
  if (!content) {
    ElMessage.warning('请输入提问内容')
    return
  }
  sending.value = true
  try {
    await sendMessage({
      toUserId: tid,
      content,
      problemId: props.problem.id,
    })
    ElMessage.success('提问已发送')
    clearAskDraft()
    askVisible.value = false
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    sending.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <!-- 向老师提问 -->
  <el-dialog v-model="askVisible" title="向老师提问" width="520px">
    <div class="ask-tip">
      仅可向本教学班的老师提问。未加入教学班时，仅可向本校区负责人提问。<br />私信将自动引用
      <b>{{ problem?.pid }} {{ problem?.title }}</b>
      。
    </div>
    <el-select
      v-model="askTeacherId"
      class="ask-select"
      filterable
      :loading="askLoading"
      :disabled="askLoading || !staff.length"
      :placeholder="askLoading ? '正在加载…' : staff.length ? '选择提问对象' : '暂无可提问的老师，请联系教务'"
    >
      <el-option
        v-for="u in staff"
        :key="u.id"
        :label="staffLabel(u)"
        :value="u.id"
      />
    </el-select>
    <el-input
      v-model="askForm.content"
      class="ask-input"
      type="textarea"
      :rows="5"
      maxlength="2000"
      show-word-limit
      placeholder="描述你的问题…"
    />
    <template #footer>
      <el-button @click="handleCancel">取消</el-button>
      <el-button type="primary" :loading="sending" :disabled="!askTeacherId || askLoading" @click="confirmAsk">发送提问</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
/* ===== 弹窗内 ===== */
.ask-tip {
  margin-bottom: 14px;
  color: var(--oj-text-secondary);
  font-size: 13px;
  line-height: 1.7;
}

.ask-tip b {
  color: var(--oj-text);
}

.ask-select {
  width: 100%;
  margin-bottom: 12px;
}

.ask-input {
  width: 100%;
}
</style>
