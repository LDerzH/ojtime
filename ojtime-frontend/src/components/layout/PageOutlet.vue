<script setup lang="ts">
import { computed, onErrorCaptured, ref, watch } from 'vue'
import { RouterView, useRoute, useRouter } from 'vue-router'

const props = defineProps<{ depth: number }>()
const route = useRoute()
const router = useRouter()
const failed = ref(false)

const pageKey = computed(() => {
  const record = route.matched[props.depth]
  // 保留外层布局。独立页面按路径重建，查询参数变化仍复用页面。
  return props.depth === route.matched.length - 1 ? route.path : record?.path
})
const currentHref = computed(() => router.resolve(route.fullPath).href)

watch(pageKey, () => {
  failed.value = false
}, { flush: 'sync' })

onErrorCaptured((error, _instance, info) => {
  console.error('[router] page render failed:', route.path, info, error)
  failed.value = true
  return false
})
</script>

<template>
  <div v-if="failed" class="page-error" role="alert">
    <span>页面显示失败</span>
    <a :href="currentHref">重新打开</a>
  </div>
  <RouterView v-else :key="pageKey" />
</template>

<style scoped>
.page-error {
  margin: 16px;
  padding: 14px 16px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  color: var(--el-text-color-primary);
  background: var(--el-bg-color);
}

.page-error a {
  margin-inline-start: 12px;
  color: var(--el-color-primary);
}
</style>
