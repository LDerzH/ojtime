<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'

/**
 * 路由链接（真 <a>）：渲染成原生 <a href>，使浏览器右键「在新标签页打开」、
 * 中键、Ctrl+点击等原生行为可用；同时左键单击仍走 SPA（router.push，不整页刷新）。
 *
 * 用法：<RLink to="/problems/100" class="...">题名</RLink>
 * - to 支持字符串路径或 { path, query } 对象
 * - 外部 http(s) 链接请直接用原生 <a>，本组件只处理站内路由
 */
const props = withDefaults(
  defineProps<{
    to: string | { path?: string; name?: string; query?: Record<string, unknown>; params?: Record<string, unknown> }
    /** 透传给 <a> 的 target，例如 _blank（一般无需，交给用户右键/中键） */
    target?: string
    /** 是否在点击时阻止冒泡（用于表格行等父级带点击的场景） */
    stop?: boolean
  }>(),
  { target: undefined, stop: false },
)

const router = useRouter()

/** 计算 href：站内路由统一用 resolve 得到完整路径（含 query）。 */
const href = computed(() => {
  try {
    const r = router.resolve(props.to as never)
    return r.href
  } catch {
    return '#'
  }
})

function onClick(e: MouseEvent) {
  if (props.stop) e.stopPropagation()
  // 让浏览器原生行为处理：新标签页/新窗口/下载（中键、Ctrl/Cmd/Shift/Alt 点击）
  if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0) {
    return
  }
  // 左键单击：阻止整页跳转，改走 SPA
  if (props.target && props.target.toLowerCase() !== '_self') return
  e.preventDefault()
  router.push(props.to as never)
}
</script>

<template>
  <a :href="href" :target="target" :rel="target?.toLowerCase() === '_blank' ? 'noopener' : undefined" class="r-link" @click="onClick"><slot /></a>
</template>

<style scoped>
.r-link {
  color: inherit;
  text-decoration: none;
  cursor: pointer;
}
</style>
