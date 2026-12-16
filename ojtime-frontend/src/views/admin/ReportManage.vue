<script setup lang="ts">
import { moderationReasons } from '@/constants/moderationReasons'
import ReasonPresets from '@/components/admin/ReasonPresets.vue'
import { onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { adminListReports, getReportTargetContent, handleReport } from '@/api/report'
import type { ReportHandleRequest, ReportStatus, ReportVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import RLink from '@/components/RLink.vue'
import UserName from '@/components/UserName.vue'
import AdminTextPreview from '@/components/admin/AdminTextPreview.vue'
import ReportImages from '@/components/admin/ReportImages.vue'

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
  ignored: '已结案',
  warned: '已警告',
}

const statusTag: Record<ReportStatus, 'warning' | 'success' | 'info'> = {
  pending: 'warning',
  resolved: 'success',
  ignored: 'info',
  warned: 'warning',
}

function targetTypeText(t: ReportVO['targetType']): string {
  if (t === 'discussion') return '讨论'
  if (t === 'pm') return '私信'
  return '回复'
}

const selected = ref<ReportVO>()
const dialogOpen = ref(false)
const saving = ref(false)
const action = ref<ReportHandleRequest['action']>('ignore')
const resolutionReason = ref('')

function openHandle(row: ReportVO) {
  selected.value = row
  action.value = 'ignore'
  resolutionReason.value = ''
  dialogOpen.value = true
}

async function doHandle() {
  if (!selected.value || !resolutionReason.value.trim() || saving.value) return
  saving.value = true
  try {
    await handleReport(selected.value.id, { action: action.value, reason: resolutionReason.value.trim() })
    ElMessage.success('处理结果已保存，站内信已发送')
    dialogOpen.value = false
    await load()
  } catch {
    // 请求层显示错误，保留已填写的信息。
  } finally {
    saving.value = false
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
          <el-radio-button value="warned">已警告</el-radio-button>
          <el-radio-button value="ignored">已结案</el-radio-button>
        </el-radio-group>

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
                <template #default="{ content }">
                  <ReportImages :report-id="row.id" :text="content.text" :attachment-name="content.attachmentName" />
                </template>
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
            <el-button v-if="row.status === 'pending'" size="small" @click="openHandle(row)">处理举报</el-button>
            <div v-else>
              <div v-if="row.resolutionReason">{{ row.resolutionReason }}</div>
              <small v-if="row.handledAt">{{ formatDateTime(row.handledAt) }}</small>
              <UserName v-if="row.handledBy" :user-id="row.handledBy" :name="'处理人 #' + row.handledBy" hide-badges />
              <span v-if="!row.handledAt" class="cell-muted">历史记录</span>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && items.length === 0" description="暂无举报" />
    </el-card>
    <el-dialog v-model="dialogOpen" title="处理举报" width="min(520px, 94vw)" :close-on-click-modal="!saving">
      <el-form label-position="top">
        <el-form-item label="处理方式">
          <el-radio-group v-model="action" @change="resolutionReason = ''">
            <el-radio value="ignore">结案并保留</el-radio>
            <el-radio value="warn" :disabled="!selected?.targetAuthorId || !!selected?.targetDeleted">警告作者</el-radio>
            <el-radio value="delete">删除内容</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="处理理由">
          <ReasonPresets
            :presets="action === 'delete' ? moderationReasons.reportDelete : action === 'warn' ? moderationReasons.reportWarn : moderationReasons.reportIgnore"
            @select="resolutionReason = $event"
          />
          <el-input v-model="resolutionReason" type="textarea" :rows="4" maxlength="255" show-word-limit />
        </el-form-item>
        <p>举报人会收到处理结果。警告或删除时，作者也会收到处理理由。</p>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogOpen = false">取消</el-button>
        <el-button :type="action === 'delete' ? 'danger' : 'primary'" :loading="saving"
          :disabled="!resolutionReason.trim()" @click="doHandle">确认处理</el-button>
      </template>
    </el-dialog>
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
