<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Search, Refresh, Setting, Plus, Filter } from '@element-plus/icons-vue'
import { listProblems, listTags } from '@/api/problem'
import type { ProblemListItemVO, ProblemTag } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { DIFFICULTY_LEVELS, difficultyTagStyle } from '@/utils/format'
import ProblemEditDialog from '@/components/admin/ProblemEditDialog.vue'
import MyStatusTag from '@/components/MyStatusTag.vue'
import RLink from '@/components/RLink.vue'
import { useListQuery } from '@/composables/useListQuery'
import { useCompactLayout } from '@/composables/useCompactLayout'
import CompactProblemList from '@/components/problem/CompactProblemList.vue'

defineOptions({ name: 'ProblemList' })


const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

/** 是否可查看员工级信息（即可见非公开题目） */
const canViewStaff = computed(() => userStore.can('problem.view.staff'))

const loading = ref(false)
const items = ref<ProblemListItemVO[]>([])
const total = ref(0)
const compact = useCompactLayout(960)
const filtersOpen = ref(false)
const filterCount = computed(() => state.diff.length + state.tag.length + Number(!!state.sort) + Number(!!state.hs))

// 列表状态：全部进 URL query
// URL 字段短名：page, size, kw(关键字), diff(难度数组), tag(标签数组), tm(标签匹配OR/AND), sort(排序), hs(隐藏状态)
const { state, reset: resetQuery } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
    kw: '',
    diff: [] as number[],
    tag: [] as number[],
    tm: 'OR' as 'OR' | 'AND',
    sort: '' as '' | 'latest',
    hs: '' as '' | 'hidden' | 'visible',
  },
  debounceKeys: ['kw'],
})

const tagOptions = ref<ProblemTag[]>([])
/** 当前选中的标签分类（仅前端筛选用，不传后端） */
const tagCategory = ref<string | undefined>(undefined)

/**
 * 标签按维度分组。维度顺序即展示顺序（与后端 TagCategories 一致）。
 * 「整体替换」后标签源为 OI 标签库：知识点 / 来源 / 题型 / 年份（难度不在此列）。
 */
const TAG_CATEGORY_ORDER: { value: string; label: string }[] = [
  { value: 'knowledge', label: '知识点' },
  { value: 'source', label: '来源 / 赛事' },
  { value: 'type', label: '题型' },
  { value: 'year', label: '年份' },
]

/** 分类下拉选项（只列实际有标签的分类） */
const categoryOptions = computed(() =>
  TAG_CATEGORY_ORDER.filter((c) => tagOptions.value.some((t) => t.category === c.value)).map(
    (c) => ({
      ...c,
      count: tagOptions.value.filter((t) => t.category === c.value).length,
    }),
  ),
)

/** 标签下拉选项：
 *  - 未选分类：列全部标签（可搜索、可跨类多选）
 *  - 选了分类：只列该类便于浏览，**已选的其他类标签不受影响**，仍可继续跨类累加
 *  - 已选标签始终保留在选项里（即使不在当前分类下），避免“选了看不见”
 */
const visibleTags = computed(() => {
  const base = tagCategory.value
    ? tagOptions.value.filter((t) => t.category === tagCategory.value)
    : tagOptions.value
  // 把已选但不在 base 中的标签补进来，保证多选回显完整
  const selectedSet = new Set(state.tag)
  const extra = tagOptions.value.filter((t) => selectedSet.has(t.id) && !base.some((b) => b.id === t.id))
  return extra.length ? [...base, ...extra] : base
})

/** 已选标签对象列表（第二行 chip 展示用，保持选中顺序） */
const selectedTagList = computed(() =>
  state.tag
    .map((id) => tagOptions.value.find((t) => t.id === id))
    .filter((t): t is ProblemTag => !!t),
)

/** 移除单个已选标签 */
function removeTag(id: number) {
  state.tag = state.tag.filter((x) => x !== id)
}

/** 清空已选标签 */
function clearTags() {
  state.tag = []
  state.tm = 'OR'
}

/**
 * 分类下拉仅作「快速定位器」：选中后标签下拉只列该类标签便于查找，
 * **不会清空已选标签**，允许跨分类自由多选。
 * 注：知识点维度选中父节点时，后端会自动命中其后代叶子题（见 ProblemService）。
 */

let requestNumber = 0
let lastQuery = ''
async function load(force = false) {
  const key = JSON.stringify(state)
  if (key === lastQuery && !force) return
  const request = ++requestNumber
  lastQuery = key
  loading.value = true
  try {
    const data = await listProblems({
      page: state.page,
      size: state.size,
      keyword: state.kw || undefined,
      difficulties: state.diff.length ? state.diff : undefined,
      tagIds: state.tag.length ? state.tag : undefined,
      tagMatch: state.tag.length ? state.tm : undefined,
      sort: state.sort || undefined,
      isPublic: canViewStaff.value && state.hs === 'hidden' ? false : canViewStaff.value && state.hs === 'visible' ? true : undefined,
    })
    if (request !== requestNumber) return
    items.value = data.items
    total.value = data.total
  } catch {
    if (request === requestNumber) lastQuery = ''
  } finally {
    if (request === requestNumber) loading.value = false
  }
}

/** 搜索：回到第一页再查询（state 变化会自动同步 URL 并触发加载） */
function handleSearch() {
  state.page = 1
  filtersOpen.value = false
  void load()
}

/** 重置筛选 */
function handleReset() {
  resetQuery()
  filtersOpen.value = false
  tagCategory.value = undefined
}

/**
 * 加载标签（登录用户即可，调用公开接口 /api/tags）。
 * 用于题库标签筛选；教师/管理员新建题目弹窗的标签选择也复用同一份数据。
 */
async function loadTags() {
  if (!userStore.isLoggedIn) return
  try {
    tagOptions.value = await listTags()
  } catch {
    // 加载失败忽略，标签筛选不展示
  }
}

// 登录状态可能在 Layout 挂载后才变化，这里监听登录状态补充加载标签
watch(
  () => userStore.isLoggedIn,
  (val) => {
    if (val) loadTags()
  },
)

// URL query 变化（前进/后退/筛选变更同步）→ 重新加载数据
watch(
  () => route.query,
  () => {
    load()
  },
  { deep: true },
)

// ---------------------------------------------------------------------------
// 新建题目 dialog（就地弹窗，复用题目管理页组件）
// ---------------------------------------------------------------------------

const editDialogRef = ref<InstanceType<typeof ProblemEditDialog> | null>(null)

function openCreate() {
  editDialogRef.value?.openCreate()
}

/** 胶囊进度条样式：宽度固定，背景按通过率线性渐变填充 */
function acPillStyle(row: ProblemListItemVO) {
  const total = row.submitCount ?? 0
  if (!total) {
    // 无提交：浅灰空轨
    return { background: 'var(--oj-border, #ebeef5)' }
  }
  const p = acPercent(row)
  const color = acColor(row)
  return {
    background: `linear-gradient(90deg, ${color} 0%, ${color} ${p}%, var(--oj-border, #ebeef5) ${p}%, var(--oj-border, #ebeef5) 100%)`,
  }
}

/** 通过率百分比（用于胶囊进度条）：0~100，无提交时 0 */
function acPercent(row: ProblemListItemVO): number {
  const total = row.submitCount ?? 0
  if (!total) return 0
  const ac = row.acCount ?? 0
  return Math.min(100, Math.round((ac / total) * 100))
}

/** 进度条配色：高通过率绿色、中等黄色、低红色 */
function acColor(row: ProblemListItemVO): string {
  if (!row.submitCount) return '#d0d3d9'
  const p = acPercent(row)
  if (p >= 60) return '#67c23a'
  if (p >= 25) return '#e6a23c'
  return '#f56c6c'
}

/** 跳转题面详情 */
function goDetail(row: ProblemListItemVO) {
  router.push(`/problems/${encodeURIComponent(row.pid)}`)
}

onMounted(() => {
  load()
  loadTags()
})
</script>

<template>
  <div class="problem-list" :class="{ compact }">
    <div class="page-head">
      <div class="oj-eyebrow">problems.bank</div>
      <div class="head-row">
        <h1 class="page-title">题库</h1>
        <div class="head-actions">
          <el-button
            v-if="userStore.can(['problem.create', 'problem.contribute.campus'])"
            type="primary"
            :icon="Plus"
            @click="openCreate"
          >
            创建题目
          </el-button>
          <RLink
            v-if="userStore.can(['problem.create', 'problem.contribute.campus'])"
            to="/admin/problems"
            class="header-nav-btn"
          >
            <el-icon><Setting /></el-icon>
            题目管理
          </RLink>
        </div>
      </div>
    </div>

    <el-card shadow="never">
      <div class="filter-bar">
        <!-- 第一行：搜索 / 难度 / 分类 / 标签 / 排序 / 隐藏状态 / 操作 -->
        <div class="filter-row" :class="{ folded: compact && !filtersOpen }">
          <el-input
            v-model="state.kw"
            :placeholder="compact ? '题号或题名' : '搜索标题 / 编号'" aria-label="题号或题名"
            clearable
            class="filter-keyword"
            @keyup.enter="handleSearch"
          >
            <template v-if="compact && !filtersOpen" #append>
              <el-button :icon="Search" aria-label="搜索题目" @click="handleSearch" />
            </template>
          </el-input>
          <el-button v-if="compact" :icon="Filter" :aria-expanded="filtersOpen" class="filter-toggle"
            :type="filterCount ? 'primary' : 'default'" plain @click="filtersOpen = !filtersOpen">
            {{ filtersOpen ? '收起' : '筛选' }}{{ filterCount ? ' · ' + filterCount : '' }}
          </el-button>
          <el-select
            v-model="state.diff"
            multiple
            collapse-tags
            collapse-tags-tooltip
            placeholder="全部难度"
            clearable
            class="filter-select"
          >
            <el-option
              v-for="d in DIFFICULTY_LEVELS"
              :key="d.value"
              :label="d.label"
              :value="d.value"
            />
          </el-select>
          <el-select
            v-if="tagOptions.length > 0"
            v-model="tagCategory"
            placeholder="按维度找标签"
            clearable
            class="filter-select"
          >
            <el-option
              v-for="c in categoryOptions"
              :key="c.value"
              :label="`${c.label}（${c.count}）`"
              :value="c.value"
            />
          </el-select>
          <el-select
            v-if="tagOptions.length > 0"
            v-model="state.tag"
            multiple
            filterable
            collapse-tags
            collapse-tags-tooltip
            placeholder="全部标签"
            class="filter-select filter-tags"
          >
            <el-option v-for="t in visibleTags" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
          <el-select v-model="state.sort" placeholder="默认排序" class="filter-select filter-sort">
            <el-option label="默认排序" value="" />
            <el-option label="最新题目" value="latest" />
          </el-select>
          <el-select
            v-if="canViewStaff"
            v-model="state.hs"
            placeholder="隐藏状态"
            clearable
            class="filter-select filter-sort"
          >
            <el-option label="全部" value="" />
            <el-option label="已隐藏" value="hidden" />
            <el-option label="未隐藏" value="visible" />
          </el-select>
          <div class="filter-actions">
            <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
            <el-button :icon="Refresh" @click="handleReset">重置</el-button>
          </div>
        </div>

        <!-- 第二行：已选标签（可逐个移除） + 匹配方式 -->
        <div v-if="selectedTagList.length" class="filter-row filter-selected">
          <span class="selected-label">已选：</span>
          <el-tag
            v-for="t in selectedTagList"
            :key="t.id"
            class="selected-tag"
            closable
            type="info"
            @close="removeTag(t.id)"
          >
            {{ t.name }}
          </el-tag>
          <el-radio-group
            v-if="selectedTagList.length > 1"
            v-model="state.tm"
            size="small"
            class="filter-match"
          >
            <el-radio-button label="OR">任一</el-radio-button>
            <el-radio-button label="AND">全部</el-radio-button>
          </el-radio-group>
          <el-button link type="primary" size="small" class="clear-tags" @click="clearTags">
            清空标签
          </el-button>
        </div>
      </div>

      <CompactProblemList v-if="compact" :staff="canViewStaff" :items="items" :total="total" :loading="loading" />
      <el-table v-else
        v-loading="loading"
        :data="items"
        stripe
        style="width: 100%"
        @row-click="goDetail"
      >
        <el-table-column width="72" align="center">
          <template #default="{ row }">
            <MyStatusTag :status="row.myStatus" :problem-id="row.id" :ppid="row.pid" :ptitle="row.title" />
          </template>
        </el-table-column>
        <el-table-column prop="pid" label="编号" width="110" class-name="oj-num" />
        <el-table-column label="题目" min-width="260">
          <template #default="{ row }">
            <RLink :to="`/problems/${encodeURIComponent(row.pid)}`" class="pl-title" stop>
              {{ row.title }}
            </RLink>
            <el-tag v-if="canViewStaff && !row.isPublic" size="small" type="info" effect="plain" class="tag-item">
              已隐藏
            </el-tag>
            <el-tag v-if="row.type === 'spj'" size="small" type="danger" effect="plain" class="tag-item">SPJ</el-tag>
            <el-tag v-else-if="row.type === 'interactive'" size="small" type="warning" effect="plain" class="tag-item">交互题</el-tag>
            <el-tag v-else-if="row.type === 'objective'" size="small" type="success" effect="plain" class="tag-item">客观题</el-tag>
            <el-tag v-else-if="row.type === 'answer'" size="small" type="primary" effect="plain" class="tag-item">提交答案</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="难度" width="90" align="center">
          <template #default="{ row }">
            <el-tag
              size="small"
              effect="dark"
              :style="difficultyTagStyle(row.difficulty)"
            >{{ row.difficulty }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="标签" min-width="160">
          <template #default="{ row }">
            <template v-if="row.tags && row.tags.length">
              <el-tag v-for="t in row.tags" :key="t" size="small" type="info" class="tag-item">
                {{ t }}
              </el-tag>
            </template>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {ProblemListItemVO} -->
        <el-table-column label="AC / 尝试" width="170">
          <template #default="{ row }">
            <!-- 胶囊内含文字：底色按通过率填充，填充色随通过率变化 -->
            <div class="ac-pill" :style="acPillStyle(row)">
              <span class="ac-pill-text">{{ row.acCount }} / {{ row.submitCount }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="上传者" width="130">
          <template #default="{ row }">
            <UserName v-if="row.ownerName" :user-id="row.ownerId" :name="row.ownerRealname || row.ownerName"
              class="owner-link" plain />
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="state.page"
          v-model:page-size="state.size"
          :total="total"
          :page-sizes="[10, 20, 50, 100]"
          :layout="compact ? 'prev, pager, next, sizes' : 'total, sizes, prev, pager, next, jumper'"
          :pager-count="compact ? 5 : 7"
          :size="compact ? 'small' : 'default'"
          @size-change="handleSearch"
        />
      </div>
    </el-card>

    <!-- 就地创建题目（复用题目管理页弹窗） -->
    <ProblemEditDialog ref="editDialogRef" :tag-options="tagOptions" @saved="load(true)" />
  </div>
</template>

<style scoped>
.filter-bar {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 16px;
}

.filter-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

/* 第二行：已选标签区，浅背景 + 上分隔线，层次清晰 */
.filter-selected {
  padding-top: 10px;
  border-top: 1px dashed var(--oj-border-dashed, #e4e7ed);
}

.selected-label {
  color: var(--oj-text-secondary, #909399);
  font-size: 13px;
  flex-shrink: 0;
}

.selected-tag {
  margin: 0;
}

.clear-tags {
  margin-left: auto;
  flex-shrink: 0;
}

.filter-keyword {
  width: 180px;
}

.filter-select {
  width: 118px;
}

.filter-tags {
  width: 170px;
}

.filter-sort {
  width: 104px;
}

.filter-match {
  flex-shrink: 0;
}

.filter-actions {
  display: flex;
  gap: 8px;
  margin-left: auto;
  flex-shrink: 0;
}

.tag-item {
  margin-right: 4px;
}

/* 题名链接：保持 Element Plus el-link primary 的观感 */
.pl-title {
  color: var(--el-color-primary);
}
.pl-title:hover {
  color: var(--el-color-primary-light-3);
  text-decoration: underline;
  text-underline-offset: 2px;
}

/* AC / 尝试 胶囊：文字居中、背景按通过率填充 */
.ac-pill {
  width: 100%;
  height: 22px;
  line-height: 22px;
  border-radius: 999px;
  text-align: center;
  font-family: var(--oj-font-mono, ui-monospace, monospace);
  font-size: 12.5px;
  color: var(--oj-text, #303133);
  /* 文字压在填充色上也要读得清 */
  text-shadow: 0 0 2px rgba(255, 255, 255, 0.55);
  transition: background 0.2s ease;
}

.ac-pill-text {
  position: relative;
  z-index: 1;
  padding: 0 8px;
  white-space: nowrap;
}

.owner-link {
  color: var(--oj-text-secondary, #606266);
  text-decoration: none;
}

.owner-link:hover {
  color: var(--oj-primary, #b5453a);
  text-decoration: underline;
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

.muted {
  color: var(--oj-text-muted);
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

:deep(.el-table__row) {
  cursor: pointer;
}
.compact :deep(.el-card__body) { padding: 14px; }
.compact .head-row { flex-wrap: wrap; gap: 10px; }
.compact .head-actions { flex-wrap: wrap; gap: 8px; }
.compact .page-title { margin-top: 4px; font-size: 26px; }
.compact .filter-bar { margin-bottom: 13px; }
.compact .filter-row { gap: 9px; }
.compact .filter-row:first-child { display: grid; grid-template-columns: minmax(0, 1fr) auto; }
.compact .filter-row:first-child:not(.folded) { grid-template-columns: repeat(2, minmax(0,1fr)); }
.compact .filter-keyword { width: 100%; min-width: 0; }
.compact .filter-bar :deep(.el-input__inner),
.compact .filter-bar :deep(.el-select__input) {
  min-width: 0;
  max-width: 100%;
}
.compact .filter-toggle { margin-left: 0; padding: 0 11px; }
.compact .filter-row:not(.folded) .filter-toggle { margin-right: 1px; }
.compact .filter-select { width: 100%; min-width: 0; }
.compact .filter-actions { grid-column: 1 / -1; margin: 0; }
.compact .filter-actions .el-button { flex: 1; margin: 0; }
.compact .folded .filter-select, .compact .folded .filter-actions { display: none; }
.compact .pager { justify-content: center; }
.compact .pager :deep(.el-pagination) { flex-wrap: wrap; justify-content: center; gap: 6px 0; max-width: 100%; }
.compact .pager :deep(.el-pagination__sizes) { margin: 0 5px; }
.compact .pager :deep(.el-pager li) { margin: 0; }
</style>
