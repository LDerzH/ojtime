<script setup lang="ts">
import { useListQuery } from '@/composables/useListQuery'
import ListPager from '@/components/ListPager.vue'
import { useCommunityReadOnly } from '@/composables/useCommunityReadOnly'
import { computed, defineAsyncComponent, onMounted, reactive, ref, watch, watchEffect } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, ChatDotRound, Clock, Delete, EditPen, Lock, Star, Top, Warning } from '@element-plus/icons-vue'
import {
  DISCUSSION_CATEGORIES,
  categoryLabel,
  categoryTag,
  createDiscussionReply,
  deleteDiscussion,
  deleteDiscussionReply,
  getDiscussion,
  getDiscussionVersion,
  getReplyVersion,
  listDiscussionVersions,
  listReplyVersions,
  moderateDiscussion,
  rollbackDiscussion,
  rollbackReply,
  updateDiscussion,
  updateDiscussionReply,
} from '@/api/discussion'
import { toggleReaction } from '@/api/reaction'
import type { DiscussionCategory, DiscussionDetailVO, DiscussionReplyVO, ReportTargetType } from '@/types/api'
import MarkdownView from '@/components/MarkdownView.vue'
import DiscussionBindingSelect from '@/components/DiscussionBindingSelect.vue'
import ContentVersionDialog from '@/components/ContentVersionDialog.vue'
import UserName from '@/components/UserName.vue'
import { useGoBack } from '@/composables/useGoBack'
import { useUserStore } from '@/stores/user'
import { formatDateTime } from '@/utils/format'
import type { VersionSource } from '@/utils/contentVersion'
import { createReport } from '@/api/report'
import { limitOf } from '@/composables/useContentLimits'

// 回复框编辑器懒加载（体积较大，不进主包）
const MarkdownEditor = defineAsyncComponent(() => import('@/components/MarkdownEditor.vue'))

const route = useRoute()
const router = useRouter()
const { goBack } = useGoBack('/discussions')
const userStore = useUserStore()

const loading = ref(false)
const detail = ref<DiscussionDetailVO | null>(null)
const loadedDescending = ref(false)
const { state, pageSizes, fitPage } = useListQuery({
  pageSizes: [10, 20, 50],
  defaults: { page: 1, size: 20, desc: false },
  replacePage: true, // 帖内翻页后，“返回”仍能回到原来的列表页
})
const communityReadOnly = useCommunityReadOnly()
const canPost = computed(() => !communityReadOnly.value && userStore.can('discuss.post'))
const canModerate = computed(() => userStore.can('discuss.moderate'))
const isAuthor = computed(() => !!detail.value && detail.value.authorId === userStore.userInfo?.id)

// ---- 回复楼层树（楼中楼）----
/** 渲染行：一层深度（depth 0 顶级 / 1 子回复缩进展示） */
interface ReplyRow {
  reply: DiscussionReplyVO
  /** 楼号：顶级「3」，子回复「3.1」 */
  floor: string
  /** 缩进层级：0 顶级，1 子回复 */
  depth: number
  /** 所属顶级回复 id（顶级为其自身） */
  rootId: number
}

/**
 * 把平铺的 replies 构建成「楼中楼」渲染行：
 * - 无父 / 父已被删（孤儿）→ 顶级展示；
 * - 有父且父可达 → 挂到其顶级祖先下，缩进一层（多级也统一拍平到一层，避免过深）；
 * - 保持原数组顺序。
 */
const replyRows = computed<ReplyRow[]>(() => {
  const replies = detail.value?.replies ?? []
  const byId = new Map<number, DiscussionReplyVO>()
  for (const r of replies) byId.set(r.id, r)

  /** 找到某条回复的顶级祖先 id；父链断裂（父被删）返回 null 表示孤儿 */
  const rootIdOf = (r: DiscussionReplyVO): number | null => {
    let cur: DiscussionReplyVO | undefined = r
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

  const roots: DiscussionReplyVO[] = []
  const childBuckets = new Map<number, DiscussionReplyVO[]>()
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

  // 楼内已删除占位：父链上有被删除的层级时，楼里补一条「该回复已删除」占位，子回复照常显示
  const placeholders = new Map<number, ReplyRow[]>()
  for (const r of replies) {
    const hidden = r.parentChainHidden ?? 0
    if (!r.parentId || hidden <= 0) continue
    const rid = rootIdOf(r)
    if (rid == null || rid === r.id) continue
    const list = placeholders.get(rid) ?? []
    if (list.length < hidden) {
      for (let i = list.length; i < hidden; i++) {
        list.push({
          reply: {
            id: -1000000 - rid * 10 - i,
            content: '',
            authorId: 0,
            authorName: '',
            createdAt: r.createdAt,
            deletedPlaceholder: true,
          } as unknown as DiscussionReplyVO,
          floor: '',
          depth: 1,
          rootId: rid,
        })
      }
      placeholders.set(rid, list)
    }
  }

  const pageOffset = ((detail.value?.page ?? state.page) - 1) * (detail.value?.size ?? state.size)
  const rows: ReplyRow[] = []
  roots.forEach((root, i) => {
    const floor = String(loadedDescending.value
      ? (detail.value?.total ?? roots.length) - pageOffset - i
      : pageOffset + i + 1)
    rows.push({ reply: root, floor, depth: 0, rootId: root.id })
    const kids = childBuckets.get(root.id) ?? []
    const ph = placeholders.get(root.id) ?? []
    let phUsed = 0
    let subIdx = 0
    kids.forEach((k) => {
      // 该子回复前面如果有被删的父层，先输出占位
      const hidden = k.parentChainHidden ?? 0
      while (phUsed < ph.length && phUsed < hidden) {
        rows.push({ ...ph[phUsed], floor: `${floor}.${subIdx + 1}` })
        phUsed++
        subIdx++
      }
      subIdx++
      rows.push({ reply: k, floor: `${floor}.${subIdx}`, depth: 1, rootId: root.id })
    })
  })

  // 兜底：子回复的父不是任何顶级（异常数据）→ 提到顶级展示
  for (const [rid, kids] of childBuckets) {
    if (roots.some((n) => n.id === rid)) continue
    kids.forEach((k) => {
      rows.push({ reply: k, floor: String(pageOffset + rows.length + 1), depth: 0, rootId: k.id })
    })
  }

  return rows
})

async function toggleLike() {
  if (communityReadOnly.value) return
  if (!detail.value) return
  if (!userStore.isLoggedIn) { ElMessage.warning('请先登录后再点赞'); return }
  try {
    const r = await toggleReaction('discussion', detail.value.id)
    detail.value.likedByMe = r.liked
    detail.value.likeCount = r.count
  } catch { /* 拦截器提示 */ }
}

// 字数限制（阶段143）
const replyMax = computed(() => limitOf('limit.discussion.reply'))
const editTitleMax = computed(() => limitOf('limit.discussion.title'))
const editContentMax = computed(() => limitOf('limit.discussion.content'))
const reportReasonMax = computed(() => limitOf('limit.report.reason'))
const replyOver = computed(() => replyContent.value.length > replyMax.value)

/** 关联题目跳转：优先用展示编号再跳题目页，否则回退到讨论列表题目筛选 */
const problemLink = computed(() => {
  const d = detail.value
  if (!d || !d.problemId) return '/discussions'
  return d.problemPid ? `/problems/${d.problemPid}` : `/discussions?problemId=${d.problemId}`
})
const problemTagText = computed(() => {
  const d = detail.value
  if (!d || !d.problemId) return ''
  const label = d.problemPid || `#${d.problemId}`
  return d.problemTitle ? `题目 ${label} ${d.problemTitle}` : `题目 ${label}`
})
const contestTagText = computed(() => {
  const d = detail.value
  if (!d || !d.contestId) return ''
  return `比赛 · ${d.contestTitle || '#' + d.contestId}`
})
const editProblemLabel = computed(() => {
  const d = detail.value
  if (!d || !d.problemId) return undefined
  return [d.problemPid, d.problemTitle].filter(Boolean).join(' ') || undefined
})
const editContestLabel = computed(() => {
  const d = detail.value
  if (!d || !d.contestId) return undefined
  return d.contestTitle || undefined
})

let loadSequence = 0
async function load() {
  const request = ++loadSequence
  const id = Number(route.params.id)
  if (!Number.isInteger(id) || id <= 0) {
    router.replace('/discussions')
    return
  }
  loading.value = true
  try {
    const { page, size, desc } = state
    const data = await getDiscussion(id, { page, size, desc })
    if (request !== loadSequence || !fitPage(data.total ?? 0)) return
    loadedDescending.value = desc
    detail.value = data
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    if (request === loadSequence) loading.value = false
  }
}

// ---- 编辑 ----
const editVisible = ref(false)
const editSubmitting = ref(false)
const editFormRef = ref()
const editForm = reactive<{
  title: string
  category: DiscussionCategory
  content: string
  problemId: number | null
  contestId: number | null
}>({
  title: '',
  category: 'chat',
  content: '',
  problemId: null,
  contestId: null,
})
const editRules = { title: [{ required: true, message: '请输入标题', trigger: 'blur' }] }

function openEdit() {
  if (communityReadOnly.value || !detail.value) return
  editForm.title = detail.value.title
  editForm.category = detail.value.category
  editForm.content = detail.value.content
  editForm.problemId = detail.value.problemId
  editForm.contestId = detail.value.contestId
  editVisible.value = true
}

async function submitEdit() {
  if (communityReadOnly.value || !detail.value || !editFormRef.value) return
  try {
    await editFormRef.value.validate()
  } catch {
    return
  }
  if (!editForm.content.trim()) {
    ElMessage.warning('请输入正文内容')
    return
  }
  if (editForm.title.length > editTitleMax.value || editForm.content.length > editContentMax.value) {
    ElMessage.warning('内容超出字数上限，请删减后再保存')
    return
  }
  if (editForm.category === 'review' && !editForm.contestId) {
    ElMessage.warning('复盘帖必须关联一场比赛')
    return
  }
  editSubmitting.value = true
  try {
    await updateDiscussion(detail.value.id, {
      title: editForm.title.trim(),
      content: editForm.content,
      category: editForm.category,
      // 传 0 表示解除关联（null 会被后端视为“不修改”）
      problemId: editForm.problemId ?? 0,
      contestId: editForm.contestId ?? 0,
    })
    await load()
    ElMessage.success('已保存')
    editVisible.value = false
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    editSubmitting.value = false
  }
}

// ---- 删除帖子 ----
async function removePost() {
  if (communityReadOnly.value || !detail.value) return
  try {
    await ElMessageBox.confirm('确定删除这篇讨论吗？删除后不可恢复。', '删除确认', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteDiscussion(detail.value.id)
    ElMessage.success('已删除')
    router.push('/discussions')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

// ---- 版主操作 ----
async function moderate(patch: { pinned?: boolean; featured?: boolean; locked?: boolean }) {
  if (!detail.value) return
  try {
    await moderateDiscussion(detail.value.id, patch)
    await load()
    ElMessage.success('操作成功')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

const togglePin = () => moderate({ pinned: !detail.value?.pinned })
const toggleFeatured = () => moderate({ featured: !detail.value?.featured })
const toggleLocked = () => moderate({ locked: !detail.value?.locked })

// ---- 回复 ----
const replyContent = ref('')
const replySubmitting = ref(false)
/** 当前「回复某条回复」的目标；为空则回复主楼 */
const replyTarget = ref<DiscussionReplyVO | null>(null)
const highlightedReplyId = ref<number | null>(null)
let highlightTimer: ReturnType<typeof setTimeout> | undefined

/** 点击某条回复的「回复」：打开弹窗输入（不滚动到底部，避免翻过长列表） */
const replyDialogVisible = ref(false)

function startReply(r: DiscussionReplyVO) {
  replyTarget.value = r
  replyContent.value = ''
  replyDialogVisible.value = true
}

function closeReplyDialog() {
  replyDialogVisible.value = false
  replyTarget.value = null
  replyContent.value = ''
}

function cancelReply() {
  replyTarget.value = null
}

/** 点击引用条：滚动定位到被引用的原回复并短暂高亮 */
function scrollToReply(parentId?: number | null) {
  if (parentId == null) return
  const el = document.getElementById('reply-' + parentId)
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
    const created = await createDiscussionReply(detail.value.id, {
      content: replyContent.value,
      parentId: replyTarget.value?.id ?? null,
    })
    replyContent.value = ''
    replyTarget.value = null
    replyDialogVisible.value = false
    // 命中审核的内容默认隐藏，只作者可见；给出明确提示避免重复发送
    if (created && (created as any).pendingReview) {
      ElMessage({
        type: 'warning',
        duration: 8000,
        showClose: true,
        dangerouslyUseHTMLString: false,
        message: '回复已提交审核，目前仅你自己可见。请勿重复发送。',
        offset: 60,
      })
    } else {
      ElMessage.success('回复成功')
    }
    await load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    replySubmitting.value = false
  }
}

function canManageReply(r: DiscussionReplyVO) {
  return canModerate.value || r.authorId === userStore.userInfo?.id
}

async function removeReply(r: DiscussionReplyVO) {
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
    await deleteDiscussionReply(detail.value.id, r.id)
    ElMessage.success('已删除')
    await load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

// ---- 编辑回复 ----
const replyEditVisible = ref(false)
const replyEditSubmitting = ref(false)
const replyEditTarget = ref<DiscussionReplyVO | null>(null)
const replyEditContent = ref('')
const replyEditOver = computed(() => replyEditContent.value.length > replyMax.value)

function openReplyEdit(r: DiscussionReplyVO) {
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
    await updateDiscussionReply(detail.value.id, replyEditTarget.value.id, {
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

function isLoggedIn() {
  return userStore.isLoggedIn
}

// ---- 历史版本 ----
const versionDialogRef = ref<InstanceType<typeof ContentVersionDialog> | null>(null)
const versionSource = ref<VersionSource | null>(null)

function openPostHistory() {
  const d = detail.value
  if (!d) return
  versionSource.value = {
    title: `帖子「${d.title}」历史版本`,
    currentContent: d.content,
    canRollback: canModerate.value && !communityReadOnly.value,
    list: () => listDiscussionVersions(d.id),
    one: (v) => getDiscussionVersion(d.id, v),
    rollback: (v) => rollbackDiscussion(d.id, v),
  }
  versionDialogRef.value?.open()
}

function openReplyHistory(r: DiscussionReplyVO, floor: string) {
  const d = detail.value
  if (!d) return
  versionSource.value = {
    title: `#${floor} 楼回复历史版本`,
    currentContent: r.content,
    canRollback: canModerate.value && !communityReadOnly.value,
    list: () => listReplyVersions(d.id, r.id),
    one: (v) => getReplyVersion(d.id, r.id, v),
    rollback: (v) => rollbackReply(d.id, r.id, v),
  }
  versionDialogRef.value?.open()
}

// ---- 举报 ----
const reportVisible = ref(false)
const reportSubmitting = ref(false)
const reportTargetType = ref<ReportTargetType>('discussion')
const reportTargetId = ref<number>(0)
const reportTargetLabel = ref('')
const reportReason = ref('')

function openReport(type: ReportTargetType, id: number, label: string) {
  reportTargetType.value = type
  reportTargetId.value = id
  reportTargetLabel.value = label
  reportReason.value = ''
  reportVisible.value = true
}

async function submitReport() {
  if (!reportReason.value.trim()) {
    ElMessage.warning('请填写举报原因')
    return
  }
  if (reportReason.value.length > reportReasonMax.value) {
    ElMessage.warning('举报原因超出字数上限，请删减后再提交')
    return
  }
  reportSubmitting.value = true
  try {
    const res = await createReport({
      targetType: reportTargetType.value,
      targetId: reportTargetId.value,
      reason: reportReason.value.trim(),
    })
    if (res?.duplicated) {
      ElMessage.info('您已举报过该内容，我们会尽快处理')
    } else {
      ElMessage.success('举报已提交，感谢反馈')
    }
    reportVisible.value = false
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    reportSubmitting.value = false
  }
}

watch(() => route.query, load)
onMounted(load)

// 动态页面标题
watchEffect(() => {
  const d = detail.value
  if (d) {
    document.title = `${d.title} · 讨论 · OJTime`
  }
})
</script>

<template>
  <div v-loading="loading" class="discussion-detail">
    <el-button class="detail-back-btn" text :icon="ArrowLeft" @click="goBack">
      返回讨论列表
    </el-button>

    <el-card v-if="detail" shadow="never" class="post-card">
      <div class="post-head">
        <div class="badges">
          <el-tag v-if="detail.pinned" size="small" type="danger" effect="dark">置顶</el-tag>
          <el-tag v-if="detail.featured" size="small" type="warning" effect="light">精华</el-tag>
          <el-tag v-if="detail.locked" size="small" type="info" effect="dark">已锁定</el-tag>
          <el-tag size="small" :type="categoryTag(detail.category)" effect="plain">
            {{ categoryLabel(detail.category) }}
          </el-tag>
        </div>
        <div class="post-title-row">
          <h1 class="post-title">{{ detail.title }}</h1>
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
        <div class="post-meta">
          <UserName class="author" :user-id="detail.authorId" :name="detail.authorName" message />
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
          <template v-if="detail.contestId">
            <span class="sep">·</span>
            <router-link :to="`/contests/${detail.contestId}`" class="prob-link">
              {{ contestTagText }}
            </router-link>
          </template>
        </div>

        <div class="post-actions">
          <template v-if="!communityReadOnly && (isAuthor || canModerate)">
            <el-button size="small" :icon="EditPen" @click="openEdit">编辑</el-button>
            <el-button size="small" type="danger" plain :icon="Delete" @click="removePost">
              删除
            </el-button>
          </template>
          <el-button size="small" plain :icon="Clock" @click="openPostHistory">历史版本</el-button>
          <template v-if="canModerate">
            <el-divider direction="vertical" />
            <el-button
              size="small"
              :type="detail.pinned ? 'danger' : 'default'"
              :icon="Top"
              @click="togglePin"
            >
              {{ detail.pinned ? '取消置顶' : '置顶' }}
            </el-button>
            <el-button
              size="small"
              :type="detail.featured ? 'warning' : 'default'"
              :icon="Star"
              @click="toggleFeatured"
            >
              {{ detail.featured ? '取消精华' : '精华' }}
            </el-button>
            <el-button size="small" :icon="Lock" @click="toggleLocked">
              {{ detail.locked ? '解锁' : '锁定' }}
            </el-button>
          </template>
          <el-divider v-if="isLoggedIn()" direction="vertical" />
          <el-button
            v-if="isLoggedIn()"
            size="small"
            plain
            :icon="Warning"
            @click="openReport('discussion', detail.id, '帖子「' + detail.title + '」')"
          >
            举报
          </el-button>
        </div>
      </div>

      <el-divider />

      <MarkdownView :content="detail.content" />
    </el-card>

    <!-- 回复列表 -->
    <el-card v-if="detail" shadow="never" class="reply-card">
      <div class="reply-head">
        <span class="reply-count">回复</span>
        <span class="oj-num reply-num">{{ detail.total ?? detail.replies.length }}</span>
        <el-radio-group v-model="state.desc" class="reply-order" size="small" aria-label="楼层顺序">
          <el-radio-button :value="false">正序</el-radio-button>
          <el-radio-button :value="true">倒序</el-radio-button>
        </el-radio-group>
      </div>

      <ListPager top v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="detail.total ?? 0" />
      <div v-if="detail.replies.length === 0" class="reply-empty">还没有回复，来抢沙发～</div>

      <div
        v-for="row in replyRows"
        :key="row.reply.id"
        :id="'reply-' + row.reply.id"
        class="reply-item"
        :class="{
          'reply-item-highlight': row.reply.id === highlightedReplyId,
          'reply-item-child': row.depth > 0,
          'reply-item-pending': row.reply.reviewStatus === 'pending',
          'reply-item-rejected': row.reply.reviewStatus === 'rejected',
        }"
      >
        <div class="reply-side">
          <span class="floor oj-num">#{{ row.floor }}</span>
        </div>
        <div
          v-if="(row.reply as unknown as { deletedPlaceholder?: boolean }).deletedPlaceholder"
          class="reply-body reply-body-deleted"
        >
          <span class="reply-deleted-text">该回复已删除</span>
        </div>
        <div v-else class="reply-body">
          <el-alert
            v-if="row.reply.reviewStatus === 'pending'"
            type="warning"
            :closable="false"
            show-icon
            class="reply-review-alert"
            title="该回复正在审核中，目前仅你自己可见"
          />
          <el-alert
            v-else-if="row.reply.reviewStatus === 'rejected'"
            type="error"
            :closable="false"
            show-icon
            class="reply-review-alert"
            title="该回复未通过审核，目前仅你自己可见"
          />
          <div class="reply-meta">
            <UserName class="author" :user-id="row.reply.authorId" :name="row.reply.authorName" message />
            <span class="sep">·</span>
            <span>{{ formatDateTime(row.reply.createdAt) }}</span>
            <span class="reply-actions">
              <el-button
                v-if="canPost && !detail.locked"
                text
                size="small"
                :icon="ChatDotRound"
                @click="startReply(row.reply)"
              >
                回复
              </el-button>
              <el-button
                v-if="isLoggedIn()"
                text
                size="small"
                :icon="Warning"
                @click="openReport('reply', row.reply.id, '#' + row.floor + ' 楼回复')"
              >
                举报
              </el-button>
              <el-button
                v-if="!communityReadOnly && canManageReply(row.reply)"
                text
                size="small"
                :icon="EditPen"
                @click="openReplyEdit(row.reply)"
              >
                编辑
              </el-button>
              <el-button
                v-if="canManageReply(row.reply)"
                text
                size="small"
                :icon="Clock"
                @click="openReplyHistory(row.reply, row.floor)"
              >
                历史
              </el-button>
              <el-button
                v-if="!communityReadOnly && canManageReply(row.reply)"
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
            <template v-if="row.reply.parentDeleted">
              <span class="quote-deleted">原回复已删除</span>
            </template>
            <template v-else-if="row.reply.parentAuthorName">
              <span class="quote-verb">回复</span>
              <span class="quote-author">@<UserName :user-id="row.reply.parentAuthorId" :name="row.reply.parentAuthorName" plain /></span>
            </template>
            <span v-else class="quote-deleted">原回复已删除</span>
          </div>
          <MarkdownView :content="row.reply.content" />
        </div>
      </div>

      <ListPager v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="detail.total ?? 0" />
    </el-card>

    <!-- 回复框 -->
    <el-card v-if="detail" shadow="never" class="reply-box-card">
      <template v-if="canPost">
        <template v-if="detail.locked">
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="该帖已锁定，暂不可回复"
          />
        </template>
        <template v-else>
          <div v-if="replyTarget" class="reply-target-bar">
            <span class="reply-target-text">
              正在回复 <span class="quote-author">@<UserName :user-id="replyTarget.authorId" :name="replyTarget.authorName" plain /></span>
            </span>
            <el-button text size="small" @click="cancelReply">取消</el-button>
          </div>
          <div class="reply-box-title">发表回复</div>
          <MarkdownEditor v-model="replyContent" placeholder="支持 Markdown 与 $LaTeX$ 公式" :rows="8" :maxlength="replyMax" />
          <div class="reply-box-actions">
            <el-button type="primary" :loading="replySubmitting" :disabled="replyOver" @click="submitReply">
              提交回复
            </el-button>
          </div>
        </template>
      </template>
      <el-alert
        v-else
        type="info"
        :closable="false"
        show-icon
        :title="communityReadOnly ? '本班题解与讨论已设为只读' : '登录后可参与回复'"
      />
    </el-card>


    <el-card v-else-if="!loading" shadow="never" class="post-card">
      <el-empty description="讨论不存在或已删除" />
    </el-card>

    <!-- 引用回复弹窗（楼中楼：点某条回复的「回复」时弹出，不滚动页面） -->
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

    <!-- 编辑弹窗 -->
    <el-dialog v-if="!communityReadOnly" v-model="editVisible" title="编辑讨论" width="960px" top="6vh" destroy-on-close>
      <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-width="72px">
        <el-form-item label="标题" prop="title">
          <el-input v-model="editForm.title" :maxlength="editTitleMax" show-word-limit />
        </el-form-item>
        <el-form-item label="分类">
          <el-radio-group v-model="editForm.category">
            <el-radio-button
              v-for="c in DISCUSSION_CATEGORIES"
              :key="c.value"
              :value="c.value"
            >
              {{ c.label }}
            </el-radio-button>
          </el-radio-group>
        </el-form-item>
        <DiscussionBindingSelect
          v-model:problem-id="editForm.problemId"
          v-model:contest-id="editForm.contestId"
          :category="editForm.category"
          :problem-label="editProblemLabel"
          :contest-label="editContestLabel"
        />
        <el-form-item label="正文">
          <MarkdownEditor v-model="editForm.content" :rows="12" :maxlength="editContentMax" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="editSubmitting" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 举报弹窗 -->
    <el-dialog v-model="reportVisible" title="举报内容" width="440px" destroy-on-close>
      <p class="report-target">举报对象：{{ reportTargetLabel }}</p>
      <el-input
        v-model="reportReason"
        type="textarea"
        :rows="4"
        :maxlength="reportReasonMax"
        show-word-limit
        placeholder="请填写举报原因（必填）"
      />
      <template #footer>
        <el-button @click="reportVisible = false">取消</el-button>
        <el-button type="danger" :loading="reportSubmitting" @click="submitReport">提交举报</el-button>
      </template>
    </el-dialog>

    <!-- 历史版本 -->
    <ContentVersionDialog ref="versionDialogRef" :source="versionSource" @rolled-back="load" />
  </div>
</template>

<style scoped>
.discussion-detail {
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

.post-card {
  margin-top: 16px;
}

.badges {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.post-title {
  margin: 0;
  font-family: var(--oj-font-serif);
  font-size: 25px;
  font-weight: 700;
  line-height: 1.35;
  color: var(--oj-text);
}

.post-title-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}
.post-title-row .post-title {
  flex: 1;
  min-width: 0;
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
.like-btn .like-ico {
  font-size: 18px;
  line-height: 1;
}
.like-btn.liked .like-ico {
  animation: like-pop 0.3s ease;
}
@keyframes like-pop {
  0% { transform: scale(1); }
  50% { transform: scale(1.35); }
  100% { transform: scale(1); }
}

.post-meta {
  margin-top: 12px;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.post-meta .author {
  color: var(--oj-accent);
}

.post-meta .sep {
  margin: 0 8px;
}

.prob-link {
  color: var(--oj-accent);
  text-decoration: none;
}

.post-actions {
  margin-top: 16px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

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

.reply-order { margin-left: auto; }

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

/* 子回复（楼中楼）：缩进一层 + 左侧竖线表示层级 */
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

/* 引用回复条（楼中楼） */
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
.reply-quote .quote-excerpt {
  color: var(--oj-text-secondary);
  word-break: break-word;
}
.reply-quote .quote-deleted {
  color: var(--oj-text-muted);
  font-style: italic;
}

/* 已删除楼层的占位（子回复仍保留在其下方） */
.reply-body-deleted {
  padding: 2px 0 4px;
}
.reply-deleted-text {
  font-size: 13px;
  color: var(--oj-text-muted);
  font-style: italic;
}

/* 被引用原回复的短暂高亮 */
.reply-item-highlight {
  background: color-mix(in srgb, var(--oj-accent) 10%, transparent);
  border-radius: 6px;
  animation: reply-flash 1.6s ease;
}
@keyframes reply-flash {
  0% { background: color-mix(in srgb, var(--oj-accent) 22%, transparent); }
  100% { background: color-mix(in srgb, var(--oj-accent) 10%, transparent); }
}

/* 回复框「正在回复 @某人」提示条 */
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

.reply-del {
  margin-left: auto;
}

.reply-actions {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 4px;
}

.report-target {
  margin: 0 0 12px;
  font-size: 13px;
  color: var(--oj-text-secondary);
  word-break: break-word;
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

.reply-item-pending,
.reply-item-rejected {
  opacity: 0.85;
}
.reply-review-alert {
  margin-bottom: 8px;
}
</style>
