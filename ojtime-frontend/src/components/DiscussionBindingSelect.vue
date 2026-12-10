<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { listProblems } from '@/api/problem'
import { listContests } from '@/api/contest'
import type { DiscussionCategory } from '@/types/api'

/**
 * 讨论分类绑定选择器（阶段19）。
 *
 * 按分类联动：
 * - review（复盘）：显示「关联比赛」（必填，可搜索）
 * - help（求助）：显示「关联题目」（可选，可按 编号/标题 搜索）
 * - 其余分类（notice/bug/algo/share/chat）：不显示任何绑定
 *
 * 用 v-model:problemId / v-model:contestId 与父表单双向绑定。
 * 切换分类时会自动清空不再适用的绑定。
 */
const props = defineProps<{
  category: DiscussionCategory
  problemId: number | null
  contestId: number | null
  /** 当前已选题目/比赛的显示标签（详情编辑时回填） */
  problemLabel?: string
  contestLabel?: string
}>()

const emit = defineEmits<{
  (e: 'update:problemId', v: number | null): void
  (e: 'update:contestId', v: number | null): void
}>()

const needProblem = computed(() => props.category === 'help')
const needContest = computed(() => props.category === 'review')

// ---- 题目选项（远程搜索） ----
interface ProblemOption {
  id: number
  label: string
}
const problemOptions = ref<ProblemOption[]>([])
const problemLoading = ref(false)

async function searchProblems(kw: string) {
  problemLoading.value = true
  try {
    const data = await listProblems({ keyword: kw.trim() || undefined, page: 1, size: 20 })
    problemOptions.value = data.items.map((p) => ({ id: p.id, label: `${p.pid} ${p.title}` }))
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    problemLoading.value = false
  }
}

// ---- 比赛选项（远程搜索） ----
interface ContestOption {
  id: number
  label: string
}
const contestOptions = ref<ContestOption[]>([])
const contestLoading = ref(false)

async function searchContests(kw: string) {
  contestLoading.value = true
  try {
    const data = await listContests({ keyword: kw.trim() || undefined, page: 1, size: 20 })
    contestOptions.value = data.items.map((c) => ({ id: c.id, label: c.title }))
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    contestLoading.value = false
  }
}

// 保证当前已选值在选项内（否则 el-select 显示原始 id）
function ensureProblemOption() {
  const id = props.problemId
  if (id == null) return
  if (!problemOptions.value.some((o) => o.id === id)) {
    problemOptions.value.unshift({ id, label: props.problemLabel || `题目 #${id}` })
  }
}
function ensureContestOption() {
  const id = props.contestId
  if (id == null) return
  if (!contestOptions.value.some((o) => o.id === id)) {
    contestOptions.value.unshift({ id, label: props.contestLabel || `比赛 #${id}` })
  }
}

const problemValue = computed<number | null>({
  get: () => props.problemId,
  set: (v) => emit('update:problemId', v),
})
const contestValue = computed<number | null>({
  get: () => props.contestId,
  set: (v) => emit('update:contestId', v),
})

// 分类变化：清掉不再适用的绑定，并在需要时预载选项
watch(
  () => props.category,
  (c) => {
    if (c !== 'help') emit('update:problemId', null)
    if (c !== 'review') emit('update:contestId', null)
    if (c === 'help' && problemOptions.value.length === 0) {
      searchProblems('')
    }
    if (c === 'review' && contestOptions.value.length === 0) {
      searchContests('')
    }
    ensureProblemOption()
    ensureContestOption()
  },
)

watch(() => [props.problemId, props.problemLabel], ensureProblemOption)
watch(() => [props.contestId, props.contestLabel], ensureContestOption)

onMounted(() => {
  if (needProblem.value) searchProblems('')
  if (needContest.value) searchContests('')
  ensureProblemOption()
  ensureContestOption()
})
</script>

<template>
  <el-form-item v-if="needProblem" label="关联题目">
    <div class="binding-field">
      <el-select
        v-model="problemValue"
        filterable
        remote
        clearable
        reserve-keyword
        :remote-method="searchProblems"
        :loading="problemLoading"
        placeholder="按 编号 / 标题 搜索题目"
        class="binding-select"
      >
        <el-option v-for="o in problemOptions" :key="o.id" :label="o.label" :value="o.id" />
      </el-select>
      <span class="binding-hint">可选：关联到具体题目</span>
    </div>
  </el-form-item>

  <el-form-item v-else-if="needContest" label="关联比赛" required>
    <div class="binding-field">
      <el-select
        v-model="contestValue"
        filterable
        remote
        clearable
        reserve-keyword
        :remote-method="searchContests"
        :loading="contestLoading"
        placeholder="按 标题 搜索比赛 / 作业"
        class="binding-select"
      >
        <el-option v-for="o in contestOptions" :key="o.id" :label="o.label" :value="o.id" />
      </el-select>
      <span class="binding-hint">复盘帖必须关联一场比赛 / 作业</span>
    </div>
  </el-form-item>
</template>

<style scoped>
.binding-field {
  width: 100%;
}

.binding-select {
  width: 100%;
}

.binding-hint {
  display: block;
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
}
</style>
