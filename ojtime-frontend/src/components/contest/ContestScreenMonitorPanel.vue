<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  getContestParticipants,
  getContestScreenSwitchReport,
  type ScreenSwitchOverview,
} from '@/api/contest'
import ContestSubmissionsDialog from '@/components/contest/ContestSubmissionsDialog.vue'
import type { ParticipantVO } from '@/types/api'

const props = defineProps<{
  contestId: number
  contestTitle?: string
  canRejudge?: boolean
  monitorEnabled: boolean
  active: boolean
}>()

interface ProctorRow {
  userId: number
  username: string
  realname: string
  clazzName: string
  submitCount: number
  online: boolean
  activePid: string | null
  lastSeenAt: string | null
  switchCount: number
  pasteCount: number
  totalEvents: number
  totalDurationMs: number
  lastAt: string | null
  flagged: boolean
  riskLevel: 'high' | 'medium' | 'low' | 'none'
  riskLabel: string
  riskType: 'danger' | 'warning' | 'info' | 'success'
}

const loading = ref(false)
const overview = ref<ScreenSwitchOverview | null>(null)
const participants = ref<ParticipantVO[]>([])
const selectedUserId = ref<number | null>(null)
const onlyAbnormal = ref(false)
const autoRefresh = ref(false)
const subDialogRef = ref<InstanceType<typeof ContestSubmissionsDialog> | null>(null)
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

const pasteCountsByUser = computed(() => {
  const map = new Map<number, number>()
  for (const log of overview.value?.logs ?? []) {
    if (log.eventType === 'paste') {
      map.set(log.userId, (map.get(log.userId) ?? 0) + 1)
    }
  }
  return map
})

const proctorRows = computed<ProctorRow[]>(() => {
  const limit = overview.value?.limit || 3
  const summaryMap = new Map((overview.value?.summaries ?? []).map((s) => [s.userId, s]))
  const pMap = new Map(participants.value.map((p) => [p.userId, p]))
  const hbMap = new Map((overview.value?.heartbeats ?? []).map((h) => [h.userId, h]))
  const allUserIds = new Set<number>([...pMap.keys(), ...summaryMap.keys(), ...hbMap.keys()])

  const rows: ProctorRow[] = []
  for (const userId of allUserIds) {
    const p = pMap.get(userId)
    const s = summaryMap.get(userId)
    const hb = hbMap.get(userId)
    const pasteCount = s?.pasteCount ?? pasteCountsByUser.value.get(userId) ?? 0
    const totalEvents = s?.count ?? 0
    const switchCount = s?.switchCount ?? Math.max(0, totalEvents - pasteCount)
    const totalDurationMs = s?.totalDurationMs ?? 0
    const flagged = s?.flagged ?? false

    let riskLevel: ProctorRow['riskLevel'] = 'none'
    let riskLabel = '正常'
    let riskType: ProctorRow['riskType'] = 'success'
    if (flagged || pasteCount >= 2 || totalDurationMs >= 30_000 || totalEvents >= Math.max(limit, 5)) {
      riskLevel = 'high'
      riskLabel = '高风险'
      riskType = 'danger'
    } else if (pasteCount >= 1 || totalEvents >= 2 || totalDurationMs >= 10_000) {
      riskLevel = 'medium'
      riskLabel = '中风险'
      riskType = 'warning'
    } else if (totalEvents >= 1) {
      riskLevel = 'low'
      riskLabel = '低风险'
      riskType = 'info'
    }

    rows.push({
      userId,
      username: p?.username || s?.username || `#${userId}`,
      realname: p?.realname || s?.realname || '',
      clazzName: p?.clazzName || '',
      submitCount: p?.submitCount ?? 0,
      online: hb?.online === true,
      activePid: hb?.activePid ?? null,
      lastSeenAt: hb?.lastSeenAt ?? null,
      switchCount,
      pasteCount,
      totalEvents,
      totalDurationMs,
      lastAt: s?.lastAt ?? null,
      flagged,
      riskLevel,
      riskLabel,
      riskType,
    })
  }

  const weight = { high: 3, medium: 2, low: 1, none: 0 }
  rows.sort((a, b) => {
    if (weight[b.riskLevel] !== weight[a.riskLevel]) return weight[b.riskLevel] - weight[a.riskLevel]
    if (b.totalEvents !== a.totalEvents) return b.totalEvents - a.totalEvents
    if (b.totalDurationMs !== a.totalDurationMs) return b.totalDurationMs - a.totalDurationMs
    return b.submitCount - a.submitCount
  })
  return onlyAbnormal.value ? rows.filter((r) => r.totalEvents > 0) : rows
})

function formatEvent(t: string) {
  if (t === 'exit_fullscreen') return '退出全屏'
  if (t === 'blur') return '窗口失焦'
  if (t === 'paste') return '尝试粘贴'
  return '切换标签页'
}

function eventTagType(t: string): 'danger' | 'warning' {
  if (t === 'exit_fullscreen' || t === 'paste') return 'danger'
  return 'warning'
}

function formatDuration(ms: number | null | undefined, eventType?: string) {
  if (eventType === 'paste') return '—'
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

function openStudentSubmissions(row: ProctorRow) {
  const label = row.realname ? `${row.realname} (${row.username})` : row.username
  subDialogRef.value?.open(
    props.contestId,
    `${props.contestTitle || `比赛 #${props.contestId}`} · ${label}`,
    row.userId,
  )
}

async function load(silent = false) {
  if (!props.contestId) return
  if (!silent) loading.value = true
  try {
    const [report, parts] = await Promise.all([
      getContestScreenSwitchReport(props.contestId),
      getContestParticipants(props.contestId).catch(() => [] as ParticipantVO[]),
    ])
    overview.value = report
    participants.value = parts
  } finally {
    if (!silent) loading.value = false
  }
}

function exportCsv() {
  const logs = filteredLogs.value
  if (!logs.length) return
  const header = ['用户名', '姓名', '事件类型', '所在题号', '发生时间', '返回时间', '离屏时长(ms)']
  const rows = logs.map((l) => [
    l.username, l.realname || '', formatEvent(l.eventType), l.problemPid || '',
    formatTime(l.leftAt), formatTime(l.returnedAt), l.eventType === 'paste' ? '' : (l.durationMs ?? ''),
  ])
  const csv = [header, ...rows]
    .map((r) => r.map((v) => `"${String(v).replace(/"/g, '""')}"`).join(','))
    .join('\n')
  const blob = new Blob(['\uFEFF' + csv], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `contest-${props.contestId}-proctor-logs.csv`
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
          {{ monitorEnabled ? '防切屏已开启' : '防切屏未开启' }}
        </el-tag>
        <span v-if="overview" class="meta-text">
          参赛：{{ participants.length }} 人 · 告警阈值：{{ overview.limit > 0 ? `${overview.limit} 次` : '仅记录不标红' }}
          · 异常事件：{{ overview.totalEvents }} 条 · 异常标红：{{ overview.flaggedUsers }} 人
        </span>
      </div>
      <div class="monitor-actions">
        <el-switch
          v-model="onlyAbnormal"
          size="small"
          active-text="仅异常"
          inactive-text="全部"
        />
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

    <h4 class="sub-title">选手监考概览</h4>
    <el-table :data="proctorRows" size="small" stripe empty-text="暂无选手数据">
      <el-table-column label="选手" min-width="170">
        <template #default="{ row }">{{ row.realname ? `${row.realname} (${row.username})` : row.username }}</template>
      </el-table-column>
      <el-table-column label="班级" min-width="120" show-overflow-tooltip>
        <template #default="{ row }">{{ row.clazzName || '—' }}</template>
      </el-table-column>
      <!-- @vue-generic {ProctorRow} -->
      <el-table-column label="在线状态" width="130" align="center">
        <template #default="{ row }">
          <template v-if="row.online">
            <el-tag type="success" size="small" effect="plain">在线</el-tag>
            <span v-if="row.activePid" class="hb-pid oj-num"> {{ row.activePid }}</span>
          </template>
          <el-tag v-else-if="row.lastSeenAt" type="info" size="small" effect="plain" :title="`最后活跃：${formatTime(row.lastSeenAt)}`">
            离线
          </el-tag>
          <span v-else class="muted-text">未进入</span>
        </template>
      </el-table-column>
      <el-table-column prop="submitCount" label="提交数" width="80" align="center" />
      <!-- @vue-generic {ProctorRow} -->
      <el-table-column label="风险等级" width="96" align="center">
        <template #default="{ row }">
          <el-tag :type="row.riskType" size="small" :effect="row.riskLevel === 'high' ? 'dark' : 'plain'">
            {{ row.riskLabel }}
          </el-tag>
        </template>
      </el-table-column>
      <!-- @vue-generic {ProctorRow} -->
      <el-table-column label="异常次数" width="140" align="center">
        <template #default="{ row }">
          <span v-if="row.totalEvents === 0" class="muted-text">0</span>
          <span v-else class="event-counts">
            <template v-if="row.switchCount > 0">切屏 {{ row.switchCount }}</template>
            <template v-if="row.switchCount > 0 && row.pasteCount > 0"> · </template>
            <span v-if="row.pasteCount > 0" class="paste-count">粘贴 {{ row.pasteCount }}</span>
          </span>
        </template>
      </el-table-column>
      <!-- @vue-generic {ProctorRow} -->
      <el-table-column label="累计离屏时长" width="120" align="right">
        <template #default="{ row }">{{ row.totalDurationMs > 0 ? formatDuration(row.totalDurationMs) : '—' }}</template>
      </el-table-column>
      <el-table-column label="最近异常时间" min-width="160">
        <template #default="{ row }">{{ formatTime(row.lastAt) }}</template>
      </el-table-column>
      <!-- @vue-generic {ProctorRow} -->
      <el-table-column label="操作" width="170" align="center">
        <template #default="{ row }">
          <el-button size="small" text type="primary" @click="openStudentSubmissions(row)">
            查看代码
          </el-button>
          <el-button
            size="small"
            text
            :disabled="row.totalEvents === 0"
            @click="selectedUserId = selectedUserId === row.userId ? null : row.userId"
          >
            {{ selectedUserId === row.userId ? '全部' : '明细' }}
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
          <el-tag :type="eventTagType(row.eventType)" size="small" effect="plain">
            {{ formatEvent(row.eventType) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="problemPid" label="所在题号" width="110" align="center">
        <template #default="{ row }">{{ row.problemPid || '比赛页' }}</template>
      </el-table-column>
      <el-table-column label="离屏时长" width="110" align="right">
        <template #default="{ row }">{{ formatDuration(row.durationMs, row.eventType) }}</template>
      </el-table-column>
    </el-table>

    <ContestSubmissionsDialog ref="subDialogRef" :can-rejudge="canRejudge === true" />
  </div>
</template>

<style scoped>
.monitor-panel { min-height: 160px; }
.monitor-head { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px; margin-bottom: 14px; }
.monitor-meta { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.meta-text { font-size: 13px; color: var(--oj-text-muted); }
.monitor-actions { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.sub-title { margin: 16px 0 8px; font-size: 14px; font-weight: 600; }
.detail-head { display: flex; align-items: center; justify-content: space-between; }
.filter-hint { font-weight: 400; font-size: 12px; color: var(--oj-text-muted); }
.muted-text { color: var(--oj-text-muted); }
.event-counts { font-size: 12px; }
.paste-count { color: var(--el-color-danger); font-weight: 600; }
.hb-pid { font-size: 11px; color: var(--oj-text-muted); margin-left: 4px; }
</style>
