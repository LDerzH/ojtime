<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Edit, Refresh, Search, View } from '@element-plus/icons-vue'
import {
  adminBatchDeletePastes,
  adminDeletePaste,
  adminFullPasteUrl,
  adminGetPaste,
  adminListPastes,
  adminPasteStats,
  adminUpdatePaste,
} from '@/api/pasteAdmin'
import type { AdminPasteDetailVO, AdminPasteListItemVO, AdminPasteStatsVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import MarkdownView from '@/components/MarkdownView.vue'

/**
 * 云剪贴板后台管理（权限点 paste.manage）。
 *
 * - 顶部统计：总数 / 公开 / 私有 / 今日新增 / 占用存储。
 * - 列表：多选 + 短码复制/跳转 + 查看（抽屉 Markdown 渲染）/ 编辑 / 删除，支持批量删除。
 * - 管理员可看任意条目（含 private）。
 */

// ---------------------------------------------------------------------------
// 统计
// ---------------------------------------------------------------------------
const stats = ref<AdminPasteStatsVO | null>(null)
const statsLoading = ref(false)

async function loadStats() {
  statsLoading.value = true
  try {
    stats.value = await adminPasteStats()
  } finally {
    statsLoading.value = false
  }
}

/** 字节 → 人类可读（KB / MB / GB）。 */
function formatBytes(bytes: number | null | undefined): string {
  const b = bytes ?? 0
  if (b < 1024) return `${b} B`
  const kb = b / 1024
  if (kb < 1024) return `${kb.toFixed(1)} KB`
  const mb = kb / 1024
  if (mb < 1024) return `${mb.toFixed(2)} MB`
  return `${(mb / 1024).toFixed(2)} GB`
}

// ---------------------------------------------------------------------------
// 列表
// ---------------------------------------------------------------------------
const rows = ref<AdminPasteListItemVO[]>([])
const total = ref(0)
const loading = ref(false)
const listFailed = ref(false)
let listRequest = 0
const state = reactive({
  kw: '',
  visibility: '' as '' | 'private' | 'public',
  page: 1,
  size: 20,
})

const VIS_LABEL: Record<string, string> = { private: '私有', public: '公开' }
const VIS_TAG: Record<string, 'info' | 'success'> = { private: 'info', public: 'success' }

async function loadList() {
  const request = ++listRequest
  loading.value = true
  listFailed.value = false
  try {
    const data = await adminListPastes({
      keyword: state.kw.trim() || undefined,
      visibility: state.visibility || undefined,
      page: state.page,
      size: state.size,
    })
    if (request !== listRequest) return
    rows.value = data.items
    total.value = data.total
  } catch {
    if (request !== listRequest) return
    rows.value = []
    total.value = 0
    listFailed.value = true
  } finally {
    if (request === listRequest) loading.value = false
  }
}

function search() {
  state.page = 1
  loadList()
}

function refreshAll() {
  loadStats()
  loadList()
}

// ---------------------------------------------------------------------------
// 多选 / 批量删除
// ---------------------------------------------------------------------------
const selection = ref<AdminPasteListItemVO[]>([])
const selectedIds = computed(() => selection.value.map((r) => r.id))

function onSelectionChange(val: AdminPasteListItemVO[]) {
  selection.value = val
}

async function batchDelete() {
  if (!selectedIds.value.length) return
  await ElMessageBox.confirm(
    `确定删除选中的 ${selectedIds.value.length} 条剪贴板？此操作不可撤销！`,
    '批量删除',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
  )
  const n = await adminBatchDeletePastes({ ids: selectedIds.value })
  ElMessage.success(`已删除 ${n} 条`)
  selection.value = []
  refreshAll()
}

// ---------------------------------------------------------------------------
// 短码复制 / 跳转
// ---------------------------------------------------------------------------
async function copyShortId(row: AdminPasteListItemVO) {
  const url = adminFullPasteUrl(row.shortId)
  try {
    await navigator.clipboard.writeText(url)
    ElMessage.success('链接已复制')
  } catch {
    // 降级：兼容非安全上下文
    const ta = document.createElement('textarea')
    ta.value = url
    document.body.appendChild(ta)
    ta.select()
    document.execCommand('copy')
    document.body.removeChild(ta)
    ElMessage.success('链接已复制')
  }
}

// ---------------------------------------------------------------------------
// 查看（抽屉）
// ---------------------------------------------------------------------------
const detailDrawer = reactive({ visible: false, loading: false, data: null as AdminPasteDetailVO | null })

async function openView(row: AdminPasteListItemVO) {
  detailDrawer.visible = true
  detailDrawer.loading = true
  detailDrawer.data = null
  try {
    detailDrawer.data = await adminGetPaste(row.id)
  } finally {
    detailDrawer.loading = false
  }
}

// ---------------------------------------------------------------------------
// 编辑
// ---------------------------------------------------------------------------
const editDialog = reactive({
  visible: false,
  saving: false,
  id: 0,
  title: '',
  content: '',
  visibility: 'private' as 'private' | 'public',
})

async function openEdit(row: AdminPasteListItemVO) {
  editDialog.id = row.id
  editDialog.saving = false
  // 拉详情取全文
  const d = await adminGetPaste(row.id)
  editDialog.title = d.title ?? ''
  editDialog.content = d.content ?? ''
  editDialog.visibility = d.visibility
  editDialog.visible = true
}

async function submitEdit() {
  if (!editDialog.content.trim()) {
    ElMessage.warning('内容不能为空')
    return
  }
  editDialog.saving = true
  try {
    await adminUpdatePaste(editDialog.id, {
      title: editDialog.title.trim() || null,
      content: editDialog.content,
      visibility: editDialog.visibility,
    })
    ElMessage.success('已保存')
    editDialog.visible = false
    refreshAll()
  } finally {
    editDialog.saving = false
  }
}

// ---------------------------------------------------------------------------
// 删除
// ---------------------------------------------------------------------------
async function removeRow(row: AdminPasteListItemVO) {
  await ElMessageBox.confirm(
    `确定删除剪贴板「${row.title || row.shortId}」？此操作不可撤销！`,
    '删除',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
  )
  await adminDeletePaste(row.id)
  ElMessage.success('已删除')
  refreshAll()
}

onMounted(refreshAll)
</script>

<template>
  <div class="paste-manage">
    <!-- 统计卡片 -->
    <div v-loading="statsLoading" class="stat-row">
      <div class="stat-box">
        <span class="stat-num">{{ stats?.total ?? 0 }}</span>
        <span class="stat-label">总数</span>
      </div>
      <div class="stat-box">
        <span class="stat-num">{{ stats?.publicCount ?? 0 }}</span>
        <span class="stat-label">公开</span>
      </div>
      <div class="stat-box">
        <span class="stat-num">{{ stats?.privateCount ?? 0 }}</span>
        <span class="stat-label">私有</span>
      </div>
      <div class="stat-box">
        <span class="stat-num">{{ stats?.todayCount ?? 0 }}</span>
        <span class="stat-label">今日新增</span>
      </div>
      <div class="stat-box">
        <span class="stat-num">{{ formatBytes(stats?.totalBytes) }}</span>
        <span class="stat-label">占用存储</span>
      </div>
    </div>

    <!-- 筛选栏 -->
    <div class="toolbar">
      <el-input
        v-model="state.kw"
        placeholder="搜索标题 / 内容 / 作者"
        clearable
        style="width: 240px"
        @keyup.enter="search"
      >
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-radio-group v-model="state.visibility" @change="search">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button value="public">公开</el-radio-button>
        <el-radio-button value="private">私有</el-radio-button>
      </el-radio-group>
      <el-button :icon="Search" @click="search">查询</el-button>
      <el-button :icon="Refresh" @click="refreshAll">刷新</el-button>
      <div class="spacer" />
      <el-button
        v-if="selectedIds.length"
        type="danger"
        :icon="Delete"
        @click="batchDelete"
      >
        批量删除（{{ selectedIds.length }}）
      </el-button>
    </div>

    <!-- 表格 -->
    <el-table
      v-loading="loading"
      :data="rows"
      border
      stripe
      row-key="id"
      @selection-change="onSelectionChange"
    >
      <el-table-column type="selection" width="46" />
      <el-table-column prop="id" label="ID" width="80" />
      <!-- @vue-generic {AdminPasteListItemVO} -->
      <el-table-column label="短码" width="150">
        <template #default="{ row }">
          <el-tooltip content="点击复制完整链接" placement="top">
            <span class="short-id" @click="copyShortId(row)">{{ row.shortId }}</span>
          </el-tooltip>
          <a class="short-link" :href="`/paste/${row.shortId}`" target="_blank" rel="noopener">↗</a>
        </template>
      </el-table-column>
      <el-table-column label="标题" min-width="160" show-overflow-tooltip>
        <template #default="{ row }">
          <span v-if="row.title">{{ row.title }}</span>
          <span v-else class="cell-muted">（无标题）</span>
        </template>
      </el-table-column>
      <el-table-column label="作者" width="140">
        <template #default="{ row }"><UserName :user-id="row.authorId" :name="row.authorName || ('#' + row.authorId)" plain /></template>
      </el-table-column>
      <el-table-column label="可见性" width="90">
        <template #default="{ row }">
          <el-tag :type="VIS_TAG[row.visibility] || 'info'" size="small">
            {{ VIS_LABEL[row.visibility] || row.visibility }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="大小" width="100">
        <template #default="{ row }">{{ formatBytes(row.contentBytes) }}</template>
      </el-table-column>
      <el-table-column label="创建时间" width="160">
        <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="更新时间" width="160">
        <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
      </el-table-column>
      <!-- @vue-generic {AdminPasteListItemVO} -->
      <el-table-column label="操作" width="190" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" :icon="View" @click="openView(row)">查看</el-button>
          <el-button link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" :icon="Delete" @click="removeRow(row)">删除</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty :description="listFailed ? '云剪贴板列表加载失败' : '暂无剪贴板数据'" :image-size="80">
          <el-button v-if="listFailed" @click="loadList">重试</el-button>
        </el-empty>
      </template>
    </el-table>

    <el-pagination
      class="pager"
      layout="total, sizes, prev, pager, next"
      :total="total"
      :current-page="state.page"
      :page-size="state.size"
      :page-sizes="[10, 20, 50, 100]"
      @current-change="(p: number) => { state.page = p; loadList() }"
      @size-change="(s: number) => { state.size = s; state.page = 1; loadList() }"
    />

    <!-- 查看抽屉 -->
    <el-drawer
      v-model="detailDrawer.visible"
      title="剪贴板详情"
      size="60%"
      :destroy-on-close="true"
    >
      <div v-loading="detailDrawer.loading" class="detail-body">
        <template v-if="detailDrawer.data">
          <div class="detail-meta">
            <div class="meta-line">
              <span class="meta-key">ID</span>
              <span>{{ detailDrawer.data.id }}</span>
            </div>
            <div class="meta-line">
              <span class="meta-key">短码</span>
              <span class="short-id" @click="copyShortId({ shortId: detailDrawer.data!.shortId } as AdminPasteListItemVO)">
                {{ detailDrawer.data.shortId }}
              </span>
              <a class="short-link" :href="`/paste/${detailDrawer.data.shortId}`" target="_blank" rel="noopener">打开 ↗</a>
            </div>
            <div class="meta-line">
              <span class="meta-key">标题</span>
              <span>{{ detailDrawer.data.title || '（无标题）' }}</span>
            </div>
            <div class="meta-line">
              <span class="meta-key">作者</span>
              <span><UserName :user-id="detailDrawer.data.ownerId" :name="detailDrawer.data.ownerName || ('#' + detailDrawer.data.ownerId)" plain /></span>
            </div>
            <div class="meta-line">
              <span class="meta-key">可见性</span>
              <el-tag :type="VIS_TAG[detailDrawer.data.visibility] || 'info'" size="small">
                {{ VIS_LABEL[detailDrawer.data.visibility] }}
              </el-tag>
              <span class="meta-key" style="margin-left: 16px">大小</span>
              <span>{{ formatBytes(detailDrawer.data.contentBytes) }}</span>
            </div>
            <div class="meta-line">
              <span class="meta-key">创建</span>
              <span>{{ formatDateTime(detailDrawer.data.createdAt) }}</span>
              <span class="meta-key" style="margin-left: 16px">更新</span>
              <span>{{ formatDateTime(detailDrawer.data.updatedAt) }}</span>
            </div>
          </div>
          <el-divider content-position="left">内容（Markdown 渲染）</el-divider>
          <div class="md-wrap">
            <MarkdownView :content="detailDrawer.data.content" />
          </div>
        </template>
      </div>
    </el-drawer>

    <!-- 编辑弹窗 -->
    <el-dialog v-model="editDialog.visible" title="编辑剪贴板" width="720px">
      <el-form label-width="80px">
        <el-form-item label="标题">
          <el-input v-model="editDialog.title" maxlength="200" show-word-limit placeholder="可留空" />
        </el-form-item>
        <el-form-item label="可见性">
          <el-radio-group v-model="editDialog.visibility">
            <el-radio value="private">私有</el-radio>
            <el-radio value="public">公开</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="内容">
          <el-input
            v-model="editDialog.content"
            type="textarea"
            :rows="16"
            placeholder="Markdown 原文，上限 100KB"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="editDialog.saving" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.paste-manage {
  padding: 4px 0 24px;
}

.stat-row {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(130px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.stat-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 14px 8px;
  border: 1px solid var(--oj-border, #e4e7ed);
  border-radius: 8px;
  background: var(--oj-surface, #fff);
}

.stat-num {
  font-size: 22px;
  font-weight: 700;
  color: var(--oj-text);
  line-height: 1.2;
}

.stat-label {
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-bottom: 14px;
}

.spacer {
  flex: 1;
}

.pager {
  margin-top: 14px;
  justify-content: flex-end;
}

.short-id {
  font-family: var(--oj-font-mono, monospace);
  cursor: pointer;
  color: var(--el-color-primary);
}

.short-id:hover {
  text-decoration: underline;
}

.short-link {
  margin-left: 6px;
  color: var(--oj-text-muted);
  text-decoration: none;
}

.cell-muted {
  color: var(--oj-text-muted);
}

.detail-body {
  min-height: 200px;
}

.detail-meta {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.meta-line {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  color: var(--oj-text);
}

.meta-key {
  color: var(--oj-text-muted);
  min-width: 52px;
}

.md-wrap {
  padding: 4px 2px;
}
</style>
