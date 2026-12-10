<script setup lang="ts">
import { onBeforeUnmount, onMounted } from 'vue'

/**
 * AC 庆祝弹窗。
 *
 * - 打开后显示庆祝动画（徽章 + 粒子），3 秒后自动关闭
 * - 点击空白处 / 遮罩 / 关闭按钮也可立即关闭
 * - 纯 CSS/SVG 实现，不依赖外部图片资源
 */

const props = defineProps<{
  /** 展示时长（毫秒），默认 3000 */
  duration?: number
  /** 题目编号（副标题，可选） */
  pid?: string | null
}>()

const emit = defineEmits<{
  (e: 'close'): void
}>()

let timer: number | undefined

function close() {
  if (timer) {
    window.clearTimeout(timer)
    timer = undefined
  }
  emit('close')
}

onMounted(() => {
  timer = window.setTimeout(close, props.duration ?? 3000)
})

onBeforeUnmount(() => {
  if (timer) window.clearTimeout(timer)
})

/** 粒子（固定 18 个，角度均分；用 index 派生延迟与色彩，避免随机导致闪烁） */
const particles = Array.from({ length: 18 }, (_, i) => i)
</script>

<template>
  <div class="ac-celebrate" @click.self="close">
    <div class="ac-inner">
      <!-- 旋转光线 -->
      <div class="ac-rays" />

      <!-- 粒子 -->
      <span
        v-for="i in particles"
        :key="i"
        class="ac-particle"
        :style="{
          '--angle': `${(360 / particles.length) * i}deg`,
          '--delay': `${(i % 6) * 90}ms`,
        }"
      />

      <!-- 徽章 -->
      <div class="ac-badge">
        <svg viewBox="0 0 64 64" class="ac-icon" aria-hidden="true">
          <circle cx="32" cy="32" r="30" class="ac-icon-bg" />
          <path d="M19 33.5 L28 42.5 L45.5 23" class="ac-icon-check" />
        </svg>
        <div class="ac-title">Accepted</div>
        <div class="ac-sub">
          {{ pid ? `#${pid} · ` : '' }}恭喜通过！
        </div>
      </div>

      <button class="ac-close" title="关闭" @click="close">✕</button>
    </div>
  </div>
</template>

<style scoped>
.ac-celebrate {
  position: fixed;
  inset: 0;
  z-index: 2200;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(0, 0, 0, 0.32);
  backdrop-filter: blur(2px);
  -webkit-backdrop-filter: blur(2px);
  animation: ac-fade-in 0.25s ease;
  cursor: pointer;
}

.ac-inner {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: default;
}

/* ===== 徽章 ===== */
.ac-badge {
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 30px 44px;
  border-radius: 20px;
  /* 实色背景，避免背后页面内容穿透叠字 */
  background: var(--oj-card-bg, #fff);
  border: 1px solid var(--oj-border);
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.3);
  animation: ac-pop 0.45s cubic-bezier(0.34, 1.56, 0.64, 1);
}

.ac-icon {
  width: 84px;
  height: 84px;
}

.ac-icon-bg {
  fill: var(--oj-success, #67c23a);
  animation: ac-pulse 1.4s ease-in-out infinite;
  transform-origin: center;
}

.ac-icon-check {
  fill: none;
  stroke: #fff;
  stroke-width: 5.5;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-dasharray: 46;
  stroke-dashoffset: 46;
  animation: ac-draw 0.5s 0.1s ease forwards;
}

/* 动画结束后保持完整（避免截图/降级时看不到对勾） */
@keyframes ac-draw {
  from {
    stroke-dashoffset: 46;
  }
  to {
    stroke-dashoffset: 0;
  }
}

.ac-title {
  font-family: var(--oj-font-serif);
  font-size: 26px;
  font-weight: 700;
  letter-spacing: 1.5px;
  color: var(--oj-success, #67c23a);
}

.ac-sub {
  font-size: 13px;
  letter-spacing: 0.5px;
  color: var(--oj-text-secondary);
}

/* ===== 旋转光线 ===== */
.ac-rays {
  position: absolute;
  width: 340px;
  height: 340px;
  border-radius: 50%;
  background: conic-gradient(
    from 0deg,
    rgba(103, 194, 58, 0.28) 0deg 6deg,
    transparent 6deg 22deg
  );
  animation: ac-spin 8s linear infinite;
  z-index: 3;
  pointer-events: none;
  /* 叠在徽章上方，光线不被遮住 */
  mix-blend-mode: multiply;
}

/* ===== 粒子 ===== */
.ac-particle {
  position: absolute;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--oj-success, #67c23a);
  transform: rotate(var(--angle)) translateY(-130px);
  opacity: 0;
  animation: ac-burst 1.1s var(--delay) ease-out infinite;
  z-index: 3;
  pointer-events: none;
}

.ac-particle:nth-child(3n) {
  background: #f0a020;
}
.ac-particle:nth-child(3n + 1) {
  background: #409eff;
}

/* ===== 关闭 ===== */
.ac-close {
  position: absolute;
  top: -14px;
  right: -14px;
  width: 30px;
  height: 30px;
  z-index: 5;
  border: 1px solid var(--oj-border);
  border-radius: 50%;
  background: var(--oj-card-bg, #fff);
  color: var(--oj-text-muted, #909399);
  font-size: 13px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.ac-close:hover {
  color: var(--oj-danger, #f56c6c);
  border-color: var(--oj-danger, #f56c6c);
}

/* ===== 动画 ===== */
@keyframes ac-fade-in {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}

@keyframes ac-pop {
  0% {
    transform: scale(0.72);
    opacity: 0;
  }
  100% {
    transform: scale(1);
    opacity: 1;
  }
}

@keyframes ac-pulse {
  0%,
  100% {
    transform: scale(1);
  }
  50% {
    transform: scale(1.06);
  }
}

@keyframes ac-spin {
  to {
    transform: rotate(360deg);
  }
}

@keyframes ac-burst {
  0% {
    opacity: 0;
    transform: rotate(var(--angle)) translateY(-70px) scale(0.5);
  }
  30% {
    opacity: 1;
  }
  100% {
    opacity: 0;
    transform: rotate(var(--angle)) translateY(-150px) scale(1.15);
  }
}
</style>
