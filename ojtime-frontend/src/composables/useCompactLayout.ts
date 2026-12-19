import { onBeforeUnmount, ref } from 'vue'

/** Render one accessible list instead of mounting a hidden copy of a wide table. */
export function useCompactLayout(maxWidth = 820) {
  const media = window.matchMedia(`(max-width: ${maxWidth}px)`)
  const compact = ref(media.matches)
  const resize = (event: MediaQueryListEvent) => { compact.value = event.matches }
  media.addEventListener('change', resize)
  onBeforeUnmount(() => media.removeEventListener('change', resize))
  return compact
}
