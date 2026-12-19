<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { UploadFilled, FolderOpened, Warning } from '@element-plus/icons-vue'
import JSZip from 'jszip'
import { useUserStore } from '@/stores/user'
import type { ProblemVO } from '@/types/api'

const props = defineProps<{
  problem: ProblemVO
  contestId?: number
  submitting: boolean
}>()

const emit = defineEmits<{
  submit: [file: File]
}>()

const folderInput = ref<HTMLInputElement | null>(null)
const zipInput = ref<HTMLInputElement | null>(null)
const userStore = useUserStore()
const contestNo = computed(() => userStore.userInfo?.contestNo ?? '')
const pid = computed(() => props.problem?.pid ?? '')
const expectedPath = computed(() => `${contestNo.value}/${pid.value}/${pid.value}.cpp`)

/** 拖拽中 */
const dragging = ref(false)
/** 待上传的 zip 文件（由文件夹打包或用户直接选择） */
const pendingZip = ref<File | null>(null)
/** 待上传的文件夹里的文件列表（用于预览） */
const fileList = ref<string[]>([])

// ---------------------------------------------------------------------
// 文件夹选择（input webkitdirectory）
// ---------------------------------------------------------------------

function onFolderSelect(e: Event) {
  const input = e.target as HTMLInputElement
  const files = input.files
  if (!files || files.length === 0) return
  packFilesToZip(Array.from(files)).then(handleZipReady).catch((err) => {
    ElMessage.error('打包文件夹失败: ' + err.message)
  })
  input.value = ''
}

// ---------------------------------------------------------------------
// 拖拽上传文件夹 / zip 文件
// ---------------------------------------------------------------------

function onDragOver(e: DragEvent) {
  e.preventDefault()
  dragging.value = true
}

function onDragLeave() {
  dragging.value = false
}

async function onDrop(e: DragEvent) {
  e.preventDefault()
  dragging.value = false
  const items = e.dataTransfer?.items
  if (!items || items.length === 0) return

  // 优先尝试用 webkitGetAsEntry 读取文件夹（保留目录结构）
  const entries: FileSystemEntry[] = []
  for (let i = 0; i < items.length; i++) {
    const entry = items[i].webkitGetAsEntry?.()
    if (entry) entries.push(entry)
  }

  if (entries.length > 0) {
    const files = await readAllEntries(entries)
    if (files.length === 0) {
      ElMessage.warning('未找到任何文件')
      return
    }
    packFilesToZip(files).then(handleZipReady).catch((err) => {
      ElMessage.error('打包文件夹失败: ' + err.message)
    })
    return
  }

  // 回退：直接拖文件（如 zip）
  const files = e.dataTransfer?.files
  if (files && files.length > 0) {
    const f = files[0]
    if (f.name.toLowerCase().endsWith('.zip')) {
      handleZipFile(f)
    } else {
      ElMessage.warning('请拖入文件夹或 zip 压缩包')
    }
  }
}

/** 递归读取 webkitGetAsEntry 目录树，返回带相对路径的文件列表 */
async function readAllEntries(entries: FileSystemEntry[]): Promise<File[]> {
  const results: File[] = []
  async function walk(entry: FileSystemEntry, path: string) {
    if (entry.isFile) {
      const fileEntry = entry as FileSystemFileEntry
      return new Promise<void>((resolve) => {
        fileEntry.file((file) => {
          // 给 File 对象加一个相对路径属性（webkitRelativePath 只对 input[webkitdirectory] 有效）
          Object.defineProperty(file, 'webkitRelativePath', {
            value: path + entry.name,
            writable: false,
          })
          results.push(file)
          resolve()
        })
      })
    } else if (entry.isDirectory) {
      const dirEntry = entry as FileSystemDirectoryEntry
      const reader = dirEntry.createReader()
      return new Promise<void>((resolve) => {
        reader.readEntries(async (childEntries) => {
          for (const child of childEntries) {
            await walk(child, path + entry.name + '/')
          }
          resolve()
        })
      })
    }
  }
  for (const entry of entries) {
    await walk(entry, '')
  }
  return results
}

// ---------------------------------------------------------------------
// zip 文件处理
// ---------------------------------------------------------------------

function onZipSelect(e: Event) {
  const input = e.target as HTMLInputElement
  const f = input.files?.[0]
  if (f) handleZipFile(f)
  input.value = ''
}

async function handleZipFile(file: File) {
  try {
    const zip = await JSZip.loadAsync(file)
    const names: string[] = []
    zip.forEach((name) => {
      if (!name.endsWith('/')) names.push(name)
    })
    fileList.value = names
    pendingZip.value = file
  } catch (err: any) {
    ElMessage.error('zip 文件读取失败: ' + err.message)
  }
}

/** 把 File[]（带 webkitRelativePath）打包成 zip */
async function packFilesToZip(files: File[]): Promise<File> {
  const zip = new JSZip()
  const names: string[] = []
  for (const f of files) {
    const relPath = (f as any).webkitRelativePath || f.name
    // 去掉最外层文件夹名？不保留完整结构
    zip.file(relPath, f)
    names.push(relPath)
  }
  fileList.value = names.sort()
  const blob = await zip.generateAsync({ type: 'blob' })
  return new File([blob], 'contest-submission.zip', { type: 'application/zip' })
}

function handleZipReady(file: File) {
  pendingZip.value = file
  ElMessage.success(`已加载 ${fileList.value.length} 个文件，准备提交`)
}

// ---------------------------------------------------------------------
// 提交
// ---------------------------------------------------------------------

function doSubmit() {
  if (!pendingZip.value) {
    ElMessage.warning('请先选择文件夹或 zip 包')
    return
  }
  emit('submit', pendingZip.value)
}

function clearFile() {
  pendingZip.value = null
  fileList.value = []
}
</script>

<template>
  <div class="contest-mode-upload">
    <!-- 顶部提示 -->
    <div class="contest-hint">
      <el-alert type="warning" :closable="false" show-icon>
        <template #title>
          <span>你处于「<b>比赛模式</b>」（备赛状态）</span>
        </template>
        <p>请按 NOI 比赛规范组织目录结构后上传。代码开头必须用 <code>freopen</code> 将标准输入、标准输出分别重定向到本题编号对应的 <code>.in</code> 与 <code>.out</code> 文件（文件名必须与题目编号完全一致），且目录结构必须如下，否则判 0 分。</p>
        <p class="hint-path">
          要求目录结构：<code>{{ expectedPath }}</code>
        </p>
      </el-alert>
    </div>

    <!-- 上传按钮区 -->
    <div class="upload-toolbar">
      <el-button type="primary" :icon="FolderOpened" @click="folderInput?.click()">
        选择文件夹
      </el-button>
      <el-button :icon="UploadFilled" @click="zipInput?.click()">
        上传 zip 包
      </el-button>
      <input ref="folderInput" type="file" webkitdirectory multiple hidden @change="onFolderSelect" />
      <input ref="zipInput" type="file" accept=".zip" hidden @change="onZipSelect" />
      <div class="toolbar-spacer" />
      <el-button
        type="success"
        :loading="submitting"
        :disabled="!pendingZip"
        @click="doSubmit"
      >
        提交判分
      </el-button>
    </div>

    <!-- 拖拽区 -->
    <div
      class="drop-zone"
      :class="{ 'is-dragging': dragging, 'has-file': pendingZip }"
      @dragover="onDragOver"
      @dragleave="onDragLeave"
      @drop="onDrop"
    >
      <template v-if="!pendingZip">
        <el-icon :size="48" color="var(--oj-text-muted)"><FolderOpened /></el-icon>
        <p class="drop-hint">拖拽文件夹到此处上传</p>
        <p class="drop-subhint">也可拖 zip 压缩包</p>
      </template>
      <template v-else>
        <div class="file-preview">
          <div class="preview-head">
            <span class="preview-title">待提交文件列表（{{ fileList.length }} 个）</span>
            <el-button text type="danger" @click="clearFile">清除</el-button>
          </div>
          <div class="preview-list">
            <div v-for="(name, i) in fileList.slice(0, 50)" :key="i" class="preview-item">
              <span class="file-name">{{ name }}</span>
            </div>
            <div v-if="fileList.length > 50" class="preview-more">
              …还有 {{ fileList.length - 50 }} 个文件
            </div>
          </div>
        </div>
      </template>
    </div>

    <!-- 注意事项 -->
    <div class="notice">
      <el-icon :size="16" color="#e6a23c"><Warning /></el-icon>
      <span>注意：提交后系统会校验目录结构和 freopen（文件名与题目编号是否一致），不满足直接判 0 分，请仔细检查后再提交。</span>
    </div>
  </div>
</template>

<style scoped>
.contest-mode-upload {
  display: flex;
  flex-direction: column;
  height: 100%;
  gap: 12px;
}

.contest-hint {
  flex-shrink: 0;
}

.hint-path code,
.hint-freopen code {
  background: var(--oj-bg-soft);
  padding: 2px 6px;
  border-radius: 3px;
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  font-size: 12px;
}

.hint-freopen {
  margin-top: 8px;
  line-height: 1.8;
}

.upload-toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.toolbar-spacer {
  flex: 1;
}

.drop-zone {
  flex: 1;
  min-height: 200px;
  border: 2px dashed var(--oj-border);
  border-radius: 8px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background-color: var(--oj-bg-soft);
  transition: all 0.2s;
  overflow: hidden;
}

.drop-zone.is-dragging {
  border-color: var(--oj-primary);
  background-color: var(--oj-primary-light-9);
}

.drop-zone.has-file {
  border-style: solid;
  background-color: var(--oj-card-bg);
  align-items: stretch;
  justify-content: flex-start;
  padding: 0;
}

.drop-hint {
  margin: 12px 0 4px;
  font-size: 16px;
  font-weight: 500;
  color: var(--oj-text-primary);
}

.drop-subhint {
  margin: 0;
  font-size: 12px;
  color: var(--oj-text-secondary);
}

.file-preview {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.preview-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 14px;
  border-bottom: 1px solid var(--oj-border);
  flex-shrink: 0;
}

.preview-title {
  font-weight: 500;
  font-size: 14px;
}

.preview-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px 14px;
}

.preview-item {
  padding: 4px 0;
  border-bottom: 1px solid var(--oj-bg-soft);
}

.preview-item:last-child {
  border-bottom: none;
}

.file-name {
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  font-size: 12px;
  color: var(--oj-text-primary);
  word-break: break-all;
}

.preview-more {
  padding: 6px 0;
  font-size: 12px;
  color: var(--oj-text-muted);
  text-align: center;
}

.notice {
  flex-shrink: 0;
  display: flex;
  align-items: flex-start;
  gap: 6px;
  padding: 10px 12px;
  background: var(--oj-warning-light-9);
  border-radius: 4px;
  font-size: 12px;
  color: var(--oj-text-secondary);
}
</style>
