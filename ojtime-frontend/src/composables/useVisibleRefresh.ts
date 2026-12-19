import { onBeforeUnmount, onMounted, watch } from 'vue'

/**
 * One background refresh at a time, with no timer in a hidden tab.
 * Returning to a page reconciles changes without waiting for the next interval.
 */
export function useVisibleRefresh(delay: () => number, refresh: () => Promise<void>) {
  let timer: ReturnType<typeof setTimeout> | undefined
  let mounted = false
  let running = false
  let lastStart = 0

  function schedule() {
    clearTimeout(timer)
    if (!mounted || running || document.hidden) return
    const interval = delay()
    if (interval > 0) timer = setTimeout(run, interval)
  }

  async function run() {
    if (!mounted || running || document.hidden || delay() <= 0) return
    clearTimeout(timer)
    running = true
    lastStart = Date.now()
    try {
      await refresh()
    } finally {
      running = false
      schedule()
    }
  }

  function resume() {
    if (!document.hidden && Date.now() - lastStart > 1500) void run()
    else schedule()
  }

  watch(delay, schedule)
  onMounted(() => {
    mounted = true
    schedule()
    document.addEventListener('visibilitychange', resume)
    window.addEventListener('focus', resume)
  })
  onBeforeUnmount(() => {
    mounted = false
    clearTimeout(timer)
    document.removeEventListener('visibilitychange', resume)
    window.removeEventListener('focus', resume)
  })
}
