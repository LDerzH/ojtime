<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { checkin, getCheckinStatus } from '@/api/checkin'
import { useSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'
import type { CheckinStatusVO, LuckItem } from '@/types/api'

/**
 * 首页「签到运势（求签）」Hero —— 站点 C 位。
 *
 * - 未签：签筒 +「求一签」，点击走纯 CSS 抽签动效（签筒轻晃 → 签滑出揭晓），不引三方库。
 * - 已签：竖版「御神签」签纸居中 —— 大号运势字 + 解签文案 + 连续/累计徽章 + 顶部 7 格运势刻度。
 * - 运势 7 档（text/color/desc）读 settingsStore['checkin.lucks']，损坏/缺失时前端默认兜底。
 * - 现挂于首页 9+3 的右窄栏（约 210–290px）：宽屏下签筒 / 签纸收窄竖排紧凑，见文末 @media(min-width:961px)。
 */
const settingsStore = useSettingsStore()
const userStore = useUserStore()

/** 前端兜底运势（与后端默认值一致） */
const DEFAULT_LUCKS: LuckItem[] = [
  { text: '大吉', color: '#e6a23c', desc: '上上签 · 今日宜刷题，AC 在等你' },
  { text: '中吉', color: '#f7901f', desc: '好运加持，适合挑战难题' },
  { text: '小吉', color: '#f0c400', desc: '稳步推进，今天的努力看得见' },
  { text: '吉', color: '#4a9e4b', desc: '宜按部就班，把计划做扎实' },
  { text: '末吉', color: '#4a90d9', desc: '宜复习巩固，别赶进度' },
  { text: '凶', color: '#8e5ad9', desc: '宜多练基础，少碰玄学题' },
  { text: '大凶', color: '#8a8a8a', desc: '宜停一停，读题比写码更重要' },
]

/** 动效最短时长（毫秒），保证抽签过程看得见 */
const DRAW_MIN_MS = 1500

const status = ref<CheckinStatusVO>({
  todayCheckedIn: false,
  continuous: 0,
  luck: -1,
  totalDays: 0,
})

/** 是否处于抽签动效中 */
const drawing = ref(false)
/** 结果是否已揭晓（用于签纸入场动效） */
const revealed = ref(false)

const loggedIn = computed(() => userStore.isLoggedIn)

/** 运势 7 档（从系统设置读，失败/损坏则用前端默认） */
const lucks = computed<LuckItem[]>(() => {
  try {
    const raw = settingsStore.settings['checkin.lucks']
    if (raw) {
      const arr = JSON.parse(raw)
      if (Array.isArray(arr) && arr.length === 7) {
        return arr.map((x, i) => ({
          text: String(x?.text ?? DEFAULT_LUCKS[i].text),
          color: String(x?.color ?? DEFAULT_LUCKS[i].color),
          desc: x?.desc != null ? String(x.desc) : DEFAULT_LUCKS[i].desc,
        }))
      }
    }
  } catch {
    // JSON 损坏时兜底
  }
  return DEFAULT_LUCKS
})

/** 今日运势（未签为 null） */
const currentLuck = computed<LuckItem | null>(() => {
  if (!status.value.todayCheckedIn) return null
  // 站长设置的自定义绑定运势（后端回填名称/颜色/文案）
  if (status.value.luck >= 100 && status.value.luckName) {
    return {
      text: status.value.luckName,
      color: status.value.luckColor || '#c0392b',
      desc: status.value.luckDesc || '',
    }
  }
  const i = status.value.luck
  if (i < 0 || i >= lucks.value.length) return null
  return lucks.value[i]
})

/** 运势刻度：大凶(灰) → 大吉(金红)，带原始档位索引 */
const scaleItems = computed(() =>
  lucks.value
    .map((l, idx) => ({ idx, ...l }))
    .reverse(),
)

async function load() {
  if (!userStore.isLoggedIn) return
  try {
    await settingsStore.load()
    status.value = await getCheckinStatus()
    if (status.value.todayCheckedIn) revealed.value = true
  } catch {
    // 拉取失败静默
  }
}

async function handleDraw() {
  if (drawing.value || !loggedIn.value) return
  drawing.value = true
  revealed.value = false
  const startedAt = Date.now()
  try {
    const res = await checkin()
    // 保证抽签动效至少播 DRAW_MIN_MS，再揭晓结果
    const wait = DRAW_MIN_MS - (Date.now() - startedAt)
    if (wait > 0) await new Promise((r) => setTimeout(r, wait))
    status.value = {
      todayCheckedIn: true,
      continuous: res.continuous,
      luck: res.luck,
      totalDays: res.totalDays,
      luckName: res.luckName,
      luckColor: res.luckColor,
      luckDesc: res.luckDesc,
    }
    revealed.value = true
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    drawing.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="checkin-hero oj-grid-bg">
    <div class="ch-stage">
      <!-- 游客 -->
      <div v-if="!loggedIn" class="ch-guest">
        <div class="ch-tube is-idle">
          <span class="ch-tube-stick"></span>
          <span class="ch-tube-body">签</span>
        </div>
        <p class="ch-guest-hint">登录后可求今日运势</p>
      </div>

      <!-- 未签：签筒 + 求一签 -->
      <div v-else-if="!currentLuck" class="ch-draw">
        <div class="ch-tube" :class="{ 'is-drawing': drawing }">
          <span class="ch-tube-stick"></span>
          <span class="ch-tube-body">签</span>
        </div>
        <p class="ch-draw-hint">{{ drawing ? '签筒晃动中…' : '心诚则灵 · 摇一摇签筒' }}</p>
        <el-button
          type="primary"
          size="large"
          class="ch-draw-btn"
          :loading="drawing"
          @click="handleDraw"
        >
          {{ drawing ? '抽签中…' : '求一签' }}
        </el-button>
      </div>

      <!-- 已签：御神签签纸 -->
      <div v-else class="ch-omikuji" :class="{ 'is-revealed': revealed }">
        <!-- 7 格运势刻度 -->
        <div class="ch-scale" role="img" aria-label="运势刻度">
          <span class="ch-scale-cap">大凶</span>
          <div class="ch-scale-track">
            <span
              v-for="s in scaleItems"
              :key="s.idx"
              class="ch-scale-seg"
              :class="{ 'is-active': s.idx === status.luck }"
              :style="{ '--seg': s.color }"
            ></span>
          </div>
          <span class="ch-scale-cap">大吉</span>
        </div>

        <!-- 签纸 -->
        <div class="ch-paper" :style="{ '--luck': currentLuck.color }">
          <div class="ch-paper-head">
            <span class="ch-paper-seal">御神签</span>
          </div>

          <div class="ch-luck-big">{{ currentLuck.text }}</div>

          <p class="ch-luck-desc">{{ currentLuck.desc || '心之所向，皆是好签。' }}</p>

          <div class="ch-paper-foot">
            <div class="ch-badge">
              <span class="ch-badge-num oj-num">{{ status.continuous }}</span>
              <span class="ch-badge-label">连续</span>
            </div>
            <span class="ch-foot-div"></span>
            <div class="ch-badge">
              <span class="ch-badge-num oj-num">{{ status.totalDays }}</span>
              <span class="ch-badge-label">累计</span>
            </div>
          </div>
        </div>

      </div>
    </div>
  </section>
</template>

<style scoped>
/* ---------------- 外壳 ---------------- */
.checkin-hero {
  display: flex;
  flex-direction: column;
  justify-content: center;
  position: relative;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  padding: 22px 32px;
  overflow: hidden;
}

.ch-stage {
  position: relative;
  z-index: 1;
  display: flex;
  justify-content: center;
  /* 抽签时签条会向上抽出，预留顶部空间避免被卡片 overflow:hidden 裁掉 */
  padding-top: 30px;
}

/* ---------------- 未签：签筒 ---------------- */
.ch-draw,
.ch-guest {
  display: flex;
  flex-direction: column;
  align-items: center;
  width: 100%;
  text-align: center;
}

.ch-tube {
  position: relative;
  width: 70px;
  height: 94px;
  margin-bottom: 26px;
}

/* 签：从筒内抽出 */
.ch-tube-stick {
  position: absolute;
  left: 50%;
  top: -40px;
  width: 15px;
  height: 66px;
  border-radius: 3px 3px 2px 2px;
  border: 1px solid var(--oj-border-strong);
  background: linear-gradient(180deg, #fdfaf1 0%, #f3ead3 100%);
  transform: translateX(-50%) translateY(34px);
  opacity: 0;
  z-index: 0;
}

.ch-tube-stick::after {
  content: '末';
  position: absolute;
  left: 50%;
  top: 10px;
  transform: translateX(-50%);
  font-family: var(--oj-font-serif);
  font-size: 11px;
  color: var(--oj-accent);
}

/* 筒身 */
.ch-tube-body {
  position: absolute;
  inset: 0;
  z-index: 1;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding-bottom: 13px;
  border: 1px solid var(--oj-border-strong);
  border-radius: 7px 7px 10px 10px;
  background:
    linear-gradient(180deg, rgba(0, 0, 0, 0.04), rgba(0, 0, 0, 0) 30%),
    linear-gradient(180deg, var(--oj-card-bg), var(--oj-bg));
  box-shadow: inset 0 -8px 14px rgba(0, 0, 0, 0.06);
  font-family: var(--oj-font-serif);
  font-size: 24px;
  font-weight: 700;
  color: var(--oj-accent);
  letter-spacing: 2px;
  line-height: 1;
}

.ch-tube-body::before {
  content: '';
  position: absolute;
  left: 50%;
  top: -7px;
  transform: translateX(-50%);
  width: 52px;
  height: 11px;
  border: 1px solid var(--oj-border-strong);
  border-radius: 6px;
  background: var(--oj-bg);
}

.ch-tube.is-idle .ch-tube-body,
.ch-tube.is-drawing .ch-tube-body {
  animation: tube-shake 0.9s ease-in-out infinite;
}

.ch-tube.is-drawing .ch-tube-stick {
  animation: stick-out 0.9s ease-in-out infinite;
}

@keyframes tube-shake {
  0%, 100% { transform: rotate(0deg) translateX(0); }
  20% { transform: rotate(-4deg) translateX(-2px); }
  40% { transform: rotate(4deg) translateX(2px); }
  60% { transform: rotate(-3deg) translateX(-1px); }
  80% { transform: rotate(3deg) translateX(1px); }
}

@keyframes stick-out {
  0% { opacity: 0; transform: translateX(-50%) translateY(32px); }
  55% { opacity: 1; transform: translateX(-50%) translateY(-8px); }
  100% { opacity: 1; transform: translateX(-50%) translateY(-4px); }
}

.ch-draw-hint {
  margin: 0 0 18px;
  font-size: 13px;
  letter-spacing: 1px;
  color: var(--oj-text-muted);
}

.ch-draw-btn {
  min-width: 168px;
  letter-spacing: 4px;
  font-family: var(--oj-font-serif);
  font-size: 16px;
}

.ch-guest-hint {
  margin: 0;
  font-size: 14px;
  color: var(--oj-text-muted);
}

/* ---------------- 已签：御神签 ---------------- */
.ch-omikuji {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  width: 100%;
}

/* 7 格刻度 */
.ch-scale {
  position: absolute;
  top: -15px;
  left: 50%;
  transform: translateX(-50%);
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 0;
  white-space: nowrap;
}

.ch-scale-cap {
  font-size: 11px;
  letter-spacing: 2px;
  color: var(--oj-text-muted);
}

.ch-scale-track {
  display: flex;
  gap: 5px;
}

.ch-scale-seg {
  display: block;
  width: 26px;
  height: 8px;
  border-radius: 2px;
  background: color-mix(in srgb, var(--seg) 42%, transparent);
  transition: transform 0.2s, box-shadow 0.2s;
}

.ch-scale-seg.is-active {
  height: 14px;
  background: var(--seg);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--seg) 22%, transparent);
  transform: translateY(-3px);
}

/* 签纸 */
.ch-paper {
  position: relative;
  width: min(340px, 100%);
  padding: 26px 28px 24px;
  border: 1px solid var(--oj-border-strong);
  border-radius: 3px;
  background:
    repeating-linear-gradient(90deg, rgba(0, 0, 0, 0.012) 0 1px, transparent 1px 9px),
    var(--oj-card-bg);
  text-align: center;
  opacity: 0;
  animation: paper-in 0.55s cubic-bezier(0.22, 1, 0.36, 1) forwards;
}

.ch-paper::before,
.ch-paper::after {
  content: '';
  position: absolute;
  left: 14px;
  right: 14px;
  height: 1px;
  background: var(--oj-border-dashed);
}

.ch-paper::before { top: 10px; }
.ch-paper::after { bottom: 10px; }

@keyframes paper-in {
  from { opacity: 0; transform: translateY(20px) scale(0.97); }
  to { opacity: 1; transform: none; }
}

.ch-paper-head {
  display: flex;
  justify-content: center;
  margin-bottom: 14px;
}

.ch-paper-seal {
  font-family: var(--oj-font-serif);
  font-size: 12px;
  letter-spacing: 4px;
  color: var(--oj-accent);
  border: 1px solid var(--oj-accent);
  border-radius: 2px;
  padding: 2px 8px 2px 12px;
  opacity: 0.85;
}

.ch-luck-big {
  font-family: var(--oj-font-serif);
  font-size: 64px;
  line-height: 1.1;
  font-weight: 700;
  letter-spacing: 8px;
  color: var(--luck, var(--oj-text));
  text-shadow: 0 2px 14px color-mix(in srgb, var(--luck) 26%, transparent);
}

.ch-luck-desc {
  margin: 14px auto 0;
  max-width: 250px;
  font-size: 14px;
  line-height: 1.9;
  color: var(--oj-text-secondary);
}

.ch-paper-foot {
  margin-top: 22px;
  padding-top: 16px;
  border-top: 1px dashed var(--oj-border-dashed);
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 22px;
}

.ch-badge {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
}

.ch-badge-num {
  font-size: 22px;
  font-weight: 700;
  line-height: 1;
  color: var(--oj-text);
}

.ch-badge-label {
  font-size: 11px;
  letter-spacing: 1px;
  color: var(--oj-text-muted);
}

.ch-foot-div {
  width: 1px;
  height: 26px;
  background: var(--oj-border-dashed);
}

.ch-omikuji-foot {
  margin: 20px 0 0;
  font-size: 12px;
  letter-spacing: 1px;
  color: var(--oj-text-muted);
}

/* ---------------- 响应式 ---------------- */
/* 宽屏（≥961px）：签到卡位于 9+3 的右窄栏（约 210–290px），整体收窄、竖排紧凑 */
@media (min-width: 961px) {
  .checkin-hero {
    padding: 16px 18px;
  }

  .ch-stage {
    padding-top: 0;
  }

  .ch-tube {
    margin-bottom: 22px;
  }

  .ch-draw-btn {
    width: 100%;
    min-width: 0;
  }

  /* 7 格运势刻度收窄 */
  .ch-scale {
    gap: 6px;
    margin-bottom: 10px;
  }

  .ch-scale-cap {
    font-size: 10px;
    letter-spacing: 1px;
  }

  .ch-scale-track {
    gap: 3px;
  }

  .ch-scale-seg {
    width: 12px;
    height: 7px;
  }

  .ch-scale-seg.is-active {
    height: 12px;
  }

  /* 签纸竖排紧凑 */
  .ch-paper {
    width: 100%;
    padding: 16px 16px 14px;
  }

  .ch-luck-big {
    font-size: 40px;
    letter-spacing: 4px;
  }

  .ch-luck-desc {
    max-width: 100%;
    font-size: 13px;
    line-height: 1.6;
  }

  .ch-paper-foot {
    gap: 16px;
  }
}

/* 窄屏（≤640px）：签到卡回到全宽单列，恢复稍大排版 */
@media (max-width: 640px) {
  .checkin-hero {
    padding: 20px 20px 30px;
  }

  .ch-luck-big {
    font-size: 52px;
    letter-spacing: 5px;
  }

  .ch-scale-seg {
    width: 20px;
  }
}
</style>
