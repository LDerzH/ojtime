<script setup lang="ts">
import { computed } from 'vue'
import {
  AlarmClock,
  Calendar,
  Flag,
  Ship,
  Star,
  Sunrise,
  Trophy,
  Medal,
  GoldMedal,
  Compass,
  Timer,
  Lightning,
} from '@element-plus/icons-vue'
import type { Component } from 'vue'

/**
 * 徽章图标：`badge.icon` 存 Element Plus 图标名（矢量，跨端一致）；
 * 未命中映射时回退为直接渲染原始文本（兼容 emoji / 自定义字符）。
 *
 * <p>映射由徽章 key 对应，后端种子已固定，见 schema-stage20-badge.sql。</p>
 *
 * <p><b>自定义样式（阶段60）</b>：传入 bgColor / textColor / fontSize / bold 任一非空时，
 * 按自定义样式渲染（背景色 + 文字色 + 字号 + 加粗）；全部为空时走原逻辑（向后兼容）。
 * 普通内置徽章不带这些样式 → 渲染结果与改动前一致。</p>
 */
const props = defineProps<{
  name?: string | null
  size?: number
  /** 自定义背景色（#RGB / #RRGGBB） */
  bgColor?: string | null
  /** 自定义文字 / 图标颜色 */
  textColor?: string | null
  /** 自定义字号（px）；缺省沿用 size */
  fontSize?: number | null
  /** 是否加粗 */
  bold?: boolean | null
}>()

const ICONS: Record<string, Component> = {
  Sunrise,
  Star,
  Ship,
  Trophy,
  Calendar,
  AlarmClock,
  Flag,
  Medal,
  GoldMedal,
  Compass,
  Timer,
  Lightning,
}

const comp = computed(() => (props.name ? ICONS[props.name] : undefined))
const size = computed(() => `${props.size ?? 28}px`)

/** 是否携带自定义样式（任一非空即启用） */
const hasCustom = computed(
  () =>
    !!props.bgColor ||
    !!props.textColor ||
    props.fontSize != null ||
    props.bold === true,
)

/** 图标字号：优先自定义 fontSize，否则 size */
const iconSize = computed(() => `${props.fontSize ?? props.size ?? 28}px`)

/** 自定义样式（仅包含实际传入的项） */
const customStyle = computed(() => {
  const s: Record<string, string> = {}
  if (props.bgColor) s.backgroundColor = props.bgColor
  if (props.textColor) s.color = props.textColor
  if (props.fontSize != null) s.fontSize = `${props.fontSize}px`
  if (props.bold) s.fontWeight = '700'
  return s
})
</script>

<template>
  <!-- 自定义样式徽章：带背景 / 文字色 / 字号 / 加粗 -->
  <span v-if="hasCustom" class="badge-custom-icon" :style="customStyle">
    <el-icon v-if="comp" :style="{ fontSize: iconSize }"><component :is="comp" /></el-icon>
    <span v-else class="badge-custom-icon-text" :style="{ fontSize: iconSize }">{{ name || '🏅' }}</span>
  </span>
  <!-- 默认样式（与改动前一致） -->
  <el-icon v-else-if="comp" class="badge-svg-icon" :style="{ fontSize: size }">
    <component :is="comp" />
  </el-icon>
  <span v-else class="badge-fallback-icon" :style="{ fontSize: size }">{{ name || '🏅' }}</span>
</template>

<style scoped>
.badge-svg-icon {
  color: var(--oj-accent);
  line-height: 1;
}

.badge-fallback-icon {
  line-height: 1;
}

.badge-custom-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  line-height: 1;
  border-radius: 4px;
  padding: 1px 3px;
}

.badge-custom-icon-text {
  line-height: 1;
}
</style>
