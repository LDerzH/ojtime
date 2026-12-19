<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Refresh, Search } from '@element-plus/icons-vue'
import { useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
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

const router = useRouter()
const userStore = useUserStore()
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
  'report', 'setting', 'realname_settings', 'audit_log', 'auth', 'record', 'backup', 'user_file',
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

const detailData = computed(() => {
  if (!detailRow.value?.detail) return null
  try {
    return JSON.parse(detailRow.value.detail)
  } catch {
    return null
  }
})

const detailPretty = computed(() => detailData.value
  ? JSON.stringify(detailData.value, null, 2)
  : detailRow.value?.detail || '无原始记录')

const roleChanges = computed(() => {
  if (detailRow.value?.action !== 'user.roles.set') return null
  const before = detailData.value?.beforeRoles
  const after = detailData.value?.result?.roles
  if (!Array.isArray(before) || !Array.isArray(after)) return null
  const names = new Map(after.map(role => [role.id, role.name]))
  return {
    before: before.map(role => role.name || names.get(role.roleId) || `角色 #${role.roleId}`).join('、') || '无',
    after: after.map(role => role.name || `角色 #${role.id}`).join('、') || '无',
  }
})

const targetTypes: Record<string, string> = {
  user: '用户', auth: '账号', record: '提交记录', problem: '题目', contest: '比赛', training: '题单',
  clazz: '教学班', announcement: '公告', discussion: '讨论', discussion_reply: '讨论回复',
  solution: '题解', role: '角色', report: '举报', setting: '系统设置', backup: '备份',
  tag: '标签', user_file: '用户文件', file: '文件', pm: '私信',
}

function targetText(row: AuditLogVO): string {
  if (row.targetDisplayName) return row.targetDisplayName
  if (row.targetName) return row.targetName
  const type = targetTypes[row.targetType || ''] || row.targetType || '审计记录'
  return row.targetId ? `${type} #${row.targetId}` : type
}

function actorText(row: AuditLogVO): string {
  return row.actorDisplayName || row.actorName || (row.actorId ? `用户 #${row.actorId}` : '系统')
}

function targetRoute(row: AuditLogVO): string | null {
  if (!row.targetRoute || !row.targetRoute.startsWith('/') || row.targetRoute.startsWith('//')) return null
  const target = router.resolve(row.targetRoute)
  const permission = target.meta.perm as string | readonly string[] | undefined
  return target.matched.length && (!permission || userStore.can(permission)) ? row.targetRoute : null
}

onMounted(() => {
  void load()
  void loadActions()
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
        <!-- @vue-generic {AuditLogVO} -->
        <el-table-column label="操作人" min-width="130">
          <template #default="{ row }">
            <router-link v-if="row.actorId" :to="`/user/${row.actorId}`" class="target-link">
              {{ actorText(row) }}
            </router-link>
            <span v-else>{{ actorText(row) }}</span>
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
          <template #default="{ row }">
            <div>{{ row.summary || row.actionLabel }}</div>
            <div v-if="row.reason || row.failure" class="audit-secondary">{{ row.reason || row.failure }}</div>
          </template>
        </el-table-column>
        <!-- @vue-generic {AuditLogVO} -->
        <el-table-column label="目标" min-width="180">
          <template #default="{ row }">
            <router-link v-if="targetRoute(row)" :to="targetRoute(row)!" class="target-link">
              {{ targetText(row) }}
            </router-link>
            <button v-else type="button" class="target-link target-button" @click="openDetail(row)">
              {{ targetText(row) }}
            </button>
            <div v-if="row.targetUserId" class="audit-secondary">用户 #{{ row.targetUserId }}</div>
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
        <!-- @vue-generic {AuditLogVO} -->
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
    <el-dialog v-model="detailVisible" title="审计详情" width="min(760px, calc(100vw - 24px))">
      <template v-if="detailRow">
        <el-descriptions :column="2" border size="small" class="detail-desc">
          <el-descriptions-item label="时间">{{ formatDateTime(detailRow.createdAt) }}</el-descriptions-item>
          <el-descriptions-item label="操作人">
            <router-link v-if="detailRow.actorId" :to="`/user/${detailRow.actorId}`" class="target-link">
              {{ actorText(detailRow) }} · #{{ detailRow.actorId }}
            </router-link>
            <span v-else>{{ actorText(detailRow) }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="动作">{{ detailRow.actionLabel }}（{{ detailRow.action }}）</el-descriptions-item>
          <el-descriptions-item label="结果">
            <el-tag :type="detailRow.success ? 'success' : 'danger'" size="small">
              {{ detailRow.success ? '成功' : '失败' }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="摘要" :span="2">{{ detailRow.summary || '-' }}</el-descriptions-item>
          <el-descriptions-item label="目标">
            <router-link v-if="targetRoute(detailRow)" :to="targetRoute(detailRow)!" class="target-link">
              {{ targetText(detailRow) }}
            </router-link>
            <span v-else>{{ targetText(detailRow) }}</span>
            <span v-if="detailRow.targetUserId" class="audit-secondary"> · 用户 #{{ detailRow.targetUserId }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="IP">{{ detailRow.ip || '-' }}</el-descriptions-item>
          <el-descriptions-item v-if="detailRow.relatedUsers?.length" label="相关用户" :span="2">
            <div v-for="person in detailRow.relatedUsers" :key="person.id">
              {{ person.relation }} ·
              <router-link :to="`/user/${person.id}`" class="target-link">
                {{ person.displayName || `用户 #${person.id}` }}
              </router-link>
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="原因或备注" :span="2">
            {{ detailRow.reason || '未记录' }}
          </el-descriptions-item>
          <el-descriptions-item v-if="!detailRow.success" label="失败信息" :span="2">
            {{ detailRow.failure || '未记录' }}
          </el-descriptions-item>
          <el-descriptions-item v-if="roleChanges" label="原角色" :span="2">{{ roleChanges.before }}</el-descriptions-item>
          <el-descriptions-item v-if="roleChanges" label="调整后角色" :span="2">{{ roleChanges.after }}</el-descriptions-item>
        </el-descriptions>

        <details>
          <summary class="detail-title">原始审计记录</summary>
          <pre class="detail-json">{{ detailPretty }}</pre>
        </details>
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

.target-button {
  background: none;
  border: 0;
  padding: 0;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.audit-secondary {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  overflow-wrap: anywhere;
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

</style>
