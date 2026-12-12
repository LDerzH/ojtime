<script setup lang="ts">
import { ref } from 'vue'

interface PreviewContent {
  text: string | null
  attachmentName?: string | null
}

const props = withDefaults(defineProps<{
  title: string
  label?: string
  text?: string | null
  attachmentName?: string | null
  load?: () => Promise<PreviewContent>
}>(), { label: '查看原文' })

const visible = ref(false)
const loading = ref(false)
const failed = ref(false)
const content = ref<PreviewContent>()
let requestId = 0

async function show() {
  visible.value = true
  failed.value = false
  content.value = undefined
  if (!props.load) {
    content.value = { text: props.text ?? null, attachmentName: props.attachmentName }
    return
  }
  const id = ++requestId
  loading.value = true
  try {
    const result = await props.load()
    if (id === requestId) content.value = result
  } catch {
    if (id === requestId) failed.value = true
  } finally {
    if (id === requestId) loading.value = false
  }
}

function close() {
  requestId++
  loading.value = false
  content.value = undefined
}
</script>

<template>
  <el-button link type="primary" size="small" @click.stop="show">{{ label }}</el-button>
  <el-dialog v-model="visible" :title="title" width="min(720px, 94vw)" append-to-body @close="close">
    <div v-loading="loading" class="preview-body">
      <template v-if="failed">
        <p>原文加载失败。</p>
        <el-button size="small" @click="show">重试</el-button>
      </template>
      <template v-else-if="content">
        <pre v-if="content.text" class="preview-source">{{ content.text }}</pre>
        <p v-else class="preview-empty">暂无可查看的正文。</p>
        <p v-if="content.attachmentName">附件 {{ content.attachmentName }}</p>
        <slot :content="content" />
      </template>
    </div>
    <template #footer>
      <slot name="actions" />
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.preview-body { min-height: 48px; }
.preview-source {
  white-space: pre; overflow: auto; max-height: 60dvh; margin: 0; padding: 14px;
  border-radius: 8px; background: var(--el-fill-color-light); color: var(--oj-text);
  font: 13px/1.6 var(--oj-font-mono, monospace); tab-size: 4;
}
.preview-empty { margin: 0; color: var(--oj-text-secondary); }
</style>
