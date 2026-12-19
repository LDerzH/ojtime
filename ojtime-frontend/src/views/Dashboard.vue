<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { listProblems } from '@/api/problem'
import TodayPanel from '@/components/dashboard/TodayPanel.vue'
import DashboardBanner from '@/components/dashboard/DashboardBanner.vue'
import { listContests } from '@/api/contest'
import { listTraining } from '@/api/training'
import { listAnnouncements } from '@/api/announcement'
import { getRanking } from '@/api/ranking'
import { getOjRating } from '@/api/rating'
import { listClazz } from '@/api/clazz'
import { listDiscussions, categoryLabel, categoryTag } from '@/api/discussion'
import CheckinHero from '@/components/CheckinHero.vue'
import Countdown from '@/components/Countdown.vue'
import HomeToolCard from '@/components/HomeToolCard.vue'
import UserName from '@/components/UserName.vue'
import RLink from '@/components/RLink.vue'
import { useSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'
import { rankDisplayName, formatDateTime } from '@/utils/format'
import { ratingTierColor } from '@/utils/ratingTier'
import type {
  AnnouncementVO,
  ClazzListItemVO,
  DiscussionListItemVO,
  RankingEntryVO,
  RankingType,
} from '@/types/api'

const router = useRouter()
const settingsStore = useSettingsStore()
const userStore = useUserStore()

const loading = ref(false)
const problemTotal = ref(0)
const contestTotal = ref(0)
const trainingTotal = ref(0)
const announcements = ref<AnnouncementVO[]>([])

/** 千分位展示大数字 */
function fmt(n: number): string {
  return n.toLocaleString('en-US')
}

/** 顶部一行问候（dashboard.subtitle，{username} 替换） */
const greeting = computed(() =>
  settingsStore.renderSubtitle(userStore.displayName || '同学'),
)

/**
 * 板块可见性（154）：已登录用户需具备对应权限点；未登录游客沿用原有公开规则（不拦）。
 * 用于首页「无权限板块直接隐藏、且不发起请求」，避免被后端 403 弹「无访问权限」。
 */
function canSee(perm: string): boolean {
  return !userStore.isLoggedIn || userStore.can(perm)
}


// 访客保留公开统计。登录后使用个人安排，避免为四个数字单独加载四个列表。
const stats = computed(() => [
  { key: 'problems', value: fmt(problemTotal.value), label: '题库', desc: '道题目待你挑战' },
  { key: 'contests', value: fmt(contestTotal.value), label: '比赛', desc: '场比赛与作业' },
  { key: 'training', value: fmt(trainingTotal.value), label: '题单', desc: '份循序渐进的题单' },
])

const entries = [
  { key: 'problems', eyebrow: 'problems.bank', title: '题库', desc: '浏览与提交编程题目', to: '/problems' },
  { key: 'contests', eyebrow: 'contest.arena', title: '比赛', desc: '参加比赛与作业', to: '/contests' },
]

function go(to: string) {
  router.push(to)
}

const pickingProblem = ref(false)

async function startPractice() {
  if (pickingProblem.value) return
  pickingProblem.value = true
  try {
    const firstPage = await listProblems({ page: 1, size: 1, isPublic: true })
    if (!firstPage.total) {
      ElMessage.info('题库暂无公开题目')
      return
    }
    const page = Math.floor(Math.random() * firstPage.total) + 1
    const result = page === 1 ? firstPage : await listProblems({ page, size: 1, isPublic: true })
    const problem = result.items[0] ?? firstPage.items[0]
    if (problem) await router.push(`/problems/${encodeURIComponent(problem.pid)}`)
  } catch {
    // 请求错误由 API 拦截器提示。
  } finally {
    pickingProblem.value = false
  }
}

// ---------------------------------------------------------------------------
// 排行榜：总 AC / 近 7 天 / 哇点，切换即重新拉取
// ---------------------------------------------------------------------------

/** 榜单切换项：value=接口 type，label=切换按钮文案，unit=数值单位 */
const rankingTabs: { key: RankingType; label: string; unit: string }[] = [
  { key: 'oj', label: '积分榜', unit: '分' },
  { key: 'ac', label: '总AC', unit: '题' },
  { key: 'active', label: '近7天', unit: '题' },
]

const rankingType = ref<RankingType>('oj')
const rankingRows = ref<RankingEntryVO[]>([])
const rankingLoading = ref(false)

/** 班级筛选：0 = 全部（全站榜），>0 = 该班内部榜 */
const RANK_ALL_CLAZZ = 0
const rankingClazzOptions = ref<ClazzListItemVO[]>([])
const rankingClazzId = ref<number>(RANK_ALL_CLAZZ)

const currentRankingTab = computed(
  () => rankingTabs.find((t) => t.key === rankingType.value) ?? rankingTabs[0],
)

const rankingScopeLabel = computed(() => {
  if (rankingClazzId.value === RANK_ALL_CLAZZ) return '全站'
  const c = rankingClazzOptions.value.find((x) => x.id === rankingClazzId.value)
  return c?.name ?? '班级'
})

let rankingRequest = 0
async function loadRanking() {
  const current = ++rankingRequest
  rankingLoading.value = true
  try {
    if (rankingType.value === 'oj') {
      // 积分榜走专用接口（/api/rating），可选班内
      const params: { limit: number; clazzId?: number } = { limit: 10 }
      if (rankingClazzId.value > 0) params.clazzId = rankingClazzId.value
      const rows = await getOjRating(params)
      if (current !== rankingRequest) return
      rankingRows.value = rows.map((r) => ({
        userId: r.userId,
        username: r.username,
        realname: r.realname,
        value: r.value,
        tier: r.tier ?? null,
      })) as RankingEntryVO[]
    } else {
      const params: { type: RankingType; limit: number; clazzId?: number } = {
        type: rankingType.value,
        limit: 10,
      }
      if (rankingClazzId.value > 0) params.clazzId = rankingClazzId.value
      const rows = await getRanking(params)
      if (current === rankingRequest) rankingRows.value = rows
    }
  } catch {
    // 错误提示由 request 拦截器统一弹出
    if (current === rankingRequest) rankingRows.value = []
  } finally {
    if (current === rankingRequest) rankingLoading.value = false
  }
}

/** 班级下拉选项；失败静默降级为仅「全部」 */
async function loadRankingClazzOptions() {
  try {
    const page = await listClazz({ page: 1, size: 100 })
    rankingClazzOptions.value = page.items
  } catch {
    rankingClazzOptions.value = []
  }
}

/** 切换榜单：保留旧数据直到新数据返回，避免内容高度塔缩闪动 */
function onRankingChange() {
  loadRanking()
}

/** 切换班级：清空旧数据并重新拉取 */
function onRankingClazzChange() {
  rankingRows.value = []
  loadRanking()
}

/** 前三名配色（金 / 银 / 铜） */
function rankClass(rank: number): string {
  if (rank === 1) return 'rank-gold'
  if (rank === 2) return 'rank-silver'
  if (rank === 3) return 'rank-bronze'
  return ''
}

// ---------------------------------------------------------------------------
// 讨论区：最新 5 帖
// ---------------------------------------------------------------------------

const discussions = ref<DiscussionListItemVO[]>([])
const discussLoading = ref(false)

async function loadDiscussions() {
  discussLoading.value = true
  try {
    const data = await listDiscussions({ page: 1, size: 5, pinnedFirst: false })
    discussions.value = data.items ?? []
  } catch {
    // 错误提示由 request 拦截器统一弹出
    discussions.value = []
  } finally {
    discussLoading.value = false
  }
}

function goDiscussion(id: number) {
  router.push(`/discussions/${id}`)
}

async function loadPublicTotals() {
  loading.value = true
  try {
    const params = { page: 1, size: 1 }
    await Promise.allSettled([
      listProblems(params).then(v => { problemTotal.value = v.total }),
      listContests(params).then(v => { contestTotal.value = v.total }),
      listTraining(params).then(v => { trainingTotal.value = v.total }),
    ])
  } finally {
    loading.value = false
  }
}

async function loadAnnouncements() {
  try {
    announcements.value = (await listAnnouncements({ page: 1, size: 5 })).items
  } catch {
    announcements.value = []
  }
}

onMounted(() => {
  settingsStore.load()
  if (!userStore.isLoggedIn) void loadPublicTotals()
  if (canSee('announcement.view')) void loadAnnouncements()
  // 154：排行榜按权限点拉取（无权限不请求，避免 403 弹窗）；游客沿用公开数据
  if (canSee('ranking.view')) {
    loadRanking()
    // 146：班级筛选需登录，游客态不拉取
    if (userStore.isLoggedIn) loadRankingClazzOptions()
  }
  // 146：讨论区需登录；154：还需 discuss.view（受限学生无此权限 → 不请求、不渲染）
  if (userStore.isLoggedIn && userStore.can('discuss.view')) {
    loadDiscussions()
  } else {
    discussions.value = []
    discussLoading.value = false
  }
})
</script>

<template>
  <div v-loading="loading" class="dashboard" :class="{ 'no-checkin': !canSee('checkin.use') }">
    <TodayPanel v-if="userStore.isLoggedIn" :key="userStore.userInfo?.id" :picking="pickingProblem" @practice="startPractice" />
    <DashboardBanner v-else>
      <div class="hero-inner">
        <div class="oj-eyebrow">{{ settingsStore.dashboardEyebrow }}</div>
        <h1 class="hero-title" v-html="settingsStore.dashboardTitle"></h1>
        <p class="hero-sub">{{ greeting }}</p>
        <div class="hero-actions">
          <el-button type="primary" size="large" :loading="pickingProblem" @click="startPractice">开始刷题</el-button>
          <el-button size="large" @click="go('/contests')">查看比赛</el-button>
          <RLink
            to="/login"
            class="el-button el-button--success el-button--large"
          >
            {{ settingsStore.allowRegister ? '登录 / 注册' : '登录' }}
          </RLink>
        </div>
      </div>
    </DashboardBanner>
    <CheckinHero v-if="canSee('checkin.use')" class="dash-checkin" />

    <div class="dash-left">
      <DashboardBanner v-if="userStore.isLoggedIn" />
      <section v-else class="entries">
        <RLink
          v-for="e in entries"
          :key="e.key"
          :to="e.to"
          class="entry-card"
        >
          <div class="oj-num entry-eyebrow">{{ e.eyebrow }}</div>
          <div class="entry-title">{{ e.title }}</div>
          <div class="entry-desc">{{ e.desc }}</div>
        </RLink>
      </section>

      <!-- 排行榜（154：无 ranking.view 直接隐藏） -->
      <section v-if="canSee('ranking.view')" class="recent-card">
        <div class="section-head">
          <div>
            <div class="oj-eyebrow">ranking.board</div>
            <h2 class="section-title">排行榜<span class="scope-tag">{{ rankingScopeLabel }}</span></h2>
          </div>
          <div class="head-tools">
            <el-select
              v-if="userStore.isLoggedIn"
              v-model="rankingClazzId"
              size="small"
              class="rank-clazz-select"
              @change="onRankingClazzChange"
            >
              <el-option label="全部" :value="RANK_ALL_CLAZZ" />
              <el-option v-for="c in rankingClazzOptions" :key="c.id" :label="c.name" :value="c.id" />
            </el-select>
            <el-radio-group v-model="rankingType" size="small" @change="onRankingChange">
              <el-radio-button v-for="t in rankingTabs" :key="t.key" :value="t.key">
                {{ t.label }}
              </el-radio-button>
            </el-radio-group>
            <RLink to="/ranking" class="more-link" stop>全部榜单 →</RLink>
          </div>
        </div>

        <div v-loading="rankingLoading" class="rank-body">
          <div v-if="rankingRows.length" class="rank-list">
            <div
              v-for="r in rankingRows"
              :key="r.userId"
              class="rank-row"
              @click="go('/user/' + r.userId)"
            >
              <span class="rank-no oj-num" :class="rankClass(r.rank)">{{ r.rank }}</span>
              <UserName class="rank-name" :user-id="r.userId" :name="rankDisplayName(r)" />
              <span
                class="rank-value oj-num"
                :style="rankingType === 'oj' ? { color: ratingTierColor(r.tier) } : undefined"
              >{{ r.value }}</span>
              <span class="rank-unit">{{ currentRankingTab.unit }}</span>
            </div>
          </div>
          <div v-else-if="!rankingLoading" class="dash-empty">
            <p class="dash-empty-title">暂无上榜数据</p>
            <p class="dash-empty-hint">去 AC 一道题，把自己写进榜单。</p>
          </div>
        </div>
      </section>

      <!-- 讨论区（146：需登录，游客态隐藏；154：无 discuss.view 直接隐藏） -->
      <section v-if="userStore.isLoggedIn && userStore.can('discuss.view')" class="recent-card">
        <div class="section-head">
          <div>
            <div class="oj-eyebrow">discuss.board</div>
            <h2 class="section-title">讨论区</h2>
          </div>
          <RLink to="/discussions" class="more-link" stop>全部讨论 →</RLink>
        </div>

        <div v-loading="discussLoading" class="discuss-body">
          <div
            v-for="d in discussions"
            :key="d.id"
            class="discuss-row"
            @click="goDiscussion(d.id)"
          >
            <el-tag size="small" :type="categoryTag(d.category)" effect="plain">
              {{ categoryLabel(d.category) }}
            </el-tag>
            <span class="discuss-title">{{ d.title }}</span>
            <span class="discuss-meta"><UserName :user-id="d.authorId" :name="d.authorName || '匿名'" plain /> · {{ formatDateTime(d.createdAt) }}</span>
            <span class="discuss-reply oj-num">{{ d.replyCount }} 回复</span>
          </div>
          <div v-if="!discussLoading && discussions.length === 0" class="dash-empty">
            <p class="dash-empty-title">还没有讨论</p>
            <p class="dash-empty-hint">去讨论区发起第一帖吧。</p>
          </div>
        </div>
      </section>

      <!-- 数据统计 -->
      <section v-if="!userStore.isLoggedIn" class="stats" :style="{ '--stat-cols': stats.length }">
        <div v-for="s in stats" :key="s.key" class="stat-card">
          <div class="stat-num oj-num">{{ s.value }}</div>
          <div class="stat-label">{{ s.label }}</div>
          <div class="stat-desc">{{ s.desc }}</div>
        </div>
      </section>
    </div>

    <!-- ============ 右 · 3 栏：签到 + 倒计时 ============ -->
    <aside class="dash-right">
      <div class="dash-right-inner">
        <Countdown />

        <!-- 公告（154：无 announcement.view 直接隐藏） -->
        <section v-if="announcements.length && canSee('announcement.view')" class="recent-card">
          <div class="section-head">
            <div>
              <div class="oj-eyebrow">notice.board</div>
              <h2 class="section-title">公告</h2>
            </div>
            <RLink to="/announcements" class="more-link" stop>全部 →</RLink>
          </div>

          <div class="announce-list">
            <div
              v-for="a in announcements"
              :key="a.id"
              class="announce-row"
              @click="go('/announcements/' + a.id)"
            >
              <span class="announce-title" :class="{ 'is-hl': a.highlight }">{{ a.title }}</span>
            </div>
          </div>
        </section>

        <!-- 工具（内容来自后台「系统管理 → 工具管理」） -->
        <HomeToolCard />
      </div>
    </aside>
  </div>
</template>

<style scoped>
/* ============ 两栏骨架 9 : 3 ============ */
.dashboard {
  display: grid;
  grid-template-columns: minmax(0, 9fr) minmax(0, 3fr);
  gap: 22px;
  align-items: start;
  max-width: 1240px;
  margin: 0 auto;
}

.dash-left {
  display: flex;
  flex-direction: column;
  gap: 24px;
  min-width: 0;
}

.dash-right {
  min-width: 0;
}

/* 顶部同一行：Hero 与签到卡等高（下边沿对齐） */
.dash-checkin {
  align-self: stretch;
}

/* 右栏整列（不再吸附跟随滚动，避免“浮窗”感） */
.dash-right-inner {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.no-checkin > :first-child { grid-column: 1 / -1; }
.hero-inner {
  position: relative;
  z-index: 1;
  max-width: 760px;
}

.hero-title {
  margin: 14px 0 0;
  font-family: var(--oj-font-serif);
  font-size: clamp(30px, 3.6vw, 48px);
  line-height: 1.15;
  font-weight: 700;
  letter-spacing: 1px;
  color: var(--oj-text);
}

.hero-sub {
  margin: 12px 0 0;
  font-size: 15px;
  line-height: 1.8;
  color: var(--oj-text-secondary);
}

.hero-actions a.el-button--success { color: var(--oj-card-bg); }
.hero-actions {
  margin-top: 20px;
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}

/* ---------- 数据统计 ---------- */
.stats {
  display: grid;
  /* 访客统计，窄屏按两列或单列显示。 */
  grid-template-columns: repeat(var(--stat-cols, 4), 1fr);
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  overflow: hidden;
  background-color: var(--oj-card-bg);
}

.stat-card {
  padding: 26px 28px;
  border-right: 1px solid var(--oj-border);
}

.stat-card:last-child {
  border-right: none;
}

.stat-num {
  font-size: 34px;
  font-weight: 700;
  line-height: 1;
  color: var(--oj-text);
  letter-spacing: 0.5px;
}

.stat-label {
  margin-top: 14px;
  font-size: 14px;
  font-weight: 600;
  color: var(--oj-text);
}

.stat-desc {
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

/* ---------- 快捷入口 ---------- */
.entries {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.entry-card {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  padding: 24px 26px;
  cursor: pointer;
  transition: border-color 0.15s, transform 0.15s;
}

.entry-card:hover {
  border-color: var(--oj-accent);
  transform: translateY(-2px);
}

.entry-eyebrow {
  font-size: 12px;
  letter-spacing: 2px;
  color: var(--oj-accent);
}

.entry-title {
  margin-top: 14px;
  font-family: var(--oj-font-serif);
  font-size: 22px;
  font-weight: 700;
  color: var(--oj-text);
}

.entry-desc {
  margin-top: 6px;
  font-size: 13px;
  color: var(--oj-text-muted);
}

/* ---------- 公告 ---------- */
.announce-list {
  margin-top: 4px;
}

.announce-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 0;
  border-bottom: 1px dashed var(--oj-border-dashed);
  cursor: pointer;
}

.announce-row:last-child {
  border-bottom: none;
}

.announce-title {
  flex: 1;
  min-width: 0;
  font-size: 14.5px;
  color: var(--oj-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.announce-title.is-hl {
  color: var(--oj-accent);
  font-weight: 600;
}

.announce-date {
  flex-shrink: 0;
  font-size: 12.5px;
  color: var(--oj-text-muted);
}

/* ---------- 板块卡片（排行榜 / 讨论区 / 公告共用） ---------- */
.recent-card {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  padding: 26px 28px;
}

.section-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  margin-bottom: 8px;
  flex-wrap: wrap;
  gap: 12px;
}

/* 排行榜右上：榜单切换 + 全部榜单入口 */
.head-tools {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.rank-clazz-select {
  width: 130px;
}

.scope-tag {
  display: inline-block;
  margin-left: 10px;
  padding: 1px 8px;
  border: 1px solid var(--oj-border);
  border-radius: 999px;
  font-family: var(--oj-font-sans, inherit);
  font-size: 12px;
  font-weight: 500;
  color: var(--oj-text-secondary);
  vertical-align: middle;
}

/* 文字型「查看全部 →」链接：匹配 el-button text primary 的视觉 */
.more-link {
  font-size: 14px;
  color: var(--oj-accent);
  text-decoration: none;
  white-space: nowrap;
}

.more-link:hover {
  text-decoration: underline;
}

/* 按钮内填充式链接：让 RLink 填满整个按钮区域，保证全按钮可右键 */
.btn-link-fill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  color: inherit;
  text-decoration: none;
}

.section-title {
  margin: 10px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 24px;
  font-weight: 700;
  color: var(--oj-text);
}

/* ---------- 排行榜 ---------- */
/* 固定最小高度，避免切换榜单时容器塔缩造成闪动 */
.rank-body { min-height: 130px; }

.rank-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 6px;
  border-bottom: 1px dashed var(--oj-border-dashed);
  cursor: pointer;
  transition: background-color 0.12s;
}

.rank-row:last-child {
  border-bottom: none;
}

.rank-row:hover {
  background-color: var(--el-fill-color-light);
}

.rank-no {
  flex-shrink: 0;
  width: 24px;
  text-align: center;
  font-weight: 700;
  color: var(--oj-text-secondary);
}

.rank-gold {
  color: #d4a017;
}

.rank-silver {
  color: #8c939d;
}

.rank-bronze {
  color: #b87333;
}

.rank-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--oj-text);
  font-weight: 500;
}

.rank-value {
  flex-shrink: 0;
  font-size: 15px;
  font-weight: 700;
  color: var(--oj-text);
}

.rank-unit {
  flex-shrink: 0;
  font-size: 12px;
  color: var(--oj-text-muted);
}

/* ---------- 讨论区 ---------- */
.discuss-body {
  min-height: 48px;
}

.discuss-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 11px 6px;
  border-bottom: 1px dashed var(--oj-border-dashed);
  cursor: pointer;
  transition: background-color 0.12s;
}

.discuss-row:last-child {
  border-bottom: none;
}

.discuss-row:hover {
  background-color: var(--el-fill-color-light);
}

.discuss-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--oj-text);
  font-size: 14px;
}

.discuss-meta {
  flex-shrink: 0;
  font-size: 12.5px;
  color: var(--oj-text-muted);
}

.discuss-reply {
  flex-shrink: 0;
  font-size: 12.5px;
  color: var(--oj-text-secondary);
}

/* ---------- 空态（排行榜 / 讨论区共用） ---------- */
.dash-empty {
  padding: 32px 0;
  text-align: center;
}

.dash-empty-title {
  margin: 0;
  font-family: var(--oj-font-serif);
  font-size: 18px;
  color: var(--oj-text-secondary);
}

.dash-empty-hint {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}

/* ---------- 响应式 ---------- */
/* ≤960px：降级为单列，签到 / 倒计时（右栏）顺排到主内容下方 */
@media (max-width: 960px) {
  .dashboard {
    grid-template-columns: minmax(0, 1fr);
    gap: 20px;
  }

  .dash-right-inner {
    position: static;
    top: auto;
  }

  .stats {
    grid-template-columns: repeat(2, 1fr);
  }

  /* 148：不依赖固定卡数 —— 右列（第 2/4/… 张）去右边框，末张去右边框；
     首行（前两张）加下分隔线；奇数张卡时末张跨满两列，避免右下留空。 */
  .stat-card:nth-child(2n) {
    border-right: none;
  }

  .stat-card:last-child {
    border-right: none;
  }

  .stat-card:last-child:nth-child(odd) {
    grid-column: 1 / -1;
  }

  .stat-card:nth-child(-n + 2) {
    border-bottom: 1px solid var(--oj-border);
  }

  .entries {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .recent-card { padding: 20px 15px; }
  .rank-body { min-height: 0; }
  .head-tools { row-gap: 12px; width: 100%; justify-content: space-between; }
  .head-tools .rank-clazz-select { flex: 1 1 96px; min-width: 90px; }
  .head-tools .more-link { margin-left: auto; }
  .hero-actions { gap: 8px; }
  .hero-actions :deep(.el-button) { margin-left: 0; padding-inline: 12px; }
  .stats {
    grid-template-columns: 1fr;
  }

  .stat-card {
    border-right: none;
    border-bottom: 1px solid var(--oj-border);
  }

  .stat-card:last-child {
    border-bottom: none;
  }
}
</style>
