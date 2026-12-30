<script setup lang="ts">
import ListPager from '@/components/ListPager.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  CopyDocument,
  Delete,
  Download,
  Edit,
  Refresh,
  Share,
  Upload,
  View,
} from '@element-plus/icons-vue'
import {
  createShare,
  deleteMyFile,
  fullShareUrl,
  listMyFiles,
  listShares,
  myFileDownloadBlob,
  myFileReferenceUrl,
  setMyFileReferenceVisibility,
  renameMyFile,
  revokeShare,
  uploadMyFile,
} from '@/api/myfile'
import FilePreviewDialog, { type PreviewFile } from '@/components/myfile/FilePreviewDialog.vue'
import { copyToClipboard } from '@/utils/clipboard'
import { formatDateTime } from '@/utils/format'
import { limitOf } from '@/composables/useContentLimits'
import type { MyFileShareVO, MyFileVO } from '@/types/api'
import { useListQuery } from '@/composables/useListQuery'

defineOptions({ name: 'MyFilesView' })


/**
 * 「我的文件」（136）—— 学生私人文件柜：上传 / 列表 / 下载 / 重命名 / 删除 / 分享。
 *
 * 私有：只有本人（与管理员）可见；下载一律附件流（application/octet-stream）。
 */

const loading = ref(false)
const uploading = ref(false)
const items = ref<MyFileVO[]>([])
const total = ref(0)
const usedBytes = ref(0)
const quotaBytes = ref(0)

const route = useRoute()
const { state, pageSizes, fitPage } = useListQuery({
  pageSizes: [10, 20, 50],
  defaults: { page: 1, size: 20 },
})

const quotaPercent = computed(() => {
  if (!quotaBytes.value) return 0
  return Math.min(100, Math.round((usedBytes.value / quotaBytes.value) * 100))
})
const quotaStatus = computed(() => (quotaPercent.value >= 90 ? 'exception' : undefined))

let loadSequence = 0
async function load() {
  const request = ++loadSequence
  loading.value = true
  try {
    const data = await listMyFiles({ page: state.page, size: state.size })
    if (request !== loadSequence || !fitPage(data.total)) return
    items.value = data.items
    total.value = data.total
    usedBytes.value = data.usedBytes
    quotaBytes.value = data.quotaBytes
  } catch {
    // 提示由拦截器统一弹出
  } finally {
    if (request === loadSequence) loading.value = false
  }
}

function formatSize(bytes: number | null | undefined): string {
  if (bytes == null) return '—'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

function formatLimit(bytes: number): string {
  if (!bytes) return '不限'
  return `${(bytes / 1024 / 1024).toFixed(0)} MB`
}

/** el-upload 手动上传（auto-upload=false） */
async function onFileChange(uploadFile: { raw?: File }) {
  const file = uploadFile.raw
  if (!file) return
  uploading.value = true
  try {
    const vo = await uploadMyFile(file)
    ElMessage.success(vo.deduped ? '该文件已存在，已复用（未重复占用空间）' : '上传成功')
    state.page = 1
    await load()
  } catch {
    // 失败具体原因（类型/超限/超配额/太频繁）由拦截器弹出后端 message
  } finally {
    uploading.value = false
  }
}

function handleDownload(row: MyFileVO) {
  void doSave(row)
}

/** 下载：axios 带 JWT 取 Blob（`/api/my-files/**` 仅认 Authorization 头，window.open 会 401）。 */
async function doSave(row: MyFileVO) {
  try {
    const blob = await myFileDownloadBlob(row.id)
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
// 所有类型都显示「预览」；不支持的类型在弹窗内友好提示「请下载查看」（覆盖 zip/压缩包/代码等）。
const previewDialog = ref(false)
const previewFile = ref<PreviewFile | null>(null)

function openPreview(row: MyFileVO) {
  previewFile.value = { id: row.id, fileName: row.fileName, ext: row.ext }
  previewDialog.value = true
}

async function handleRename(row: MyFileVO) {
  let name = ''
  try {
    const r = await ElMessageBox.prompt('输入新的文件名', '重命名', {
      inputValue: row.fileName,
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      inputValidator: (v: string) => {
        const s = (v ?? '').trim()
        if (!s) return '文件名不能为空'
        const max = limitOf('limit.file.name')
        if (s.length > max) return `文件名不能超过 ${max} 字`
        return true
      },
    })
    name = r.value
  } catch {
    return
  }
  try {
    await renameMyFile(row.id, name.trim())
    ElMessage.success('已重命名')
    load()
  } catch {
    // 拦截器提示
  }
}

async function handleDelete(row: MyFileVO) {
  try {
    await ElMessageBox.confirm(`确定删除「${row.fileName}」吗？`, '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteMyFile(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 拦截器提示
  }
}

// ---------------- 分享 ----------------
const shareDialog = ref(false)
const shareLoading = ref(false)
const shareFile = ref<MyFileVO | null>(null)
const shareExpireDays = ref(7)
const shares = ref<MyFileShareVO[]>([])
const lastToken = ref('')

async function openShare(row: MyFileVO) {
  shareFile.value = row
  shareExpireDays.value = 7
  lastToken.value = ''
  shareDialog.value = true
  await loadShares()
}

async function loadShares() {
  if (!shareFile.value) return
  shareLoading.value = true
  try {
    shares.value = await listShares(shareFile.value.id)
  } catch {
    shares.value = []
  } finally {
    shareLoading.value = false
  }
}

async function generateShare() {
  if (!shareFile.value) return
  try {
    const vo = await createShare(shareFile.value.id, shareExpireDays.value)
    lastToken.value = vo.token
    ElMessage.success('分享链接已生成')
    await loadShares()
  } catch {
    // 拦截器提示
  }
}

async function copyText(text: string) {
  await copyToClipboard(text)
}

const visibilitySaving = ref(false)

async function changeReferenceVisibility(row: MyFileVO) {
  const enabled = !row.publicReference
  visibilitySaving.value = true
  try {
    if (enabled) {
      await ElMessageBox.confirm('公开后任何人无需登录即可访问该文件。确定公开这个文件？', '公开站内链接', {
        confirmButtonText: '公开',
        cancelButtonText: '取消',
        type: 'warning',
      })
    }
    await setMyFileReferenceVisibility(row.id, enabled)
    row.publicReference = enabled
    ElMessage.success(enabled ? '站内链接已公开' : '站内链接已恢复私有')
    await load()
  } catch {
    // 取消确认或请求失败
  } finally {
    visibilitySaving.value = false
  }
}

async function handleRevoke(s: MyFileShareVO) {
  try {
    await ElMessageBox.confirm('确定撤销该分享链接吗？撤销后立即失效。', '提示', {
      confirmButtonText: '撤销',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await revokeShare(s.id)
    ElMessage.success('已撤销')
    await loadShares()
  } catch {
    // 拦截器提示
  }
}

function shareStateText(s: MyFileShareVO): string {
  if (s.revoked) return '已撤销'
  if (s.expireAt && new Date(s.expireAt).getTime() < Date.now()) return '已过期'
  return '有效'
}

watch(() => route.query, load, { deep: true })

onMounted(load)
</script>

<template>
  <div class="my-files">
    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span class="card-title">我的文件</span>
          <span class="card-desc">
            私人文件柜（仅你可见）：支持 pdf / 图片 / 压缩包 / 办公文档 / 代码 / 文本 等，单文件上限 20MB。
          </span>
        </div>
      </template>

      <div class="quota-row">
        <div class="quota-left">
          <el-progress
            :percentage="quotaPercent"
            :status="quotaStatus"
            :stroke-width="10"
            :show-text="false"
            class="quota-bar"
          />
          <span class="quota-text oj-num">
            已用 {{ formatSize(usedBytes) }} / {{ formatLimit(quotaBytes) }}
          </span>
        </div>
        <el-button :icon="Refresh" @click="load">刷新</el-button>
      </div>

      <el-upload
        class="uploader"
        drag
        multiple
        :auto-upload="false"
        :show-file-list="false"
        :on-change="onFileChange"
        :disabled="uploading"
      >
        <el-icon class="el-icon--upload"><Upload /></el-icon>
        <div class="el-upload__text">
          拖拽文件到此处，或 <em>点击选择</em>（可多选；<span v-loading="uploading"></span>）
        </div>
        <template #tip>
          <div class="el-upload__tip">
            允许白名单类型（pdf/图片/zip/doc/docx/ppt/pptx/xls/xlsx/txt/md/cpp/c/h/hpp/py/java/js/ts/html/css/json/csv/7z/rar）；
            禁止 exe/sh/bat/cmd/msi/dll/so/jar 等可执行文件。
          </div>
        </template>
      </el-upload>

      <ListPager top v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="total" />
      <el-table v-loading="loading" :data="items" stripe class="file-table">
        <el-table-column label="文件名" min-width="240">
          <template #default="{ row }">
            <div class="fname">
              <el-tag size="small" effect="plain" class="ext-tag">{{ row.ext }}</el-tag>
              <span class="fname-text" :title="row.fileName">{{ row.fileName }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="大小" width="120" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ formatSize(row.sizeBytes) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="上传时间" width="180">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <!-- @vue-generic {MyFileVO} -->
        <el-table-column label="操作" width="440" fixed="right">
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
            <el-button size="small" :icon="CopyDocument" @click="copyText(myFileReferenceUrl(row.id))">
              链接
            </el-button>
            <el-button size="small" type="primary" plain :icon="Share" @click="openShare(row)">
              分享
            </el-button>
            <el-button size="small" :icon="Edit" @click="handleRename(row)" />
            <el-button size="small" type="danger" plain :icon="Delete" @click="handleDelete(row)" />
          </template>
        </el-table-column>
      </el-table>

      <ListPager v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="total" />
    </el-card>

    <!-- 在线预览弹窗（138） -->
    <FilePreviewDialog v-model="previewDialog" :file="previewFile" />

    <!-- 分享弹窗 -->
    <el-dialog v-model="shareDialog" title="分享文件" width="640px">
      <template v-if="shareFile">
        <div class="share-file">文件：<b>{{ shareFile.fileName }}</b></div>
        <div class="share-file">
          站内链接：{{ shareFile.publicReference ? '公开' : '私有' }}
          <el-button size="small" :loading="visibilitySaving" @click="changeReferenceVisibility(shareFile)">
            {{ shareFile.publicReference ? '恢复私有' : '公开站内链接' }}
          </el-button>
        </div>
        <div class="share-create">
          <el-select v-model="shareExpireDays" class="expire-select">
            <el-option label="7 天" :value="7" />
            <el-option label="30 天" :value="30" />
            <el-option label="永久有效" :value="0" />
          </el-select>
          <el-button type="primary" :icon="Share" @click="generateShare">生成分享链接</el-button>
        </div>

        <div v-if="lastToken" class="share-new">
          <el-input :model-value="fullShareUrl(lastToken)" readonly>
            <template #prepend>新链接</template>
            <template #append>
              <el-button :icon="CopyDocument" @click="copyText(fullShareUrl(lastToken))">
                复制
              </el-button>
            </template>
          </el-input>
          <div class="share-hint">任何人拿到此链接即可免登录下载（无需注册/登录）。</div>
        </div>

        <el-divider>已有分享</el-divider>
        <el-table v-loading="shareLoading" :data="shares" size="small">
          <el-table-column label="链接" min-width="220">
            <template #default="{ row }">
              <span class="mono">/s/{{ row.token.slice(0, 12) }}…</span>
              <el-button
                link
                type="primary"
                :icon="CopyDocument"
                @click="copyText(fullShareUrl(row.token))"
              >
                复制
              </el-button>
            </template>
          </el-table-column>
          <el-table-column label="有效期" width="120">
            <template #default="{ row }">
              {{ row.expireAt ? formatDateTime(row.expireAt) : '永久' }}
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
              <el-tag size="small" :type="shareStateText(row) === '有效' ? 'success' : 'info'">
                {{ shareStateText(row) }}
              </el-tag>
            </template>
          </el-table-column>
          <!-- @vue-generic {MyFileShareVO} -->
          <el-table-column label="操作" width="100" fixed="right">
            <template #default="{ row }">
              <el-button
                size="small"
                type="danger"
                plain
                :disabled="row.revoked"
                @click="handleRevoke(row)"
              >
                撤销
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.card-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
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

.quota-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.quota-left {
  display: flex;
  align-items: center;
  gap: 12px;
  flex: 1;
}

.quota-bar {
  flex: 1;
  max-width: 420px;
}

.quota-text {
  font-size: 13px;
  color: var(--oj-text-secondary);
  white-space: nowrap;
}

.uploader {
  margin-bottom: 18px;
}

.fname {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.ext-tag {
  flex: none;
  text-transform: uppercase;
}

.fname-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mono {
  font-family: var(--oj-font-mono);
  font-size: 12.5px;
}


.share-file {
  margin-bottom: 12px;
}

.share-create {
  display: flex;
  gap: 10px;
  align-items: center;
}

.expire-select {
  width: 160px;
}

.share-new {
  margin-top: 14px;
}

.share-hint {
  margin-top: 6px;
  font-size: 12.5px;
  color: var(--oj-text-muted);
}
</style>
