<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { moderationReasons } from '@/constants/moderationReasons'
import { moderationPrompt } from '@/utils/moderationPrompt'
import { reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import {
  adminApproveBadgeOrder,
  adminFulfillOrder,
  adminListOrders,
  adminRejectBadgeOrder,
} from '@/api/shop'
import type { AdminOrderVO, CustomBadgeStyle } from '@/types/api'
import BadgeIcon from '@/components/BadgeIcon.vue'
import { formatDateTime } from '@/utils/format'

/**
 * 订单管理弹窗（商品管理页入口，权限点 coin.manage）。
 *
 * - 列表：`GET /api/admin/shop/orders`（全部订单，分页 + 状态 / 关键字 / 时间范围筛选）
 * - 发放：`POST /api/admin/shop/orders/{id}/fulfill`（仅待发放；置为已发放，不退币不扣币）
 * - 撤销发放：`POST /api/admin/shop/orders/{id}/unfulfill`（仅已发放；回退为待发放）
 * - 定制徽章审核（阶段60）：
 *     `POST /api/admin/shop/orders/{id}/approve-badge` 通过（生成专属徽章并授予）
 *     `POST /api/admin/shop/orders/{id}/reject-badge` 驳回（退币 + 订单取消）
 */

const visible = ref(false)
const loading = ref(false)
const items = ref<AdminOrderVO[]>([])
const total = ref(0)

const query = reactive({
  page: 1,
  size: 20,
  status: '' as string,
  keyword: '',
  range: [] as any[],
})

const STATUS_OPTIONS = [
  { value: 'PENDING', label: '待发放' },
  { value: 'DONE', label: '已发放' },
  { value: 'CANCELLED', label: '已取消' },
]

const STATUS_META: Record<string, { label: string; type: 'warning' | 'success' | 'info' }> = {
  PENDING: { label: '待发放', type: 'warning' },
  DONE: { label: '已发放', type: 'success' },
  CANCELLED: { label: '已取消', type: 'info' },
}

function statusLabel(s: string): string {
  return STATUS_META[s]?.label ?? s
}

function statusType(s: string): 'warning' | 'success' | 'info' {
  return STATUS_META[s]?.type ?? 'info'
}

// ---------------- 发放类型 / 定制审核状态（阶段60） ----------------

const GRANT_TYPE_LABELS: Record<string, string> = {
  none: '普通',
  badge_auto: '指定徽章',
  badge_custom: '专属定制',
}

function grantTypeLabel(t: string | null): string {
  if (!t) return '普通'
  return GRANT_TYPE_LABELS[t] ?? t
}

const GRANT_STATUS_META: Record<
  string,
  { label: string; type: 'warning' | 'success' | 'danger' | 'info' }
> = {
  PENDING_REVIEW: { label: '待审核', type: 'warning' },
  APPROVED: { label: '已通过', type: 'success' },
  REJECTED: { label: '已驳回', type: 'danger' },
}

function grantStatusLabel(s: string | null): string {
  if (!s) return ''
  return GRANT_STATUS_META[s]?.label ?? s
}

function grantStatusType(s: string): 'warning' | 'success' | 'danger' | 'info' {
  return GRANT_STATUS_META[s]?.type ?? 'info'
}

/** 定制内容预览的文字样式（背景 / 文字色 / 加粗） */
function previewStyle(style: CustomBadgeStyle): Record<string, string> {
  const s: Record<string, string> = {}
  if (style.bgColor) s.backgroundColor = style.bgColor
  if (style.textColor) s.color = style.textColor
  if (style.bold) s.fontWeight = '700'
  return s
}

async function load() {
  loading.value = true
  try {
    const data = await adminListOrders({
      page: query.page,
      size: query.size,
      status: query.status || undefined,
      keyword: query.keyword.trim() || undefined,
      from: query.range && query.range[0] ? new Date(query.range[0]).toISOString() : undefined,
      to: query.range && query.range[1] ? new Date(query.range[1]).toISOString() : undefined,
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
  query.page = 1
  load()
}

function handleReset() {
  query.status = ''
  query.keyword = ''
  query.range = []
  query.page = 1
  load()
}

async function handleFulfill(row: AdminOrderVO) {
  const who = row.username ?? (row.userId ? `#${row.userId}` : '该用户')
  try {
    await ElMessageBox.confirm(
      `确认为「${who}」发放商品「${row.goodsName}」×${row.quantity} 吗？发放后不可由学生取消。`,
      '发放确认',
      { confirmButtonText: '确认发放', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await adminFulfillOrder(row.id)
    ElMessage.success('已标记发放')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

/** 定制徽章：审核通过（生成专属徽章并授予）。 */
async function handleApprove(row: AdminOrderVO) {
  const who = row.username ?? (row.userId ? `#${row.userId}` : '该用户')
  const badge = row.customStyle?.name || row.goodsName
  try {
    await ElMessageBox.confirm(
      `确认通过「${who}」的定制徽章「${badge}」吗？通过后将生成专属徽章并授予该学生。`,
      '审核通过',
      { confirmButtonText: '确认通过', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await adminApproveBadgeOrder(row.id)
    ElMessage.success('已通过并发放专属徽章')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

/** 定制徽章：驳回（退币 + 订单取消）。 */
async function handleReject(row: AdminOrderVO) {
  let reason = ''
  try {
    reason = await moderationPrompt('驳回定制徽章', '理由将展示给学生，哇点会原路退回。',
      moderationReasons.badge, { confirm: '确认驳回' })
  } catch {
    return
  }
  try {
    await adminRejectBadgeOrder(row.id, reason)
    ElMessage.success('已驳回并退款')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

/** 由父组件调用：打开弹窗并重置筛选。 */
function open() {
  query.page = 1
  query.status = ''
  query.keyword = ''
  query.range = []
  items.value = []
  total.value = 0
  visible.value = true
  load()
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="订单管理" width="1100px" destroy-on-close>
    <div class="filter-bar">
      <el-select v-model="query.status" placeholder="状态" clearable class="filter-status">
        <el-option v-for="s in STATUS_OPTIONS" :key="s.value" :label="s.label" :value="s.value" />
      </el-select>
      <el-input
        v-model="query.keyword"
        placeholder="搜索 用户名 / 商品名"
        clearable
        class="filter-keyword"
        @keyup.enter="handleSearch"
      />
      <el-date-picker
        v-model="query.range"
        type="datetimerange"
        range-separator="至"
        start-placeholder="下单开始时间"
        end-placeholder="下单结束时间"
        class="filter-range"
      />
      <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
      <el-button :icon="Refresh" @click="handleReset">重置</el-button>
    </div>

    <el-table v-loading="loading" :data="items" stripe>
      <el-table-column label="用户" min-width="120">
        <template #default="{ row }">
          <UserName :user-id="row.userId" :name="row.username || (row.userId ? '#' + row.userId : '-')" plain />
        </template>
      </el-table-column>
      <el-table-column label="商品" min-width="150">
        <template #default="{ row }">{{ row.goodsName }}</template>
      </el-table-column>
      <el-table-column label="类型" width="140" align="center">
        <template #default="{ row }">
          <el-tag size="small" effect="plain">{{ grantTypeLabel(row.grantType) }}</el-tag>
          <el-tag
            v-if="row.grantType === 'badge_custom' && row.grantStatus && row.status !== 'CANCELLED'"
            size="small"
            :type="grantStatusType(row.grantStatus)"
            effect="plain"
            class="grant-status-tag"
          >
            {{ grantStatusLabel(row.grantStatus) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="定制内容" min-width="200">
        <template #default="{ row }">
          <div v-if="row.customStyle" class="custom-preview">
            <BadgeIcon
              :name="row.customStyle.icon"
              :size="18"
              :bg-color="row.customStyle.bgColor"
              :text-color="row.customStyle.textColor"
              :font-size="row.customStyle.fontSize"
              :bold="row.customStyle.bold"
            />
            <span class="custom-name" :style="previewStyle(row.customStyle)">
              {{ row.customStyle.name }}
            </span>
            <span v-if="row.customStyle.description" class="custom-desc">
              {{ row.customStyle.description }}
            </span>
            <span v-if="row.rejectReason" class="reject-reason">驳回：{{ row.rejectReason }}</span>
          </div>
          <span v-else-if="row.grantType === 'badge_custom'" class="muted">学生未提交</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="数量" width="70" align="right">
        <template #default="{ row }">
          <span class="oj-num">{{ row.quantity }}</span>
        </template>
      </el-table-column>
      <el-table-column label="实付" width="90" align="right">
        <template #default="{ row }">
          <span class="oj-num">{{ row.priceCost }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="statusType(row.status)" effect="plain">
            {{ statusLabel(row.status) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="下单时间" width="160">
        <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
      </el-table-column>
      <!-- @vue-generic {AdminOrderVO} -->
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <!-- 指定徽章：兑换即自动发放，无人工操作 -->
          <span v-if="row.grantType === 'badge_auto'" class="muted-action">已自动发放</span>
          <!-- 专属定制：待审核时可通过 / 驳回 -->
          <template v-else-if="row.grantType === 'badge_custom'">
            <template v-if="row.grantStatus === 'PENDING_REVIEW' && row.status === 'PENDING'">
              <el-button size="small" type="primary" @click="handleApprove(row)">通过</el-button>
              <el-button size="small" type="danger" plain @click="handleReject(row)">驳回</el-button>
            </template>
            <span v-else class="muted-action">
              {{ row.grantStatus === 'REJECTED' ? '已驳回' : row.grantStatus === 'APPROVED' ? '已通过' : statusLabel(row.status) }}
            </span>
          </template>
          <!-- 普通商品：人工发放（发放不可逆） -->
          <template v-else>
            <el-button
              v-if="row.status === 'PENDING'"
              size="small"
              type="primary"
              @click="handleFulfill(row)"
            >
              发放
            </el-button>
            <span v-else-if="row.status === 'DONE'" class="cell-muted">已发放</span>
          </template>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty description="暂无订单" />
      </template>
    </el-table>

    <div class="pager">
      <el-pagination
        v-model:current-page="query.page"
        v-model:page-size="query.size"
        :total="total"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next, jumper"
        @current-change="load"
        @size-change="handleSearch"
      />
    </div>
  </el-dialog>
</template>

<style scoped>
.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-bottom: 16px;
}

.filter-status {
  width: 140px;
}

.filter-keyword {
  width: 220px;
}

.filter-range {
  width: 380px;
}

.grant-status-tag {
  margin-left: 4px;
}

.custom-preview {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.custom-name {
  display: inline-block;
  padding: 1px 6px;
  border-radius: 4px;
  border: 1px solid var(--oj-border);
  font-size: 12px;
  line-height: 1.6;
}

.custom-desc {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.reject-reason {
  font-size: 12px;
  color: var(--oj-danger);
}

.muted {
  color: var(--oj-text-muted);
  font-size: 12px;
}

.muted-action {
  color: var(--oj-text-muted);
  font-size: 12px;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.cell-muted {
  color: var(--oj-text-muted);
  font-size: 13px;
}
</style>
