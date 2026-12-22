<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, nextTick, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { RefreshLeft, View } from '@element-plus/icons-vue'
import type { ContentVersionVO } from '@/types/api'
import type { VersionSource } from '@/utils/contentVersion'
import { formatDateTime } from '@/utils/format'

/**
 * 内容历史版本弹窗（公告 / 讨论帖 / 讨论回复 / 题解 通用）。
 *
 * 用法：父组件准备一个 source（含 list / one / rollback 三个取数函数），
 * 写入 source 后调用 `versionDialogRef.value.open()`。
 *
 * - 版本列表：版本号 / 动作 / 操作人 / 时间
 * - 查看某版正文
 * - 与当前版本「行级 diff」高亮
 * - 管理员（canRollback）可「回滚到此版本」（二次确认）
 */

const props = defineProps<{ source: VersionSource | null }>()
const emit = defineEmits<{ (e: 'rolled-back'): void }>()

const visible = ref(false)
const loading = ref(false)
const loadError = ref(false)
const versions = ref<ContentVersionVO[]>([])
const selected = ref<ContentVersionVO | null>(null)
const detailLoading = ref(false)
const tab = ref<'content' | 'diff'>('content')
const rollingBack = ref(false)

let listRequest = 0
let detailRequest = 0

async function open() {
  const request = ++listRequest
  detailRequest++
  versions.value = []
  selected.value = null
  detailLoading.value = false
  loadError.value = false
  loading.value = true
  tab.value = 'content'
  visible.value = true
  // The parent sets source and calls open in the same click handler.
  await nextTick()
  if (request === listRequest && visible.value) await load()
}

async function load() {
  const request = ++listRequest
  const source = props.source
  loading.value = true
  loadError.value = false
  try {
    if (!source) throw new Error('Missing version source')
    const rows = await source.list()
    if (request === listRequest && visible.value) versions.value = rows ?? []
  } catch {
    if (request === listRequest && visible.value) {
      versions.value = []
      loadError.value = true
    }
  } finally {
    if (request === listRequest) loading.value = false
  }
}

async function view(row: ContentVersionVO) {
  const source = props.source
  if (!source) return
  const request = ++detailRequest
  detailLoading.value = true
  try {
    const version = await source.one(row.versionNo)
    if (request !== detailRequest || !visible.value) return
    selected.value = version
    tab.value = 'content'
  } catch {
    if (request === detailRequest) selected.value = null
  } finally {
    if (request === detailRequest) detailLoading.value = false
  }
}

async function doRollback(row: ContentVersionVO) {
  if (!props.source?.rollback) return
  try {
    await ElMessageBox.confirm(
      `确定回滚到版本 v${row.versionNo} 吗？回滚前的当前内容会自动留档，可再次回滚。`,
      '回滚确认',
      { confirmButtonText: '回滚', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  rollingBack.value = true
  try {
    await props.source.rollback(row.versionNo)
    ElMessage.success(`已回滚到 v${row.versionNo}`)
    emit('rolled-back')
    await load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    rollingBack.value = false
  }
}

const actionLabel = (a: string) =>
  a === 'edit' ? '编辑前' : a === 'delete' ? '删除前' : a === 'rollback' ? '回滚前' : a
const actionTag = (a: string): 'primary' | 'danger' | 'warning' | 'info' =>
  a === 'edit' ? 'primary' : a === 'delete' ? 'danger' : a === 'rollback' ? 'warning' : 'info'

// ---- 行级 diff（版本正文 vs 当前正文）----
interface DiffLine {
  type: 'same' | 'add' | 'del'
  text: string
}

function diffLines(oldText: string, newText: string): DiffLine[] {
  const A = (oldText ?? '').replace(/\r\n/g, '\n').split('\n')
  const B = (newText ?? '').replace(/\r\n/g, '\n').split('\n')
  const n = A.length
  const m = B.length
  // 超大规模退化为「整体替换」，避免 O(n*m) 卡顿
  if (n * m > 400000) {
    return [
      ...A.map((t) => ({ type: 'del' as const, text: t })),
      ...B.map((t) => ({ type: 'add' as const, text: t })),
    ]
  }
  const dp: number[][] = Array.from({ length: n + 1 }, () => new Array<number>(m + 1).fill(0))
  for (let i = n - 1; i >= 0; i--) {
    for (let j = m - 1; j >= 0; j--) {
      dp[i][j] = A[i] === B[j] ? dp[i + 1][j + 1] + 1 : Math.max(dp[i + 1][j], dp[i][j + 1])
    }
  }
  const out: DiffLine[] = []
  let i = 0
  let j = 0
  while (i < n && j < m) {
    if (A[i] === B[j]) {
      out.push({ type: 'same', text: A[i] })
      i++
      j++
    } else if (dp[i + 1][j] >= dp[i][j + 1]) {
      out.push({ type: 'del', text: A[i] })
      i++
    } else {
      out.push({ type: 'add', text: B[j] })
      j++
    }
  }
  while (i < n) out.push({ type: 'del', text: A[i++] })
  while (j < m) out.push({ type: 'add', text: B[j++] })
  return out
}

const diff = computed(() =>
  selected.value ? diffLines(selected.value.content ?? '', props.source?.currentContent ?? '') : [],
)
const diffCount = computed(() => ({
  add: diff.value.filter((l) => l.type === 'add').length,
  del: diff.value.filter((l) => l.type === 'del').length,
}))

defineExpose({ open })
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="props.source?.title || '历史版本'"
    width="920px"
    top="6vh"
    destroy-on-close
  >
    <el-table
      v-loading="loading"
      :data="versions"
      stripe
      size="small"
      highlight-current-row
      @current-change="row => row && view(row as ContentVersionVO)"
    >
      <el-table-column label="版本" width="90" align="center">
        <template #default="{ row }">
          <span class="oj-num ver-no">v{{ row.versionNo }}</span>
        </template>
      </el-table-column>
      <el-table-column label="动作" width="100" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="actionTag(row.action)" effect="plain">
            {{ actionLabel(row.action) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作人" width="140">
        <template #default="{ row }"><UserName :user-id="row.operatorId" :name="row.operatorName || '-'" plain /></template>
      </el-table-column>
      <el-table-column label="时间" width="170">
        <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="标题" min-width="160" show-overflow-tooltip>
        <template #default="{ row }">{{ row.title || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="150" align="center">
        <template #default="{ row }">
          <el-button size="small" text :icon="View" @click.stop="view(row as ContentVersionVO)">查看</el-button>
          <el-button
            v-if="props.source?.canRollback && props.source?.rollback"
            size="small"
            text
            type="warning"
            :icon="RefreshLeft"
            :loading="rollingBack"
            @click.stop="doRollback(row as ContentVersionVO)"
          >回滚</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-alert v-if="loadError" title="历史版本加载失败" type="error" :closable="false">
      <el-button link type="primary" @click="load">重试</el-button>
    </el-alert>
    <el-empty
      v-else-if="!loading && versions.length === 0"
      description="暂无历史版本（首次编辑/删除后才会留档）"
      :image-size="80"
    />

    <!-- 版本正文 / diff -->
    <div v-if="selected" v-loading="detailLoading" class="ver-detail">
      <div class="ver-detail-head">
        <span class="ver-detail-title">版本 v{{ selected.versionNo }}</span>
        <el-tag size="small" :type="actionTag(selected.action)" effect="plain">
          {{ actionLabel(selected.action) }}
        </el-tag>
        <span class="ver-detail-meta"><UserName :user-id="selected.operatorId" :name="selected.operatorName || '-'" plain /> · {{ formatDateTime(selected.createdAt) }}</span>
      </div>
      <p v-if="selected.title" class="ver-detail-subject">标题：{{ selected.title }}</p>
      <el-tabs v-model="tab">
        <el-tab-pane label="版本正文" name="content">
          <pre class="ver-text">{{ selected.content || '（空）' }}</pre>
        </el-tab-pane>
        <el-tab-pane name="diff">
          <template #label>
            <span>与当前对比 <el-tag v-if="diffCount.del" size="small" type="danger" effect="plain">-{{ diffCount.del }}</el-tag>
              <el-tag v-if="diffCount.add" size="small" type="success" effect="plain">+{{ diffCount.add }}</el-tag></span>
          </template>
          <div class="diff-hint">左为历史版本、右为当前内容：<span class="del-mark">红=历史版本有、当前已删</span>；<span class="add-mark">绿=当前新增</span></div>
          <pre class="diff-box"><span
            v-for="(l, idx) in diff"
            :key="idx"
            class="diff-line"
            :class="l.type"
          >{{ l.type === 'add' ? '+' : l.type === 'del' ? '-' : ' ' }} {{ l.text }}
</span></pre>
        </el-tab-pane>
      </el-tabs>
    </div>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.ver-no {
  font-weight: 600;
  color: var(--oj-accent);
}

.ver-detail {
  margin-top: 16px;
  border-top: 1px solid var(--oj-border);
  padding-top: 12px;
}

.ver-detail-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.ver-detail-title {
  font-weight: 600;
  color: var(--oj-text);
}

.ver-detail-meta {
  font-size: 12.5px;
  color: var(--oj-text-muted);
}

.ver-detail-subject {
  margin: 8px 0 0;
  font-size: 13px;
  color: var(--oj-text-secondary);
  word-break: break-word;
}

.ver-text {
  margin: 0;
  max-height: 360px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13px;
  line-height: 1.6;
  background: var(--oj-bg-soft, #f7f8fa);
  border-radius: 6px;
  padding: 10px 12px;
}

.diff-hint {
  font-size: 12.5px;
  color: var(--oj-text-muted);
  margin-bottom: 8px;
}

.del-mark {
  color: #f56c6c;
}

.add-mark {
  color: #4a9e4b;
}

.diff-box {
  margin: 0;
  max-height: 360px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13px;
  line-height: 1.6;
  font-family: var(--oj-font-mono, monospace);
  background: var(--oj-bg-soft, #f7f8fa);
  border-radius: 6px;
  padding: 8px 10px;
}

.diff-line {
  display: block;
}

.diff-line.add {
  background: #eaf7ea;
  color: #2e7d32;
}

.diff-line.del {
  background: #fdecec;
  color: #c62828;
}

.diff-line.same {
  color: var(--oj-text-secondary);
}
</style>
