<script setup lang="ts">
import AccountReviewHistory from '@/components/AccountReviewHistory.vue'
import { moderationReasons } from '@/constants/moderationReasons'
import { moderationPrompt } from '@/utils/moderationPrompt'
import AdminTextPreview from '@/components/admin/AdminTextPreview.vue'
import UserName from '@/components/UserName.vue'
/**
 * 内容复审（阶段211）。
 *
 * 用户发布的讨论回复命中内容审核后，默认隐藏（仅作者与管理员可见）。
 * AI 语义复审认为没问题会自动放出；无论结果如何都留在本队列供管理员最终确认。
 */
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  approveReplyReview,
  listReplyReviews,
  rejectReplyReview,
  type ReplyReviewItem,
} from '@/api/replyReview'
import { formatDateTime } from '@/utils/format'

const loading = ref(false)
const items = ref<ReplyReviewItem[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const status = ref<'pending' | 'approved' | 'rejected' | 'aiApproved' | 'all'>('pending')
const pendingCount = ref(0)
const aiApprovedCount = ref(0)

async function load() {
  loading.value = true
  try {
    const res = await listReplyReviews({ status: status.value, page: page.value, size: size.value })
    items.value = res.items ?? []
    total.value = res.total ?? 0
    pendingCount.value = res.pendingCount ?? 0
    aiApprovedCount.value = res.aiApprovedCount ?? 0
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

function onFilterChange() {
  page.value = 1
  load()
}

function onPageChange(p: number) {
  page.value = p
  load()
}

async function doApprove(it: ReplyReviewItem) {
  try {
    await ElMessageBox.confirm('通过后该内容将对所有人可见，确定？', '审核通过', {
      confirmButtonText: '通过',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await approveReplyReview(it.id)
    ElMessage.success('已通过，内容对外显示，已通知作者')
    load()
  } catch {
    /* 拦截器已提示 */
  }
}

async function doReject(it: ReplyReviewItem) {
  let reason: string
  try {
    reason = await moderationPrompt('驳回审核', '驳回后回复会从讨论中删除，作者会收到你填写的原因。',
      moderationReasons.contentReject, { confirm: '驳回' })
  } catch {
    return
  }
  try {
    await rejectReplyReview(it.id, reason)
    ElMessage.success('已驳回并删除，已通知作者')
    load()
  } catch {
    /* 拦截器已提示 */
  }
}

function engineLabel(e: string | null) {
  if (e === 'aliyun') return '阿里云'
  if (e === 'ai') return 'AI 助手'
  if (e === 'link') return '人工审核'
  return e || '—'
}

const reviewHistory = ref<InstanceType<typeof AccountReviewHistory>>()

onMounted(load)
</script>

<template>
  <div class="reply-review">
    <div class="head">
      <div>
        <h2>
          内容复审
          <el-tag v-if="pendingCount > 0" type="warning" size="small" class="badge">
            待审 {{ pendingCount }}
          </el-tag>
        </h2>
        <p class="tip">
          用户回复命中内容审核后默认隐藏（仅作者与管理员可见）。
          AI 语义复审认为没问题会自动放出，但无论结果如何都会留在这里供你最终确认。
        </p>
      </div>
      <div class="actions">
        <el-radio-group v-model="status" @change="onFilterChange">
          <el-radio-button value="pending">待审</el-radio-button>
          <el-radio-button value="aiApproved">
            AI 已放行{{ aiApprovedCount > 0 ? ` (${aiApprovedCount})` : '' }}
          </el-radio-button>
          <el-radio-button value="approved">已通过</el-radio-button>
          <el-radio-button value="rejected">已驳回删除</el-radio-button>
          <el-radio-button value="all">全部记录</el-radio-button>
        </el-radio-group>
        <el-button :icon="Refresh" @click="load">刷新</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="items" border stripe>
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column label="帖子" width="90">
        <template #default="{ row }">
          <RouterLink :to="`/discussions/${row.discussionId}`" class="link">
            #{{ row.discussionId }}
          </RouterLink>
        </template>
      </el-table-column>
      <el-table-column prop="content" label="内容" min-width="300" show-overflow-tooltip>
        <template #default="{ row }">
          <div class="content">{{ row.content || '原文未留存' }}</div>
          <AdminTextPreview v-if="row.content" title="讨论回复原文" :text="row.content">
            <template v-if="row.discussionId" #actions>
              <RouterLink :to="`/discussions/${row.discussionId}`" target="_blank">打开讨论</RouterLink>
            </template>
          </AdminTextPreview>
        </template>
      </el-table-column>
      <el-table-column label="作者" width="130">
        <template #default="{ row }"><UserName :user-id="row.authorId" :name="row.authorName || ('uid ' + row.authorId)" hide-badges /></template>
      </el-table-column>
      <el-table-column label="命中" width="150">
        <template #default="{ row }">
          <el-tag v-if="row.reviewLabel" size="small" type="info">{{ row.reviewLabel }}</el-tag>
          <div class="engine">{{ engineLabel(row.reviewEngine) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="AI 复核" width="220">
        <template #default="{ row }">
          <template v-if="row.aiReviewAllow === true">
            <el-tag type="success" size="small">建议放出</el-tag>
          </template>
          <template v-else-if="row.aiReviewAllow === false">
            <el-tag type="danger" size="small">建议隐藏</el-tag>
          </template>
          <template v-else>
            <el-tag type="info" size="small">未得出结论</el-tag>
          </template>
          <div v-if="row.aiReviewReason" class="ai-reason" :title="row.aiReviewReason">
            {{ row.aiReviewReason }}
          </div>
        </template>
      </el-table-column>
      <el-table-column label="人工驳回原因" min-width="175">
        <template #default="{ row }">
          {{ row.reviewReason || (row.reviewStatus === 'rejected' ? '未记录具体原因' : '—') }}
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.reviewStatus === 'pending'" type="warning" size="small">待审</el-tag>
          <el-tag v-else-if="row.reviewStatus === 'rejected'" type="danger" size="small">已驳回</el-tag>
          <el-tag v-else type="success" size="small">已通过</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="时间" width="170">
        <template #default="{ row }">{{ formatDateTime(row.reviewedAt || row.createdAt) }}</template>
      </el-table-column>
      <!-- @vue-generic {ReplyReviewItem} -->
      <el-table-column label="操作" width="195" align="center" fixed="right">
        <template #default="{ row }">
          <el-button
            v-if="row.reviewStatus === 'pending'"
            type="success"
            size="small"
            plain
            @click="doApprove(row)"
          >通过</el-button>
          <el-button
            v-if="row.reviewStatus !== 'rejected'"
            type="danger"
            size="small"
            plain
            @click="doReject(row)"
          >驳回</el-button>
          <el-button size="small" text @click="reviewHistory?.open(undefined, row.id)">历史</el-button>
        </template>
      </el-table-column>
    </el-table>

    <AccountReviewHistory ref="reviewHistory" kind="reply" admin />

    <div class="pager">
      <el-pagination
        :current-page="page"
        :page-size="size"
        :total="total"
        layout="total, prev, pager, next"
        background
        @current-change="onPageChange"
      />
    </div>
  </div>
</template>

<style scoped>
.reply-review {
  padding: 16px;
}
.head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}
h2 {
  margin: 0 0 6px;
  font-size: 18px;
}
.badge {
  margin-left: 8px;
}
.tip {
  margin: 0;
  font-size: 13px;
  color: var(--el-text-color-secondary);
  max-width: 700px;
  line-height: 1.6;
}
.actions {
  display: flex;
  gap: 8px;
  align-items: center;
}
.content {
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 80px;
  overflow: hidden;
}
.ai-reason {
  font-size: 11px;
  color: var(--el-text-color-secondary);
  margin-top: 3px;
  line-height: 1.4;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.engine {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 2px;
}
.link {
  color: var(--el-color-primary);
  text-decoration: none;
}
.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
</style>
