<script setup lang="ts">
import ListPager from '@/components/ListPager.vue'
import { onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CopyDocument, Delete, Edit, Plus, Refresh, View } from '@element-plus/icons-vue'
import { deletePaste, fullPasteUrl, listPastes } from '@/api/paste'
import { formatDateTime } from '@/utils/format'
import type { PasteListItemVO } from '@/types/api'
import RLink from '@/components/RLink.vue'
import { useListQuery } from '@/composables/useListQuery'

defineOptions({ name: 'PasteList' })


/**
 * 云剪贴板列表（157，仿洛谷 Luogu Paste）。
 *
 * 展示本人创建的剪贴板：查看 / 编辑 / 删除 / 复制链接；右上角「新建」。
 * 私有（private）仅本人可见；公开（public）任何人拿到链接即可访问。
 */

const route = useRoute()
const loading = ref(false)
const items = ref<PasteListItemVO[]>([])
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
    const data = await listPastes({ page: state.page, size: state.size })
    if (request !== loadSequence || !fitPage(data.total)) return
    items.value = data.items
    total.value = data.total
  } catch {
    // 提示由拦截器统一弹出
  } finally {
    if (request === loadSequence) loading.value = false
  }
}

async function handleDelete(row: PasteListItemVO) {
  try {
    await ElMessageBox.confirm(
      `确定删除「${row.title || row.shortId}」吗？删除后链接立即失效。`,
      '提示',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await deletePaste(row.shortId)
    ElMessage.success('已删除')
    // 删掉本页最后一条时回退一页
    if (items.value.length === 1 && state.page > 1) state.page -= 1
    await load()
  } catch {
    // 拦截器提示
  }
}

async function copyLink(row: PasteListItemVO) {
  const link = fullPasteUrl(row.shortId)
  try {
    await navigator.clipboard.writeText(link)
    ElMessage.success('链接已复制到剪贴板')
  } catch {
    ElMessage.warning('复制失败，请手动复制：' + link)
  }
}

watch(() => route.query, load, { deep: true })

onMounted(load)
</script>

<template>
  <div class="paste-list">
    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <div class="head-left">
            <span class="card-title">云剪贴板</span>
            <span class="card-desc">
              在线保存文本/Markdown，一键生成短链接分享。私有仅自己可见，公开则任何人拿到链接即可访问。
            </span>
          </div>
          <RLink to="/paste/new" class="nav-btn">
            <el-button type="primary" :icon="Plus">新建剪贴板</el-button>
          </RLink>
        </div>
      </template>

      <div class="toolbar">
        <el-button :icon="Refresh" @click="load">刷新</el-button>
      </div>

      <ListPager top v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="total" />
      <el-table v-loading="loading" :data="items" stripe class="paste-table">
        <el-table-column label="标题" min-width="220">
          <template #default="{ row }">
          <RLink :to="`/paste/${row.shortId}`" class="title-link">
              {{ row.title || '（无标题）' }}
            </RLink>
          </template>
        </el-table-column>
        <el-table-column label="可见性" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.visibility === 'public' ? 'success' : 'info'">
              {{ row.visibility === 'public' ? '公开' : '私有' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="短链" width="150">
          <template #default="{ row }">
            <span class="mono">/paste/{{ row.shortId }}</span>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="180">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="更新时间" width="180">
          <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
        </el-table-column>
        <!-- @vue-generic {PasteListItemVO} -->
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <RLink :to="`/paste/${row.shortId}`" class="op-link">
              <el-button size="small" type="primary" plain :icon="View">查看</el-button>
            </RLink>
            <RLink :to="`/paste/${row.shortId}?edit=1`" class="op-link">
              <el-button size="small" :icon="Edit" />
            </RLink>
            <el-button size="small" :icon="CopyDocument" @click="copyLink(row)">复制链接</el-button>
            <el-button size="small" type="danger" plain :icon="Delete" @click="handleDelete(row)" />
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="还没有剪贴板，点右上角「新建剪贴板」创建第一条吧" />
        </template>
      </el-table>

      <ListPager v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="total" />
    </el-card>
  </div>
</template>

<style scoped>
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.head-left {
  display: flex;
  align-items: baseline;
  gap: 12px;
  min-width: 0;
}

.card-title {
  font-size: 16px;
  font-weight: 600;
}

.card-desc {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.toolbar {
  margin-bottom: 12px;
}

.nav-btn {
  display: inline-flex;
  text-decoration: none;
}
.nav-btn :deep(.el-button) {
  margin: 0;
}

.title-link {
  font-weight: 500;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--el-color-primary);
}

.op-link {
  display: inline-flex;
  text-decoration: none;
  margin: 0 2px;
}
.op-link :deep(.el-button) {
  margin: 0;
}

.mono {
  font-family: var(--oj-font-mono);
  font-size: 13px;
  color: var(--oj-text-secondary);
}


@media (max-width: 600px) {
  .card-head {
    flex-direction: column;
    align-items: flex-start;
  }
  .card-desc {
    display: none;
  }
}
</style>
