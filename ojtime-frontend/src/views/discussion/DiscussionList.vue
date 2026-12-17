<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ChatDotRound, EditPen, Search } from '@element-plus/icons-vue'
import {
  DISCUSSION_CATEGORIES,
  categoryLabel,
  categoryTag,
  listDiscussions,
} from '@/api/discussion'

defineOptions({ name: 'DiscussionList' })

import type { DiscussionCategory, DiscussionListItemVO } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { ElMessage } from 'element-plus'
import { toggleReaction } from '@/api/reaction'
import { formatDateTime } from '@/utils/format'
import UserName from '@/components/UserName.vue'
import RLink from '@/components/RLink.vue'
import DiscussionEditDialog from '@/components/discussion/DiscussionEditDialog.vue'
import { useListQuery } from '@/composables/useListQuery'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const canPost = computed(() => userStore.can('discuss.post'))

// ---- 筛选状态（全部进 URL） ----
// URL 短名：page, size, cat(分类), kw(关键字), pid(题目ID), cid(比赛ID)
type TabKey = 'all' | DiscussionCategory
const { state, reset: resetQuery } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
    cat: 'all' as TabKey,
    kw: '',
    pid: undefined as number | undefined, // 未设置 = undefined（空框不显示 0）
    cid: undefined as number | undefined, // 未设置 = undefined
    feat: false, // 只看精华（URL: feat=1）
  },
  debounceKeys: ['kw'],
})

/** 合法分类 key（用于 URL query 校验） */
const allCategoryKeys: TabKey[] = ['all', ...DISCUSSION_CATEGORIES.map((c) => c.value as TabKey)]

const categoryOptions = DISCUSSION_CATEGORIES

const loading = ref(false)
const items = ref<DiscussionListItemVO[]>([])
const total = ref(0)

async function load() {
  loading.value = true
  try {
    const data = await listDiscussions({
      page: state.page,
      size: state.size,
      category: state.cat === 'all' ? undefined : (state.cat as DiscussionCategory),
      problemId: state.pid > 0 ? state.pid : undefined,
      contestId: state.cid > 0 ? state.cid : undefined,
      keyword: state.kw.trim() || undefined,
      featured: state.feat ? true : undefined,
    })
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

function goDetail(row: DiscussionListItemVO) {
  router.push(`/discussions/${row.id}`)
}

async function toggleLike(row: DiscussionListItemVO) {
  if (!userStore.isLoggedIn) { ElMessage.warning('请先登录后再点赞'); return }
  try {
    const r = await toggleReaction('discussion', row.id)
    row.likedByMe = r.liked
    row.likeCount = r.count
  } catch { /* 拦截器提示 */ }
}

function onSearch() {
  state.page = 1
  load()
}

function toggleFeatured() {
  state.feat = !state.feat
  state.page = 1
}

function clearProblemFilter() {
  state.pid = undefined
}

function clearContestFilter() {
  state.cid = undefined
}

// ---- 发帖（提取为 DiscussionEditDialog，供本页与题目/比赛详情页复用） ----
const discDialogRef = ref<InstanceType<typeof DiscussionEditDialog> | null>(null)

function openCreate() {
  if (!canPost.value) return
  // 上下文带入：比赛筛选 → 比赛 + 默认复盘；题目筛选 → 题目 + 默认求助
  const cat =
    state.cat !== 'all' && allCategoryKeys.includes(state.cat as TabKey)
      ? (state.cat as DiscussionCategory)
      : undefined
  discDialogRef.value?.openCreate({
    contestId: state.cid > 0 ? state.cid : undefined,
    problemId: state.pid > 0 ? state.pid : undefined,
    category: cat,
  })
}

/** 讨论发布成功：跳转到新帖详情 */
function onCreated(id: number) {
  router.push(`/discussions/${id}`)
}

watch(() => route.query, load, { deep: true })

onMounted(async () => {
  await load()
  if (route.query.new === '1' && canPost.value) {
    openCreate()
  }
})
</script>

<template>
  <div class="discussion-list">
    <div class="page-head">
      <div class="oj-eyebrow">discuss.index</div>
      <div class="head-row">
        <h1 class="page-title">讨论</h1>
        <el-button v-if="canPost" type="primary" :icon="EditPen" @click="openCreate">
          发帖
        </el-button>
      </div>
      <p class="page-sub">提问求助 · 算法复盘 · 交流分享，互学共进</p>
    </div>

    <el-card shadow="never" class="main-card">
      <div class="filter-bar">
        <div class="cat-filter">
          <button
            class="cat-chip"
            :class="{ 'is-active': state.cat === 'all' }"
            type="button"
            @click="state.cat = 'all'"
          >
            全部
          </button>
          <button
            v-for="c in categoryOptions"
            :key="c.value"
            class="cat-chip"
            :class="{ 'is-active': state.cat === c.value }"
            type="button"
            @click="state.cat = c.value as TabKey"
          >
            {{ c.label }}
          </button>
          <span class="cat-sep" aria-hidden="true"></span>
          <button
            class="cat-chip feat-chip"
            :class="{ 'is-active': state.feat }"
            type="button"
            :aria-pressed="state.feat"
            @click="toggleFeatured"
          >
            只看精华
          </button>
        </div>
        <div class="search-box">
          <el-input
            v-model="state.kw"
            placeholder="搜索标题 / 内容"
            clearable
            :prefix-icon="Search"
            @keyup.enter="onSearch"
            @clear="onSearch"
          />
          <el-button @click="onSearch">搜索</el-button>
        </div>
      </div>

      <el-alert
        v-if="state.pid > 0"
        class="prob-alert"
        type="info"
        :closable="false"
        show-icon
        :title="`正在查看关联题目 #${state.pid} 的讨论`"
      >
        <template #default>
          <a class="prob-reset" @click="clearProblemFilter">清除题目筛选</a>
        </template>
      </el-alert>

      <el-alert
        v-if="state.cid > 0"
        class="prob-alert"
        type="info"
        :closable="false"
        show-icon
        :title="`正在查看比赛 #${state.cid} 的讨论`"
      >
        <template #default>
          <a class="prob-reset" @click="clearContestFilter">清除比赛筛选</a>
        </template>
      </el-alert>

      <div v-loading="loading" class="list">
        <div
          v-for="row in items"
          :key="row.id"
          class="discuss-row"
          @click="goDetail(row)"
        >
          <div class="row-main">
            <div class="row-flags">
              <el-tag v-if="row.pinned" size="small" type="danger" effect="dark">置顶</el-tag>
              <el-tag v-if="row.featured" size="small" type="warning" effect="light">精华</el-tag>
              <el-tag v-if="row.locked" size="small" type="info" effect="plain">已锁定</el-tag>
              <el-tag size="small" :type="categoryTag(row.category)" effect="plain">
                {{ categoryLabel(row.category) }}
              </el-tag>
              <el-tag
                v-if="row.problemId"
                size="small"
                type="info"
                effect="plain"
                class="link-tag"
              >
                <RLink
                  :to="row.problemPid ? `/problems/${row.problemPid}` : `/discussions?pid=${row.problemId}`"
                  stop
                >题目 {{ row.problemPid || '#' + row.problemId }}</RLink>
              </el-tag>
              <el-tag
                v-if="row.contestId"
                size="small"
                type="primary"
                effect="plain"
                class="link-tag"
              >
                <RLink :to="`/contests/${row.contestId}`" stop>比赛 · {{ row.contestTitle || '#' + row.contestId }}</RLink>
              </el-tag>
            </div>
            <div class="row-title"><RLink :to="`/discussions/${row.id}`">{{ row.title }}</RLink></div>
            <div class="row-meta">
              <UserName class="author" :user-id="row.authorId" :name="row.authorName" message />
              <span class="sep">·</span>
              <span>{{ formatDateTime(row.createdAt) }}</span>
            </div>
          </div>
          <div class="row-stats">
            <button
              class="like-btn"
              :class="{ liked: row.likedByMe }"
              type="button"
              title="点赞"
              @click.stop="toggleLike(row)"
            >
              <span class="like-ico">👍</span>
              <span class="oj-num">{{ row.likeCount ?? 0 }}</span>
            </button>
            <div class="stat">
              <el-icon><ChatDotRound /></el-icon>
              <span class="oj-num">{{ row.replyCount }}</span>
            </div>
            <div class="stat stat-muted">
              <span class="oj-num">{{ row.views }}</span>
              <span class="stat-label">浏览</span>
            </div>
          </div>
        </div>

        <div v-if="!loading && items.length === 0" class="empty">
          <p class="empty-title">{{ state.feat ? '还没有精华帖' : '还没有讨论' }}</p>
          <el-button v-if="canPost" type="primary" text @click="openCreate">
            来发第一帖 →
          </el-button>
        </div>
      </div>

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

    <!-- 发帖弹窗 -->
    <DiscussionEditDialog ref="discDialogRef" @created="onCreated" />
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

.page-sub {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.filter-bar {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 4px;
}

.filter-bar .tabs {
  flex: 1;
  min-width: 300px;
}

.cat-sep {
  width: 1px;
  height: 18px;
  background-color: var(--oj-border);
  margin: 0 2px;
  align-self: center;
}

/* 分类过滤：扁平一排（小圆角描边标签，贴合纸张风） */
.cat-filter {
  flex: 1;
  min-width: 300px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding-top: 2px;
}

.cat-chip {
  appearance: none;
  border: 1px solid var(--oj-border);
  background-color: transparent;
  color: var(--oj-text-secondary);
  font-size: 13px;
  line-height: 1;
  padding: 6px 12px;
  border-radius: 3px;
  cursor: pointer;
  transition: color 0.12s, border-color 0.12s, background-color 0.12s;
}

.cat-chip:hover {
  color: var(--oj-accent);
  border-color: var(--oj-accent);
}

.cat-chip.is-active {
  color: #fff;
  background-color: var(--oj-accent);
  border-color: var(--oj-accent);
}

.search-box {
  display: flex;
  gap: 8px;
  width: 320px;
  padding-top: 4px;
}

.prob-alert {
  margin: 12px 0;
}

.prob-reset {
  color: var(--oj-accent);
  text-decoration: none;
  cursor: pointer;
}

.link-tag {
  cursor: pointer;
}

.list {
  margin-top: 8px;
  min-height: 120px;
}

.discuss-row {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 14px 8px;
  border-bottom: 1px solid var(--oj-border);
  cursor: pointer;
  transition: background-color 0.12s;
}

.discuss-row:hover {
  background-color: var(--el-fill-color-light);
}

.row-main {
  flex: 1;
  min-width: 0;
}

.row-flags {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}

.row-title {
  font-size: 15.5px;
  font-weight: 600;
  color: var(--oj-text);
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.row-meta {
  margin-top: 6px;
  font-size: 12.5px;
  color: var(--oj-text-muted);
}

.row-meta .author {
  color: var(--oj-accent);
}

.row-meta .sep {
  margin: 0 6px;
}

.row-stats {
  display: flex;
  align-items: center;
  gap: 18px;
  flex-shrink: 0;
}

.like-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 10px;
  font-size: 13px;
  color: var(--oj-text-muted);
  background: var(--oj-bg);
  border: 1px solid var(--oj-border);
  border-radius: 14px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.like-btn:hover {
  border-color: var(--oj-accent);
  color: var(--oj-accent);
}

.like-btn.liked {
  color: #fff;
  background: var(--oj-accent);
  border-color: var(--oj-accent);
}

.like-ico {
  font-size: 14px;
  line-height: 1;
}

.stat {
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--oj-text-secondary);
  font-size: 13px;
  min-width: 44px;
  justify-content: center;
}

.stat-muted {
  flex-direction: column;
  gap: 0;
  line-height: 1.2;
}

.stat-label {
  font-size: 11px;
  color: var(--oj-text-muted);
}

.empty {
  padding: 48px 0;
  text-align: center;
}

.empty-title {
  margin: 0 0 8px;
  font-size: 15px;
  color: var(--oj-text-secondary);
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 768px) {
  .search-box {
    width: 100%;
  }
  .row-stats {
    display: none;
  }
}
</style>
