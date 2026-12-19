<script setup lang="ts">
import RLink from '@/components/RLink.vue'
import { onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Edit, Plus, Clock } from '@element-plus/icons-vue'
import {
  adminListAnnouncements,
  deleteAnnouncement,
  getAnnouncement,
  getAnnouncementVersion,
  listAnnouncementVersions,
  rollbackAnnouncement,
} from '@/api/announcement'
import type { AnnouncementVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import type { VersionSource } from '@/utils/contentVersion'
import AnnouncementEditDialog from '@/components/admin/AnnouncementEditDialog.vue'
import ContentVersionDialog from '@/components/ContentVersionDialog.vue'
import { useListQuery } from '@/composables/useListQuery'

const route = useRoute()
const userStore = useUserStore()

const loading = ref(false)
const items = ref<AnnouncementVO[]>([])
const total = ref(0)

const { state } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
  },
})

async function load() {
  loading.value = true
  try {
    const data = await adminListAnnouncements({ page: state.page, size: state.size })
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

// ---------------------------------------------------------------------------
// 新建 / 编辑 dialog（提取到 AnnouncementEditDialog，供本页与公告详情页复用）
// ---------------------------------------------------------------------------

const editDialogRef = ref<InstanceType<typeof AnnouncementEditDialog> | null>(null)

function openCreate() {
  editDialogRef.value?.openCreate()
}

function openEdit(row: AnnouncementVO) {
  editDialogRef.value?.openEdit(row)
}

// ---- 历史版本 ----
const versionDialogRef = ref<InstanceType<typeof ContentVersionDialog> | null>(null)
const versionSource = ref<VersionSource | null>(null)

function openHistory(row: AnnouncementVO) {
  versionSource.value = {
    title: `公告「${row.title}」历史版本`,
    currentContent: row.content ?? '',
    canRollback: userStore.can('announcement.manage'),
    list: () => listAnnouncementVersions(row.id),
    one: (v) => getAnnouncementVersion(row.id, v),
    rollback: (v) => rollbackAnnouncement(row.id, v),
  }
  versionDialogRef.value?.open()
}

async function handleDelete(row: AnnouncementVO) {
  try {
    await ElMessageBox.confirm(`确定删除公告「${row.title}」吗？`, '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteAnnouncement(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

watch(() => route.query, load, { deep: true })

onMounted(async () => {
  load()
  // 兼容入口：?edit=<id> 直接打开该公告编辑弹窗
  const q = route.query.edit
  if (q != null && q !== '') {
    try {
      const d = await getAnnouncement(Number(q))
      openEdit(d)
    } catch {
      // 拉不到就普通进列表
    }
  }
})
</script>

<template>
  <div class="announcement-manage">
    <el-card shadow="never">
      <div class="toolbar">
        <span class="toolbar-hint">公告内容支持 Markdown；置顶权重越大越靠前。</span>
        <el-button
          v-if="userStore.can('announcement.manage')"
          type="primary"
          :icon="Plus"
          @click="openCreate"
        >新建公告</el-button>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="标题" min-width="240">
          <template #default="{ row }">
            <RLink :to="`/announcements/${row.id}`" class="admin-object-link" target="_blank" :class="{ 'title-highlight': row.highlight }">{{ row.title }}</RLink>
          </template>
        </el-table-column>
        <el-table-column label="高亮" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.highlight" size="small" type="warning" effect="light">高亮</el-tag>
            <span v-else class="cell-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="置顶" width="90" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.pin ?? 0 }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.published ? 'success' : 'info'" effect="plain">
              {{ row.published ? '已发布' : '隐藏' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="浏览" width="90" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.views }}</span>
          </template>
        </el-table-column>
        <el-table-column label="发布时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <!-- @vue-generic {AnnouncementVO} -->
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="userStore.can('announcement.manage')"
              size="small"
              :icon="Edit"
              @click="openEdit(row)"
            >编辑</el-button>
            <el-button size="small" :icon="Clock" @click="openHistory(row)">历史</el-button>
            <el-button
              v-if="userStore.can('announcement.manage')"
              size="small"
              type="danger"
              :icon="Delete"
              @click="handleDelete(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="state.page"
          v-model:page-size="state.size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="load"
          @size-change="load"
        />
      </div>
    </el-card>

    <!-- 新建 / 编辑 dialog -->
    <AnnouncementEditDialog ref="editDialogRef" @saved="load" />

    <!-- 历史版本 dialog -->
    <ContentVersionDialog ref="versionDialogRef" :source="versionSource" />
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  flex-wrap: wrap;
  gap: 8px;
}

.toolbar-hint {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.title-highlight {
  color: var(--oj-danger, #f56c6c);
  font-weight: 600;
}

.cell-muted {
  color: var(--oj-text-muted);
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
</style>
