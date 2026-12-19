<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Check, Refresh } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ackAuditAlert, listAuditAlerts } from '@/api/auditAlert'
import type { AuditAlertVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useListQuery } from '@/composables/useListQuery'

/**
 * 审计告警（管理侧，权限点 system.audit）。
 *
 * - 列表：GET /admin/audit-alerts/list（触发时间 / 规则 / 目标人 / 计数 / 状态；支持「仅未处理」筛选）
 * - 处理：POST /admin/audit-alerts/{id}/ack
 */

const route = useRoute()
const loading = ref(false)
const items = ref<AuditAlertVO[]>([])
const total = ref(0)

const { state } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
    unackedOnly: false,
  },
})

async function load() {
  loading.value = true
  try {
    const data = await listAuditAlerts({
      page: state.page,
      size: state.size,
      acknowledged: state.unackedOnly ? false : undefined,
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

// ---------------------------------------------------------------------------
// 标记已处理
// ---------------------------------------------------------------------------
const acking = ref<number | null>(null)

async function doAck(row: AuditAlertVO) {
  try {
    await ElMessageBox.confirm(
      `确认将告警 #${row.id}（${row.ruleLabel}）标记为已处理？`,
      '标记已处理',
      { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  acking.value = row.id
  try {
    await ackAuditAlert(row.id)
    ElMessage.success('已标记为已处理')
    await load()
  } catch {
    // 拦截器已提示
  } finally {
    acking.value = null
  }
}

// ---------------------------------------------------------------------------
// 详情
// ---------------------------------------------------------------------------
const detailVisible = ref(false)
const detailRow = ref<AuditAlertVO | null>(null)

function openDetail(row: AuditAlertVO) {
  detailRow.value = row
  detailVisible.value = true
}

const detailPretty = computed(() => {
  const raw = detailRow.value?.detail
  if (!raw) return '（无详情）'
  try {
    return JSON.stringify(JSON.parse(raw), null, 2)
  } catch {
    return raw
  }
})

watch(() => route.query, load, { deep: true })

onMounted(load)
</script>

<template>
  <div class="audit-alert">
    <div class="page-head">
      <div class="oj-eyebrow">admin.audit-alerts</div>
      <h1 class="page-title">审计告警</h1>
      <p class="page-sub">审计规则命中的告警（如短时间大量删除 / 频繁操作等），可在此查看并标记处理。</p>
    </div>

    <el-card shadow="never">
      <div class="toolbar">
        <div class="filter-bar">
          <el-checkbox v-model="state.unackedOnly" @change="handleSearch">仅未处理</el-checkbox>
          <el-button :icon="Refresh" @click="handleSearch">刷新</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="触发时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="规则" min-width="160">
          <template #default="{ row }">
            <span class="rule-label">{{ row.ruleLabel || row.rule }}</span>
          </template>
        </el-table-column>
        <el-table-column label="动作" min-width="150">
          <template #default="{ row }">
            <span class="rule-code">{{ row.rule }}</span>
          </template>
        </el-table-column>
        <el-table-column label="目标人" min-width="130">
          <template #default="{ row }">
            <router-link v-if="row.actorId" :to="`/user/${row.actorId}`" class="person-link">
              {{ row.actorName || `用户 #${row.actorId}` }}
            </router-link>
            <span v-else>{{ row.actorName || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="计数" width="110">
          <template #default="{ row }">
            <span class="count-text">{{ row.alarmCount ?? '-' }}</span>
            <span v-if="row.threshold != null" class="muted">/ {{ row.threshold }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.acknowledged ? 'success' : 'danger'" size="small" effect="plain">
              {{ row.acknowledged ? '已处理' : '未处理' }}
            </el-tag>
          </template>
        </el-table-column>
        <!-- @vue-generic {AuditAlertVO} -->
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="openDetail(row)">详情</el-button>
            <el-button
              v-if="!row.acknowledged"
              size="small"
              type="primary"
              plain
              :icon="Check"
              :loading="acking === row.id"
              @click="doAck(row)"
            >
              标记已处理
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty :description="state.unackedOnly ? '暂无未处理告警' : '暂无告警'" />
        </template>
      </el-table>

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

    <!-- 详情弹窗 -->
    <el-dialog v-model="detailVisible" title="告警详情" width="680px">
      <template v-if="detailRow">
        <el-descriptions :column="2" border size="small" class="detail-desc">
          <el-descriptions-item label="触发时间">{{ formatDateTime(detailRow.createdAt) }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="detailRow.acknowledged ? 'success' : 'danger'" size="small" effect="plain">
              {{ detailRow.acknowledged ? '已处理' : '未处理' }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="规则">{{ detailRow.ruleLabel }}（{{ detailRow.rule }}）</el-descriptions-item>
          <el-descriptions-item label="目标人">
            <router-link v-if="detailRow.actorId" :to="`/user/${detailRow.actorId}`" class="person-link">
              {{ detailRow.actorName || '用户' }} · #{{ detailRow.actorId }}
            </router-link>
            <span v-else>{{ detailRow.actorName || '-' }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="命中次数">{{ detailRow.alarmCount ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="阈值">{{ detailRow.threshold ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="统计窗口起">{{ formatDateTime(detailRow.windowStart) }}</el-descriptions-item>
          <el-descriptions-item label="统计窗口止">{{ formatDateTime(detailRow.windowEnd) }}</el-descriptions-item>
          <el-descriptions-item v-if="detailRow.acknowledged" label="处理人" :span="2">
            <router-link v-if="detailRow.ackBy" :to="`/user/${detailRow.ackBy}`" class="person-link">用户 #{{ detailRow.ackBy }}</router-link>
            <span v-else>-</span> · {{ formatDateTime(detailRow.ackAt) }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="detail-title">详情（JSON）</div>
        <pre class="detail-json">{{ detailPretty }}</pre>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.person-link { color: var(--el-color-primary); }
.audit-alert {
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
  gap: 12px;
  align-items: center;
}

.rule-label {
  color: var(--oj-text);
}

.rule-code {
  font-family: var(--oj-font-mono, monospace);
  font-size: 12px;
  color: var(--oj-text-muted);
}

.count-text {
  font-weight: 700;
  color: var(--oj-text);
}

.muted {
  color: var(--oj-text-muted);
  font-size: 12px;
  margin-left: 2px;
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
  max-height: 340px;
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
