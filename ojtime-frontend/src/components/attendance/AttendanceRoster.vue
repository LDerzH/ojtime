<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, ref } from 'vue'
import { Refresh, Search } from '@element-plus/icons-vue'
import type { AttendanceStatus, AttendanceStudent } from '@/api/attendance'
import { anomalies, dateText, labels } from '@/utils/attendance'
import { useCompactLayout } from '@/composables/useCompactLayout'

const props = defineProps<{ students: AttendanceStudent[]; busy: boolean }>()
const emit = defineEmits<{ correct: [row: AttendanceStudent]; history: [row: AttendanceStudent]; refresh: [] }>()
const compact = useCompactLayout(960)
const query = ref('')
const selected = ref<AttendanceStatus>()
const statusOrder: AttendanceStatus[] = ['PRESENT', 'WAITING', 'LEAVE', 'PENDING', 'VERIFY', 'ABSENT']
const statusTypes = {
  PRESENT: 'success', WAITING: 'info', LEAVE: 'primary', PENDING: 'warning', VERIFY: 'warning', ABSENT: 'danger',
} as const
const counts = computed(() => {
  const result = new Map<AttendanceStatus, number>()
  for (const row of props.students) result.set(row.status, (result.get(row.status) ?? 0) + 1)
  return result
})

const filtered = computed(() => {
  const term = query.value.trim().toLowerCase()
  return props.students.filter(row => (!selected.value || selected.value === row.status)
    && (!term || [row.username, row.realname, row.cultureClass, row.seat].some(text => text?.toLowerCase().includes(term))))
})
const emptyText = computed(() => props.students.length ? '没有符合条件的学生' : '本次点名无学生')
</script>

<template>
  <div class="attendance-summary" role="group" aria-label="按考勤状态筛选">
    <button v-for="status in statusOrder" :key="status" type="button" :data-tone="statusTypes[status]"
      :aria-pressed="selected === status" @click="selected = selected === status ? undefined : status">
      <span>{{ labels[status] }}</span>
      <strong>{{ counts.get(status) ?? 0 }}</strong>
    </button>
  </div>
  <slot />
  <div class="roster-search">
    <el-input v-model="query" :prefix-icon="Search" clearable placeholder="姓名、账号、文化课班级或座位号" aria-label="搜索学生" />
    <el-button :icon="Refresh" :disabled="busy" aria-label="刷新点名记录" title="刷新点名记录" @click="emit('refresh')" />
    <el-button v-if="selected || query" link type="primary" @click="query = ''; selected = undefined">清除筛选</el-button>
  </div>
  <div v-if="compact" class="compact-roster">
    <p v-if="!filtered.length" class="empty">{{ emptyText }}</p>
    <details v-for="row in filtered" :key="row.userId" class="person">
      <summary>
        <span class="person-main">
          <strong><UserName :user-id="row.userId" :name="row.realname || row.username" plain /></strong>
          <small v-if="row.realname"><UserName :user-id="row.userId" :name="row.username" plain /></small>
          <span v-if="anomalies(row)" class="attendance-anomaly">{{ anomalies(row) }}</span>
        </span>
        <span class="seat" :class="{ unseated: !row.seat }">{{ row.seat ? row.seat + ' 号' : '未填座位' }}</span>
        <el-tag :type="statusTypes[row.status]" size="small" round>{{ labels[row.status] }}</el-tag>
      </summary>
      <div class="person-details">
        <span>文化课班级</span><span>{{ row.cultureClass || '—' }}</span>
        <span>签到时间</span><span>{{ dateText(row.signedAt) }}</span>
        <span>登录时间</span><span>{{ dateText(row.loginAt) }}</span>
        <span>签到 IP</span><span>{{ row.ip || '—' }}</span>
        <div class="person-actions">
          <el-button :disabled="busy" @click="emit('history', row)">变更记录</el-button>
          <el-button type="primary" plain :disabled="busy" @click="emit('correct', row)">更正考勤</el-button>
        </div>
      </div>
    </details>
  </div>
  <el-table v-else :data="filtered" row-key="userId" :empty-text="emptyText" class="attendance-table">
    <!-- @vue-generic {AttendanceStudent} -->
    <el-table-column label="学生" min-width="130">
      <template #default="{ row }">
        <span class="attendance-student"><UserName :user-id="row.userId" :name="row.realname || row.username" plain /></span>
        <small v-if="row.realname" class="attendance-secondary"><UserName :user-id="row.userId" :name="row.username" plain /></small>
      </template>
    </el-table-column>
    <el-table-column label="文化课班级" min-width="110" show-overflow-tooltip>
      <template #default="{ row }">{{ row.cultureClass || '—' }}</template>
    </el-table-column>
    <el-table-column prop="seat" label="座位号" width="72" align="center" />
    <!-- @vue-generic {AttendanceStudent} -->
    <el-table-column label="状态" width="92">
      <template #default="{ row }">
        <el-tag :type="statusTypes[row.status]" size="small" effect="light" round>
          {{ labels[row.status] }}
        </el-tag>
      </template>
    </el-table-column>
    <!-- @vue-generic {AttendanceStudent} -->
    <el-table-column label="签到 / 登录时间" min-width="175">
      <template #default="{ row }">
        <span class="attendance-time">{{ dateText(row.signedAt) }}</span>
        <small v-if="row.loginAt" class="attendance-secondary attendance-time">登录 {{ dateText(row.loginAt) }}</small>
      </template>
    </el-table-column>
    <el-table-column prop="ip" label="签到 IP" min-width="130" show-overflow-tooltip />
    <!-- @vue-generic {AttendanceStudent} -->
    <el-table-column label="异常提示" min-width="150">
      <template #default="{ row }">
        <span :class="{ 'attendance-anomaly': anomalies(row) }">
          {{ anomalies(row) || '—' }}
        </span>
      </template>
    </el-table-column>
    <!-- @vue-generic {AttendanceStudent} -->
    <el-table-column label="操作" min-width="115">
      <template #default="{ row }">
        <el-button link type="primary" :disabled="busy" @click="emit('correct', row)">更正</el-button>
        <el-button link :disabled="busy" @click="emit('history', row)">记录</el-button>
      </template>
    </el-table-column>
  </el-table>
</template>

<style scoped>
.attendance-summary {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
  margin: 0 0 12px;
}

.attendance-summary > button {
  font: inherit;
  text-align: left;
  cursor: pointer;
  --status-color: var(--el-text-color-primary);
  display: grid;
  gap: 4px;
  padding: 9px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 9px;
  background: var(--el-fill-color-lighter);
}

.attendance-summary [data-tone='primary'] { --status-color: var(--el-color-primary); }
.attendance-summary [data-tone='success'] { --status-color: var(--el-color-success); }
.attendance-summary [data-tone='warning'] { --status-color: var(--el-color-warning); }
.attendance-summary [data-tone='danger'] { --status-color: var(--el-color-danger); }
.attendance-summary span { color: var(--el-text-color-regular); font-size: 12px; }
.attendance-summary strong { margin: 0; color: var(--status-color); font-size: 21px; font-weight: 650; font-variant-numeric: tabular-nums; }

.attendance-table { --el-table-header-bg-color: var(--el-fill-color-light); --el-table-row-hover-bg-color: var(--el-fill-color-lighter); }
.attendance-table :deep(.el-table__cell) { padding: 10px 0; }
.attendance-student { font-weight: 600; }
.attendance-secondary { display: block; color: var(--el-text-color-secondary); font-size: 12px; }
.attendance-time { font-variant-numeric: tabular-nums; }
.attendance-anomaly { color: var(--el-color-warning-dark-2); }

.attendance-summary button[aria-pressed="true"] { border-color: var(--status-color); box-shadow: inset 0 0 0 1px var(--status-color); }
.attendance-summary button:hover { border-color: var(--status-color); }
.roster-search { display: flex; align-items: center; gap: 8px; margin: 6px 0 12px; }
.roster-search .el-input { max-width: 300px; min-width: 0; }
.roster-search .el-button { margin: 0; }
.compact-roster { font-size: 14px; }
.person { border-top: 1px solid var(--oj-border); overflow-wrap: anywhere; }
.person summary { display: grid; gap: 10px; grid-template-columns: minmax(0,1fr) auto auto 9px; align-items: center; cursor: pointer; padding: 13px 3px; list-style: none; }
.person summary::-webkit-details-marker { display: none; }
.person summary::after { content: ''; height: 6px; width: 6px; border: solid var(--oj-text-muted); border-width: 0 1.5px 1.5px 0; transform: rotate(45deg); }
.person[open] summary::after { transform: rotate(225deg); }
.person-main { display: grid; gap: 3px; }
.person-main strong { color: var(--oj-text); font-size: 15px; }
.person-main small, .unseated, .attendance-anomaly { font-size: 12px; }
.person-main small, .unseated, .empty { color: var(--oj-text-secondary); }
.seat { max-width: 5em; font-variant-numeric: tabular-nums; }
.person-details { display: grid; grid-template-columns: auto minmax(0,1fr); gap: 8px 14px; padding: 12px; background: var(--el-fill-color-lighter); border-radius: 6px; margin-bottom: 12px; font-size: 13px; color: var(--oj-text-secondary); }
.person-details span:nth-child(even) { text-align: right; font-variant-numeric: tabular-nums; }
.person-actions { grid-column: 1 / -1; display: flex; justify-content: flex-end; padding-top: 4px; flex-wrap: wrap; gap: 5px; }
.person-actions .el-button { margin: 0; }
.empty { text-align: center; padding: 12px 0; }
@media (max-width: 640px) {
  .attendance-summary { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .attendance-summary > button { padding: 8px; }
}
</style>
