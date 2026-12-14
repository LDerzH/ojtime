<script setup lang="ts">
import { ref, shallowRef, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { myFileDownloadUrl, myFileReferenceUrl } from '@/api/myfile'
import { TOKEN_KEY } from '@/api/request'
import FilePreviewDialog, { type PreviewFile } from '@/components/myfile/FilePreviewDialog.vue'

const route = useRoute()
const file = shallowRef<PreviewFile | null>(null)
const visible = ref(false)
const loading = ref(true)
const error = ref('')
const bytes = shallowRef<Blob>()

async function loadBlob() {
  if (!bytes.value) throw new Error('文件尚未加载')
  return bytes.value
}

watch(() => route.params.id, async (value, _, onCleanup) => {
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  const id = Number(value)
  visible.value = false
  file.value = null
  bytes.value = undefined
  error.value = ''
  loading.value = true

  try {
    let response = await fetch(`/api/s/file/${id}`, { signal: controller.signal })
    const token = localStorage.getItem(TOKEN_KEY)
    if (!response.ok && token) {
      response = await fetch(myFileDownloadUrl(id), {
        headers: { Authorization: `Bearer ${token}` },
        signal: controller.signal,
      })
    }
    if (response.status === 401 || response.status === 403 || response.status === 404) {
      error.value = token ? '文件不存在或你没有访问权限' : '文件未公开，请登录有权限的账号后查看'
      return
    }
    if (!response.ok) throw new Error('文件读取失败')

    const disposition = response.headers.get('Content-Disposition') || ''
    const name = disposition.match(/filename\*=UTF-8''([^;]+)/i)?.[1]
    const fileName = name ? decodeURIComponent(name) : `file-${id}`
    const ext = fileName.match(/\.([^.]+)$/)?.[1] || ''
    const blob = await response.blob()
    if (controller.signal.aborted) return
    bytes.value = blob
    file.value = { id, fileName, ext, link: myFileReferenceUrl(id) }
    visible.value = true
  } catch {
    if (!controller.signal.aborted) error.value = '文件读取失败'
  } finally {
    if (!controller.signal.aborted) loading.value = false
  }
}, { immediate: true })
</script>

<template>
  <section v-loading="loading" style="min-height: 120px">
    <h1>{{ file?.fileName || '文件预览' }}</h1>
    <p v-if="error" role="alert">{{ error }}</p>
    <el-button v-if="file" type="primary" @click="visible = true">打开文件</el-button>
    <RouterLink v-if="error" :to="{ path: '/login', query: { redirect: route.fullPath } }">登录查看</RouterLink>
    <RouterLink v-else to="/my-files">我的文件</RouterLink>
    <FilePreviewDialog v-model="visible" :file="file" :blob-loader="loadBlob" :text-loader="async () => (await loadBlob()).text()" />
  </section>
</template>
