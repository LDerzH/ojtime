import { useRouter } from 'vue-router'

/**
 * useGoBack — 统一返回按钮
 * 优先 router.back()；若无前站内历史（直接打开详情页），则 router.push(fallbackPath) 兜底。
 */
export function useGoBack(fallbackPath: string) {
  const router = useRouter()

  function goBack() {
    // 有历史记录（不是第一个页面）→ back
    if (window.history.length > 1) {
      router.back()
    } else {
      router.push(fallbackPath)
    }
  }

  return { goBack }
}

export default useGoBack
