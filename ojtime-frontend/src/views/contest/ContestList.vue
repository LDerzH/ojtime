<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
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

const loading = ref(false)
const items = ref<ContestListItemVO[]>([])
const total = ref(0)
/** 顶部比赛横幅（未开始 / 进行中） */
const contestBanners = ref<ContestBannerVO[]>([])

async function loadBanners() {
  try {
    contestBanners.value = await listContestBanners()
  } catch {
    // 横幅加载失败不影响列表
    contestBanners.value = []
  }
}

// URL 短名：page, size, status(状态), kw(关键字), kind(类型:contest/homework/all)
const { state, reset: resetQuery } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
    status: '' as string,
    kw: '',
    kind: 'all' as 'all' | 'contest' | 'homework',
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

function kindText(kind: string): string {
  return kind === 'homework' ? '作业' : '比赛'
}

async function load() {
  loading.value = true
  try {
    const data = await listContests({
      page: state.page,
      size: state.size,
      status: state.status || undefined,
      kind: state.kind === 'all' ? undefined : state.kind,
      keyword: state.kw || undefined,
    })
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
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
  contestDialogRef.value?.openCreate()
}

function goDetail(row: ContestListItemVO) {
  router.push(`/contests/${row.id}`)
}

watch(() => route.query, load, { deep: true })

onMounted(() => {
  load()
  loadBanners()
})
</script>

<template>
  <div class="contest-list">
    <div class="page-head">
      <div class="oj-eyebrow">contest.live</div>
      <div class="head-row">
        <h1 class="page-title">比赛</h1>
        <div class="head-actions">
          <el-button
            v-if="userStore.can('contest.create')"
            type="primary"
            :icon="Plus"
            @click="goCreate"
          >
            创建比赛
          </el-button>
          <RLink
            v-if="userStore.can('contest.create')"
            to="/admin/contests"
            class="header-nav-btn"
          >
            <el-icon><Setting /></el-icon>
            比赛管理
          </RLink>
        </div>
      </div>
    </div>

    <!-- 比赛横幅轮播：未开始 / 进行中（无比赛时自动隐藏） -->
    <ContestBannerCarousel :banners="contestBanners" />

    <el-card shadow="never">
      <div class="filter-bar">
        <el-radio-group v-model="state.kind" class="kind-tabs">
          <el-radio-button value="all">全部</el-radio-button>
          <el-radio-button value="contest">比赛</el-radio-button>
          <el-radio-button value="homework">作业</el-radio-button>
        </el-radio-group>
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

      <el-table v-loading="loading" :data="items" stripe @row-click="goDetail">
        <el-table-column label="标题" min-width="240">
          <template #default="{ row }">
            <RLink :to="`/contests/${row.id}`" class="ct-title" stop>
              {{ row.title }}
            </RLink>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.kind === 'homework' ? 'warning' : 'primary'" effect="plain">
              {{ kindText(row.kind) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="赛制" width="90" align="center">
          <template #default="{ row }">{{ row.kind === 'homework' ? '—' : contestRuleLabel(row.rule) }}</template>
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

      <div class="pager">
        <el-pagination
          v-model:current-page="state.page"
          v-model:page-size="state.size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="load"
          @size-change="handleSearch"
        />
      </div>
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

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

:deep(.el-table__row) {
  cursor: pointer;
}
</style>
