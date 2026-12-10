<script setup lang="ts">
import { computed } from 'vue'

/**
 * 全站统一头像组件（135）。
 *
 * - 有 `avatarUrl` → 渲染 `<img>`（懒加载，圆角按 shape）。
 * - 无 → 渲染「首字 + 彩色底」（按 name/userId 稳定取色，避免同一用户每次变色）。
 *
 * 用法：`<UserAvatar :avatar-url="u.avatarUrl" :name="u.realname || u.username" :size="40" />`
 */
const props = withDefaults(
  defineProps<{
    /** 头像访问地址（可为 null/空） */
    avatarUrl?: string | null
    /** 展示名：取首字作占位（真实姓名优先） */
    name?: string | null
    /** 用户 id：参与取色，便于重名区分（可选） */
    userId?: number | null
    /** 边长（像素） */
    size?: number
    /** 形态：circle 圆形 / square 圆角方形 */
    shape?: 'circle' | 'square'
  }>(),
  { avatarUrl: null, name: '', userId: null, size: 32, shape: 'circle' },
)

/** 占位首字（大写；空则 '?'） */
const initial = computed(() => {
  const n = (props.name ?? '').trim()
  return (n.slice(0, 1) || '?').toUpperCase()
})

const px = computed(() => Math.max(1, Math.round(props.size)))
const fontSize = computed(() => Math.round(px.value * 0.44))

/** 纸张风配色（亮底 + 同色系深字），与站点 --oj-* token 观感一致 */
const PALETTE: { bg: string; fg: string }[] = [
  { bg: '#e7f0ff', fg: '#2f6fd0' },
  { bg: '#e8f7ee', fg: '#2f8a52' },
  { bg: '#fdf0e3', fg: '#c47f1e' },
  { bg: '#fde9ee', fg: '#c0405f' },
  { bg: '#f1ebfd', fg: '#6d4cc4' },
  { bg: '#e6f6f7', fg: '#2b8a94' },
  { bg: '#fbeef5', fg: '#a94a86' },
  { bg: '#eef1f5', fg: '#4a5b70' },
]

/** 稳定哈希取色：同一 name + userId 永远同一颜色 */
const paletteIndex = computed(() => {
  const seed = `${props.name ?? ''}#${props.userId ?? ''}`
  let h = 0
  for (let i = 0; i < seed.length; i += 1) {
    h = (h * 31 + seed.charCodeAt(i)) >>> 0
  }
  return h % PALETTE.length
})
const colors = computed(() => PALETTE[paletteIndex.value])

const hasImage = computed(() => !!props.avatarUrl && props.avatarUrl.trim() !== '')
const shapeClass = computed(() => (props.shape === 'square' ? 'is-square' : 'is-circle'))
</script>

<template>
  <img
    v-if="hasImage"
    :src="avatarUrl as string"
    class="oj-avatar oj-avatar--img"
    :class="shapeClass"
    :style="{ width: px + 'px', height: px + 'px' }"
    :alt="name || '头像'"
    loading="lazy"
  />
  <span
    v-else
    class="oj-avatar oj-avatar--text"
    :class="shapeClass"
    :style="{
      width: px + 'px',
      height: px + 'px',
      backgroundColor: colors.bg,
      color: colors.fg,
      fontSize: fontSize + 'px',
    }"
    :aria-label="name || '头像'"
  >{{ initial }}</span>
</template>

<style scoped>
.oj-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  overflow: hidden;
  box-sizing: border-box;
  border: 1px solid var(--oj-border);
  user-select: none;
}

.oj-avatar--img {
  object-fit: cover;
  background-color: var(--oj-card-bg);
}

.oj-avatar--text {
  font-family: var(--oj-font-serif);
  font-weight: 700;
  line-height: 1;
}

.is-circle {
  border-radius: 50%;
}

.is-square {
  border-radius: 3px;
}
</style>
