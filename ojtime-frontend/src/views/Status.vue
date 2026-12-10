<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { getStatus } from '@/api/status'
import type { SiteStatusVO } from '@/types/api'

/**
 * 站点状态页（/status）—— 实时展示评测机 / 队列 / 编译器 / 今日统计。
 *
 * - 挂载后立即拉一次，之后每 5 秒轮询刷新；卸载时清理定时器。
 * - 纸张风 + --oj-* token，亮暗双主题，小圆角。
 * - 入口在页脚「站内链接」行，导航不放。
 */
const POLL_MS = 5000

const data = ref<SiteStatusVO | null>(null)
const loading = ref(false)
const updatedAt = ref('')
let timer: number | undefined

async function load() {
  if (!data.value) loading.value = true
  try {
    data.value = await getStatus()
    updatedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
  } catch {
    // 错误提示由 request 拦截器统一弹出；轮询失败保留上次数据
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  load()
  timer = window.setInterval(load, POLL_MS)
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})

const joStatus = computed(() => data.value?.jo?.status ?? 'offline')

const joMeta = computed(() => {
  switch (joStatus.value) {
    case 'online':
      return { label: '空闲可用', type: 'success' as const }
    case 'busy':
      return { label: '判题中', type: 'warning' as const }
    default:
      return { label: '离线', type: 'danger' as const }
  }
})

const queue = computed(() => data.value?.queue ?? { waiting: 0, judging: 0 })
const concurrency = computed(() => data.value?.concurrency ?? 1)
const today = computed(() => data.value?.today ?? { submit: 0, ac: 0 })
</script>

<template>
  <div class="status-page" v-loading="loading && !data">
    <div class="page-head">
      <div class="oj-eyebrow">system.status</div>
      <h1 class="page-title">站点状态</h1>
      <p class="page-sub">
        评测机与队列实时状态，每 5 秒自动刷新<span v-if="updatedAt"> · 最近更新 {{ updatedAt }}</span>
      </p>
    </div>

    <div class="grid">
      <!-- 评测机 -->
      <section class="card">
        <div class="card-label">评测机</div>
        <div class="card-main">
          <span class="dot" :class="`is-${joStatus}`"></span>
          <span class="card-value">{{ joMeta.label }}</span>
        </div>
        <div class="card-note">judge-dispatcher · 并发 <span class="oj-num">{{ concurrency }}</span></div>
      </section>

      <!-- 队列 -->
      <section class="card">
        <div class="card-label">评测队列</div>
        <div class="card-main queue">
          <div class="queue-item">
            <span class="oj-num queue-num">{{ queue.waiting }}</span>
            <span class="queue-cap">等待中</span>
          </div>
          <div class="queue-sep">/</div>
          <div class="queue-item">
            <span class="oj-num queue-num">{{ queue.judging }}</span>
            <span class="queue-cap">判题中</span>
          </div>
        </div>
        <div class="card-note">WAITING / JUDGING</div>
      </section>

      <!-- 今日统计 -->
      <section class="card">
        <div class="card-label">今日统计</div>
        <div class="card-main queue">
          <div class="queue-item">
            <span class="oj-num queue-num">{{ today.submit }}</span>
            <span class="queue-cap">提交</span>
          </div>
          <div class="queue-sep">/</div>
          <div class="queue-item">
            <span class="oj-num queue-num">{{ today.ac }}</span>
            <span class="queue-cap">AC</span>
          </div>
        </div>
        <div class="card-note">按 Asia/Shanghai 自然日</div>
      </section>
    </div>

    <!-- 编译器 -->
    <section class="card card-wide">
      <div class="card-label">编译器</div>
      <ul v-if="data?.compilers?.length" class="compilers">
        <li v-for="c in data.compilers" :key="c.name" class="compiler">
          <span class="compiler-name">{{ c.name }}</span>
          <span class="compiler-ver">{{ c.version || '版本未知' }}</span>
        </li>
      </ul>
      <el-empty v-else description="暂无编译器信息" :image-size="60" />
    </section>
  </div>
</template>

<style scoped>
.status-page {
  min-height: 100%;
}

.page-head {
  margin-bottom: 24px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 14px;
  color: var(--oj-text-muted);
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(240px, 1fr));
  gap: 16px;
  margin-bottom: 16px;
}

.card {
  padding: 20px 22px;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
}

.card-wide {
  margin-top: 0;
}

.card-label {
  font-size: 13px;
  color: var(--oj-text-muted);
  letter-spacing: 0.5px;
}

.card-main {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 12px;
}

.card-value {
  font-family: var(--oj-font-serif);
  font-size: 22px;
  font-weight: 700;
  color: var(--oj-text);
}

.card-note {
  margin-top: 10px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

/* 状态圆点 */
.dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background-color: var(--oj-text-muted);
  flex-shrink: 0;
}

.dot.is-online {
  background-color: var(--oj-success);
  box-shadow: 0 0 0 4px color-mix(in srgb, var(--oj-success) 22%, transparent);
}

.dot.is-busy {
  background-color: var(--oj-warning);
  box-shadow: 0 0 0 4px color-mix(in srgb, var(--oj-warning) 22%, transparent);
}

.dot.is-offline {
  background-color: var(--oj-danger);
  box-shadow: 0 0 0 4px color-mix(in srgb, var(--oj-danger) 22%, transparent);
}

/* 队列 / 今日 */
.queue {
  gap: 14px;
  align-items: baseline;
}

.queue-item {
  display: flex;
  align-items: baseline;
  gap: 6px;
}

.queue-num {
  font-family: var(--oj-font-serif);
  font-size: 26px;
  font-weight: 700;
  color: var(--oj-text);
}

.queue-cap {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.queue-sep {
  color: var(--oj-border-strong);
}

/* 编译器列表 */
.compilers {
  list-style: none;
  margin: 12px 0 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 10px;
}

.compiler {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 14px;
  border: 1px solid var(--oj-border);
  border-radius: 2px;
  background-color: var(--oj-bg);
}

.compiler-name {
  font-family: var(--oj-font-mono);
  font-size: 14px;
  color: var(--oj-text);
}

.compiler-ver {
  font-family: var(--oj-font-mono);
  font-size: 13px;
  color: var(--oj-text-muted);
}

@media (max-width: 768px) {
  .grid {
    grid-template-columns: 1fr;
  }
}
</style>
