<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onBeforeUnmount, onMounted, ref, watchEffect } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ArrowLeft,
  ArrowRight,
  Check,
  CircleCheckFilled,
  CircleCloseFilled,
  Clock,
  DocumentCopy,
  Loading,
  QuestionFilled,
  Refresh,
  RefreshRight,
  WarningFilled,
} from '@element-plus/icons-vue'
import { getRecord, getRecordJudgeHistory, rejudgeRecord, cancelRecordScore } from '@/api/record'
import type { RecordDetailVO, RecordJudgeHistoryVO } from '@/types/api'
import StatusTag from '@/components/StatusTag.vue'
import AcCelebrate from '@/components/AcCelebrate.vue'
import CodeEditor from '@/components/CodeEditor.vue'
import RLink from '@/components/RLink.vue'
import { useUserStore } from '@/stores/user'
import { useIdePrefStore } from '@/stores/idePref'
import { useGoBack } from '@/composables/useGoBack'
import {
  isPendingStatus,
  statusLabel,
  statusLabelEn,
  statusLabelFull,
  statusTone,
} from '@/utils/judge'
import { formatDateTime, formatMemoryKb, formatTimeMs } from '@/utils/format'

const route = useRoute()
const userStore = useUserStore()
const idePref = useIdePrefStore()
const { goBack } = useGoBack('/records')

const loading = ref(false)
const record = ref<RecordDetailVO | null>(null)

/** AC 庆祝弹窗显不显示 */
const showCelebrate = ref(false)
/** 本次会话已庆祝过的记录 id，避免刷新/轮询重复弹出 */
const celebratedIds = new Set<number>

/** 非编译运行题（客观题 '_' / 提交答案题 'answer'）：无用时/内存列，逐点文案不同 */
const isTextAnswer = computed(
  () => record.value?.language === '_' || record.value?.language === 'answer',
)

// ===== 结果页头部（克制版：状态胶囊 / 题目名 / 得分） =====

/** 是否判题中（胶囊显示 loading 动画） */
const heroPending = computed(() => isPendingStatus(record.value?.status))

/** 是否盲测中（OI 比赛未结束）：不展示 AC/WA/报错，统一显示「结果暂不可见」 */
const blinded = computed(() => Boolean(record.value?.blind))

/** 状态胶囊色调（ac/wa/warn/se/pending） */
const heroTone = computed(() => (blinded.value ? 'pending' : statusTone(record.value?.status)))

/** 胶囊英文文案 */
const heroStatusEn = computed(() => (blinded.value ? 'HIDDEN' : statusLabelEn(record.value?.status)))

/** 胶囊中文文案 */
const heroStatusZh = computed(() =>
  blinded.value ? '结果暂不可见' : statusLabel(record.value?.status),
)

/** 盲测说明文案 */
const blindHint = computed(
  () => '比赛进行中，本次评测结果将在比赛结束后可见。',
)

/** 胶囊图标：判题中转圈、AC 对勾、WA 叉、其余警示、未知问号 */
const heroIcon = computed(() => {
  if (blinded.value) return QuestionFilled
  if (heroPending.value) return Loading
  switch (record.value?.status) {
    case 'AC':
      return CircleCheckFilled
    case 'WA':
      return CircleCloseFilled
    case 'TLE':
    case 'MLE':
    case 'RE':
    case 'CE':
      return WarningFilled
    default:
      return QuestionFilled
  }
})

/** 是否展示得分（判题中不展示具体分值，显示占位） */
const heroShowScore = computed(() => !heroPending.value)

/** 满分（>0 时以 `得分 / 满分` 展示） */
const heroMaxScore = computed(() => totalMaxScore.value)

/**
 * 语言展示文案（阶段162 统一口径 / 阶段168 调整 O2 口径）：
 * - cpp + std=c++14 → `C++14`（c++17 → `C++17` …）；std 空 → `C++`
 * - cpp 且开启 O2 → `C++14 · O2`；关闭 / 未指定则不加标记（阶段168）
 * - python → `Python`；java → `Java`；`_` → `客观题`；`answer` → `提交答案`
 */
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

/** 逐点明细标题 */
const casesTitle = computed(() => {
  if (record.value?.language === '_') return '客观题判分明细'
  if (record.value?.language === 'answer') return '答案比对明细'
  return '测试点明细'
})

/** 总分满分（配置了子任务则 Σ 各子任务满分，否则 Σ 各测试点满分；无 maxScore 时为 0） */
const totalMaxScore = computed(() => {
  const st = record.value?.subtaskResults ?? []
  if (st.length) return st.reduce((sum, s) => sum + (s.maxScore ?? 0), 0)
  return (record.value?.cases ?? []).reduce((sum, c) => sum + (c.maxScore ?? 0), 0)
})

/** 是否配置了子任务（结果页按子任务展示） */
const hasSubtasks = computed(() => (record.value?.subtaskResults?.length ?? 0) > 0)

/** 代码区块标题里的语言标签（与 languageLabel 同口径，如 `C++14`） */
const codeLangLabel = computed(() => languageLabel.value)

/** 代码文本拆行（统一换行符），用于判断是否有可展示内容 */
const codeLines = computed(() => {
  const c = record.value?.code
  if (c == null) return []
  return c.replace(/\r\n?/g, '\n').split('\n')
})

/** 展示用的代码语言：客观题 '_' / 提交答案题 'answer' 非代码，按纯文本渲染 */
const editorLanguage = computed(() => {
  const l = record.value?.language
  if (!l || l === '_' || l === 'answer') return ''
  return l
})

/** 已复制提示（短暂显示） */
const copied = ref(false)
let copiedTimer: number | undefined

/** 复制代码到剪贴板（clipboard API 不可用时降级到 textarea） */
async function copyCode() {
  const text = record.value?.code ?? ''
  if (!text) return
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
    } else {
      // http 环境降级：临时 textarea + execCommand
      const ta = document.createElement('textarea')
      ta.value = text
      ta.style.position = 'fixed'
      ta.style.opacity = '0'
      document.body.appendChild(ta)
      ta.select()
      document.execCommand('copy')
      document.body.removeChild(ta)
    }
    copied.value = true
    if (copiedTimer) window.clearTimeout(copiedTimer)
    copiedTimer = window.setTimeout(() => {
      copied.value = false
    }, 1600)
  } catch {
    ElMessage.warning('复制失败，请手动选择代码复制')
  }
}

/** 轮询间隔（毫秒） */
const POLL_INTERVAL = 2500
let timer: number | undefined

/** 加载记录，并据状态决定是否继续轮询 */
/** 是否可重测（仅管理员 judge.rejudge） */
const canRejudge = computed(() => userStore.can('judge.rejudge'))

const canCancel = computed(() => record.value?.canManageScore === true)
const canceling = ref(false)

/** 取消/恢复成绩 */
async function handleCancel() {
  const r = record.value
  if (!r) return
  const cancel = !r.canceled
  try {
    await ElMessageBox.confirm(
      cancel
        ? '取消成绩后，该提交将不计入榜单与统计（记录保留，可恢复）。确定取消吗？'
        : '恢复该提交的成绩，使其重新计入榜单与统计。确定恢复吗？',
      cancel ? '取消成绩' : '恢复成绩',
      { confirmButtonText: '确定', cancelButtonText: '返回', type: 'warning' },
    )
  } catch {
    return
  }
  canceling.value = true
  try {
    record.value = await cancelRecordScore(r.id, cancel)
    ElMessage.success(cancel ? '已取消成绩' : '已恢复成绩')
  } catch {
    // 拦截器已提示
  } finally {
    canceling.value = false
  }
}

/** 重测中 */
const rejudging = ref(false)

/** 重测：确认后调接口，记录回到 WAITING 并由轮询展示新结果 */
async function handleRejudge() {
  const r = record.value
  if (!r) return
  try {
    await ElMessageBox.confirm(
      '将清空本题上次判题结果并重新评测，确定继续吗？',
      '重测确认',
      { confirmButtonText: '开始重测', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  rejudging.value = true
  try {
    record.value = await rejudgeRecord(r.id)
    // 重测后旧快照列表失效，下次打开重新拉取
    historyList.value = []
    expandedIds.value = []
    ElMessage.success('已提交重测，正在重新判题…')
    scheduleIfPending()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    rejudging.value = false
  }
}

/** 是否本人提交 */
const isOwner = computed(
  () => !!record.value && record.value.userId === userStore.userInfo?.id,
)

/** 「重测记录」入口是否显示：有历史且本人 / 管理员（接口已控权） */
const showHistoryBtn = computed(
  () => (record.value?.rejudgeCount ?? 0) > 0 && (isOwner.value || canRejudge.value),
)

// ===== 重测历史弹窗（阶段161） =====
const historyVisible = ref(false)
const historyLoading = ref(false)
const historyError = ref('')
const historyList = ref<RecordJudgeHistoryVO[]>([])
/** 已展开逐点明细的历史条目 id */
const expandedIds = ref<number[]>([])

function toggleHistoryItem(id: number) {
  expandedIds.value = expandedIds.value.includes(id)
    ? expandedIds.value.filter((x) => x !== id)
    : [...expandedIds.value, id]
}

async function loadHistory() {
  const r = record.value
  if (!r) return
  historyLoading.value = true
  historyError.value = ''
  try {
    historyList.value = await getRecordJudgeHistory(r.id)
  } catch {
    historyError.value = '加载失败，请重试'
  } finally {
    historyLoading.value = false
  }
}

function openHistory() {
  historyVisible.value = true
  expandedIds.value = []
  loadHistory()
}

/** 弹窗宽度：窄屏 94vw，宽屏 760px */
const winWidth = ref(typeof window !== 'undefined' ? window.innerWidth : 1280)
function onResize() {
  winWidth.value = window.innerWidth
}
const historyDialogWidth = computed(() => (winWidth.value < 768 ? '94vw' : '760px'))

/** 信息表（descriptions）响应式列数（阶段167 / 阶段168）：宽屏固定 3 列（两行三列）→ 683 附近两列 → 420 单列，避免窄屏裁切/溢出 */
const descColumns = computed(() => {
  const w = winWidth.value
  if (w >= 768) return 3
  if (w >= 480) return 2
  return 1
})

/** 若记录刚判定为 AC，弹庆祝窗（同一记录只弹一次） */
function maybeCelebrate() {
  const r = record.value
  if (!r || r.status !== 'AC') return
  if (celebratedIds.has(r.id)) return
  celebratedIds.add(r.id)
  showCelebrate.value = true
}

async function load() {
  const id = Number(route.params.id)
  if (!Number.isFinite(id)) return
  loading.value = true
  historyList.value = []
  expandedIds.value = []
  try {
    record.value = await getRecord(id)
    scheduleIfPending()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

/** 判题中则每 2-3 秒轮询一次，直到终态 */
function scheduleIfPending() {
  stopPolling()
  if (record.value && isPendingStatus(record.value.status)) {
    timer = window.setInterval(async () => {
      const id = Number(route.params.id)
      if (!Number.isFinite(id)) return
      try {
        const prev = record.value?.status
        record.value = await getRecord(id)
        if (!isPendingStatus(record.value.status)) {
          stopPolling()
          // 刚判完：若从非终态/非 AC 变为 AC，则弹庆祝窗
          if (prev !== 'AC') maybeCelebrate()
        }
      } catch {
        stopPolling()
      }
    }, POLL_INTERVAL)
  }
}

function stopPolling() {
  if (timer !== undefined) {
    window.clearInterval(timer)
    timer = undefined
  }
}

function handleRefresh() {
  ElMessage.info('已刷新')
  load()
}

onMounted(() => {
  load()
  window.addEventListener('resize', onResize)
  void idePref.ensureLoaded()
})

// 动态页面标题
watchEffect(() => {
  const r = record.value
  if (r) {
    const pTitle = r.problemTitle ? `${r.problemTitle} - ` : ''
    document.title = `${pTitle}提交 #${r.id} · OJTime`
  }
})
onBeforeUnmount(() => {
  stopPolling()
  window.removeEventListener('resize', onResize)
})
</script>

<template>
  <div class="submit-result" v-loading="loading">
    <template v-if="record">
      <el-card shadow="never" class="result-card">
        <div class="result-head">
          <el-button text :icon="ArrowLeft" class="head-back" @click="goBack">
            返回
          </el-button>

          <div class="head-title">
            <span
              class="status-pill"
              :class="`pill--${heroTone}`"
              :title="blinded ? blindHint : statusLabelFull(record.status)"
              :aria-label="blinded ? blindHint : `判题结果：${statusLabelFull(record.status)}`"
            >
              <el-icon
                class="pill-icon"
                :class="{ 'is-spin': heroPending }"
                aria-hidden="true"
              >
                <component :is="heroIcon" />
              </el-icon>
              <span class="pill-zh">{{ heroStatusZh }}</span>
              <span class="pill-en">{{ heroStatusEn }}</span>
            </span>

            <RLink
              :to="`/problems/${record.problemPid}`"
              class="head-problem"
            >
              {{ record.problemTitle || `#${record.problemPid}` }}
            </RLink>
            <span v-if="record.problemTitle" class="head-pid">#{{ record.problemPid }}</span>
            <span class="head-rid">提交 #{{ record.id }}</span>
          </div>

          <div class="head-right">
            <div class="head-score">
              <el-tag v-if="record.canceled" type="danger" effect="dark" size="small" class="cancel-tag">
                {{ record.aiCanceled ? 'AI 违规 · 已取消评测' : '已取消成绩' }}
              </el-tag>
              <template v-else-if="heroShowScore">
                <span class="head-score-num">{{ record.score }}</span>
                <span v-if="heroMaxScore > 0" class="head-score-max">/ {{ heroMaxScore }}</span>
              </template>
              <span v-else class="head-score-pending">判题中…</span>
            </div>

            <div class="head-actions">
              <el-button size="small" :icon="Refresh" @click="handleRefresh">刷新</el-button>
              <el-button
                v-if="showHistoryBtn"
                size="small"
                :icon="Clock"
                @click="openHistory"
              >
                重测记录 ({{ record.rejudgeCount }})
              </el-button>
              <el-button
                v-if="canRejudge"
                size="small"
                :icon="RefreshRight"
                :loading="rejudging"
                :disabled="record.canceled || ['WAITING', 'COMPILING', 'JUDGING', 'CANCELED'].includes(record.status ?? '')"
                @click="handleRejudge"
              >
                重测
              </el-button>
              <el-button
                v-if="canCancel && !record.aiCanceled"
                size="small"
                type="warning"
                :icon="CircleCloseFilled"
                :loading="canceling"
                @click="handleCancel"
              >
                {{ record.canceled ? '恢复成绩' : '取消成绩' }}
              </el-button>
            </div>
          </div>
        </div>

        <!-- 信息表（阶段167：标题行 + 信息表两行结构；阶段168：6 项、两行三列）
             第一行 语言/难度/提交时间，第二行 用时/内存/判题完成；已去掉「重测」项。
             窄屏自适应列数（宽屏 3 列、683→2、420→1），不裁切、不溢出。 -->
        <el-descriptions :column="descColumns" border class="result-desc">
          <el-descriptions-item label="语言">{{ languageLabel }}</el-descriptions-item>
          <el-descriptions-item label="提交人">
            <RLink
              v-if="record.userId"
              :to="`/user/${record.userId}`"
              class="submitter-link"
              :title="`查看 ${record.realname || record.username || ''} 的主页`"
            ><UserName :user-id="record.userId" :name="record.realname || record.username || '-'" plain /></RLink>
            <span v-else class="desc-empty">-</span>
          </el-descriptions-item>
          <el-descriptions-item label="提交时间">
            {{ formatDateTime(record.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item v-if="!isTextAnswer" label="用时">
            {{ formatTimeMs(record.timeMs) }}
          </el-descriptions-item>
          <el-descriptions-item v-if="!isTextAnswer" label="内存">
            {{ formatMemoryKb(record.memoryKb) }}
          </el-descriptions-item>
          <el-descriptions-item label="判题完成">
            {{ formatDateTime(record.judgedAt) }}
          </el-descriptions-item>
          <el-descriptions-item v-if="!blinded && record.dataVersion != null" label="测试数据">
            v{{ record.dataVersion }}
          </el-descriptions-item>
        </el-descriptions>

        <el-alert
          v-if="blinded"
          :title="blindHint"
          type="info"
          :closable="false"
          class="compiler-msg"
        />
        <el-alert
          v-if="!blinded && record.compilerMsg"
          :title="record.compilerMsg"
          type="error"
          :closable="false"
          class="compiler-msg"
        />
      </el-card>

      <el-card shadow="never" class="cases-card" v-if="!blinded">
        <template #header>
          <span>{{ casesTitle }}（{{ record.cases.length }}）</span>
        </template>
        <!-- 子任务分组汇总（阶段66）：题目得分 = Σ 各已计分子任务得分 -->
        <el-table
          v-if="hasSubtasks"
          :data="record.subtaskResults"
          stripe
          size="small"
          class="subtask-table"
        >
          <el-table-column label="子任务" width="120">
            <template #default="{ row }">{{ row.id }}</template>
          </el-table-column>
          <el-table-column label="得分" width="130" align="right">
            <template #default="{ row }">{{ row.score }} / {{ row.maxScore }}</template>
          </el-table-column>
          <el-table-column label="计分状态" width="140">
            <template #default="{ row }">
              <el-tag v-if="row.eligible" size="small" type="success" effect="plain">已计分</el-tag>
              <el-tag v-else size="small" type="info" effect="plain">依赖未满足</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="说明" min-width="160">
            <template #default="{ row }">
              <span class="case-msg">
                {{ row.eligible ? '组内按计分方式聚合各点得分' : '前置子任务未全部满分，本组得 0' }}
              </span>
            </template>
          </el-table-column>
        </el-table>
        <el-table :data="record.cases" stripe size="small">
          <el-table-column prop="caseIdx" label="#" width="80" />
          <el-table-column v-if="hasSubtasks" label="子任务" width="90">
            <template #default="{ row }">{{ row.subtaskId || '-' }}</template>
          </el-table-column>
          <el-table-column label="状态" width="120">
            <template #default="{ row }">
              <StatusTag :status="row.status" />
            </template>
          </el-table-column>
          <el-table-column label="得分" width="110" align="right">
            <template #default="{ row }">
              <span v-if="row.maxScore">{{ row.score }}/{{ row.maxScore }}</span>
              <span v-else>{{ row.score }}</span>
            </template>
          </el-table-column>
          <el-table-column v-if="!isTextAnswer" label="用时" width="110" align="right">
            <template #default="{ row }">{{ formatTimeMs(row.timeMs) }}</template>
          </el-table-column>
          <el-table-column v-if="!isTextAnswer" label="内存" width="110" align="right">
            <template #default="{ row }">{{ formatMemoryKb(row.memoryKb) }}</template>
          </el-table-column>
          <el-table-column prop="message" label="信息" min-width="200">
            <template #default="{ row }">
              <span class="case-msg">{{ row.message || '-' }}</span>
            </template>
          </el-table-column>
        </el-table>
      </el-card>

      <!-- 代码（放在测试点明细之后） -->
      <el-card shadow="never" class="code-card">
        <template #header>
          <div class="code-head">
            <span>代码（{{ codeLangLabel }}）</span>
            <el-button
              v-if="codeLines.length"
              size="small"
              :type="copied ? 'success' : 'default'"
              :icon="copied ? Check : DocumentCopy"
              @click="copyCode"
            >
              {{ copied ? '已复制' : '复制代码' }}
            </el-button>
          </div>
        </template>
        <!-- 只读代码编辑器（语法高亮 + 行号 + 横向滚动，高度随内容增长） -->
        <el-alert
          v-if="record.codeRestored && codeLines.length"
          type="warning"
          show-icon
          :closable="false"
          class="code-restored-tip"
          title="此代码为系统恢复版本，可能与当时提交的代码不完全一致"
          description="该提交的原始源码文件曾丢失，现展示的内容取自你在本题的代码草稿（编辑器中的最新版本）。判题结果、得分、耗时、内存均为当时的真实记录，不受影响。"
        />
        <CodeEditor
          v-if="codeLines.length"
          :model-value="record.code ?? ''"
          :language="editorLanguage"
          readonly
          height="auto"
          max-height="60vh"
          aria-label="提交的代码"
          :font-size="idePref.fontSize"
          :font-family="idePref.fontFamilyCss"
          :theme-override="idePref.theme"
        />
        <div v-else class="code-empty">无权限查看代码</div>
      </el-card>
    </template>

    <!-- AC 庆祝弹窗（自动消失 / 点空白关闭） -->
    <AcCelebrate
      v-if="showCelebrate && record"
      :pid="record.problemPid"
      :duration="3200"
      @close="showCelebrate = false"
    />

    <!-- 重测历史弹窗（阶段161）：历次评测存档 + 逐点明细 -->
    <el-dialog
      v-model="historyVisible"
      title="重测记录"
      :width="historyDialogWidth"
      align-center
      class="jh-dialog"
    >
      <div v-if="historyLoading" class="jh-state">正在加载…</div>
      <div v-else-if="historyError" class="jh-state jh-error">
        <span>{{ historyError }}</span>
        <el-button size="small" @click="loadHistory">重试</el-button>
      </div>
      <div v-else-if="!historyList.length" class="jh-state">暂无重测历史</div>
      <div v-else class="jh-list">
        <div v-for="h in historyList" :key="h.id" class="jh-item">
          <div class="jh-item-head" @click="toggleHistoryItem(h.id)">
            <el-icon class="jh-arrow" :class="{ open: expandedIds.includes(h.id) }">
              <ArrowRight />
            </el-icon>
            <span class="jh-round">{{ h.round === 0 ? '初次评测' : '第 ' + h.round + ' 次重测' }}</span>
            <span v-if="!h.blind" class="jh-meta">{{ h.dataVersion == null ? '未记录数据版本' : '数据 v' + h.dataVersion }}</span>
            <StatusTag :status="h.status" :blind="h.blind" />
            <span v-if="!h.blind" class="jh-score">{{ h.score }} 分</span>
            <span v-else class="jh-score jh-score-blind">得分未知</span>
            <span class="jh-meta">评测于 {{ formatDateTime(h.judgedAt) }}</span>
            <span v-if="h.operatorName" class="jh-op">· 重测人 {{ h.operatorName }}</span>
          </div>
          <div v-if="expandedIds.includes(h.id)" class="jh-cases">
            <div v-if="h.blind" class="jh-empty">比赛进行中，本次评测的逐点结果暂不可见</div>
            <el-table
              v-else-if="h.cases.length"
              :data="h.cases"
              stripe
              size="small"
              class="jh-cases-table"
            >
              <el-table-column prop="caseIdx" label="#" width="70" />
              <el-table-column label="状态" width="110">
                <template #default="{ row }">
                  <StatusTag :status="row.status" />
                </template>
              </el-table-column>
              <el-table-column label="得分" width="100" align="right">
                <template #default="{ row }">
                  <span v-if="row.maxScore">{{ row.score }}/{{ row.maxScore }}</span>
                  <span v-else>{{ row.score }}</span>
                </template>
              </el-table-column>
              <el-table-column v-if="!isTextAnswer" label="用时" width="100" align="right">
                <template #default="{ row }">{{ formatTimeMs(row.timeMs) }}</template>
              </el-table-column>
              <el-table-column v-if="!isTextAnswer" label="内存" width="100" align="right">
                <template #default="{ row }">{{ formatMemoryKb(row.memoryKb) }}</template>
              </el-table-column>
              <el-table-column label="信息" min-width="140">
                <template #default="{ row }">
                  <span class="case-msg">{{ row.message || '-' }}</span>
                </template>
              </el-table-column>
            </el-table>
            <div v-else class="jh-empty">该次评测无逐点明细</div>
          </div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
/* ===== 结果页头部（克制版：状态胶囊 / 题目名 / 得分 + 内联元信息，单行） ===== */
.result-head {
  display: flex;
  align-items: center;
  gap: 8px 12px;
  /* 标题行：元素过多时自然换行；得分在 .head-right 内（margin-left:auto）仍靠右，不漂到左边（阶段167） */
  flex-wrap: wrap;
  margin-bottom: 12px;
}

.head-back {
  padding-left: 4px;
  flex-shrink: 0;
}

.head-title {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: nowrap;
  min-width: 0;
  flex: 0 1 auto;
}

/* 状态胶囊（克制：浅底 + 同色文字 + 同色边框） */
.status-pill {
  --pill-c: var(--oj-text-muted);
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 2px 12px 2px 9px;
  border: 1px solid color-mix(in srgb, var(--pill-c) 42%, var(--oj-border));
  border-radius: 999px;
  background: color-mix(in srgb, var(--pill-c) 12%, transparent);
  color: var(--pill-c);
  font-size: 14px;
  font-weight: 600;
  line-height: 1.75;
  white-space: nowrap;
  flex-shrink: 0;
}

.pill--ac {
  --pill-c: var(--oj-success);
}
.pill--wa {
  --pill-c: var(--oj-danger);
}
.pill--warn {
  --pill-c: var(--oj-warning);
}
.pill--se {
  --pill-c: var(--oj-info);
}
.pill--pending {
  --pill-c: var(--el-color-primary);
}

.pill-icon {
  font-size: 16px;
  flex-shrink: 0;
}

.pill-icon.is-spin {
  animation: pill-spin 1s linear infinite;
}

@keyframes pill-spin {
  to {
    transform: rotate(360deg);
  }
}

.pill-en {
  font-size: 12px;
  font-weight: 500;
  opacity: 0.75;
}

/* 题目名（160 克制版：18px 加粗，可点击；空间不足时省略号收缩，不换行） */
.head-problem {
  min-width: 0;
  max-width: 100%;
  font-size: 18px;
  font-weight: 700;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.head-pid {
  color: var(--oj-text-muted);
  font-size: 12px;
  font-family: var(--oj-font-mono);
  flex-shrink: 0;
}

.head-rid {
  color: var(--oj-text-muted);
  font-size: 12px;
  flex-shrink: 0;
}

/* 右侧：得分 + 操作按钮，整体靠右（宽屏单行；窄屏自然换行后仍靠右） */
.head-right {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
  flex: 0 1 auto;
  min-width: 0;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.head-score {
  display: flex;
  align-items: baseline;
  gap: 4px;
  white-space: nowrap;
  flex-shrink: 0;
}
.cancel-tag {
  align-self: center;
  margin-left: 6px;
}

.head-score-num {
  font-size: 22px;
  font-weight: 700;
  line-height: 1;
  color: var(--oj-text);
  font-family: var(--oj-font-mono);
}

.head-score-max {
  font-size: 13px;
  color: var(--oj-text-muted);
  font-family: var(--oj-font-mono);
}

.head-score-pending {
  font-size: 15px;
  color: var(--oj-text-muted);
}

/* 标题行与信息表之间的间距（两行结构，阶段167） */
.result-desc {
  margin-bottom: 14px;
}

/* 信息表内的重测小字 */
.rejudge-at {
  margin-left: 6px;
  color: var(--oj-text-muted);
  font-size: 12px;
}

/* 信息表空值占位（难度缺失时） */
.desc-empty {
  color: var(--oj-text-muted);
}

/* 提交人链接（跳个人主页） */
.submitter-link {
  color: var(--oj-accent);
  text-decoration: none;
  cursor: pointer;
}

.submitter-link:hover {
  text-decoration: underline;
  text-underline-offset: 2px;
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  flex-wrap: wrap;
}

/* 窄屏：标题行元素自然换行；右侧（得分 + 按钮）换行后仍靠右，得分不漂到左边（阶段167） */
@media (max-width: 900px) {
  .head-title {
    flex-wrap: wrap;
  }
  .head-right {
    flex-wrap: wrap;
    justify-content: flex-end;
  }
}

/* 窄屏自适应：头部换行、不溢出、胶囊不换行错位 */
@media (max-width: 600px) {
  .result-head {
    gap: 8px;
  }
  .head-problem {
    font-size: 16px;
  }
  .head-score-num {
    font-size: 20px;
  }
}

.compiler-msg {
  white-space: pre-wrap;
  font-family: 'SFMono-Regular', Consolas, Menlo, monospace;
}

/* 子任务汇总表与逐点表间距 */
.subtask-table {
  margin-bottom: 12px;
}

.cases-card {
  margin-top: 16px;
}

.code-card {
  margin-top: 16px;
}

.code-restored-tip {
  margin-bottom: 12px;
}

.code-scroll {
  overflow-x: auto;
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  background: var(--oj-bg);
  padding: 10px 0;
}

/* ===== 代码区（只读 CodeEditor + 复制按钮） ===== */
.code-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.code-empty {
  color: var(--oj-text-muted);
  font-size: 13px;
}

/* 逐点信息单元格（保留多行） */
.case-msg {
  white-space: pre-wrap;
  word-break: break-all;
}

/* ===== 重测历史弹窗（阶段161） ===== */
.jh-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding: 24px 8px;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.jh-error {
  color: var(--oj-danger);
}

.jh-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-height: 60vh;
  overflow-y: auto;
}

.jh-item {
  border: 1px solid var(--oj-border);
  border-radius: 8px;
  overflow: hidden;
}

.jh-item-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding: 10px 12px;
  cursor: pointer;
  background: color-mix(in srgb, var(--oj-border) 12%, transparent);
}

.jh-item-head:hover {
  background: color-mix(in srgb, var(--oj-border) 22%, transparent);
}

.jh-arrow {
  transition: transform 0.18s ease;
  color: var(--oj-text-muted);
  flex-shrink: 0;
}

.jh-arrow.open {
  transform: rotate(90deg);
}

.jh-round {
  font-weight: 600;
  font-size: 14px;
}

.jh-score {
  font-family: var(--oj-font-mono);
  font-weight: 700;
  color: var(--oj-text);
}

/* 盲测：得分未知（低调显示） */
.jh-score-blind {
  color: var(--oj-text-muted);
  font-weight: 600;
}

.jh-meta,
.jh-op {
  color: var(--oj-text-muted);
  font-size: 12px;
}

.jh-cases {
  padding: 8px 12px 12px;
  border-top: 1px dashed var(--oj-border);
}

.jh-cases-table {
  width: 100%;
}

.jh-empty {
  padding: 8px 2px;
  color: var(--oj-text-muted);
  font-size: 12px;
}

@media (max-width: 600px) {
  .jh-meta {
    width: 100%;
  }
}
</style>
