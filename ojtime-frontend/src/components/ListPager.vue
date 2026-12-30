<script setup lang="ts">
import { useCompactLayout } from '@/composables/useCompactLayout'

const props = defineProps<{
  total: number
  top?: boolean
  sizes?: number[]
  approximate?: boolean
}>()
const page = defineModel<number>('page', { required: true })
const size = defineModel<number>('size', { required: true })
const compact = useCompactLayout(960)

function showStart() {
  if (!props.top) {
    document.querySelector('.layout-main .list-pager-top')?.scrollIntoView({ block: 'start' })
  }
}

function changePage(value: number) {
  if (value === page.value) return
  page.value = value
  showStart()
}

function changeSize(value: number) {
  if (value === size.value) return
  size.value = value
  page.value = 1
  showStart()
}
</script>

<template>
  <nav
    v-if="total > 0 && (total > size || sizes?.length)"
    class="list-pager"
    :class="top ? 'list-pager-top' : 'list-pager-bottom'"
    :aria-label="top ? '顶部分页' : '底部分页'"
  >
    <el-pagination
      :current-page="page"
      :page-size="size"
      :total="total"
      :page-sizes="sizes"
      :layout="[!compact && !approximate && 'total', !compact && sizes && 'sizes',
                'prev', 'pager', 'next', compact && sizes && 'sizes', !compact && 'jumper'].filter(Boolean).join(', ')"
      :pager-count="compact ? 5 : 7"
      :size="compact ? 'small' : 'default'"
      @update:current-page="changePage"
      @update:page-size="changeSize"
    />
  </nav>
</template>

<style scoped>
.list-pager {
  display: flex;
  justify-content: flex-end;
  scroll-margin-top: 12px;
}
.list-pager-top { margin: 4px 0 16px; }
.list-pager-bottom { margin-top: 16px; }
.list-pager :deep(.el-pagination) {
  max-width: 100%;
  flex-wrap: wrap;
  justify-content: center;
  row-gap: 6px;
}
@media (max-width: 960px) {
  .list-pager { justify-content: center; }
  .list-pager :deep(.el-pagination__sizes) { margin-inline: 5px; }
  .list-pager :deep(.el-pager li) { margin: 0; }
}
</style>
