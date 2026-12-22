<script setup lang="ts">
import type { MuteScopeKey } from '@/types/api'
import { muteReasonPresets } from '@/constants/moderationReasons'
import ReasonPresets from '@/components/admin/ReasonPresets.vue'
import UserName from '@/components/UserName.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import {
  batchLiftUsers,
  batchMuteUsers,
  liftMute,
  listMuteUsers,
  muteHistory,
} from '@/api/mute'
import type { MuteBatchResultVO, MuteRowVO, MuteUserRowVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import MuteUserDialog from '@/components/admin/MuteUserDialog.vue'
import { useListQuery } from '@/composables/useListQuery'

/**
 * 禁言管理（管理侧，权限点 mute.apply / mute.lift）。
 *
 * - 列表主体 = 全部用户（`GET /api/admin/mute/users`，status / keyword / page / size）。
 * - 行内「禁言」→ MuteUserDialog（`POST /api/admin/mute`）。
 * - 行内「解封」→ `POST /api/admin/mute/{uid}/lift`（解除该用户全部生效禁言）。
 * - 行内「详情」→ `GET /api/admin/mute/{uid}/history`（该用户全部禁言记录）。
 * - 勾选 → 批量禁言 `POST /api/admin/mute/batch` / 批量解封 `POST /api/admin/mute/batch-lift`
 *   （已在禁言中 / 不可禁言 / 未禁言者自动跳过，返回 applied + skipped）。
 */

const route = useRoute()
const userStore = useUserStore()

const loading = ref(false)
const items = ref<MuteUserRowVO[]>([])
const total = ref(0)

const { state, reset: resetQuery } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
    status: 'all' as 'all' | 'muted' | 'unmuted',
    kw: '',
  },
  debounceKeys: ['kw'],
})

/** 禁言范围中文标签（与后端 MuteScope.labelZh 对齐） */
const SCOPE_LABEL: Record<string, string> = {
  post: '发帖 / 回复',
  solution: '发布题解',
  record: '提交评测',
  pm: '发送私信',
}

function scopeLabel(s: string): string {
  return SCOPE_LABEL[s] ?? s
}

async function load() {
  loading.value = true
  try {
    const data = await listMuteUsers({
      status: state.status,
      keyword: state.kw.trim() || undefined,
      page: state.page,
      size: state.size,
    })
    items.value = data.items
    total.value = data.total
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

// ---------------------------------------------------------------------------
// 状态展示
// ---------------------------------------------------------------------------
/** 剩余时长人性化：X 天 Y 小时 / Y 小时 Z 分 / Z 分。 */
function humanize(iso: string | null): string {
  if (!iso) return ''
  const ms = new Date(iso).getTime() - Date.now()
  if (ms <= 0) return '即将到期'
  const sec = Math.floor(ms / 1000)
  const days = Math.floor(sec / 86400)
  const hours = Math.floor((sec % 86400) / 3600)
  const mins = Math.floor((sec % 3600) / 60)
  if (days > 0) return `${days} 天 ${hours} 小时`
  if (hours > 0) return `${hours} 小时 ${mins} 分`
  return `${Math.max(1, mins)} 分`
}

function statusOf(row: MuteUserRowVO): { text: string; type: 'success' | 'warning' | 'danger' | 'info' } {
  if (!row.muted) return { text: '未禁言', type: 'info' }
  if (row.permanent) return { text: '永久禁言', type: 'danger' }
  return { text: `禁言中 · 剩余 ${humanize(row.expiresAt)}`, type: 'warning' }
}

// ---------------------------------------------------------------------------
// 单用户：禁言弹窗 / 解封
// ---------------------------------------------------------------------------
const muteDialogRef = ref<InstanceType<typeof MuteUserDialog>>()

function openMuteDialog(row: MuteUserRowVO) {
  muteDialogRef.value?.open({ id: row.userId, username: row.username })
}

function onMuteSuccess() {
  state.page = 1
  load()
}

const liftingId = ref<number | null>(null)

async function handleLift(row: MuteUserRowVO) {
  try {
    await ElMessageBox.confirm(
      `将解除用户「${row.username}」的全部生效禁言，确认？`,
      '解封确认',
      { type: 'warning', confirmButtonText: '确认解封', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  liftingId.value = row.userId
  try {
    await liftMute(row.userId)
    ElMessage.success('已解封')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    liftingId.value = null
  }
}

// ---------------------------------------------------------------------------
// 详情：禁言历史
// ---------------------------------------------------------------------------
const detailVisible = ref(false)
const detailLoading = ref(false)
const detailUser = ref<{ id: number; username: string } | null>(null)
const detailRows = ref<MuteRowVO[]>([])

async function openDetail(row: MuteUserRowVO) {
  detailUser.value = { id: row.userId, username: row.username }
  detailRows.value = []
  detailVisible.value = true
  detailLoading.value = true
  try {
    detailRows.value = await muteHistory(row.userId)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    detailLoading.value = false
  }
}

/** 历史记录状态：生效中 / 已解除 / 已过期 */
function histStatus(row: MuteRowVO): { text: string; type: 'success' | 'warning' | 'info' } {
  if (row.liftedAt) return { text: '已解除', type: 'info' }
  if (row.active && (row.expiresAt == null || new Date(row.expiresAt).getTime() > Date.now())) {
    return { text: '生效中', type: 'warning' }
  }
  return { text: '已过期', type: 'info' }
}

// ---------------------------------------------------------------------------
// 批量：禁言 / 解封
// ---------------------------------------------------------------------------
const selectedRows = ref<MuteUserRowVO[]>([])
const selectedCount = computed(() => selectedRows.value.length)
const selectedUids = computed(() => [...new Set(selectedRows.value.map((r) => r.userId))])

function handleSelectionChange(rows: MuteUserRowVO[]) {
  selectedRows.value = rows
}

const canBatchMute = computed(() => userStore.can('mute.apply'))
const canBatchUnmute = computed(() => userStore.can('mute.lift'))

/** 批量禁言：范围 / 时长选项 */
const SCOPE_OPTIONS = [
  { value: 'post', label: '发帖 / 回复' },
  { value: 'solution', label: '发布题解' },
  { value: 'record', label: '提交评测' },
  { value: 'pm', label: '发送私信' },
]
const DURATION_OPTIONS = [
  { value: 3600, label: '1 小时' },
  { value: 86400, label: '1 天' },
  { value: 604800, label: '7 天' },
  { value: 2592000, label: '30 天' },
  { value: 0, label: '永久' },
]

const batchMuteVisible = ref(false)
const batchMuteForm = reactive({
  scope: ['post'] as MuteScopeKey[],
  duration: 86400,
  reason: '',
})
const batchMuteSubmitting = ref(false)
const batchMuteResult = ref<MuteBatchResultVO | null>(null)
/** 本次批量禁言目标（打开弹窗时快照） */
const batchMuteUids = ref<number[]>([])

function openBatchMute() {
  if (!selectedUids.value.length) {
    ElMessage.warning('请先勾选用户')
    return
  }
  batchMuteUids.value = [...selectedUids.value]
  batchMuteForm.scope = ['post']
  batchMuteForm.duration = 86400
  batchMuteForm.reason = ''
  batchMuteResult.value = null
  batchMuteVisible.value = true
}

async function submitBatchMute() {
  if (!batchMuteUids.value.length) return
  if (!batchMuteForm.scope.length) {
    ElMessage.warning('请选择禁言范围')
    return
  }
  batchMuteSubmitting.value = true
  try {
    batchMuteResult.value = await batchMuteUsers({
      uids: batchMuteUids.value,
      scope: batchMuteForm.scope,
      durationSeconds: batchMuteForm.duration > 0 ? batchMuteForm.duration : null,
      reason: batchMuteForm.reason.trim(),
    })
    const r = batchMuteResult.value
    ElMessage.success(
      r.skipped.length
        ? `已禁言 ${r.applied.length} 人，已跳过 ${r.skipped.length} 人`
        : `已禁言 ${r.applied.length} 人`,
    )
    state.page = 1
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    batchMuteSubmitting.value = false
  }
}

const batchUnmuteSubmitting = ref(false)
const batchUnmuteResult = ref<MuteBatchResultVO | null>(null)

async function submitBatchUnmute() {
  const uids = selectedUids.value
  if (!uids.length) {
    ElMessage.warning('请先勾选用户')
    return
  }
  try {
    await ElMessageBox.confirm(
      `将解除选中 ${uids.length} 名用户的全部生效禁言，确认？`,
      '批量解封确认',
      { type: 'warning', confirmButtonText: '确认解封', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  batchUnmuteSubmitting.value = true
  try {
    batchUnmuteResult.value = await batchLiftUsers(uids)
    const r = batchUnmuteResult.value
    ElMessage.success(
      r.skipped.length
        ? `已解封 ${r.applied.length} 人，已跳过 ${r.skipped.length} 人`
        : `已解封 ${r.applied.length} 人`,
    )
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    batchUnmuteSubmitting.value = false
  }
}

watch(() => route.query, load, { deep: true })

onMounted(load)
</script>

<template>
  <div class="mute-manage">
    <div class="page-head">
      <div class="oj-eyebrow">admin.mute</div>
      <h1 class="page-title">禁言管理</h1>
      <p class="page-sub">全用户列表：按状态筛选，逐个或批量禁言 / 解封，查看禁言历史。</p>
    </div>

    <el-card shadow="never">
      <div class="toolbar">
        <div class="filter-bar">
          <el-select v-model="state.status" class="filter-status" @change="handleSearch">
            <el-option label="全部用户" value="all" />
            <el-option label="已禁言" value="muted" />
            <el-option label="未禁言" value="unmuted" />
          </el-select>
          <el-input
            v-model="state.kw"
            placeholder="用户名 / 实名 / UID"
            clearable
            class="filter-keyword"
            @keyup.enter="handleSearch"
          />
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
          <el-button
            v-if="selectedCount > 0 && canBatchMute"
            type="primary"
            plain
            @click="openBatchMute"
          >
            批量禁言（{{ selectedUids.length }} 人）
          </el-button>
          <el-button
            v-if="selectedCount > 0 && canBatchUnmute"
            type="warning"
            plain
            :loading="batchUnmuteSubmitting"
            @click="submitBatchUnmute"
          >
            批量解封（{{ selectedUids.length }} 人）
          </el-button>
        </div>
      </div>

      <el-table
        v-loading="loading"
        :data="items"
        stripe
        @selection-change="handleSelectionChange"
      >
        <el-table-column
          v-if="canBatchMute || canBatchUnmute"
          type="selection"
          width="46"
        />
        <el-table-column label="用户" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="oj-num"><UserName :user-id="row.userId" :name="row.username" plain /></span>
            <span class="muted">（#{{ row.userId }}）</span>
            <span v-if="row.realname" class="muted">· <UserName :user-id="row.userId" :name="row.realname" plain /></span>
          </template>
        </el-table-column>
        <!-- @vue-generic {MuteUserRowVO} -->
        <el-table-column label="状态" min-width="170">
          <template #default="{ row }">
            <el-tag size="small" :type="statusOf(row).type" effect="plain">
              {{ statusOf(row).text }}
            </el-tag>
            <el-tag v-if="row.status === 1" size="small" type="danger" effect="plain" class="scope-tag">
              账号已禁用
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="禁言范围" min-width="200">
          <template #default="{ row }">
            <template v-if="row.muted">
              <el-tag
                v-for="s in row.scope"
                :key="s"
                size="small"
                effect="plain"
                class="scope-tag"
              >
                {{ scopeLabel(s) }}
              </el-tag>
              <span v-if="!row.scope || !row.scope.length" class="muted">-</span>
            </template>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="到期时间" width="170">
          <template #default="{ row }">
            <template v-if="row.muted">
              <el-tag v-if="row.permanent" size="small" type="danger" effect="plain">永久</el-tag>
              <span v-else>{{ formatDateTime(row.expiresAt) }}</span>
            </template>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {MuteUserRowVO} -->
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="openDetail(row)">详情</el-button>
            <el-button
              v-if="canBatchMute"
              size="small"
              type="primary"
              plain
              @click="openMuteDialog(row)"
            >
              禁言
            </el-button>
            <el-button
              v-if="row.muted && canBatchUnmute"
              size="small"
              type="warning"
              :loading="liftingId === row.userId"
              @click="handleLift(row)"
            >
              解封
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无用户" />
        </template>
      </el-table>

      <!-- 批量解封结果 -->
      <div v-if="batchUnmuteResult" class="batch-result">
        <el-alert
          :type="batchUnmuteResult.skipped.length ? 'warning' : 'success'"
          :closable="false"
          show-icon
          class="result-alert"
        >
          <template #default>
            共处理 <b>{{ batchUnmuteResult.requested }}</b> 人，
            成功 <b class="ok">{{ batchUnmuteResult.applied.length }}</b>，
            跳过 <b class="fail">{{ batchUnmuteResult.skipped.length }}</b>。
          </template>
        </el-alert>
        <el-table
          v-if="batchUnmuteResult.skipped.length"
          :data="batchUnmuteResult.skipped"
          size="small"
          stripe
          class="fail-table"
        >
          <el-table-column label="用户" width="140">
            <template #default="{ row }">{{ row.uid ? '#' + row.uid : '-' }}</template>
          </el-table-column>
          <el-table-column label="跳过原因" prop="reason" min-width="260" show-overflow-tooltip />
        </el-table>
      </div>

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

    <MuteUserDialog ref="muteDialogRef" @success="onMuteSuccess" />

    <!-- 批量禁言弹窗 -->
    <el-dialog v-model="batchMuteVisible" title="批量禁言" width="520px">
      <p class="dialog-target">
        目标：{{ batchMuteUids.length }} 名用户
        <span class="muted">（#{{ batchMuteUids.join('、#') }}）</span>
      </p>
      <el-form label-width="72px">
        <el-form-item label="范围" required>
          <el-select v-model="batchMuteForm.scope" multiple class="full-select">
            <el-option
              v-for="s in SCOPE_OPTIONS"
              :key="s.value"
              :label="s.label"
              :value="s.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="时长">
          <el-select v-model="batchMuteForm.duration" class="small-select">
            <el-option
              v-for="d in DURATION_OPTIONS"
              :key="d.value"
              :label="d.label"
              :value="d.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="原因" required>
          <ReasonPresets :presets="muteReasonPresets(batchMuteForm.scope)" @select="batchMuteForm.reason = $event" />
          <el-input
            v-model="batchMuteForm.reason"
            type="textarea"
            :rows="2"
            maxlength="500"
            show-word-limit
            placeholder="填写具体原因，被禁言用户可查看"
          />
        </el-form-item>
      </el-form>
      <!-- 批量禁言结果 -->
      <div v-if="batchMuteResult" class="batch-result">
        <el-alert
          :type="batchMuteResult.skipped.length ? 'warning' : 'success'"
          :closable="false"
          show-icon
          class="result-alert"
        >
          <template #default>
            共处理 <b>{{ batchMuteResult.requested }}</b> 人，
            成功 <b class="ok">{{ batchMuteResult.applied.length }}</b>，
            跳过 <b class="fail">{{ batchMuteResult.skipped.length }}</b>
            <span v-if="batchMuteResult.skipped.length" class="muted">（已禁言 N 人已跳过）</span>。
          </template>
        </el-alert>
        <el-table
          v-if="batchMuteResult.skipped.length"
          :data="batchMuteResult.skipped"
          size="small"
          stripe
          class="fail-table"
        >
          <el-table-column label="用户" width="140">
            <template #default="{ row }">{{ row.uid ? '#' + row.uid : '-' }}</template>
          </el-table-column>
          <el-table-column label="跳过原因" prop="reason" min-width="260" show-overflow-tooltip />
        </el-table>
      </div>
      <template #footer>
        <el-button @click="batchMuteVisible = false">关闭</el-button>
        <el-button type="primary" :loading="batchMuteSubmitting" :disabled="!batchMuteForm.reason.trim()" @click="submitBatchMute">
          执行禁言
        </el-button>
      </template>
    </el-dialog>

    <!-- 禁言历史详情 -->
    <el-dialog v-model="detailVisible" title="禁言历史" width="720px">
      <p class="dialog-target">
        用户：<b class="oj-num"><UserName :user-id="detailUser?.id" :name="detailUser?.username" plain /></b>
        <span class="muted">（#{{ detailUser?.id }}）</span>
      </p>
      <el-table
        v-loading="detailLoading"
        :data="detailRows"
        size="small"
        stripe
        max-height="420"
      >
        <el-table-column label="禁言人" width="110" show-overflow-tooltip>
          <template #default="{ row }">
            <UserName :user-id="row.mutedBy" :name="row.mutedByName || (row.mutedBy ? '#' + row.mutedBy : '-')" plain />
          </template>
        </el-table-column>
        <el-table-column label="来源" width="100">
          <template #default="{ row }">
            <el-tag v-if="row.source === 'system'" size="small" type="warning" effect="dark">系统自动</el-tag>
            <el-tag v-else size="small" type="info" effect="plain">人工</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="范围" min-width="160">
          <template #default="{ row }">
            <el-tag
              v-for="s in row.scope"
              :key="s"
              size="small"
              effect="plain"
              class="scope-tag"
            >
              {{ scopeLabel(s) }}
            </el-tag>
            <span v-if="!row.scope || !row.scope.length" class="muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="原因" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.reason || '-' }}</template>
        </el-table-column>
        <el-table-column label="禁言时间" width="150">
          <template #default="{ row }">{{ formatDateTime(row.mutedAt) }}</template>
        </el-table-column>
        <el-table-column label="到期时间" width="150">
          <template #default="{ row }">
            <el-tag v-if="!row.expiresAt" size="small" type="danger" effect="plain">永久</el-tag>
            <span v-else>{{ formatDateTime(row.expiresAt) }}</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {MuteRowVO} -->
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="histStatus(row).type" effect="plain">
              {{ histStatus(row).text }}
            </el-tag>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无禁言记录" />
        </template>
      </el-table>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mute-manage {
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

.toolbar {
  margin-bottom: 16px;
}

.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
}

.filter-status {
  width: 130px;
}

.filter-keyword {
  width: 220px;
}

.dialog-target {
  margin: 0 0 12px;
  font-size: 13px;
  color: var(--oj-text);
  line-height: 1.6;
  word-break: break-all;
}

.full-select {
  width: 100%;
}

.small-select {
  width: 160px;
}

.muted {
  color: var(--oj-text-muted);
}

.scope-tag {
  margin-right: 4px;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.ok {
  color: var(--el-color-success);
}

.fail {
  color: var(--el-color-danger);
}

.batch-result {
  margin-top: 16px;
}

.result-alert {
  margin-bottom: 12px;
}

.fail-table {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
}
</style>
