<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { CopyDocument, Download, RefreshRight } from '@element-plus/icons-vue'
import MarkdownView from '@/components/MarkdownView.vue'
import { highlightCode } from '@/utils/highlight'
import { copyToClipboard } from '@/utils/clipboard'
import {
  adminDownloadMyFile,
  adminMyFilePreviewBlob,
  myFileDownloadBlob,
  myFileReferenceUrl,
  myFilePreviewBlob,
  myFilePreviewText,
} from '@/api/myfile'

/**
 * 「我的文件」在线预览弹窗（138）——PDF / 图片 / 文本 / Office(docx/xlsx/pptx)。
 *
 * 认证：`/api/my-files/**` 仅认 `Authorization: Bearer`（无 Cookie / 无 query token），
 * 因此 <iframe>/<img> 不能直指接口 URL。本组件统一用 axios 带鉴权取数据后本地渲染：
 *  - pdf / 图片 → Blob → URL.createObjectURL → <iframe>/<img>
 *  - txt / md / csv → 文本 → <pre> / MarkdownView / 表格
 *  - docx / xlsx / pptx → 走 /download 取原字节 → 动态 import 前端库渲染（不进主包）
 *  - 其它 → 友好提示「暂不支持在线预览，请下载查看」
 */

export interface PreviewFile {
  id: number
  fileName: string
  ext: string
  /** 可选：自定义「复制链接」的地址（私有文件默认使用站内预览地址） */
  link?: string
}

const props = defineProps<{
  modelValue: boolean
  file: PreviewFile | null
  /** true → 走管理端接口（/api/admin/my-files/**） */
  admin?: boolean
  /**
   * 自定义数据源（可选）。传入后所有取字节/文本都走这里，用于题面附件等
   * 非 my-files 体系的预览；不传则保持原有 my-files 行为。
   */
  blobLoader?: ((id: number) => Promise<Blob>) | null
  textLoader?: ((id: number) => Promise<string>) | null
}>()
const emit = defineEmits<{ 'update:modelValue': [boolean] }>()

const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v),
})

type Mode = 'pdf' | 'image' | 'text' | 'md' | 'csv' | 'code' | 'docx' | 'xlsx' | 'pptx' | 'unsupported'

const IMAGE_EXT = new Set(['png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp'])
const XLSX_EXT = new Set(['xlsx', 'xls'])
/** 代码 / 数据文本：扩展名 → highlight.js 语言名（plaintext 表示只转义不着色） */
const CODE_LANG: Record<string, string> = {
  c: 'c', h: 'c',
  cpp: 'cpp', cc: 'cpp', cxx: 'cpp', 'c++': 'cpp', hpp: 'cpp', hh: 'cpp', hxx: 'cpp',
  java: 'java', py: 'python', python: 'python',
  pas: 'pascal', pp: 'pascal',
  js: 'javascript', mjs: 'javascript', cjs: 'javascript', ts: 'typescript',
  sh: 'bash', bash: 'bash', json: 'json', xml: 'xml', html: 'xml', htm: 'xml',
  in: 'plaintext', out: 'plaintext', ans: 'plaintext', log: 'plaintext',
}
const MAX_ROWS = 500

const mode = ref<Mode>('unsupported')
/** 代码预览高亮结果（html 已转义，可安全 v-html） */
const codeHtml = ref('')
const codeLang = ref('')
const loading = ref(false)
const errorMsg = ref('')
const objectUrl = ref('')
const textContent = ref('')
const mdContent = ref('')
const csvRows = ref<string[][]>([])
const xlsxSheets = ref<{ name: string; rows: string[][]; truncated: boolean }[]>([])
const docxEl = ref<HTMLElement | null>(null)
const pptxEl = ref<HTMLElement | null>(null)

let pptxPreviewer: { destroy(): void } | null = null

const ext = computed(() => (props.file?.ext || '').toLowerCase())
const title = computed(() => props.file?.fileName || '文件预览')

function reset() {
  if (objectUrl.value) {
    URL.revokeObjectURL(objectUrl.value)
    objectUrl.value = ''
  }
  if (pptxPreviewer) {
    try {
      pptxPreviewer.destroy()
    } catch {
      /* ignore */
    }
    pptxPreviewer = null
  }
  if (docxEl.value) docxEl.value.innerHTML = ''
  if (pptxEl.value) pptxEl.value.innerHTML = ''
  textContent.value = ''
  mdContent.value = ''
  csvRows.value = []
  xlsxSheets.value = []
  codeHtml.value = ''
  codeLang.value = ''
  errorMsg.value = ''
}

/**
 * 后端 `/my-files/{id}/preview` 允许内联的安全白名单（与 UserFilePreview.INLINE_EXT 保持一致）；
 * 其它类型（代码等）直接走下载接口，避免先发一次注定 400 的请求。
 */
const INLINE_EXT = new Set(['pdf', 'png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp', 'txt', 'md', 'csv'])

/** 取内联预览 Blob（pdf / 图片）；非白名单类型不发 preview 请求，直接走下载接口。 */
function previewBlob(id: number) {
  if (props.blobLoader) return props.blobLoader(id)
  if (props.admin) return adminMyFilePreviewBlob(id)
  if (!INLINE_EXT.has(ext.value)) return myFileDownloadBlob(id)
  return myFilePreviewBlob(id)
}

/** 取原文件字节（docx / xlsx / pptx 走下载接口，因为 preview 对它们返回 400）。 */
function rawBlob(id: number) {
  if (props.blobLoader) return props.blobLoader(id)
  return props.admin ? adminDownloadMyFile(id) : myFileDownloadBlob(id)
}

/** 取预览文本（txt / md / csv / 代码等纯文本）。 */
async function previewText(id: number) {
  if (props.textLoader) return props.textLoader(id)
  // 管理端未单独提供 preview 文本接口 → 用原文件文本（管理员可下任意文件）
  if (props.admin || !INLINE_EXT.has(ext.value)) {
    return rawBlob(id).then((b) => b.text())
  }
  return myFilePreviewText(id)
}

/** 复制当前文件的站内链接（可直接贴到正文引用） */
async function copyLink() {
  const f = props.file
  if (!f) return
  const url = f.link || myFileReferenceUrl(f.id)
  await copyToClipboard(url, '文件链接已复制')
}

function saveBlob(blob: Blob, name: string) {
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = name
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(url)
}

async function doDownload() {
  const f = props.file
  if (!f) return
  try {
    const blob = await rawBlob(f.id)
    saveBlob(blob, f.fileName || `file-${f.id}`)
  } catch {
    /* 拦截器已提示 */
  }
}

function parseCsv(text: string): string[][] {
  const rows: string[][] = []
  let row: string[] = []
  let field = ''
  let inQuote = false
  for (let i = 0; i < text.length; i++) {
    const c = text[i]
    if (inQuote) {
      if (c === '"') {
        if (text[i + 1] === '"') {
          field += '"'
          i++
        } else {
          inQuote = false
        }
      } else {
        field += c
      }
    } else if (c === '"') {
      inQuote = true
    } else if (c === ',') {
      row.push(field)
      field = ''
    } else if (c === '\n') {
      row.push(field)
      rows.push(row)
      row = []
      field = ''
    } else if (c !== '\r') {
      field += c
    }
  }
  if (field !== '' || row.length > 0) {
    row.push(field)
    rows.push(row)
  }
  return rows.slice(0, MAX_ROWS)
}

async function renderDocx(id: number) {
  const blob = await rawBlob(id)
  const docx = await import('docx-preview')
  await nextTick()
  if (!docxEl.value) throw new Error('容器不存在')
  docxEl.value.innerHTML = ''
  await docx.renderAsync(blob, docxEl.value, undefined, {
    inWrapper: true,
    breakPages: true,
    ignoreWidth: false,
    ignoreHeight: false,
    renderHeaders: true,
    renderFooters: true,
  })
}

async function renderXlsx(id: number) {
  const blob = await rawBlob(id)
  const buf = await blob.arrayBuffer()
  const XLSX = await import('xlsx')
  const wb = XLSX.read(new Uint8Array(buf), { type: 'array' })
  const out: { name: string; rows: string[][]; truncated: boolean }[] = []
  for (const name of wb.SheetNames) {
    const ws = wb.Sheets[name]
    const raw = XLSX.utils.sheet_to_json(ws, { header: 1, blankrows: false, defval: '' }) as unknown[][]
    const rows = raw.map((r) => (Array.isArray(r) ? r.map((c) => (c == null ? '' : String(c))) : []))
    out.push({ name, rows: rows.slice(0, MAX_ROWS), truncated: rows.length > MAX_ROWS })
  }
  xlsxSheets.value = out
}

async function renderPptx(id: number) {
  const blob = await rawBlob(id)
  const buf = await blob.arrayBuffer()
  const pptx = await import('pptx-preview')
  await nextTick()
  if (!pptxEl.value) throw new Error('容器不存在')
  pptxEl.value.innerHTML = ''
  const w = Math.max(480, Math.min(1100, pptxEl.value.clientWidth || 900))
  const previewer = pptx.init(pptxEl.value, { width: w, height: Math.round((w * 9) / 16) })
  pptxPreviewer = previewer
  await previewer.preview(buf)
}

async function start() {
  reset()
  const f = props.file
  if (!f) {
    mode.value = 'unsupported'
    return
  }
  loading.value = true
  const e = ext.value
  try {
    if (e === 'pdf') {
      mode.value = 'pdf'
      const blob = await previewBlob(f.id)
      objectUrl.value = URL.createObjectURL(blob)
    } else if (IMAGE_EXT.has(e)) {
      mode.value = 'image'
      const blob = await previewBlob(f.id)
      objectUrl.value = URL.createObjectURL(blob)
    } else if (e === 'txt') {
      mode.value = 'text'
      textContent.value = await previewText(f.id)
    } else if (e === 'md') {
      mode.value = 'md'
      mdContent.value = await previewText(f.id)
    } else if (e === 'csv') {
      mode.value = 'csv'
      csvRows.value = parseCsv(await previewText(f.id))
    } else if (e in CODE_LANG) {
      mode.value = 'code'
      const raw = await previewText(f.id)
      textContent.value = raw
      const lang = CODE_LANG[e] || ''
      codeHtml.value = highlightCode(raw, lang).html
      codeLang.value = lang === 'plaintext' ? '文本' : lang.toUpperCase()
    } else if (e === 'docx') {
      mode.value = 'docx'
      await renderDocx(f.id)
    } else if (XLSX_EXT.has(e)) {
      mode.value = 'xlsx'
      await renderXlsx(f.id)
    } else if (e === 'pptx') {
      mode.value = 'pptx'
      await renderPptx(f.id)
    } else {
      mode.value = 'unsupported'
    }
  } catch (err) {
    mode.value = 'unsupported'
    errorMsg.value = `该文件无法预览：${(err as Error)?.message || '加载失败'}（可直接下载查看）`
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  (v) => {
    if (v) void start()
    else reset()
  },
)
watch(
  () => props.file?.id,
  () => {
    if (props.modelValue) void start()
  },
)
onBeforeUnmount(reset)

/** csv 表格最大列数。 */
const csvCols = computed(() => csvRows.value.reduce((m, r) => Math.max(m, r.length), 0))
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="title"
    width="82%"
    top="5vh"
    class="pv-dialog"
    destroy-on-close
  >
    <div v-loading="loading" class="pv-body">
      <div v-if="errorMsg" class="pv-error">
        <div class="pv-error-text">{{ errorMsg }}</div>
        <el-button type="primary" plain :icon="Download" @click="doDownload">下载查看</el-button>
      </div>

      <iframe v-else-if="mode === 'pdf'" class="pv-frame" :src="objectUrl" />

      <div v-else-if="mode === 'image'" class="pv-img-wrap">
        <img class="pv-img" :src="objectUrl" :alt="title" />
      </div>

      <pre v-else-if="mode === 'text'" class="pv-pre">{{ textContent }}</pre>

      <div v-else-if="mode === 'code'" class="pv-code">
        <div class="pv-code-bar">
          <span class="pv-code-lang">{{ codeLang }}</span>
          <span class="pv-code-lines oj-num">{{ textContent ? textContent.replace(/\n$/, '').split('\n').length : 0 }} 行</span>
        </div>
        <pre class="pv-code-pre"><code class="hljs" v-html="codeHtml"></code></pre>
      </div>

      <div v-else-if="mode === 'md'" class="pv-md">
        <MarkdownView :content="mdContent" />
      </div>

      <div v-else-if="mode === 'csv'" class="pv-csv">
        <el-table :data="csvRows" size="small" border stripe max-height="68vh">
          <el-table-column
            v-for="ci in csvCols"
            :key="ci"
            :label="`列 ${ci}`"
            min-width="140"
            show-overflow-tooltip
          >
            <template #default="{ row }">{{ row[ci - 1] }}</template>
          </el-table-column>
        </el-table>
      </div>

      <div v-else-if="mode === 'docx'" ref="docxEl" class="pv-docx" />

      <div v-else-if="mode === 'xlsx'" class="pv-xlsx">
        <div v-for="sheet in xlsxSheets" :key="sheet.name" class="pv-sheet">
          <div class="pv-sheet-title">
            工作表：{{ sheet.name }}
            <span v-if="sheet.truncated" class="pv-trunc">（仅显示前 {{ MAX_ROWS }} 行，完整内容请下载）</span>
          </div>
          <el-table :data="sheet.rows" size="small" border stripe max-height="60vh">
            <el-table-column
              v-for="ci in sheet.rows.reduce((m, r) => Math.max(m, r.length), 0)"
              :key="ci"
              :label="`列 ${ci}`"
              min-width="120"
              show-overflow-tooltip
            >
              <template #default="{ row }">{{ row[ci - 1] }}</template>
            </el-table-column>
          </el-table>
        </div>
      </div>

      <div v-else-if="mode === 'pptx'" class="pv-pptx">
        <div ref="pptxEl" class="pv-pptx-inner" />
      </div>

      <div v-else class="pv-unsupported">
        <el-icon class="pv-unsupported-icon"><RefreshRight /></el-icon>
        <p>该类型暂不支持在线预览，请下载查看。</p>
        <el-button type="primary" :icon="Download" @click="doDownload">下载原文件</el-button>
      </div>
    </div>

    <template #footer>
      <el-button v-if="file && (file.link || !blobLoader)" :icon="CopyDocument" @click="copyLink">复制链接</el-button>
      <el-button
        v-if="mode !== 'unsupported' && !errorMsg"
        :icon="Download"
        @click="doDownload"
      >
        下载原文件
      </el-button>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.pv-body {
  min-height: 320px;
  max-height: 74vh;
  overflow: auto;
  /* 背景跟随站点主题（与题解/题面一致），不要用弹窗默认的白底 */
  background: transparent;
}

/* 弹窗本体也去掉纯白，改为站点卡片底色，深色主题下自动跟随。
 * 注意：`class="pv-dialog"` 会落在 .el-dialog 元素本身（同一个元素），
 * 所以必须写成 `.el-dialog.pv-dialog`，不能再加空格。 */
:deep(.el-dialog.pv-dialog) {
  background-color: var(--oj-card-bg, var(--el-bg-color));
}

:deep(.el-dialog.pv-dialog) .el-dialog__body,
:deep(.el-dialog.pv-dialog) .el-dialog__header {
  background-color: transparent;
}

:deep(.el-dialog.pv-dialog) .el-dialog__body {
  padding-top: 8px;
}

/* Markdown 预览区不加额外底色，保持与题解区完全一致 */
.pv-md {
  background: transparent;
}

.pv-frame {
  width: 100%;
  height: 72vh;
  border: 1px solid var(--oj-border);
  background: #fff;
}

.pv-img-wrap {
  display: flex;
  justify-content: center;
  align-items: flex-start;
  background: repeating-conic-gradient(#f3f3f3 0% 25%, #fff 0% 50%) 50% / 20px 20px;
  padding: 12px;
  border-radius: 3px;
}

.pv-img {
  max-width: 100%;
  max-height: 70vh;
  object-fit: contain;
}

.pv-pre {
  margin: 0;
  padding: 14px 16px;
  background: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  font-family: var(--oj-font-mono);
  font-size: 13px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}

/* ---- 代码文件预览 ---- */
.pv-code {
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  overflow: hidden;
  background-color: var(--oj-code-bg, #f6f7f9);
}

.pv-code-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 14px;
  border-bottom: 1px solid var(--oj-border);
  background-color: var(--oj-card-bg);
  font-size: 12px;
}

.pv-code-lang {
  font-weight: 600;
  color: var(--el-color-primary);
  letter-spacing: 0.4px;
}

.pv-code-lines {
  color: var(--oj-text-2);
}

.pv-code-pre {
  margin: 0;
  padding: 14px 16px;
  max-height: 66vh;
  overflow: auto;
  font-family: var(--oj-font-mono);
  font-size: 13.5px;
  line-height: 1.6;
  tab-size: 4;
  white-space: pre;
}

.pv-code-pre code.hljs {
  padding: 0;
  background: transparent;
  font-family: inherit;
}

.pv-md {
  padding: 4px 8px;
}

.pv-docx {
  background: #f0f0f0;
  padding: 12px 0;
  border-radius: 3px;
}

.pv-sheet {
  margin-bottom: 20px;
}

.pv-sheet-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--oj-text-secondary);
  margin-bottom: 8px;
}

.pv-trunc {
  font-weight: 400;
  color: var(--oj-text-muted);
}

.pv-pptx {
  background: #e9e9e9;
  padding: 12px;
  border-radius: 3px;
  overflow: auto;
}

.pv-pptx-inner {
  margin: 0 auto;
}

.pv-error,
.pv-unsupported {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 14px;
  min-height: 320px;
  color: var(--oj-text-secondary);
}

.pv-unsupported-icon {
  font-size: 40px;
  color: var(--oj-text-muted);
}

.pv-unsupported p {
  margin: 0;
  font-size: 15px;
}
</style>
