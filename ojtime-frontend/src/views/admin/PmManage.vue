<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  deletePm,
  getConversation,
  listAllThreads,
  listPmRecycle,
  restorePm,
} from '@/api/pmAdmin'
import { batchPmDelete } from '@/api/batch'
import { searchUsers } from '@/api/message'
import type {
  AdminPmMessageVO,
  AdminThreadVO,
  BatchResultVO,
  UserSearchVO,
} from '@/types/api'
import {
  threadARealname,
  threadAUsername,
  threadBRealname,
  threadBUsername,
} from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import BatchResultPanel from '@/components/admin/BatchResultPanel.vue'

/**
 * 私信管理（管理侧，权限点 pm.view / pm.delete / pm.restore）。
 *
 * - 会话：`GET /api/admin/pm/threads`（全部会话，可按 userId 过滤）
 *         右侧对话 `GET /api/admin/pm/with/{a}/{b}?includeDeleted=&page=&size=`
 * - 软删：`DELETE /api/admin/pm/{id}`；恢复：`POST /api/admin/pm/{id}/restore`
 * - 回收站：`GET /api/admin/pm/recycle`
 *
 * ⚠️ 后端 AdminThreadVO 的字段名经 Jackson legacy 命名后为
 * ausername / arealname / busername / brealname（已在 VPS 实测），
 * 通过 types/api.ts 的 threadXxx 辅助函数兜底读取。
 */

const userStore = useUserStore()

const activeTab = ref<'threads' | 'recycle'>('threads')

// ---------------------------------------------------------------------------
// 会话列表（左）
// ---------------------------------------------------------------------------
const threadLoading = ref(false)
const threads = ref<AdminThreadVO[]>([])
const threadTotal = ref(0)
const threadQuery = reactive({
  page: 1,
  size: 20,
  userId: undefined as number | undefined,
})

/** 右侧当前会话 */
const selectedThread = ref<AdminThreadVO | null>(null)

function nameA(t: AdminThreadVO): string {
  const rn = threadARealname(t)
  return rn ? `${threadAUsername(t)}（${rn}）` : threadAUsername(t)
}
function nameB(t: AdminThreadVO): string {
  const rn = threadBRealname(t)
  return rn ? `${threadBUsername(t)}（${rn}）` : threadBUsername(t)
}

async function loadThreads() {
  threadLoading.value = true
  try {
    const data = await listAllThreads({
      userId: threadQuery.userId,
      page: threadQuery.page,
      size: threadQuery.size,
    })
    threads.value = data.items
    threadTotal.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    threadLoading.value = false
  }
}

// 按用户过滤（远程搜索选择）
const userOptions = ref<UserSearchVO[]>([])
const userSearching = ref(false)

function userLabel(u: UserSearchVO): string {
  return u.realname ? `${u.username}（${u.realname}）` : u.username
}

async function searchUsersRemote(keyword: string) {
  const kw = keyword.trim()
  if (!kw) {
    userOptions.value = []
    return
  }
  userSearching.value = true
  try {
    userOptions.value = await searchUsers(kw)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    userSearching.value = false
  }
}

function onFilterUserChange(uid: number | null | undefined) {
  threadQuery.userId = uid ?? undefined
  threadQuery.page = 1
  selectedThread.value = null
  convItems.value = []
  convTotal.value = 0
  loadThreads()
}

function clearThreadFilter() {
  onFilterUserChange(undefined)
}

// ---------------------------------------------------------------------------
// 查看消息完整内容（点击内容列弹出）
// ---------------------------------------------------------------------------
const contentDialogVisible = ref(false)
const contentDialogRow = ref<AdminPmMessageVO | null>(null)

function openContent(row: AdminPmMessageVO) {
  contentDialogRow.value = row
  contentDialogVisible.value = true
}

// ---------------------------------------------------------------------------
// 对话详情（右）
// ---------------------------------------------------------------------------
const convLoading = ref(false)
const convItems = ref<AdminPmMessageVO[]>([])
const convTotal = ref(0)
const convQuery = reactive({
  page: 1,
  size: 50,
  includeDeleted: false,
})

async function loadConversation() {
  const t = selectedThread.value
  if (!t) return
  convLoading.value = true
  try {
    const data = await getConversation(t.pairA, t.pairB, {
      includeDeleted: convQuery.includeDeleted,
      page: convQuery.page,
      size: convQuery.size,
    })
    convItems.value = data.items
    convTotal.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    convLoading.value = false
  }
}

function openThread(t: AdminThreadVO) {
  selectedThread.value = t
  convQuery.page = 1
  loadConversation()
}

function onIncludeDeletedChange() {
  convQuery.page = 1
  loadConversation()
}

// 批量删除（软删；阶段100 并入本页）
const convSelection = ref<AdminPmMessageVO[]>([])
const convSelectionCount = computed(() => convSelection.value.length)
const convDeletingBatch = ref(false)
const convBatchResult = ref<BatchResultVO | null>(null)

function handleConvSelectionChange(rows: AdminPmMessageVO[]) {
  convSelection.value = rows
}

/** 已删除的行不可再选（避免重复软删） */
function convSelectable(row: AdminPmMessageVO): boolean {
  return !row.deletedAt
}

async function handleBatchDelete() {
  const ids = convSelection.value.map((r) => r.id)
  if (!ids.length) {
    ElMessage.warning('请先勾选要删除的私信')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认删除选中的 ${ids.length} 条私信？删除后可在「回收站」恢复。`,
      '批量删除确认',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  convDeletingBatch.value = true
  try {
    convBatchResult.value = await batchPmDelete(ids)
    ElMessage.success('删除操作完成')
    convSelection.value = []
    loadConversation()
    loadThreads()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    convDeletingBatch.value = false
  }
}

// 软删 / 恢复（对话内）
async function handleDelete(row: AdminPmMessageVO) {
  try {
    await ElMessageBox.confirm('确认删除这条私信？删除后可在「回收站」恢复。', '删除确认', {
      type: 'warning',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await deletePm(row.id)
    ElMessage.success('已删除')
    loadConversation()
    loadThreads()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

async function handleRestore(row: AdminPmMessageVO) {
  try {
    await restorePm(row.id)
    ElMessage.success('已恢复')
    loadRecycle()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

// ---------------------------------------------------------------------------
// 回收站
// ---------------------------------------------------------------------------
const recycleLoading = ref(false)
const recycleItems = ref<AdminPmMessageVO[]>([])
const recycleTotal = ref(0)
const recycleQuery = reactive({ page: 1, size: 20 })
const recycleSelection = ref<AdminPmMessageVO[]>([])
const restoringBatch = ref(false)

const selectedRecycleCount = computed(() => recycleSelection.value.length)

async function loadRecycle() {
  recycleLoading.value = true
  try {
    const data = await listPmRecycle({ page: recycleQuery.page, size: recycleQuery.size })
    recycleItems.value = data.items
    recycleTotal.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    recycleLoading.value = false
  }
}

function handleRecycleSelectionChange(rows: AdminPmMessageVO[]) {
  recycleSelection.value = rows
}

async function handleBatchRestore() {
  if (!recycleSelection.value.length) {
    ElMessage.warning('请先勾选要恢复的私信')
    return
  }
  const ids = recycleSelection.value.map((r) => r.id)
  try {
    await ElMessageBox.confirm(`确认恢复选中的 ${ids.length} 条私信？`, '批量恢复确认', {
      type: 'warning',
      confirmButtonText: '确认恢复',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  restoringBatch.value = true
  let ok = 0
  let fail = 0
  // 逐条串行恢复，避免瞬时并发打满（单条失败不中断）
  for (const id of ids) {
    try {
      await restorePm(id)
      ok += 1
    } catch {
      fail += 1
    }
  }
  restoringBatch.value = false
  recycleSelection.value = []
  if (fail === 0) ElMessage.success(`已恢复 ${ok} 条`)
  else ElMessage.warning(`恢复完成：成功 ${ok} 条，失败 ${fail} 条`)
  loadRecycle()
}

// ---------------------------------------------------------------------------
// Tab 切换
// ---------------------------------------------------------------------------
function onTabChange(name: string | number) {
  if (name === 'threads' && !threads.value.length) loadThreads()
  if (name === 'recycle' && !recycleItems.value.length) loadRecycle()
}

onMounted(() => {
  loadThreads()
})
</script>

<template>
  <div class="pm-manage">
    <div class="page-head">
      <div class="oj-eyebrow">admin.pm</div>
      <h1 class="page-title">私信管理</h1>
      <p class="page-sub">查看任意用户会话、软删 / 恢复私信；回收站保留 90 天。</p>
    </div>

    <el-card shadow="never">
      <el-tabs v-model="activeTab" @tab-change="onTabChange">
        <!-- ============ 会话 ============ -->
        <el-tab-pane label="会话" name="threads">
          <div class="pm-layout">
            <!-- 左：会话列表 -->
            <div class="thread-panel">
              <div class="thread-filter">
                <el-select
                  v-model="threadQuery.userId"
                  placeholder="按用户筛选会话"
                  clearable
                  filterable
                  remote
                  reserve-keyword
                  :remote-method="searchUsersRemote"
                  :loading="userSearching"
                  class="w-full"
                  @change="onFilterUserChange"
                >
                  <el-option
                    v-for="u in userOptions"
                    :key="u.id"
                    :label="userLabel(u)"
                    :value="u.id"
                  />
                </el-select>
                <el-button
                  v-if="threadQuery.userId != null"
                  link
                  type="primary"
                  class="clear-filter"
                  @click="clearThreadFilter"
                >
                  清除筛选
                </el-button>
              </div>

              <div v-loading="threadLoading" class="thread-list">
                <button
                  v-for="t in threads"
                  :key="`${t.pairA}-${t.pairB}`"
                  type="button"
                  class="thread-item"
                  :class="{ active: selectedThread && selectedThread.pairA === t.pairA && selectedThread.pairB === t.pairB }"
                  @click="openThread(t)"
                >
                  <span class="thread-users">{{ nameA(t) }} ↔ {{ nameB(t) }}</span>
                  <span class="thread-last">{{ t.lastContent || '（无消息）' }}</span>
                  <span class="thread-time">{{ formatDateTime(t.lastAt) }}</span>
                </button>
                <el-empty v-if="!threadLoading && !threads.length" description="暂无会话" />
              </div>

              <div class="thread-pager">
                <el-pagination
                  v-model:current-page="threadQuery.page"
                  v-model:page-size="threadQuery.size"
                  :total="threadTotal"
                  :page-sizes="[10, 20, 50]"
                  small
                  layout="prev, pager, next"
                  @current-change="loadThreads"
                />
              </div>
            </div>

            <!-- 右：对话详情 -->
            <div class="conv-panel">
              <template v-if="selectedThread">
                <div class="conv-head">
                  <span class="conv-title">
                    {{ nameA(selectedThread) }} ↔ {{ nameB(selectedThread) }}
                  </span>
                  <el-switch
                    v-model="convQuery.includeDeleted"
                    active-text="显示已删除"
                    @change="onIncludeDeletedChange"
                  />
                </div>
                <div v-if="userStore.can('pm.delete')" class="conv-actions">
                  <span v-if="convSelectionCount > 0" class="batch-info">
                    已选 <b class="oj-num">{{ convSelectionCount }}</b> 条
                  </span>
                  <el-button
                    type="danger"
                    plain
                    :disabled="!convSelectionCount"
                    :loading="convDeletingBatch"
                    @click="handleBatchDelete"
                  >
                    批量删除
                  </el-button>
                </div>
                <el-table
                  v-loading="convLoading"
                  :data="convItems"
                  stripe
                  size="small"
                  @selection-change="handleConvSelectionChange"
                >
                  <el-table-column
                    v-if="userStore.can('pm.delete')"
                    type="selection"
                    width="46"
                    :selectable="convSelectable"
                  />
                  <el-table-column label="发件人" width="130" show-overflow-tooltip>
                    <template #default="{ row }"><UserName :user-id="row.fromId" :name="row.fromUsername" hide-badges /></template>
                  </el-table-column>
                  <el-table-column label="收件人" width="130" show-overflow-tooltip>
                    <template #default="{ row }"><UserName :user-id="row.toId" :name="row.toUsername" hide-badges /></template>
                  </el-table-column>
                  <!-- @vue-generic {AdminPmMessageVO} -->
                  <el-table-column label="内容" min-width="240" show-overflow-tooltip>
                    <template #default="{ row }">
                      <span class="content-clickable" @click="openContent(row)">{{ row.content }}</span>
                    </template>
                  </el-table-column>
                  <el-table-column label="题目" width="90">
                    <template #default="{ row }">
                      <span v-if="row.problemId">#{{ row.problemId }}</span>
                      <span v-else class="muted">-</span>
                    </template>
                  </el-table-column>
                  <el-table-column label="时间" width="150">
                    <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
                  </el-table-column>
                  <el-table-column label="状态" width="90" align="center">
                    <template #default="{ row }">
                      <el-tag v-if="row.deletedAt" size="small" type="danger" effect="plain">已删除</el-tag>
                      <el-tag v-else size="small" type="success" effect="plain">正常</el-tag>
                    </template>
                  </el-table-column>
                  <!-- @vue-generic {AdminPmMessageVO} -->
                  <el-table-column label="操作" width="90" fixed="right">
                    <template #default="{ row }">
                      <el-button
                        v-if="!row.deletedAt && userStore.can('pm.delete')"
                        size="small"
                        type="danger"
                        @click="handleDelete(row)"
                      >
                        删除
                      </el-button>
                    </template>
                  </el-table-column>
                  <template #empty>
                    <el-empty description="暂无消息" />
                  </template>
                </el-table>
                <BatchResultPanel :result="convBatchResult" unit="条私信" />
                <div class="pager">
                  <el-pagination
                    v-model:current-page="convQuery.page"
                    v-model:page-size="convQuery.size"
                    :total="convTotal"
                    :page-sizes="[20, 50, 100]"
                    layout="total, sizes, prev, pager, next"
                    @current-change="loadConversation"
                    @size-change="loadConversation"
                  />
                </div>
              </template>
              <el-empty v-else description="从左侧选择一个会话查看对话" />
            </div>
          </div>
        </el-tab-pane>

        <!-- ============ 回收站 ============ -->
        <el-tab-pane label="回收站" name="recycle">
          <div class="recycle-toolbar">
            <span v-if="selectedRecycleCount > 0" class="batch-info">
              已选 <b class="oj-num">{{ selectedRecycleCount }}</b> 条
            </span>
            <div class="recycle-actions">
              <el-button :icon="Refresh" @click="loadRecycle">刷新</el-button>
              <el-button
                v-if="userStore.can('pm.restore')"
                type="primary"
                :disabled="!selectedRecycleCount"
                :loading="restoringBatch"
                @click="handleBatchRestore"
              >
                批量恢复
              </el-button>
            </div>
          </div>

          <el-table
            v-loading="recycleLoading"
            :data="recycleItems"
            stripe
            @selection-change="handleRecycleSelectionChange"
          >
            <el-table-column type="selection" width="46" />
            <el-table-column label="发件人" width="120" show-overflow-tooltip>
              <template #default="{ row }"><UserName :user-id="row.fromId" :name="row.fromUsername" hide-badges /></template>
            </el-table-column>
            <el-table-column label="收件人" width="120" show-overflow-tooltip>
              <template #default="{ row }"><UserName :user-id="row.toId" :name="row.toUsername" hide-badges /></template>
            </el-table-column>
            <!-- @vue-generic {AdminPmMessageVO} -->
            <el-table-column label="内容" min-width="240" show-overflow-tooltip>
              <template #default="{ row }">
                <span class="content-clickable" @click="openContent(row)">{{ row.content }}</span>
              </template>
            </el-table-column>
            <el-table-column label="删除人" width="120" show-overflow-tooltip>
              <template #default="{ row }">
                {{ row.deletedBy ? '#' + row.deletedBy : '-' }}
              </template>
            </el-table-column>
            <el-table-column label="删除时间" width="160">
              <template #default="{ row }">{{ formatDateTime(row.deletedAt) }}</template>
            </el-table-column>
            <!-- @vue-generic {AdminPmMessageVO} -->
            <el-table-column label="操作" width="90" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-if="userStore.can('pm.restore')"
                  size="small"
                  @click="handleRestore(row)"
                >
                  恢复
                </el-button>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty description="回收站为空" />
            </template>
          </el-table>

          <div class="pager">
            <el-pagination
              v-model:current-page="recycleQuery.page"
              v-model:page-size="recycleQuery.size"
              :total="recycleTotal"
              :page-sizes="[10, 20, 50, 100]"
              layout="total, sizes, prev, pager, next, jumper"
              @current-change="loadRecycle"
              @size-change="loadRecycle"
            />
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 查看消息完整内容 -->
    <el-dialog
      v-model="contentDialogVisible"
      title="消息完整内容"
      width="560px"
      append-to-body
    >
      <div v-if="contentDialogRow" class="content-dialog">
        <div class="cd-meta">
          <span class="cd-label">发件人：</span><UserName :user-id="contentDialogRow.fromId" :name="contentDialogRow.fromUsername" plain />
          <span class="cd-arrow">→</span>
          <span class="cd-label">收件人：</span><UserName :user-id="contentDialogRow.toId" :name="contentDialogRow.toUsername" plain />
        </div>
        <div v-if="contentDialogRow.problemId" class="cd-meta">
          <span class="cd-label">关联题目：</span>#{{ contentDialogRow.problemId }}
        </div>
        <div class="cd-meta">
          <span class="cd-label">时间：</span>{{ formatDateTime(contentDialogRow.createdAt) }}
        </div>
        <div class="cd-body">{{ contentDialogRow.content }}</div>
      </div>
      <template #footer>
        <el-button @click="contentDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.pm-manage {
  min-height: 100%;
}

.page-head {
  margin-bottom: 20px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.muted {
  color: var(--oj-text-muted);
}

.w-full {
  width: 100%;
}

/* ---------- 会话布局 ---------- */
.pm-layout {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}

.thread-panel {
  width: 300px;
  flex-shrink: 0;
  border-right: 1px solid var(--oj-border);
  padding-right: 16px;
}

.thread-filter {
  margin-bottom: 10px;
}

.clear-filter {
  margin-top: 4px;
}

.thread-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-height: 120px;
  max-height: 560px;
  overflow-y: auto;
}

.thread-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  width: 100%;
  box-sizing: border-box;
  text-align: left;
  padding: 8px 10px;
  border: 1px solid transparent;
  border-radius: 3px;
  background: transparent;
  cursor: pointer;
  font-family: inherit;
  transition: background-color 0.15s, border-color 0.15s;
}

.thread-item:hover {
  background-color: var(--el-fill-color-light);
}

.thread-item.active {
  border-color: var(--oj-accent);
  background-color: var(--el-color-primary-light-9);
}

.thread-users {
  font-size: 13px;
  font-weight: 600;
  color: var(--oj-text);
}

.thread-last {
  font-size: 12px;
  color: var(--oj-text-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.thread-time {
  font-size: 11px;
  color: var(--oj-text-muted);
}

.thread-pager {
  margin-top: 8px;
  display: flex;
  justify-content: center;
}

.conv-panel {
  flex: 1;
  min-width: 0;
}

.conv-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.conv-title {
  font-weight: 700;
  font-family: var(--oj-font-serif);
  color: var(--oj-text);
}

.conv-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}

.conv-actions .el-button {
  margin-left: auto;
}

/* ---------- 回收站 ---------- */
.recycle-toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}

.recycle-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}

.batch-info {
  color: var(--oj-text-secondary);
  font-size: 14px;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 900px) {
  .pm-layout {
    flex-direction: column;
  }

  .thread-panel {
    width: 100%;
    border-right: none;
    border-bottom: 1px solid var(--oj-border);
    padding-right: 0;
    padding-bottom: 12px;
  }
}

/* 内容列可点击查看完整内容 */
.content-clickable {
  cursor: pointer;
  color: var(--oj-accent, #c0392b);
}
.content-clickable:hover {
  text-decoration: underline;
  text-underline-offset: 2px;
}

/* 完整内容弹窗 */
.content-dialog {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.cd-meta {
  font-size: 13px;
  color: var(--oj-text-secondary, #606266);
}
.cd-label {
  color: var(--oj-text-muted, #909399);
}
.cd-arrow {
  margin: 0 6px;
  color: var(--oj-text-muted, #909399);
}
.cd-body {
  margin-top: 6px;
  padding: 12px 14px;
  border: 1px solid var(--oj-border, #ebeef5);
  border-radius: 3px;
  background: var(--oj-card-bg, #fafafa);
  font-size: 14px;
  line-height: 1.7;
  color: var(--oj-text, #303133);
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 400px;
  overflow-y: auto;
}
</style>
