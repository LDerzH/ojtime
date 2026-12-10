<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Download, Document } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { getProblemByPid, listProblemAttachments } from '@/api/problem'
import { TOKEN_KEY } from '@/api/request'
import { highlightCode } from '@/utils/highlight'
import FilePreviewDialog from '@/components/myfile/FilePreviewDialog.vue'
import MarkdownView from '@/components/MarkdownView.vue'
import type { ProblemAttachmentVO } from '@/types/api'

/**
 * 题目附件在线预览页。
 *
 * 路由 `/problems/:pid/attachment/:aid`（与题面一致对游客开放）。
 *
 * 渲染策略分两路：
 * - **Markdown / 纯文本**：本页直接用 MarkdownView 渲染，LaTeX 公式走 KaTeX、
 *   代码块走 highlight.js（题解类附件最常用，单独走保证公式排版最佳）；
 * - **PDF / 图片 / CSV / Word(docx) / Excel(xlsx,xls) / PowerPoint(pptx)**：
 *   复用「我的文件」那套 FilePreviewDialog 渲染管线（本地解析，不依赖外部服务），
 *   通过 blobLoader / textLoader 注入附件的字节来源，因此无需改动后端。
 * - 其它二进制类型 → 提示下载。
 *
 * 附件字节通过带 `?token=` 的下载接口拉取（后端 JwtAuthenticationFilter 允许下载路径
 * 用 query 传 JWT），所以这里用 fetch 直接读。
 */

const route = useRoute()
const router = useRouter()

const pid = String(route.params.pid || '')
const aid = Number(route.params.aid || 0)

const loading = ref(true)
const error = ref('')
const filename = ref('')
const content = ref('')
const problemTitle = ref('')
const problemId = ref(0)
const ext = ref('')
const attachmentMeta = ref<ProblemAttachmentVO | null>(null)

/** 由 FilePreviewDialog 负责渲染的类型（含 pdf / office / 图片 / csv） */
const RICH_EXTS = new Set([
  'pdf', 'png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp', 'svg',
  'docx', 'xlsx', 'xls', 'pptx', 'csv',
])
/** 本页自行渲染（Markdown 公式 + 代码高亮）的类型 */
const MD_EXTS = new Set(['md', 'markdown'])

/** 代码文件：扩展名 → highlight.js 语言名 */
const CODE_LANG: Record<string, string> = {
  c: 'c', h: 'c',
  cpp: 'cpp', cc: 'cpp', cxx: 'cpp', 'c++': 'cpp', hpp: 'cpp', hh: 'cpp', hxx: 'cpp',
  java: 'java',
  py: 'python', python: 'python',
  pas: 'pascal', pp: 'pascal',
  js: 'javascript', mjs: 'javascript', cjs: 'javascript', ts: 'typescript',
  sh: 'bash', bash: 'bash',
  json: 'json', xml: 'xml', html: 'xml', htm: 'xml',
  in: 'plaintext', out: 'plaintext', ans: 'plaintext',
  txt: 'plaintext', log: 'plaintext',
}

const isMarkdown = computed(() => MD_EXTS.has(ext.value))
const isCode = computed(() => ext.value in CODE_LANG)
const isRich = computed(() => RICH_EXTS.has(ext.value))

/** 代码高亮结果（HTML 已转义，可安全 v-html） */
const codeHtml = computed(() => highlightCode(content.value, CODE_LANG[ext.value] || '').html)
/** 代码行数，用于显示行号 */
const codeLines = computed(() => (content.value ? content.value.replace(/\n$/, '').split('\n').length : 0))

const downloadUrl = computed(() => {
  const token = localStorage.getItem(TOKEN_KEY) || ''
  return `/api/problems/${problemId.value}/attachments/${aid}/download?token=${encodeURIComponent(token)}`
})

const attachmentsUrl = computed(() => {
  const token = localStorage.getItem(TOKEN_KEY) || ''
  return `/api/problems/${problemId.value}/attachments/${aid}/download?token=${encodeURIComponent(token)}`
})

/** 预览弹窗所需的文件描述 */
const previewFile = computed(() => ({
  id: aid,
  fileName: filename.value || `附件-${aid}`,
  ext: ext.value,
}))

const previewVisible = ref(true)

/** 注入给 FilePreviewDialog 的数据源：直接走附件下载接口 */
async function blobLoader(): Promise<Blob> {
  const res = await fetch(attachmentsUrl.value, { credentials: 'same-origin' })
  if (!res.ok) throw new Error(`HTTP ${res.status}`)
  return await res.blob()
}

async function textLoader(): Promise<string> {
  return (await blobLoader()).text()
}

function fmtSize(bytes?: number | null): string {
  if (bytes == null) return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

function doDownload() {
  window.location.href = downloadUrl.value
}

onMounted(async () => {
  if (!pid || !aid) {
    error.value = '附件地址不正确'
    loading.value = false
    return
  }
  try {
    const problem = await getProblemByPid(pid)
    problemId.value = problem.id
    problemTitle.value = problem.title
    const list = await listProblemAttachments(problem.id)
    const target = list.find((a) => a.id === aid)
    if (!target) {
      error.value = '附件不存在或无权访问'
      loading.value = false
      return
    }
    attachmentMeta.value = target
    filename.value = target.filename || `附件-${aid}`
    ext.value = (target.ext || filename.value.split('.').pop() || '').toLowerCase()

    if (MD_EXTS.has(ext.value) || CODE_LANG[ext.value]) {
      content.value = await textLoader()
    }
  } catch (e) {
    error.value = e instanceof Error ? e.message : '加载失败'
    ElMessage.error('附件加载失败')
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="att-preview">
    <div class="att-head">
      <el-button text :icon="ArrowLeft" @click="router.back()">返回</el-button>
      <div class="att-title">
        <el-icon class="att-title-icon"><Document /></el-icon>
        <span class="att-name">{{ filename || '附件预览' }}</span>
        <span v-if="attachmentMeta" class="att-size oj-num">{{ fmtSize(attachmentMeta.sizeBytes) }}</span>
      </div>
      <div class="att-actions">
        <el-button size="small" :icon="Download" @click="doDownload">下载原文件</el-button>
      </div>
    </div>

    <div v-if="problemTitle" class="att-sub">
      来自题目：
      <RouterLink :to="`/problems/${pid}`" class="att-link">{{ problemTitle }}</RouterLink>
    </div>

    <div v-loading="loading" class="att-body">
      <el-empty v-if="error" :description="error" />

      <template v-else-if="!loading">
        <div v-if="isMarkdown" class="att-md">
          <MarkdownView :content="content" />
        </div>

        <div v-else-if="isCode" class="att-code">
          <div class="code-bar">
            <span class="code-lang">{{ CODE_LANG[ext] }}</span>
            <span class="code-lines oj-num">{{ codeLines }} 行</span>
          </div>
          <pre class="code-pre"><code class="hljs" v-html="codeHtml"></code></pre>
        </div>

        <div v-else-if="isRich" class="att-rich">
          <FilePreviewDialog
            v-model="previewVisible"
            :file="previewFile"
            :blob-loader="blobLoader"
            :text-loader="textLoader"
          />
        </div>

        <el-empty v-else description="该类型文件不支持在线预览，请下载后查看">
          <el-button type="primary" :icon="Download" @click="doDownload">下载文件</el-button>
        </el-empty>
      </template>
    </div>
  </div>
</template>

<style scoped>
.att-preview {
  max-width: 1100px;
  margin: 0 auto;
  padding: 20px 16px 60px;
}

.att-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--oj-border);
}

.att-title {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex: 1;
}

.att-title-icon {
  color: var(--el-color-primary);
}

.att-name {
  font-weight: 600;
  font-size: 16px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.att-size {
  color: var(--oj-text-2);
  font-size: 12px;
  flex-shrink: 0;
}

.att-actions {
  flex-shrink: 0;
}

.att-sub {
  margin: 10px 0 0;
  font-size: 13px;
  color: var(--oj-text-2);
}

.att-link {
  color: var(--el-color-primary);
  text-decoration: none;
}

.att-body {
  margin-top: 18px;
  min-height: 200px;
}

.att-md {
  padding: 8px 4px;
}

/* ---- 代码文件预览 ---- */
.att-code {
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  overflow: hidden;
  background-color: var(--oj-code-bg, #f6f7f9);
}

.code-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 14px;
  border-bottom: 1px solid var(--oj-border);
  background-color: var(--oj-card-bg);
  font-size: 12px;
}

.code-lang {
  font-weight: 600;
  color: var(--el-color-primary);
  text-transform: uppercase;
  letter-spacing: 0.4px;
}

.code-lines {
  color: var(--oj-text-2);
}

.code-pre {
  margin: 0;
  padding: 14px 16px;
  max-height: 70vh;
  overflow: auto;
  font-family: 'JetBrains Mono', 'Fira Code', Consolas, Monaco, monospace;
  font-size: 13.5px;
  line-height: 1.6;
  tab-size: 4;
  white-space: pre;
}

.code-pre code.hljs {
  padding: 0;
  background: transparent;
  font-family: inherit;
}

/* 弹窗在本页内打开时，去掉它自带的外层留白，视觉更像"页面内预览" */
.att-rich :deep(.pv-dialog) {
  margin-top: 0;
}
</style>
