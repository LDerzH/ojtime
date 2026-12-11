<script setup lang="ts">
import UserName from '@/components/UserName.vue'
/**
 * 统一待办工作台（信息架构重构一期，路由 /admin/review-todo）。
 *
 * 把四类分散审核聚合成一个「等我处理」队列：
 * - 内容复审 reply-reviews（discuss.moderate）：approve / reject
 * - 私信复审 pm-reviews（discuss.moderate）：approve / reject
 * - 头像审核 avatars（查看 user.view；下架/恢复 user.manage）
 * - 举报处理 reports（content.moderate）：handle(delete/ignore)
 *
 * 纯聚合页：不新建任何数据表或状态，全部调用现成处置接口；
 * 各 Tab 按权限点独立显隐，处置后实时移出队列并刷新顶部计数。
 */
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { formatDateTime } from '@/utils/format'
import RLink from '@/components/RLink.vue'
import {
  fetchReplyReviews,
  fetchPmReviews,
  fetchAvatars,
  fetchReports,
  approveReply,
  rejectReply,
  approvePm,
  rejectPm,
  rejectAvatarByUser,
  restoreAvatarByUser,
  handleReportById,
  fetchReviewTodoCounts,
  type ReplyReviewItem,
  type PmReviewItem,
  type AdminAvatarItem,
  type ReportVO,
} from '@/api/reviewTodo'

const userStore = useUserStore()

// ---------------- 权限与 Tab 显隐 ----------------
const canReply = computed(() => userStore.can('discuss.moderate'))
const canPm = computed(() => userStore.can('discuss.moderate'))
const canAvatar = computed(() => userStore.can('user.view'))
/** 头像下架/恢复需 user.manage；仅持 user.view 时只看不能处置 */
const canAvatarWrite = computed(() => userStore.can('user.manage'))
const canReport = computed(() => userStore.can('content.moderate'))

type TodoTab = 'reply' | 'pm' | 'avatar' | 'report'

const availableTabs = computed<TodoTab[]>(() => {
  const arr: TodoTab[] = []
  if (canReply.value) arr.push('reply')
  if (canPm.value) arr.push('pm')
  if (canAvatar.value) arr.push('avatar')
  if (canReport.value) arr.push('report')
  return arr
})

const activeTab = ref<TodoTab>('reply')

function ensureActiveTab() {
  if (!availableTabs.value.includes(activeTab.value)) {
    activeTab.value = availableTabs.value[0] ?? 'reply'
  }
}

// ---------------- 顶部计数 ----------------
const counts = ref({ reply: 0, pm: 0, avatar: 0, report: 0 })
const countsLoading = ref(false)

async function loadCounts() {
  countsLoading.value = true
  try {
    counts.value = await fetchReviewTodoCounts({
      reply: canReply.value,
      pm: canPm.value,
      avatar: canAvatar.value,
      report: canReport.value,
    })
  } finally {
    countsLoading.value = false
  }
}

/** 复审类状态筛选（后端 ReplyReviewService / PmAuditService 真实取值：pending / approved / rejected / all） */
type ReviewStatusFilter = 'pending' | 'approved' | 'rejected' | 'all'

const STATUS_OPTIONS: { value: ReviewStatusFilter; label: string }[] = [
  { value: 'pending', label: '待处理' },
  { value: 'approved', label: '已通过' },
  { value: 'rejected', label: '已拒绝' },
  { value: 'all', label: '全部' },
]

/** 单条记录的最终状态文案（reviewStatus 真实取值见后端 DiscussionReply/Message.reviewStatus） */
function reviewStatusText(s: string | null | undefined): string {
  if (s === 'pending') return '待处理'
  if (s === 'approved') return '已通过'
  if (s === 'rejected') return '已拒绝'
  return s || '—'
}

function reviewStatusTagType(s: string | null | undefined): 'warning' | 'success' | 'danger' | 'info' {
  if (s === 'pending') return 'warning'
  if (s === 'approved') return 'success'
  if (s === 'rejected') return 'danger'
  return 'info'
}

// ---------------- 内容复审 ----------------
const replyLoading = ref(false)
const replyItems = ref<ReplyReviewItem[]>([])
const replyPage = ref(1)
const replyTotal = ref(0)
const replySize = 10
/** 默认只看待处理，与工作台语义一致 */
const replyStatus = ref<ReviewStatusFilter>('pending')

function onReplyStatusChange() {
  replyPage.value = 1
  loadReply()
}

async function loadReply() {
  if (!canReply.value) return
  replyLoading.value = true
  try {
    const p = await fetchReplyReviews({ status: replyStatus.value, page: replyPage.value, size: replySize })
    replyItems.value = p.items ?? []
    replyTotal.value = p.total ?? 0
  } catch {
    // 拦截器已统一提示
  } finally {
    replyLoading.value = false
  }
}

/** 当前页是否还有「待处理」行：决定操作列表头文案（非待处理行只展示处理结果） */
const replyHasPending = computed(() => replyItems.value.some((r) => r.reviewStatus === 'pending'))

async function doApproveReply(row: ReplyReviewItem) {
  try {
    await approveReply(row.id)
    ElMessage.success('已通过，内容对外显示')
    await loadReply()
    await loadCounts()
  } catch {
    /* 拦截器已提示 */
  }
}

async function doRejectReply(row: ReplyReviewItem) {
  try {
    await ElMessageBox.confirm('驳回后该内容保持隐藏，确定驳回？', '内容复审', {
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await rejectReply(row.id)
    ElMessage.success('已驳回')
    await loadReply()
    await loadCounts()
  } catch {
    /* 拦截器已提示 */
  }
}

// ---------------- 私信复审 ----------------
const pmLoading = ref(false)
const pmItems = ref<PmReviewItem[]>([])
const pmPage = ref(1)
const pmTotal = ref(0)
const pmSize = 10
const pmStatus = ref<ReviewStatusFilter>('pending')

function onPmStatusChange() {
  pmPage.value = 1
  loadPm()
}

async function loadPm() {
  if (!canPm.value) return
  pmLoading.value = true
  try {
    const p = await fetchPmReviews({ status: pmStatus.value, page: pmPage.value, size: pmSize })
    pmItems.value = p.items ?? []
    pmTotal.value = p.total ?? 0
  } catch {
    /* 拦截器已提示 */
  } finally {
    pmLoading.value = false
  }
}

const pmHasPending = computed(() => pmItems.value.some((r) => r.reviewStatus === 'pending'))

async function doApprovePm(row: PmReviewItem) {
  try {
    await approvePm(row.id)
    ElMessage.success('已通过，私信正常投递')
    await loadPm()
    await loadCounts()
  } catch {
    /* 拦截器已提示 */
  }
}

async function doRejectPm(row: PmReviewItem) {
  try {
    await ElMessageBox.confirm('驳回后收件人将看不到这条私信，确定驳回？', '私信复审', {
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await rejectPm(row.id)
    ElMessage.success('已驳回')
    await loadPm()
    await loadCounts()
  } catch {
    /* 拦截器已提示 */
  }
}

// ---------------- 头像审核 ----------------
const avatarLoading = ref(false)
const avatarItems = ref<AdminAvatarItem[]>([])
const avatarPage = ref(1)
const avatarTotal = ref(0)
const avatarSize = 12
/** 后端 AdminAvatarController 的 status 取值：all（默认）/ visible / rejected */
const avatarStatus = ref<'all' | 'visible' | 'rejected'>('visible')

async function loadAvatar() {
  if (!canAvatar.value) return
  avatarLoading.value = true
  try {
    const p = await fetchAvatars({ status: avatarStatus.value, page: avatarPage.value, size: avatarSize })
    avatarItems.value = p.items ?? []
    avatarTotal.value = p.total ?? 0
  } catch {
    /* 拦截器已提示 */
  } finally {
    avatarLoading.value = false
  }
}

async function doRejectAvatar(row: AdminAvatarItem) {
  let reason = ''
  try {
    const r = await ElMessageBox.prompt('请填写下架原因（可留空）：', '下架头像', {
      confirmButtonText: '下架',
      cancelButtonText: '取消',
      inputType: 'text',
      inputValue: '',
    })
    reason = (r.value || '').trim()
  } catch {
    return
  }
  try {
    await rejectAvatarByUser(row.userId, reason || undefined)
    ElMessage.success('头像已下架')
    await loadAvatar()
    await loadCounts()
  } catch {
    /* 拦截器已提示 */
  }
}

async function doRestoreAvatar(row: AdminAvatarItem) {
  try {
    await ElMessageBox.confirm(`恢复显示「${row.username}」的头像？`, '恢复头像', {
      confirmButtonText: '恢复',
      cancelButtonText: '取消',
      type: 'info',
    })
  } catch {
    return
  }
  try {
    await restoreAvatarByUser(row.userId)
    ElMessage.success('已恢复显示')
    await loadAvatar()
    await loadCounts()
  } catch {
    /* 拦截器已提示 */
  }
}

// ---------------- 举报处理 ----------------
/** 后端 ReportService.adminList 只支持单状态过滤：pending / resolved / ignored（不传=全部） */
type ReportFilter = 'pending' | 'handled' | 'all'
const reportLoading = ref(false)
const reportItems = ref<ReportVO[]>([])
const reportFilter = ref<ReportFilter>('pending')

const reportStatusText: Record<string, string> = {
  pending: '待处理',
  resolved: '已删除',
  ignored: '已忽略',
}

const reportStatusTagType: Record<string, 'warning' | 'success' | 'danger' | 'info'> = {
  pending: 'warning',
  resolved: 'success',
  ignored: 'info',
}

function onReportFilterChange() {
  loadReport()
}

async function loadReport() {
  if (!canReport.value) return
  reportLoading.value = true
  try {
    if (reportFilter.value === 'pending') {
      reportItems.value = await fetchReports('pending')
    } else if (reportFilter.value === 'handled') {
      // 后端无「已处理」聚合状态，「已处理」= resolved + ignored 两次查询前端合并
      const [resolved, ignored] = await Promise.all([
        fetchReports('resolved'),
        fetchReports('ignored'),
      ])
      reportItems.value = [...(resolved ?? []), ...(ignored ?? [])].sort((a, b) =>
        String(b.createdAt ?? '').localeCompare(String(a.createdAt ?? '')),
      )
    } else {
      reportItems.value = await fetchReports()
    }
  } catch {
    reportItems.value = []
  } finally {
    reportLoading.value = false
  }
}

const reportHasPending = computed(() => reportItems.value.some((r) => r.status === 'pending'))

function targetTypeText(t: ReportVO['targetType']): string {
  if (t === 'discussion') return '讨论'
  if (t === 'pm') return '私信'
  return '回复'
}

async function doHandleReport(row: ReportVO, action: 'delete' | 'ignore') {
  const isDelete = action === 'delete'
  try {
    await ElMessageBox.confirm(
      isDelete ? `确定删除该${targetTypeText(row.targetType)}内容吗？删除后不再展示。` : '确定忽略这条举报吗？',
      isDelete ? '删除内容' : '忽略举报',
      {
        confirmButtonText: isDelete ? '删除' : '忽略',
        cancelButtonText: '取消',
        type: isDelete ? 'warning' : 'info',
      },
    )
  } catch {
    return
  }
  try {
    await handleReportById(row.id, { action })
    ElMessage.success(isDelete ? '已删除被举报内容' : '已忽略举报')
    await loadReport()
    await loadCounts()
  } catch {
    /* 拦截器已提示 */
  }
}

// ---------------- Tab 切换懒加载 ----------------
const loadedTabs = new Set<TodoTab>()

function onTabChange(name: TodoTab) {
  activeTab.value = name
  if (loadedTabs.has(name)) return
  loadedTabs.add(name)
  if (name === 'reply') loadReply()
  else if (name === 'pm') loadPm()
  else if (name === 'avatar') loadAvatar()
  else if (name === 'report') loadReport()
}

function fmt(s: string | null | undefined): string {
  return formatDateTime(s)
}

onMounted(async () => {
  ensureActiveTab()
  await loadCounts()
  if (availableTabs.value.length) {
    onTabChange(activeTab.value)
  }
})
</script>

<template>
  <div class="review-todo">
    <div class="page-head">
      <div class="oj-eyebrow">review.todo</div>
      <h1 class="page-title">统一待办工作台</h1>
      <p class="page-sub">内容复审、私信复审、头像审核、举报处理四类待办聚合处理；处置后实时移出队列。</p>
    </div>

    <!-- 顶部数量徽标 -->
    <div v-loading="countsLoading" class="count-bar">
      <div v-if="canReply" class="count-chip" :class="{ active: activeTab === 'reply' }" @click="activeTab = 'reply'; onTabChange('reply')">
        <span class="count-num">{{ counts.reply }}</span>
        <span class="count-label">内容复审</span>
      </div>
      <div v-if="canPm" class="count-chip" :class="{ active: activeTab === 'pm' }" @click="activeTab = 'pm'; onTabChange('pm')">
        <span class="count-num">{{ counts.pm }}</span>
        <span class="count-label">私信复审</span>
      </div>
      <div v-if="canAvatar" class="count-chip" :class="{ active: activeTab === 'avatar' }" @click="activeTab = 'avatar'; onTabChange('avatar')">
        <span class="count-num">{{ counts.avatar }}</span>
        <span class="count-label">头像待检查</span>
      </div>
      <div v-if="canReport" class="count-chip" :class="{ active: activeTab === 'report' }" @click="activeTab = 'report'; onTabChange('report')">
        <span class="count-num">{{ counts.report }}</span>
        <span class="count-label">举报待处理</span>
      </div>
    </div>

    <el-empty v-if="!availableTabs.length" description="你没有审核相关权限" />

    <el-tabs v-else :model-value="activeTab" class="todo-tabs" @tab-change="(n) => onTabChange(n as TodoTab)">
      <!-- 内容复审 -->
      <el-tab-pane v-if="canReply" label="内容复审" name="reply">
        <div class="todo-toolbar">
          <el-radio-group v-model="replyStatus" size="small" @change="onReplyStatusChange">
            <el-radio-button v-for="o in STATUS_OPTIONS" :key="o.value" :value="o.value">{{ o.label }}</el-radio-button>
          </el-radio-group>
        </div>
        <el-table v-loading="replyLoading" :data="replyItems" stripe>
          <el-table-column label="当事人" width="140">
            <template #default="{ row }">
              <span v-if="row.authorId">
                <UserName :user-id="row.authorId" :name="row.authorName || `用户#${row.authorId}`" plain />
              </span>
              <span v-else>—</span>
            </template>
          </el-table-column>
          <el-table-column label="内容摘要" min-width="260">
            <template #default="{ row }">
              <div class="snippet">{{ row.content }}</div>
              <RLink v-if="row.discussionId" :to="`/discussions/${row.discussionId}`" class="text-link sub-link">查看讨论 →</RLink>
            </template>
          </el-table-column>
          <el-table-column label="AI 复审" min-width="200">
            <template #default="{ row }">
              <el-tag v-if="row.aiReviewAllow === true" size="small" type="success">建议放出</el-tag>
              <el-tag v-else-if="row.aiReviewAllow === false" size="small" type="danger">建议隐藏</el-tag>
              <el-tag v-else size="small" type="info">无结论</el-tag>
              <div v-if="row.aiReviewReason" class="ai-reason">{{ row.aiReviewReason }}</div>
            </template>
          </el-table-column>
          <el-table-column label="命中时间" width="170">
            <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column :label="replyStatus === 'pending' || replyHasPending ? '操作' : '处理结果'" width="170" fixed="right">
            <template #default="{ row }">
              <template v-if="row.reviewStatus === 'pending'">
                <el-button size="small" type="success" @click="doApproveReply(row)">通过</el-button>
                <el-button size="small" type="danger" @click="doRejectReply(row)">驳回</el-button>
              </template>
              <template v-else>
                <el-tag size="small" :type="reviewStatusTagType(row.reviewStatus)">
                  {{ reviewStatusText(row.reviewStatus) }}
                </el-tag>
                <div v-if="row.reviewedAt" class="ai-reason">{{ fmt(row.reviewedAt) }}</div>
              </template>
            </template>
          </el-table-column>
        </el-table>
        <div class="pager">
          <el-pagination
            v-model:current-page="replyPage" :page-size="replySize" :total="replyTotal"
            layout="total, prev, pager, next" @current-change="loadReply"
          />
        </div>
      </el-tab-pane>

      <!-- 私信复审 -->
      <el-tab-pane v-if="canPm" label="私信复审" name="pm">
        <div class="todo-toolbar">
          <el-radio-group v-model="pmStatus" size="small" @change="onPmStatusChange">
            <el-radio-button v-for="o in STATUS_OPTIONS" :key="o.value" :value="o.value">{{ o.label }}</el-radio-button>
          </el-radio-group>
        </div>
        <el-table v-loading="pmLoading" :data="pmItems" stripe>
          <el-table-column label="发件人" width="140">
            <template #default="{ row }">
              <span v-if="row.fromId">
                <UserName :user-id="row.fromId" :name="row.fromName || `用户#${row.fromId}`" plain />
              </span>
              <span v-else>—</span>
            </template>
          </el-table-column>
          <el-table-column label="收件人" width="140">
            <template #default="{ row }">
              <span v-if="row.toId">
                <UserName :user-id="row.toId" :name="row.toName || `用户#${row.toId}`" plain />
              </span>
              <span v-else>—</span>
            </template>
          </el-table-column>
          <el-table-column label="私信内容" min-width="240">
            <template #default="{ row }">
              <div class="snippet">{{ row.content || '（文件/无文本）' }}</div>
              <div v-if="row.fileName" class="ai-reason">附件：{{ row.fileName }}</div>
            </template>
          </el-table-column>
          <el-table-column label="AI 复审" min-width="180">
            <template #default="{ row }">
              <el-tag v-if="row.aiReviewAllow === true" size="small" type="success">建议投递</el-tag>
              <el-tag v-else-if="row.aiReviewAllow === false" size="small" type="danger">建议拦截</el-tag>
              <el-tag v-else size="small" type="info">无结论</el-tag>
              <div v-if="row.aiReviewReason" class="ai-reason">{{ row.aiReviewReason }}</div>
            </template>
          </el-table-column>
          <el-table-column label="命中时间" width="170">
            <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column :label="pmStatus === 'pending' || pmHasPending ? '操作' : '处理结果'" width="170" fixed="right">
            <template #default="{ row }">
              <template v-if="row.reviewStatus === 'pending'">
                <el-button size="small" type="success" @click="doApprovePm(row)">通过</el-button>
                <el-button size="small" type="danger" @click="doRejectPm(row)">驳回</el-button>
              </template>
              <template v-else>
                <el-tag size="small" :type="reviewStatusTagType(row.reviewStatus)">
                  {{ reviewStatusText(row.reviewStatus) }}
                </el-tag>
                <div v-if="row.reviewedAt" class="ai-reason">{{ fmt(row.reviewedAt) }}</div>
              </template>
            </template>
          </el-table-column>
        </el-table>
        <div class="pager">
          <el-pagination
            v-model:current-page="pmPage" :page-size="pmSize" :total="pmTotal"
            layout="total, prev, pager, next" @current-change="loadPm"
          />
        </div>
      </el-tab-pane>

      <!-- 头像审核 -->
      <el-tab-pane v-if="canAvatar" label="头像审核" name="avatar">
        <div class="avatar-toolbar">
          <el-radio-group v-model="avatarStatus" @change="() => { avatarPage = 1; loadAvatar() }">
            <el-radio-button value="visible">待检查（正常显示中）</el-radio-button>
            <el-radio-button value="rejected">已下架</el-radio-button>
            <el-radio-button value="all">全部</el-radio-button>
          </el-radio-group>
          <span v-if="!canAvatarWrite" class="perm-hint">你只有查看权限，下架/恢复需 user.manage 权限</span>
        </div>
        <div v-loading="avatarLoading" class="avatar-grid">
          <div v-for="row in avatarItems" :key="row.userId" class="avatar-card">
            <el-avatar :src="row.avatarUrl || undefined" :size="64" class="avatar-img">
              {{ (row.username || '?').slice(0, 1) }}
            </el-avatar>
            <div class="avatar-meta">
              <span>
                <UserName :user-id="row.userId" :name="row.username" plain />
              </span>
              <div class="avatar-realname"><UserName :user-id="row.userId" :name="row.realname || '—'" plain /></div>
              <el-tag v-if="row.rejected" size="small" type="danger">已下架{{ row.rejectReason ? `：${row.rejectReason}` : '' }}</el-tag>
            </div>
            <div class="avatar-actions">
              <template v-if="canAvatarWrite">
                <el-button v-if="!row.rejected" size="small" type="danger" @click="doRejectAvatar(row)">下架</el-button>
                <el-button v-else size="small" type="success" @click="doRestoreAvatar(row)">恢复</el-button>
              </template>
              <span v-else class="perm-hint">无处置权限</span>
            </div>
          </div>
          <el-empty v-if="!avatarLoading && !avatarItems.length" description="暂无头像" />
        </div>
        <div class="pager">
          <el-pagination
            v-model:current-page="avatarPage" :page-size="avatarSize" :total="avatarTotal"
            layout="total, prev, pager, next" @current-change="loadAvatar"
          />
        </div>
      </el-tab-pane>

      <!-- 举报处理 -->
      <el-tab-pane v-if="canReport" label="举报处理" name="report">
        <div class="todo-toolbar">
          <el-radio-group v-model="reportFilter" size="small" @change="onReportFilterChange">
            <el-radio-button value="pending">待处理</el-radio-button>
            <el-radio-button value="handled">已处理</el-radio-button>
            <el-radio-button value="all">全部</el-radio-button>
          </el-radio-group>
          <span v-if="!reportHasPending && reportFilter !== 'pending'" class="perm-hint">非待处理记录仅供回顾，不能再处置</span>
        </div>
        <el-table v-loading="reportLoading" :data="reportItems" stripe>
          <el-table-column label="类型" width="80" align="center">
            <template #default="{ row }">
              <el-tag size="small" effect="plain">{{ targetTypeText(row.targetType) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="被举报内容" min-width="260">
            <template #default="{ row }">
              <div v-if="row.targetTitle" class="snippet-title">{{ row.targetTitle }}</div>
              <div class="snippet">{{ row.targetSnippet || '（无内容）' }}</div>
              <RLink
                v-if="row.targetType === 'discussion' && row.targetId"
                :to="`/discussions/${row.targetId}`"
                class="text-link sub-link"
              >查看讨论 →</RLink>
              <RLink
                v-else-if="row.parentDiscussionId"
                :to="`/discussions/${row.parentDiscussionId}`"
                class="text-link sub-link"
              >查看讨论 →</RLink>
            </template>
          </el-table-column>
          <el-table-column label="当事人" width="140">
            <template #default="{ row }">
              <span v-if="row.targetAuthorId">
                <UserName :user-id="row.targetAuthorId" :name="row.targetAuthorName || `用户#${row.targetAuthorId}`" plain />
              </span>
              <span v-else>—</span>
            </template>
          </el-table-column>
          <el-table-column label="举报人" width="120">
            <template #default="{ row }">{{ row.reporterName || '—' }}</template>
          </el-table-column>
          <el-table-column prop="reason" label="举报理由" min-width="160" show-overflow-tooltip />
          <el-table-column label="时间" width="170">
            <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column :label="reportFilter === 'pending' || reportHasPending ? '操作' : '处理结果'" width="180" fixed="right">
            <template #default="{ row }">
              <template v-if="row.status === 'pending'">
                <el-button size="small" type="danger" @click="doHandleReport(row, 'delete')">删除内容</el-button>
                <el-button size="small" @click="doHandleReport(row, 'ignore')">忽略</el-button>
              </template>
              <template v-else>
                <el-tag size="small" :type="reportStatusTagType[row.status] || 'info'">
                  {{ reportStatusText[row.status] || row.status }}
                </el-tag>
              </template>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.review-todo {
  min-height: 100%;
}

.page-head {
  margin-bottom: 16px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 14px;
  color: var(--oj-text-muted);
}

/* 顶部计数 */
.count-bar {
  display: flex;
  gap: 14px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}

.count-chip {
  display: flex;
  flex-direction: column;
  align-items: center;
  min-width: 120px;
  padding: 14px 20px;
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  background-color: var(--oj-card-bg);
  cursor: pointer;
  transition: border-color 0.15s, transform 0.15s;
}

.count-chip:hover {
  border-color: var(--oj-accent);
  transform: translateY(-1px);
}

.count-chip.active {
  border-color: var(--oj-accent);
  box-shadow: 0 0 0 1px var(--oj-accent) inset;
}

.count-num {
  font-size: 28px;
  font-weight: 700;
  color: var(--oj-accent);
  line-height: 1.2;
}

.count-label {
  margin-top: 4px;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.todo-tabs {
  min-height: 200px;
}

.snippet {
  font-size: 13px;
  color: var(--oj-text);
  line-height: 1.6;
  word-break: break-all;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.snippet-title {
  font-weight: 600;
  font-size: 13px;
  margin-bottom: 2px;
}

.sub-link {
  margin-top: 4px;
  display: inline-block;
}

.ai-reason {
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.5;
}

.text-link {
  color: var(--oj-accent);
  font-size: 13px;
}

.text-link:hover {
  text-decoration: underline;
  text-underline-offset: 2px;
}

.pager {
  margin-top: 14px;
  display: flex;
  justify-content: flex-end;
}

/* 头像 */
.avatar-toolbar {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

/* 列表类 Tab 的筛选栏 */
.todo-toolbar {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.perm-hint {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.avatar-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 12px;
}

.avatar-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  background-color: var(--oj-card-bg);
}

.avatar-img {
  flex-shrink: 0;
}

.avatar-meta {
  flex: 1;
  min-width: 0;
}

.avatar-name {
  font-weight: 600;
}

.avatar-realname {
  font-size: 12px;
  color: var(--oj-text-muted);
  margin: 2px 0 4px;
}

.avatar-actions {
  flex-shrink: 0;
}
</style>
