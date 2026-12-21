<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { attendanceApi, type AttendanceDetail, type AttendanceSeatLayout, type AttendanceStudent } from '@/api/attendance'
import { dateText, labels } from '@/utils/attendance'
import { seatNumbers, seatOccupancy } from '@/utils/attendanceSeatChart'
import SeatChartGrid from './SeatChartGrid.vue'

const props = defineProps<{ clazzId: number; clazzName: string; detail: AttendanceDetail; busy: boolean }>()
const model = defineModel<boolean>({ required: true })
const emit = defineEmits<{ refresh: []; correct: [student: AttendanceStudent] }>()

const api = attendanceApi(props.clazzId)
const sessionId = props.detail.session.id
const saved = ref<AttendanceSeatLayout | null>(null)
const drafts = ref<AttendanceSeatLayout[]>([])
const draft = ref<AttendanceSeatLayout>({
  room: '', rows: 5, columns: 8, axis: 'ROW', serpentine: false, corner: 'FRONT_LEFT',
})
const templateRoom = ref('')
const rememberRoom = ref(true)
const editing = ref(true)
const loading = ref(false)
const saving = ref(false)
const failed = ref(false)
const printing = ref(false)
const numbers = computed(() => seatNumbers(draft.value))
const roster = computed(() => seatOccupancy(props.detail.students, numbers.value.length * (numbers.value[0]?.length ?? 0)))
const groups = computed(() => [
  { title: '座位号缺失', rows: roster.value.needsSeat, editable: true },
  { title: '座位号无效或超出布局', rows: roster.value.outside, editable: true },
  { title: '未入座', rows: roster.value.other, editable: false },
])
const conflictStudents = computed(() => [...roster.value.seats.values()].filter(rows => rows.length > 1).flat())
const corners = [
  { value: 'FRONT_LEFT', label: '左前' }, { value: 'FRONT_RIGHT', label: '右前' },
  { value: 'BACK_LEFT', label: '左后' }, { value: 'BACK_RIGHT', label: '右后' },
] as const

async function load() {
  loading.value = true
  failed.value = false
  try {
    const result = await api.seatLayouts(sessionId)
    saved.value = result.session
    drafts.value = result.rooms
    if (result.session) {
      draft.value = { ...result.session }
      editing.value = false
    }
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}
onMounted(load)

function applyRoom(room: string) {
  const layout = drafts.value.find(item => item.room === room)
  if (layout) draft.value = { ...layout }
}

function edit() {
  rememberRoom.value = false
  editing.value = true
}

function cancel() {
  if (!saved.value) return
  draft.value = { ...saved.value }
  editing.value = false
  templateRoom.value = ''
}

async function save() {
  if (saving.value || !draft.value.room.trim() || !numbers.value.length) return
  saving.value = true
  try {
    const layout = await api.saveSeatLayout(sessionId, { ...draft.value }, rememberRoom.value)
    saved.value = layout
    draft.value = { ...layout }
    editing.value = false
    if (rememberRoom.value) drafts.value = [...drafts.value.filter(item => item.room !== layout.room), layout]
    ElMessage.success('座次表布局已保存')
  } catch {
    // The shared request handler displays server validation errors.
  } finally {
    saving.value = false
  }
}

async function print() {
  if (editing.value || !saved.value || printing.value) return
  printing.value = true
  await nextTick()
  try {
    window.print()
  } finally {
    printing.value = false
  }
}
</script>

<template>
  <el-dialog v-model="model" title="签到座次表" width="min(96vw, 960px)" :close-on-click-modal="false">
    <el-skeleton v-if="loading" :rows="4" animated />
    <el-empty v-else-if="failed" description="座次表布局加载失败">
      <el-button @click="load">重试</el-button>
    </el-empty>
    <template v-else>
      <p class="chart-session">{{ clazzName }} · {{ dateText(detail.session.startedAt) }}</p>
      <form v-if="editing" class="chart-form" @submit.prevent="save">
        <label v-if="drafts.length">
          <span>套用已保存的机房</span>
          <el-select v-model="templateRoom" aria-label="套用已保存的机房" placeholder="选择机房" @change="applyRoom">
            <el-option v-for="room in drafts" :key="room.room" :label="room.room" :value="room.room" />
          </el-select>
        </label>
        <label>
          <span>机房名称</span>
          <el-input v-model.trim="draft.room" aria-label="机房名称" maxlength="64" placeholder="例如 机房一" />
        </label>
        <label>
          <span>排数</span>
          <el-input-number v-model="draft.rows" aria-label="排数" :min="1" :max="30" :precision="0" />
        </label>
        <label>
          <span>列数</span>
          <el-input-number v-model="draft.columns" aria-label="列数" :min="1" :max="24" :precision="0" />
        </label>
        <label>
          <span>编号方向</span>
          <el-select v-model="draft.axis" aria-label="编号方向">
            <el-option label="按行" value="ROW" /><el-option label="按列" value="COLUMN" />
          </el-select>
        </label>
        <label>
          <span>编号方式</span>
          <el-select v-model="draft.serpentine" aria-label="编号方式">
            <el-option label="连续" :value="false" /><el-option label="蛇形（一条龙）" :value="true" />
          </el-select>
        </label>
        <label>
          <span>1 号座位</span>
          <el-select v-model="draft.corner" aria-label="1 号座位">
            <el-option v-for="corner in corners" :key="corner.value" :label="corner.label" :value="corner.value" />
          </el-select>
        </label>
        <div class="chart-actions">
          <el-checkbox v-model="rememberRoom">同时保存为本班机房模板</el-checkbox>
          <el-button v-if="saved" :disabled="saving" @click="cancel">取消修改</el-button>
          <el-button type="primary" native-type="submit" :loading="saving"
            :disabled="!draft.room.trim() || !numbers.length">保存并生成座次表</el-button>
        </div>
      </form>
      <div v-else class="chart-toolbar">
        <strong>{{ saved?.room }}</strong>
        <el-button @click="edit">编辑布局</el-button>
        <el-button :loading="busy" @click="emit('refresh')">刷新签到</el-button>
        <el-button @click="print">打印 / 保存 PDF</el-button>
      </div>
      <p v-if="!numbers.length" role="status">请输入有效的排数和列数，总座位数不超过 300。</p>
      <SeatChartGrid v-else :numbers="numbers" :seats="editing ? undefined : roster.seats" />
      <template v-if="!editing">
        <section v-if="roster.conflicts" class="chart-issues">
          <h3>座位冲突 · {{ roster.conflicts }} 个座位</h3>
          <el-button v-for="student in conflictStudents" :key="student.userId" link type="danger"
            @click="emit('correct', student)">{{ student.realname || student.username }} · 更正座位</el-button>
        </section>
        <section v-for="group in groups.filter(item => item.rows.length)" :key="group.title" class="chart-issues">
          <h3>{{ group.title }} · {{ group.rows.length }} 人</h3>
          <ul>
            <li v-for="student in group.rows" :key="student.userId">
              {{ student.realname || student.username }} · {{ group.editable ? (student.seat || '缺座位号') : labels[student.status] }}
              <el-button v-if="group.editable" type="primary" link @click="emit('correct', student)">更正座位</el-button>
            </li>
          </ul>
        </section>
      </template>
    </template>
    <Teleport to="body">
      <article v-if="printing" class="attendance-seat-print">
        <h1>{{ clazzName }} · 签到座次表</h1>
        <p>{{ saved?.room }} · {{ dateText(detail.session.startedAt) }}</p>
        <SeatChartGrid :numbers="numbers" :seats="roster.seats" />
      </article>
    </Teleport>
  </el-dialog>
</template>

<style scoped>
.chart-session { margin: 0 0 12px; color: var(--el-text-color-secondary); }
.chart-form { display: grid; grid-template-columns: repeat(auto-fit, minmax(140px, 1fr)); gap: 10px; margin-bottom: 12px; }
.chart-form :is(label, label span) { display: block; }
.chart-form label > span { margin-bottom: 4px; }
.chart-form :is(.el-input-number, .el-select) { width: 100%; }
.chart-toolbar, .chart-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.chart-toolbar .el-button, .chart-actions .el-button { margin: 0; }
.chart-actions { grid-column: 1 / -1; }
.chart-issues { margin: 8px 0 0; border-top: 1px solid var(--el-border-color); padding-top: 6px; }
.chart-issues h3 { margin: 0 0 4px; font-size: 14px; }
.chart-issues ul { margin: 0; padding-left: 20px; }
.chart-issues li { margin-top: 3px; }
</style>

<style>
.attendance-seat-print { display: none; }
@media print {
  body:has(> .attendance-seat-print) > :not(.attendance-seat-print) { display: none !important; }
  body:has(> .attendance-seat-print) { overflow: visible !important; background: white; color: #111; }
  .attendance-seat-print { display: block; padding: 8px; }
}
</style>
