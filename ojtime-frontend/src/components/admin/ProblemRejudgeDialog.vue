<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { previewRejudge, rejudgeProblem, type RejudgePreview, type RejudgeSelection } from '@/api/record'

const emit = defineEmits<{ queued: [] }>()
const visible = ref(false)
const busy = ref(false)
const sending = ref(false)
const id = ref(0)
const title = ref('')
const version = ref<number>()
const versions = ref<number[]>([])
const from = ref<Date | null>(null)
const until = ref<Date | null>(null)
const preview = ref<RejudgePreview>()
const error = ref('')
let requestId = 0
const selection = computed<RejudgeSelection>(() => ({
  dataVersion: version.value,
  from: from.value?.toISOString(),
  until: until.value?.toISOString(),
}))

function open(problemId: number, pid: string, name: string) {
  id.value = problemId
  title.value = pid + ' · ' + name
  version.value = undefined
  versions.value = []
  from.value = until.value = null
  preview.value = undefined
  visible.value = true
}
defineExpose({ open })

async function refresh() {
  const current = ++requestId
  preview.value = undefined
  error.value = ''
  busy.value = false
  if (!visible.value) return
  if (from.value && until.value && from.value >= until.value) {
    error.value = '结束时间必须晚于开始时间'
    return
  }
  busy.value = true
  try {
    const result = await previewRejudge(id.value, selection.value)
    if (current === requestId) {
      preview.value = result
      versions.value = result.versions
    }
  } catch {
    if (current === requestId) error.value = '预览失败，请检查当前测试数据或重新预览。'
  } finally {
    if (current === requestId) busy.value = false
  }
}
watch([visible, selection], refresh)

async function confirm() {
  const target = preview.value
  if (!target?.affected || busy.value || sending.value) return
  sending.value = true
  try {
    await ElMessageBox.confirm(
      `将重新评测 ${target.affected} 条提交，其中 ${target.accepted} 条已通过。原成绩会存档，重测后成绩可能改变。`,
      '确认重测范围', { confirmButtonText: '确认重测', cancelButtonText: '返回检查', type: 'warning' },
    )
  } catch {
    sending.value = false
    return
  }
  try {
    if (!visible.value || preview.value?.previewToken !== target.previewToken) return
    const result = await rejudgeProblem(id.value, selection.value, target.previewToken)
    ElMessage.success(`已将 ${result.affected} 条提交加入重测队列`)
    visible.value = false
    emit('queued')
  } catch {
    // A stale preview cannot be retried without a new confirmation.
    await refresh()
  } finally {
    sending.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" width="min(94vw, 530px)" title="选择重测范围"
    :close-on-click-modal="false" :close-on-press-escape="!sending" :show-close="!sending" append-to-body>
    <div class="selection">
      <strong>{{ title }}</strong>
      <el-form label-position="top" :disabled="sending">
        <el-form-item label="上次评测使用的数据">
          <el-select v-model="version" placeholder="全部版本" clearable aria-label="原数据版本">
            <el-option v-for="v in versions" :key="v" :value="v" :label="v === 0 ? '未记录版本' : 'v' + v" />
          </el-select>
        </el-form-item>
        <div class="dates">
          <el-form-item label="提交起始时间（含）">
            <el-date-picker v-model="from" type="datetime" placeholder="不限" />
          </el-form-item>
          <el-form-item label="提交结束时间（不含）">
            <el-date-picker v-model="until" type="datetime" placeholder="不限" />
          </el-form-item>
        </div>
      </el-form>
      <div class="summary" aria-live="polite" v-loading="busy">
        <template v-if="preview">
          <div>将重测 <b>{{ preview.affected }}</b> 条，含 {{ preview.accepted }} 条已通过</div>
          <small>跳过 {{ preview.skipped }} 条排队中、判题中或已作废的记录。</small>
          <small v-if="preview.currentVersion">当前数据为 v{{ preview.currentVersion }}，重新判题时读取当时的最新版本。</small>
        </template>
        <template v-else-if="error">
          {{ error }}
          <el-button link type="primary" @click="refresh">重新预览</el-button>
        </template>
      </div>
    </div>
    <template #footer>
      <el-button :disabled="sending" @click="visible = false">取消</el-button>
      <el-button type="primary" :disabled="busy || !preview?.affected" :loading="sending" @click="confirm">
        重测 {{ preview?.affected || 0 }} 条
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.selection strong { display: block; overflow-wrap: anywhere; margin-bottom: 18px; }
.dates { display: grid; grid-template-columns: repeat(auto-fit, minmax(195px, 1fr)); gap: 0 12px; }
.dates :deep(.el-date-editor) { width: 100%; }
.summary { border-radius: 8px; background: var(--el-fill-color-light); padding: 14px; min-height: 76px; line-height: 1.6; }
.summary b { color: var(--el-color-primary); font-size: 18px; }
.summary small { display: block; font-size: 13px; color: var(--el-text-color-regular); }
</style>
