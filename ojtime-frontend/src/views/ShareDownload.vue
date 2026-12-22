<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Download } from '@element-plus/icons-vue'
import { shareDownloadUrl, shareInfo } from '@/api/myfile'
import { formatDateTime } from '@/utils/format'
import type { SharePublicInfoVO } from '@/types/api'

/**
 * 分享下载页（136，公开；无需登录）。
 *
 * 路由 `/s/:token`（meta.public=true，守卫白名单放行）。
 * 展示文件名 / 大小 / 上传者 / 有效期 + 下载大按钮；失效（不存在/撤销/过期/文件已删）给友好提示。
 */

const route = useRoute()
const token = String(route.params.token || '')

const loading = ref(true)
const info = ref<SharePublicInfoVO | null>(null)
const error = ref('')

function formatSize(bytes: number | null | undefined): string {
  if (bytes == null) return '—'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

function doDownload() {
  window.location.href = shareDownloadUrl(token)
}

onMounted(async () => {
  if (!token) {
    error.value = '分享链接不存在或已失效'
    loading.value = false
    return
  }
  try {
    info.value = await shareInfo(token)
  } catch {
    error.value = '分享链接不存在或已失效'
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="share-page">
    <div class="share-card">
      <div class="brand">OJTime · 文件分享</div>

      <div v-if="loading" class="state">正在加载…</div>

      <div v-else-if="error" class="state error">
        <div class="state-icon">🔗</div>
        <div class="state-title">链接无效</div>
        <div class="state-desc">{{ error }}</div>
      </div>

      <div v-else-if="info" class="content">
        <div class="file-icon">📄</div>
        <div class="file-name">{{ info.fileName }}</div>
        <div class="meta">
          <span>{{ formatSize(info.sizeBytes) }}</span>
          <span class="dot">·</span>
          <span>{{ info.ext.toUpperCase() }}</span>
          <span class="dot">·</span>
          <span>由 <UserName :user-id="info.uploaderId" :name="info.uploaderName" fallback="用户" plain /> 分享</span>
        </div>
        <div class="meta sub">
          <span v-if="info.expireAt">有效期至 {{ formatDateTime(info.expireAt) }}</span>
          <span v-else>永久有效</span>
        </div>
        <el-button type="primary" size="large" :icon="Download" class="dl-btn" @click="doDownload">
          下载文件
        </el-button>
        <div class="tip">文件将以附件形式下载（application/octet-stream）。</div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.share-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: var(--oj-bg, #f5f6f8);
}

.share-card {
  width: 100%;
  max-width: 460px;
  padding: 32px 28px;
  background: var(--oj-card-bg, #fff);
  border: 1px solid var(--oj-border, #e4e7ed);
  border-radius: 10px;
  box-shadow: 0 6px 24px rgba(0, 0, 0, 0.06);
  text-align: center;
}

.brand {
  font-family: var(--oj-font-serif);
  font-size: 15px;
  font-weight: 700;
  color: var(--oj-text-muted, #909399);
  margin-bottom: 22px;
  letter-spacing: 0.5px;
}

.state {
  padding: 28px 0;
  color: var(--oj-text-secondary, #606266);
}

.state.error .state-icon {
  font-size: 40px;
  margin-bottom: 10px;
}

.state-title {
  font-size: 18px;
  font-weight: 700;
  color: var(--oj-text, #303133);
  margin-bottom: 6px;
}

.state-desc {
  font-size: 13px;
  color: var(--oj-text-muted, #909399);
}

.file-icon {
  font-size: 46px;
  margin-bottom: 10px;
}

.file-name {
  font-size: 18px;
  font-weight: 700;
  color: var(--oj-text, #303133);
  word-break: break-all;
  margin-bottom: 10px;
}

.meta {
  font-size: 13px;
  color: var(--oj-text-secondary, #606266);
  margin-bottom: 4px;
}

.meta.sub {
  color: var(--oj-text-muted, #909399);
}

.dot {
  margin: 0 6px;
}

.dl-btn {
  margin-top: 22px;
  width: 100%;
}

.tip {
  margin-top: 12px;
  font-size: 12px;
  color: var(--oj-text-muted, #909399);
}
</style>
