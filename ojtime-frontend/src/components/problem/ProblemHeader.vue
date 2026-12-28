<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, ChatDotRound, Edit, Monitor, ArrowDown, ArrowRight } from '@element-plus/icons-vue'
import type { ProblemVO } from '@/types/api'
import MyStatusTag from '@/components/MyStatusTag.vue'
import RLink from '@/components/RLink.vue'
import { getContest } from '@/api/contest'
import { formatMemoryKb, formatTimeMs, difficultyTagStyle } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import { useGoBack } from '@/composables/useGoBack'

const props = defineProps<{
  problem: ProblemVO | null
  /** 比赛/作业上下文（从 query 传入） */
  contestId: number | undefined
  canMessage: boolean
  canEditProblem: boolean
  /** 是否展示「IDE」开关（仅编程题） */
  showIde: boolean
  /** IDE 面板当前是否展开 */
  ideOpen: boolean
}>()

const emit = defineEmits<{
  (e: 'ask'): void
  (e: 'edit'): void
  (e: 'toggle-ide'): void
}>()

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

/** 返回按钮：优先 back，无历史时兜底 */
const contestKind = ref<'contest' | 'homework'>('contest')
const backFallback = computed(() =>
  props.contestId !== undefined
    ? `${contestKind.value === 'homework' ? '/homework' : '/contests'}/${props.contestId}`
    : '/problems',
)
const { goBack } = useGoBack(backFallback.value)

/** 题目标签默认折叠（阶段181） */
const tagsExpanded = ref(false)
const hasTags = computed(() => (props.problem?.tags?.length ?? 0) > 0)

/** 比赛标题（从比赛进入时展示，替代序号，阶段181） */
const contestTitle = ref('')
/** 比赛是否已结束（阶段191：结束后可补交时给出提示） */
const contestEnded = ref(false)
/** 该比赛是否允许结束后补交（阶段191） */
const contestAllowLate = ref(true)
/**
 * 是否处于 OI 盲测窗口（OI 赛制且比赛未结束）。
 *
 * 盲测期间隐藏题目标签：标签会直接暴露考点（如「动态规划」「线段树」）。
 * 后端也会同步不下发 tags（双保险）。
 */
const contestOiBlind = ref(false)
watch(
  () => props.contestId,
  async (cid) => {
    if (cid === undefined || cid === null) {
      contestKind.value = 'contest'
      contestTitle.value = ''
      contestEnded.value = false
      contestAllowLate.value = true
      contestOiBlind.value = false
      return
    }
    try {
      const c = await getContest(Number(cid))
      contestKind.value = c.kind === 'homework' ? 'homework' : 'contest'
      contestTitle.value = c.title
      contestEnded.value = c.status === 'ended'
      contestAllowLate.value = c.allowLateSubmit !== false
      contestOiBlind.value = c.rule === 'OI' && !contestEnded.value
    } catch {
      contestKind.value = 'contest'
      contestTitle.value = ''
      contestEnded.value = false
      contestAllowLate.value = true
      contestOiBlind.value = false
    }
  },
  { immediate: true },
)

/** 跳转到独立提交页 */
function goSubmit() {
  if (!props.problem) return
  // 146：游客点「提交/作答」→ 跳登录（带 redirect 回原页），不直接进提交页
  if (!userStore.isLoggedIn) {
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  const cid = props.contestId
  const query = cid !== undefined ? { contestId: cid } : {}
  if (typeof route.params.pid === 'string') {
    router.push({ path: `/problems/${route.params.pid}/submit`, query })
  }
}

/** 编辑本题：交由父级原地打开编辑弹窗 */
function onEditProblem() {
  if (!props.problem) return
  emit('edit')
}
</script>

<template>
  <!-- ============ 顶部：标题行（按钮自适应换行）+ meta 行 ============ -->
  <section v-if="problem" class="detail-header">
    <!-- 标题行：题号 + 标题 + 状态 + 操作按钮（能一行放下就同行，放不下按钮换行） -->
    <div class="detail-title-line">
      <span v-if="problem.pid" class="detail-pid oj-num">{{ problem.pid }}</span>
      <h2 class="detail-title">{{ problem.title }}</h2>
      <el-tooltip
        v-if="userStore.isLoggedIn"
        content="查看我在这道题的所有提交"
        placement="top"
      >
        <RLink
          :to="{ path: '/records', query: { pid: String(problem.id), uid: userStore.userInfo?.id != null ? String(userStore.userInfo.id) : undefined, ppid: problem.pid || undefined, ptitle: problem.title || undefined } }"
          class="my-status-btn"
          stop
        >
          <MyStatusTag :status="problem.myStatus ?? null" :problem-id="problem.id" :ppid="problem.pid" :ptitle="problem.title" />
        </RLink>
      </el-tooltip>

      <!-- 操作按钮组：紧跟在标题后，空间不够时整体换到下一行（右对齐） -->
      <div class="detail-actions">
      <el-button v-if="canMessage" text :icon="ChatDotRound" @click="emit('ask')">
        向老师提问
      </el-button>
      <el-button v-if="canEditProblem" text :icon="Edit" @click="onEditProblem">
        编辑题目
      </el-button>
      <el-button
        v-if="showIde"
        :type="ideOpen ? 'primary' : 'default'"
        :icon="Monitor"
        @click="emit('toggle-ide')"
      >
        IDE
      </el-button>
      <el-button type="primary" :disabled="problem.hasData === false && !['objective', 'answer'].includes(problem.type)" @click="goSubmit">
        {{ problem.type === 'objective' || problem.type === 'answer' ? '作答' : '提交代码' }}
      </el-button>
      <el-button
        class="header-back-btn"
        text
        :icon="ArrowLeft"
        @click="goBack"
      >
        返回
      </el-button>
      </div>
    </div>

    <!-- 信息行（难度/标签/时间/内存） -->
    <div class="detail-meta">
      <div class="meta-left">
        <el-tag
          size="small"
          effect="dark"
          class="difficulty-tag"
          :style="difficultyTagStyle(problem.difficulty)"
        >
          难度 {{ problem.difficulty }}
        </el-tag>
        <el-tag v-if="problem.type === 'spj'" size="small" type="danger" effect="plain">
          Special Judge
        </el-tag>
        <el-tag v-if="problem.type === 'interactive'" size="small" type="warning" effect="plain">
          交互题
        </el-tag>
        <el-tag v-if="problem.type === 'objective'" size="small" type="success" effect="plain">
          客观题
        </el-tag>
        <el-tag v-if="problem.type === 'answer'" size="small" type="primary" effect="plain">
          提交答案
        </el-tag>
        <!-- 标签默认折叠（阶段181）；OI 盲测期间整块隐藏（标签会暴露考点） -->
        <template v-if="hasTags && !contestOiBlind">
          <el-tag
            v-for="t in (tagsExpanded ? problem.tags : problem.tags.slice(0, 0))"
            :key="t"
            size="small"
            type="info"
            effect="plain"
          >
            {{ t }}
          </el-tag>
          <el-button link size="small" class="tags-toggle" @click="tagsExpanded = !tagsExpanded">
            <el-icon><component :is="tagsExpanded ? ArrowDown : ArrowRight" /></el-icon>
            {{ tagsExpanded ? '收起标签' : `标签 ${problem.tags.length}` }}
          </el-button>
        </template>
      </div>

      <div class="meta-right">
        <RLink
          v-if="contestId !== undefined"
          :to="contestKind === 'homework' ? `/homework/${contestId}` : `/contests/${contestId}`"
          class="contest-tag"
          target="_blank"
        >
          <el-tag size="small" :type="contestKind === 'homework' ? 'warning' : 'danger'" effect="dark">
            {{ contestKind === 'homework' ? '作业' : '比赛' }}：{{ contestTitle || `#${contestId}` }}
          </el-tag>
        </RLink>
        <span class="meta-text">时间限制：{{ formatTimeMs(problem.timeMs) }}</span>
        <span class="meta-text">内存限制：{{ formatMemoryKb(problem.memoryKb) }}</span>
        <el-tooltip
          v-if="contestId !== undefined && contestEnded && contestAllowLate"
          :content="contestKind === 'homework' ? '作业已截止，仍可补交' : '比赛已结束，仍可提交；补交成绩不计入比赛成绩（榜单显示为「赛内分/赛后分」）'"
          placement="bottom"
        >
          <el-tag size="small" type="info" effect="plain" class="late-submit-tag">{{ contestKind === 'homework' ? '逾期补交' : '赛后补交' }}</el-tag>
        </el-tooltip>
      </div>
    </div>
  </section>
</template>

<style scoped>
/* ===== 顶部标题 + meta ===== */
.detail-header {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  padding: 20px 24px;
}

/* 标题行：题号 + 标题 + 状态 + 按钮，放不下时按钮组整体换行 */
.detail-title-line {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

/* 操作按钮组：紧贴标题右侧，空间不足时换到下一行右对齐 */
.detail-actions {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  justify-content: flex-end;
  flex-shrink: 0;
  margin-left: auto;
}

.header-back-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 6px 10px;
  color: var(--el-text-color-primary);
  font-size: 14px;
  border-radius: 4px;
  transition: background-color 0.15s, color 0.15s;
}
.header-back-btn:hover {
  background-color: var(--el-fill-color-light);
  color: var(--el-color-primary);
}

.detail-pid {
  font-size: 14px;
  font-weight: 600;
  color: var(--oj-accent);
  letter-spacing: 0.5px;
}

.my-status-btn {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border: 1px solid var(--oj-border);
  border-radius: 999px;
  background: var(--oj-card-bg);
  cursor: pointer;
  transition: border-color 0.15s, box-shadow 0.15s;
  text-decoration: none;
}
.my-status-btn:hover {
  border-color: var(--oj-accent);
  box-shadow: 0 0 0 2px color-mix(in srgb, var(--oj-accent) 18%, transparent);
  text-decoration: none;
}

.detail-title {
  margin: 0;
  font-family: var(--oj-font-serif);
  font-size: 22px;
  font-weight: 700;
  word-break: break-word;
  overflow-wrap: anywhere;
}

.detail-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 10px;
}

.meta-left {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  min-width: 0;
}

.meta-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-left: auto;
}

.tags-toggle {
  color: var(--oj-text-secondary);
}

.contest-tag {
  cursor: pointer;
}
.contest-tag :deep(.el-tag) {
  cursor: pointer;
}
.contest-tag:hover :deep(.el-tag) {
  opacity: 0.85;
}

/* 阶段191：赛后补交提示标 */
.late-submit-tag {
  cursor: help;
}

.meta-text {
  color: var(--oj-text-secondary);
  font-size: 13px;
}

@media (max-width: 640px) {
  .detail-header {
    padding: 16px 18px;
  }

  .detail-title {
    font-size: 19px;
  }

  /* 窄屏：操作按钮左对齐 */
  .detail-actions {
    justify-content: flex-start;
  }
}
</style>
