<script setup lang="ts">
import { moderationReasons } from '@/constants/moderationReasons'
import { moderationPrompt } from '@/utils/moderationPrompt'
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getSolution, listSolutions, reviewSolution } from '@/api/solution'
import SolutionReviewHistory from '@/components/SolutionReviewHistory.vue'
import MarkdownView from '@/components/MarkdownView.vue'
import RLink from '@/components/RLink.vue'
import UserName from '@/components/UserName.vue'
import type { SolutionListItemVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'

defineProps<{ inline?: boolean }>()
const emit = defineEmits<{ reviewed: [] }>()

const reviewLoading = ref(false)
const reviewItems = ref<SolutionListItemVO[]>([])
const history = ref<InstanceType<typeof SolutionReviewHistory>>()
const reviewStatus = ref<'pending' | 'rejected' | 'approved'>('pending')
const reviewPage = ref(1)
const reviewTotal = ref(0)
const reviewFailed = ref(false)
const reviewPageSize = 20
let reviewRequest = 0
const previewMap = ref<Record<number, string>>({})
const previewLoading = ref<Record<number, boolean>>({})

async function loadReview() {
  previewMap.value = {}
  previewLoading.value = {}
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

async function togglePreview(row: SolutionListItemVO) {
  if (previewMap.value[row.id] !== undefined) {
    delete previewMap.value[row.id]
    return
  }
  const request = reviewRequest
  previewLoading.value[row.id] = true
  try {
    const d = await getSolution(row.id)
    if (request === reviewRequest) previewMap.value[row.id] = d.content
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    if (request === reviewRequest) previewLoading.value[row.id] = false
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
    await reviewSolution(row.id, 'approve', undefined, row.reviewVersion)
    ElMessage.success('已通过')
    emit('reviewed')
    await loadReview()
  } catch {
    await loadReview()
  }
}

async function rejectReview(row: SolutionListItemVO) {
  let reason = ''
  try {
    reason = await moderationPrompt('驳回题解', '作者将看到此原因。',
      moderationReasons.solution, { confirm: '确认驳回' })
  } catch {
    return
  }
  try {
    await reviewSolution(row.id, 'reject', reason.trim(), row.reviewVersion)
    ElMessage.success('已驳回')
    emit('reviewed')
    await loadReview()
  } catch {
    await loadReview()
  }
}

onMounted(loadReview)
</script>

<template>
  <section>
    <h1 v-if="inline">题解审核</h1>
    <el-tabs v-model="reviewStatus" @tab-change="restartReviewList">
      <el-tab-pane label="待审核" name="pending" />
      <el-tab-pane label="已驳回" name="rejected" />
      <el-tab-pane label="已通过" name="approved" />
    </el-tabs>
    <div v-loading="reviewLoading" class="review-wrap">
      <el-empty v-if="!reviewLoading && reviewFailed" description="审核列表加载失败">
        <el-button @click="loadReview">重试</el-button>
      </el-empty>
      <el-empty
        v-else-if="!reviewLoading && reviewItems.length === 0"
        description="此状态暂无题解"
      />
      <div v-for="row in reviewItems" :key="row.id" class="review-row">
        <div class="review-head">
          <el-tag size="small" effect="plain">题解 #{{ row.id }}</el-tag>
          <button v-if="inline" type="button" class="review-title" @click="togglePreview(row)">{{ row.title }}</button>
          <RLink v-else class="review-title" :to="'/solutions/' + row.id">{{ row.title }}</RLink>
          <el-tag v-if="row.problemId" size="small" type="info" effect="plain">
            题目 {{ row.problemPid || '#' + row.problemId }}
          </el-tag>
        </div>
        <div class="review-meta">
          <span class="author"><UserName :user-id="row.authorId" :name="row.authorName || '匿名'" plain /></span>
          <span class="sep">·</span>
          <span>{{ reviewStatus !== 'pending' && row.reviewedAt
            ? '审核于 ' + formatDateTime(row.reviewedAt)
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
          <el-button size="small" text type="primary" @click="history?.open(row.id)">送审记录</el-button>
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
    <SolutionReviewHistory ref="history" />
  </section>
</template>

<style scoped>
.review-reason {
  margin: 6px 0;
  font-size: 13px;
  color: var(--el-color-danger);
  overflow-wrap: anywhere;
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
  border: 0;
  background: none;
  padding: 0;
  font: inherit;
  text-align: left;
  text-decoration: none;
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
