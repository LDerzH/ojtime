<script setup lang="ts">
import { categoryLabel, categoryTag } from '@/api/discussion'
import { TOKEN_KEY } from '@/api/request'
import type { DiscussionListItemVO, ProblemAttachmentVO, SolutionListItemVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { Lock, Paperclip, Download, View } from '@element-plus/icons-vue'
import RLink from '@/components/RLink.vue'
import UserName from '@/components/UserName.vue'

const props = defineProps<{
  problemId: number
  /** 展示编号 pid（用于附件预览路由跳转；缺省时用 problemId 兜底） */
  problemPid?: string
  /** 阶段182：从比赛页进入且为学生时，讨论/题解卡片加锁（模糊 + 锁遮罩，不可点） */
  locked?: boolean
  discussLoading: boolean
  discussions: DiscussionListItemVO[]
  discussTotal: number
  solLoading: boolean
  solutions: SolutionListItemVO[]
  solutionTotal: number
  attLoading?: boolean
  attachments?: ProblemAttachmentVO[]
  canPost: boolean
  canPostSolution: boolean
}>()

/** 附件大小格式化 */
function fmtSize(bytes?: number | null): string {
  if (bytes == null) return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

async function onDownloadAttachment(row: ProblemAttachmentVO) {
  const token = localStorage.getItem(TOKEN_KEY) || ''
  const url = `/api/problems/${props.problemId}/attachments/${row.id}/download?token=${encodeURIComponent(token)}`
  const filename = row.filename || `attachment-${row.id}`
  // 优先用「文件系统访问 API」：它直接接受 Unicode 文件名（中文可正常保存）；
  // 不支持时才回退到直链（依赖后端 Content-Disposition 的 filename*=UTF-8''）。
  const w = window as unknown as { showSaveFilePicker?: (o: unknown) => Promise<{ createWritable: () => Promise<{ write: (b: Blob) => Promise<void>; close: () => Promise<void> }> }> }
  if (typeof w.showSaveFilePicker === 'function') {
    try {
      const res = await fetch(url, { credentials: 'same-origin' })
      const blob = await res.blob()
      const ext = filename.includes('.') ? filename.slice(filename.lastIndexOf('.') + 1) : ''
      const acceptType = blob.type || 'application/octet-stream'
      const types = ext ? [{ description: ext.toUpperCase(), accept: { [acceptType]: ['.' + ext] } }] : undefined
      const handle = await w.showSaveFilePicker({
        suggestedName: filename,
        types,
      })
      const writable = await handle.createWritable()
      await writable.write(blob)
      await writable.close()
      return
    } catch (e) {
      // 用户取消 / 不支持类型 → 回退直链；AbortError 表示用户主动取消，不再回退
      if ((e as { name?: string })?.name === 'AbortError') return
    }
  }
  const a = document.createElement('a')
  a.href = url
  a.rel = 'noopener'
  document.body.appendChild(a)
  a.click()
  a.remove()
}

const emit = defineEmits<{
  (e: 'create-discussion'): void
  (e: 'create-solution'): void
}>()

/** 可在浏览器里在线预览的扩展名（Markdown 公式 / 图片 / PDF / Office / CSV 等） */
const PREVIEW_EXTS = [
  'md', 'markdown', 'txt', 'csv',
  'png', 'jpg', 'jpeg', 'gif', 'webp', 'svg', 'bmp',
  'pdf', 'docx', 'xlsx', 'xls', 'pptx',
  // 代码 / 配置 / 数据文件（语法高亮纯文本预览）
  'c', 'h', 'cpp', 'cc', 'cxx', 'hpp', 'hh', 'hxx',
  'java', 'py', 'pas', 'pp', 'js', 'mjs', 'cjs', 'ts',
  'sh', 'bash', 'json', 'xml', 'html', 'htm', 'in', 'out', 'ans',
]

function canPreview(row: ProblemAttachmentVO): boolean {
  const ext = (row.ext || (row.filename || '').split('.').pop() || '').toLowerCase()
  return PREVIEW_EXTS.includes(ext)
}

function onPreviewAttachment(row: ProblemAttachmentVO) {
  const pid = props.problemPid || String(props.problemId || '')
  if (!pid) return
  window.open(`/problems/${encodeURIComponent(pid)}/attachment/${row.id}`, '_blank', 'noopener')
}
</script>

<template>
  <div class="side-inner">
    <!-- 1. 本题讨论 -->
    <section class="side-card" :class="{ 'is-locked': locked }">
      <div class="side-card-head">
        <h3 class="side-card-title">本题讨论</h3>
        <span class="side-count oj-num">{{ discussTotal }}</span>
      </div>
      <div v-loading="discussLoading" class="side-list">
        <div
          v-for="d in discussions"
          :key="d.id"
          class="side-row"
        >
          <div class="side-row-top">
            <el-tag v-if="d.pinned" size="small" type="danger" effect="dark">置顶</el-tag>
            <el-tag v-if="d.featured" size="small" type="warning" effect="light">精华</el-tag>
            <el-tag size="small" :type="categoryTag(d.category)" effect="plain">
              {{ categoryLabel(d.category) }}
            </el-tag>
            <RLink :to="`/discussions/${d.id}`" class="side-row-title">{{ d.title }}</RLink>
          </div>
          <div class="side-row-meta">
            <span class="side-row-author">
              <UserName :user-id="d.authorId" :name="d.authorName || '匿名'" /> · {{ formatDateTime(d.createdAt) }}
            </span>
            <span class="side-row-tail oj-num">{{ d.replyCount }} 回复</span>
          </div>
        </div>
        <div v-if="!discussLoading && discussions.length === 0" class="side-empty">
          暂无讨论，来发第一帖吧～
        </div>
      </div>
      <div class="side-foot">
        <el-button v-if="canPost" size="small" type="primary" @click="emit('create-discussion')">
          参与讨论
        </el-button>
        <router-link
          class="side-more"
          :to="`/discussions?problemId=${problemId}`"
        >
          查看全部讨论 →
        </router-link>
      </div>
      <div v-if="locked" class="lock-mask">
        <el-icon class="lock-icon"><Lock /></el-icon>
        <span class="lock-text">比赛中不可查看</span>
      </div>
    </section>

    <!-- 3. 本题题解 -->
    <section class="side-card" :class="{ 'is-locked': locked }">
      <div class="side-card-head">
        <h3 class="side-card-title">本题题解</h3>
        <span class="side-count oj-num">{{ solutionTotal }}</span>
      </div>
      <div v-loading="solLoading" class="side-list">
        <div
          v-for="s in solutions"
          :key="s.id"
          class="side-row"
        >
          <div class="side-row-top">
            <el-tag size="small" type="success" effect="plain">题解</el-tag>
            <RLink :to="`/solutions/${s.id}`" class="side-row-title">{{ s.title }}</RLink>
          </div>
          <div class="side-row-meta">
            <span class="side-row-author">
              <UserName :user-id="s.authorId" :name="s.authorName || '匿名'" /> · {{ formatDateTime(s.createdAt) }}
            </span>
            <span class="side-row-tail oj-num">{{ s.views }} 浏览</span>
          </div>
        </div>
        <div v-if="!solLoading && solutions.length === 0" class="side-empty">
          暂无题解，来写第一篇吧～
        </div>
      </div>
      <div class="side-foot">
        <el-button
          v-if="canPostSolution"
          size="small"
          type="primary"
          @click="emit('create-solution')"
        >
          发布题解
        </el-button>
        <router-link class="side-more" :to="`/solutions?problemId=${problemId}`">
          查看全部题解 →
        </router-link>
      </div>
      <div v-if="locked" class="lock-mask">
        <el-icon class="lock-icon"><Lock /></el-icon>
        <span class="lock-text">比赛中不可查看</span>
      </div>
    </section>

    <!-- 题目附件（仅当有可见附件时渲染；可见性由后端按「是否被题面引用」判定） -->
    <section v-if="attachments && attachments.length" class="side-card">
      <div class="side-card-head">
        <h3 class="side-card-title">附件</h3>
        <span class="side-count oj-num">{{ attachments.length }}</span>
      </div>
      <div v-loading="attLoading" class="side-list">
        <div
          v-for="a in attachments"
          :key="a.id"
          class="side-row att-row"
          @click="onDownloadAttachment(a)"
        >
          <div class="side-row-top">
            <el-icon class="att-icon"><Paperclip /></el-icon>
            <span class="side-row-title">{{ a.filename }}</span>
          </div>
          <div class="side-row-meta">
            <span class="side-row-tail oj-num">{{ fmtSize(a.sizeBytes) }}</span>
            <span v-if="canPreview(a)" class="att-dl" @click.stop="onPreviewAttachment(a)">
              <el-icon><View /></el-icon> 预览
            </span>
            <span class="att-dl"><el-icon><Download /></el-icon> 下载</span>
          </div>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.side-inner {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.side-card {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  padding: 18px 20px;
  position: relative;
}

.att-row {
  cursor: pointer;
}
.att-icon {
  color: var(--oj-text-muted);
  margin-right: 2px;
}
.att-dl {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  color: var(--oj-accent);
}

/* ----- 阶段182：比赛进入时学生的锁定态（模糊 + 锁遮罩） ----- */
.side-card.is-locked .side-card-head,
.side-card.is-locked .side-list,
.side-card.is-locked .side-foot {
  filter: blur(3px);
  opacity: 0.75;
  user-select: none;
}

.side-card.is-locked .side-list,
.side-card.is-locked .side-foot {
  pointer-events: none;
}

.lock-mask {
  position: absolute;
  inset: 0;
  z-index: 3;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  cursor: not-allowed;
  background-color: rgba(255, 255, 255, 0.28);
  border-radius: 3px;
}

.lock-icon {
  font-size: 26px;
  color: var(--oj-text-muted);
}

.lock-text {
  font-size: 13px;
  color: var(--oj-text-secondary);
}

html.dark .lock-mask {
  background-color: rgba(0, 0, 0, 0.28);
}

.side-card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}

.side-card-title {
  margin: 0 0 12px;
  font-family: var(--oj-font-serif);
  font-size: 16px;
  font-weight: 700;
  color: var(--oj-text);
}

.side-card-head .side-card-title {
  margin-bottom: 12px;
}

.side-count {
  font-size: 12px;
  color: var(--oj-text-muted);
}

/* ----- 讨论 / 题解列表 ----- */
.side-list {
  min-height: 40px;
}

.side-row {
  padding: 9px 0;
  border-bottom: 1px dashed var(--oj-border-dashed);
  cursor: pointer;
  transition: background-color 0.12s;
}

.side-row:last-child {
  border-bottom: none;
}

.side-row:hover {
  background-color: var(--el-fill-color-light);
}

.side-row-top {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.side-row-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--oj-text);
  font-size: 13.5px;
  font-weight: 500;
}
.side-row-title:hover {
  color: var(--oj-accent);
  text-decoration: underline;
  text-underline-offset: 2px;
}

.side-row-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.side-row-author {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.side-row-tail {
  flex-shrink: 0;
}

.side-empty {
  padding: 18px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.side-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 12px;
}

.side-more {
  margin-left: auto;
  font-size: 13px;
  color: var(--oj-accent);
  text-decoration: none;
}

.side-more:hover {
  text-decoration: underline;
}
</style>
