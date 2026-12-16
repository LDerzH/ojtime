<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Edit, Refresh, View } from '@element-plus/icons-vue'
import { getUserProfile, getUserRecords } from '@/api/profile'
import { getMyRatingViolations, getOjRatingDetail } from '@/api/rating'
import { listBadges } from '@/api/badge'
import { MAX_DISPLAYED, useBadgeDisplay } from '@/composables/useBadgeDisplay'
import BadgeIcon from '@/components/BadgeIcon.vue'
import MarkdownView from '@/components/MarkdownView.vue'
import ProblemActivityHeatmap from '@/components/ProblemActivityHeatmap.vue'
import ProfileContestAwards from '@/components/ProfileContestAwards.vue'
import { useSettingsStore } from '@/stores/settings'
import StatusTag from '@/components/StatusTag.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import UserName from '@/components/UserName.vue'
import { useBadgeStore } from '@/stores/badges'
import { useUserStore } from '@/stores/user'
import RLink from '@/components/RLink.vue'
import { formatDateTime } from '@/utils/format'
import { ratingTierColor, ratingTierLabel } from '@/utils/ratingTier'
import type { BadgeVO, OjRatingDetailVO, RecordListItemVO, UserProfileVO, UserViolationVO } from '@/types/api'

/**
 * 个人主页 /user/:id（需登录，非自己也可看）。
 *
 * 共享身份卡片，签名与学习数据通过页签切换。学习数据在窄屏上使用单列布局。
 * 风格沿用站点纸张风 + 亮暗双主题。</p>
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const settingsStore = useSettingsStore()
const activeTab = computed({
  get: () => route.query.tab === 'activity' ? 'activity' : 'profile',
  set: (value: string) => {
    void router.replace({ query: { ...route.query, tab: value === 'activity' ? 'activity' : undefined } })
  },
})

const userId = computed(() => Number(route.params.id))
const badgeStore = useBadgeStore()
const isCheater = computed(() => badgeStore.cheaters[userId.value] > Date.now())

const loading = ref(false)
const notFound = ref(false)
const profile = ref<UserProfileVO | null>(null)

/** 全部徽章定义（用于展示未获得的置灰项） */
const allBadges = ref<BadgeVO[]>([])

const recordsLoading = ref(false)
const records = ref<RecordListItemVO[]>([])
const recordsTotal = ref(0)
/** 目标用户未公开提交记录（172）时置 true，展示占位提示 */
const recordsHidden = ref(false)
const RECENT_SIZE = 10

/** OJ 积分构成明细（144） */
const ojRating = ref<OjRatingDetailVO | null>(null)

/** 构成明细条形（相对于最高分项归一化） */
const ojBars = computed(() => {
  const d = ojRating.value
  if (!d) return []
  const base = Math.max(d.problemScore, d.contestScore, d.behaviorScore, 1)
  return [
    { label: '题目分', value: d.problemScore, pct: Math.round((d.problemScore / base) * 100), color: '#4a90d9' },
    { label: '比赛分', value: d.contestScore, pct: Math.round((d.contestScore / base) * 100), color: '#8e5ad9' },
    { label: '行为分', value: d.behaviorScore, pct: Math.round((d.behaviorScore / base) * 100), color: '#4a9e4b' },
  ]
})

const isSelf = computed(() => userStore.userInfo?.id === userId.value)

/** 172：是否具备查看他人提交的权限（教师/管理员） */
const canViewStaffRecords = computed(() => userStore.can('record.view.staff'))

/** 172：提交记录对当前访客是否可见（本人 / 教师管理员 / 目标用户公开） */
const recordsVisible = computed(
  () => isSelf.value || canViewStaffRecords.value || profile.value?.recordsPublic !== false,
)

/** 「最近提交 → 查看全部」跳转（172）：本人进我的提交；他人带 userId 进筛选页 */
const recordsMoreTo = computed(() =>
  isSelf.value
    ? '/records'
    : {
        path: '/records',
        query: {
          userId: String(profile.value?.id ?? ''),
          uname: profile.value?.username ?? '',
        },
      },
)

/** 「TA 的题解 → 查看全部」跳题解列表并按作者筛选（147）
 *  query.authorName 仅作兜底（列表展示名以本接口按可见性规则下发的 authorName 为准，见 SolutionList.load）；
 *  这里用用户名，避免真名进入 URL。 */
const solutionsMoreTo = computed(() => ({
  path: '/solutions',
  query: { authorId: String(profile.value?.id ?? ''), authorName: profile.value?.username ?? '' },
}))

/** 头像地址（来自个人主页接口；135；151 起更换头像改到「修改个人资料」页） */
const avatarUrl = computed(() => profile.value?.avatarUrl ?? null)

const displayName = computed(
  () => profile.value?.realname || profile.value?.username || '用户',
)

/** 该用户佩戴中徽章的 key 集合 */
const displayedKeys = computed(
  () => new Set((profile.value?.displayedBadges ?? []).map((b) => b.key)),
)

/** 徽章墙：
 *  - 看自己：以全量定义为骨架（未获得的置灰，方便看进度/佩戴）；
 *  - 看别人：只展示他「已获得」的徽章（不泄露未获得的置灰项）；
 * 兼容自定义样式徽章（后备补上定义缺失的已获得项）。 */
interface WallItem {
  key: string
  name: string
  description: string | null
  icon: string | null
  display: string | null
  bgColor: string | null
  textColor: string | null
  fontSize: number | null
  bold: boolean | null
  obtained: boolean
  displayed: boolean
}
const badgeWall = computed<WallItem[]>(() => {
  // 本人视角直接用 /api/badges 返回的本人 obtained / displayed
  // （152：佩戴交互后 setDisplayedBadges 返回最新定义，据此刷新）
  const fromDef = (b: BadgeVO): WallItem => ({
    key: b.key,
    name: b.name,
    description: b.description,
    icon: b.icon,
    display: b.display,
    bgColor: b.bgColor,
    textColor: b.textColor,
    fontSize: b.fontSize,
    bold: b.bold,
    obtained: b.obtained,
    displayed: b.displayed,
  })

  let defs: WallItem[]
  if (isSelf.value) {
    // 自己：全量（含未获得置灰）
    defs = allBadges.value.map(fromDef)
  } else {
    // 别人：只用其已获得的徽章（优先从定义里取样式，缺失则用手上的数据兜底）
    const byKey = new Map(allBadges.value.map((b) => [b.key, b]))
    defs = (profile.value?.badges ?? []).map((b) => {
      const def = byKey.get(b.key)
      return {
        key: b.key,
        name: b.name,
        description: b.description,
        icon: b.icon,
        display: b.display,
        bgColor: b.bgColor ?? def?.bgColor ?? null,
        textColor: b.textColor ?? def?.textColor ?? null,
        fontSize: b.fontSize ?? def?.fontSize ?? null,
        bold: b.bold ?? def?.bold ?? null,
        obtained: true,
        displayed: displayedKeys.value.has(b.key),
      }
    })
  }
  // 兜底：若接口定义缺失某枚已获得徽章，也补上
  for (const b of profile.value?.badges ?? []) {
    if (!defs.some((d) => d.key === b.key)) {
      defs.push({
        key: b.key,
        name: b.name,
        description: b.description,
        icon: b.icon,
        display: b.display,
        bgColor: b.bgColor,
        textColor: b.textColor,
        fontSize: b.fontSize,
        bold: b.bold,
        obtained: true,
        displayed: b.displayed,
      })
    }
  }
  // 佩戴中的排最前，其余按定义顺序
  return defs.sort((a, b) => Number(b.displayed) - Number(a.displayed))
})

const obtainedCount = computed(() => badgeWall.value.filter((b) => b.obtained).length)

/** 徽章 hover 提示：名称 · 描述 · 状态（149：状态文案收进 tooltip） */
function badgeTooltip(b: WallItem): string {
  const state = b.displayed ? '佩戴中' : b.obtained ? '已获得' : '未获得'
  const parts: string[] = [b.name]
  if (b.description) parts.push(b.description)
  parts.push(state)
  return parts.join(' · ')
}

// ---- 佩戴徽章（152：从哇点中心迁移到徽章墙）----
const { savingDisplay, toggleDisplayed } = useBadgeDisplay()

/** 点击徽章：本人视角可佩戴/取消佩戴（最多 MAX_DISPLAYED 枚），非本人只读。 */
async function onBadgeClick(b: WallItem) {
  if (!isSelf.value) return
  const def = allBadges.value.find((x) => x.key === b.key)
  if (!def) return
  const updated = await toggleDisplayed(def, allBadges.value)
  if (updated) allBadges.value = updated
}

async function loadProfile() {
  const id = userId.value
  if (!id || Number.isNaN(id)) {
    notFound.value = true
    return
  }
  loading.value = true
  notFound.value = false
  try {
    profile.value = await getUserProfile(id)
    if (recordsVisible.value) {
      recordsHidden.value = false
      loadRecords(id)
    } else {
      recordsHidden.value = true
      records.value = []
      recordsTotal.value = 0
    }
    void loadOjRating(id)
  } catch (e) {
    const err = e as { response?: { status?: number } }
    if (err?.response?.status === 404) {
      notFound.value = true
      profile.value = null
    }
    // 其余错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

async function loadRecords(id: number) {
  recordsLoading.value = true
  try {
    const data = await getUserRecords(id, { page: 1, size: RECENT_SIZE })
    records.value = data.items
    recordsTotal.value = data.total
  } catch {
    records.value = []
    recordsTotal.value = 0
  } finally {
    recordsLoading.value = false
  }
}

async function loadOjRating(id: number) {
  try {
    ojRating.value = await getOjRatingDetail(id)
  } catch {
    ojRating.value = null
  }
}

async function loadBadgeDefs() {
  try {
    allBadges.value = await listBadges()
  } catch {
    allBadges.value = []
  }
}

function goRecord(id: number) {
  router.push(`/records/${id}`)
}

function onRowClick(row: RecordListItemVO) {
  goRecord(row.id)
}

/** 「TA 的题解」→ 题解详情（147） */
function goSolution(id: number) {
  router.push(`/solutions/${id}`)
}

/** 「TA 的题解」→ 所属题目（147；按 problem.pid 跳转） */
function goProblemPid(pid: string | null) {
  if (pid) router.push(`/problems/${pid}`)
}

onMounted(() => {
  if (userStore.isLoggedIn && !userStore.userInfo) {
    void userStore.fetchMe().catch(() => {})
  }
  loadBadgeDefs()
  loadProfile()
})

const violationOpen = ref(false)
const violationLoading = ref(false)
const violationFailed = ref(false)
const violations = ref<UserViolationVO | null>(null)
const currentDeductions = computed(() => violations.value?.items.filter((item) => (item.currentPenalty ?? 0) > 0) ?? [])

async function showDeductions() {
  if (!isSelf.value || violationLoading.value) return
  violationOpen.value = true
  violationFailed.value = false
  violationLoading.value = true
  violations.value = null
  try {
    violations.value = await getMyRatingViolations()
  } catch {
    violationFailed.value = true
  } finally {
    violationLoading.value = false
  }
}

watch(isSelf, (self) => { if (!self) violationOpen.value = false })

watch(isCheater, (marked, previous) => {
  if (marked || !previous) return
  void loadProfile()
  void loadBadgeDefs()
})

watch(userId, () => {
  profile.value = null
  records.value = []
  recordsHidden.value = false
  ojRating.value = null
  loadProfile()
})
</script>

<template>
  <div class="user-profile">
    <el-skeleton v-if="loading" :rows="6" animated />

    <el-empty v-else-if="notFound" description="用户不存在或已注销" />

    <template v-else-if="profile">
      <!-- 头部：头像 + 名称（含佩戴徽章）+ meta 标签 + 操作 -->
      <div class="profile-head">
        <UserAvatar
          :avatar-url="avatarUrl"
          :name="displayName"
          :user-id="profile.id"
          :size="72"
        />
        <div class="head-main">
          <div class="name-line">
            <UserName
              class="profile-name"
              :user-id="profile.id"
              :name="displayName"
              message
            />
            <span v-if="isSelf" class="self-tag">我</span>
          </div>
          <div class="meta-chips">
            <span class="meta-chip mono">@<UserName :user-id="profile.id ?? userId" :name="profile.username" plain /></span>
            <span v-if="profile.realname" class="meta-chip">实名 · <UserName :user-id="profile.id ?? userId" :name="profile.realname" plain /></span>
            <span v-if="profile.school" class="meta-chip">{{ profile.school }}</span>
            <span v-if="profile.grade" class="meta-chip">{{ profile.grade }}</span>
            <span v-if="profile.permissionLevelHint" class="meta-chip role">
              {{ profile.permissionLevelHint }}
            </span>
            <span class="meta-chip muted">加入于 {{ formatDateTime(profile.createdAt) }}</span>
          </div>
        </div>
        <div class="head-actions">
          <RLink
            v-if="isSelf"
            to="/settings/profile"
            class="el-button el-button--primary"
          >
            <el-icon class="el-icon--left"><Edit /></el-icon>
            编辑资料
          </RLink>
          <el-button v-if="isSelf" @click="showDeductions">扣分说明</el-button>
          <el-button :icon="Refresh" @click="loadProfile">刷新</el-button>
        </div>
      </div>

      <el-dialog
        v-if="isSelf"
        v-model="violationOpen"
        title="OJ 积分扣分说明"
        width="min(780px, calc(100vw - 32px))"
        append-to-body
      >
        <div v-loading="violationLoading" style="min-height: 100px">
          <el-empty v-if="violationFailed" description="扣分明细加载失败" :image-size="64">
            <el-button @click="showDeductions">重试</el-button>
          </el-empty>
          <template v-else-if="violations">
            <el-empty v-if="!currentDeductions.length" description="目前没有生效的违规扣分" :image-size="64" />
            <template v-else>
              <p>按当前规则合计扣 {{ violations.totalCurrentPenalty }} 分，扣分会随时间衰减。</p>
              <el-table :data="currentDeductions" size="small">
                <el-table-column prop="reason" label="原因" min-width="150" />
                <el-table-column label="触发位置" min-width="180">
                  <template #default="{ row }">{{ row.triggerLocation || '来源未记录' }}</template>
                </el-table-column>
                <el-table-column label="发生时间" min-width="145">
                  <template #default="{ row }">{{ formatDateTime(row.eventTime) }}</template>
                </el-table-column>
                <el-table-column prop="currentPenalty" label="当前扣分" width="90" />
              </el-table>
            </template>
          </template>
        </div>
      </el-dialog>

      <el-tabs v-model="activeTab" class="profile-tabs">
        <el-tab-pane label="个人主页" name="profile">
          <div class="main-grid">
            <el-card shadow="never" class="section-card signature-card">
              <template #header>
                <span class="card-title">个人签名</span>
              </template>
              <div v-if="profile.signature" class="signature-line">
                <MarkdownView :content="profile.signature" />
              </div>
              <p v-else class="signature-empty">{{ isSelf ? '你还没有填写个人签名。' : '暂无个人签名。' }}</p>
            </el-card>
            <div class="col-side">
              <!-- 徽章墙 -->
              <el-card v-if="!isCheater" shadow="never" class="section-card">
                <template #header>
                  <div class="card-head">
                    <span class="card-title">徽章墙</span>
                    <span class="card-count">
                      已获得 <b class="oj-num">{{ obtainedCount }}</b> / {{ badgeWall.length }}
                    </span>
                  </div>
                  <p v-if="isSelf" class="badge-hint">
                    点击已获得的徽章佩戴到名字旁（最多 {{ MAX_DISPLAYED }} 枚，再次点击取消）
                  </p>
                </template>
                <div v-if="badgeWall.length === 0" class="empty">
                  <p class="empty-title">暂无可展示的徽章</p>
                </div>
                <div v-else class="badge-grid" v-loading="savingDisplay">
                  <el-tooltip
                    v-for="b in badgeWall"
                    :key="b.key"
                    :content="badgeTooltip(b)"
                    placement="top"
                  >
                    <div
                      class="badge-item"
                      :class="[
                        b.obtained ? 'obtained' : 'locked',
                        { displayed: b.displayed, clickable: isSelf, saving: savingDisplay },
                      ]"
                      @click="onBadgeClick(b)"
                    >
                      <!-- 佩戴中：右上角强调角标（149） -->
                      <span v-if="b.displayed" class="badge-corner" aria-hidden="true">✓</span>
                      <BadgeIcon
                        :name="b.icon"
                        :size="28"
                        :bg-color="b.bgColor"
                        :text-color="b.textColor"
                        :font-size="b.fontSize"
                        :bold="b.bold"
                      />
                      <div class="badge-name">{{ b.name }}</div>
                    </div>
                  </el-tooltip>
                </div>
              </el-card>

              <ProfileContestAwards
                v-if="settingsStore.moduleEnabled('contestAward.enabled')"
                :key="profile.id"
                :user-id="profile.id"
                :is-self="isSelf"
              />
            </div>
          </div>
        </el-tab-pane>
        <el-tab-pane label="学习数据" name="activity" lazy>
      <!-- 统计卡 -->
      <div class="stat-grid">
        <div class="stat-card">
          <div class="stat-label">AC 题数</div>
          <div class="stat-value oj-num">{{ profile.stats.acCount }}</div>
          <div class="stat-unit">题</div>
        </div>
        <div class="stat-card">
          <div class="stat-label">提交次数</div>
          <div class="stat-value oj-num">{{ profile.stats.submitCount }}</div>
          <div class="stat-unit">次</div>
        </div>
        <div class="stat-card">
          <div class="stat-label">通过率</div>
          <div class="stat-value oj-num">{{ (profile.stats.rate * 100).toFixed(1) }}</div>
          <div class="stat-unit">%</div>
        </div>
        <div class="stat-card">
          <div class="stat-label">AC 排名</div>
          <div class="stat-value oj-num">
            {{ profile.stats.acRank == null ? '—' : profile.stats.acRank }}
          </div>
          <div class="stat-unit">{{ profile.stats.acRank == null ? '未上榜' : '名' }}</div>
        </div>
      </div>

      <!-- 两栏：主内容 / 侧栏 -->
      <div class="main-grid" :class="{ 'main-grid--single': !ojRating?.enabled }">
        <!-- 左：主内容 -->
        <div class="col-main">
          <el-card v-if="profile.problemActivity" shadow="never" class="section-card">
            <template #header>
              <span class="card-title">做题热力图</span>
            </template>
            <ProblemActivityHeatmap :activity="profile.problemActivity" />
          </el-card>

          <!-- TA 的题解（147） -->
          <el-card shadow="never" class="section-card">
            <template #header>
              <div class="card-head">
                <span class="card-title">TA 的题解</span>
                <router-link
                  v-if="profile.solutionCount > 0"
                  :to="solutionsMoreTo"
                  class="card-more"
                >
                  查看全部 ({{ profile.solutionCount }})
                </router-link>
              </div>
            </template>
            <div v-if="profile.recentSolutions.length" class="sol-list">
              <div
                v-for="s in profile.recentSolutions"
                :key="s.id"
                class="sol-item"
                @click="goSolution(s.id)"
              >
                <div class="sol-title">{{ s.title || '（无标题）' }}</div>
                <div class="sol-meta">
                  <el-tag
                    v-if="s.problemPid || s.problemTitle"
                    size="small"
                    type="info"
                    effect="plain"
                    class="sol-prob"
                    @click.stop="goProblemPid(s.problemPid)"
                  >
                    {{ s.problemPid ? s.problemPid + ' ' : '' }}{{ s.problemTitle }}
                  </el-tag>
                  <span class="sol-time">{{ formatDateTime(s.createdAt) }}</span>
                  <span class="sol-views">
                    <el-icon><View /></el-icon>
                    <span class="oj-num">{{ s.viewCount ?? 0 }}</span>
                  </span>
                </div>
              </div>
            </div>
            <div v-else class="empty">
              <p class="empty-title">
                {{ isSelf ? '你还没有发布题解' : 'TA 还没有发布题解' }}
              </p>
              <router-link
                v-if="isSelf"
                :to="{ path: '/solutions', query: { new: '1' } }"
                class="card-more"
              >
                去写第一篇 →
              </router-link>
            </div>
          </el-card>

          <!-- 最近提交 -->
          <el-card shadow="never" class="section-card">
            <template #header>
              <div class="card-head">
                <span class="card-title">最近提交</span>
                <router-link
                  v-if="recordsVisible"
                  :to="recordsMoreTo"
                  class="card-more"
                >
                  查看全部
                </router-link>
              </div>
            </template>
            <el-table
              v-loading="recordsLoading"
              :data="records"
              stripe
              class="record-table"
              @row-click="onRowClick"
            >
              <el-table-column label="题目" min-width="240">
                <template #default="{ row }">
                  <span class="pid oj-num">{{ row.problemPid }}</span>
                  <span class="ptitle">{{ row.problemTitle }}</span>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="110" align="center">
                <template #default="{ row }">
                  <StatusTag :status="row.status" />
                </template>
              </el-table-column>
              <el-table-column label="语言" width="110">
                <template #default="{ row }">
                  <span class="lang">{{ row.language }}</span>
                </template>
              </el-table-column>
              <el-table-column label="时间" width="180">
                <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
              </el-table-column>
            </el-table>
            <div v-if="!recordsLoading && records.length === 0" class="empty">
              <p class="empty-title">{{ recordsHidden ? '该用户未公开提交记录' : '暂无提交记录' }}</p>
            </div>
            <div v-if="recordsTotal > records.length" class="more-hint">
              共 {{ recordsTotal }} 次提交，仅显示最近 {{ records.length }} 条
            </div>
          </el-card>
        </div>

        <!-- 右：侧栏 -->
        <div v-if="ojRating?.enabled" class="col-side">
          <!-- OJ 积分（144） -->
          <el-card
            shadow="never"
            class="section-card"
          >
            <template #header>
              <div class="card-head">
                <span class="card-title">OJ 积分</span>
                <span class="card-count">
                  近 <b class="oj-num">{{ ojRating.windowDays }}</b> 天 ·
                  <b class="oj-num">{{ ojRating.windowProblemCount }}</b> 题计入
                </span>
              </div>
            </template>
            <div class="oj-score-line">
              <span
                class="oj-score-value oj-num"
                :style="{ color: ratingTierColor(ojRating.tier) }"
              >{{ ojRating.displayValue }}</span>
              <span class="oj-score-unit">分</span>
              <span
                v-if="ratingTierLabel(ojRating.tier)"
                class="oj-tier-chip"
                :style="{ color: ratingTierColor(ojRating.tier), borderColor: ratingTierColor(ojRating.tier) }"
              >{{ ratingTierLabel(ojRating.tier) }}档</span>
              <span v-if="ojRating.percentile != null" class="oj-score-rank">
                全站前 {{ Math.max(0.1, ojRating.percentile).toFixed(1) }}%
              </span>
              <span class="oj-score-raw">（总分 {{ ojRating.totalScore.toFixed(1) }}）</span>
            </div>
            <div class="oj-bars">
              <div v-for="b in ojBars" :key="b.label" class="oj-bar-row">
                <span class="oj-bar-label">{{ b.label }}</span>
                <div class="oj-bar-track">
                  <div
                    class="oj-bar-fill"
                    :style="{ width: b.pct + '%', backgroundColor: b.color }"
                  />
                </div>
                <span class="oj-bar-value oj-num">{{ b.value.toFixed(0) }}</span>
              </div>
              <div v-if="ojRating.violationScore > 0" class="oj-bar-row">
                <span class="oj-bar-label">违规扣分</span>
                <div class="oj-bar-track" />
                <span class="oj-bar-value oj-num neg">−{{ ojRating.violationScore.toFixed(0) }}</span>
              </div>
            </div>
            <div v-if="ojRating.difficulties.length" class="oj-diff">
              <span
                v-for="dd in ojRating.difficulties"
                :key="String(dd.difficulty)"
                class="oj-diff-chip"
              >
                {{ dd.difficulty == null ? '未评定' : 'd' + dd.difficulty }} ×{{ dd.count }}
              </span>
            </div>
            <div class="oj-note">{{ ojRating.note }}</div>
          </el-card>
        </div>
      </div>
        </el-tab-pane>
      </el-tabs>
    </template>
  </div>
</template>

<style scoped>
.user-profile {
  min-height: 200px;
}

/* ===== 头部 ===== */
.profile-head {
  display: flex;
  align-items: flex-start;
  gap: 20px;
  padding: 24px 28px;
  background-color: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  margin-bottom: 16px;
}

.head-main {
  flex: 1;
  min-width: 0;
}

.name-line {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  min-height: 34px;
}

.profile-name {
  font-family: var(--oj-font-serif);
  font-size: 24px;
  font-weight: 700;
  color: var(--oj-text);
}

.self-tag {
  display: inline-block;
  padding: 0 8px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--oj-accent);
  border: 1px solid var(--oj-accent);
  border-radius: 999px;
  background-color: var(--el-color-primary-light-9);
}

/* meta 小标签：整齐排列，避免零散 */
.meta-chips {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 10px;
}

.meta-chip {
  display: inline-flex;
  align-items: center;
  padding: 1px 10px;
  font-size: 12.5px;
  line-height: 1.9;
  color: var(--oj-text-secondary);
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--el-fill-color-light);
}

.meta-chip.mono {
  font-family: var(--oj-font-mono);
  color: var(--oj-text-muted);
}

.meta-chip.role {
  color: var(--oj-accent);
  border-color: var(--oj-accent);
  background-color: var(--el-color-primary-light-9);
}

.meta-chip.muted {
  color: var(--oj-text-muted);
}

.profile-tabs :deep(.el-tabs__nav-wrap) {
  margin-bottom: 0;
}

.signature-card {
  min-width: 0;
}

.signature-empty {
  margin: 0;
  color: var(--oj-text-muted);
}

.signature-line {
  margin: 0;
  font-size: 13.5px;
  color: var(--oj-text-secondary);
  line-height: 1.7;
  word-break: break-word;
}

.signature-line :deep(.markdown-body) {
  font-size: 13.5px;
  color: var(--oj-text-secondary);
}

.signature-line :deep(.markdown-body > :first-child) {
  margin-top: 0;
}

.signature-line :deep(.markdown-body > :last-child) {
  margin-bottom: 0;
}

.head-actions {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  flex-wrap: wrap;
  max-width: 360px;
}

.head-actions :deep(.el-upload) {
  line-height: 1;
}

/* ===== 统计卡 ===== */
.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
  margin-bottom: 16px;
}

.stat-card {
  padding: 20px 24px;
  background-color: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 3px;
}

.stat-label {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.stat-value {
  margin-top: 6px;
  font-size: 34px;
  font-weight: 700;
  color: var(--oj-text);
  line-height: 1.1;
}

.stat-unit {
  margin-top: 2px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

/* ===== 两栏布局 ===== */
.main-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 360px;
  gap: 16px;
  align-items: start;
}

.main-grid.main-grid--single {
  grid-template-columns: minmax(0, 1fr);
}

.col-main,
.col-side {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

/* ===== 通用卡片 ===== */
.section-card {
  margin-bottom: 0;
}

/* 两栏内的卡片间距由 flex gap 控制，避免双重间距 */
.col-main > .section-card:last-child,
.col-side > .section-card:last-child {
  margin-bottom: 0;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.card-title {
  font-weight: 600;
  color: var(--oj-text);
}

.card-count {
  font-size: 13px;
  color: var(--oj-text-muted);
  white-space: nowrap;
}

.card-more {
  font-size: 13px;
  color: var(--oj-accent);
  text-decoration: none;
  white-space: nowrap;
}

.card-more:hover {
  text-decoration: underline;
}

/* ===== TA 的题解（147） ===== */
.sol-list {
  display: flex;
  flex-direction: column;
}

.sol-item {
  padding: 12px 4px;
  border-bottom: 1px solid var(--oj-border);
  cursor: pointer;
  transition: background-color 0.12s;
}

.sol-item:last-child {
  border-bottom: none;
}

.sol-item:hover {
  background-color: var(--el-fill-color-light);
}

.sol-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--oj-text);
  line-height: 1.45;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.sol-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 6px;
  font-size: 12.5px;
  color: var(--oj-text-muted);
}

.sol-prob {
  cursor: pointer;
  max-width: 100%;
}

.sol-time {
  color: var(--oj-text-muted);
}

.sol-views {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--oj-text-secondary);
}

/* ===== 徽章墙（149：紧凑网格，仅图标 + 名称两行，状态用视觉区别） ===== */
.badge-grid {
  display: grid;
  /* 侧栏卡片内容宽 ~310px：80px 下限 → 每排 3 列，格子更宽、徽章名更清晰 */
  grid-template-columns: repeat(auto-fill, minmax(80px, 1fr));
  gap: 10px;
}

.badge-item {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  min-height: 64px;
  padding: 10px 6px;
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  background-color: var(--oj-card-bg);
  text-align: center;
  overflow: hidden;
  transition: border-color 0.15s, box-shadow 0.15s;
}

/* 已获得：正常描边 + 主题浅底 */
.badge-item.obtained {
  border-color: var(--oj-accent);
  background-color: var(--el-color-primary-light-9);
}

/* 未获得：置灰 + 降低不透明度 */
.badge-item.locked {
  opacity: 0.45;
  filter: grayscale(1);
}

/* 佩戴中：accent 描边 + 内阴影强调（另配右上角标） */
.badge-item.displayed {
  box-shadow: 0 0 0 1px var(--oj-accent) inset;
}

/* 本人视角：可点击佩戴/取消（152） */
.badge-item.clickable {
  cursor: pointer;
}

.badge-item.clickable:hover {
  border-color: var(--oj-accent);
}

/* 佩戴请求进行中：禁点，配合 v-loading */
.badge-item.saving {
  pointer-events: none;
}

/* 本人视角提示文案（152） */
.badge-hint {
  margin: 8px 0 0;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--oj-text-muted);
}

/* 佩戴中角标 */
.badge-corner {
  position: absolute;
  top: 0;
  right: 0;
  width: 14px;
  height: 14px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 9px;
  line-height: 1;
  color: #fff;
  background-color: var(--oj-accent);
  border-bottom-left-radius: 6px;
}

.badge-name {
  width: 100%;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.35;
  color: var(--oj-text);
  text-align: center;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* ===== 最近提交 ===== */
.record-table :deep(.el-table__row) {
  cursor: pointer;
}

.pid {
  margin-right: 8px;
  color: var(--oj-accent);
  font-weight: 600;
}

.ptitle {
  color: var(--oj-text);
}

.lang {
  font-family: var(--oj-font-mono);
  font-size: 12.5px;
  color: var(--oj-text-secondary);
}

/* ===== 空态 / 提示 ===== */
.empty {
  padding: 32px 0;
  text-align: center;
}

.empty-title {
  margin: 0;
  font-size: 15px;
  color: var(--oj-text-secondary);
}

.empty .card-more {
  display: inline-block;
  margin-top: 10px;
}

.more-hint {
  margin-top: 12px;
  text-align: center;
  font-size: 12.5px;
  color: var(--oj-text-muted);
}

/* ---- OJ 积分（144） ---- */
.oj-score-line {
  display: flex;
  align-items: baseline;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.oj-score-value {
  font-size: 34px;
  font-weight: 800;
  color: var(--oj-accent);
  line-height: 1;
}

.oj-score-unit {
  font-size: 14px;
  color: var(--oj-text-secondary);
}

.oj-tier-chip {
  align-self: center;
  padding: 0 7px;
  border: 1px solid;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  line-height: 18px;
}

.oj-score-raw {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.oj-score-rank {
  font-size: 12px;
  color: var(--oj-text-secondary);
  padding: 2px 8px;
  border-radius: 10px;
  background: var(--oj-bg-subtle, rgba(0, 0, 0, 0.04));
}

.oj-bars {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.oj-bar-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.oj-bar-label {
  width: 56px;
  flex: none;
  font-size: 12.5px;
  color: var(--oj-text-secondary);
}

.oj-bar-track {
  flex: 1;
  height: 10px;
  border-radius: 6px;
  background-color: var(--oj-border);
  overflow: hidden;
}

.oj-bar-fill {
  height: 100%;
  border-radius: 6px;
  min-width: 2px;
}

.oj-bar-value {
  width: 56px;
  flex: none;
  text-align: right;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--oj-text);
}

.oj-bar-value.neg {
  color: #d9534f;
}

.oj-diff {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 14px;
}

.oj-diff-chip {
  padding: 1px 8px;
  border: 1px solid var(--oj-border);
  border-radius: 999px;
  font-size: 12px;
  color: var(--oj-text-secondary);
  background-color: var(--oj-card-bg);
}

.oj-note {
  margin-top: 14px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--oj-text-muted);
}

@media (max-width: 1100px) {
  .main-grid {
    grid-template-columns: minmax(0, 1fr) 320px;
  }
}

@media (max-width: 980px) {
  .main-grid {
    grid-template-columns: 1fr;
  }
  .head-actions {
    max-width: none;
  }
}

@media (max-width: 900px) {
  .stat-grid {
    grid-template-columns: repeat(2, 1fr);
  }
  .profile-head {
    flex-wrap: wrap;
  }
}

@media (max-width: 640px) {
  .stat-grid {
    grid-template-columns: 1fr;
  }
  .profile-head {
    padding: 18px;
  }
  .head-actions {
    width: 100%;
    justify-content: flex-start;
  }
}
</style>
