<script setup lang="ts">
import ListPager from '@/components/ListPager.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Search, Refresh, Setting, Plus } from '@element-plus/icons-vue'
import { listContestBanners, listContests } from '@/api/contest'
import ContestBannerCarousel from '@/components/ContestBannerCarousel.vue'
import ContestEditDialog from '@/components/admin/ContestEditDialog.vue'
import type { ContestBannerVO, ContestListItemVO } from '@/types/api'
import type { TagType } from '@/utils/judge'
import { formatDateTime, contestRuleLabel } from '@/utils/format'
import RLink from '@/components/RLink.vue'
import { useUserStore } from '@/stores/user'
import { useListQuery } from '@/composables/useListQuery'

defineOptions({ name: 'ContestList' })


const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const pageKind = computed<'homework' | 'contest'>(() =>
  route.meta.kind === 'homework' ? 'homework' : 'contest',
)
const isHomework = computed(() => pageKind.value === 'homework')

const loading = ref(false)
const items = ref<ContestListItemVO[]>([])
const total = ref(0)
/** 顶部比赛横幅（未开始 / 进行中） */
const contestBanners = ref<ContestBannerVO[]>([])

async function loadBanners() {
  if (isHomework.value) {
    contestBanners.value = []
    return
  }
  try {
    contestBanners.value = await listContestBanners()
  } catch {
    // 横幅加载失败不影响列表
    contestBanners.value = []
  }
}

// URL 短名：page, size, status(状态), kw(关键字)
const { state, reset: resetQuery, pageSizes, fitPage } = useListQuery({
  pageSizes: [10, 20, 50],
  defaults: {
    page: 1,
    size: 20,
    status: '' as string,
    kw: '',
  },
  debounceKeys: ['kw'],
})

const statusOptions = [
  { value: 'upcoming', label: '未开始' },
  { value: 'running', label: '进行中' },
  { value: 'ended', label: '已结束' },
]

function contestStatusType(status: string): TagType {
  if (status === 'running') return 'success'
  if (status === 'upcoming') return 'primary'
  return 'info'
}

function contestStatusText(status: string): string {
  if (status === 'running') return '进行中'
  if (status === 'upcoming') return '未开始'
  if (status === 'ended') return '已结束'
  return status
}

let loadSequence = 0
async function load() {
  const request = ++loadSequence
  loading.value = true
  try {
    const data = await listContests({
      page: state.page,
      size: state.size,
      status: state.status || undefined,
      kind: pageKind.value,
      keyword: state.kw || undefined,
    })
    if (request !== loadSequence || !fitPage(data.total)) return
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    if (request === loadSequence) loading.value = false
  }
}

function handleSearch() {
  state.page = 1
  load()
}

function handleReset() {
  resetQuery()
}

const contestDialogRef = ref<InstanceType<typeof ContestEditDialog> | null>(null)

function goCreate() {
  contestDialogRef.value?.openCreate(pageKind.value)
}

function itemPath(row: { id: number; kind?: string }) {
  return row.kind === 'homework' ? `/homework/${row.id}` : `/contests/${row.id}`
}

function goDetail(row: ContestListItemVO) {
  router.push(itemPath(row))
}

watch(pageKind, () => {
  state.page = 1
  load()
  if (isHomework.value) {
    contestBanners.value = []
  } else {
    loadBanners()
  }
})

watch(() => route.query, (q, prev) => {
  if (q === prev) return
  load()
}, { deep: true })

onMounted(() => {
  load()
  if (!isHomework.value) loadBanners()
})
</script>

<template>
  <div class="contest-list">
    <div class="page-head">
      <div class="oj-eyebrow">{{ isHomework ? 'homework.tasks' : 'contest.live' }}</div>
      <div class="head-row">
        <h1 class="page-title">{{ isHomework ? '作业' : '比赛' }}</h1>
        <div class="head-actions">
          <el-button
            v-if="userStore.can('contest.create')"
            type="primary"
            :icon="Plus"
            @click="goCreate"
          >
            {{ isHomework ? '布置作业' : '创建比赛' }}
          </el-button>
          <RLink
            v-if="userStore.can('contest.create')"
            :to="isHomework ? '/admin/homework' : '/admin/contests'"
            class="header-nav-btn"
          >
            <el-icon><Setting /></el-icon>
            {{ isHomework ? '作业管理' : '比赛管理' }}
          </RLink>
        </div>
      </div>
    </div>

    <!-- 比赛横幅轮播：未开始 / 进行中（无比赛时自动隐藏） -->
    <ContestBannerCarousel v-if="!isHomework" :banners="contestBanners" />

    <el-card shadow="never">
      <div class="filter-bar">
        <el-input
          v-model="state.kw"
          placeholder="搜索标题"
          clearable
          class="filter-keyword"
          @keyup.enter="handleSearch"
        />
        <el-select v-model="state.status" placeholder="全部状态" clearable class="filter-select">
          <el-option v-for="o in statusOptions" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
        <el-button :icon="Refresh" @click="handleReset">重置</el-button>
      </div>

      <ListPager top v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="total" />
      <el-table v-loading="loading" :data="items" stripe @row-click="goDetail">
        <el-table-column label="标题" min-width="240">
          <template #default="{ row }">
            <RLink :to="`${row.kind === 'homework' ? '/homework' : '/contests'}/${row.id}`" class="ct-title" stop>
              {{ row.title }}
            </RLink>
          </template>
        </el-table-column>
        <el-table-column v-if="!isHomework" label="赛制" width="90" align="center">
          <template #default="{ row }">{{ contestRuleLabel(row.rule) }}</template>
        </el-table-column>
        <el-table-column label="开始时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.beginAt) }}</template>
        </el-table-column>
        <el-table-column label="结束时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.endAt) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="contestStatusType(row.status)">
              {{ contestStatusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="problemCount" label="题数" width="80" align="right" class-name="oj-num" />
        <el-table-column prop="participantCount" label="人数" width="80" align="right" class-name="oj-num" />
      </el-table>

      <ListPager v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="total" />
    </el-card>

    <!-- 就地创建比赛（复用比赛管理页弹窗） -->
    <ContestEditDialog ref="contestDialogRef" @saved="load" />
  </div>
</template>

<style scoped>
.ct-title {
  color: var(--el-color-primary);
}
.ct-title:hover {
  color: var(--el-color-primary-light-3);
  text-decoration: underline;
  text-underline-offset: 2px;
}
.filter-bar {
  display: flex;
  gap: 8px;
  margin-bottom: 16px;
  flex-wrap: wrap;
  align-items: center;
}

.page-head {
  margin-bottom: 20px;
}

.head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}

.header-nav-btn {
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
.header-nav-btn:hover {
  color: #fff;
  background-color: var(--el-color-primary);
  border-color: var(--el-color-primary);
  text-decoration: none;
}

.page-title {
  margin: 10px 0 0;
  font-size: 30px;
  font-weight: 700;
  color: var(--oj-text);
}

.filter-keyword {
  width: 260px;
}

.filter-select {
  width: 140px;
}


:deep(.el-table__row) {
  cursor: pointer;
}
</style>
