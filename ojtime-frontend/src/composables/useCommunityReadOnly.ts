import { computed, onMounted } from 'vue'
import { useFeaturesStore } from '@/stores/features'

export function useCommunityReadOnly() {
  const features = useFeaturesStore()

  // Recheck the class policy when entering a community page.
  onMounted(() => { void features.load(true) })

  return computed(() => !features.isEnabled('communityWrite'))
}
