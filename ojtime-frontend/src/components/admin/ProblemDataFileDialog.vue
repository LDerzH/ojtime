<script setup lang="ts">
import { computed, ref, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
import { Download } from '@element-plus/icons-vue'
import { getProblemDataFile, saveProblemDataFile, downloadProblemDataFile } from '@/api/problem'
import type { ProblemDataFileVO } from '@/types/api'

/** 大文件阈值：超过则默认不加载内容，提示下载（256KB） */
const LARGE_FILE_BYTES = 256 * 1024
/** 行号显示阈值：超过则不显示行号，避免逐行拼字符串卡死（5000 行） */
const MAX_LINES_FOR_GUTTER = 5000

const props = withDefaults(
  defineProps<{
    /** 当前题目 id（打开时必填） */
    problemId: number | null
    /** 是否可编辑（决定标题、只读、是否显示保存按钮） */
    canEdit: boolean
    /** 是否可下载（跨校区普通教师仅允许在线预览，禁止下载） */
    canDownload?: boolean
  }>(),
  { canDownload: true },
)

const emit = defineEmits<{
  (e: 'saved'): void
}>()

const dialogVisible = ref(false)
const fileLoading = ref(false)
const fileSaving = ref(false)
const fileInfo = ref<ProblemDataFileVO | null>(null)
const fileContent = ref('')
const fileTextarea = ref<HTMLTextAreaElement | null>(null)
const fileGutter = ref<HTMLDivElement | null>(null)
/** 是否已决定「强制在线预览」大文件 */
const forcePreview = ref(false)
/** 下载中 */
const downloading = ref(false)
/** 内容加载中（用于大文件点「仍要预览」时的 loading 状态） */
const contentLoading = ref(false)

function formatBytes(n: number): string {
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  return `${(n / 1024 / 1024).toFixed(2)} MB`
}

/**
 * 行号（单文本节点，避免上万个 div）。
 *
 * 计数规则与后端一致：'\n' 个数 + 末尾非换行的收尾行，
 * 使行号与弹窗顶部「行数」及判题视角一致。
 *
 * 性能优化：超过 MAX_LINES_FOR_GUTTER 行时返回空字符串（不显示行号），
 * 避免逐行拼接巨型字符串导致主线程卡死。
 */
const fileLineNumbers = computed(() => {
  const c = fileContent.value
  if (!c) return ''
  let n = 0
  for (let i = 0; i < c.length; i++) {
    if (c[i] === '\n') n++
  }
  if (c.length > 0 && !c.endsWith('\n')) n++
  // 行数太多：不显示行号，避免逐行拼字符串卡死
  if (n > MAX_LINES_FOR_GUTTER) return ''
  const shown = Math.max(n, 1)
  let s = ''
  for (let i = 1; i <= shown; i++) s += i + '\n'
  return s
})

/** 是否显示行号栏（内容非空且行数未超阈值） */
const showGutter = computed(() => {
  if (!fileContent.value) return false
  const c = fileContent.value
  let n = 0
  for (let i = 0; i < c.length; i++) {
    if (c[i] === '\n') n++
    if (n > MAX_LINES_FOR_GUTTER) return false
  }
  return true
})

/** 是否为大文件（超过 LARGE_FILE_BYTES） */
const isLargeFile = computed(() => {
  return fileInfo.value != null && fileInfo.value.size > LARGE_FILE_BYTES
})

/** 是否应显示「大文件提示」（文件大且用户尚未选择强制预览） */
const showLargeFileHint = computed(() => {
  return isLargeFile.value && !forcePreview.value && !fileLoading.value
})

/** 触发浏览器下载 */
function triggerBlobDownload(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  URL.revokeObjectURL(url)
}

/** 下载当前文件 */
async function doDownloadFile() {
  if (props.problemId == null || !fileInfo.value) return
  downloading.value = true
  try {
    const blob = await downloadProblemDataFile(props.problemId, fileInfo.value.name)
    triggerBlobDownload(blob, fileInfo.value.name)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    downloading.value = false
  }
}

/** 大文件时：点「仍要在线预览」强制加载内容 */
async function doForcePreview() {
  if (props.problemId == null || !fileInfo.value) return
  contentLoading.value = true
  try {
    const res = await getProblemDataFile(props.problemId, fileInfo.value.name)
    fileInfo.value = res
    fileContent.value = res.content
    forcePreview.value = true
    // 等 DOM 渲染后再同步滚动位置
    await nextTick()
    syncFileScroll()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    contentLoading.value = false
  }
}

/** 文本域滚动时同步行号栏 */
function syncFileScroll() {
  if (fileGutter.value && fileTextarea.value) {
    fileGutter.value.scrollTop = fileTextarea.value.scrollTop
  }
}

async function open(name: string) {
  if (props.problemId == null) return
  dialogVisible.value = true
  fileLoading.value = true
  fileInfo.value = null
  fileContent.value = ''
  forcePreview.value = false
  contentLoading.value = false
  try {
    const res = await getProblemDataFile(props.problemId, name)
    fileInfo.value = res
    // 大文件：默认不加载内容到 textarea（内容其实已在 res.content 里，但是截断的）
    // 小文件：直接加载
    if (res.size <= LARGE_FILE_BYTES) {
      fileContent.value = res.content
      forcePreview.value = true
    }
    // 注意：大文件时 fileContent 保持为空，界面显示提示卡
  } catch {
    dialogVisible.value = false
  } finally {
    fileLoading.value = false
  }
}

async function saveFile() {
  // 截断内容绝不允许写回，覆盖原文件
  if (props.problemId == null || !fileInfo.value || fileInfo.value.truncated) return
  fileSaving.value = true
  try {
    const res = await saveProblemDataFile(props.problemId, fileInfo.value.name, fileContent.value)
    ElMessage.success(`${fileInfo.value.name} 保存成功`)
    fileInfo.value = res
    fileContent.value = res.content
    emit('saved')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    fileSaving.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <!-- 测试数据单文件预览 / 编辑 dialog -->
  <el-dialog
    v-model="dialogVisible"
    :title="
      fileInfo
        ? `${canEdit ? '预览 / 编辑' : '预览'}：${fileInfo.name}`
        : canEdit
          ? '预览 / 编辑测试点'
          : '预览测试点'
    "
    width="860px"
    top="6vh"
    destroy-on-close
    class="file-dialog"
  >
    <div v-loading="fileLoading" class="fd-body">
      <div v-if="fileInfo" class="fd-meta">
        <el-tag size="small" type="info">{{ fileInfo.name }}</el-tag>
        <span class="meta-item">大小：{{ formatBytes(fileInfo.size) }}</span>
        <span v-if="fileInfo.lines != null" class="meta-item">行数：{{ fileInfo.lines }}</span>
        <el-tag v-if="fileInfo.truncated" size="small" type="warning">
          已截断，仅显示前 512KB
        </el-tag>
        <el-button
          v-if="canDownload"
          link
          type="primary"
          size="small"
          :icon="Download"
          :loading="downloading"
          @click="doDownloadFile"
        >下载此文件</el-button>
      </div>

      <!-- 大文件提示卡：默认不加载内容，建议下载 -->
      <div v-if="showLargeFileHint" class="large-file-hint">
        <div class="lfh-icon">📎</div>
        <div class="lfh-text">
          <div class="lfh-title">文件较大（{{ formatBytes(fileInfo!.size) }}）</div>
          <div class="lfh-desc">
            <template v-if="canDownload">在线预览可能卡顿，建议下载到本地打开。</template>
            <template v-else>在线预览可能卡顿；当前账号无权下载其他校区的测试数据。</template>
            <span v-if="fileInfo?.truncated">当前仅截断展示前 512KB。</span>
          </div>
        </div>
        <div class="lfh-actions">
          <el-button
            v-if="canDownload"
            type="primary"
            :icon="Download"
            :loading="downloading"
            @click="doDownloadFile"
          >
            下载此文件
          </el-button>
          <el-button :loading="contentLoading" @click="doForcePreview">
            仍要在线预览
          </el-button>
        </div>
      </div>

      <!-- 代码区：仅在已加载内容（小文件直接加载 / 大文件强制预览）时显示 -->
      <div v-if="fileInfo && forcePreview" class="code-wrap">
        <div v-if="showGutter" ref="fileGutter" class="ln-gutter"><pre>{{ fileLineNumbers }}</pre></div>
        <textarea
          ref="fileTextarea"
          v-model="fileContent"
          class="code-area"
          :class="{ 'code-area-full': !showGutter }"
          spellcheck="false"
          wrap="off"
          :readonly="!canEdit"
          @scroll="syncFileScroll"
        />
      </div>
    </div>
    <template #footer>
      <span v-if="fileInfo?.truncated && forcePreview" class="footer-hint">文件过大已截断，无法在线保存</span>
      <span v-else-if="!canEdit" class="footer-hint">仅可查看（无编辑权限）</span>
      <el-button @click="dialogVisible = false">关闭</el-button>
      <el-button
        v-if="canEdit && forcePreview"
        type="primary"
        :disabled="!fileInfo || !!fileInfo?.truncated"
        :loading="fileSaving"
        @click="saveFile"
      >
        保存
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
/* 单文件预览 / 编辑 */
.fd-body {
  min-height: 220px;
}

.fd-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.meta-item {
  color: var(--el-text-color-regular);
  font-size: 13px;
}

.footer-hint {
  float: left;
  color: var(--el-color-warning);
  font-size: 12px;
  line-height: 32px;
}

.code-wrap {
  display: flex;
  height: 56vh;
  overflow: hidden;
  background: var(--el-fill-color-blank);
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
}

.ln-gutter {
  flex: 0 0 auto;
  width: 58px;
  overflow: hidden;
  background: var(--el-fill-color-light);
  border-right: 1px solid var(--el-border-color-lighter);
  text-align: right;
}

.ln-gutter pre {
  margin: 0;
  padding: 8px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 13px;
  line-height: 20px;
  color: var(--el-text-color-secondary);
  user-select: none;
}

.code-area {
  flex: 1 1 auto;
  padding: 8px 10px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 13px;
  line-height: 20px;
  color: var(--el-text-color-primary);
  white-space: pre;
  background: transparent;
  border: 0;
  outline: none;
  resize: none;
  tab-size: 4;
}

.code-area-full {
  padding-left: 12px;
  padding-right: 12px;
}

/* 大文件提示卡 */
.large-file-hint {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 24px;
  margin: 12px 0;
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}

.lfh-icon {
  font-size: 40px;
  line-height: 1;
  flex-shrink: 0;
}

.lfh-text {
  flex: 1;
  min-width: 0;
}

.lfh-title {
  font-weight: 600;
  font-size: 15px;
  margin-bottom: 4px;
}

.lfh-desc {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.6;
}

.lfh-actions {
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex-shrink: 0;
}
</style>
