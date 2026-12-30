<script setup lang="ts">
import ListPager from '@/components/ListPager.vue'
import { onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Setting } from '@element-plus/icons-vue'
import { listAnnouncements } from '@/api/announcement'
import type { AnnouncementVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import RLink from '@/components/RLink.vue'
import { useListQuery } from '@/composables/useListQuery'

defineOptions({ name: 'AnnouncementList' })


const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const loading = ref(false)
const items = ref<AnnouncementVO[]>([])
const total = ref(0)

const { state, pageSizes, fitPage } = useListQuery({
  pageSizes: [10, 20, 50],
  defaults: { page: 1, size: 20 },
})

let loadSequence = 0
async function load() {
  const request = ++loadSequence
  loading.value = true
  try {
    const data = await listAnnouncements({ page: state.page, size: state.size })
    if (request !== loadSequence || !fitPage(data.total)) return
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    if (request === loadSequence) loading.value = false
  }
}

function goDetail(row: AnnouncementVO) {
  router.push(`/announcements/${row.id}`)
}

watch(() => route.query, load, { deep: true })

onMounted(load)
</script>

<template>
  <div class="announcement-list">
    <div class="page-head">
      <div class="oj-eyebrow">announce.list</div>
      <div class="head-row">
        <h1 class="page-title">公告</h1>
        <RLink
          v-if="userStore.can('announcement.manage')"
          to="/admin/announcements"
          class="announce-manage-btn"
        >
          <el-icon><Setting /></el-icon>
          公告管理
        </RLink>
      </div>
    </div>

    <el-card shadow="never">
      <ListPager top v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="total" />
      <el-table
        v-loading="loading"
        :data="items"
        stripe
        @row-click="goDetail"
      >
        <el-table-column label="标识" width="110" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.pin > 0" size="small" type="danger" effect="dark">置顶</el-tag>
            <el-tag v-else-if="row.highlight" size="small" type="warning" effect="light">高亮</el-tag>
            <span v-else class="tag-empty">—</span>
          </template>
        </el-table-column>
        <el-table-column label="标题" min-width="360">
          <template #default="{ row }">
            <RLink
              :to="`/announcements/${row.id}`"
              :class="{ 'is-highlight': row.highlight && row.pin === 0 }"
              class="ann-title"
              stop
            >
              {{ row.title }}
            </RLink>
          </template>
        </el-table-column>
        <el-table-column label="浏览量" width="100" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.views }}</span>
          </template>
        </el-table-column>
        <el-table-column label="发布时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
      </el-table>

      <div v-if="!loading && items.length === 0" class="empty">
        <p class="empty-title">暂无公告</p>
      </div>

      <ListPager v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="total" />
    </el-card>
  </div>
</template>

<style scoped>
.page-head {
  margin-bottom: 20px;
}

.head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.page-title {
  margin: 10px 0 0;
  font-size: 30px;
  font-weight: 700;
  color: var(--oj-text);
}

.announce-manage-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 15px;
  font-size: 14px;
  color: var(--el-color-primary);
  background-color: transparent;
  border: 1px solid var(--el-color-primary);
  border-radius: 4px;
  transition: all 0.1s;
  text-decoration: none;
  white-space: nowrap;
}
.announce-manage-btn:hover {
  color: #fff;
  background-color: var(--el-color-primary);
  border-color: var(--el-color-primary);
  text-decoration: none;
}

.tag-empty {
  color: var(--oj-text-muted);
}

.is-highlight {
  font-weight: 600;
  color: var(--oj-danger, #f56c6c);
}
.ann-title {
  color: var(--el-color-primary);
}
.ann-title:hover {
  color: var(--el-color-primary-light-3);
  text-decoration: underline;
  text-underline-offset: 2px;
}

.empty {
  padding: 40px 0;
  text-align: center;
}

.empty-title {
  margin: 0;
  font-size: 15px;
  color: var(--oj-text-secondary);
}


:deep(.el-table__row) {
  cursor: pointer;
}
</style>
