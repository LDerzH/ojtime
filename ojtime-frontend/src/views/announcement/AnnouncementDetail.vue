<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Clock, Edit } from '@element-plus/icons-vue'
import {
  getAnnouncement,
  getAnnouncementVersion,
  listAnnouncementVersions,
  rollbackAnnouncement,
} from '@/api/announcement'
import AnnouncementEditDialog from '@/components/admin/AnnouncementEditDialog.vue'
import ContentVersionDialog from '@/components/ContentVersionDialog.vue'
import MarkdownView from '@/components/MarkdownView.vue'
import type { AnnouncementVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import type { VersionSource } from '@/utils/contentVersion'
import RLink from '@/components/RLink.vue'
import { useGoBack } from '@/composables/useGoBack'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const { goBack } = useGoBack('/announcements')

const loading = ref(false)
const item = ref<AnnouncementVO | null>(null)

/** 有公告管理权限才显示「编辑公告」 */
const canManageAnnouncement = computed(() => userStore.can('announcement.manage'))

async function load() {
  const id = Number(route.params.id)
  if (!Number.isInteger(id) || id <= 0) {
    router.replace('/announcements')
    return
  }
  loading.value = true
  try {
    item.value = await getAnnouncement(id)
  } catch {
    // 错误提示由 request 拦截器统一弹出；404 等情况由 catch 兜底
  } finally {
    loading.value = false
  }
}

/** 编辑本公告：原地打开公告编辑弹窗（复用公告管理页的 AnnouncementEditDialog） */
const announceDialogRef = ref<InstanceType<typeof AnnouncementEditDialog> | null>(null)
function goEditAnnouncement() {
  if (!item.value) return
  announceDialogRef.value?.openEdit(item.value)
}

// ---- 历史版本 ----
const versionDialogRef = ref<InstanceType<typeof ContentVersionDialog> | null>(null)
const versionSource = ref<VersionSource | null>(null)

function openHistory() {
  const cur = item.value
  if (!cur) return
  versionSource.value = {
    title: `公告「${cur.title}」历史版本`,
    currentContent: cur.content ?? '',
    canRollback: canManageAnnouncement.value,
    list: () => listAnnouncementVersions(cur.id),
    one: (v) => getAnnouncementVersion(cur.id, v),
    rollback: (v) => rollbackAnnouncement(cur.id, v),
  }
  versionDialogRef.value?.open()
}

onMounted(load)
</script>

<template>
  <div v-loading="loading" class="announcement-detail">
    <div class="detail-topbar">
      <el-button class="detail-back-btn" text :icon="ArrowLeft" @click="goBack">
        返回公告列表
      </el-button>
      <span v-if="canManageAnnouncement && item">
        <el-button :icon="Clock" @click="openHistory">历史版本</el-button>
        <el-button :icon="Edit" @click="goEditAnnouncement">
          编辑公告
        </el-button>
      </span>
    </div>

    <el-card v-if="item" shadow="never" class="detail-card">
      <div class="detail-head">
        <div class="badges">
          <el-tag v-if="item.pin > 0" size="small" type="danger" effect="dark">置顶</el-tag>
          <el-tag v-if="item.highlight" size="small" type="warning" effect="light">高亮</el-tag>
        </div>
        <h1 class="detail-title" :class="{ 'is-highlight': item.highlight && item.pin === 0 }">
          {{ item.title }}
        </h1>
        <div class="detail-meta">
          <span>发布于 {{ formatDateTime(item.createdAt) }}</span>
          <span v-if="item.updatedAt && item.updatedAt !== item.createdAt" class="meta-sep">
            · 更新于 {{ formatDateTime(item.updatedAt) }}
          </span>
          <span class="meta-sep">· {{ item.views }} 次浏览</span>
        </div>
      </div>

      <el-divider />

      <MarkdownView :content="item.content || ''" />
    </el-card>

    <el-card v-else-if="!loading" shadow="never" class="detail-card">
      <el-empty description="公告不存在或已下线" />
    </el-card>

    <!-- 就地编辑公告（复用公告管理页弹窗） -->
    <AnnouncementEditDialog ref="announceDialogRef" @saved="load" />

    <!-- 历史版本 -->
    <ContentVersionDialog ref="versionDialogRef" :source="versionSource" @rolled-back="load" />
  </div>
</template>

<style scoped>
.announcement-detail {
  max-width: 860px;
  margin: 0 auto;
}

.detail-back-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 8px;
  color: var(--el-text-color-primary);
  font-size: 14px;
  border-radius: 4px;
  transition: background-color 0.15s, color 0.15s;
  text-decoration: none;
}
.detail-back-btn:hover {
  background-color: var(--el-fill-color-light);
  color: var(--el-color-primary);
  text-decoration: none;
}

.detail-topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.detail-card {
  margin-top: 16px;
}

.detail-head {
  margin-bottom: 4px;
}

.badges {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;
}

.detail-title {
  margin: 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  font-weight: 700;
  line-height: 1.3;
  color: var(--oj-text);
}

.detail-title.is-highlight {
  color: var(--oj-danger, #f56c6c);
}

.detail-meta {
  margin-top: 12px;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.meta-sep {
  margin-left: 8px;
}
</style>
