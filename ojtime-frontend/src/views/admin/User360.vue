<script setup lang="ts">
/**
 * 用户 360 档案（信息架构重构一期，路由 /admin/user-360/:id）。
 *
 * 纯前端聚合页：以人为中心，把散落在名册 / 评分 / 哇点 / 敏感词 / 禁言 /
 * 举报 / 反AI / 做题记录中的数据汇总到一页。后端零改动，全部走现成接口。
 *
 * 权限策略：各数据块按权限点独立显隐，无权限（或接口 403）的整块隐藏，
 * 绝不弹错、不留空白报错卡片。
 *
 * 反 AI 作弊与 OJ 违规扣分本期不并账：反 AI 单独成区、独立配色，
 * 明确标注「不计入 OJ 违规扣分」。
 */
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { getUserDetail } from '@/api/adminUser'
import { getOjRatingDetail } from '@/api/rating'
import { listUserCoinTransactions } from '@/api/coin'
import { listSensitiveHits } from '@/api/sensitive'
import { muteHistory } from '@/api/mute'
import { listAntiAiViolations } from '@/api/adminAntiAi'
import { adminListReports } from '@/api/report'
import { adminGetUserViolations } from '@/api/rating'
import { listRecords } from '@/api/record'
import { ratingTierColor, ratingTierLabel } from '@/utils/ratingTier'
import { formatDateTime } from '@/utils/format'
import { statusLabel, statusTagType } from '@/utils/judge'
import RLink from '@/components/RLink.vue'
import ViolationTimeline, { type ViolationEvent } from '@/components/admin/ViolationTimeline.vue'
import type {
  AdminUserDetailVO,
  AntiAiViolationVO,
  CoinTransactionVO,
  MuteRowVO,
  OjRatingDetailVO,
  RecordDetailVO,
  ReportVO,
  SensitiveHitLogVO,
  UserViolationItemVO,
  UserViolationVO,
} from '@/types/api'

const route = useRoute()
const userStore = useUserStore()

/** 目标用户 id（路由参数） */
const userId = computed(() => Number(route.params.id))

// ---------------- 权限点（与后端 PermissionService 校验对齐） ----------------
const canUserView = computed(() => userStore.can(['user.view', 'user.manage']))
const canCoin = computed(() => userStore.can('coin.overview'))
const canSensitive = computed(() => userStore.can('system.sensitive'))
// 后端 history 实际要求 mute.apply / mute.lift；mute.view 一并纳入前端显隐，403 时整块隐藏
const canMute = computed(() => userStore.can(['mute.view', 'mute.apply', 'mute.lift']))
const canReport = computed(() => userStore.can('content.moderate'))
const canAntiAi = computed(() => userStore.can(['system.setting', 'content.moderate']))
// 仅 system.setting（owner/admin）可看每条违规的当前扣分；无权限完全不请求接口3
const canViolationPenalty = computed(() => userStore.can('system.setting'))

// ---------------- 各数据块状态（独立加载、独立显隐） ----------------
const identityLoading = ref(false)
const identityVisible = ref(false)
const detail = ref<AdminUserDetailVO | null>(null)

const ratingLoading = ref(false)
const ratingVisible = ref(false)
const rating = ref<OjRatingDetailVO | null>(null)

const coinLoading = ref(false)
const coinVisible = ref(false)
const coinTx = ref<CoinTransactionVO[]>([])
const coinTotal = ref(0)

const sensitiveLoading = ref(false)
const sensitiveVisible = ref(false)
const sensitiveHits = ref<SensitiveHitLogVO[]>([])

const muteLoading = ref(false)
const muteVisible = ref(false)
const muteRows = ref<MuteRowVO[]>([])

const reportLoading = ref(false)
const reportVisible = ref(false)
const reportRows = ref<ReportVO[]>([])

const antiAiLoading = ref(false)
const antiAiVisible = ref(false)
const antiAiRows = ref<AntiAiViolationVO[]>([])

// 接口3：每条违规当前扣分（仅 system.setting 加载；无权限保持 null、不发请求）
const violationLoading = ref(false)
const violationVisible = ref(false)
const userViolation = ref<UserViolationVO | null>(null)

const recordLoading = ref(false)
const recordVisible = ref(false)
const recordRows = ref<RecordDetailVO[]>([])

/** 作弊灰名：detail 接口不含该标记，用「存在未撤销的反 AI 违规」推导 */
const flaggedCheater = computed(() => antiAiRows.value.some((v) => !v.revoked))

// ---------------- 标签映射（与既有页面口径保持一致） ----------------
const SENSITIVE_ACTION_LABEL: Record<string, string> = {
  block: '拦截',
  replace: '替换放行',
  hint: '仅提示',
}
const SENSITIVE_LEVEL_LABEL: Record<number, string> = { 1: '提示', 2: '拦截', 3: '硬拦' }
const SENSITIVE_SOURCE_LABEL: Record<string, string> = { text: '文本', image: '图片' }
const SENSITIVE_SCOPE_LABEL: Record<string, string> = {
  post: '帖子',
  pm: '私信',
  discussion: '讨论',
  reply: '回复',
  record: '提交',
  upload: '上传',
}

function coinTypeText(t: CoinTransactionVO): string {
  switch (t.relatedType) {
    case 'PROBLEM':
      return '做题奖励'
    case 'CHECKIN':
      return '每日签到'
    case 'GOODS':
      return '商城兑换'
    case 'ADJUST':
      return '管理员调整'
    case 'GIFT':
      return '哇点互赠'
    default:
      return t.relatedType || '其他'
  }
}

function reportTargetText(t: ReportVO['targetType']): string {
  if (t === 'discussion') return '讨论'
  if (t === 'pm') return '私信'
  return '回复'
}

function reportStatusText(s: ReportVO['status']): string {
  if (s === 'pending') return '待处理'
  if (s === 'resolved') return '已删除'
  return '已忽略'
}

function fmtTime(s: string | null | undefined): string {
  return formatDateTime(s)
}

/** 禁言范围中文 */
function muteScopeText(row: MuteRowVO): string {
  return Array.isArray(row.scope) && row.scope.length ? row.scope.join('、') : '全站'
}

// ---------------- 数据加载（每块独立 try/catch，失败即隐藏不报错） ----------------
async function loadIdentity() {
  if (!canUserView.value) return
  identityLoading.value = true
  try {
    detail.value = await getUserDetail(userId.value)
    identityVisible.value = true
  } catch {
    identityVisible.value = false
  } finally {
    identityLoading.value = false
  }
}

async function loadRating() {
  // OJ 评分明细为公开只读接口，不做权限门禁
  ratingLoading.value = true
  try {
    rating.value = await getOjRatingDetail(userId.value)
    ratingVisible.value = true
  } catch {
    ratingVisible.value = false
  } finally {
    ratingLoading.value = false
  }
}

async function loadCoin() {
  if (!canCoin.value) return
  coinLoading.value = true
  try {
    const page = await listUserCoinTransactions(userId.value, { page: 1, size: 10 })
    coinTx.value = page.items ?? []
    coinTotal.value = page.total ?? 0
    coinVisible.value = true
  } catch {
    coinVisible.value = false
  } finally {
    coinLoading.value = false
  }
}

async function loadSensitive() {
  if (!canSensitive.value) return
  sensitiveLoading.value = true
  try {
    const page = await listSensitiveHits({ userId: userId.value, page: 1, size: 50 })
    sensitiveHits.value = page.items ?? []
    sensitiveVisible.value = true
  } catch {
    sensitiveVisible.value = false
  } finally {
    sensitiveLoading.value = false
  }
}

async function loadMute() {
  if (!canMute.value) return
  muteLoading.value = true
  try {
    muteRows.value = await muteHistory(userId.value)
    muteVisible.value = true
  } catch {
    // 后端 history 要求 mute.apply/mute.lift，仅持 mute.view 会 403 → 整块隐藏
    muteVisible.value = false
  } finally {
    muteLoading.value = false
  }
}

async function loadReports() {
  if (!canReport.value) return
  reportLoading.value = true
  try {
    // B 批起后端支持 userId 过滤：只拉该用户作为被举报对象作者的举报，不再全量拉取
    reportRows.value = (await adminListReports({ userId: userId.value })) ?? []
    reportVisible.value = true
  } catch {
    reportVisible.value = false
  } finally {
    reportLoading.value = false
  }
}

/** 接口3：单用户每条违规的当前扣分（只读，不落库；无 system.setting 不调用） */
async function loadViolationPenalty() {
  if (!canViolationPenalty.value) return
  violationLoading.value = true
  try {
    userViolation.value = await adminGetUserViolations(userId.value)
    violationVisible.value = true
  } catch {
    // 403 / 异常时整块分值能力静默隐藏，不影响事件本身展示
    violationVisible.value = false
  } finally {
    violationLoading.value = false
  }
}

async function loadAntiAi() {
  if (!canAntiAi.value) return
  antiAiLoading.value = true
  try {
    const page = await listAntiAiViolations({ userId: userId.value, page: 1, size: 50, status: 'all' })
    antiAiRows.value = page.items ?? []
    antiAiVisible.value = true
  } catch {
    antiAiVisible.value = false
  } finally {
    antiAiLoading.value = false
  }
}

async function loadRecords() {
  if (!canUserView.value) return
  recordLoading.value = true
  try {
    const page = await listRecords({ userId: userId.value, page: 1, size: 10 })
    recordRows.value = page.items ?? []
    recordVisible.value = true
  } catch {
    recordVisible.value = false
  } finally {
    recordLoading.value = false
  }
}

/** 归一化违规时间线（敏感词 + 禁言 + 举报；反 AI 不并入） */

/** 接口3 扣分索引：type|时间戳 → 扣分条目（仅 system.setting 有权限时才有数据） */
const penaltyMap = computed<Map<string, UserViolationItemVO>>(() => {
  const m = new Map<string, UserViolationItemVO>()
  for (const it of userViolation.value?.items ?? []) {
    m.set(`${it.type}|${new Date(it.eventTime).getTime()}`, it)
  }
  return m
})

/** 按事件类型 + 发生时间匹配接口3 的扣分条目；无权限 / 未加载 / 匹配不到均返回 null */
function penaltyOf(type: string, time: string | null | undefined): UserViolationItemVO | null {
  if (!violationVisible.value || !time) return null
  return penaltyMap.value.get(`${type}|${new Date(time).getTime()}`) ?? null
}

const timelineEvents = computed<ViolationEvent[]>(() => {
  const events: ViolationEvent[] = []

  for (const h of sensitiveHits.value) {
    const isImage = h.source === 'image'
    const penalty = penaltyOf(isImage ? 'sensitiveImage' : 'sensitiveText', h.createdAt)
    events.push({
      key: `sensitive-${h.id}`,
      time: h.createdAt,
      typeLabel: isImage ? '敏感词·图片' : '敏感词·文本',
      tagType: h.level === 3 ? 'danger' : h.level === 2 ? 'warning' : 'info',
      scene: h.scope ? SENSITIVE_SCOPE_LABEL[h.scope] || h.scope : null,
      content: `命中词：${h.word || '—'}${h.contentExcerpt ? `　摘要：${h.contentExcerpt}` : ''}`,
      detail: [
        h.level ? `级别：${SENSITIVE_LEVEL_LABEL[h.level] || h.level}` : null,
        `处置：${SENSITIVE_ACTION_LABEL[h.action] || h.action}`,
        h.muteId ? `关联禁言 #${h.muteId}` : null,
      ]
        .filter(Boolean)
        .join(' · '),
      // 命中日志 VO 不含目标内容 id，无法构造原始内容跳转
      link: null,
      // 二期规则跳转：命中词即规则本体，跳敏感词管理词库 Tab 并按词条定位（词被删/改名时目标页友好提示）
      ruleLink: h.word
        ? `/admin/sensitive?tab=words&keyword=${encodeURIComponent(h.word)}`
        : null,
      ruleLinkText: '查看规则',
      currentPenalty: penalty?.currentPenalty ?? null,
      originalPenalty: penalty?.originalPenalty ?? null,
    })
  }

  for (const m of muteRows.value) {
    const penalty = penaltyOf('mute', m.mutedAt)
    events.push({
      key: `mute-${m.id}`,
      time: m.mutedAt,
      typeLabel: '禁言',
      tagType: 'danger',
      scene: `范围：${muteScopeText(m)}`,
      content: m.reason || '（未填写原因）',
      detail: [
        `操作人：${m.mutedByName || '系统'}`,
        m.expiresAt ? `起止：${fmtTime(m.mutedAt)} ~ ${fmtTime(m.expiresAt)}` : `开始：${fmtTime(m.mutedAt)}（永久）`,
        m.liftedAt ? `解除：${fmtTime(m.liftedAt)}（${m.liftedByName || '—'}）` : null,
        m.source === 'system' ? '来源：系统自动' : m.source === 'manual' ? '来源：人工' : null,
      ]
        .filter(Boolean)
        .join(' · '),
      badge: m.active ? '生效中' : m.liftedAt ? '已解除' : '已过期',
      badgeType: m.active ? 'danger' : 'info',
      link: null,
      // 二期：禁言无独立规则实体，跳用户风控禁言 Tab 并按用户名定位其禁言记录
      ruleLink: m.username
        ? `/admin/user-risk?tab=mute&kw=${encodeURIComponent(m.username)}`
        : null,
      ruleLinkText: '查看禁言记录',
      currentPenalty: penalty?.currentPenalty ?? null,
      originalPenalty: penalty?.originalPenalty ?? null,
    })
  }

  for (const r of reportRows.value) {
    let link: string | null = null
    if (r.targetType === 'discussion' && r.targetId) {
      link = `/discussions/${r.targetId}`
    } else if (r.targetType === 'reply' && r.parentDiscussionId) {
      link = `/discussions/${r.parentDiscussionId}`
    }
    const penalty = penaltyOf('report', r.createdAt)
    events.push({
      key: `report-${r.id}`,
      time: r.createdAt,
      typeLabel: `举报·${reportTargetText(r.targetType)}`,
      tagType: r.status === 'pending' ? 'warning' : 'info',
      scene: r.targetTitle || null,
      content: `举报理由：${r.reason}${r.targetSnippet ? `　内容：${r.targetSnippet}` : ''}`,
      detail: `举报人：${r.reporterName || '—'} · 状态：${reportStatusText(r.status)}`,
      badge: reportStatusText(r.status),
      badgeType: r.status === 'pending' ? 'warning' : 'info',
      link,
      linkText: link ? '查看原讨论' : null,
      currentPenalty: penalty?.currentPenalty ?? null,
      originalPenalty: penalty?.originalPenalty ?? null,
    })
  }

  return events
})

const timelineLoading = computed(() => sensitiveLoading.value || muteLoading.value || reportLoading.value || violationLoading.value)
const timelineEnabled = computed(() => canSensitive.value || canMute.value || canReport.value)

/** 反 AI 处罚的跳转链接：优先那次提交，否则题目页 */
function antiAiLink(v: AntiAiViolationVO): { link: string; text: string } | null {
  if (v.recordId) return { link: `/records/${v.recordId}`, text: `查看提交 #${v.recordId}` }
  if (v.problemPid) return { link: `/problems/${v.problemPid}`, text: `查看题目 ${v.problemPid}` }
  return null
}

function copySnippet(v: AntiAiViolationVO) {
  if (!v.codeSnippet) return
  navigator.clipboard
    ?.writeText(v.codeSnippet)
    .then(() => ElMessage.success('代码片段已复制'))
    .catch(() => ElMessage.warning('复制失败，请手动选择文本'))
}

/** 违规时间线卡片锚点（二期：支持 ?focus=timeline 滚动定位；el-card 实例取其 $el） */
const timelineCardRef = ref<{ $el: HTMLElement } | null>(null)

onMounted(() => {
  loadIdentity()
  loadRating()
  loadCoin()
  loadSensitive()
  loadMute()
  loadReports()
  loadViolationPenalty()
  loadAntiAi()
  loadRecords()

  // 从命中记录等页面跳来：等卡片渲染后滚动到违规时间线（失败静默，不阻塞页面）
  if (route.query.focus === 'timeline') {
    nextTick(() => {
      setTimeout(() => {
        try {
          timelineCardRef.value?.$el?.scrollIntoView({ behavior: 'smooth', block: 'start' })
        } catch {
          /* 旧浏览器不支持平滑滚动时忽略 */
        }
      }, 600)
    })
  }
})
</script>

<template>
  <div class="user-360">
    <div class="page-head">
      <RLink to="/admin/users" class="back-link">
        <el-icon><ArrowLeft /></el-icon>
        返回用户名册
      </RLink>
      <h1 class="page-title">
        用户 360 档案
        <el-tag v-if="flaggedCheater" type="danger" effect="dark" size="small" class="cheater-tag">
          作弊灰名
        </el-tag>
      </h1>
      <p class="page-sub">以人为中心聚合风控与积分信息，数据与各原管理页一致；无权限的模块自动隐藏。</p>
    </div>

    <!-- 1. 身份卡 -->
    <el-card v-if="identityVisible" v-loading="identityLoading" shadow="never" class="block identity-card">
      <template #header><span class="block-title">身份信息</span></template>
      <div v-if="detail" class="identity-grid">
        <div class="id-item"><span class="id-label">用户名</span><span class="id-value">{{ detail.username }}</span></div>
        <div class="id-item"><span class="id-label">真实姓名</span><span class="id-value">{{ detail.realname || '—' }}</span></div>
        <div class="id-item">
          <span class="id-label">实名状态</span>
          <el-tag size="small" :type="detail.realnameStatus === 2 ? 'success' : 'info'">{{ detail.realnameStatusLabel || '—' }}</el-tag>
        </div>
        <div class="id-item"><span class="id-label">年级</span><span class="id-value">{{ detail.grade || '—' }}</span></div>
        <div class="id-item"><span class="id-label">班级</span><span class="id-value">{{ detail.clazzNames?.length ? detail.clazzNames.join('、') : '—' }}</span></div>
        <div class="id-item">
          <span class="id-label">角色</span>
          <span class="id-value">
            <el-tag v-for="r in detail.roles" :key="r" size="small" effect="plain" class="role-tag">{{ r }}</el-tag>
            <span v-if="!detail.roles?.length">—</span>
          </span>
        </div>
        <div class="id-item">
          <span class="id-label">账号状态</span>
          <el-tag size="small" :type="detail.status === 1 ? 'danger' : 'success'">{{ detail.status === 1 ? '禁用' : '正常' }}</el-tag>
          <el-tag v-if="detail.isOwner" size="small" type="warning" effect="dark" class="role-tag">站点所有者</el-tag>
          <el-tag v-else-if="detail.isSystem" size="small" type="info" effect="dark" class="role-tag">系统账号</el-tag>
        </div>
        <div class="id-item"><span class="id-label">提交 / AC / 解题</span><span class="id-value">{{ detail.submitCount }} / {{ detail.acceptedCount }} / {{ detail.solvedCount }}</span></div>
        <div class="id-item"><span class="id-label">注册时间</span><span class="id-value">{{ fmtTime(detail.createdAt) }}</span></div>
        <div class="id-item"><span class="id-label">最近登录</span><span class="id-value">{{ fmtTime(detail.lastLoginAt) }}</span></div>
      </div>
    </el-card>

    <!-- 2. OJ 评分卡 -->
    <el-card v-if="ratingVisible" v-loading="ratingLoading" shadow="never" class="block">
      <template #header><span class="block-title">OJ 评分构成</span></template>
      <div v-if="rating" class="rating-wrap">
        <div class="rating-total">
          <div class="rating-value" :style="{ color: ratingTierColor(rating.tier) }">{{ rating.displayValue }}</div>
          <el-tag
            :color="ratingTierColor(rating.tier)"
            effect="dark"
            size="small"
            class="rating-tier-tag"
          >{{ ratingTierLabel(rating.tier) || '未定档' }}</el-tag>
          <div class="rating-note">原始总分 {{ rating.totalScore }} · 窗口 {{ rating.windowDays }} 天 · 活跃 {{ rating.activeDays }} 天</div>
        </div>
        <div class="rating-grid">
          <div class="rating-item"><span class="id-label">题目分</span><span class="id-value">{{ rating.problemScore }}</span></div>
          <div class="rating-item"><span class="id-label">比赛分</span><span class="id-value">{{ rating.contestScore }}</span></div>
          <div class="rating-item"><span class="id-label">行为分</span><span class="id-value">{{ rating.behaviorScore }}</span></div>
          <div class="rating-item violation">
            <span class="id-label">违规扣分</span>
            <span class="id-value violation-score">−{{ Math.abs(rating.violationScore) }}</span>
          </div>
        </div>
        <div v-if="rating.note" class="rating-note">{{ rating.note }}</div>
      </div>
    </el-card>

    <!-- 3. 哇点卡 -->
    <el-card v-if="coinVisible" v-loading="coinLoading" shadow="never" class="block">
      <template #header>
        <span class="block-title">哇点账户</span>
        <span class="block-extra">近期流水（共 {{ coinTotal }} 条，仅展示前 10 条）</span>
      </template>
      <el-table :data="coinTx" size="small" stripe>
        <el-table-column label="时间" width="170">
          <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="类型" width="110">
          <template #default="{ row }">{{ coinTypeText(row) }}</template>
        </el-table-column>
        <el-table-column prop="reason" label="说明" min-width="200" show-overflow-tooltip />
        <el-table-column label="变动" width="100" align="right">
          <template #default="{ row }">
            <span :class="row.amount >= 0 ? 'coin-plus' : 'coin-minus'">
              {{ row.amount >= 0 ? '+' : '' }}{{ row.amount }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="余额" width="100" align="right" prop="balanceAfter" />
      </el-table>
    </el-card>

    <!-- 4. 违规时间线（敏感词 + 禁言 + 举报） -->
    <el-card v-if="timelineEnabled" ref="timelineCardRef" shadow="never" class="block">
      <template #header>
        <span class="block-title">违规时间线</span>
        <span class="block-extra">敏感词命中 / 禁言 / 举报核实，按时间倒序</span>
        <span v-if="violationVisible && userViolation" class="block-extra penalty-total">
          当前违规扣分合计：−{{ userViolation.totalCurrentPenalty }}
        </span>
      </template>
      <ViolationTimeline :events="timelineEvents" :loading="timelineLoading" empty-text="该用户暂无敏感词、禁言与举报记录" />
    </el-card>

    <!-- 4b. 反 AI 作弊：独立分区、独立配色，不计入 OJ 违规扣分 -->
    <el-card v-if="antiAiVisible" v-loading="antiAiLoading" shadow="never" class="block antiai-card">
      <template #header>
        <span class="block-title antiai-title">反 AI 作弊记录</span>
        <el-tag type="warning" size="small" effect="plain">独立核算 · 不计入上方 OJ 违规扣分</el-tag>
      </template>
      <el-alert type="warning" :closable="false" show-icon class="antiai-notice">
        本分区处罚（取消成绩 / 扣行为分 / 灰名 / 降级）与 OJ 评分的违规扣分是两本账，本期并列展示、不并账。
      </el-alert>
      <el-empty v-if="!antiAiRows.length" description="无反 AI 违规记录" :image-size="80" />
      <div v-else class="antiai-list">
        <div v-for="v in antiAiRows" :key="v.id" class="antiai-item" :class="{ revoked: v.revoked }">
          <div class="antiai-head">
            <el-tag :type="v.revoked ? 'info' : 'danger'" size="small" effect="dark">
              {{ v.source === 'manual' ? '人工标记' : '自动检测' }}
            </el-tag>
            <el-tag v-if="v.revoked" size="small" type="info" effect="plain">已撤销</el-tag>
            <span class="antiai-time">{{ fmtTime(v.createdAt) }}</span>
          </div>
          <div class="antiai-body">
            <div class="antiai-line">
              <span class="id-label">命中变量</span><code class="antiai-var">{{ v.matchedVar || '—' }}</code>
            </div>
            <div v-if="v.problemPid || v.problemTitle" class="antiai-line">
              <span class="id-label">题目</span>
              <span>{{ [v.problemPid, v.problemTitle].filter(Boolean).join(' · ') }}</span>
            </div>
            <div v-if="v.contestTitle" class="antiai-line">
              <span class="id-label">比赛</span><span>{{ v.contestTitle }}</span>
            </div>
            <div v-if="v.actionTaken" class="antiai-line">
              <span class="id-label">执行处罚</span><span>{{ v.actionTaken }}</span>
            </div>
            <div v-if="v.manualReason" class="antiai-line">
              <span class="id-label">标记原因</span><span>{{ v.manualReason }}</span>
            </div>
            <div v-if="v.codeSnippet" class="antiai-line antiai-snippet-line">
              <span class="id-label">代码片段</span>
              <pre class="antiai-snippet">{{ v.codeSnippet }}</pre>
              <el-button link type="primary" size="small" @click="copySnippet(v)">复制</el-button>
            </div>
            <div v-if="v.revoked && v.revokeReason" class="antiai-line">
              <span class="id-label">撤销原因</span><span>{{ v.revokeReason }}（{{ fmtTime(v.revokedAt) }}）</span>
            </div>
          </div>
          <div v-if="antiAiLink(v)" class="antiai-foot">
            <RLink :to="antiAiLink(v)!.link" class="antiai-link">{{ antiAiLink(v)!.text }} →</RLink>
          </div>
        </div>
      </div>
    </el-card>

    <!-- 5. 做题记录卡（限量 10 条） -->
    <el-card v-if="recordVisible" v-loading="recordLoading" shadow="never" class="block">
      <template #header>
        <span class="block-title">近期做题记录</span>
        <span class="block-extra">仅展示最近 10 条提交</span>
      </template>
      <el-table :data="recordRows" size="small" stripe>
        <el-table-column label="时间" width="170">
          <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="题目" min-width="180">
          <template #default="{ row }">
            <RLink :to="`/problems/${row.problemPid}`" class="text-link">{{ row.problemPid }} {{ row.problemTitle || '' }}</RLink>
          </template>
        </el-table-column>
        <el-table-column label="语言" width="90" prop="language" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag v-if="row.status" size="small" :type="statusTagType(row.status)">{{ statusLabel(row.status) }}</el-tag>
            <span v-else>—</span>
            <el-tag v-if="row.canceled" size="small" type="info" effect="plain" class="role-tag">已取消成绩</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="得分" width="80" align="right" prop="score" />
        <el-table-column label="详情" width="90" align="center">
          <template #default="{ row }">
            <RLink :to="`/records/${row.id}`" class="text-link">查看 →</RLink>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-empty v-if="!identityVisible && !ratingVisible && !coinVisible && !timelineEnabled && !antiAiVisible && !recordVisible"
      description="你没有查看该用户档案所需的任何权限模块" />
  </div>
</template>

<style scoped>
.user-360 {
  min-height: 100%;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.page-head {
  margin-bottom: 4px;
}

.back-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.back-link:hover {
  color: var(--oj-accent);
}

.page-title {
  margin: 8px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 24px;
  color: var(--oj-text);
  display: flex;
  align-items: center;
  gap: 10px;
}

.cheater-tag {
  font-size: 12px;
}

.page-sub {
  margin: 8px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.block {
  border-color: var(--oj-border);
}

.block :deep(.el-card__header) {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
  padding: 12px 16px;
}

.block-title {
  font-family: var(--oj-font-serif);
  font-size: 17px;
  font-weight: 700;
  color: var(--oj-text);
}

.block-extra {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.penalty-total {
  color: var(--oj-danger, var(--oj-text));
  font-weight: 700;
}

/* 身份卡 */
.identity-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 12px 24px;
}

.id-item {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  font-size: 14px;
}

.id-label {
  flex-shrink: 0;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.id-value {
  color: var(--oj-text);
  word-break: break-all;
}

.role-tag {
  margin-right: 4px;
}

/* 评分卡 */
.rating-wrap {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.rating-total {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}

.rating-value {
  font-size: 40px;
  font-weight: 700;
  line-height: 1;
}

.rating-tier-tag {
  border: none;
  color: #fff;
}

.rating-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
  gap: 12px 24px;
}

.rating-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 8px 12px;
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  background-color: var(--oj-bg);
}

.rating-item.violation {
  border-color: var(--oj-danger);
}

.violation-score {
  color: var(--oj-danger);
  font-weight: 700;
}

.rating-note {
  font-size: 12px;
  color: var(--oj-text-muted);
}

/* 哇点 */
.coin-plus {
  color: var(--oj-success);
  font-weight: 600;
}

.coin-minus {
  color: var(--oj-danger);
  font-weight: 600;
}

/* 反 AI 独立分区：暖色描边，与普通违规卡视觉区分 */
.antiai-card {
  border: 1px solid var(--oj-warning);
}

.antiai-title {
  color: var(--oj-warning);
}

.antiai-notice {
  margin-bottom: 12px;
}

.antiai-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.antiai-item {
  border: 1px solid var(--oj-border);
  border-left: 3px solid var(--oj-danger);
  border-radius: 6px;
  padding: 10px 14px;
  background-color: var(--oj-bg);
}

.antiai-item.revoked {
  border-left-color: var(--oj-text-muted);
  opacity: 0.75;
}

.antiai-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.antiai-time {
  margin-left: auto;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.antiai-body {
  margin-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 13px;
}

.antiai-line {
  display: flex;
  gap: 8px;
  align-items: baseline;
  flex-wrap: wrap;
}

.antiai-var {
  background-color: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  padding: 1px 6px;
  color: var(--oj-danger);
  font-size: 13px;
}

.antiai-snippet-line {
  align-items: flex-start;
}

.antiai-snippet {
  flex: 1;
  min-width: 200px;
  max-height: 160px;
  overflow: auto;
  margin: 0;
  padding: 8px 10px;
  border-radius: 6px;
  border: 1px solid var(--oj-border);
  background-color: var(--oj-card-bg);
  color: var(--oj-text);
  font-size: 12px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-all;
}

.antiai-foot {
  margin-top: 8px;
}

.antiai-link,
.text-link {
  font-size: 13px;
  color: var(--oj-accent);
}

.antiai-link:hover,
.text-link:hover {
  text-decoration: underline;
  text-underline-offset: 2px;
}
</style>
