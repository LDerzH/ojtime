<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Refresh, Search } from '@element-plus/icons-vue'
import { listAuditActions, listAuditLogs } from '@/api/audit'
import type { AuditActionVO, AuditLogVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'

/**
 * 审计日志（管理侧，权限点 system.audit）。
 *
 * - 列表：`GET /api/admin/audit-logs`（时间倒序，支持 关键字 / 动作 / 目标类型 / 时间范围 筛选）。
 * - 动作清单：`GET /api/admin/audit-logs/actions`（筛选下拉）。
 * - 详情：弹窗展示 detail（JSON：改前 / 改后 / 参数 / 异常），敏感值已由后端脱敏为 `***`。
 */

const loading = ref(false)
const items = ref<AuditLogVO[]>([])
const total = ref(0)

const query = reactive({
  page: 1,
  size: 20,
  keyword: '',
  action: '' as string,
  targetType: '' as string,
  range: [] as any[],
})

/** 可选动作清单 */
const actions = ref<AuditActionVO[]>([])

/** 目标类型候选（与后端 targetType 约定一致；允许手输） */
const TARGET_TYPES = [
  'problem', 'user', 'role', 'contest', 'training', 'clazz',
  'announcement', 'banner', 'link', 'badge', 'goods', 'order',
  'tag', 'grade', 'solution', 'solution_reply', 'discussion', 'discussion_reply',
  'report', 'setting', 'realname_settings', 'audit_log',
]

async function load() {
  loading.value = true
  try {
    const data = await listAuditLogs({
      page: query.page,
      size: query.size,
      keyword: query.keyword || undefined,
      action: query.action || undefined,
      targetType: query.targetType || undefined,
      from: query.range?.[0] ? new Date(query.range[0]).toISOString() : undefined,
      to: query.range?.[1] ? new Date(query.range[1]).toISOString() : undefined,
    })
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

async function loadActions() {
  try {
    actions.value = await listAuditActions()
  } catch {
    actions.value = []
  }
}

function handleSearch() {
  query.page = 1
  load()
}

function handleReset() {
  query.keyword = ''
  query.action = ''
  query.targetType = ''
  query.range = []
  query.page = 1
  load()
}

// ---------------------------------------------------------------------------
// 详情弹窗
// ---------------------------------------------------------------------------
const detailVisible = ref(false)
const detailRow = ref<AuditLogVO | null>(null)

function openDetail(row: AuditLogVO) {
  detailRow.value = row
  detailVisible.value = true
}

/** 美化 detail JSON（解析失败则原样返回） */
const detailPretty = computed(() => {
  const raw = detailRow.value?.detail
  if (!raw) return '（无详情）'
  try {
    return JSON.stringify(JSON.parse(raw), null, 2)
  } catch {
    return raw
  }
})

/** 目标展示文本（优先后端解析出的「用户名（实名）」显示名） */
function targetText(row: AuditLogVO): string {
  if (row.targetDisplayName) return row.targetDisplayName
  const parts: string[] = []
  if (row.targetType) parts.push(row.targetType)
  if (row.targetId) parts.push(`#${row.targetId}`)
  const head = parts.join('')
  return row.targetName ? (head ? `${head} ${row.targetName}` : row.targetName) : (head || '-')
}

onMounted(() => {
  load()
  loadActions()
})
</script>

<template>
  <div class="audit-log">
    <div class="page-head">
      <div class="oj-eyebrow">admin.audit</div>
      <h1 class="page-title">审计日志</h1>
      <p class="page-sub">记录所有写操作（谁 / 何时 / 对什么 / 做了什么 / 成功与否）；敏感值已脱敏。仅保留 90 天。</p>
    </div>

    <el-card shadow="never">
      <div class="toolbar">
        <div class="filter-bar">
          <el-input
            v-model="query.keyword"
            placeholder="搜索 目标 / 操作人 / 动作"
            clearable
            class="filter-keyword"
            @keyup.enter="handleSearch"
          />
          <el-select
            v-model="query.action"
            placeholder="动作"
            clearable
            filterable
            class="filter-action"
          >
            <el-option
              v-for="a in actions"
              :key="a.value"
              :label="`${a.label}（${a.value}）`"
              :value="a.value"
            />
          </el-select>
          <el-select
            v-model="query.targetType"
            placeholder="目标类型"
            clearable
            filterable
            allow-create
            default-first-option
            class="filter-target"
          >
            <el-option v-for="t in TARGET_TYPES" :key="t" :label="t" :value="t" />
          </el-select>
          <el-date-picker
            v-model="query.range"
            type="datetimerange"
            range-separator="至"
            start-placeholder="开始时间"
            end-placeholder="结束时间"
            class="filter-range"
          />
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作人" min-width="130">
          <template #default="{ row }">
            {{ row.actorName || (row.actorId ? '#' + row.actorId : '系统') }}
          </template>
        </el-table-column>
        <el-table-column label="动作" min-width="180">
          <template #default="{ row }">
            <div class="action-cell">
              <span class="action-label">{{ row.actionLabel }}</span>
              <span class="action-code">{{ row.action }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="摘要" min-width="260" show-overflow-tooltip>
          <template #default="{ row }">{{ row.summary || '-' }}</template>
        </el-table-column>
        <el-table-column label="目标" min-width="180">
          <template #default="{ row }">
            <router-link v-if="row.targetRoute" :to="row.targetRoute" class="target-link">
              {{ targetText(row) }}
            </router-link>
            <span v-else>{{ targetText(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="结果" width="90">
          <template #default="{ row }">
            <el-tag :type="row.success ? 'success' : 'danger'" size="small">
              {{ row.success ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="IP" width="140">
          <template #default="{ row }">{{ row.ip || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无审计日志" />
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
    </el-card>

    <!-- 详情弹窗 -->
    <el-dialog v-model="detailVisible" title="审计详情" width="720px">
      <template v-if="detailRow">
        <el-descriptions :column="2" border size="small" class="detail-desc">
          <el-descriptions-item label="时间">{{ formatDateTime(detailRow.createdAt) }}</el-descriptions-item>
          <el-descriptions-item label="操作人">
            {{ detailRow.actorName || (detailRow.actorId ? '#' + detailRow.actorId : '系统') }}
          </el-descriptions-item>
          <el-descriptions-item label="动作">{{ detailRow.actionLabel }}（{{ detailRow.action }}）</el-descriptions-item>
          <el-descriptions-item label="结果">
            <el-tag :type="detailRow.success ? 'success' : 'danger'" size="small">
              {{ detailRow.success ? '成功' : '失败' }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="摘要" :span="2">{{ detailRow.summary || '-' }}</el-descriptions-item>
          <el-descriptions-item label="目标">
            <router-link v-if="detailRow.targetRoute" :to="detailRow.targetRoute" class="target-link">
              {{ targetText(detailRow) }}
            </router-link>
            <span v-else>{{ targetText(detailRow) }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="IP">{{ detailRow.ip || '-' }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-title">详情（JSON）</div>
        <pre class="detail-json">{{ detailPretty }}</pre>
        <div class="detail-hint">敏感字段值（密码 / token / apiKey 等）已由后端脱敏为 “***”，仅记录「已变更」这一事实。</div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.audit-log {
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

.filter-keyword {
  width: 220px;
}

.filter-action {
  width: 200px;
}

.filter-target {
  width: 170px;
}

.filter-range {
  width: 380px;
}

.action-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}

.action-label {
  color: var(--oj-text);
}

.action-code {
  font-size: 12px;
  color: var(--oj-text-muted);
  font-family: var(--oj-font-mono, monospace);
}

.target-link {
  color: var(--oj-accent);
  text-decoration: none;
}

.target-link:hover {
  text-decoration: underline;
  text-underline-offset: 2px;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.detail-desc {
  margin-bottom: 16px;
}

.detail-title {
  font-weight: 700;
  margin-bottom: 8px;
  color: var(--oj-text);
}

.detail-json {
  margin: 0;
  max-height: 360px;
  overflow: auto;
  padding: 12px;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  font-size: 12px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-all;
}

.detail-hint {
  margin-top: 10px;
  font-size: 12px;
  color: var(--oj-text-muted);
}
</style>
