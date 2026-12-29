<script setup lang="ts">
import { useCommunityReadOnly } from '@/composables/useCommunityReadOnly'
import SolutionBodyEditor from '@/components/SolutionBodyEditor.vue'
import { confirmSolutionFormat } from '@/utils/solutionFormat'
import { computed, defineAsyncComponent, onMounted, reactive, ref, watchEffect } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, ChatDotRound, Clock, Delete, EditPen } from '@element-plus/icons-vue'
import {
  createSolutionReply,
  deleteSolution,
  deleteSolutionReply,
  getSolution,
  getSolutionVersion,
  listSolutionVersions,
  rollbackSolution,
  updateSolution,
  updateSolutionReply,
} from '@/api/solution'
import { listProblems } from '@/api/problem'
import { toggleReaction } from '@/api/reaction'
import type { SolutionDetailVO, SolutionReplyVO } from '@/types/api'
import SolutionReviewHistory from '@/components/SolutionReviewHistory.vue'
import MarkdownView from '@/components/MarkdownView.vue'
import ContentVersionDialog from '@/components/ContentVersionDialog.vue'
import UserName from '@/components/UserName.vue'
import { useUserStore } from '@/stores/user'
import { formatDateTime } from '@/utils/format'
import { useGoBack } from '@/composables/useGoBack'
import type { VersionSource } from '@/utils/contentVersion'
import { limitOf } from '@/composables/useContentLimits'

// 编辑器体积较大，懒加载（不进主包）
const MarkdownEditor = defineAsyncComponent(() => import('@/components/MarkdownEditor.vue'))

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const { goBack } = useGoBack('/solutions')

const loading = ref(false)
const detail = ref<SolutionDetailVO | null>(null)
const reviewHistory = ref<InstanceType<typeof SolutionReviewHistory>>()

// 字数限制（阶段143）
const solTitleMax = computed(() => limitOf('limit.solution.title'))
const solContentMax = computed(() => limitOf('limit.solution.content'))
// 回复字数上限（复用题解正文字数限制，后端亦用 limit.solution.content 校验）
const replyMax = computed(() => limitOf('limit.solution.content'))

const canModerate = computed(() => userStore.can('solution.moderate'))
const communityReadOnly = useCommunityReadOnly()
const canPost = computed(() => !communityReadOnly.value && userStore.can('solution.post'))
const isAuthor = computed(() => !!detail.value && detail.value.authorId === userStore.userInfo?.id)

async function toggleLike() {
  if (communityReadOnly.value) return
  if (!detail.value) return
  if (!userStore.isLoggedIn) { ElMessage.warning('请先登录后再点赞'); return }
  try {
    const r = await toggleReaction('solution', detail.value.id)
    detail.value.likedByMe = r.liked
    detail.value.likeCount = r.count
  } catch { /* 拦截器提示 */ }
}

const problemLink = computed(() => {
  const d = detail.value
  if (!d || !d.problemId) return '/solutions'
  return d.problemPid ? `/problems/${d.problemPid}` : '/solutions'
})
const problemTagText = computed(() => {
  const d = detail.value
  if (!d || !d.problemId) return ''
  const pid = d.problemPid || '#' + d.problemId
  return d.problemTitle ? `题目 ${pid} ${d.problemTitle}` : `题目 ${pid}`
})

async function load() {
  const id = Number(route.params.id)
  if (!Number.isInteger(id) || id <= 0) {
    router.replace('/solutions')
    return
  }
  loading.value = true
  try {
    detail.value = await getSolution(id)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

// ---- 回复楼层树（楼中楼，完全对齐讨论区）----
interface ReplyRow {
  reply: SolutionReplyVO
  /** 楼号：顶级「3」，子回复「3.1」 */
  floor: string
  /** 缩进层级：0 顶级，1 子回复 */
  depth: number
  /** 所属顶级回复 id */
  rootId: number
}

const replyRows = computed<ReplyRow[]>(() => {
  const replies = detail.value?.replies ?? []
  const byId = new Map<number, SolutionReplyVO>()
  for (const r of replies) byId.set(r.id, r)

  const rootIdOf = (r: SolutionReplyVO): number | null => {
    let cur: SolutionReplyVO | undefined = r
    const seen = new Set<number>()
    while (cur && cur.parentId != null) {
      if (seen.has(cur.id)) break
      seen.add(cur.id)
      const p = byId.get(cur.parentId)
      if (!p) return null
      cur = p
    }
    return cur ? cur.id : null
  }

  const roots: SolutionReplyVO[] = []
  const childBuckets = new Map<number, SolutionReplyVO[]>()
  for (const r of replies) {
    const rid = rootIdOf(r)
    if (r.parentId == null || rid == null || rid === r.id) {
      roots.push(r)
    } else {
      const bucket = childBuckets.get(rid) ?? []
      bucket.push(r)
      childBuckets.set(rid, bucket)
    }
  }

  const rows: ReplyRow[] = []
  roots.forEach((root, i) => {
    const floor = String(i + 1)
    rows.push({ reply: root, floor, depth: 0, rootId: root.id })
    const kids = childBuckets.get(root.id) ?? []
    kids.forEach((k, j) => {
      rows.push({ reply: k, floor: `${floor}.${j + 1}`, depth: 1, rootId: root.id })
    })
  })

  // 兜底：子回复的父不是任何顶级（异常数据）→ 提到顶级展示
  for (const [rid, kids] of childBuckets) {
    if (roots.some((n) => n.id === rid)) continue
    kids.forEach((k) => {
      rows.push({ reply: k, floor: String(rows.length + 1), depth: 0, rootId: k.id })
    })
  }

  return rows
})

// ---- 回复 ----
const replyContent = ref('')
const replySubmitting = ref(false)
const replyTarget = ref<SolutionReplyVO | null>(null)
const highlightedReplyId = ref<number | null>(null)
let highlightTimer: ReturnType<typeof setTimeout> | undefined
const replyDialogVisible = ref(false)
const replyOver = computed(() => replyContent.value.length > replyMax.value)

function startReply(r: SolutionReplyVO) {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录后再回复')
    return
  }
  replyTarget.value = r
  replyContent.value = ''
  replyDialogVisible.value = true
}

function closeReplyDialog() {
  replyDialogVisible.value = false
  replyTarget.value = null
  replyContent.value = ''
}

/** 点击引用条：滚动定位到被引用的原回复并短暂高亮 */
function scrollToReply(parentId?: number | null) {
  if (parentId == null) return
  const el = document.getElementById('solution-reply-' + parentId)
  if (!el) return
  el.scrollIntoView({ behavior: 'smooth', block: 'center' })
  highlightedReplyId.value = parentId
  if (highlightTimer) clearTimeout(highlightTimer)
  highlightTimer = setTimeout(() => {
    highlightedReplyId.value = null
  }, 1600)
}

async function submitReply() {
  if (!canPost.value || !detail.value) return
  if (!replyContent.value.trim()) {
    ElMessage.warning('请输入回复内容')
    return
  }
  if (replyOver.value) {
    ElMessage.warning('回复超出字数上限，请删减后再提交')
    return
  }
  replySubmitting.value = true
  try {
    await createSolutionReply(detail.value.id, {
      content: replyContent.value,
      parentId: replyTarget.value?.id ?? null,
    })
    replyContent.value = ''
    replyTarget.value = null
    replyDialogVisible.value = false
    ElMessage.success('回复成功')
    await load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    replySubmitting.value = false
  }
}

/** 是否可编辑该回复（作者本人 或 题解版主） */
function canEditReply(r: SolutionReplyVO) {
  return !communityReadOnly.value && (canModerate.value || r.authorId === userStore.userInfo?.id)
}

const canDeleteReply = canEditReply

async function removeReply(r: SolutionReplyVO) {
  if (communityReadOnly.value || !detail.value) return
  try {
    await ElMessageBox.confirm('确定删除这条回复吗？', '删除确认', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteSolutionReply(detail.value.id, r.id)
    ElMessage.success('已删除')
    await load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

// ---- 编辑回复 ----
const replyEditVisible = ref(false)
const replyEditSubmitting = ref(false)
const replyEditTarget = ref<SolutionReplyVO | null>(null)
const replyEditContent = ref('')
const replyEditOver = computed(() => replyEditContent.value.length > replyMax.value)

function openReplyEdit(r: SolutionReplyVO) {
  replyEditTarget.value = r
  replyEditContent.value = r.content
  replyEditVisible.value = true
}

function closeReplyEdit() {
  replyEditVisible.value = false
  replyEditTarget.value = null
  replyEditContent.value = ''
}

async function submitReplyEdit() {
  if (communityReadOnly.value || !detail.value || !replyEditTarget.value) return
  if (!replyEditContent.value.trim()) {
    ElMessage.warning('请输入回复内容')
    return
  }
  if (replyEditOver.value) {
    ElMessage.warning('回复超出字数上限，请删减后再提交')
    return
  }
  replyEditSubmitting.value = true
  try {
    await updateSolutionReply(detail.value.id, replyEditTarget.value.id, {
      content: replyEditContent.value,
    })
    ElMessage.success('已保存')
    replyEditVisible.value = false
    replyEditTarget.value = null
    replyEditContent.value = ''
    await load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    replyEditSubmitting.value = false
  }
}

// ---- 历史版本 ----
const versionDialogRef = ref<InstanceType<typeof ContentVersionDialog> | null>(null)
const versionSource = ref<VersionSource | null>(null)

function openHistory() {
  const d = detail.value
  if (!d) return
  versionSource.value = {
    title: `题解「${d.title}」历史版本`,
    currentContent: d.content,
    canRollback: canModerate.value && !communityReadOnly.value,
    list: () => listSolutionVersions(d.id),
    one: (v) => getSolutionVersion(d.id, v),
    rollback: (v) => rollbackSolution(d.id, v),
  }
  versionDialogRef.value?.open()
}

// ---- 编辑 ----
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

const editVisible = ref(false)
const editSubmitting = ref(false)
const editFormRef = ref()
const editForm = reactive<{ problemId: number | null; title: string; content: string }>({
  problemId: null,
  title: '',
  content: '',
})
const editRules = { title: [{ required: true, message: '请输入标题', trigger: 'blur' }] }

function openEdit() {
  if (communityReadOnly.value || !detail.value) return
  editForm.problemId = detail.value.problemId
  editForm.title = detail.value.title
  editForm.content = detail.value.content
  // 保证当前题目在选项内
  if (detail.value.problemId) {
    const label = [detail.value.problemPid, detail.value.problemTitle].filter(Boolean).join(' ')
    if (!problemOptions.value.some((o) => o.id === detail.value!.problemId)) {
      problemOptions.value.unshift({ id: detail.value.problemId, label: label || `题目 #${detail.value.problemId}` })
    }
  }
  editVisible.value = true
}

watch(
  () => [route.query.edit, route.params.id, detail.value?.id, isAuthor.value] as const,
  ([edit, routeId, id, author]) => {
    if (edit !== '1' || !author || id !== Number(routeId)) return
    openEdit()
    const query = { ...route.query }
    delete query.edit
    void router.replace({ query })
  },
  { flush: 'post' },
)

async function submitEdit() {
  if (communityReadOnly.value || !detail.value || !editFormRef.value) return
  try {
    await editFormRef.value.validate()
  } catch {
    return
  }
  if (!editForm.problemId) {
    ElMessage.warning('请选择关联题目')
    return
  }
  if (!editForm.content.trim()) {
    ElMessage.warning('请输入题解正文')
    return
  }
  if (editForm.title.length > solTitleMax.value || editForm.content.length > solContentMax.value) {
    ElMessage.warning('内容超出字数上限，请删减后再保存')
    return
  }
  if (!await confirmSolutionFormat(editForm.content)) return
  editSubmitting.value = true
  try {
    const updated = await updateSolution(detail.value.id, {
      title: editForm.title.trim(),
      content: editForm.content,
      problemId: editForm.problemId,
    })
    ElMessage.success(updated.status === 'pending' ? '已保存，等待审核' : '已保存')
    editVisible.value = false
    await load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    editSubmitting.value = false
  }
}

async function removeSolution() {
  if (communityReadOnly.value || !detail.value) return
  try {
    await ElMessageBox.confirm('确定删除这篇题解吗？删除后不可恢复。', '删除确认', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteSolution(detail.value.id)
    ElMessage.success('已删除')
    router.push('/solutions')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

onMounted(() => {
  searchProblems('')
  load()
})

// 动态页面标题
watchEffect(() => {
  const d = detail.value
  if (d) {
    document.title = `${d.title} · 题解 · OJTime`
  }
})
</script>

<template>
  <div v-loading="loading" class="solution-detail">
    <el-button class="detail-back-btn" text :icon="ArrowLeft" @click="goBack">
      返回题解列表
    </el-button>

    <el-card v-if="detail" shadow="never" class="sol-card">
      <el-alert
        v-if="detail.status === 'pending'"
        class="status-alert"
        type="warning"
        :closable="false"
        show-icon
        title="该题解待审核"
        description="学生发布或修改题解后需要审核，通过后才会公开。你可以在送审记录中查看本轮和历次处理结果。"
      />
      <el-alert
        v-else-if="detail.status === 'rejected'"
        class="status-alert"
        type="error"
        :closable="false"
        show-icon
        :title="detail.reviewReason ? '该题解已被驳回：' + detail.reviewReason : '该题解已被驳回'"
      />
      <div class="sol-head">
        <div class="badges">
          <el-tag size="small" type="success" effect="plain">题解</el-tag>
          <el-tag v-if="detail.problemDifficulty" size="small" type="warning" effect="plain">
            难度 {{ detail.problemDifficulty }}
          </el-tag>
        </div>
        <div class="sol-title-row">
          <h1 class="sol-title">{{ detail.title }}</h1>
          <el-button v-if="isAuthor || canModerate" text type="primary" @click="reviewHistory?.open(detail.id)">
            送审记录
          </el-button>
          <button
            class="like-btn"
            :class="{ liked: detail.likedByMe }"
            type="button"
            title="点赞"
            :disabled="communityReadOnly"
            @click="toggleLike"
          >
            <span class="like-ico">👍</span>
            <span class="oj-num">{{ detail.likeCount ?? 0 }}</span>
          </button>
        </div>
        <div class="sol-meta">
          <UserName class="author" :user-id="detail.authorId" :name="detail.authorName || '匿名'" />
          <span class="sep">·</span>
          <span>发布于 {{ formatDateTime(detail.createdAt) }}</span>
          <span v-if="detail.updatedAt && detail.updatedAt !== detail.createdAt" class="sep">
            · 更新于 {{ formatDateTime(detail.updatedAt) }}
          </span>
          <span class="sep">·</span>
          <span>{{ detail.views }} 次浏览</span>
          <template v-if="detail.problemId">
            <span class="sep">·</span>
            <router-link :to="problemLink" class="prob-link">{{ problemTagText }}</router-link>
          </template>
        </div>

        <div class="sol-actions">
          <template v-if="isAuthor || canModerate">
            <el-button v-if="!communityReadOnly" size="small" :icon="EditPen" @click="openEdit">编辑</el-button>
            <el-button size="small" :icon="Clock" @click="openHistory">历史版本</el-button>
            <el-button v-if="!communityReadOnly" size="small" type="danger" plain :icon="Delete" @click="removeSolution">
              删除
            </el-button>
          </template>
        </div>
      </div>

      <el-divider />

      <MarkdownView :content="detail.content" />
    </el-card>

    <el-card v-else-if="!loading" shadow="never" class="sol-card">
      <el-empty description="题解不存在或已删除" />
    </el-card>

    <!-- 回复列表（楼中楼，对齐讨论区） -->
    <el-card v-if="detail" shadow="never" class="reply-card">
      <div class="reply-head">
        <span class="reply-count">回复</span>
        <span class="oj-num reply-num">{{ detail.replies?.length ?? 0 }}</span>
      </div>

      <div v-if="!detail.replies || detail.replies.length === 0" class="reply-empty">
        还没有回复，来抢沙发～
      </div>

      <div
        v-for="row in replyRows"
        :key="row.reply.id"
        :id="'solution-reply-' + row.reply.id"
        class="reply-item"
        :class="{
          'reply-item-highlight': row.reply.id === highlightedReplyId,
          'reply-item-child': row.depth > 0,
        }"
      >
        <div class="reply-side">
          <span class="floor oj-num">#{{ row.floor }}</span>
        </div>
        <div class="reply-body">
          <div class="reply-meta">
            <UserName class="author" :user-id="row.reply.authorId" :name="row.reply.authorName" message />
            <span class="sep">·</span>
            <span>{{ formatDateTime(row.reply.createdAt) }}</span>
            <span class="reply-actions">
              <el-button
                v-if="canPost"
                text
                size="small"
                :icon="ChatDotRound"
                @click="startReply(row.reply)"
              >
                回复
              </el-button>
              <el-button
                v-if="canEditReply(row.reply)"
                text
                size="small"
                :icon="EditPen"
                @click="openReplyEdit(row.reply)"
              >
                编辑
              </el-button>
              <el-button
                v-if="canDeleteReply(row.reply)"
                text
                size="small"
                type="danger"
                :icon="Delete"
                @click="removeReply(row.reply)"
              >
                删除
              </el-button>
            </span>
          </div>
          <div
            v-if="row.reply.parentId && row.depth > 0"
            class="reply-quote"
            @click="scrollToReply(row.reply.parentId)"
          >
            <template v-if="row.reply.parentAuthorName">
              <span class="quote-verb">回复</span>
              <span class="quote-author">@<UserName :user-id="row.reply.parentAuthorId" :name="row.reply.parentAuthorName" plain /></span>
            </template>
            <span v-else class="quote-deleted">原回复已删除</span>
          </div>
          <MarkdownView :content="row.reply.content" />
        </div>
      </div>
    </el-card>

    <!-- 回复框 -->
    <el-card v-if="detail" shadow="never" class="reply-box-card">
      <template v-if="canPost">
        <div class="reply-box-title">发表回复</div>
        <MarkdownEditor
          v-model="replyContent"
          placeholder="支持 Markdown 与 $LaTeX$ 公式"
          :rows="8"
          :maxlength="replyMax"
        />
        <div class="reply-box-actions">
          <el-button type="primary" :loading="replySubmitting" :disabled="replyOver" @click="submitReply">
            提交回复
          </el-button>
        </div>
      </template>
      <el-alert
        v-else
        type="info"
        :closable="false"
        show-icon
        :title="communityReadOnly ? '本班题解与讨论已设为只读' : '登录后可参与回复'"
      />
    </el-card>

    <!-- 编辑弹窗 -->
    <el-dialog v-if="!communityReadOnly" v-model="editVisible" title="编辑题解" width="960px" top="6vh" destroy-on-close>
      <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-width="72px">
        <el-form-item label="题目" required>
          <el-select
            v-model="editForm.problemId"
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
          <el-input v-model="editForm.title" :maxlength="solTitleMax" show-word-limit />
        </el-form-item>
        <el-form-item label="正文">
          <SolutionBodyEditor v-model="editForm.content" :maxlength="solContentMax" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="editSubmitting" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 引用回复弹窗（楼中楼：点某条回复的「回复」时弹出） -->
    <el-dialog
      v-if="!communityReadOnly"
      v-model="replyDialogVisible"
      title="回复"
      width="640px"
      top="8vh"
      destroy-on-close
      @closed="closeReplyDialog"
    >
      <div v-if="replyTarget" class="reply-target-bar">
        <span class="reply-target-text">
          回复 <span class="quote-author">@<UserName :user-id="replyTarget.authorId" :name="replyTarget.authorName" plain /></span>
        </span>
      </div>
      <MarkdownEditor
        v-model="replyContent"
        placeholder="支持 Markdown 与 $LaTeX$ 公式"
        :rows="8"
        :maxlength="replyMax"
      />
      <template #footer>
        <el-button @click="closeReplyDialog">取消</el-button>
        <el-button
          type="primary"
          :loading="replySubmitting"
          :disabled="replyOver"
          @click="submitReply"
        >
          提交回复
        </el-button>
      </template>
    </el-dialog>

    <!-- 编辑回复弹窗 -->
    <el-dialog
      v-if="!communityReadOnly"
      v-model="replyEditVisible"
      title="编辑回复"
      width="640px"
      top="8vh"
      destroy-on-close
      @closed="closeReplyEdit"
    >
      <div v-if="replyEditTarget" class="reply-target-bar">
        <span class="reply-target-text">
          正在编辑 <span class="quote-author">@<UserName :user-id="replyEditTarget.authorId" :name="replyEditTarget.authorName" plain /></span> 的回复
        </span>
      </div>
      <MarkdownEditor
        v-model="replyEditContent"
        placeholder="支持 Markdown 与 $LaTeX$ 公式"
        :rows="8"
        :maxlength="replyMax"
      />
      <template #footer>
        <el-button @click="closeReplyEdit">取消</el-button>
        <el-button
          type="primary"
          :loading="replyEditSubmitting"
          :disabled="replyEditOver"
          @click="submitReplyEdit"
        >
          保存
        </el-button>
      </template>
    </el-dialog>

    <!-- 历史版本 -->
    <SolutionReviewHistory ref="reviewHistory" />
    <ContentVersionDialog ref="versionDialogRef" :source="versionSource" @rolled-back="load" />
  </div>
</template>

<style scoped>
.solution-detail {
  max-width: 900px;
  margin: 0 auto;
}

.detail-back-btn {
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
.detail-back-btn:hover {
  background-color: var(--el-fill-color-light);
  color: var(--el-color-primary);
  text-decoration: none;
}

.sol-card {
  margin-top: 16px;
}

.status-alert {
  margin-bottom: 14px;
}

.badges {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.sol-title {
  margin: 0;
  font-family: var(--oj-font-serif);
  font-size: 25px;
  font-weight: 700;
  line-height: 1.35;
  color: var(--oj-text);
}

.sol-title-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}
.sol-title-row .sol-title {
  flex: 1;
  min-width: 0;
}

.sol-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 12px;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.like-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
  padding: 8px 18px;
  font-size: 15px;
  font-weight: 600;
  color: var(--oj-text-muted);
  background: var(--oj-bg);
  border: 1px solid var(--oj-border);
  border-radius: 22px;
  cursor: pointer;
  transition: all 0.18s ease;
}

.like-btn:hover {
  border-color: var(--oj-accent);
  color: var(--oj-accent);
  transform: translateY(-1px);
}

.like-btn:active {
  transform: scale(0.96);
}

.like-btn.liked {
  color: #fff;
  background: var(--oj-accent);
  border-color: var(--oj-accent);
}
.like-btn.liked .like-ico {
  animation: like-pop 0.3s ease;
}

@keyframes like-pop {
  0% { transform: scale(1); }
  50% { transform: scale(1.35); }
  100% { transform: scale(1); }
}

.like-ico {
  font-size: 18px;
  line-height: 1;
}

.sol-meta .author {
  color: var(--oj-accent);
}

.sol-meta .sep {
  margin: 0 8px;
}

.prob-link {
  color: var(--oj-accent);
  text-decoration: none;
}

.sol-actions {
  margin-top: 16px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.dialog-problem {
  width: 100%;
}

/* ---------- 回复（楼中楼，对齐讨论区） ---------- */
.reply-card {
  margin-top: 16px;
}

.reply-head {
  display: flex;
  align-items: baseline;
  gap: 8px;
  font-size: 16px;
  font-weight: 600;
  color: var(--oj-text);
  margin-bottom: 8px;
}

.reply-num {
  color: var(--oj-accent);
}

.reply-empty {
  padding: 28px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 14px;
}

.reply-item {
  display: flex;
  gap: 14px;
  padding: 16px 0;
  border-top: 1px solid var(--oj-border);
}

.reply-item-child {
  margin-left: 42px;
  padding-left: 16px;
  border-left: 2px solid var(--oj-border);
  background: color-mix(in srgb, var(--oj-bg) 55%, transparent);
}

.reply-item-child .reply-side {
  width: 34px;
}

.reply-item-child .floor {
  font-size: 12px;
}

.reply-side {
  flex-shrink: 0;
  width: 40px;
  text-align: center;
}

.floor {
  color: var(--oj-text-muted);
  font-size: 13px;
}

.reply-body {
  flex: 1;
  min-width: 0;
}

.reply-meta {
  font-size: 12.5px;
  color: var(--oj-text-muted);
  margin-bottom: 8px;
  display: flex;
  align-items: center;
  gap: 0;
}

.reply-meta .author {
  color: var(--oj-accent);
}

.reply-meta .sep {
  margin: 0 6px;
}

.reply-quote {
  display: block;
  margin: 0 0 8px;
  padding: 6px 10px;
  font-size: 12.5px;
  line-height: 1.5;
  color: var(--oj-text-secondary);
  background: var(--oj-bg);
  border-left: 3px solid var(--oj-border);
  border-radius: 4px;
  cursor: pointer;
  transition: background 0.15s ease, border-color 0.15s ease;
}
.reply-quote:hover {
  border-left-color: var(--oj-accent);
}
.reply-quote .quote-author {
  color: var(--oj-accent);
  font-weight: 600;
}
.reply-quote .quote-verb {
  color: var(--oj-text-muted);
}
.reply-quote .quote-deleted {
  color: var(--oj-text-muted);
  font-style: italic;
}

.reply-item-highlight {
  background: color-mix(in srgb, var(--oj-accent) 10%, transparent);
  border-radius: 6px;
  animation: reply-flash 1.6s ease;
}
@keyframes reply-flash {
  0% { background: color-mix(in srgb, var(--oj-accent) 22%, transparent); }
  100% { background: color-mix(in srgb, var(--oj-accent) 10%, transparent); }
}

.reply-target-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
  padding: 6px 10px;
  font-size: 13px;
  color: var(--oj-text-secondary);
  background: var(--oj-bg);
  border-left: 3px solid var(--oj-accent);
  border-radius: 4px;
}
.reply-target-bar .quote-author {
  color: var(--oj-accent);
  font-weight: 600;
}

.reply-actions {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 4px;
}

.reply-box-card {
  margin-top: 16px;
}

.reply-box-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--oj-text);
  margin-bottom: 10px;
}

.reply-box-actions {
  margin-top: 12px;
  display: flex;
  justify-content: flex-end;
}
</style>
