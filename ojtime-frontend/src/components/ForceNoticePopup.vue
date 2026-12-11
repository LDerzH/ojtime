<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ackForceNotice, listPendingForceNotices, type ForceNoticeVO } from '@/api/forceNotice'
import MarkdownView from '@/components/MarkdownView.vue'
import { useUserStore } from '@/stores/user'
import { useBadgeStore } from '@/stores/badges'
import { playSound } from '@/composables/usePmNotifier'

/**
 * 全局强制弹窗消息。
 *
 * 与公告弹窗的区别：
 * - **不可关闭**：点遮罩、按 ESC、点右上角 × 都关不掉，必须点「我已知晓」；
 * - 用于赛时修正说明、教师/管理员重要群发通知；
 * - 多条排队依次弹出（先发的先弹）；
 * - 出现时响提示音（复用站内信提示音）。
 *
 * 轮询间隔 20 秒；页面不可见时降到 60 秒（保证切回来能收到）。
 */
const POLL_MS = 20000
const POLL_MS_HIDDEN = 60000

const userStore = useUserStore()
const route = useRoute()
const badges = useBadgeStore()

/**
 * 当前所在比赛的 id（仅比赛详情页 /contests/:id 有值，其余页面为 null）。
 *
 * 用途：带 contestId 的赛时公告只在**对应比赛的详情页**弹出，
 * 不在比赛列表页、首页或其它页面打扰用户。
 */
const currentContestId = computed<number | null>(() => {
  // 仅比赛**详情页**（/contests/:id）弹赛时公告；榜单页、列表页、其他页都不弹
  if (route.name !== 'contest-detail') return null
  const raw = route.params.id
  const v = Array.isArray(raw) ? raw[0] : raw
  const n = Number(v)
  return Number.isFinite(n) && n > 0 ? n : null
})

/** 待弹队列 */
const queue = ref<ForceNoticeVO[]>([])
/** 当前展示的那条 */
const current = computed<ForceNoticeVO | null>(() => queue.value[0] ?? null)
const visible = computed(() => !!current.value)
const acking = ref(false)

let timer: number | null = null

/**
 * 该通知在当前页面是否应该弹出。
 *
 * - 带 contestId 的赛时公告：仅当用户位于**同一场比赛的详情页**时弹出；
 * - 不带 contestId 的普通强制消息：全局弹出（维持原行为）。
 */
function shouldShowHere(n: ForceNoticeVO): boolean {
  if (n.contestId == null) return true
  return currentContestId.value === Number(n.contestId)
}

async function fetchPending() {
  if (!userStore.isLoggedIn) return
  try {
    const list = await listPendingForceNotices()
    // 清掉当前页不该展示的（例如已离开比赛页），只保留本页应弹的
    queue.value = queue.value.filter(shouldShowHere)
    if (!list || list.length === 0) return
    // 合并：只加入尚未在队列中、且本页应弹的
    const known = new Set(queue.value.map((n) => n.id))
    const fresh = list.filter((n) => !known.has(n.id) && shouldShowHere(n))
    if (fresh.length === 0) return
    const hadNone = queue.value.length === 0
    const warnings = fresh.filter((notice) => notice.title === 'AI 作弊警告')
    queue.value.push(...fresh.filter((notice) => notice.title !== 'AI 作弊警告'))
    queue.value.unshift(...warnings)
    const userId = userStore.userInfo?.id
    if (userId && warnings.length) {
      badges.invalidate(userId)
      badges.ensure(userId)
    }
    if (hadNone) playSound()
  } catch {
    // 静默失败
  }
}

/** 路由变化（进入/离开比赛详情页）时立刻刷新一次队列 */
watch(
  () => currentContestId.value,
  () => {
    if (!userStore.isLoggedIn) return
    void fetchPending()
  },
)

function schedule() {
  if (timer !== null) window.clearInterval(timer)
  const ms = document.hidden ? POLL_MS_HIDDEN : POLL_MS
  timer = window.setInterval(fetchPending, ms)
}

function onVisibility() {
  schedule()
  if (!document.hidden) void fetchPending()
}

async function ack() {
  const n = current.value
  if (!n || acking.value) return
  acking.value = true
  try {
    await ackForceNotice(n.id)
  } catch {
    /* 即使失败也放行，避免卡住用户；下一轮若仍返回会再弹 */
  } finally {
    acking.value = false
    queue.value = queue.value.filter((notice) => notice.id !== n.id)
    if (queue.value.length > 0) playSound()
  }
}

onMounted(() => {
  if (!userStore.isLoggedIn) return
  setTimeout(fetchPending, 1200)
  schedule()
  document.addEventListener('visibilitychange', onVisibility)
  window.addEventListener('oj:submission-created', fetchPending)
})

onBeforeUnmount(() => {
  if (timer !== null) window.clearInterval(timer)
  document.removeEventListener('visibilitychange', onVisibility)
  window.removeEventListener('oj:submission-created', fetchPending)
})

/** 阻止 ESC 关闭（el-dialog 的 close-on-press-escape 已关，这里再兜一层） */
function noop() {
  /* 空实现：吞掉关闭事件 */
}

const levelClass = computed(() =>
  current.value?.level === 'urgent' ? 'fn-urgent' : 'fn-normal',
)
</script>

<template>
  <el-dialog
    :model-value="visible"
    :show-close="false"
    :close-on-click-modal="false"
    :close-on-press-escape="false"
    :destroy-on-close="false"
    append-to-body
    width="560px"
    class="force-notice-dialog"
    :class="levelClass"
    @close="noop"
    @update:model-value="noop"
  >
    <template #header>
      <div class="fn-head">
        <span v-if="current?.level === 'urgent'" class="fn-badge">重要</span>
        <span class="fn-title">{{ current?.title }}</span>
      </div>
    </template>

    <div class="fn-body">
      <div v-if="current?.contestTitle" class="fn-contest">
        关联比赛：{{ current.contestTitle }}
      </div>
      <MarkdownView :content="current?.content || ''" />
    </div>

    <div class="fn-meta">
      <span>{{ current?.senderName }}</span>
      <span v-if="queue.length > 1" class="fn-more">
        还有 {{ queue.length - 1 }} 条待确认
      </span>
    </div>

    <template #footer>
      <el-button type="primary" size="large" :loading="acking" @click="ack">
        我已知晓
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.fn-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.fn-badge {
  flex-shrink: 0;
  padding: 2px 8px;
  font-size: 12px;
  font-weight: 700;
  color: #fff;
  background-color: #f56c6c;
  border-radius: 4px;
}

.fn-title {
  font-size: 17px;
  font-weight: 700;
  color: var(--oj-text);
  line-height: 1.4;
}

.fn-body {
  max-height: 55vh;
  overflow-y: auto;
  font-size: 14px;
  line-height: 1.75;
  color: var(--oj-text);
}

.fn-contest {
  margin-bottom: 10px;
  padding: 6px 10px;
  font-size: 13px;
  color: var(--oj-text-secondary);
  background-color: var(--oj-bg-secondary, rgba(0, 0, 0, 0.03));
  border-radius: 4px;
}

.fn-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 14px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.fn-more {
  color: #e6a23c;
  font-weight: 600;
}

/* 重要消息：红色强调边框 */
:deep(.force-notice-dialog.fn-urgent .el-dialog) {
  border-top: 4px solid #f56c6c;
}

:deep(.force-notice-dialog.fn-normal .el-dialog) {
  border-top: 4px solid var(--oj-accent);
}
</style>
