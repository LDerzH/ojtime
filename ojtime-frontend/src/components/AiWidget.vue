<script setup lang="ts">
import { defineAsyncComponent, computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Close, Delete, MagicStick, Clock } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { getAiStatus, exchangeAiCredit } from '@/api/ai'
import type { AiStatusVO } from '@/types/api'
import { useAiWidgetStore } from '@/stores/aiWidget'
import { useUserStore } from '@/stores/user'
import { useFeaturesStore } from '@/stores/features'

const AiChatCore = defineAsyncComponent(() => import('@/components/AiChatCore.vue'))

/**
 * 右下角 AI 悬浮气泡 + 聊天面板。
 *
 * - 仅在 `can('ai.use')` 且 AI 状态 enabled+configured 时显示（否则不渲染气泡）；
 * - 点击气泡开合面板；面板固定在右下角、纸张风、亮暗双主题自适应；
 * - 面板内复用 <AiChatCore>（宽面板 + 左侧会话列表，方案B，与 /ai 整页一致）；
 * - 不再使用 compact 紧凑模式：悬浮球面板即宽面板（带 show-sidebar）。
 * - 气泡上不显示剩余次数；面板内显示「剩余 N 次」（后端限流逻辑照旧）；
 * - 挂在 Layout（所有登录页通用）。
 */
const route = useRoute()
const store = useAiWidgetStore()
const userStore = useUserStore()
const featuresStore = useFeaturesStore()

/** 面板是否至少被打开过一次（用于延迟挂载核心组件，避免每次进站都请求状态） */
const everOpened = ref(false)
const chatCount = ref(0)
const aiStatus = ref<AiStatusVO | null>(null)
const coreRef = ref<InstanceType<typeof AiChatCore> | null>(null)

/** 面板内「就当前题目提问」开关（存在当前题目时显示，默认勾选） */
const contextChecked = computed({
  get: () => store.useCurrentProblem,
  set: (v: boolean) => store.setUseCurrentProblem(v),
})

/** 当前题目标签：优先展示题号 P<pid>，缺号时退回内部 id */
const contextLabel = computed(() =>
  store.currentTitle
    ? `《${store.currentTitle}》`
    : store.currentPid
      ? `P${store.currentPid}`
      : `#${store.currentProblemId}`,
)

/** 是否在独立的 /ai 页（该页自带整页答疑，避免重复，隐藏气泡） */
const onAiPage = computed(() => route.path === '/ai' || route.path.startsWith('/ai/'))

/** 气泡是否显示（面板展开时隐藏，避免入口重复） */
const showBubble = computed(
  () =>
    userStore.isLoggedIn &&
    userStore.can('ai.use') &&
    featuresStore.isEnabled('ai') &&
    store.available &&
    !store.open &&
    !onAiPage.value,
)

/**
 * 点气泡：比赛锁定期间不开面板，改为提示等待比赛结束。
 */
function onFabClick() {
  if (store.contestLocked) {
    ElMessage.warning(store.contestLockMsg || '比赛进行中，AI 提问已禁用，请等待比赛结束')
    return
  }
  store.toggle()
}

/** 面板是否显示 */
const showPanel = computed(
  () =>
    userStore.isLoggedIn &&
    userStore.can('ai.use') &&
    featuresStore.isEnabled('ai') &&
    store.available &&
    store.open,
)

/** 面板首次打开 → 挂载核心组件（延迟到首次打开，避免每次进站都请求状态） */
watch(
  () => store.open,
  (v) => {
    if (v) everOpened.value = true
  },
)

// AI 变为不可用 → 收起面板
watch(
  () => store.available,
  (v) => {
    if (!v) store.close()
  },
)

async function loadStatus() {
  try {
    const s = await getAiStatus()
    store.available = !!(s.enabled && s.configured)
  } catch {
    store.available = false
  } finally {
    store.loaded = true
  }
}

/* ---------------- 哇点兑换 AI 次数 ---------------- */
const exchangeVisible = ref(false)
const exchangeCount = ref(10)
const exchanging = ref(false)

function openExchange() {
  exchangeCount.value = 10
  exchangeVisible.value = true
}

async function doExchange() {
  exchanging.value = true
  try {
    const r = await exchangeAiCredit(exchangeCount.value)
    ElMessage.success(`已兑换 ${exchangeCount.value} 次，额度池剩余 ${r.creditRemain} 次`)
    exchangeVisible.value = false
    await loadStatus()
    // 同步刷新面板里的状态
    if (coreRef.value?.loadStatus) coreRef.value.loadStatus()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '兑换失败')
  } finally {
    exchanging.value = false
  }
}

onMounted(() => {
  loadStatus()
  // 153：拉取可用功能——「兑次数」按钮按班级商城开关显隐（幂等，失败保留已知值）
  featuresStore.load()
})
</script>

<template>
  <div class="ai-widget">
    <!-- 悬浮气泡（比赛锁定期间仍显示，点击提示「等待比赛结束」） -->
    <el-tooltip
      v-if="showBubble"
      :content="store.contestLocked ? store.contestLockMsg : 'AI 答疑'"
      placement="left"
      :show-after="300"
    >
      <button
        class="ai-fab"
        :class="{ 'is-open': store.open, 'is-locked': store.contestLocked }"
        type="button"
        :aria-label="store.contestLocked ? '比赛进行中，AI 提问已禁用' : 'AI 答疑'"
        @click="onFabClick"
      >
        <el-icon class="ai-fab-icon"><MagicStick /></el-icon>
        <span class="ai-fab-text">AI</span>
      </button>
    </el-tooltip>

    <!-- 悬浮聊天面板：首次打开后常驻挂载（v-show 开合），保留会话 -->
    <transition name="ai-panel">
      <section
        v-if="everOpened"
        v-show="showPanel"
        class="ai-panel"
        role="dialog"
        aria-label="AI 答疑面板"
      >
        <header class="ai-panel-head">
          <span class="ai-panel-title">
            <el-icon><MagicStick /></el-icon>
            AI 答疑
          </span>
          <span class="ai-panel-tools">
            <span v-if="aiStatus" class="ai-panel-remain">
              剩余 {{ aiStatus.remainToday }} 次<span
                v-if="aiStatus.creditRemain"
                class="ai-panel-credit"
              >（含兑换 {{ aiStatus.creditRemain }}）</span>
            </span>
            <button
              v-if="featuresStore.isEnabled('shop') && featuresStore.isEnabled('ai')"
              class="ai-panel-exchange"
              type="button"
              title="用哇点兑换更多次数"
              @click="openExchange"
            >
              兑次数
            </button>
            <button class="ai-panel-btn" type="button" title="历史记录" @click="coreRef?.openHistory()">
              <el-icon><Clock /></el-icon>
            </button>
            <button
              v-if="chatCount > 0"
              class="ai-panel-btn"
              type="button"
              title="清空"
              @click="coreRef?.clearChat()"
            >
              <el-icon><Delete /></el-icon>
            </button>
            <button class="ai-panel-btn" type="button" title="关闭" @click="store.close()">
              <el-icon><Close /></el-icon>
            </button>
          </span>
        </header>

        <!-- 「就当前题目提问」开关：仅在自动识别到当前题目（题目页）时显示 -->
        <label v-if="store.currentProblemId != null" class="ai-ctx-toggle">
          <el-checkbox v-model="contextChecked" size="small">
            就当前题目 {{ contextLabel }} 提问
          </el-checkbox>
          <span class="ai-ctx-toggle-tip">
            {{ store.useCurrentProblem ? '题面会作为上下文' : '普通提问，不带题面' }}
          </span>
        </label>

        <AiChatCore
          ref="coreRef"
          :problem-id="store.problemId"
          :pid="store.pid"
          :title="store.title"
          show-sidebar
          @chat-count="(n) => (chatCount = n)"
          @status="(s) => (aiStatus = s)"
        />
      </section>
    </transition>

    <!-- 用哇点兑换 AI 次数 -->
    <el-dialog
      v-model="exchangeVisible"
      title="用哇点兑换 AI 次数"
      width="400px"
      append-to-body
    >
      <div class="ai-ex-body">
        <p class="ai-ex-tip">
          1 哇点 = 1 次，兑换后的次数<b>长期有效</b>，与每日免费额度叠加使用。
        </p>
        <div class="ai-ex-row">
          <span class="ai-ex-label">兑换次数</span>
          <el-input-number v-model="exchangeCount" :min="1" :max="1000" />
        </div>
        <div class="ai-ex-row">
          <span class="ai-ex-label">消耗哇点</span>
          <span class="ai-ex-cost oj-num">{{ exchangeCount }} 哇点</span>
        </div>
      </div>
      <template #footer>
        <el-button @click="exchangeVisible = false">取消</el-button>
        <el-button type="primary" :loading="exchanging" @click="doExchange">确认兑换</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
/* ===== 悬浮气泡 ===== */
/* 比赛锁定：气泡置灰，点击仅提示，不打开面板 */
.ai-fab.is-locked {
  opacity: 0.55;
  cursor: not-allowed;
  filter: grayscale(1);
}

.ai-fab {
  position: fixed;
  right: 28px;
  bottom: 28px;
  z-index: 1900;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 52px;
  padding: 0 18px;
  border: 1px solid var(--oj-border);
  border-radius: 999px;
  background-color: var(--oj-card-bg);
  color: var(--oj-accent);
  font-family: var(--oj-font-serif);
  font-size: 15px;
  font-weight: 700;
  cursor: pointer;
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.18);
  transition: transform 0.15s, box-shadow 0.15s, background-color 0.15s;
}

.ai-fab:hover {
  transform: translateY(-2px);
  box-shadow: 0 10px 26px rgba(0, 0, 0, 0.22);
  background-color: var(--el-color-primary-light-9);
}

.ai-fab.is-open {
  background-color: var(--el-color-primary-light-8);
}

.ai-fab-icon {
  font-size: 20px;
}

.ai-fab-text {
  letter-spacing: 0.5px;
}

/* ===== 悬浮面板（方案B：宽面板 + 左侧会话列表，与 /ai 整页一致） ===== */
.ai-panel {
  position: fixed;
  right: 28px;
  bottom: 28px;
  z-index: 1899;
  width: 720px;
  height: 80vh;
  box-sizing: border-box;
  max-width: calc(100vw - 56px);
  max-height: calc(100vh - 56px);
  display: flex;
  flex-direction: column;
  background-color: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 10px;
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.22);
  overflow: hidden;
}

.ai-panel-head {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 12px;
  border-bottom: 1px solid var(--oj-border);
  background-color: var(--el-fill-color-light);
}

.ai-panel-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-family: var(--oj-font-serif);
  font-size: 15px;
  font-weight: 700;
  color: var(--oj-text);
}

.ai-panel-tools {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.ai-panel-remain {
  font-size: 12px;
  color: var(--oj-text-muted);
  white-space: nowrap;
}

.ai-panel-credit {
  margin-left: 2px;
  color: var(--oj-accent);
}

.ai-panel-exchange {
  flex-shrink: 0;
  padding: 3px 8px;
  font-size: 12px;
  color: var(--oj-accent);
  background: transparent;
  border: 1px solid var(--oj-accent);
  border-radius: 3px;
  cursor: pointer;
  white-space: nowrap;
}

.ai-panel-exchange:hover {
  background: rgba(192, 57, 43, 0.08);
}

/* 兑换弹窗 */
.ai-ex-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.ai-ex-tip {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--oj-text-muted);
}
.ai-ex-row {
  display: flex;
  align-items: center;
  gap: 12px;
}
.ai-ex-label {
  flex-shrink: 0;
  width: 72px;
  font-size: 14px;
  color: var(--oj-text-muted);
}
.ai-ex-cost {
  font-size: 15px;
  font-weight: 700;
  color: var(--oj-accent);
}

.ai-panel-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  padding: 0;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: var(--oj-text-secondary);
  font-size: 15px;
  cursor: pointer;
  transition: color 0.15s, background-color 0.15s;
}

.ai-panel-btn:hover {
  color: var(--oj-accent);
  background-color: var(--el-color-primary-light-9);
}

/* 面板内核心区自适应高度 */
.ai-ctx-toggle {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  border-bottom: 1px solid var(--oj-border);
  background-color: var(--el-color-primary-light-9);
  cursor: pointer;
}

.ai-ctx-toggle :deep(.el-checkbox__label) {
  font-size: 13px;
  color: var(--oj-text);
}

.ai-ctx-toggle-tip {
  margin-left: auto;
  font-size: 11.5px;
  color: var(--oj-text-muted);
  white-space: nowrap;
}

/* 收窄悬浮球面板的左侧会话栏（仅悬浮球；/ai 整页不受影响），让右侧对话区更宽。
   默认 AiChatCore 的会话栏为 240px，这里覆盖为 184px；抽屉态（窄屏）一并生效且不溢出。 */
.ai-panel :deep(.ai-conv-sidebar) {
  width: 184px;
}

.ai-panel :deep(.ai-core) {
  flex: 1;
  min-height: 0;
}

.ai-panel :deep(.ai-body) {
  min-height: 0;
  max-height: none;
}

/* 开合动画 */
.ai-panel-enter-active,
.ai-panel-leave-active {
  transition: opacity 0.18s ease, transform 0.18s ease;
}

.ai-panel-enter-from,
.ai-panel-leave-to {
  opacity: 0;
  transform: translateY(10px) scale(0.98);
}

@media (max-width: 768px) {
  .ai-fab {
    right: 16px;
    bottom: 16px;
  }
  /* 窄屏：面板近全屏，左栏自动折叠为抽屉（由 AiChatCore 的媒体查询处理） */
  .ai-panel {
    left: 8px;
    right: 8px;
    top: 8px;
    bottom: 8px;
    width: auto;
    height: auto;
    max-width: none;
    max-height: none;
  }
}
</style>
