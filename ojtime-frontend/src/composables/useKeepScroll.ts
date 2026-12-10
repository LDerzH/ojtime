import { nextTick, onActivated, onDeactivated } from 'vue'
import { onBeforeRouteLeave, useRoute } from 'vue-router'

/** 滚动容器选择器（Layout.vue 里的 main 元素） */
const SCROLL_CONTAINER_SELECTOR = '.layout-main'

/** sessionStorage key 前缀 */
const STORAGE_PREFIX = 'oj:keep-scroll:'

/** 每个页面最多尝试恢复滚动的次数（等数据渲染） */
const MAX_RESTORE_TRIES = 20

/** 每次重试的间隔（毫秒），配合 rAF 最多约 1 秒 */
const RETRY_INTERVAL_MS = 50

/**
 * 列表页 KeepAlive 滚动位置保存 / 恢复。
 *
 * 用法：在需要缓存的列表页 setup 里直接调用 `useKeepScroll()` 即可。
 * - 离开页面时保存 `.layout-main` 的滚动位置到 sessionStorage
 * - 被 KeepAlive 激活（onActivated）时从 sessionStorage 恢复滚动位置
 *
 * key = 路由 path（不含 query），保证翻页/改筛选后仍是同一个 key
 * （与 Layout.vue 里 KeepAlive 的 :key="route.path" 保持一致）。
 *
 * 恢复时机：列表数据是异步加载的，刚激活时容器高度往往还没撑开，
 * 直接设 scrollTop 会被浏览器夹到 0。这里做「等高度够了再滚」的重试。
 */
export function useKeepScroll() {
  const route = useRoute()

  /** 当前是否处于「刚被激活、待恢复滚动」状态 */
  let pendingRestore = false

  /** 获取滚动容器 */
  function getContainer(): HTMLElement | null {
    return document.querySelector<HTMLElement>(SCROLL_CONTAINER_SELECTOR)
  }

  /** 保存当前滚动位置 */
  function saveScroll() {
    const container = getContainer()
    if (!container) return
    const key = STORAGE_PREFIX + route.path
    sessionStorage.setItem(key, String(container.scrollTop))
  }

  /** 恢复滚动位置：持续重试直到容器高度足够或次数用尽 */
  function restoreScroll() {
    const key = STORAGE_PREFIX + route.path
    const saved = sessionStorage.getItem(key)
    if (saved == null) return
    const target = Number(saved)
    if (Number.isNaN(target) || target <= 0) return

    pendingRestore = true
    let tries = 0

    const attempt = () => {
      if (!pendingRestore) return
      tries += 1
      const container = getContainer()
      if (!container) {
        if (tries < MAX_RESTORE_TRIES) setTimeout(attempt, RETRY_INTERVAL_MS)
        return
      }
      // 内容高度还不够滚到目标位置（数据未渲染完）→ 继续等
      const maxScrollable = container.scrollHeight - container.clientHeight
      if (maxScrollable < target - 1) {
        if (tries < MAX_RESTORE_TRIES) {
          setTimeout(attempt, RETRY_INTERVAL_MS)
        } else {
          // 等不到了（比如列表变短了）：滚到能滚的最大位置
          container.scrollTop = Math.max(0, maxScrollable)
          pendingRestore = false
        }
        return
      }
      container.scrollTop = target
      pendingRestore = false
    }

    void nextTick(() => {
      requestAnimationFrame(attempt)
    })
  }

  // 离开页面前保存滚动位置（组件被 KeepAlive 缓存时也会走这里）
  onBeforeRouteLeave((_to, _from, next) => {
    saveScroll()
    next()
  })

  // KeepAlive 激活时恢复滚动位置
  onActivated(() => {
    restoreScroll()
  })

  // 被 KeepAlive 切走时（进入详情页）：保存滚动位置，终止未完成的重试
  onDeactivated(() => {
    pendingRestore = false
    saveScroll()
  })
}

export default useKeepScroll
