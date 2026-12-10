<script setup lang="ts">
import { computed } from 'vue'
import { isPendingStatus } from '@/utils/judge'

/**
 * 统一判题状态标签 —— 「戳印」风格。
 *
 * 用法：<StatusTag :status="row.status" />
 *
 * 终态（AC/WA/TLE/MLE/RE/CE/SE）呈现等宽字体 + 边框 + 微微旋转的「戳印」；
 * 判题中（WAITING/COMPILING/JUDGING）为虚线边框、不旋转的等待态。
 */
const props = defineProps<{
  /** 判题状态，如 AC / WA / TLE / JUDGING，可能为 null（未提交） */
  status?: string | null
  /**
   * 盲测屏蔽中（OI 赛制比赛未结束）：此时 status 已置空，
   * 应显示「未知」而不是「-」，避免与「未提交」混淆。
   */
  blind?: boolean
}>()

/** 戳印色调：根据状态映射到品牌语义色变量 */
const tone = computed(() => {
  if (props.blind) return 'pending'
  switch (props.status) {
    case 'AC':
      return 'ac'
    case 'WA':
      return 'wa'
    case 'TLE':
    case 'MLE':
    case 'RE':
    case 'CE':
      return 'warn'
    case 'SE':
      return 'se'
    default:
      return 'pending'
  }
})

const pending = computed(() => isPendingStatus(props.status))

/** 盲测时统一显示「未知」，其余空白显示「-」 */
const displayText = computed(() => {
  if (props.blind) return '未知'
  return props.status || '-'
})
</script>

<template>
  <span
    class="stamp"
    :class="[`stamp--${tone}`, { 'stamp--pending': pending, 'stamp--blind': blind }]"
    :data-status="blind ? 'BLIND' : (status || '-')"
    :title="blind ? '比赛进行中，判题结果暂不可见' : undefined"
  >
    {{ displayText }}
  </span>
</template>

<style scoped>
.stamp {
  display: inline-block;
  padding: 2px 8px;
  font-family: var(--oj-font-mono);
  font-size: 12px;
  font-weight: 700;
  line-height: 1.6;
  letter-spacing: 1px;
  border: 1.5px solid currentColor;
  border-radius: 2px;
  transform: rotate(-3deg);
  white-space: nowrap;
  /* 戳印油墨质感 */
  text-shadow: 0 1px 0 rgba(255, 255, 255, 0.35);
}

html.dark .stamp {
  text-shadow: none;
}

/* 盲测（OI 比赛未结束）—— 低调灰，不旋转，避免像“已判” */
.stamp--blind {
  transform: none;
  color: var(--oj-text-muted);
  border-style: dashed;
  font-weight: 600;
  letter-spacing: 0.5px;
}

/* AC —— 成功绿 */
.stamp--ac {
  color: var(--oj-success);
  background-color: color-mix(in srgb, var(--oj-success) 10%, transparent);
}

/* WA —— 错误红 */
.stamp--wa {
  color: var(--oj-danger);
  background-color: color-mix(in srgb, var(--oj-danger) 10%, transparent);
  transform: rotate(2deg);
}

/* TLE/MLE/RE/CE —— 橙 */
.stamp--warn {
  color: var(--oj-warning);
  background-color: color-mix(in srgb, var(--oj-warning) 10%, transparent);
}

/* SE —— 灰 */
.stamp--se {
  color: var(--oj-info);
  background-color: color-mix(in srgb, var(--oj-info) 10%, transparent);
}

/* 判题中 —— 虚线、不旋转、弱化 */
.stamp--pending {
  color: var(--oj-text-muted);
  border-style: dashed;
  background-color: transparent;
  transform: none;
  font-weight: 500;
  text-shadow: none;
}
</style>
