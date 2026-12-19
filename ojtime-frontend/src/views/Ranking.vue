<script setup lang="ts">
import CompactRankingRows from '@/components/ranking/CompactRankingRows.vue'
import { useCompactLayout } from '@/composables/useCompactLayout'
import { rankDisplayName } from '@/utils/format'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Refresh } from '@element-plus/icons-vue'
import { getRanking } from '@/api/ranking'
import { getOjRating } from '@/api/rating'
import { listClazz } from '@/api/clazz'
import { getUserBadges } from '@/api/badge'
import BadgeIcon from '@/components/BadgeIcon.vue'
import UserName from '@/components/UserName.vue'
import { ratingTierColor } from '@/utils/ratingTier'
import type { BadgeVO, ClazzListItemVO, RankingEntryVO, RankingType } from '@/types/api'

const compact = useCompactLayout()
const router = useRouter()

/** 榜单 Tab：key=type，label=标签，valueLabel=数值列名，unit=单位 */
const tabs: { key: RankingType; label: string; valueLabel: string; unit: string }[] = [
  { key: 'oj', label: '积分榜', valueLabel: 'OJ 积分', unit: '分' },
  { key: 'ac', label: 'AC 榜', valueLabel: 'AC 题数', unit: '题' },
  { key: 'active', label: '活跃榜', valueLabel: '近 7 天 AC', unit: '题' },
]

const activeType = ref<RankingType>('oj')
const rows = ref<RankingEntryVO[]>([])
const loading = ref(false)

/** 分页：后端按 offset 返回（名次从 offset+1 连续编号） */
const PAGE_SIZE = 50
const page = ref(1)
const hasMore = ref(false)

/** 班级筛选：0 = 全部（全站榜），>0 = 该班内部榜（班内重新排名） */
const ALL_CLAZZ = 0
const clazzOptions = ref<ClazzListItemVO[]>([])
const clazzLoading = ref(false)
const activeClazzId = ref<number>(ALL_CLAZZ)

/** 总页数：已翻到的页数 + （后面还有数据时再留一页） */
const totalPages = computed(() => page.value + (hasMore.value ? 1 : 0))

const currentTab = () => tabs.find((t) => t.key === activeType.value) ?? tabs[0]

/** 当前班级名（全站时为 null） */
const activeClazzName = computed(
  () => clazzOptions.value.find((c) => c.id === activeClazzId.value)?.name ?? null,
)

/** 当前榜单范围文案，如「初一A班 · AC 榜（班内）」或「全站 · AC 榜」 */
const scopeLabel = computed(() => {
  const tabLabel = currentTab().label
  return activeClazzId.value === ALL_CLAZZ
    ? `全站 · ${tabLabel}`
    : `${activeClazzName.value ?? '班级'} · ${tabLabel}（班内）`
})

/**
 * 拉取当前页。
 * 多取 1 条用于判断「还有下一页」（后端接口返回数组，没有 total）。
 */
async function load() {
  loading.value = true
  try {
    // 只在选定班级时带上 clazzId（不传 = 全站，与旧行为一致）
    const clazzId = activeClazzId.value > 0 ? activeClazzId.value : undefined
    const offset = (page.value - 1) * PAGE_SIZE
    const limit = PAGE_SIZE + 1
    let list: RankingEntryVO[]
    if (activeType.value === 'oj') {
      // 积分榜用独立接口（单值 OJ 积分）
      list = await getOjRating({ limit, offset, clazzId })
    } else {
      list = await getRanking({
        type: activeType.value as Exclude<RankingType, 'oj'>,
        limit,
        offset,
        clazzId,
      })
    }
    hasMore.value = list.length > PAGE_SIZE
    rows.value = hasMore.value ? list.slice(0, PAGE_SIZE) : list
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

/** 翻页（1-based）；超出范围时回滚 */
function onPageChange(p: number) {
  page.value = Math.max(1, p)
  void load()
}

/** 班级下拉选项（当前用户可见的班级；失败则静默降级为仅「全部」） */
async function loadClazzOptions() {
  clazzLoading.value = true
  try {
    const page = await listClazz({ page: 1, size: 100 })
    // 阶段206：过滤掉「只有老师、没有学生」的班级（排行榜不需要显示这类班级）
    clazzOptions.value = page.items.filter((c) => (c.studentCount ?? 0) > 0)
    // 如果当前选中的班级被过滤掉了，切回全部
    if (activeClazzId.value !== ALL_CLAZZ && !clazzOptions.value.find((c) => c.id === activeClazzId.value)) {
      activeClazzId.value = ALL_CLAZZ
    }
  } catch {
    clazzOptions.value = []
  } finally {
    clazzLoading.value = false
  }
}

function onTabChange() {
  rows.value = []
  page.value = 1
  load()
}

/** 切换班级：清空旧数据并重新拉取（名次由后端班内重排） */
function onClazzChange() {
  rows.value = []
  page.value = 1
  load()
}

// ---- 点用户查看徽章 ----
const badgeDialogVisible = ref(false)
const badgeDialogUser = ref<RankingEntryVO | null>(null)
const badgeDialogBadges = ref<BadgeVO[]>([])
const badgeLoading = ref(false)

async function openUserBadges(row: RankingEntryVO) {
  badgeDialogUser.value = row
  badgeDialogBadges.value = []
  badgeDialogVisible.value = true
  badgeLoading.value = true
  try {
    badgeDialogBadges.value = await getUserBadges(row.userId)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    badgeLoading.value = false
  }
}

/** 点击整行 → 跳转个人主页（徽章走「查看」按钮，避免重复） */
function goUserProfile(row: RankingEntryVO) {
  if (row?.userId) {
    router.push(`/user/${row.userId}`)
  }
}

onMounted(() => {
  loadClazzOptions()
  load()
})
</script>

<template>
  <div class="ranking-page">
    <div class="page-head">
      <div class="oj-eyebrow">ranking</div>
      <h1 class="page-title">排行榜</h1>
    </div>

    <el-card shadow="never" class="table-card">
      <el-tabs v-model="activeType" @tab-change="onTabChange">
        <el-tab-pane v-for="t in tabs" :key="t.key" :label="t.label" :name="t.key" />
      </el-tabs>

      <div class="table-actions">
        <span class="scope-hint">当前范围：<b>{{ scopeLabel }}</b></span>
        <el-select
          v-model="activeClazzId"
          size="small"
          class="clazz-select"
          :loading="clazzLoading"
          @change="onClazzChange"
        >
          <el-option label="全部（全站榜）" :value="ALL_CLAZZ" />
          <el-option
            v-for="c in clazzOptions"
            :key="c.id"
            :label="c.name"
            :value="c.id"
          />
        </el-select>
        <el-button :icon="Refresh" size="small" @click="onPageChange(page)">刷新</el-button>
      </div>

      <CompactRankingRows v-if="compact" v-loading="loading" :rows="rows" rank-label="排名" show-account>
        <template #result="{ row }">
          <strong :style="activeType === 'oj' ? { color: ratingTierColor(row.tier) } : {}">{{ row.value }}</strong>
          <span class="unit">{{ currentTab().unit }}</span>
          <small v-if="activeType === 'oj'">窗口 {{ row.windowProblemCount ?? '—' }} 题</small>
        </template>
        <template #detail="{ row }">
          <el-button class="compact-badges" link type="primary" @click="openUserBadges(row)">查看徽章</el-button>
        </template>
      </CompactRankingRows>
      <el-table v-else
        v-loading="loading"
        :data="rows"
        stripe
        class="rank-table"
        @row-click="goUserProfile"
      >
        <el-table-column label="排名" width="90" align="center">
          <template #default="{ row }">
            <span class="rank-num oj-num" :class="{ 'rank-top': row.rank <= 3 }">{{ row.rank }}</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {RankingEntryVO} -->
        <el-table-column label="用户" min-width="200">
          <template #default="{ row }">
            <div class="user-cell">
              <UserName class="user-name-line" :user-id="row.userId" :name="rankDisplayName(row)" />
              <span v-if="row.realname" class="user-username">@<UserName :user-id="row.userId" :name="row.username" plain /></span>
            </div>
          </template>
        </el-table-column>
        <el-table-column
          v-if="activeType === 'oj'"
          label="窗口题数"
          width="120"
          align="right"
        >
          <template #default="{ row }">
            <span class="oj-num">{{ row.windowProblemCount ?? '-' }}</span>
            <span class="unit">题</span>
          </template>
        </el-table-column>
        <el-table-column :label="currentTab().valueLabel" width="170" align="right">
          <template #default="{ row }">
            <template v-if="activeType === 'oj'">
              <span class="tier-dot" :style="{ backgroundColor: ratingTierColor(row.tier) }" />
              <span class="value oj-num" :style="{ color: ratingTierColor(row.tier) }">{{ row.value }}</span>
              <span class="unit">{{ currentTab().unit }}</span>
            </template>
            <template v-else>
              <span class="value oj-num">{{ row.value }}</span>
              <span class="unit">{{ currentTab().unit }}</span>
            </template>
          </template>
        </el-table-column>
        <!-- @vue-generic {RankingEntryVO} -->
        <el-table-column label="徽章" width="110" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click.stop="openUserBadges(row)">查看</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="!loading && rows.length === 0" class="empty">
        <p class="empty-title">
          {{ activeClazzId === ALL_CLAZZ ? '暂无上榜数据，快去 AC 一道题吧' : '该班级暂无上榜数据' }}
        </p>
      </div>

      <!-- 翻页：每页 50 名；最后一页不满时不出下一页 -->
      <div v-if="totalPages > 1" class="rank-pager">
        <el-pagination
          :current-page="page"
          :page-size="PAGE_SIZE"
          :total="totalPages * PAGE_SIZE"
          :layout="compact ? 'prev, pager, next' : 'prev, pager, next, jumper'"
          :pager-count="compact ? 5 : 7" :size="compact ? 'small' : 'default'"
          background
          hide-on-single-page
          @current-change="onPageChange"
        />
      </div>
    </el-card>

    <!-- 用户徽章弹层 -->
    <el-dialog v-model="badgeDialogVisible" width="520px" align-center>
      <template #header>
        <span class="dialog-title">
          <UserName v-if="badgeDialogUser" :user-id="badgeDialogUser.userId" :name="rankDisplayName(badgeDialogUser)" />
          的徽章
        </span>
      </template>

      <div v-loading="badgeLoading" class="badge-dialog-body">
        <div v-if="!badgeLoading && badgeDialogBadges.length === 0" class="empty">
          <p class="empty-title">TA 还没有获得任何徽章</p>
        </div>
        <div class="badge-grid">
          <div v-for="b in badgeDialogBadges" :key="b.key" class="badge-item obtained">
            <BadgeIcon
              :name="b.icon"
              :size="28"
              :bg-color="b.bgColor"
              :text-color="b.textColor"
              :font-size="b.fontSize"
              :bold="b.bold"
            />
            <div class="badge-name">{{ b.name }}</div>
            <span class="badge-display-chip">{{ (b.display || '').trim() || b.name }}</span>
            <div class="badge-desc">{{ b.description }}</div>
          </div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.rank-pager {
  display: flex;
  justify-content: center;
  padding: 16px 0 4px;
}

.page-head {
  margin-bottom: 20px;
}

.page-title {
  margin: 10px 0 0;
  font-size: 30px;
  font-weight: 700;
  color: var(--oj-text);
}

.table-card {
  margin-top: 4px;
}

.table-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.scope-hint {
  margin-right: auto;
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.scope-hint b {
  color: var(--oj-text);
  font-weight: 600;
}

.clazz-select {
  width: 170px;
}

.rank-table :deep(.el-table__row) {
  cursor: pointer;
}

.rank-num {
  font-weight: 700;
  color: var(--oj-text-secondary);
}

.rank-top {
  color: var(--oj-accent);
  font-size: 16px;
}

.user-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}

.user-name-line {
  color: var(--oj-text);
  font-weight: 500;
}

.user-username {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.value {
  font-weight: 700;
  color: var(--oj-text);
  font-size: 16px;
}

.tier-dot {
  display: inline-block;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  margin-right: 6px;
  vertical-align: middle;
}

.unit {
  margin-left: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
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

.dialog-title {
  font-weight: 600;
  color: var(--oj-text);
}

.badge-dialog-body {
  min-height: 80px;
}

.badge-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(130px, 1fr));
  gap: 12px;
}

.badge-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 16px 10px;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  text-align: center;
}

.badge-item.obtained {
  border-color: var(--oj-accent);
  background-color: var(--el-color-primary-light-9);
}

.badge-icon {
  font-size: 30px;
  line-height: 1;
}

.badge-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--oj-text);
  margin-top: 2px;
}

.badge-display-chip {
  display: inline-block;
  padding: 0 6px;
  border: 1px solid var(--oj-accent);
  border-radius: 999px;
  background-color: var(--el-color-primary-light-9);
  color: var(--oj-accent);
  font-size: 11px;
  line-height: 1.6;
  white-space: nowrap;
}

.badge-desc {
  font-size: 12px;
  color: var(--oj-text-muted);
}
@media (max-width: 820px) {
  .table-card :deep(.el-card__body) { padding: 14px; }
  .table-actions { justify-content: flex-start; margin-bottom: 18px; }
  .scope-hint { flex-basis: 100%; overflow-wrap: anywhere; }
  .clazz-select { flex: 1; min-width: 0; }
  .compact-badges { margin: 4px 0 0 3.2em; font-size: 12px; padding: 3px 0; }
  .rank-pager :deep(.el-pagination) { flex-wrap: wrap; justify-content: center; }
}
</style>
