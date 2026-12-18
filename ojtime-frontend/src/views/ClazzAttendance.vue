<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listClazz } from '@/api/clazz'
import { attendanceApi } from '@/api/attendance'
import { useUserStore } from '@/stores/user'
import type {
  AttendanceChange, AttendanceCorrection, AttendanceDetail, AttendanceOverview,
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
const minutes = ref(5)
const extraMinutes = ref(2)
const network = ref('')
const seat = ref('')
const name = ref('')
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
let poll: ReturnType<typeof setInterval> | undefined

const labels: Record<AttendanceStatus, string> = {
  PRESENT: '已签到', LEAVE: '已请假', VERIFY: '待核实', PENDING: '待审批', ABSENT: '旷课', WAITING: '未签到',
}
const leaveLabels = { PENDING: '待审批', APPROVED: '已批准', REJECTED: '已驳回' }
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
const pendingLeaves = computed(() => overview.value?.leaves.filter(leave => leave.status === 'PENDING').length ?? 0)

function dateText(value: string | null | undefined) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'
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
  const api = attendanceApi(id)
  try {
    const data = await api.overview()
    const sessionId = pinnedSession.value ?? data.activeId ?? data.sessions[0]?.id
    const next = sessionId == null ? undefined : await api.detail(sessionId)
    if (refreshId !== latestRefresh) return
    if (!overview.value) hasOlder.value = data.sessions.length === 30
    overview.value = data
    if (next) clockOffset.value = Date.parse(next.serverNow) - Date.now()
    detail.value = next
    loadError.value = false
  } catch {
    if (refreshId === latestRefresh) loadError.value = true
  }
}

watch(classId, () => {
  latestRefresh++
  overview.value = undefined
  detail.value = undefined
  olderSessions.value = []
  pinnedSession.value = undefined
  loadError.value = false
  network.value = ''
  leaveOpen.value = false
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

async function exportAttendance() {
  const id = classId.value
  const selected = detail.value?.session.id
  const className = currentClass.value?.name
  if (!id || !selected || !className || busy.value) return
  busy.value = true
  try {
    const [xlsx, data] = await Promise.all([import('xlsx'), attendanceApi(id).detail(selected)])
    const rows = data.students.map(row => ({
      班级: className, 学生ID: row.userId, 用户名: row.username, 姓名: row.realname ?? '',
      点名时间: dateText(data.session.startedAt), 截止时间: dateText(data.session.deadline),
      签到时间: row.signedAt ? dateText(row.signedAt) : '', 座位号: row.seat ?? '',
      登录时间: row.loginAt ? dateText(row.loginAt) : '',
      考勤状态: labels[row.status], 异常提示: anomalies(row),
    }))
    const book = xlsx.utils.book_new()
    xlsx.utils.book_append_sheet(book, xlsx.utils.json_to_sheet(rows), '班级考勤')
    xlsx.writeFile(book, `${className.replace(/[\\/:*?"<>|]/g, '_')}-考勤-${selected}.xlsx`)
  } catch { ElMessage.error('导出考勤失败') }
  finally { busy.value = false }
}

onMounted(async () => {
  timer = setInterval(() => { clock.value = Date.now() }, 250)
  poll = setInterval(() => {
    if (!busy.value && !loadError.value && !document.hidden) void refresh()
  }, 5000)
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
  clearInterval(poll)
})
</script>

<template>
  <main class="attendance-page">
    <header class="attendance-heading">
      <h1>班级考勤</h1>
      <div v-if="classes.length" class="attendance-actions">
        <el-select :model-value="classId" :disabled="busy" filterable aria-label="选择班级"
          placeholder="选择班级" @change="selectClass">
          <el-option v-for="item in classes" :key="item.id" :label="item.name" :value="item.id" />
        </el-select>
        <template v-if="defaultClassKey && currentClass">
          <el-tag v-if="classId === defaultClassId" type="info">默认班级</el-tag>
          <el-button v-else :disabled="busy" @click="saveDefaultClass">设为默认班级</el-button>
        </template>
      </div>
    </header>

    <el-alert v-if="loadError" title="考勤加载失败" type="error" :closable="false">
      <el-button v-if="classId" link @click="refresh">重新加载</el-button>
      <el-button v-else link @click="reloadPage">重新加载</el-button>
    </el-alert>
    <el-empty v-else-if="!loadingClasses && !classes.length" description="暂无可查看的班级" />

    <template v-if="overview">
      <el-card v-if="overview.manager && !overview.activeId" shadow="never">
        <el-form inline @submit.prevent="start">
          <el-form-item label="签到时长（分钟）">
            <el-input-number v-model="minutes" :min="1" :max="60" />
          </el-form-item>
          <el-form-item label="机房网段">
            <el-input v-model="network" placeholder="选填，如 192.168.1.0/24" maxlength="49" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" native-type="submit" :loading="busy">开始签到</el-button>
          </el-form-item>
        </el-form>
      </el-card>

      <el-card shadow="never">
        <template #header>
          <div class="attendance-actions">
            <strong>点名记录</strong>
            <el-select v-if="sessionOptions.length" :model-value="detail?.session.id ?? pinnedSession ?? overview.activeId"
              aria-label="选择点名场次" :disabled="busy" @change="selectSession">
              <el-option v-for="session in sessionOptions" :key="session.id"
                :label="dateText(session.startedAt) + (overview.activeId === session.id ? ' · 进行中' : '')" :value="session.id" />
              <template v-if="hasOlder" #footer>
                <el-button link :loading="busy" @click="loadOlder">加载更早的记录</el-button>
              </template>
            </el-select>
            <el-button v-if="overview.activeId && detail?.session.id !== overview.activeId"
              :disabled="busy" @click="selectSession(overview.activeId)">查看正在进行的签到</el-button>
            <el-tag v-if="detail" :type="remaining > 0 ? 'success' : 'info'">
              {{ remaining > 0 ? `剩余 ${countdown}` : '已结束' }}
            </el-tag>
          </div>
        </template>

        <el-empty v-if="!detail" :description="sessionOptions.length ? '正在加载点名记录' : '暂无点名记录'" :image-size="68" />
        <template v-else-if="overview.manager">
          <div class="attendance-actions attendance-row">
            <el-tag v-for="[status, count] in counts" :key="status" effect="plain">{{ labels[status] }} {{ count }}</el-tag>
            <el-button :loading="busy" @click="exportAttendance">导出 Excel</el-button>
          </div>
          <div v-if="remaining > 0" class="attendance-actions attendance-row">
            <el-input-number v-model="extraMinutes" aria-label="延长分钟数" :min="1" :max="60" />
            <el-button :disabled="busy" @click="updateDeadline(false)">延长（分钟）</el-button>
            <el-button type="danger" plain :disabled="busy" @click="updateDeadline(true)">提前结束</el-button>
          </div>
          <p class="attendance-note">
            IP 为服务端看到的出口地址。全班经同一机房/校园网出口签到时会显示同一 IP，属正常现象，不记为「共享 IP」异常；
            仅当本次点名出现多个不同出口 IP、且其中个别 IP 被多人共用时才提示「共享 IP」。
            <span v-if="detail.session.network">机房网段 {{ detail.session.network }}。</span>
            登录时间为学生最近一次输入密码登录的时间（在签到时记录）；若晚于点名开始时间会提示「开签后登录」，可能为他人代签，请结合座位号、IP 等核实。学生一直保持登录状态时，登录时间可能早于点名。
            同一浏览器设备为多个账号签到时提示「同设备多账号」，更换浏览器或无痕模式可绕过，仅供参考。
          </p>
          <el-table :data="detail.students" row-key="userId" empty-text="本次点名无学生">
            <el-table-column prop="username" label="用户名" min-width="115" />
            <el-table-column prop="realname" label="姓名" min-width="90" />
            <el-table-column prop="seat" label="座位号" min-width="85" />
            <el-table-column label="签到时间" min-width="145">
              <template #default="{ row }">{{ dateText(row.signedAt) }}</template>
            </el-table-column>
            <el-table-column label="登录时间" min-width="145">
              <template #default="{ row }">{{ dateText(row.loginAt) }}</template>
            </el-table-column>
            <el-table-column prop="ip" label="签到 IP" min-width="145" show-overflow-tooltip />
            <el-table-column label="状态" min-width="86">
              <template #default="{ row }">{{ labels[(row as AttendanceStudent).status] }}</template>
            </el-table-column>
            <el-table-column label="异常提示" min-width="145">
              <template #default="{ row }">{{ anomalies(row as AttendanceStudent) || '—' }}</template>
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
              <el-input v-model="seat" maxlength="32" placeholder="例如 A12" />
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

      <el-card shadow="never">
        <template #header>
          <div class="attendance-actions">
            <strong>请假申请</strong>
            <el-tag v-if="pendingLeaves" type="warning">待审批 {{ pendingLeaves }}</el-tag>
            <el-button v-if="!overview.manager" :disabled="busy" @click="openLeave(null)">按时间请假</el-button>
          </div>
        </template>
        <el-table :data="overview.leaves" row-key="id" empty-text="暂无请假申请">
          <el-table-column v-if="overview.manager" label="学生" min-width="100">
            <template #default="{ row }">{{ row.realname || row.username }}</template>
          </el-table-column>
          <el-table-column label="请假时间" min-width="215">
            <template #default="{ row }">
              <el-button v-if="row.sessionId" link type="primary" :disabled="busy" @click="selectSession(row.sessionId)">
                {{ sessionOptions.find(item => item.id === row.sessionId)
                  ? dateText(sessionOptions.find(item => item.id === row.sessionId)?.startedAt) : `点名场次 #${row.sessionId}` }}
              </el-button>
              <span v-else>{{ dateText(row.beginsAt) }} 至 {{ dateText(row.endsAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="reason" label="原因" min-width="125" show-overflow-tooltip />
          <el-table-column label="状态" min-width="90">
            <template #default="{ row }">{{ leaveLabels[row.status as keyof typeof leaveLabels] }}</template>
          </el-table-column>
          <el-table-column v-if="overview.manager" label="审批" min-width="115">
            <template #default="{ row }">
              <template v-if="row.status === 'PENDING'">
                <el-button link type="success" :disabled="busy || !classId"
                  @click="act(() => attendanceApi(classId!).review(row.id, true), '已批准请假')">批准</el-button>
                <el-button link type="danger" :disabled="busy || !classId"
                  @click="act(() => attendanceApi(classId!).review(row.id, false), '已驳回请假')">驳回</el-button>
              </template>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>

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
.attendance-page { display: grid; gap: 16px; max-width: 1200px; margin: 0 auto; }
.attendance-heading, .attendance-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; }
.attendance-heading { justify-content: space-between; }
.attendance-heading h1 { margin: 0; font-size: 24px; }
.attendance-actions .el-select { width: min(100%, 260px); }
.attendance-actions .el-button { margin-left: 0; }
.attendance-row { margin-bottom: 12px; }
.attendance-note { color: var(--el-text-color-secondary); font-size: 13px; }
</style>
