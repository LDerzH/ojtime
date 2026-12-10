<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { getRecord } from '@/api/record'
import type { RecordDetailVO } from '@/types/api'
import StatusTag from '@/components/StatusTag.vue'
import CodeEditor from '@/components/CodeEditor.vue'
import { useIdePrefStore } from '@/stores/idePref'
import { isPendingStatus, statusLabel } from '@/utils/judge'
import { formatDateTime, formatMemoryKb, formatTimeMs } from '@/utils/format'

/**
 * 提交记录详情弹窗（阶段180）。
 *
 * 用于比赛页「提交情况」列表与「我的提交状态」列，点击后**就地弹窗**展示某条记录
 * 的状态 / 逐点 / 代码，不再跳转到 `/records/:id`。
 *
 * 判题中（WAITING/COMPILING/JUDGING）会轮询刷新。
 *
 * 盲测保护：OI 进行中学生查看自己提交时，后端已屏蔽 status/score/cases，本组件优雅降级为
 * 「已提交」+ 只展示代码。
 */
const visible = ref(false)
const loading = ref(false)
const record = ref<RecordDetailVO | null>(null)
const idePref = useIdePrefStore()

onMounted(() => {
  void idePref.ensureLoaded()
})

let timer: number | undefined

/** OI 进行中盲测：无状态（后端置 null） */
const blind = computed(() => !!record.value && record.value.status == null)

function stopPoll() {
  if (timer) {
    window.clearTimeout(timer)
    timer = undefined
  }
}

async function fetchRecord(id: number) {
  try {
    record.value = await getRecord(id)
  } catch {
    record.value = null
  } finally {
    loading.value = false
  }
  // 判题中继续轮询
  if (visible.value && isPendingStatus(record.value?.status)) {
    timer = window.setTimeout(() => {
      if (record.value) fetchRecord(record.value.id)
    }, 2500)
  }
}

/** 打开弹窗加载指定记录 */
function open(recordId: number) {
  if (recordId == null) return
  stopPoll()
  record.value = null
  loading.value = true
  visible.value = true
  fetchRecord(recordId)
}

function close() {
  stopPoll()
}

onBeforeUnmount(stopPoll)

/** 逐点明细标题 */
const casesTitle = computed(() => {
  const l = record.value?.language
  if (l === '_') return '客观题判分明细'
  if (l === 'answer') return '答案比对明细'
  return '测试点明细'
})

/** 语言展示（与提交结果页一致口径） */
const languageLabel = computed(() => {
  const r = record.value
  if (!r) return ''
  const l = (r.language ?? '').trim()
  if (l === '_') return '客观题'
  if (l === 'answer') return '提交答案'
  if (l === 'cpp' || l === 'c++') {
    const digits = (r.std ?? '').toLowerCase().match(/(\d{2})/)
    const name = digits ? `C++${digits[1]}` : 'C++'
    return r.optimize === true ? `${name} · O2` : name
  }
  if (l === 'python' || l === 'py' || l.startsWith('python')) return 'Python'
  if (l === 'java') return 'Java'
  return l
})

/** 展示用代码语言（客观题/答案题按纯文本） */
const editorLanguage = computed(() => {
  const l = record.value?.language
  if (!l || l === '_' || l === 'answer') return ''
  return l
})

defineExpose({ open })
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="record ? `提交详情 · #${record.id}` : '提交详情'"
    width="900px"
    top="6vh"
    destroy-on-close
    @closed="close"
  >
    <div v-loading="loading" class="rd-body">
      <template v-if="record">
        <!-- 盲测提示 -->
        <el-alert
          v-if="blind"
          type="info"
          :closable="false"
          show-icon
          title="比赛进行中"
          description="为避免影响比赛公平，暂不显示本题判题结果，仅可查看你提交的代码。"
          class="blind-alert"
        />

        <div class="rd-head">
          <div class="rd-head-left">
            <StatusTag v-if="!blind" :status="record.status" />
            <el-tag v-else type="info" effect="plain">已提交</el-tag>
            <span class="rd-prob">
              <span class="oj-num rd-pid">#{{ record.problemPid }}</span>
              {{ record.problemTitle || '（题目）' }}
            </span>
          </div>
          <div v-if="!blind" class="rd-head-right oj-num">
            <span>得分 {{ record.score }}</span>
          </div>
        </div>

        <el-descriptions :column="4" border size="small" class="rd-desc">
          <el-descriptions-item label="语言">{{ languageLabel || '-' }}</el-descriptions-item>
          <el-descriptions-item label="耗时">
            {{ blind ? '-' : formatTimeMs(record.timeMs) }}
          </el-descriptions-item>
          <el-descriptions-item label="内存">
            {{ blind ? '-' : formatMemoryKb(record.memoryKb) }}
          </el-descriptions-item>
          <el-descriptions-item label="提交时间">{{ formatDateTime(record.createdAt) }}</el-descriptions-item>
          <el-descriptions-item v-if="!blind" label="状态">
            {{ statusLabel(record.status) }}
          </el-descriptions-item>
          <el-descriptions-item v-if="!blind && record.judgedAt" label="判题完成">
            {{ formatDateTime(record.judgedAt) }}
          </el-descriptions-item>
          <el-descriptions-item v-if="!blind && record.rejudgeCount" label="重测次数">
            {{ record.rejudgeCount }}
          </el-descriptions-item>
        </el-descriptions>

        <!-- 编译信息（CE） -->
        <div v-if="!blind && record.compilerMsg" class="rd-section">
          <div class="rd-section-title">编译信息</div>
          <pre class="rd-msg">{{ record.compilerMsg }}</pre>
        </div>

        <!-- 子任务 -->
        <div v-if="!blind && (record.subtaskResults?.length ?? 0) > 0" class="rd-section">
          <div class="rd-section-title">子任务得分</div>
          <el-table :data="record.subtaskResults" size="small" stripe>
            <el-table-column prop="id" label="子任务" width="120" />
            <el-table-column prop="score" label="得分" width="90" align="right" class-name="oj-num" />
            <el-table-column prop="maxScore" label="满分" width="90" align="right" class-name="oj-num" />
            <el-table-column label="依赖" width="110" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.eligible === false" size="small" type="warning" effect="plain">未满足</el-tag>
                <span v-else>—</span>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <!-- 逐点 -->
        <div v-if="!blind && (record.cases?.length ?? 0) > 0" class="rd-section">
          <div class="rd-section-title">{{ casesTitle }}</div>
          <el-table :data="record.cases" size="small" stripe max-height="32vh">
            <el-table-column prop="caseIdx" label="#" width="70" align="center" class-name="oj-num" />
            <el-table-column label="状态" width="110">
              <template #default="{ row }"><StatusTag :status="row.status" /></template>
            </el-table-column>
            <el-table-column label="得分" width="90" align="right" class-name="oj-num">
              <template #default="{ row }">
                {{ row.score }}<span v-if="row.maxScore" class="rd-max"> / {{ row.maxScore }}</span>
              </template>
            </el-table-column>
            <el-table-column label="耗时" width="100" align="right" class-name="oj-num">
              <template #default="{ row }">{{ formatTimeMs(row.timeMs) }}</template>
            </el-table-column>
            <el-table-column label="内存" width="100" align="right" class-name="oj-num">
              <template #default="{ row }">{{ formatMemoryKb(row.memoryKb) }}</template>
            </el-table-column>
            <el-table-column label="提示" min-width="140" show-overflow-tooltip>
              <template #default="{ row }">{{ row.message || '-' }}</template>
            </el-table-column>
          </el-table>
        </div>

        <!-- 代码 -->
        <div class="rd-section">
          <div class="rd-section-title">提交代码</div>
          <CodeEditor
            v-if="record.code"
            :model-value="record.code"
            :language="editorLanguage"
            readonly
            height="auto"
            max-height="40vh"
            :font-size="idePref.fontSize"
            :font-family="idePref.fontFamilyCss"
            :theme-override="idePref.theme"
          />
          <div v-else class="rd-empty">（无代码或无权查看）</div>
        </div>
      </template>
      <div v-else-if="!loading" class="rd-empty">加载失败或记录不存在。</div>
    </div>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.rd-body {
  min-height: 120px;
}

.blind-alert {
  margin-bottom: 12px;
}

.rd-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.rd-head-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.rd-prob {
  font-size: 14px;
  color: var(--oj-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rd-pid {
  color: var(--oj-text-muted);
  margin-right: 4px;
}

.rd-head-right {
  flex-shrink: 0;
  font-weight: 600;
  color: var(--oj-text);
}

.rd-desc {
  margin-bottom: 8px;
}

.rd-section {
  margin-top: 16px;
}

.rd-section-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--oj-text-secondary);
  margin-bottom: 8px;
}

.rd-msg {
  margin: 0;
  padding: 10px 12px;
  background: var(--el-fill-color-light);
  border-radius: 4px;
  font-family: var(--oj-font-mono);
  font-size: 12.5px;
  white-space: pre-wrap;
  word-break: break-all;
  color: var(--oj-text-secondary);
}

.rd-max {
  color: var(--oj-text-muted);
}

.rd-empty {
  padding: 18px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}
</style>
