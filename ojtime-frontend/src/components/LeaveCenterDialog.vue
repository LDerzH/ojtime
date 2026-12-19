<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { listClazz } from '@/api/clazz'
import { useCompactLayout } from '@/composables/useCompactLayout'
import { applyLeave, cancelLeave, myLeaves, type MyLeave } from '@/api/attendance'
import type { ClazzListItemVO } from '@/types/api'

/**
 * 学生端「我的请假」弹窗（头像下拉菜单入口）。
 *
 * - 按时间范围向某个已加入的班级提交请假申请（老师发起点名时也可在签到弹窗里针对该场次请假）；
 * - 列出本人跨班级的全部请假记录（待审批优先），待审批的可撤回；
 * - 审批由任课教师在「班级考勤」页处理，批准后点名记为「已请假」，不计旷课。
 */
const emit = defineEmits<{ close: [] }>()

const classes = ref<ClazzListItemVO[]>([])
const leaves = ref<MyLeave[]>([])
const loading = ref(true)
const failed = ref(false)
const busy = ref(false)
const clazzId = ref<number>()
const compact = useCompactLayout(720)
const range = ref<Date[] | null>(null)
const desktopRange = computed({
  get: () => range.value?.[0] && range.value[1] ? range.value : null,
  set: (dates: Date[] | null) => { range.value = dates },
})
function localTime(index: number) {
  return computed({
    get() {
      const date = range.value?.[index]
      if (!date) return ''
      return new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0,16)
    },
    set(value: string) {
      const updated = [...(range.value ?? [])]
      if (!value || !Number.isFinite(Date.parse(value))) delete updated[index]
      else updated[index] = new Date(value)
      range.value = updated
    },
  })
}
const start = localTime(0)
const end = localTime(1)
const invalidPeriod = computed(() => !!range.value?.[0] && !!range.value[1] && range.value[0] >= range.value[1])
const reason = ref('')

const leaveLabels: Record<MyLeave['status'], string> = { PENDING: '待审批', APPROVED: '已批准', REJECTED: '已驳回' }
const leaveTagTypes: Record<MyLeave['status'], 'warning' | 'success' | 'danger'> = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
}

const canSubmit = computed(() =>
  !!clazzId.value && !!range.value?.[0] && !!range.value?.[1] && !!reason.value.trim() && !invalidPeriod.value,
)

function dateText(value: string | null | undefined) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'
}

function leaveTime(row: MyLeave) {
  if (row.sessionId != null) return `点名场次 · ${dateText(row.sessionStartedAt)}`
  return `${dateText(row.beginsAt)} 至 ${dateText(row.endsAt)}`
}

async function loadClasses() {
  const items: ClazzListItemVO[] = []
  let page = 1
  let total: number
  do {
    const data = await listClazz({ page, size: 100 })
    items.push(...data.items)
    total = data.items.length === 0 ? items.length : data.total
    page++
  } while (items.length < total)
  return items
}

async function load() {
  loading.value = true
  failed.value = false
  try {
    const [mine, myClasses] = await Promise.all([myLeaves(), loadClasses()])
    leaves.value = mine
    classes.value = myClasses
    if (!clazzId.value && myClasses.length === 1) clazzId.value = myClasses[0].id
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

async function refreshLeaves() {
  leaves.value = await myLeaves()
}

async function submit() {
  const classId = clazzId.value
  const selected = range.value
  if (!canSubmit.value || busy.value || !classId || !selected?.[0] || !selected[1]) return
  busy.value = true
  try {
    await applyLeave({
      clazzId: classId,
      sessionId: null,
      beginsAt: selected[0].toISOString(),
      endsAt: selected[1].toISOString(),
      reason: reason.value.trim(),
    })
    ElMessage.success('请假申请已提交，等待老师审批')
    range.value = null
    reason.value = ''
    await refreshLeaves()
  } catch {
    // 请求层已提示错误
  } finally {
    busy.value = false
  }
}

async function withdraw(row: MyLeave) {
  if (busy.value) return
  busy.value = true
  try {
    await cancelLeave(row.id)
    ElMessage.success('已撤回请假申请')
    await refreshLeaves()
  } catch {
    // 请求层已提示错误；刷新列表同步最新状态（可能已被审批）
    await refreshLeaves().catch(() => undefined)
  } finally {
    busy.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-dialog :model-value="true" title="我的请假" width="min(94vw, 720px)" append-to-body @close="emit('close')">
    <div v-if="loading" role="status">正在加载请假信息…</div>
    <el-empty v-else-if="failed" description="请假信息加载失败">
      <el-button @click="load">重试</el-button>
    </el-empty>
    <template v-else>
      <section class="leave-apply">
        <h3 class="leave-heading">申请请假</h3>
        <el-form label-position="top" @submit.prevent="submit">
          <div class="leave-row">
            <el-form-item label="班级" class="leave-class">
              <el-select v-model="clazzId" filterable placeholder="选择班级" class="leave-field">
                <el-option v-for="item in classes" :key="item.id" :label="item.name" :value="item.id" />
              </el-select>
            </el-form-item>
            <el-form-item label="请假时间" class="leave-range">
              <div v-if="compact" class="compact-dates">
                <label>开始<input v-model="start" type="datetime-local" aria-label="开始时间" /></label>
                <label>结束<input v-model="end" type="datetime-local" aria-label="结束时间" /></label>
              </div>
              <el-date-picker v-else v-model="desktopRange" type="datetimerange" start-placeholder="开始时间"
                end-placeholder="结束时间" class="leave-field" />
              <small v-if="invalidPeriod" role="alert" class="date-error">结束时间必须晚于开始时间</small>
            </el-form-item>
          </div>
          <el-form-item label="请假原因">
            <el-input v-model="reason" type="textarea" :rows="3" maxlength="500" show-word-limit
              placeholder="请填写请假原因" />
          </el-form-item>
          <el-button type="primary" native-type="submit" :loading="busy" :disabled="!canSubmit">提交申请</el-button>
          <p class="leave-tip">
            老师发起签到时，也可以在签到弹窗里直接针对该场点名请假。批准后点名记为「已请假」，不计旷课。
          </p>
        </el-form>
      </section>

      <section class="leave-list">
        <h3 class="leave-heading">我的请假记录</h3>
        <div v-if="compact" class="leave-records">
          <p v-if="!leaves.length">暂无请假记录</p>
          <article v-for="item in leaves" :key="item.id">
            <div>
              <strong>{{ item.clazzName }}</strong>
              <el-tag size="small" :type="leaveTagTypes[item.status]">{{ leaveLabels[item.status] }}</el-tag>
              <el-button v-if="item.status === 'PENDING'" link type="danger" :disabled="busy"
                @click="withdraw(item)">撤回</el-button>
            </div>
            <small>{{ leaveTime(item) }}</small>
            <p>{{ item.reason }}</p>
          </article>
        </div>
        <el-table v-else :data="leaves" row-key="id" empty-text="暂无请假记录" size="small">
          <el-table-column prop="clazzName" label="班级" min-width="110" show-overflow-tooltip />
          <el-table-column label="请假时间" min-width="205">
            <template #default="{ row }">{{ leaveTime(row as MyLeave) }}</template>
          </el-table-column>
          <el-table-column prop="reason" label="原因" min-width="120" show-overflow-tooltip />
          <el-table-column label="状态" width="86">
            <template #default="{ row }">
              <el-tag size="small" effect="plain" :type="leaveTagTypes[(row as MyLeave).status]">
                {{ leaveLabels[(row as MyLeave).status] }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="72">
            <template #default="{ row }">
              <el-button v-if="(row as MyLeave).status === 'PENDING'" link type="danger" :disabled="busy"
                @click="withdraw(row as MyLeave)">撤回</el-button>
              <span v-else>—</span>
            </template>
          </el-table-column>
        </el-table>
      </section>
    </template>
  </el-dialog>
</template>

<style scoped>
.leave-apply + .leave-list {
  margin-top: 20px;
}
.leave-heading {
  margin: 0 0 12px;
  font-size: 15px;
  font-weight: 600;
  color: var(--oj-text);
}
.leave-row {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
}
.leave-class {
  width: 200px;
}
.leave-range {
  flex: 1;
  min-width: 320px;
}
.leave-field,
:deep(.leave-range .el-date-editor) {
  width: 100%;
}
.leave-tip {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--oj-text-secondary);
}
.date-error { color: var(--oj-danger); }
@media (max-width: 720px) {
  .leave-row { display: block; }
  .leave-class, .leave-range { width: 100%; min-width: 0; }
  .compact-dates { display: grid; width: 100%; gap: 8px; }
  .compact-dates label { display: grid; grid-template-columns: auto minmax(0,1fr); align-items: center; gap: 12px; }
  .compact-dates input { font: inherit; color: var(--oj-text); border: 1px solid var(--oj-border); border-radius: 5px; background: var(--el-bg-color); min-width: 0; padding: 4px 9px; }
  .leave-records article { padding: 12px 0; border-top: 1px solid var(--oj-border); overflow-wrap: anywhere; }
  .leave-records article div { display: flex; align-items: center; gap: 8px; }
  .leave-records button { margin-left: auto; }
  .leave-records small { display: block; margin-top: 6px; color: var(--oj-text-secondary); }
  .leave-records p { margin: 7px 0 0; }
}
</style>
