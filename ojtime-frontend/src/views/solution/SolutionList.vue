<script setup lang="ts">
import SolutionBodyEditor from '@/components/SolutionBodyEditor.vue'
import { confirmSolutionFormat } from '@/utils/solutionFormat'
import UserName from '@/components/UserName.vue'
import MarkdownView from '@/components/MarkdownView.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleCheck, EditPen, Search } from '@element-plus/icons-vue'
import { listProblems } from '@/api/problem'
import { createSolution, getPendingSolutionCount, getSolution, listSolutions, reviewSolution } from '@/api/solution'
import { toggleReaction } from '@/api/reaction'
import { searchUsers as searchUserList } from '@/api/message'
import type { SolutionListItemVO, SolutionStatus } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { formatDateTime } from '@/utils/format'
import { limitOf } from '@/composables/useContentLimits'
import RLink from '@/components/RLink.vue'
import { useListQuery } from '@/composables/useListQuery'

defineOptions({ name: 'SolutionList' })



const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const canPost = computed(() => userStore.can('solution.post'))
const canModerate = computed(() => userStore.can('solution.moderate'))

const loading = ref(false)
const items = ref<SolutionListItemVO[]>([])
const total = ref(0)

// URL 短名：page, size, kw(关键字), pid(题目ID), diff(难度), uid(作者ID)
const { state } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
    scope: 'public',
    reviewStatus: '' as SolutionStatus | '',
    kw: '',
    pid: undefined as number | undefined, // 未设置 = undefined（空框不显示 0）
    diff: undefined as number | undefined, // 未设置 = undefined
    uid: undefined as number | undefined, // 未设置 = undefined
  },
  debounceKeys: ['kw'],
})

/** 正整数过滤（NaN/0/负数/未设置 → undefined） */
function posInt(v: unknown): number | undefined {
  const n = Number(v)
  return Number.isInteger(n) && n > 0 ? n : undefined
}
/** 题目/难度/作者筛选（合法正整数，否则视为未设置） */
const targetPid = computed(() => posInt(state.pid))
const targetDiff = computed(() => posInt(state.diff))
const mine = computed(() => state.scope === 'mine' && userStore.isLoggedIn)
const targetUid = computed(() => mine.value ? undefined : posInt(state.uid))
const statusOptions = [
  { value: '', label: '全部状态' },
  { value: 'pending', label: '待审核' },
  { value: 'approved', label: '已发布' },
  { value: 'rejected', label: '已驳回' },
] as const

// 作者展示名（来自搜索结果或后端返回）
const filterAuthorName = ref('')

const difficultyOptions = Array.from({ length: 10 }, (_, i) => i + 1)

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

interface UserOption {
  id: number
  username: string
  name?: string | null
}
const userOptions = ref<UserOption[]>([])
const userLoading = ref(false)

async function searchUsers(kw: string) {
  if (!kw.trim()) {
    userOptions.value = []
    return
  }
  userLoading.value = true
  try {
    const data = await searchUserList(kw.trim())
    userOptions.value = data as UserOption[]
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    userLoading.value = false
  }
}

function onAuthorChange(val: number) {
  if (val === 0 || val == null) {
    filterAuthorName.value = ''
  } else {
    const u = userOptions.value.find((o) => o.id === val)
    if (u) filterAuthorName.value = u.username
  }
}

let loadRequest = 0
const loadFailed = ref(false)
async function load() {
  const request = ++loadRequest
  loading.value = true
  loadFailed.value = false
  try {
    const data = await listSolutions({
      page: state.page,
      size: state.size,
      problemId: targetPid.value ?? undefined,
      difficulty: targetPid.value != null ? undefined : (targetDiff.value ?? undefined),
      keyword: state.kw.trim() || undefined,
      authorId: targetUid.value,
      mine: mine.value || undefined,
      status: mine.value && state.reviewStatus ? state.reviewStatus : undefined,
    })
    if (request !== loadRequest) return
    items.value = data.items
    total.value = data.total
    // 作者筛选标题的展示名以「后端按可见性规则下发的 authorName」为准
    if (targetUid.value != null) {
      const row = data.items.find((it) => it.authorId === targetUid.value)
      if (row && row.authorName) filterAuthorName.value = row.authorName
    }
  } catch {
    if (request === loadRequest) {
      loadFailed.value = true
      items.value = []
      total.value = 0
    }
  } finally {
    if (request === loadRequest) loading.value = false
  }
}

function onSearch() {
  state.page = 1
  void load()
}

function changeScope() {
  items.value = []
  total.value = 0
  state.reviewStatus = ''
  onSearch()
}

function goDetail(row: SolutionListItemVO) {
  router.push(`/solutions/${row.id}`)
}

async function toggleLike(row: SolutionListItemVO) {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录后再点赞')
    return
  }
  try {
    const r = await toggleReaction('solution', row.id)
    row.likedByMe = r.liked
    row.likeCount = r.count
  } catch { /* 拦截器提示 */ }
}

function clearProblemFilter() {
  state.pid = undefined
}

/** 清除作者筛选 */
function clearAuthorFilter() {
  state.uid = undefined
  filterAuthorName.value = ''
}

// ---- 发布题解 ----
const dialogVisible = ref(false)
const submitting = ref(false)
const formRef = ref()
const rules = {
  title: [{ required: true, message: '请输入标题', trigger: 'blur' }],
}

const formData = ref<{ problemId: number | null; title: string; content: string }>({
  problemId: null,
  title: '',
  content: '',
})

const solTitleMax = computed(() => limitOf('limit.solution.title'))
const solContentMax = computed(() => limitOf('limit.solution.content'))
const solOver = computed(
  () => formData.value.title.length > solTitleMax.value || formData.value.content.length > solContentMax.value,
)

function openCreate() {
  if (!canPost.value) return
  formData.value.problemId = targetPid.value ?? null
  formData.value.title = ''
  formData.value.content = ''
  dialogVisible.value = true
}

async function submitCreate() {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  if (!formData.value.problemId) {
    ElMessage.warning('请选择关联题目')
    return
  }
  if (!formData.value.content.trim()) {
    ElMessage.warning('请输入题解正文')
    return
  }
  if (solOver.value) {
    ElMessage.warning('内容超出字数上限，请删减后再发布')
    return
  }
  if (!await confirmSolutionFormat(formData.value.content)) return
  submitting.value = true
  try {
    const created = await createSolution({
      problemId: formData.value.problemId,
      title: formData.value.title.trim(),
      content: formData.value.content,
    })
    if (created.status === 'approved') {
      ElMessage.success('题解已发布')
    } else {
      ElMessage.success('已提交，等待老师审核后显示')
    }
    dialogVisible.value = false
    router.push(`/solutions/${created.id}`)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    submitting.value = false
  }
}

// ---- 审核（solution.moderate）----
const reviewVisible = ref(false)
const reviewLoading = ref(false)
const reviewItems = ref<SolutionListItemVO[]>([])
const reviewStatus = ref<'pending' | 'rejected'>('pending')
const reviewPage = ref(1)
const reviewTotal = ref(0)
const reviewFailed = ref(false)
const reviewPageSize = 20
let reviewRequest = 0
const pendingCount = ref(0)
const previewMap = ref<Record<number, string>>({})
const previewLoading = ref<Record<number, boolean>>({})

async function loadPendingCount() {
  if (!canModerate.value) return
  try {
    const r = await getPendingSolutionCount()
    pendingCount.value = r.count
  } catch {
    // 静默（非审核者 / 网络错误）
  }
}

async function loadReview() {
  const request = ++reviewRequest
  reviewLoading.value = true
  reviewFailed.value = false
  try {
    const data = await listSolutions({ page: reviewPage.value, size: reviewPageSize, status: reviewStatus.value })
    if (request !== reviewRequest) return
    reviewTotal.value = data.total
    const lastPage = Math.max(1, Math.ceil(data.total / reviewPageSize))
    if (reviewPage.value > lastPage) {
      reviewPage.value = lastPage
      await loadReview()
      return
    }
    reviewItems.value = data.items
  } catch {
    if (request !== reviewRequest) return
    reviewItems.value = []
    reviewTotal.value = 0
    reviewFailed.value = true
  } finally {
    if (request === reviewRequest) reviewLoading.value = false
  }
}

function restartReviewList() {
  reviewPage.value = 1
  reviewItems.value = []
  reviewTotal.value = 0
  previewMap.value = {}
  previewLoading.value = {}
  void loadReview()
}

function openReview() {
  reviewStatus.value = 'pending'
  reviewVisible.value = true
  restartReviewList()
}

async function togglePreview(row: SolutionListItemVO) {
  if (previewMap.value[row.id] !== undefined) {
    delete previewMap.value[row.id]
    return
  }
  previewLoading.value[row.id] = true
  try {
    const d = await getSolution(row.id)
    previewMap.value[row.id] = d.content
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    previewLoading.value[row.id] = false
  }
}

async function approveReview(row: SolutionListItemVO) {
  try {
    await ElMessageBox.confirm(`确认通过题解「${row.title}」？通过后即对外可见。`, '审核通过', {
      confirmButtonText: '通过',
      cancelButtonText: '取消',
      type: 'success',
    })
  } catch {
    return
  }
  try {
    await reviewSolution(row.id, 'approve')
    ElMessage.success('已通过')
    await Promise.all([loadReview(), loadPendingCount()])
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

async function rejectReview(row: SolutionListItemVO) {
  let reason = ''
  try {
    const r = await ElMessageBox.prompt('请填写驳回理由（作者可见）', '驳回题解', {
      confirmButtonText: '确认驳回',
      cancelButtonText: '取消',
      inputType: 'textarea',
      inputPlaceholder: '例如：思路不清晰 / 与题目无关',
      inputValidator: (v: string) => (v && v.trim() ? true : '驳回理由不能为空'),
    })
    reason = r.value
  } catch {
    return
  }
  try {
    await reviewSolution(row.id, 'reject', reason.trim())
    ElMessage.success('已驳回')
    await Promise.all([loadReview(), loadPendingCount()])
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

watch(() => route.query, load, { deep: true })
watch(() => route.query.review, (review) => {
  if (review === '1' && canModerate.value) void openReview()
})

onMounted(async () => {
  searchProblems('')
  await load()
  loadPendingCount()
  if (route.query.review === '1' && canModerate.value) void openReview()
  if (route.query.new === '1' && canPost.value) {
    openCreate()
  }
})
</script>

<template>
  <div class="solution-list">
    <div class="page-head">
      <div class="head-row">
        <h1 class="page-title">题解</h1>
        <div class="head-actions">
          <el-badge
            v-if="canModerate"
            :value="pendingCount"
            :max="99"
            :hidden="pendingCount === 0"
            class="review-badge"
          >
            <el-button :icon="CircleCheck" @click="openReview">题解审核</el-button>
          </el-badge>
          <el-button v-if="canPost" type="primary" :icon="EditPen" @click="openCreate">
            发布题解
          </el-button>
        </div>
      </div>
    </div>

    <el-card shadow="never" class="main-card">
      <el-tabs v-model="state.scope" class="solution-scope" @tab-change="changeScope">
        <el-tab-pane label="公开题解" name="public" />
        <el-tab-pane v-if="userStore.isLoggedIn" label="我的题解" name="mine" />
      </el-tabs>
      <div class="filter-bar">
        <div class="filters">
          <el-select
            v-model="state.pid"
            filterable
            remote
            clearable
            reserve-keyword
            :remote-method="searchProblems"
            :loading="problemLoading"
            placeholder="按题目筛选"
            class="filter-problem"
            @change="onSearch"
          >
            <el-option v-for="o in problemOptions" :key="o.id" :label="o.label" :value="o.id" />
          </el-select>
          <el-select
            v-model="state.diff"
            clearable
            placeholder="难度"
            class="filter-difficulty"
            @change="onSearch"
          >
            <el-option v-for="d in difficultyOptions" :key="d" :label="`难度 ${d}`" :value="d" />
          </el-select>
          <el-select
            v-if="mine"
            v-model="state.reviewStatus"
            class="filter-author"
            aria-label="筛选审核状态"
            @change="onSearch"
          >
            <el-option v-for="option in statusOptions" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
          <el-select
            v-else
            v-model="state.uid"
            filterable
            remote
            clearable
            reserve-keyword
            :remote-method="searchUsers"
            :loading="userLoading"
            placeholder="按作者筛选"
            class="filter-author"
            @change="onAuthorChange"
          >
            <el-option
              v-for="u in userOptions"
              :key="u.id"
              :label="u.username + (u.name ? `（${u.name}）` : '')"
              :value="u.id"
            />
          </el-select>
        </div>
        <div class="search-box">
          <el-input
            v-model="state.kw"
            placeholder="搜索标题"
            clearable
            :prefix-icon="Search"
            @keyup.enter="onSearch"
            @clear="onSearch"
          />
          <el-button @click="onSearch">搜索</el-button>
        </div>
      </div>

      <el-alert
        v-if="targetUid != null"
        class="prob-alert"
        type="success"
        :closable="false"
        show-icon
        :title="filterAuthorName ? `正在查看 ${filterAuthorName} 的题解` : '正在查看该用户的题解'"
      >
        <template #default>
          <a class="prob-reset" @click="clearAuthorFilter">清除作者筛选</a>
        </template>
      </el-alert>

      <el-alert
        v-if="targetPid != null"
        class="prob-alert"
        type="info"
        :closable="false"
        show-icon
        :title="`正在查看题目 #${targetPid} 的题解`"
      >
        <template #default>
          <a class="prob-reset" @click="clearProblemFilter">清除题目筛选</a>
        </template>
      </el-alert>

      <div v-loading="loading" class="list">
        <div v-for="row in items" :key="row.id" class="sol-row" @click="goDetail(row)">
          <div class="row-main">
            <div class="row-flags">
              <el-tag v-if="mine && row.status === 'pending'" size="small" type="warning" effect="dark">
                待审
              </el-tag>
              <el-tag v-else-if="mine && row.status === 'rejected'" size="small" type="danger" effect="dark">
                已驳回
              </el-tag>
              <el-tag v-else-if="mine && row.status === 'approved'" size="small" type="success">已发布</el-tag>
              <el-tag
                v-if="row.problemId"
                size="small"
                type="info"
                effect="plain"
                class="link-tag"
              >
                <RLink
                  :to="row.problemPid ? `/problems/${row.problemPid}` : `/solutions?pid=${row.problemId}`"
                  stop
                >题目 {{ row.problemPid || '#' + row.problemId }}</RLink>
              </el-tag>
              <RLink
                v-if="row.problemTitle && row.problemPid"
                :to="`/problems/${row.problemPid}`"
                class="problem-name"
                stop
              >
                {{ row.problemTitle }}
              </RLink>
              <span v-else-if="row.problemTitle" class="problem-name">{{ row.problemTitle }}</span>
              <el-tag v-if="row.problemDifficulty" size="small" type="warning" effect="plain">
                难度 {{ row.problemDifficulty }}
              </el-tag>
            </div>
            <div class="row-title"><RLink :to="`/solutions/${row.id}`">{{ row.title }}</RLink></div>
            <p v-if="mine && row.status === 'rejected' && row.reviewReason" class="review-reason">
              驳回原因：{{ row.reviewReason }}
            </p>
            <div class="row-meta">
              <span class="author"><UserName :user-id="row.authorId" :name="row.authorName || '匿名'" plain /></span>
              <span class="sep">·</span>
              <span>{{ formatDateTime(row.createdAt) }}</span>
            </div>
          </div>
          <div v-if="!mine || row.status === 'approved'" class="row-stats">
            <button
              class="like-btn"
              :class="{ liked: row.likedByMe }"
              type="button"
              title="点赞"
              @click.stop="toggleLike(row)"
            >
              <span class="like-ico">👍</span>
              <span class="oj-num">{{ row.likeCount ?? 0 }}</span>
            </button>
            <div class="stat stat-muted">
              <span class="oj-num">{{ row.views }}</span>
              <span class="stat-label">浏览</span>
            </div>
          </div>
        </div>

        <div v-if="!loading && items.length === 0" class="empty">
          <p class="empty-title">{{ loadFailed ? '题解加载失败' : mine ? '没有符合条件的题解' : '暂无公开题解' }}</p>
          <el-button v-if="loadFailed" text type="primary" @click="load">重试</el-button>
        </div>
      </div>

      <div class="pager">
        <el-pagination
          v-model:current-page="state.page"
          v-model:page-size="state.size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="load"
          @size-change="load"
        />
      </div>
    </el-card>

    <!-- 发布题解弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      title="发布题解"
      width="960px"
      top="6vh"
      destroy-on-close
    >
      <el-form ref="formRef" :model="formData" :rules="rules" label-width="72px">
        <el-form-item label="题目" required>
          <el-select
            v-model="formData.problemId"
            filterable
            remote
            clearable
            reserve-keyword
            :remote-method="searchProblems"
            :loading="problemLoading"
            placeholder="按 编号 / 标题 搜索题目"
            class="dialog-problem"
          >
            <el-option v-for="o in problemOptions" :key="o.id" :label="o.label" :value="o.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="标题" prop="title">
          <el-input
            v-model="formData.title"
            placeholder="一句话概括本题解法"
            :maxlength="solTitleMax"
            show-word-limit
          />
        </el-form-item>
        <el-form-item label="正文">
          <SolutionBodyEditor v-model="formData.content" :maxlength="solContentMax" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" :disabled="solOver" @click="submitCreate">发布</el-button>
      </template>
    </el-dialog>

    <!-- 审核弹窗（solution.moderate） -->
    <el-dialog v-model="reviewVisible" title="题解审核" width="min(900px, calc(100vw - 24px))" top="6vh" destroy-on-close>
      <el-tabs v-model="reviewStatus" @tab-change="restartReviewList">
        <el-tab-pane label="待审核" name="pending" />
        <el-tab-pane label="已驳回" name="rejected" />
      </el-tabs>
      <div v-loading="reviewLoading" class="review-wrap">
        <el-empty v-if="!reviewLoading && reviewFailed" description="审核列表加载失败">
          <el-button @click="loadReview">重试</el-button>
        </el-empty>
        <el-empty
          v-else-if="!reviewLoading && reviewItems.length === 0"
          :description="reviewStatus === 'pending' ? '暂无待审题解' : '暂无已驳回题解'"
        />
        <div v-for="row in reviewItems" :key="row.id" class="review-row">
          <div class="review-head">
            <span class="review-title" @click="goDetail(row)">{{ row.title }}</span>
            <el-tag v-if="row.problemId" size="small" type="info" effect="plain">
              题目 {{ row.problemPid || '#' + row.problemId }}
            </el-tag>
          </div>
          <div class="review-meta">
            <span class="author"><UserName :user-id="row.authorId" :name="row.authorName || '匿名'" plain /></span>
            <span class="sep">·</span>
            <span>{{ reviewStatus === 'rejected' && row.reviewedAt
              ? '驳回于 ' + formatDateTime(row.reviewedAt)
              : '提交于 ' + formatDateTime(row.createdAt) }}</span>
          </div>
          <el-tag v-if="row.reviewRound" size="small" effect="plain">第 {{ row.reviewRound }} 轮送审</el-tag>
          <p v-if="reviewStatus === 'rejected'" class="review-reason">
            驳回原因：{{ row.reviewReason || '未记录' }}
          </p>
          <div v-if="previewMap[row.id] !== undefined" class="review-comparison">
            <section>
              <h4>提交原文</h4>
              <div class="review-preview"><pre v-text="previewMap[row.id]" /></div>
            </section>
            <section>
              <h4>发布预览</h4>
              <div class="review-preview"><MarkdownView :content="previewMap[row.id]" /></div>
            </section>
          </div>
          <div class="review-actions">
            <el-button size="small" text type="primary" :loading="previewLoading[row.id]" @click="togglePreview(row)">
              {{ previewMap[row.id] !== undefined ? '收起内容' : '查看内容' }}
            </el-button>
            <el-button v-if="reviewStatus === 'pending'" size="small" type="success" @click="approveReview(row)">通过</el-button>
            <el-button v-if="reviewStatus === 'pending'" size="small" type="danger" plain @click="rejectReview(row)">驳回</el-button>
          </div>
        </div>
      </div>
      <el-pagination
        v-if="reviewTotal > reviewPageSize"
        v-model:current-page="reviewPage"
        :page-size="reviewPageSize"
        :total="reviewTotal"
        layout="prev, pager, next"
        @current-change="loadReview"
      />
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  margin-bottom: 20px;
}

.head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.page-title {
  margin: 10px 0 0;
  font-size: 30px;
  font-weight: 700;
  color: var(--oj-text);
}

.page-sub {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.filter-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 4px;
}

.filters {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 1;
  min-width: 280px;
}

.filter-problem {
  width: 260px;
}

.filter-difficulty {
  width: 100px;
}

.filter-author {
  width: 140px;
}

.search-box {
  display: flex;
  gap: 8px;
  width: 260px;
}

.prob-alert {
  margin: 12px 0;
}

.prob-reset {
  color: var(--oj-accent);
  text-decoration: none;
  cursor: pointer;
}

.link-tag {
  cursor: pointer;
}

.list {
  margin-top: 8px;
  min-height: 120px;
}

.sol-row {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 14px 8px;
  border-bottom: 1px solid var(--oj-border);
  cursor: pointer;
  transition: background-color 0.12s;
}

.sol-row:hover {
  background-color: var(--el-fill-color-light);
}

.row-main {
  flex: 1;
  min-width: 0;
}

.row-flags {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}

.problem-name {
  font-size: 13px;
  color: var(--oj-text-muted);
  cursor: pointer;
  max-width: 320px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.problem-name:hover {
  color: var(--oj-accent);
  text-decoration: underline;
}

.like-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 10px;
  margin-right: 8px;
  font-size: 13px;
  color: var(--oj-text-muted);
  background: var(--oj-bg);
  border: 1px solid var(--oj-border);
  border-radius: 14px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.like-btn:hover {
  border-color: var(--oj-accent);
  color: var(--oj-accent);
}

.like-btn.liked {
  color: #fff;
  background: var(--oj-accent);
  border-color: var(--oj-accent);
}

.like-ico {
  font-size: 14px;
  line-height: 1;
}

.row-title {
  font-size: 15.5px;
  font-weight: 600;
  color: var(--oj-text);
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.row-meta {
  margin-top: 6px;
  font-size: 12.5px;
  color: var(--oj-text-muted);
}

.row-meta .author {
  color: var(--oj-accent);
}

.row-meta .sep {
  margin: 0 6px;
}

.row-stats {
  display: flex;
  align-items: center;
  gap: 18px;
  flex-shrink: 0;
}

.stat {
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--oj-text-secondary);
  font-size: 13px;
  min-width: 44px;
  justify-content: center;
}

.stat-muted {
  flex-direction: column;
  gap: 0;
  line-height: 1.2;
}

.stat-label {
  font-size: 11px;
  color: var(--oj-text-muted);
}

.empty {
  padding: 48px 0;
  text-align: center;
}

.empty-title {
  margin: 0 0 8px;
  font-size: 15px;
  color: var(--oj-text-secondary);
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.dialog-problem {
  width: 100%;
}

@media (max-width: 768px) {
  .search-box {
    width: 100%;
  }
  .filter-problem {
    width: 100%;
  }
  .filter-difficulty {
    width: 100%;
  }
  .filter-author {
    width: 100%;
  }
  .row-stats {
    display: none;
  }
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 16px;
}

.solution-scope :deep(.el-tabs__header) {
  margin-bottom: 14px;
}

.review-reason {
  margin: 6px 0;
  font-size: 13px;
  color: var(--el-color-danger);
  overflow-wrap: anywhere;
}

.review-badge :deep(.el-badge__content) {
  z-index: 1;
}

.review-wrap {
  min-height: 80px;
}

.review-row {
  padding: 14px 4px;
  border-bottom: 1px solid var(--oj-border);
}

.review-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.review-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--oj-text);
  cursor: pointer;
}

.review-title:hover {
  color: var(--oj-accent);
  text-decoration: underline;
}

.review-meta {
  margin-top: 6px;
  font-size: 12.5px;
  color: var(--oj-text-muted);
}

.review-meta .author {
  color: var(--oj-accent);
}

.review-meta .sep {
  margin: 0 6px;
}

.review-comparison {
  display: grid;
  gap: 12px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  margin-top: 10px;
}

.review-comparison h4 {
  margin: 0;
  color: var(--oj-text-secondary);
  font-size: 13px;
}

@media (max-width: 650px) {
  .review-comparison { grid-template-columns: minmax(0, 1fr); }
}

.review-preview {
  margin-top: 8px;
  padding: 10px 12px;
  background: var(--oj-bg);
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  max-height: 220px;
  overflow: auto;
}

.review-preview > pre {
  margin: 0;
  white-space: pre;
  font-size: 13px;
  color: var(--oj-text-secondary);
  font-family: var(--oj-font-mono, monospace);
}

.review-actions {
  margin-top: 10px;
  display: flex;
  align-items: center;
  gap: 8px;
}
</style>
