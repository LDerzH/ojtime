<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { activeAttendance, attendanceApi, type ActiveAttendance } from '@/api/attendance'
import { useUserStore } from '@/stores/user'
import { subscribeLive } from '@/composables/liveUpdates'
import { playSound } from '@/composables/usePmNotifier'

/**
 * 课堂签到强制弹窗（学生端）。
 *
 * - 教师发起签到后，所有被点名学生在任意页面都会弹出，不可关闭；
 * - 填写姓名（已有实名则只读）与当前座位号后点击「确认签到」；
 * - 点击「请假」可就本次点名提交请假申请（原因必填），提交后由任课教师审批，
 *   批准后点名记为「已请假」、不计旷课；被驳回会重新弹出提醒签到；
 * - 已签到、已批准请假、或签到截止后自动消失；
 */
const userStore = useUserStore()
const active = ref<ActiveAttendance[]>([])
const busy = ref(false)
const seat = ref('')
const name = ref('')
const leaveMode = ref(false)
const leaveReason = ref('')
const leaving = ref(false)
const clock = ref(Date.now())
const clockOffset = ref(0)
let unsubscribe: (() => void) | undefined
let ticker: number | null = null
let lastSessionId: number | null = null
let activeRequest = 0

const pending = computed(() => active.value.filter(item =>
  item.status === 'WAITING' && Date.parse(item.deadline) > clock.value + clockOffset.value,
))
const current = computed<ActiveAttendance | null>(() => pending.value[0] ?? null)

const remaining = computed(() => {
  const item = current.value
  if (!item) return 0
  return Math.max(0, Math.ceil((Date.parse(item.deadline) - clock.value - clockOffset.value) / 1000))
})
const visible = computed(() => !!current.value && remaining.value > 0)
const countdown = computed(() => `${Math.floor(remaining.value / 60)}:${String(remaining.value % 60).padStart(2, '0')}`)

watch(visible, showing => {
  if (!showing && ticker !== null) {
    window.clearInterval(ticker)
    ticker = null
  }
})

watch(
  () => current.value?.sessionId,
  (id) => {
    const item = current.value
    leaveMode.value = false
    leaveReason.value = ''
    if (!item) {
      lastSessionId = null
      return
    }
    seat.value = item.seat ?? ''
    name.value = item.realname ?? ''
    if (id != null && id !== lastSessionId) {
      lastSessionId = id
      playSound()
    }
  },
  { immediate: true },
)

async function fetchActive() {
  if (!userStore.isLoggedIn) return
  const requestId = ++activeRequest
  try {
    const list = await activeAttendance()
    if (requestId !== activeRequest) return
    const now = Date.now()
    const items = Array.isArray(list) ? list : []
    if (items.length > 0) {
      clockOffset.value = Date.parse(items[0].serverNow) - now
      clock.value = now
    }
    active.value = items
    if (items.some(item => item.status === 'WAITING') && ticker === null) {
      ticker = window.setInterval(() => { clock.value = Date.now() }, 250)
    }
    if (items.length === 0) lastSessionId = null
  } catch {
    // 静默失败：下一轮继续尝试
  }
}

async function submit() {
  const item = current.value
  if (!item || busy.value) return
  const trimmedSeat = seat.value.trim()
  const trimmedName = name.value.trim()
  if (!trimmedSeat) {
    ElMessage.warning('请填写当前座位号')
    return
  }
  if (!trimmedName) {
    ElMessage.warning('请填写姓名')
    return
  }
  busy.value = true
  try {
    await attendanceApi(item.clazzId).sign(item.sessionId, trimmedSeat, trimmedName)
    ElMessage.success('签到成功')
    active.value = active.value.filter(row => row.sessionId !== item.sessionId)
    lastSessionId = null
    await fetchActive()
  } catch {
    // 请求层已提示错误；刷新一次以同步最新状态（例如签到已结束）
    await fetchActive()
  } finally {
    busy.value = false
  }
}

function noop() {
  /* 吞掉关闭事件，保持强制弹窗不可关闭 */
}

async function submitLeave() {
  const item = current.value
  if (!item || leaving.value) return
  const trimmedReason = leaveReason.value.trim()
  if (!trimmedReason) {
    ElMessage.warning('请填写请假原因')
    return
  }
  leaving.value = true
  try {
    await attendanceApi(item.clazzId).leave(item.sessionId, null, null, trimmedReason)
    ElMessage.success('请假申请已提交，等待老师审批')
    leaveMode.value = false
    leaveReason.value = ''
    active.value = active.value.filter(row => row.sessionId !== item.sessionId)
    lastSessionId = null
    await fetchActive()
  } catch {
    // 请求层已提示错误；刷新一次以同步最新状态（例如签到已结束）
    await fetchActive()
  } finally {
    leaving.value = false
  }
}

onMounted(() => {
  if (!userStore.isLoggedIn) return
  void fetchActive()
  unsubscribe = subscribeLive('attendance', fetchActive)
})

onBeforeUnmount(() => {
  activeRequest++
  unsubscribe?.()
  if (ticker !== null) window.clearInterval(ticker)
})
</script>

<template>
  <el-dialog
    :model-value="visible"
    :show-close="false"
    :close-on-click-modal="false"
    :close-on-press-escape="false"
    :destroy-on-close="false"
    append-to-body
    width="min(92vw, 420px)"
    class="attendance-dialog"
    @close="noop"
    @update:model-value="noop"
  >
    <template #header>
      <div class="att-head">
        <span class="att-badge">签到</span>
        <span class="att-title">课堂签到</span>
        <el-tag type="danger" effect="dark" size="small" class="att-countdown">{{ countdown }}</el-tag>
      </div>
    </template>

    <div class="att-body">
      <p class="att-class">{{ current?.clazzName }}<span class="att-sep">·</span>教师已发起签到，请在截止前完成。</p>
      <template v-if="!leaveMode">
        <el-form label-position="top" @submit.prevent="submit">
          <el-form-item label="姓名">
            <el-input v-model="name" :readonly="!!current?.realname?.trim()" maxlength="60" placeholder="请输入姓名" />
          </el-form-item>
          <el-form-item label="当前座位号">
            <el-input v-model="seat" maxlength="32" placeholder="例如 12" inputmode="numeric" autofocus />
          </el-form-item>
          <div class="att-actions">
            <el-button type="primary" size="large" native-type="submit" :loading="busy"
              :disabled="!seat.trim() || !name.trim()" class="att-submit">
              确认签到
            </el-button>
            <el-button size="large" plain type="warning" :disabled="busy || leaving" @click="leaveMode = true">
              请假
            </el-button>
          </div>
        </el-form>
      </template>
      <el-form v-else label-position="top" @submit.prevent="submitLeave">
        <p class="att-leave-tip">
          提交后由老师审批。批准后本次点名记为「已请假」，不计旷课；被驳回会再次提醒你签到。
        </p>
        <el-form-item label="请假原因">
          <el-input v-model="leaveReason" type="textarea" :rows="3" maxlength="500" show-word-limit
            placeholder="请填写请假原因" autofocus />
        </el-form-item>
        <div class="att-actions">
          <el-button size="large" :disabled="leaving" @click="leaveMode = false">返回签到</el-button>
          <el-button type="primary" size="large" native-type="submit" :loading="leaving"
            :disabled="!leaveReason.trim()" class="att-submit">
            提交请假申请
          </el-button>
        </div>
      </el-form>
    </div>
  </el-dialog>
</template>

<style scoped>
.att-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.att-badge {
  flex-shrink: 0;
  padding: 2px 8px;
  font-size: 12px;
  font-weight: 700;
  color: #fff;
  background-color: var(--el-color-primary);
  border-radius: 4px;
}
.att-title {
  font-size: 17px;
  font-weight: 700;
  color: var(--oj-text);
  line-height: 1.4;
}
.att-countdown {
  margin-left: auto;
  font-variant-numeric: tabular-nums;
}
.att-body {
  font-size: 14px;
  color: var(--oj-text);
}
.att-class {
  margin: 0 0 14px;
  font-size: 14px;
  line-height: 1.6;
  color: var(--oj-text-secondary);
}
.att-sep {
  margin: 0 6px;
  color: var(--oj-text-muted);
}
.att-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.att-actions .el-button + .el-button {
  margin-left: 0;
}
.att-submit {
  flex: 1;
}
.att-leave-tip {
  margin: 0 0 12px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--oj-text-secondary);
}
:deep(.attendance-dialog .el-dialog) {
  border-top: 4px solid var(--el-color-primary);
}
</style>
