<script setup lang="ts">
import { ref, watch } from 'vue'
import { getReportImage } from '@/api/report'

const props = defineProps<{ reportId: number; text: string | null; attachmentName?: string | null }>()
const previews = ref<{ key: string; url?: string }[]>([])
const loading = ref(false)

watch(() => [props.reportId, props.text, props.attachmentName] as const, async ([id, text, attachment], _, cleanup) => {
  let active = true
  const urls: string[] = []
  cleanup(() => {
    active = false
    urls.forEach(url => URL.revokeObjectURL(url))
  })
  const source = text ?? ''
  const sitePaths = /(?<![\w./:@-])(?:https?:\/\/(?:www\.)?ojtime\.com)?\/?api\/files\/([0-9]+)(?=[\s<>"')\],，。?#]|$)/gi
  const images = [...new Set(Array.from(source.matchAll(sitePaths), match => match[1]!))]
  const files = images.map(file => ({ key: file, fileId: file }))
  if (/\.(png|jpe?g|gif|webp|bmp|avif)$/i.test(attachment ?? '')) files.push({ key: 'attachment', fileId: '' })
  const external = [...new Set(Array.from(source.matchAll(/!\[[^\]]*\]\(\s*<?(https:\/\/[^\s<>)]+)>?/gi), match => match[1]!))]
    .filter(url => !/^https:\/\/(?:www\.)?ojtime\.com\/api\/(?:my-)?files\//i.test(url))
  previews.value = external.map(url => ({ key: url, url }))
  loading.value = files.length > 0
  const results = await Promise.all(files.map(async ({ key, fileId }) => {
    try {
      const blob = await getReportImage(id, fileId || undefined)
      if (!active || !blob.type.startsWith('image/')) return { key }
      const url = URL.createObjectURL(blob)
      urls.push(url)
      return { key, url }
    } catch {
      return { key }
    }
  }))
  if (!active) return
  previews.value = [...results, ...previews.value]
  loading.value = false
}, { immediate: true })
</script>

<template>
  <p v-if="loading">正在加载图片…</p>
  <section v-if="previews.length" class="report-images" aria-label="举报图片">
    <h3>图片预览</h3>
    <div v-for="preview in previews" :key="preview.key">
      <el-image v-if="preview.url" :src="preview.url" alt="举报内容中的图片"
        :preview-src-list="[preview.url]" referrerpolicy="no-referrer" fit="contain" preview-teleported>
        <template #error><span>图片加载失败</span></template>
      </el-image>
      <span v-else>图片无法预览</span>
    </div>
  </section>
</template>

<style scoped>
.report-images { display: grid; gap: 10px; margin-top: 14px; }
.report-images h3 { margin: 0; font-size: 14px; }
.report-images .el-image { max-width: 100%; max-height: 360px; cursor: zoom-in; }
.report-images :deep(img) { max-height: 360px; }
</style>
