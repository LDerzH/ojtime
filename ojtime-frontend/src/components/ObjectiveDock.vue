<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { Check, Loading } from '@element-plus/icons-vue'
import StatusTag from '@/components/StatusTag.vue'
import type { RecordDetailVO } from '@/types/api'
import type { ObjectiveControl } from '@/utils/objective'
import { groupControlsByHeading } from '@/utils/objective'
import { isPendingStatus } from '@/utils/judge'

/**
 * 客观题底部答题卡（粉笔风格）。
 *
 * - 收起态：右下角小胶囊「答题卡 3/43」+ 独立「提交」按钮
 * - 展开态：底部弹出答题卡面板，题号按题面标题分组
 *   · 已作答：实心品牌色     · 未作答：描边
 *   · 当前题：高亮边框
 */

const props = defineProps<{
  /** 题面 markdown（用于按标题取分组） */
  content: string
  /** 全部控件（按题号顺序） */
  controls: ObjectiveControl[]
  isAnswered: (key: string) => boolean
  answeredCount: number
  submitting: boolean
  /** 是否存在本地草稿 */
  hasDraft?: boolean
  result: RecordDetailVO | null
}>()

const emit = defineEmits<{
  (e: 'jump', key: string): void
  (e: 'submit'): void
  (e: 'reset'): void
}>()

const total = computed(() => props.controls.length)
const progress = computed(() =>
  total.value ? Math.round((props.answeredCount / total.value) * 100) : 0,
)

/** 面板展开状态 */
const open = ref(false)
/** 结果面板展开 */
const resultOpen = ref(false)

const resultPending = computed(() => !!props.result && isPendingStatus(props.result.status))
const isAccepted = computed(() => props.result?.status === 'AC')
const resultCases = computed(() => props.result?.cases ?? [])

/** 满分（各题分值之和） */
const fullScore = computed(() =>
  resultCases.value.reduce((sum, c) => sum + (c.score || 0), 0),
)

/** 答对题数 */
const acCount = computed(() => resultCases.value.filter((c) => c.status === 'AC').length)

/** 按题面标题分组（供答题卡分区） */
const groups = computed(() => groupControlsByHeading(props.content))

/** 每组已作答数 */
function groupAnswered(cs: ObjectiveControl[]): number {
  return cs.filter((c) => props.isAnswered(c.key)).length
}

/** 点击题号：跳转并收起面板 */
function pick(key: string) {
  emit('jump', key)
  open.value = false
}

function toggle() {
  open.value = !open.value
  if (open.value) resultOpen.value = false
}

/** 提交完成（拿到 result）→ 自动展开结果面板，收起答题卡，给足反馈 */
watch(
  () => props.result?.id,
  (id) => {
    if (id) {
      resultOpen.value = true
      open.value = false
    }
  },
)

function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape') open.value = false
}

onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <div class="card-dock" :class="{ 'is-open': open }">
    <!-- ===== 展开后的答题卡面板 ===== -->
    <transition name="card-slide">
      <div v-if="open" class="card-panel">
        <div class="card-head">
          <span class="card-title">答题卡</span>
          <span class="card-progress">
            已答 <b>{{ answeredCount }}</b> / {{ total }}
          </span>
          <div class="card-bar">
            <div class="card-bar-fill" :style="{ width: progress + '%' }" />
          </div>
          <button class="card-close" @click="open = false">收起 ▾</button>
        </div>

        <div class="card-body">
          <section
            v-for="g in groups"
            :key="g.title"
            class="card-group"
            :class="{ 'is-sub': g.isSub }"
          >
            <div class="card-group-head">
              <span class="card-group-title">{{ g.title }}</span>
              <span class="card-group-meta">
                {{ g.controls.length }} 题 · 已答 {{ groupAnswered(g.controls) }}
              </span>
            </div>
            <div class="card-grid">
              <button
                v-for="c in g.controls"
                :key="c.key"
                class="card-cell"
                :class="{ 'is-done': isAnswered(c.key) }"
                :title="`第 ${c.key} 题（${isAnswered(c.key) ? '已作答' : '未作答'}）`"
                @click="pick(c.key)"
              >
                {{ c.key }}
              </button>
            </div>
          </section>
        </div>

        <div class="card-foot">
          <button class="card-legend">
            <span class="legend-box is-done" /> 已答
            <span class="legend-box" /> 未答
          </button>
          <el-button size="small" text @click="emit('reset')">清空作答</el-button>
          <el-button
            v-if="result"
            size="small"
            @click="resultOpen = !resultOpen"
          >
            {{ resultOpen ? '收起结果' : '查看结果' }}
          </el-button>
          <el-button type="primary" :loading="submitting" @click="emit('submit')">
            提交答案
          </el-button>
        </div>
      </div>
    </transition>

    <!-- ===== 结果面板 ===== -->
    <transition name="card-slide">
      <div v-if="resultOpen && result" class="card-result" :class="{ 'is-ac': isAccepted }">
        <div class="card-result-head">
          <span class="card-result-badge" :class="{ 'is-ac': isAccepted }">
            <el-icon v-if="!resultPending && isAccepted"><Check /></el-icon>
            <el-icon v-else-if="resultPending" class="is-loading"><Loading /></el-icon>
            <span v-else class="badge-x">✕</span>
          </span>
          <div class="card-result-main">
            <div class="card-result-line1">
              <StatusTag :status="result.status" />
              <span class="card-result-score">
                <b :class="{ 'is-ac': isAccepted }">{{ result.score }}</b>
                <template v-if="fullScore > 0">
                  <span class="score-total">/ {{ fullScore }}</span>
                </template>
                分
              </span>
            </div>
            <div class="card-result-sub">
              <template v-if="resultPending">判题中，请稍候…</template>
              <template v-else>
                共 {{ resultCases.length }} 题，答对 {{ acCount }} 题
              </template>
            </div>
          </div>
          <router-link class="card-result-more" :to="`/records/${result.id}`">
            详情 →
          </router-link>
          <button class="card-close" @click="resultOpen = false">✕</button>
        </div>
        <div v-if="!resultPending && resultCases.length" class="card-cases">
          <button
            v-for="c in resultCases"
            :key="c.caseIdx"
            class="card-case"
            :class="{ 'is-ac': c.status === 'AC' }"
            :title="`第 ${c.caseIdx} 题：${c.status}（${c.score} 分）— 点击回看`"
            @click="pick(String(c.caseIdx))"
          >
            <el-icon v-if="c.status === 'AC'"><Check /></el-icon>
            <span v-else class="card-case-no">✕</span>
            {{ c.caseIdx }}
          </button>
        </div>
      </div>
    </transition>

    <!-- ===== 收起态：小胶囊 + 提交 ===== -->
    <div class="card-bar-wrap">
      <button class="card-pill" :class="{ 'has-draft': hasDraft }" @click="toggle">
        <span class="pill-label">答题卡</span>
        <span class="pill-count">{{ answeredCount }}/{{ total }}</span>
        <span class="pill-caret">{{ open ? '▾' : '▴' }}</span>
      </button>
      <el-button type="primary" size="small" :loading="submitting" @click="emit('submit')">
        提交
      </el-button>
    </div>
  </div>
</template>

<style scoped>
.card-dock {
  position: fixed;
  right: 24px;
  /* 上移让开右下角的 AI 悬浮气泡（其 right:28 / bottom:28，高 52px） */
  bottom: 96px;
  z-index: 1500;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 8px;
  pointer-events: none;
}

.card-dock > * {
  pointer-events: auto;
}

/* ===== 收起态胶囊 ===== */
.card-bar-wrap {
  display: flex;
  align-items: center;
  gap: 8px;
}

.card-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 40px;
  padding: 0 16px;
  border: 1px solid var(--oj-border);
  border-radius: 999px;
  background: var(--oj-card-bg);
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.12);
  cursor: pointer;
  font-size: 14px;
  color: var(--oj-text);
  transition: all 0.15s ease;
}

.card-pill:hover {
  border-color: var(--oj-primary, #b5453a);
  color: var(--oj-primary, #b5453a);
}

.card-pill.has-draft {
  border-color: var(--oj-primary, #b5453a);
}

.pill-label {
  font-weight: 600;
}

.pill-count {
  font-family: var(--oj-font-mono, monospace);
  color: var(--oj-primary, #b5453a);
  font-weight: 600;
}

.pill-caret {
  font-size: 10px;
  color: var(--oj-text-muted, #909399);
}

/* ===== 答题卡面板 ===== */
.card-panel {
  width: min(640px, calc(100vw - 40px));
  box-sizing: border-box;
  max-height: 52vh;
  display: flex;
  flex-direction: column;
  border: 1px solid var(--oj-border);
  border-radius: 10px;
  background: var(--oj-card-bg);
  box-shadow: 0 10px 36px rgba(0, 0, 0, 0.18);
  overflow: hidden;
}

.card-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 9px 16px;
  border-bottom: 1px solid var(--oj-border);
}

.card-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--oj-text);
}

.card-progress {
  font-size: 14px;
  color: var(--oj-text-secondary);
}

.card-progress b {
  color: var(--oj-primary, #b5453a);
}

.card-bar {
  flex: 1;
  height: 6px;
  border-radius: 999px;
  background: var(--oj-border, #ebeef5);
  overflow: hidden;
}

.card-bar-fill {
  height: 100%;
  border-radius: 999px;
  background: var(--oj-primary, #b5453a);
  transition: width 0.25s ease;
}

.card-close {
  border: none;
  background: transparent;
  color: var(--oj-text-muted, #909399);
  font-size: 14px;
  cursor: pointer;
  white-space: nowrap;
}

.card-close:hover {
  color: var(--oj-primary, #b5453a);
}

/* 面板主体（滚动区） */
.card-body {
  flex: 1;
  overflow-y: auto;
  /* 底部留足内边距，避免最后一行题格贴住操作栏被裁切 */
  padding: 10px 16px 18px;
}

.card-group + .card-group {
  margin-top: 14px;
}

.card-group-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 8px;
}

/* 子分组（阅读程序1/2/3）：缩进 + 小字号，与顶级大题拉开层级 */
.card-group.is-sub .card-group-head {
  padding-left: 12px;
}

.card-group.is-sub .card-group-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--oj-text-muted, #909399);
}

.card-group.is-sub .card-group-title::before {
  content: '· ';
}

.card-group.is-sub .card-grid {
  padding-left: 10px;
}

.card-group-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--oj-text-secondary);
}

.card-group-meta {
  font-size: 13px;
  color: var(--oj-text-muted, #909399);
}

.card-grid {
  display: grid;
  /* 自适应列数：题量不足整行时不会出现突兀的 8+7 断行 */
  grid-template-columns: repeat(auto-fill, minmax(46px, 1fr));
  gap: 8px;
}

.card-cell {
  height: 36px;
  border: 1px solid var(--oj-border-strong, #dcdfe6);
  border-radius: 8px;
  background: var(--oj-bg, #fff);
  color: var(--oj-text-secondary);
  font-size: 14px;
  font-family: var(--oj-font-mono, monospace);
  cursor: pointer;
  transition: all 0.15s ease;
}

.card-cell:hover {
  border-color: var(--oj-primary, #b5453a);
  color: var(--oj-primary, #b5453a);
}

.card-cell.is-done {
  background: var(--oj-primary, #b5453a);
  border-color: var(--oj-primary, #b5453a);
  color: #fff;
}

/* 面板底部操作 */
.card-foot {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 16px;
  border-top: 1px solid var(--oj-border);
}

.card-legend {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: none;
  background: transparent;
  font-size: 12px;
  color: var(--oj-text-muted, #909399);
  padding: 0;
}

.legend-box {
  display: inline-block;
  width: 12px;
  height: 12px;
  border-radius: 3px;
  border: 1px solid var(--oj-border-strong, #dcdfe6);
}

.legend-box.is-done {
  background: var(--oj-primary, #b5453a);
  border-color: var(--oj-primary, #b5453a);
}

.card-foot :deep(.el-button) {
  margin-left: 0;
}

.card-foot > :nth-child(2) {
  margin-left: auto;
}

/* ===== 结果面板 ===== */
.card-result {
  /* 宽度：右侧贴安全边（24px），左侧到正文区右边界附近（允许轻微覆盖右栏） */
  width: min(560px, calc(100vw - 40px));
  box-sizing: border-box;
  padding: 18px 20px;
  border: 1px solid var(--oj-border);
  border-left: 5px solid var(--oj-danger, #f56c6c);
  border-radius: 10px;
  background: var(--oj-card-bg);
  box-shadow: 0 10px 36px rgba(0, 0, 0, 0.18);
}

.card-result.is-ac {
  border-left-color: var(--oj-success, #67c23a);
}

.card-result-head {
  display: flex;
  align-items: center;
  gap: 14px;
}

/* 左侧大图标徽标 */
.card-result-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 52px;
  height: 52px;
  flex: 0 0 auto;
  border-radius: 50%;
  font-size: 26px;
  background: rgba(245, 108, 108, 0.12);
  color: var(--oj-danger, #f56c6c);
}

.card-result-badge.is-ac {
  background: rgba(103, 194, 58, 0.14);
  color: var(--oj-success, #67c23a);
}

.card-result-main {
  flex: 1;
  min-width: 0;
}

.card-result-line1 {
  display: flex;
  align-items: center;
  gap: 10px;
}

.card-result-score {
  font-size: 15px;
  color: var(--oj-text-muted, #909399);
}

.score-total {
  font-size: 15px;
  color: var(--oj-text-muted, #909399);
  margin-left: 1px;
}

.card-result-score b {
  font-size: 28px;
  color: var(--oj-text-secondary);
  margin-right: 3px;
}

.card-result-score b.is-ac {
  color: var(--oj-success, #67c23a);
}

.card-result-sub {
  margin-top: 4px;
  font-size: 14px;
  color: var(--oj-text-secondary);
}

.badge-x {
  font-size: 20px;
}

.card-result-more {
  font-size: 13px;
  color: var(--oj-primary, #b5453a);
  text-decoration: none;
  white-space: nowrap;
}

.card-result-pending {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.card-cases {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(56px, 1fr));
  gap: 8px;
  margin-top: 14px;
  max-height: 220px;
  overflow-y: auto;
}

.card-case {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  height: 40px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: rgba(245, 108, 108, 0.12);
  color: var(--oj-danger, #f56c6c);
  font-size: 17px;
  font-weight: 600;
  font-family: var(--oj-font-mono, monospace);
  cursor: pointer;
  transition: all 0.15s ease;
}

.card-case:hover {
  border-color: currentColor;
  transform: translateY(-1px);
  box-shadow: 0 3px 10px rgba(0, 0, 0, 0.1);
}

.card-case.is-ac {
  background: rgba(103, 194, 58, 0.12);
  color: var(--oj-success, #67c23a);
}

.card-case-no {
  font-size: 15px;
}

/* 动画 */
.card-slide-enter-active,
.card-slide-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
}

.card-slide-enter-from,
.card-slide-leave-to {
  opacity: 0;
  transform: translateY(12px);
}

/* 窄屏 */
@media (max-width: 768px) {
  .card-dock {
    right: 12px;
    bottom: 88px;
  }

  .card-panel,
  .card-result {
    width: calc(100vw - 24px);
    max-height: 64vh;
  }

  .card-grid {
    grid-template-columns: repeat(auto-fill, minmax(40px, 1fr));
    gap: 6px;
  }

  .card-cell {
    height: 36px;
  }
}
</style>
