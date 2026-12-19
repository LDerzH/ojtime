<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useVisibleRefresh } from '@/composables/useVisibleRefresh'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Calendar, Download, InfoFilled, Star, Timer } from '@element-plus/icons-vue'
import { listClazz } from '@/api/clazz'
import { attendanceApi } from '@/api/attendance'
import { useUserStore } from '@/stores/user'
import { downloadBlob } from '@/utils/download'
import type {
  AttendanceChange, AttendanceCorrection, AttendanceDetail, AttendanceLeave, AttendanceOverview,
  AttendanceSession, AttendanceStatus, AttendanceStudent,
} from '@/api/attendance'
import type { ClazzListItemVO } from '@/types/api'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const classes = ref<ClazzListItemVO[]>([])
const classId = ref<number>()
const defaultClassId = ref<number>()
const defaultClassKey = computed(() => {
  const userId = userStore.userInfo?.id
  return userId == null ? undefined : `ojtime.attendance.defaultClass.${userId}`
})
const overview = ref<AttendanceOverview>()
const detail = ref<AttendanceDetail>()
const olderSessions = ref<AttendanceSession[]>([])
const pinnedSession = ref<number>()
const hasOlder = ref(false)
const busy = ref(false)
const loadError = ref(false)
const loadingClasses = ref(true)
const exportOpen = ref(false)
const exportMode = ref<'week' | 'previous' | 'custom' | 'session'>('week')
const exportFrom = ref('')
const exportTo = ref('')
const minutes = ref(5)
const extraMinutes = ref(2)
const network = ref('')
const seat = ref('')
const name = ref('')
const leaveReviewOpen = ref(false)
const leaveReviewFilter = ref<'pending' | 'all'>('pending')
const leaveOpen = ref(false)
const leaveSession = ref<number | null>(null)
const leaveRange = ref<Date[] | null>(null)
const leaveReason = ref('')
const correctionOpen = ref(false)
const correctionStudent = ref<AttendanceStudent>()
const correction = ref<AttendanceCorrection>('PRESENT')
const correctionReason = ref('')
const changesOpen = ref(false)
const changes = ref<AttendanceChange[]>([])
const clock = ref(Date.now())
const clockOffset = ref(0)
let latestRefresh = 0
let timer: ReturnType<typeof setInterval> | undefined
let refreshing = false
let lastRead = 0

const labels: Record<AttendanceStatus, string> = {
  PRESENT: '已签到', LEAVE: '已请假', VERIFY: '待核实', PENDING: '待审批', ABSENT: '旷课', WAITING: '未签到',
}
const leaveLabels = { PENDING: '待审批', APPROVED: '已批准', REJECTED: '已驳回' }
const leaveTypes = { PENDING: 'warning', APPROVED: 'success', REJECTED: 'info' } as const
const statusOrder: AttendanceStatus[] = ['PRESENT', 'WAITING', 'LEAVE', 'PENDING', 'VERIFY', 'ABSENT']
const statusTypes = {
  PRESENT: 'success', WAITING: 'info', LEAVE: 'primary', PENDING: 'warning', VERIFY: 'warning', ABSENT: 'danger',
} as const
const sessionOptions = computed(() => {
  const sessions = [...(overview.value?.sessions ?? []), ...olderSessions.value]
  const selected = detail.value?.session
  if (selected && !sessions.some(session => session.id === selected.id)) sessions.push(selected)
  return [...new Map(sessions.map(session => [session.id, session])).values()].sort((a, b) => b.id - a.id)
})
const currentClass = computed(() => classes.value.find(item => item.id === classId.value))
const student = computed(() => detail.value?.students[0])
const remaining = computed(() => detail.value?.open
  ? Math.max(0, Math.ceil((Date.parse(detail.value.session.deadline) - clock.value - clockOffset.value) / 1000))
  : 0)
const countdown = computed(() => `${Math.floor(remaining.value / 60)}:${String(remaining.value % 60).padStart(2, '0')}`)
const counts = computed(() => {
  const result = new Map<AttendanceStatus, number>()
  for (const row of detail.value?.students ?? []) result.set(row.status, (result.get(row.status) ?? 0) + 1)
  return result
})
const pendingLeaves = computed(() => overview.value?.leaves.filter(leave => leave.status === 'PENDING') ?? [])
const reviewLeaves = computed(() => leaveReviewFilter.value === 'pending' ? pendingLeaves.value : overview.value?.leaves ?? [])
const sessionDates = computed(() => new Map(sessionOptions.value.map(session => [session.id, session.startedAt])))
const exportDates = computed(() => exportMode.value === 'custom'
  ? { from: exportFrom.value, to: exportTo.value }
  : attendanceWeek(exportMode.value === 'previous'))
const exportDays = computed(() => {
  const { from, to } = exportDates.value
  if (!from || !to || from > to) return 0
  return (Date.parse(`${to}T00:00:00Z`) - Date.parse(`${from}T00:00:00Z`)) / 86400000 + 1
})

function dateText(value: string | null | undefined) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'
}

function openLeaveReview() {
  leaveReviewFilter.value = 'pending'
  leaveReviewOpen.value = true
}

function leaveSessionLabel(id: number) {
  const startedAt = sessionDates.value.get(id)
  return startedAt ? dateText(startedAt) : `点名场次 #${id}`
}

function viewLeaveSession(id: number) {
  leaveReviewOpen.value = false
  selectSession(id)
}

function reviewLeave(leave: AttendanceLeave, approved: boolean) {
  const id = classId.value
  if (!id || !overview.value?.manager || leave.status !== 'PENDING') return
  void act(() => attendanceApi(id).review(leave.id, approved), approved ? '已批准请假' : '已驳回请假')
}

function anomalies(row: AttendanceStudent) {
  return [
    row.reportedName && '姓名待核实',
    row.seatConflict && '座位冲突',
    row.networkMismatch && '网段不符',
    row.sharedIp && '共享 IP',
    row.loginAfterStart && '开签后登录',
    row.deviceShared && '同设备多账号',
  ].filter(Boolean).join('、')
}

async function refresh() {
  const id = classId.value
  if (!id) return
  const refreshId = ++latestRefresh
  refreshing = true
  lastRead = Date.now()
  const api = attendanceApi(id)
  try {
    const data = await api.overview()
    if (refreshId !== latestRefresh) return
    const sessionId = pinnedSession.value ?? data.activeId ?? data.sessions[0]?.id
    const next = sessionId == null ? undefined : await api.detail(sessionId)
    if (refreshId !== latestRefresh) return
    if (!overview.value) hasOlder.value = data.sessions.length === 30
    overview.value = data
    clock.value = Date.now()
    if (next) clockOffset.value = Date.parse(next.serverNow) - clock.value
    detail.value = next
    loadError.value = false
  } catch {
    if (refreshId === latestRefresh) loadError.value = true
  } finally {
    if (refreshId === latestRefresh) refreshing = false
  }
}

async function refreshIfIdle() {
  if (busy.value || refreshing || loadError.value || document.hidden || Date.now() - lastRead < 1000) return
  await refresh()
}

// Keep a live classroom current. Closed sessions only need occasional reconciliation.
useVisibleRefresh(() => {
  if (!overview.value || loadError.value) return 0
  if (overview.value.activeId != null) return 5_000
  return overview.value.manager ? 60_000 : 120_000
}, refreshIfIdle)

watch(detail, data => {
  clearInterval(timer)
  if (!data?.open) return
  timer = setInterval(() => {
    clock.value = Date.now()
    if (remaining.value === 0) clearInterval(timer)
  }, 250)
})

watch(classId, () => {
  latestRefresh++
  refreshing = false
  overview.value = undefined
  detail.value = undefined
  olderSessions.value = []
  pinnedSession.value = undefined
  loadError.value = false
  network.value = ''
  leaveOpen.value = false
  leaveReviewOpen.value = false
  exportOpen.value = false
  correctionOpen.value = false
  changesOpen.value = false
  void refresh()
})
watch(() => detail.value?.session.id, () => {
  seat.value = student.value?.seat ?? ''
  name.value = student.value?.realname ?? ''
})

function reloadPage() {
  window.location.reload()
}

function selectClass(id: number) {
  void router.replace({ query: { ...route.query, clazz: String(id) } })
}

function saveDefaultClass() {
  const key = defaultClassKey.value
  const selected = currentClass.value
  if (!key || !selected) return
  try {
    localStorage.setItem(key, String(selected.id))
    defaultClassId.value = selected.id
    ElMessage.success(`已将「${selected.name}」设为默认班级`)
  } catch {
    ElMessage.error('当前浏览器无法保存默认班级')
  }
}

watch([() => route.query.clazz, defaultClassKey, loadingClasses], ([requested, key, loading]) => {
  if (loading) return
  let saved: string | null = null
  try {
    if (key) saved = localStorage.getItem(key)
  } catch {
    // Storage can be unavailable in some browser sessions.
  }
  defaultClassId.value = classes.value.find(item => String(item.id) === saved)?.id
  const requestedClass = classes.value.find(item => String(item.id) === requested)
  const teachingClass = classes.value.find(item => item.myRole === 'owner' || item.myRole === 'teacher')
  classId.value = requestedClass?.id ?? defaultClassId.value ?? teachingClass?.id ?? classes.value[0]?.id
})

function selectSession(id: number) {
  pinnedSession.value = id
  detail.value = undefined
  void refresh()
}

async function loadOlder() {
  const id = classId.value
  const before = olderSessions.value.at(-1)?.id ?? overview.value?.sessions.at(-1)?.id
  if (!id || !before || busy.value) return
  busy.value = true
  try {
    const data = await attendanceApi(id).overview(before)
    if (id !== classId.value) return
    olderSessions.value.push(...data.sessions)
    hasOlder.value = data.sessions.length === 30
  } catch { /* 请求层处理错误 */ }
  finally { busy.value = false }
}

async function act(action: () => Promise<unknown>, message: string, onSuccess?: () => void) {
  if (busy.value) return
  busy.value = true
  try {
    await action()
    onSuccess?.()
    ElMessage.success(message)
  } catch { /* 请求层处理错误 */ }
  finally {
    await refresh()
    busy.value = false
  }
}

function start() {
  if (!classId.value) return
  const api = attendanceApi(classId.value)
  void act(async () => { pinnedSession.value = await api.start(minutes.value, network.value) }, '签到已开始')
}

async function updateDeadline(close: boolean) {
  const id = classId.value
  const sessionId = detail.value?.session.id
  if (!id || !sessionId) return
  if (close) {
    try { await ElMessageBox.confirm('结束后，学生将无法继续提交签到。', '提前结束签到', { type: 'warning' }) }
    catch { return }
  }
  void act(() => attendanceApi(id).deadline(sessionId, close, extraMinutes.value), close ? '签到已结束' : '签到时间已延长')
}

function sign() {
  const id = classId.value
  const sessionId = detail.value?.session.id
  if (!id || !sessionId) return
  void act(() => attendanceApi(id).sign(sessionId, seat.value, name.value), '签到已提交')
}

function openLeave(sessionId: number | null) {
  leaveSession.value = sessionId
  leaveRange.value = null
  leaveReason.value = ''
  leaveOpen.value = true
}

function submitLeave() {
  if (!classId.value) return
  const api = attendanceApi(classId.value)
  void act(() => api.leave(leaveSession.value, leaveRange.value?.[0]?.toISOString() ?? null,
    leaveRange.value?.[1]?.toISOString() ?? null, leaveReason.value), '请假已提交', () => { leaveOpen.value = false })
}

function openCorrection(row: AttendanceStudent) {
  correctionStudent.value = row
  correction.value = 'PRESENT'
  correctionReason.value = ''
  correctionOpen.value = true
}

function submitCorrection() {
  const id = classId.value
  const sessionId = detail.value?.session.id
  const studentId = correctionStudent.value?.userId
  if (!id || !sessionId || !studentId) return
  void act(() => attendanceApi(id).correct(sessionId, studentId, correction.value, correctionReason.value),
    '考勤已更新', () => { correctionOpen.value = false })
}

async function showChanges(row: AttendanceStudent) {
  const id = classId.value
  const sessionId = detail.value?.session.id
  if (!id || !sessionId) return
  try {
    const history = await attendanceApi(id).changes(sessionId, row.userId)
    if (classId.value !== id || detail.value?.session.id !== sessionId) return
    changes.value = history
    changesOpen.value = true
  } catch { /* 请求层处理错误 */ }
}

const attendanceDay = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
})

function attendanceWeek(previous: boolean) {
  const now = new Date(`${attendanceDay.format(clock.value)}T00:00:00Z`)
  const monday = now.getUTCDate() - (now.getUTCDay() + 6) % 7 - (previous ? 7 : 0)
  now.setUTCDate(monday)
  const from = now.toISOString().slice(0, 10)
  now.setUTCDate(now.getUTCDate() + 6)
  return { from, to: now.toISOString().slice(0, 10) }
}

function openExport() {
  const { from, to } = attendanceWeek(false)
  exportMode.value = 'week'
  exportFrom.value = from
  exportTo.value = to
  exportOpen.value = true
}

async function exportAttendance() {
  const id = classId.value
  const className = currentClass.value?.name
  if (!id || !className || !overview.value?.manager || busy.value) return
  const sessionId = detail.value?.session.id
  const { from, to } = exportDates.value
  const single = exportMode.value === 'session'
  if (single ? !sessionId : !exportDays.value || exportDays.value > 366) return

  busy.value = true
  try {
    const params = single && sessionId ? { sessionId } : { from, to }
    const file = await attendanceApi(id).exportWorkbook(params)
    const period = single ? sessionId : `${from}_${to}`
    downloadBlob(file, `${className.replace(/[\\/:*?"<>|]/g, '_')}-考勤-${period}.xlsx`)
    exportOpen.value = false
  } catch { /* 请求层处理错误 */ }
  finally { busy.value = false }
}

onMounted(async () => {
  try {
    let page = 1
    let total: number
    do {
      const data = await listClazz({ page, size: 100 })
      classes.value.push(...data.items)
      total = data.items.length === 0 ? classes.value.length : data.total
      page++
    } while (classes.value.length < total)
  } catch { loadError.value = true }
  finally { loadingClasses.value = false }
})
onBeforeUnmount(() => {
  latestRefresh++
  clearInterval(timer)
})
</script>

<template>
  <main class="attendance-page">
    <section class="attendance-hero">
      <header class="attendance-heading">
        <div>
          <p v-if="currentClass" class="attendance-section-label">班级考勤</p>
          <h1>{{ currentClass?.name ?? '班级考勤' }}</h1>
        </div>
        <div v-if="classes.length" class="attendance-class-picker">
          <el-select :model-value="classId" :disabled="busy" filterable aria-label="选择班级"
            placeholder="选择班级" @change="selectClass">
            <el-option v-for="item in classes" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
          <template v-if="defaultClassKey && currentClass">
            <span v-if="classId === defaultClassId" class="attendance-default">
              <el-icon><Star /></el-icon> 默认班级
            </span>
            <el-button v-else text :icon="Star" :disabled="busy" @click="saveDefaultClass">设为默认班级</el-button>
          </template>
          <el-button v-if="overview?.manager" :icon="Calendar"
            :type="pendingLeaves.length ? 'primary' : 'default'" plain @click="openLeaveReview">
            请假审核<span v-if="pendingLeaves.length"> · {{ pendingLeaves.length }}</span>
          </el-button>
        </div>
      </header>

      <el-form v-if="overview?.manager && !overview.activeId" class="attendance-start" label-position="top"
        @submit.prevent="start">
        <el-form-item label="签到时长（分钟）">
          <el-input-number v-model="minutes" :min="1" :max="60" />
        </el-form-item>
        <el-form-item label="机房网段" class="attendance-network">
          <el-input v-model="network" placeholder="选填，如 221.195.125.0/24" maxlength="49" />
        </el-form-item>
        <el-button type="primary" native-type="submit" class="attendance-start-button" :icon="Timer" :loading="busy">
          开始签到
        </el-button>
      </el-form>
    </section>

    <el-alert v-if="loadError" title="考勤加载失败" type="error" :closable="false">
      <el-button v-if="classId" link @click="refresh">重新加载</el-button>
      <el-button v-else link @click="reloadPage">重新加载</el-button>
    </el-alert>
    <el-empty v-else-if="!loadingClasses && !classes.length" description="暂无可查看的班级" />

    <template v-if="overview">
      <el-card shadow="never" class="attendance-panel">
        <template #header>
          <div class="attendance-panel-heading">
            <div class="attendance-actions">
              <h2>点名记录</h2>
              <el-tag v-if="detail" :type="remaining > 0 ? 'success' : 'info'" round>
                {{ remaining > 0 ? `剩余 ${countdown}` : '已结束' }}
              </el-tag>
            </div>
            <div class="attendance-actions attendance-record-actions">
              <el-select v-if="sessionOptions.length" :model-value="detail?.session.id ?? pinnedSession ?? overview.activeId"
                aria-label="选择点名场次" :disabled="busy" @change="selectSession">
                <el-option v-for="session in sessionOptions" :key="session.id"
                  :label="dateText(session.startedAt) + (overview.activeId === session.id ? ' · 进行中' : '')" :value="session.id" />
                <template v-if="hasOlder" #footer>
                  <el-button link :loading="busy" @click="loadOlder">加载更早的记录</el-button>
                </template>
              </el-select>
              <el-button v-if="overview.activeId && detail?.session.id !== overview.activeId"
                type="primary" plain :disabled="busy" @click="selectSession(overview.activeId)">查看当前签到</el-button>
              <el-button v-if="overview.manager" :icon="Download" :disabled="busy" @click="openExport">
                导出 Excel
              </el-button>
            </div>
          </div>
        </template>

        <el-empty v-if="!detail" :description="sessionOptions.length ? '正在加载点名记录' : '暂无点名记录'" :image-size="68" />
        <template v-else-if="overview.manager">
          <dl class="attendance-summary">
            <div v-for="status in statusOrder" :key="status" :data-tone="statusTypes[status]">
              <dt>{{ labels[status] }}</dt>
              <dd>{{ counts.get(status) ?? 0 }}</dd>
            </div>
          </dl>
          <div class="attendance-table-toolbar">
            <div v-if="remaining > 0" class="attendance-actions">
              <el-input-number v-model="extraMinutes" aria-label="延长分钟数" :min="1" :max="60" />
              <el-button :disabled="busy" @click="updateDeadline(false)">延长（分钟）</el-button>
              <el-button type="danger" text :disabled="busy" @click="updateDeadline(true)">提前结束</el-button>
            </div>
            <span v-if="detail.session.network" class="attendance-network-label">机房网段 {{ detail.session.network }}</span>
            <details class="attendance-guide">
              <summary><el-icon><InfoFilled /></el-icon> 异常提示说明</summary>
              <ul>
                <li>同一场次有多个出口 IP 时，共用其中某个 IP 的学生会显示「共享 IP」。全班共用一个出口时不提示。</li>
                <li>登录时间取学生签到前最近一次密码登录时间。晚于点名开始时显示「开签后登录」。</li>
                <li>同一浏览器为多个账号签到会显示「同设备多账号」。请结合座位号和现场情况核实。</li>
              </ul>
            </details>
          </div>
          <el-table :data="detail.students" row-key="userId" empty-text="本次点名无学生" class="attendance-table">
            <el-table-column label="学生" min-width="130">
              <template #default="{ row }">
                <span class="attendance-student">{{ row.realname || row.username }}</span>
                <small v-if="row.realname" class="attendance-secondary">{{ row.username }}</small>
              </template>
            </el-table-column>
            <el-table-column prop="seat" label="座位号" width="72" align="center" />
            <el-table-column label="状态" width="92">
              <template #default="{ row }">
                <el-tag :type="statusTypes[(row as AttendanceStudent).status]" size="small" effect="light" round>
                  {{ labels[(row as AttendanceStudent).status] }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="签到 / 登录时间" min-width="175">
              <template #default="{ row }">
                <span class="attendance-time">{{ dateText(row.signedAt) }}</span>
                <small v-if="row.loginAt" class="attendance-secondary attendance-time">登录 {{ dateText(row.loginAt) }}</small>
              </template>
            </el-table-column>
            <el-table-column prop="ip" label="签到 IP" min-width="130" show-overflow-tooltip />
            <el-table-column label="异常提示" min-width="150">
              <template #default="{ row }">
                <span :class="{ 'attendance-anomaly': anomalies(row as AttendanceStudent) }">
                  {{ anomalies(row as AttendanceStudent) || '—' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="操作" min-width="115">
              <template #default="{ row }">
                <el-button link type="primary" :disabled="busy" @click="openCorrection(row as AttendanceStudent)">更正</el-button>
                <el-button link :disabled="busy" @click="showChanges(row as AttendanceStudent)">记录</el-button>
              </template>
            </el-table-column>
          </el-table>
        </template>

        <template v-else-if="student">
          <p class="attendance-actions">
            <el-tag>{{ labels[student.status] }}</el-tag>
            <span v-if="student.signedAt">{{ dateText(student.signedAt) }} · 座位 {{ student.seat }}</span>
            <span v-if="anomalies(student)">{{ anomalies(student) }}</span>
          </p>
          <el-form v-if="remaining > 0" inline @submit.prevent="sign">
            <el-form-item label="姓名">
              <el-input v-model="name" :readonly="!!student.realname?.trim()" maxlength="60" />
            </el-form-item>
            <el-form-item label="当前座位号">
              <el-input v-model="seat" maxlength="32" placeholder="例如 12" inputmode="numeric" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" native-type="submit" :loading="busy" :disabled="!seat.trim() || !name.trim()">
                {{ student.signedAt ? '更新座位' : '确认签到' }}
              </el-button>
            </el-form-item>
          </el-form>
          <el-button :disabled="busy" @click="openLeave(detail.session.id)">
            {{ remaining > 0 ? '本次请假' : '补交请假' }}
          </el-button>
        </template>
      </el-card>

      <el-card v-if="!overview.manager" shadow="never" class="attendance-panel">
        <template #header>
          <div class="attendance-actions">
            <h2>请假申请</h2>
            <el-tag v-if="pendingLeaves.length" type="warning">待审批 {{ pendingLeaves.length }}</el-tag>
            <el-button :disabled="busy" @click="openLeave(null)">按时间请假</el-button>
          </div>
        </template>
        <el-table :data="overview.leaves" row-key="id" empty-text="暂无请假申请" class="attendance-table">
          <el-table-column label="请假时间" min-width="215">
            <template #default="{ row }">
              <el-button v-if="row.sessionId" link type="primary" :disabled="busy" @click="selectSession(row.sessionId)">
                {{ leaveSessionLabel(row.sessionId) }}
              </el-button>
              <span v-else>{{ dateText(row.beginsAt) }} 至 {{ dateText(row.endsAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="reason" label="原因" min-width="125" show-overflow-tooltip />
          <el-table-column label="状态" min-width="90">
            <template #default="{ row }">{{ leaveLabels[row.status as keyof typeof leaveLabels] }}</template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>

    <el-drawer v-model="leaveReviewOpen" title="请假审核" size="min(100vw, 520px)" append-to-body>
      <template #header>
        <div class="leave-review-heading">
          <h2>请假审核</h2>
          <p>{{ currentClass?.name }}</p>
        </div>
      </template>
      <div v-if="overview?.manager" class="leave-review">
        <el-radio-group v-model="leaveReviewFilter" aria-label="筛选请假申请">
          <el-radio-button value="pending">待审批{{ pendingLeaves.length ? `（${pendingLeaves.length}）` : '' }}</el-radio-button>
          <el-radio-button value="all">全部记录</el-radio-button>
        </el-radio-group>
        <el-empty v-if="!reviewLeaves.length" :image-size="68"
          :description="leaveReviewFilter === 'pending' ? '暂无待审批申请' : '暂无请假记录'" />
        <ul v-else class="leave-review-list">
          <li v-for="leave in reviewLeaves" :key="leave.id" class="leave-review-item">
            <div class="leave-review-summary">
              <div>
                <strong>{{ leave.realname || leave.username }}</strong>
                <small v-if="leave.realname">{{ leave.username }}</small>
              </div>
              <el-tag :type="leaveTypes[leave.status]" round>{{ leaveLabels[leave.status] }}</el-tag>
            </div>
            <p class="leave-review-time">
              <el-button v-if="leave.sessionId != null" link type="primary" :disabled="busy"
                @click="viewLeaveSession(leave.sessionId)">{{ leaveSessionLabel(leave.sessionId) }}</el-button>
              <span v-else>{{ dateText(leave.beginsAt) }} 至 {{ dateText(leave.endsAt) }}</span>
            </p>
            <p class="leave-review-reason">{{ leave.reason }}</p>
            <div v-if="leave.status === 'PENDING'" class="leave-review-actions">
              <el-button plain type="danger" :disabled="busy" @click="reviewLeave(leave, false)">驳回</el-button>
              <el-button type="primary" :disabled="busy" @click="reviewLeave(leave, true)">批准</el-button>
            </div>
          </li>
        </ul>
      </div>
    </el-drawer>

    <el-dialog v-model="exportOpen" title="导出考勤 Excel" width="min(94vw, 500px)">
      <el-form label-position="top" @submit.prevent="exportAttendance">
        <el-form-item label="导出范围">
          <el-radio-group v-model="exportMode" aria-label="导出范围">
            <el-radio-button value="week">本周</el-radio-button>
            <el-radio-button value="previous">上周</el-radio-button>
            <el-radio-button value="custom">自定义日期</el-radio-button>
            <el-radio-button value="session" :disabled="!detail">当前场次</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <div v-if="exportMode === 'custom'" class="attendance-export-dates">
          <el-form-item label="开始日期">
            <el-date-picker v-model="exportFrom" type="date" value-format="YYYY-MM-DD" placeholder="选择开始日期" />
          </el-form-item>
          <el-form-item label="结束日期">
            <el-date-picker v-model="exportTo" type="date" value-format="YYYY-MM-DD" placeholder="选择结束日期" />
          </el-form-item>
        </div>
        <p v-else-if="exportMode === 'session'" class="attendance-export-note">
          {{ dateText(detail?.session.startedAt) }}
        </p>
        <p v-else class="attendance-export-note">
          {{ exportDates.from }} 至 {{ exportDates.to }}（北京时间）
        </p>
        <p v-if="exportMode === 'custom' && (!exportDays || exportDays > 366)" class="attendance-export-error">
          请选择有效的日期范围，一次最多导出 366 天。
        </p>
        <div class="attendance-export-actions">
          <el-button :disabled="busy" @click="exportOpen = false">取消</el-button>
          <el-button type="primary" native-type="submit" :icon="Download" :loading="busy"
            :disabled="exportMode === 'session' ? !detail : !exportDays || exportDays > 366">导出 Excel</el-button>
        </div>
      </el-form>
    </el-dialog>

    <el-dialog v-model="leaveOpen" title="提交请假" width="min(94vw, 480px)">
      <el-form label-position="top" @submit.prevent="submitLeave">
        <el-form-item v-if="leaveSession == null" label="请假时间范围">
          <el-date-picker v-model="leaveRange" type="datetimerange" start-placeholder="开始时间" end-placeholder="结束时间" />
        </el-form-item>
        <el-form-item label="请假原因">
          <el-input v-model="leaveReason" type="textarea" maxlength="500" show-word-limit />
        </el-form-item>
        <el-button type="primary" native-type="submit" :loading="busy"
          :disabled="!leaveReason.trim() || (leaveSession == null && !leaveRange)">提交申请</el-button>
      </el-form>
    </el-dialog>

    <el-dialog v-model="correctionOpen" title="更正考勤" width="min(94vw, 480px)">
      <el-form label-position="top" @submit.prevent="submitCorrection">
        <el-form-item :label="correctionStudent?.realname || correctionStudent?.username">
          <el-select v-model="correction" aria-label="更正结果">
            <el-option label="确认出勤" value="PRESENT" />
            <el-option label="判为旷课" value="ABSENT" />
            <el-option label="恢复自动判定" value="AUTO" />
          </el-select>
        </el-form-item>
        <el-form-item label="更正原因">
          <el-input v-model="correctionReason" type="textarea" maxlength="500" />
        </el-form-item>
        <el-button type="primary" native-type="submit" :loading="busy" :disabled="!correctionReason.trim()">保存</el-button>
      </el-form>
    </el-dialog>

    <el-dialog v-model="changesOpen" title="考勤变更记录" width="min(94vw, 720px)">
      <el-table :data="changes" empty-text="暂无变更记录">
        <el-table-column label="时间" min-width="145">
          <template #default="{ row }">{{ dateText(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column prop="actorId" label="操作人 ID" width="90" />
        <el-table-column label="变更" min-width="150">
          <template #default="{ row }">
            {{ row.action === 'SEAT' ? '座位' : '状态' }}
            {{ row.action === 'SEAT' ? row.previousValue || '—' : labels[row.previousValue as AttendanceStatus] ?? '自动' }}
            →
            {{ row.action === 'SEAT' ? row.newValue : labels[row.newValue as AttendanceStatus] ?? '自动' }}
          </template>
        </el-table-column>
        <el-table-column prop="reason" label="原因" min-width="115" />
      </el-table>
    </el-dialog>
  </main>
</template>

<style scoped>
.attendance-page {
  display: grid;
  gap: 20px;
  max-width: 1240px;
  min-width: 0;
  margin: 0 auto;
}

.attendance-hero {
  padding: 22px 24px;
  border: 1px solid var(--el-color-primary-light-7);
  border-radius: 16px;
  background: linear-gradient(115deg, var(--el-color-primary-light-9), var(--el-bg-color) 76%);
}

.attendance-heading, .attendance-panel-heading, .attendance-actions, .attendance-class-picker {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

.attendance-heading, .attendance-panel-heading { justify-content: space-between; }
.attendance-heading { gap: 16px 24px; }
.attendance-heading h1 { margin: 0; font-size: clamp(24px, 3vw, 34px); line-height: 1.2; overflow-wrap: anywhere; }

.attendance-section-label {
  margin: 0 0 6px;
  color: var(--el-color-primary);
  font-size: 13px;
  font-weight: 600;
}

.attendance-class-picker .el-select { width: 220px; }
.attendance-record-actions .el-select { width: 254px; }
.attendance-class-picker .el-button, .attendance-actions .el-button { margin-left: 0; }

.attendance-default {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 0 10px;
  color: var(--el-color-primary);
  font-size: 13px;
}

.attendance-start {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 12px;
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid var(--el-border-color-light);
}

.attendance-start .el-form-item { margin: 0; }
.attendance-start .attendance-network { width: min(100%, 240px); }
.attendance-start-button { min-width: 114px; }
.attendance-panel { min-width: 0; border-radius: 14px; }
.attendance-panel h2 { margin: 0; font-size: 17px; line-height: 1.35; }
.attendance-panel :deep(.el-card__header) { padding: 15px 19px; }
.attendance-panel :deep(.el-card__body) { padding: 16px 19px; }

.attendance-summary {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
  margin: 0 0 12px;
}

.attendance-summary > div {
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
.attendance-summary dt { color: var(--el-text-color-regular); font-size: 12px; }
.attendance-summary dd { margin: 0; color: var(--status-color); font-size: 21px; font-weight: 650; font-variant-numeric: tabular-nums; }

.attendance-table-toolbar {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  align-items: center;
  gap: 8px 16px;
  margin-bottom: 12px;
}

.attendance-table-toolbar > .attendance-actions { margin-right: auto; }
.attendance-network-label, .attendance-guide { color: var(--el-text-color-secondary); font-size: 13px; }
.attendance-guide[open] { width: 100%; padding: 8px 12px; border-radius: 8px; background: var(--el-fill-color-light); }
.attendance-guide summary { cursor: pointer; }
.attendance-guide .el-icon { margin-right: 3px; vertical-align: -2px; }
.attendance-guide ul { margin: 8px 0 0; padding-left: 20px; line-height: 1.7; }

.attendance-table { --el-table-header-bg-color: var(--el-fill-color-light); --el-table-row-hover-bg-color: var(--el-fill-color-lighter); }
.attendance-table :deep(.el-table__cell) { padding: 10px 0; }
.attendance-student { font-weight: 600; }
.attendance-secondary { display: block; color: var(--el-text-color-secondary); font-size: 12px; }
.attendance-time { font-variant-numeric: tabular-nums; }
.attendance-anomaly { color: var(--el-color-warning-dark-2); }

.leave-review-heading h2 { margin: 0; color: var(--el-text-color-primary); font-size: 20px; }
.leave-review-heading p { margin: 5px 0 0; color: var(--el-text-color-secondary); font-size: 13px; }
.leave-review { display: grid; gap: 14px; }
.leave-review-list { display: grid; gap: 10px; margin: 0; padding: 0; list-style: none; }
.leave-review-item { min-width: 0; padding: 14px; border: 1px solid var(--el-border-color-light); border-radius: 10px; }
.leave-review-summary { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; }
.leave-review-summary div { min-width: 0; overflow-wrap: anywhere; }
.leave-review-summary small { display: block; margin-top: 2px; color: var(--el-text-color-secondary); }
.leave-review-time { margin: 8px 0 0; color: var(--el-text-color-secondary); font-size: 13px; }
.leave-review-reason { margin: 8px 0 0; white-space: pre-wrap; overflow-wrap: anywhere; }
.leave-review-actions { display: flex; justify-content: flex-end; margin-top: 12px; }

.attendance-export-dates { display: flex; flex-wrap: wrap; gap: 0 12px; }
.attendance-export-dates .el-date-editor { width: 165px; }
.attendance-export-note, .attendance-export-error { margin: 0 0 16px; font-size: 13px; }
.attendance-export-note { color: var(--el-text-color-secondary); }
.attendance-export-error { color: var(--el-color-danger); }
.attendance-export-actions { display: flex; justify-content: flex-end; margin-top: 16px; }

@media (max-width: 640px) {
  .attendance-page { gap: 12px; }
  .attendance-hero { padding: 15px; border-radius: 12px; }
  .attendance-panel :deep(.el-card__header), .attendance-panel :deep(.el-card__body) { padding: 12px; }
  .attendance-class-picker, .attendance-record-actions { width: 100%; }
  .attendance-class-picker .el-select { flex: 1; width: auto; min-width: 130px; }
  .attendance-record-actions .el-select { flex: 1; width: auto; min-width: min(100%, 166px); }
  .attendance-start .attendance-network { flex: 1; width: auto; min-width: 140px; }
  .attendance-start .el-input-number { width: 110px; }
  .attendance-start-button { flex-basis: 100%; }
  .attendance-summary { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
</style>
