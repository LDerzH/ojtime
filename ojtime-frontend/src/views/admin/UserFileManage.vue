<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Download, Refresh, Search, Share, View } from '@element-plus/icons-vue'
import {
  adminDeleteMyFile,
  adminDownloadMyFile,
  adminListFileShares,
  adminListMyFiles,
  fullShareUrl,
} from '@/api/myfile'
import FilePreviewDialog, { type PreviewFile } from '@/components/myfile/FilePreviewDialog.vue'
import { formatDateTime } from '@/utils/format'
import type { AdminUserFileVO, MyFileShareVO } from '@/types/api'
import { useListQuery } from '@/composables/useListQuery'

/**
 * 管理端「用户文件」列表（137，权限点 file.manage）。
 *
 * - 列表：`GET /api/admin/my-files?owner&shared&page&size`
 *   `owner` = 用户名或 id；`shared` = 有无分享。
 * - 下载：`GET /api/admin/my-files/{id}/download`（带鉴权 header，Blob 保存）。
 * - 删除：`DELETE /api/admin/my-files/{id}`（软删，二次确认）。
 * - 分享：`GET /api/admin/my-files/{id}/shares`（token / 有效期 / 下载次数 / 是否撤销）。
 */
const route = useRoute()
const loading = ref(false)
const items = ref<AdminUserFileVO[]>([])
const total = ref(0)
const totalBytes = ref(0)

const { state, reset: resetQuery } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
    owner: '' as string,
    /** '' 全部 / 'yes' 有分享 / 'no' 无分享 */
    shared: '' as '' | 'yes' | 'no',
  },
  debounceKeys: ['owner'],
})

const sharedParam = computed<boolean | undefined>(() => {
  if (state.shared === 'yes') return true
  if (state.shared === 'no') return false
  return undefined
})

async function load() {
  loading.value = true
  try {
    const data = await adminListMyFiles({
      page: state.page,
      size: state.size,
      owner: state.owner.trim() || undefined,
      shared: sharedParam.value,
    })
    items.value = data.items
    total.value = data.total
    totalBytes.value = data.totalBytes
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  state.page = 1
  load()
}

function handleReset() {
  resetQuery()
}

// ---------------- 下载 ----------------

async function handleDownload(row: AdminUserFileVO) {
  try {
    const blob = await adminDownloadMyFile(row.id)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = row.fileName || `file-${row.id}`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch {
    // 拦截器已提示
  }
}

// ---------------- 在线预览（138） ----------------
// 所有类型都显示「预览」；不支持的类型在弹窗内友好提示。
const previewDialog = ref(false)
const previewFile = ref<PreviewFile | null>(null)

function openPreview(row: AdminUserFileVO) {
  previewFile.value = { id: row.id, fileName: row.fileName, ext: row.ext }
  previewDialog.value = true
}

// ---------------- 删除 ----------------

async function handleDelete(row: AdminUserFileVO) {
  try {
    await ElMessageBox.confirm(
      `确定删除「${row.fileName}」(#${row.id}) 吗？软删后不再出现在列表中，且该文件的分享链接将立即失效。`,
      '提示',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await adminDeleteMyFile(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 拦截器已提示
  }
}

// ---------------- 分享列表 ----------------

const shareDialogVisible = ref(false)
const shareLoading = ref(false)
const shareTarget = ref<AdminUserFileVO | null>(null)
const shares = ref<MyFileShareVO[]>([])

async function openShares(row: AdminUserFileVO) {
  shareTarget.value = row
  shares.value = []
  shareDialogVisible.value = true
  shareLoading.value = true
  try {
    shares.value = await adminListFileShares(row.id)
  } catch {
    shares.value = []
  } finally {
    shareLoading.value = false
  }
}

function shareStatus(row: MyFileShareVO): { text: string; type: 'success' | 'info' | 'warning' } {
  if (row.revoked) return { text: '已撤销', type: 'info' }
  if (!row.active) return { text: '已过期', type: 'warning' }
  return { text: '有效', type: 'success' }
}

function copyShare(row: MyFileShareVO) {
  navigator.clipboard?.writeText(fullShareUrl(row.token)).then(
    () => ElMessage.success('已复制分享链接'),
    () => ElMessage.warning('复制失败，请手动复制'),
  )
}

// ---------------- 格式化 ----------------

function formatSize(bytes: number | null | undefined): string {
  if (bytes == null) return '—'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

function ownerText(row: AdminUserFileVO): string {
  if (!row.ownerName && row.ownerId == null) return '—'
  const name = row.ownerName || `#${row.ownerId}`
  return row.ownerRealname ? `${name}（${row.ownerRealname}）` : name
}

watch(() => route.query, load, { deep: true })

onMounted(load)
</script>

<template>
  <div class="user-file-manage">
    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span class="card-title">用户文件</span>
          <span class="card-desc">
            学生 / 老师在「我的文件」里上传的私人文件（136）。可查、可下载、可删除；删除后其分享链接立即失效。
          </span>
        </div>
      </template>

      <!-- 顶部汇总 -->
      <div class="summary">
        <div class="sum-item">
          <span class="sum-k">总文件数</span>
          <span class="sum-v oj-num">{{ total }}</span>
        </div>
        <div class="sum-item">
          <span class="sum-k">总占用空间</span>
          <span class="sum-v oj-num">{{ formatSize(totalBytes) }}</span>
        </div>
      </div>

      <div class="toolbar">
        <el-input
          v-model="state.owner"
          placeholder="按上传者：用户名或 id"
          clearable
          class="owner-input"
          @keyup.enter="handleSearch"
        />
        <el-select
          v-model="state.shared"
          placeholder="有无分享（全部）"
          clearable
          class="shared-select"
          @change="handleSearch"
        >
          <el-option label="有分享" value="yes" />
          <el-option label="无分享" value="no" />
        </el-select>
        <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
        <el-button :icon="Refresh" @click="handleReset">重置</el-button>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="ID" width="80">
          <template #default="{ row }">
            <span class="oj-num">{{ row.id }}</span>
          </template>
        </el-table-column>
        <el-table-column label="文件名" min-width="240" show-overflow-tooltip>
          <template #default="{ row }">{{ row.fileName }}</template>
        </el-table-column>
        <!-- @vue-generic {AdminUserFileVO} -->
        <el-table-column label="上传者" min-width="180">
          <template #default="{ row }"><UserName :user-id="row.ownerId" :name="ownerText(row)" plain /></template>
        </el-table-column>
        <el-table-column label="大小" width="110" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ formatSize(row.sizeBytes) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="上传时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="分享数" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.shareCount > 0" size="small" type="success" effect="plain">
              {{ row.shareCount }}
            </el-tag>
            <span v-else class="cell-muted">0</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {AdminUserFileVO} -->
        <el-table-column label="操作" width="340" fixed="right">
          <template #default="{ row }">
            <el-button
              size="small"
              type="primary"
              plain
              :icon="View"
              @click="openPreview(row)"
            >
              预览
            </el-button>
            <el-button size="small" :icon="Download" @click="handleDownload(row)">下载</el-button>
            <el-button
              size="small"
              :icon="Share"
              :disabled="row.shareCount === 0"
              @click="openShares(row)"
            >
              分享
            </el-button>
            <el-button size="small" type="danger" :icon="Delete" @click="handleDelete(row)">
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="state.page"
          v-model:page-size="state.size"
          :total="total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="load"
          @size-change="handleSearch"
        />
      </div>
    </el-card>

    <!-- 在线预览弹窗（138；管理端） -->
    <FilePreviewDialog v-model="previewDialog" :file="previewFile" admin />

    <!-- 分享列表弹窗 -->
    <el-dialog v-model="shareDialogVisible" title="分享记录" width="860px">
      <div v-if="shareTarget" class="ref-head">
        文件 <span class="oj-num">#{{ shareTarget.id }}</span>
        <span class="ref-head-sep">·</span>
        <span>{{ shareTarget.fileName }}</span>
      </div>
      <el-table v-loading="shareLoading" :data="shares" size="small" max-height="420">
        <el-table-column label="链接" min-width="260" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="mono">{{ row.url }}</span>
          </template>
        </el-table-column>
        <el-table-column label="有效期" width="170">
          <template #default="{ row }">
            <span v-if="row.expireAt">{{ formatDateTime(row.expireAt) }}</span>
            <span v-else class="cell-muted">永久</span>
          </template>
        </el-table-column>
        <el-table-column label="下载次数" width="100" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.downloadCount }}</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {MyFileShareVO} -->
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="shareStatus(row).type" effect="plain">
              {{ shareStatus(row).text }}
            </el-tag>
          </template>
        </el-table-column>
        <!-- @vue-generic {MyFileShareVO} -->
        <el-table-column label="" width="80" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" link @click="copyShare(row)">复制</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="ref-empty">该文件还没有分享记录。</div>
        </template>
      </el-table>
      <template #footer>
        <el-button @click="shareDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.card-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
  flex-wrap: wrap;
}

.card-title {
  font-family: var(--oj-font-serif);
  font-size: 20px;
  font-weight: 700;
  color: var(--oj-text);
}

.card-desc {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.summary {
  display: flex;
  gap: 28px;
  margin-bottom: 14px;
  padding: 12px 16px;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
}

.sum-item {
  display: flex;
  align-items: baseline;
  gap: 8px;
}

.sum-k {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.sum-v {
  font-family: var(--oj-font-serif);
  font-size: 20px;
  font-weight: 700;
  color: var(--oj-text);
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.owner-input {
  width: 240px;
}

.shared-select {
  width: 180px;
}

.cell-muted {
  color: var(--oj-text-muted);
}

.mono {
  font-family: var(--oj-font-mono);
  font-size: 12.5px;
  color: var(--oj-text-secondary);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

.ref-head {
  margin-bottom: 10px;
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.ref-head-sep {
  margin: 0 6px;
  color: var(--oj-text-muted);
}

.ref-empty {
  padding: 18px 0;
  color: var(--oj-text-muted);
}
</style>
