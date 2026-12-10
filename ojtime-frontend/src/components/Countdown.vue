<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useSettingsStore } from '@/stores/settings'
import type { CountdownItem } from '@/types/api'

/**
 * 首页倒计时 —— 读系统设置 home.countdown（JSON 数组）。
 *
 * - 最多显示 3 条，按目标时间升序（最临近排最前），已过期自动隐藏。
 * - 重牌「天 : 时 : 分 : 秒」（天数超大）。
 * - 现挂于首页 9+3 的右窄栏（约 210–290px）：恒为单列竖排，字号 / 间距按窄栏收排，不溢出。
 * - 「突出临近」：≥30 天常规次色 → 7–29 天琥珀金 → 1–6 天红 + 轻微脉冲 → 当天「就是今天！」。
 * - 最临近一条视觉权重最高；每秒刷新，卸载时清理定时器；无配置不渲染。
 */
const settingsStore = useSettingsStore()

/** 每秒刷新的「当前时间」 */
const now = ref(Date.now())
let timer: number | undefined

/** 解析 home.countdown 配置（容错：JSON 损坏 / 字段缺失） */
const rawItems = computed<CountdownItem[]>(() => {
  try {
    const raw = settingsStore.settings['home.countdown']
    if (!raw) return []
    const arr = JSON.parse(raw)
    if (!Array.isArray(arr)) return []
    return arr
      .filter((x) => x && typeof x === 'object')
      .map((x) => ({
        enabled: x.enabled !== false,
        title: String(x.title ?? ''),
        target: String(x.target ?? ''),
        note: x.note != null ? String(x.note) : '',
      }))
  } catch {
    return []
  }
})

/** 剩余秒数（<0 表示过期） */
function remainSeconds(target: string): number {
  const t = new Date(target).getTime()
  if (Number.isNaN(t)) return -1
  return Math.floor((t - now.value) / 1000)
}

/** 档位：normal(≥30d) / amber(7–29d) / red(1–6d) / today(<24h) */
function tierOf(days: number): 'normal' | 'amber' | 'red' | 'today' {
  if (days <= 0) return 'today'
  if (days <= 6) return 'red'
  if (days <= 29) return 'amber'
  return 'normal'
}

interface CountdownView {
  title: string
  note: string
  days: number
  tier: 'normal' | 'amber' | 'red' | 'today'
}

/** 可用倒计时：过滤启用/合法/未过期 → 升序 → 取前 3 */
const items = computed<CountdownView[]>(() => {
  const list: CountdownItem[] = rawItems.value.filter((it) => it.enabled)
  const withTime = list
    .map((it) => ({ it, rem: remainSeconds(it.target) }))
    .filter((x) => x.rem > 0)
    .sort((a, b) => a.rem - b.rem)
    .slice(0, 3)

  return withTime.map(({ it, rem }) => {
    const days = Math.floor(rem / 86400)
    return {
      title: it.title || '倒计时',
      note: it.note || '',
      days,
      tier: tierOf(days),
    }
  })
})

onMounted(() => {
  timer = window.setInterval(() => {
    now.value = Date.now()
  }, 60000)
})

onUnmounted(() => {
  if (timer !== undefined) window.clearInterval(timer)
})
</script>

<template>
  <section v-if="items.length" class="countdown">
    <div class="cd-head">
      <span class="oj-eyebrow">countdown</span>
      <h2 class="cd-title">倒计时</h2>
    </div>

    <div class="cd-grid" :class="`cd-n${items.length}`">
      <article
        v-for="(it, i) in items"
        :key="i"
        class="cd-card"
        :class="[`tier-${it.tier}`, i === 0 ? 'is-nearest' : 'is-far']"
      >
        <div class="cd-info">
          <span class="cd-card-title">{{ it.title }}</span>
          <span v-if="it.note" class="cd-card-note">{{ it.note }}</span>
        </div>

        <div class="cd-clock">
          <template v-if="it.days > 0">
            <span class="cd-days oj-num">{{ it.days }}</span>
            <span class="cd-days-unit">天</span>
          </template>
          <span v-else class="cd-today">就是今天！</span>
        </div>
      </article>
    </div>
  </section>
</template>

<style scoped>
.countdown {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  padding: 20px 22px 22px;
}

.cd-head {
  display: flex;
  align-items: baseline;
  gap: 14px;
  margin-bottom: 20px;
}

.cd-title {
  margin: 0;
  font-family: var(--oj-font-serif);
  font-size: 22px;
  font-weight: 700;
  color: var(--oj-text);
}

.cd-grid {
  display: grid;
  grid-template-columns: 1fr; /* 窄栏内恒为单列竖排 */
  gap: 10px;
}

.cd-card {
  --cd-accent: var(--oj-text-secondary);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  border: 1px solid var(--oj-border);
  border-left: 3px solid var(--cd-accent);
  border-radius: 3px;
  background: linear-gradient(180deg, color-mix(in srgb, var(--cd-accent) 5%, transparent), transparent 60%);
  padding: 10px 12px;
}

/* 档位配色 */
.cd-card.tier-normal { --cd-accent: var(--oj-text-secondary); }
.cd-card.tier-amber { --cd-accent: var(--oj-warning); }
.cd-card.tier-red { --cd-accent: var(--oj-danger); }
.cd-card.tier-today { --cd-accent: var(--oj-danger); }

/* 最临近权重最高（不再投影，保持扁平） */
.cd-card.is-far { opacity: 0.9; }

.cd-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.cd-card-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--oj-text);
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cd-card-note {
  font-size: 12px;
  color: var(--oj-text-muted);
}

/* 时钟：天 与 时:分:秒 同一行；「天」字段固定宽 → 多条倒计时的时间对齐成一列，且更紧凑 */
.cd-clock {
  display: flex;
  align-items: baseline;
  gap: 4px;
  flex-shrink: 0;
}

.cd-days-wrap {
  display: flex;
  align-items: baseline;
  gap: 4px;
  color: var(--cd-accent);
}

.cd-days {
  font-size: 28px;
  font-weight: 700;
  line-height: 1;
  letter-spacing: 0.5px;
  color: var(--cd-accent);
}

.cd-days-unit {
  font-size: 12px;
  color: var(--cd-accent);
  opacity: 0.85;
}

.cd-today {
  font-family: var(--oj-font-serif);
  font-size: 18px;
  font-weight: 700;
  line-height: 1.1;
  color: var(--cd-accent);
  letter-spacing: 1px;
}

.cd-pair {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding-bottom: 2px;
}

.cd-flip {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  min-width: 30px;
}

.cd-flip + .cd-flip::before {
  content: ':';
  position: absolute;
  left: -6px;
  top: 1px;
  font-size: 16px;
  font-weight: 700;
  color: var(--oj-text-muted);
}

.cd-num {
  font-size: 20px;
  font-weight: 600;
  line-height: 1;
  color: var(--oj-text);
  font-variant-numeric: tabular-nums;
}

.cd-unit {
  margin-top: 3px;
  font-size: 10px;
  letter-spacing: 1px;
  color: var(--oj-text-muted);
}

/* 为保证多个倒计时对齐成一列，天数不再按档位放大（临近感靠颜色 + 脉冲） */

/* 1–6 天轻微脉冲 */
.cd-card.tier-red .cd-days,
.cd-card.tier-red .cd-today,
.cd-card.tier-today .cd-days {
  animation: cd-pulse 2.2s ease-in-out infinite;
}

@keyframes cd-pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.62; }
}

/* 响应式：宽屏右窄栏极窄时，天数与翻牌可换行；窄屏单列时同样竖排 */
@media (max-width: 400px) {
  .cd-clock {
    gap: 8px;
  }

  .cd-days {
    font-size: 34px;
  }

  .cd-num {
    font-size: 18px;
  }
}
</style>
