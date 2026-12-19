<script setup lang="ts">
import { defineAsyncComponent, onMounted, ref } from 'vue'
import { getPendingPopupAnnouncement, markAnnouncementPopupRead } from '@/api/announcement'
import type { AnnouncementVO } from '@/types/api'
import { useUserStore } from '@/stores/user'

const MarkdownView = defineAsyncComponent(() => import('@/components/MarkdownView.vue'))

/**
 * 公告进站弹窗（阶段176）。
 *
 * 登录用户进入站点后查询「待弹窗」公告（popup 且未过期且我未读），
 * 只弹最新一条；关闭即标记已读（后端按用户记录，跨设备一次）。
 */
const userStore = useUserStore()
const visible = ref(false)
const ann = ref<AnnouncementVO | null>(null)

async function check() {
  if (!userStore.isLoggedIn) return
  try {
    const data = await getPendingPopupAnnouncement()
    if (data && data.id) {
      ann.value = data
      visible.value = true
    }
  } catch {
    // 静默失败，不打扰用户
  }
}

async function onClose() {
  const id = ann.value?.id
  visible.value = false
  if (id != null) {
    try {
      await markAnnouncementPopupRead(id)
    } catch {
      /* ignore */
    }
  }
  ann.value = null
}

onMounted(() => {
  // 轻微延迟，避免与首屏渲染抢资源
  setTimeout(check, 600)
})
</script>

<template>
  <el-dialog
    v-model="visible"
    title="公告"
    width="640px"
    append-to-body
    :close-on-click-modal="false"
    class="announce-popup"
    @close="onClose"
  >
    <template #header>
      <div class="popup-head">
        <span class="popup-tag">公告</span>
        <span class="popup-title">{{ ann?.title }}</span>
      </div>
    </template>
    <div class="popup-body">
      <MarkdownView v-if="ann?.content" :content="ann.content" />
      <p v-else class="popup-empty">（无正文）</p>
    </div>
    <template #footer>
      <el-button type="primary" @click="visible = false">我知道了</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.popup-head {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.popup-tag {
  flex: 0 0 auto;
  font-size: 12px;
  color: #fff;
  background: var(--el-color-primary);
  border-radius: 3px;
  padding: 1px 6px;
}

.popup-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--oj-text, var(--el-text-color-primary));
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.popup-body {
  max-height: 60vh;
  overflow: auto;
  color: var(--oj-text-secondary, var(--el-text-color-regular));
}

.popup-empty {
  color: var(--oj-text-muted, #909399);
}
</style>
