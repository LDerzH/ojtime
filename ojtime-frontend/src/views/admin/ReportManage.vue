<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminListReports, getReportTargetContent, handleReport } from '@/api/report'
import type { ReportStatus, ReportVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import RLink from '@/components/RLink.vue'
import UserName from '@/components/UserName.vue'
import AdminTextPreview from '@/components/admin/AdminTextPreview.vue'

const userStore = useUserStore()

const loading = ref(false)
const items = ref<ReportVO[]>([])

const statusFilter = ref<'' | ReportStatus>('pending')

async function load() {
  loading.value = true
  try {
    items.value = await adminListReports(
      statusFilter.value ? { status: statusFilter.value } : {},
    )
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

watch(statusFilter, load)

const statusText: Record<ReportStatus, string> = {
  pending: '待处理',
  resolved: '已删除',
  ignored: '已忽略',
}

const statusTag: Record<ReportStatus, 'warning' | 'success' | 'info'> = {
  pending: 'warning',
  resolved: 'success',
  ignored: 'info',
}

function targetTypeText(t: ReportVO['targetType']): string {
  if (t === 'discussion') return '讨论'
  if (t === 'pm') return '私信'
  return '回复'
}

async function doHandle(row: ReportVO, action: 'delete' | 'ignore') {
  const isDelete = action === 'delete'
  try {
    await ElMessageBox.confirm(
      isDelete
        ? `确定删除该${targetTypeText(row.targetType)}内容吗？删除后该内容将不再展示。`
        : '确定忽略这条举报吗？',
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
    await handleReport(row.id, { action })
    ElMessage.success(isDelete ? '已删除被举报内容' : '已忽略举报')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

onMounted(load)
</script>

<template>
  <div class="report-manage">
    <h1>举报处理</h1>
    <el-card shadow="never">
      <div class="toolbar">
        <el-radio-group v-model="statusFilter">
          <el-radio-button value="">全部</el-radio-button>
          <el-radio-button value="pending">待处理</el-radio-button>
          <el-radio-button value="resolved">已删除</el-radio-button>
          <el-radio-button value="ignored">已忽略</el-radio-button>
        </el-radio-group>
        <span class="toolbar-hint">「删除」会软删被举报的讨论/回复；「忽略」仅关闭该举报。</span>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="类型" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ targetTypeText(row.targetType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="被举报内容" min-width="280">
          <template #default="{ row }">
            <div class="target" :class="{ 'target-deleted': row.targetDeleted }">
              <div v-if="row.targetTitle" class="target-title">{{ row.targetTitle }}</div>
              <div class="target-snippet">{{ row.targetSnippet || '（无内容）' }}</div>
            </div>
            <div class="target-actions">
              <AdminTextPreview
                :title="row.targetTitle || '被举报内容'"
                :load="() => getReportTargetContent(row.id)"
              >
                <template v-if="row.parentDiscussionId && !row.targetDeleted" #actions>
                  <RLink :to="`/discussions/${row.parentDiscussionId}`" target="_blank" class="target-link">打开讨论</RLink>
                </template>
              </AdminTextPreview>
              <RLink
                v-if="row.parentDiscussionId && !row.targetDeleted"
                :to="`/discussions/${row.parentDiscussionId}`"
                target="_blank"
                class="target-link"
              >打开讨论</RLink>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="作者" width="120">
          <template #default="{ row }">
            <UserName v-if="row.targetAuthorId" :user-id="row.targetAuthorId" :name="row.targetAuthorName" hide-badges />
            <span v-else class="cell-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="举报人" width="120">
          <template #default="{ row }">
            <UserName v-if="row.reporterId" :user-id="row.reporterId" :name="row.reporterName" hide-badges />
            <span v-else class="cell-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="原因" min-width="180">
          <template #default="{ row }">{{ row.reason }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTag[row.status as ReportStatus]" effect="light">
              {{ statusText[row.status as ReportStatus] }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="举报时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }">
            <template v-if="row.status === 'pending' && userStore.can('content.moderate')">
              <el-button size="small" type="danger" @click="doHandle(row, 'delete')">
                删除内容
              </el-button>
              <el-button size="small" @click="doHandle(row, 'ignore')">忽略</el-button>
            </template>
            <span v-else class="cell-muted">已处理</span>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && items.length === 0" description="暂无举报" />
    </el-card>
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  flex-wrap: wrap;
  gap: 8px;
}

.toolbar-hint {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.target-actions { display: flex; align-items: center; gap: 12px; }
.target-link {
  color: var(--el-color-primary);
  font-size: 13px;
}
.target-link:hover {
  text-decoration: underline;
}

.target-title {
  font-weight: 600;
  color: var(--oj-text);
  margin-bottom: 2px;
}

.target-snippet {
  font-size: 13px;
  color: var(--oj-text-secondary);
  word-break: break-word;
}

.target-deleted .target-title,
.target-deleted .target-snippet {
  text-decoration: line-through;
  opacity: 0.65;
}

.cell-muted {
  color: var(--oj-text-muted);
}
</style>
