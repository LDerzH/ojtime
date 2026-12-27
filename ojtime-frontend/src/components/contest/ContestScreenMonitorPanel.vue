<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { getContestScreenSwitchReport, type ScreenSwitchOverview, type ScreenSwitchSummary } from '@/api/contest'

const props = defineProps<{
  contestId: number
  monitorEnabled: boolean
  active: boolean
}>()

const loading = ref(false)
const overview = ref<ScreenSwitchOverview | null>(null)
const selectedUserId = ref<number | null>(null)
const autoRefresh = ref(false)
let refreshTimer: number | undefined

function stopAutoRefresh() {
  if (refreshTimer !== undefined) {
    window.clearInterval(refreshTimer)
    refreshTimer = undefined
  }
}

function syncAutoRefresh() {
  stopAutoRefresh()
  if (autoRefresh.value && props.active && props.contestId) {
    refreshTimer = window.setInterval(() => {
      void load(true)
    }, 15000)
  }
}

function riskOf(row: ScreenSwitchSummary): { level: 'high' | 'medium' | 'low'; label: string; type: 'danger' | 'warning' | 'info' } {
  const limit = overview.value?.limit || 3
  if (row.flagged || row.totalDurationMs >= 30_000 || row.count >= Math.max(limit, 5)) {
    return { level: 'high', label: '高风险', type: 'danger' }
  }
  if (row.count >= 2 || row.totalDurationMs >= 10_000) {
    return { level: 'medium', label: '中风险', type: 'warning' }
  }
  return { level: 'low', label: '低风险', type: 'info' }
}

const sortedSummaries = computed(() => {
  const list = [...(overview.value?.summaries ?? [])]
  list.sort((a, b) => {
    if (a.flagged !== b.flagged) return a.flagged ? -1 : 1
    if (b.count !== a.count) return b.count - a.count
    return b.totalDurationMs - a.totalDurationMs
  })
  return list
})

function formatEvent(t: string) {
  if (t === 'exit_fullscreen') return '退出全屏'
  if (t === 'blur') return '窗口失焦'
  return '切换标签页'
}

function formatDuration(ms: number | null | undefined) {
  if (ms == null) return '未返回'
  if (ms < 1000) return `${ms} ms`
  return `${(ms / 1000).toFixed(1)} s`
}

function formatTime(iso: string | null | undefined) {
  if (!iso) return '—'
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('zh-CN', { hour12: false })
}

const filteredLogs = computed(() => {
  const logs = overview.value?.logs ?? []
  if (selectedUserId.value == null) return logs
  return logs.filter((l) => l.userId === selectedUserId.value)
})

async function load(silent = false) {
  if (!props.contestId) return
  if (!silent) loading.value = true
  try {
    overview.value = await getContestScreenSwitchReport(props.contestId)
  } finally {
    if (!silent) loading.value = false
  }
}

function exportCsv() {
  const logs = filteredLogs.value
  if (!logs.length) return
  const header = ['用户名', '姓名', '事件类型', '所在题号', '离开时间', '返回时间', '离屏时长(ms)']
  const rows = logs.map((l) => [
    l.username, l.realname || '', formatEvent(l.eventType), l.problemPid || '',
    formatTime(l.leftAt), formatTime(l.returnedAt), l.durationMs ?? '',
  ])
  const csv = [header, ...rows]
    .map((r) => r.map((v) => `"${String(v).replace(/"/g, '""')}"`).join(','))
    .join('\n')
  const blob = new Blob(['\uFEFF' + csv], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `contest-${props.contestId}-screen-switch.csv`
  a.click()
  URL.revokeObjectURL(url)
}

watch(
  () => [props.contestId, props.active] as const,
  ([cid, isActive]) => {
    if (cid && isActive) void load()
    syncAutoRefresh()
  },
  { immediate: true },
)

watch(autoRefresh, syncAutoRefresh)

onBeforeUnmount(stopAutoRefresh)
</script>

<template>
  <div class="monitor-panel" v-loading="loading">
    <div class="monitor-head">
      <div class="monitor-meta">
        <el-tag :type="monitorEnabled ? 'success' : 'info'" size="small" effect="plain">
          {{ monitorEnabled ? '监控已开启' : '监控未开启' }}
        </el-tag>
        <span v-if="overview" class="meta-text">
          告警阈值：{{ overview.limit > 0 ? `${overview.limit} 次` : '仅记录不标红' }}
          · 总记录：{{ overview.totalEvents }} 条 · 异常标红：{{ overview.flaggedUsers }} 人
        </span>
      </div>
      <div class="monitor-actions">
        <el-switch
          v-model="autoRefresh"
          size="small"
          active-text="自动刷新(15s)"
          inactive-text="手动"
        />
        <el-button size="small" @click="load(false)">刷新</el-button>
        <el-button size="small" :disabled="!filteredLogs.length" @click="exportCsv">导出 CSV</el-button>
      </div>
    </div>

    <h4 class="sub-title">选手汇总</h4>
    <el-table :data="sortedSummaries" size="small" stripe empty-text="暂无切屏记录">
      <el-table-column label="选手" min-width="180">
        <template #default="{ row }">{{ row.realname ? `${row.realname} (${row.username})` : row.username }}</template>
      </el-table-column>
      <!-- @vue-generic {ScreenSwitchSummary} -->
      <el-table-column label="风险等级" width="100" align="center">
        <template #default="{ row }">
          <el-tag :type="riskOf(row).type" size="small" :effect="riskOf(row).level === 'high' ? 'dark' : 'plain'">
            {{ riskOf(row).label }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="切屏次数" width="110" align="center">
        <template #default="{ row }">
          <el-tag :type="row.flagged ? 'danger' : 'warning'" size="small" :effect="row.flagged ? 'dark' : 'plain'">
            {{ row.count }} 次
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="累计离屏时长" width="130" align="right">
        <template #default="{ row }">{{ formatDuration(row.totalDurationMs) }}</template>
      </el-table-column>
      <el-table-column label="最近一次时间" min-width="170">
        <template #default="{ row }">{{ formatTime(row.lastAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="100" align="center">
        <template #default="{ row }">
          <el-button size="small" text type="primary" @click="selectedUserId = selectedUserId === row.userId ? null : row.userId">
            {{ selectedUserId === row.userId ? '显示全部' : '查看明细' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="detail-head">
      <h4 class="sub-title">时间线明细 <span v-if="selectedUserId != null" class="filter-hint">（已筛选单人）</span></h4>
      <el-button v-if="selectedUserId != null" size="small" text @click="selectedUserId = null">清除筛选</el-button>
    </div>
    <el-table :data="filteredLogs" size="small" stripe max-height="360" empty-text="暂无明细记录">
      <el-table-column label="时间" min-width="165">
        <template #default="{ row }">{{ formatTime(row.leftAt) }}</template>
      </el-table-column>
      <el-table-column label="选手" min-width="150">
        <template #default="{ row }">{{ row.realname ? `${row.realname} (${row.username})` : row.username }}</template>
      </el-table-column>
      <el-table-column label="事件" width="110" align="center">
        <template #default="{ row }">
          <el-tag :type="row.eventType === 'exit_fullscreen' ? 'danger' : 'warning'" size="small" effect="plain">
            {{ formatEvent(row.eventType) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="problemPid" label="所在题号" width="110" align="center">
        <template #default="{ row }">{{ row.problemPid || '比赛页' }}</template>
      </el-table-column>
      <el-table-column label="离屏时长" width="110" align="right">
        <template #default="{ row }">{{ formatDuration(row.durationMs) }}</template>
      </el-table-column>
    </el-table>
  </div>
</template>

<style scoped>
.monitor-panel { min-height: 160px; }
.monitor-head { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px; margin-bottom: 14px; }
.monitor-meta { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.meta-text { font-size: 13px; color: var(--oj-text-muted); }
.monitor-actions { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.sub-title { margin: 16px 0 8px; font-size: 14px; font-weight: 600; }
.detail-head { display: flex; align-items: center; justify-content: space-between; }
.filter-hint { font-weight: 400; font-size: 12px; color: var(--oj-text-muted); }
</style>
