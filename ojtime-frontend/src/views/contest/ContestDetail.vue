<script setup lang="ts">
import { useCommunityReadOnly } from '@/composables/useCommunityReadOnly'
import UserName from '@/components/UserName.vue'
import { computed, onBeforeUnmount, onMounted, ref, watch, watchEffect } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, Edit, Lock, Trophy, List, Monitor } from '@element-plus/icons-vue'
import {
  addContestParticipants,
  getContest,
  getContestExcludedUsers,
  getContestParticipants,
  getMyContestSubmissions,
  kickContestParticipant,
  registerContest,
  setContestParticipantRanked,
} from '@/api/contest'
import { getClazz, listClazz } from '@/api/clazz'
import { categoryLabel, categoryTag, listDiscussions } from '@/api/discussion'
import { searchUsers } from '@/api/message'
import ContestEditDialog from '@/components/admin/ContestEditDialog.vue'
import ContestAnnouncePanel from '@/components/contest/ContestAnnouncePanel.vue'
import DiscussionEditDialog from '@/components/discussion/DiscussionEditDialog.vue'
import ContestSubmissionsDialog from '@/components/contest/ContestSubmissionsDialog.vue'
import ContestScreenGuard from '@/components/contest/ContestScreenGuard.vue'
import ContestScreenMonitorPanel from '@/components/contest/ContestScreenMonitorPanel.vue'
import ContestAnalyticsPanel from '@/components/contest/ContestAnalyticsPanel.vue'
import RecordDetailDialog from '@/components/contest/RecordDetailDialog.vue'
import MarkdownView from '@/components/MarkdownView.vue'
import RLink from '@/components/RLink.vue'
import type { ClazzListItemVO, ContestDetailVO, ContestMySubmissionVO, DiscussionListItemVO, ParticipantVO, UserSearchVO } from '@/types/api'
import type { TagType } from '@/utils/judge'
import { formatDateTime, contestRuleLabel } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import { canWriteScoped } from '@/utils/perm'
import { useGoBack } from '@/composables/useGoBack'
import { activeContestNavKind } from '@/composables/useContestNavKind'

const route = useRoute()
const { goBack } = useGoBack(route.meta.kind === 'homework' ? '/homework' : '/contests')
const router = useRouter()
const userStore = useUserStore()

const communityReadOnly = useCommunityReadOnly()
const canPost = computed(() => !communityReadOnly.value && userStore.can('discuss.post'))

/** 教师/管理员（具备查看选手视图权限）始终可看题目与讨论 */
const isStaff = computed(() => userStore.can('contest.view.staff'))

/**
 * 是否可查看题目列表 / 讨论：教师管理员始终可见；
 * 普通用户需已参与（报名/被指定/公开赛自动参与，即 participated）且比赛已开始。
 */
const canViewProblems = computed(() => {
  if (isStaff.value) return true
  if (!contest.value?.participated) return false
  return contest.value.status !== 'upcoming'
})

/** 有编辑权限才显示「编辑比赛」（本校区任意（校级可跨校区）/ 本人是 owner） */
const canEditContest = computed(() => {
  if (!userStore.isLoggedIn) return false
  return canWriteScoped(
    userStore.permissions,
    contest.value?.ownerId,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    contest.value?.campusId,
    { own: 'contest.edit.own', any: 'contest.edit.any', school: 'contest.edit.school' },
  )
})

const loading = ref(false)
const registering = ref(false)
const contest = ref<ContestDetailVO | null>(null)
/** 当前比赛/作业 id（用于题目链接携带 contestId，使提交归属到本场比赛；undefined 时不带 query） */
const contestId = computed(() => contest.value?.id)
/** 是否作业（作业无赛制/榜单相关） */
const isHomework = computed(() => contest.value?.kind === 'homework')
const classHomework = computed(() => contest.value?.homeworkAudience === 'class')
const studentHomework = computed(() => contest.value?.homeworkAudience === 'students')
/** 当前激活的 Tab（阶段177）：content / problems / discuss；未参与时不显示 Tab 区 */
const activeTab = ref('content')

// ---- 比赛讨论 ----
const discussLoading = ref(false)
const discussions = ref<DiscussionListItemVO[]>([])
const discussTotal = ref(0)

async function loadDiscussions() {
  if (!contest.value) return
  discussLoading.value = true
  try {
    const data = await listDiscussions({
      contestId: contest.value.id,
      page: 1,
      size: 6,
    })
    discussions.value = data.items
    discussTotal.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    discussLoading.value = false
  }
}

/** 发起讨论：原地弹窗（带入本比赛 + 默认「复盘」分类） */
function goDiscuss() {
  if (!contest.value || !canPost.value) return
  discDialogRef.value?.openCreate({ contestId: contest.value.id, category: 'review' })
}

/** 讨论发布成功：跳转到该讨论详情 */
function onDiscussionCreated(id: number) {
  router.push(`/discussions/${id}`)
}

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
    contest.value = await getContest(Number(route.params.id))
    if (canViewProblems.value) {
      await Promise.all([loadDiscussions(), loadMySubmissions()])
    } else {
      discussions.value = []
      discussTotal.value = 0
      mySubs.value = {}
    }
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

/** 学生自主报名 */
async function handleRegister() {
  if (!contest.value) return
  try {
    await ElMessageBox.confirm('确认报名参加该比赛/作业吗？', '提示', {
      confirmButtonText: '报名',
      cancelButtonText: '取消',
      type: 'info',
    })
  } catch {
    return
  }
  registering.value = true
  try {
    await registerContest(contest.value.id)
    ElMessage.success('报名成功')
    // 报名成功后自动切到「题目列表」Tab
    activeTab.value = 'problems'
    await load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    registering.value = false
  }
}

/** 题目链接目标：开启竞赛模式且进行中的比赛直达 Contest Arena 沉浸式工作区，其余保持普通题目页 */
function problemLinkTo(pid: string) {
  if (contest.value?.arenaEnabled === true && contest.value?.status === 'running' && !isHomework.value) {
    return { path: `/contests/${contest.value.id}/arena`, query: { pid } }
  }
  return { path: `/problems/${pid}`, query: contestId.value !== undefined ? { contestId: contestId.value } : {} }
}

/** 进入题目（提交入口，携带 contestId 以便提交归属比赛）：新窗口打开（阶段180） */

/** 编辑本比赛：原地打开比赛编辑弹窗（复用比赛管理页的 ContestEditDialog） */
const contestDialogRef = ref<InstanceType<typeof ContestEditDialog> | null>(null)
function goEditContest() {
  if (!contest.value) return
  contestDialogRef.value?.openEdit(contest.value.id)
}

/** 发起讨论弹窗引用 */
const discDialogRef = ref<InstanceType<typeof DiscussionEditDialog> | null>(null)

/** 提交情况弹窗引用（阶段179） */
const subDialogRef = ref<InstanceType<typeof ContestSubmissionsDialog> | null>(null)
function openSubmissions() {
  if (!contest.value) return
  subDialogRef.value?.open(contest.value.id, contest.value.title)
}

const canRejudgeContest = computed(() => {
  if (!userStore.isLoggedIn || !contest.value) return false
  const campusId = userStore.userInfo?.campusId
  const sameCampus = campusId != null && campusId === contest.value.campusId
  const generalRejudge = userStore.can('judge.rejudge')
  if (userStore.can('contest.rejudge.campus') && !generalRejudge) return sameCampus
  if (contest.value.ownerId === userStore.userInfo?.id) return true
  return generalRejudge && (sameCampus || userStore.can('contest.edit.school'))
})

// ---- 我的提交状态（阶段180） ----
/** problemId → 代表提交 */
const mySubs = ref<Record<string, ContestMySubmissionVO>>({})
const mySubsLoading = ref(false)

async function loadMySubmissions() {
  if (!contest.value) return
  mySubsLoading.value = true
  try {
    const data = await getMyContestSubmissions(contest.value.id)
    const map: Record<string, ContestMySubmissionVO> = {}
    for (const it of data.items) map[String(it.problemId)] = it
    mySubs.value = map
  } catch {
    mySubs.value = {}
  } finally {
    mySubsLoading.value = false
  }
}

function mySubOf(problemId: number): ContestMySubmissionVO | undefined {
  return mySubs.value[String(problemId)]
}

/** 「我的提交状态」列文案（按 displayMode） */
function mySubText(problemId: number): string {
  const it = mySubOf(problemId)
  if (!it || !it.displayMode) return '—'
  switch (it.displayMode) {
    case 'ac':
      return `AC · ${it.solvedMinutes ?? 0}min`
    case 'attempts':
      return `-${it.attempts}`
    case 'blind':
      return `已提交（${it.attempts} 次）`
    case 'score':
      return `${it.score ?? 0}`
    default:
      return '—'
  }
}

/** 记录详情弹窗（题目列表「我的提交状态」列点击） */
const myDetailRef = ref<InstanceType<typeof RecordDetailDialog> | null>(null)
function openMyRecord(problemId: number) {
  const it = mySubOf(problemId)
  if (!it || it.recordId == null) return
  myDetailRef.value?.open(it.recordId)
}

// ---- 管理 Tab（阶段183）：仅管理员 / 比赛创建者可见 ----
const canManage = computed(() => canEditContest.value)

const manageLoading = ref(false)
const participants = ref<ParticipantVO[]>([])
const rankedSaving = ref<number | null>(null)
/** 统一搜索选择项（阶段184）：`u:<id>` 表示用户，`c:<id>` 表示班级 */
const addSelKeys = ref<string[]>([])
const userOptions = ref<UserSearchVO[]>([])
const clazzSearchOptions = ref<ClazzListItemVO[]>([])
const userSearching = ref(false)
const addingParticipants = ref(false)

async function loadParticipants() {
  if (!contest.value) return
  manageLoading.value = true
  try {
    participants.value = await getContestParticipants(contest.value.id)
  } catch {
    participants.value = []
  } finally {
    manageLoading.value = false
  }
}

/** 统一远端搜索：同时搜「用户」与「班级」（阶段184） */
async function searchTargetsRemote(keyword: string) {
  const kw = keyword.trim()
  if (!kw) {
    userOptions.value = []
    clazzSearchOptions.value = []
    return
  }
  userSearching.value = true
  try {
    const [users, clazzPage] = await Promise.all([
      searchUsers(kw).catch(() => [] as UserSearchVO[]),
      studentHomework.value ? null : listClazz({ keyword: kw, size: 20 }).catch(() => null),
    ])
    userOptions.value = users
    clazzSearchOptions.value = clazzPage?.items ?? []
  } finally {
    userSearching.value = false
  }
}

/**
 * 加入参赛人（阶段184）：支持选中「用户」和「班级」。
 * - 用户 → 直接加入
 * - 班级 → 拉取该班全体成员后批量加入
 * 已在赛中的成员跳过；被踢出的成员跳过（不拉回，避免误恢复）。
 */
async function doAddParticipants() {
  if (!contest.value) return
  if (addSelKeys.value.length === 0) {
    ElMessage.warning('请先搜索并选择要加入的用户或班级')
    return
  }
  const contestId = contest.value.id
  addingParticipants.value = true
  try {
    // 1) 汇总目标用户 id
    const targetIds = new Set<number>()
    const classIds: number[] = []
    for (const k of addSelKeys.value) {
      if (k.startsWith('u:')) targetIds.add(Number(k.slice(2)))
      else if (!studentHomework.value && k.startsWith('c:')) classIds.push(Number(k.slice(2)))
    }
    // 2) 展开班级成员（仅学生；跳过班主任 / 教师 / 管理员，避免把老师自己加入参赛）
    for (const cid of classIds) {
      try {
        const detail = await getClazz(cid)
        for (const m of detail.members) {
          if (m.teacher) continue
          targetIds.add(m.userId)
        }
      } catch {
        // 单个班级拉取失败继续处理其余
      }
    }
    if (targetIds.size === 0) {
      ElMessage.warning('未解析到可加入的成员')
      return
    }
    // 3) 与现有参与者 / 被踢出名单 diff
    const [current, excludedIds] = await Promise.all([
      getContestParticipants(contestId),
      getContestExcludedUsers(contestId).catch(() => [] as number[]),
    ])
    const already = new Set(current.map((p) => p.userId))
    const excluded = new Set(excludedIds)
    const toAdd: number[] = []
    let skip = 0
    for (const uid of targetIds) {
      if (already.has(uid) || excluded.has(uid)) {
        skip++
        continue
      }
      toAdd.push(uid)
    }
    // 4) 批量加入
    if (toAdd.length > 0) {
      participants.value = await addContestParticipants(contestId, toAdd)
    } else {
      participants.value = current
    }
    ElMessage.success(`已加入 ${toAdd.length} 人，跳过 ${skip} 人`)
    addSelKeys.value = []
    userOptions.value = []
    clazzSearchOptions.value = []
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    addingParticipants.value = false
  }
}

/** 切换「计入榜单」 */
async function toggleRanked(row: ParticipantVO, val: boolean) {
  if (!contest.value) return
  const target = !!val
  rankedSaving.value = row.userId
  try {
    participants.value = await setContestParticipantRanked(contest.value.id, row.userId, target)
    ElMessage.success(target ? '已计入榜单' : '已设为不计入榜单')
  } catch {
    // 失败回滚开关
    row.ranked = !target
  } finally {
    rankedSaving.value = null
  }
}

/** 踢出比赛（二次确认） */
async function handleKick(row: ParticipantVO) {
  if (!contest.value) return
  try {
    await ElMessageBox.confirm(
      isHomework.value
        ? `确认将「${row.realname || row.username}」移出本作业？\n移出后其提交不再计入统计，可重新加入恢复。`
        : `确认将「${row.realname || row.username}」踢出本比赛？\n踢出后其提交不再计入榜单，可重新加入恢复。`,
      isHomework.value ? '移出作业' : '踢出比赛',
      { confirmButtonText: '确定', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    participants.value = await kickContestParticipant(contest.value.id, row.userId)
    ElMessage.success('已踢出')
    await load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

watch(activeTab, (t) => {
  if (t === 'manage' && canManage.value) loadParticipants()
})

onMounted(load)
onBeforeUnmount(() => {
  activeContestNavKind.value = null
})

// 动态页面标题 & 顶部导航归属 & 路由规范化
watchEffect(() => {
  const c = contest.value
  if (c) {
    const kind = c.kind === 'homework' ? 'homework' : 'contest'
    activeContestNavKind.value = kind
    document.title = `${c.title} · ${kind === 'homework' ? '作业' : '比赛'} · OJTime`
    if (activeTab.value === 'monitor' && (kind === 'homework' || c.arenaEnabled !== true)) {
      activeTab.value = 'content'
    }
    if (kind === 'homework' && route.name === 'contest-detail') {
      void router.replace({ name: 'homework-detail', params: { id: route.params.id }, query: route.query, hash: route.hash })
    } else if (kind === 'contest' && route.name === 'homework-detail') {
      void router.replace({ name: 'contest-detail', params: { id: route.params.id }, query: route.query, hash: route.hash })
    }
  }
})
</script>

<template>
  <div class="contest-detail" v-loading="loading">
    <template v-if="contest">
      <el-card shadow="never">
        <div class="contest-header">
          <div class="contest-title-row">
            <el-button class="contest-back-btn" text :icon="ArrowLeft" @click="goBack">
              返回
            </el-button>
            <h2 class="contest-title">{{ contest.title }}</h2>
            <el-tag size="small" :type="contestStatusType(contest.status)">
              {{ contestStatusText(contest.status) }}
            </el-tag>
          </div>
          <div class="contest-actions">
            <el-button
              v-if="!isHomework && contest.arenaEnabled === true && canViewProblems && contest.problems.length > 0"
              :type="contest.status === 'running' ? 'primary' : 'default'"
              :icon="Monitor"
              @click="router.push(`/contests/${contest.id}/arena`)"
            >
              {{ contest.status === 'running' ? '进入竞赛模式' : '竞赛工作区' }}
            </el-button>
            <el-button v-if="canEditContest" :icon="Edit" @click="goEditContest">{{ isHomework ? '编辑作业' : '编辑比赛' }}</el-button>
            <el-button :icon="List" @click="openSubmissions">提交情况</el-button>
            <RLink v-if="contest.canViewRanking !== false" :to="isHomework ? `/homework/${route.params.id}/ranking` : `/contests/${route.params.id}/ranking`" class="contest-ranking-btn">
              <el-icon><Trophy /></el-icon>
              榜单
            </RLink>
            <span v-else>榜单仅对参与者、关联班级成员和有权限的管理人员开放</span>
            <el-button
              v-if="contest.allowRegister && !contest.participated && contest.status !== 'ended'"
              type="primary"
              :loading="registering"
              @click="handleRegister"
            >
              报名
            </el-button>
            <el-tag v-else-if="contest.participated" size="small" type="success" effect="plain">
              已参与
            </el-tag>
          </div>
        </div>

        <el-descriptions :column="3" border class="contest-desc">
          <el-descriptions-item label="类型">{{ kindText(contest.kind) }}</el-descriptions-item>
          <el-descriptions-item v-if="contest.kind !== 'homework'" label="赛制">{{ contestRuleLabel(contest.rule) }}</el-descriptions-item>
          <el-descriptions-item label="人数">{{ contest.participantCount }}</el-descriptions-item>
          <el-descriptions-item label="开始时间">{{ formatDateTime(contest.beginAt) }}</el-descriptions-item>
          <el-descriptions-item label="结束时间">{{ formatDateTime(contest.endAt) }}</el-descriptions-item>
          <el-descriptions-item label="创建者">
            <UserName v-if="contest.ownerId" :user-id="contest.ownerId" :name="contest.ownerUsername || ('#' + contest.ownerId)"
              class="owner-link" plain />
            <span v-else>—</span>
          </el-descriptions-item>
        </el-descriptions>

        <!-- 阶段191：比赛结束后允许补交（不计入比赛成绩）的提示 -->
        <el-alert
          v-if="contest.status === 'ended' && contest.allowLateSubmit !== false"
          class="late-submit-alert"
          type="info"
          :closable="false"
          show-icon
          title="比赛已结束，仍可继续提交"
          description="赛后提交不影响比赛成绩：补交成绩不计入比赛总分，仅在榜单中显示为「赛内分/赛后分」。"
        />
      </el-card>

      <!-- Tab 区：比赛说明恒显示；题目列表/讨论仅参与且已开始后显示 -->
      <el-card shadow="never" class="tab-card">
        <el-tabs v-model="activeTab">
          <el-tab-pane name="content" label="比赛说明">
            <div class="contest-content">
              <MarkdownView v-if="contest.content" :content="contest.content" />
              <p v-else class="content-empty">暂无比赛说明。</p>
            </div>
          </el-tab-pane>

          <el-tab-pane name="announce" label="公告 / 文件">
            <ContestAnnouncePanel :contest-id="contest.id" :can-manage="canManage" />
          </el-tab-pane>

          <el-tab-pane v-if="canViewProblems" name="problems" :label="`题目列表（${contest.problems.length}）`">
            <el-table :data="[...contest.problems].sort((a, b) => a.displayOrder - b.displayOrder)" stripe>
              <el-table-column label="#" width="70" align="center">
                <template #default="{ row }">{{ row.displayOrder }}</template>
              </el-table-column>
              <el-table-column prop="pid" label="编号" width="110" />
              <el-table-column label="题目" min-width="240">
                <template #default="{ row }">
                  <RLink
                    v-if="row.contentVisible"
                    :to="problemLinkTo(row.pid)"
                    class="prob-title-link"
                    :target="(contest.status === 'running' && !isHomework) || (contest.screenSwitchMonitor && contest.status === 'running' && !isStaff && !canManage) ? undefined : '_blank'"
                    stop
                  >{{ row.title }}</RLink>
                  <span v-else class="prob-title-link prob-locked">{{ row.title }}</span>
                  <el-icon v-if="!row.contentVisible" class="lock-icon" title="题面暂不可见">
                    <Lock />
                  </el-icon>
                </template>
              </el-table-column>
              <el-table-column prop="score" label="分值" width="90" align="right" />
              <el-table-column label="我的提交状态" width="160" align="center">
                <template #default="{ row }">
                  <el-button
                    v-if="mySubOf(row.problemId)?.recordId != null"
                    size="small"
                    text
                    type="primary"
                    :class="['my-sub-btn', `my-sub-${mySubOf(row.problemId)?.displayMode}`]"
                    @click="openMyRecord(row.problemId)"
                  >
                    {{ mySubText(row.problemId) }}
                  </el-button>
                  <span v-else class="my-sub-empty">{{ mySubText(row.problemId) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="120" align="center">
                <template #default="{ row }">
                  <RLink
                    v-if="row.contentVisible"
                    :to="problemLinkTo(row.pid)"
                    class="prob-action-link"
                    :target="(contest.status === 'running' && !isHomework) || (contest.screenSwitchMonitor && contest.status === 'running' && !isStaff && !canManage) ? undefined : '_blank'"
                    stop
                  >提交 / 查看</RLink>
                  <span v-else class="prob-action-disabled">提交 / 查看</span>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <el-tab-pane
            v-if="contest.canViewRanking !== false && (contest.status === 'ended' || isStaff || canManage)"
            name="analytics"
            label="成绩分析"
          >
            <ContestAnalyticsPanel
              :contest="contest"
              :active="activeTab === 'analytics'"
              :is-staff="isStaff || canManage"
            />
          </el-tab-pane>

          <el-tab-pane v-if="canViewProblems" name="discuss" :label="`讨论（${discussTotal}）`">
            <div class="discuss-toolbar" v-if="canPost">
              <el-button size="small" type="primary" @click="goDiscuss">发起讨论</el-button>
            </div>
            <div v-loading="discussLoading" class="discuss-body">
              <div
                v-for="d in discussions"
                :key="d.id"
                class="discuss-row"
              >
                <el-tag v-if="d.pinned" size="small" type="danger" effect="dark">置顶</el-tag>
                <el-tag v-if="d.featured" size="small" type="warning" effect="light">精华</el-tag>
                <el-tag size="small" :type="categoryTag(d.category)" effect="plain">
                  {{ categoryLabel(d.category) }}
                </el-tag>
                <RLink :to="`/discussions/${d.id}`" class="discuss-title-link">{{ d.title }}</RLink>
                <span class="discuss-meta"><UserName :user-id="d.authorId" :name="d.authorName || '匿名'" plain /> · {{ formatDateTime(d.createdAt) }}</span>
                <span class="discuss-reply oj-num">{{ d.replyCount }} 回复</span>
              </div>
              <div v-if="!discussLoading && discussions.length === 0" class="discuss-empty">
                暂无讨论，来发起第一帖吧～
              </div>
            </div>
          </el-tab-pane>

          <!-- 管理 Tab：仅管理员 / 比赛创建者可见（阶段183） -->
          <el-tab-pane v-if="canManage" name="manage" label="管理" class="manage-pane">
            <p v-if="classHomework" class="manage-muted">按班级布置的作业，可通过「编辑」调整班级范围。</p>
            <div v-else class="manage-add">
              <el-select
                v-model="addSelKeys"
                multiple
                filterable
                remote
                reserve-keyword
                clearable
                :remote-method="searchTargetsRemote"
                :loading="userSearching"
                :placeholder="studentHomework ? '搜索用户名或姓名加入学生' : '搜索用户名 / 姓名 / 班级加入参赛人'"
                class="manage-user-select"
              >
                <el-option-group v-if="userOptions.length" label="用户">
                  <el-option
                    v-for="u in userOptions"
                    :key="'u' + u.id"
                    :label="u.realname ? `${u.username} / ${u.realname}` : u.username"
                    :value="'u:' + u.id"
                  />
                </el-option-group>
                <el-option-group v-if="!studentHomework && clazzSearchOptions.length" label="班级">
                  <el-option
                    v-for="c in clazzSearchOptions"
                    :key="'c' + c.id"
                    :label="`${c.name}（${c.memberCount} 人）`"
                    :value="'c:' + c.id"
                  />
                </el-option-group>
              </el-select>
              <el-button type="primary" :loading="addingParticipants" @click="doAddParticipants">
                加入参赛人
              </el-button>
            </div>
            <el-table v-loading="manageLoading" :data="participants" stripe>
              <el-table-column label="用户" min-width="160">
                <template #default="{ row }">
                  <UserName :user-id="row.userId" :name="row.username" class="manage-user-link" plain />
                  <span v-if="row.realname" class="manage-realname"><UserName :user-id="row.userId" :name="row.realname" plain /></span>
                </template>
              </el-table-column>
              <el-table-column label="班级" min-width="130" show-overflow-tooltip>
                <template #default="{ row }">
                  <span v-if="row.clazzName">{{ row.clazzName }}</span>
                  <span v-else class="manage-muted">—</span>
                </template>
              </el-table-column>
              <el-table-column prop="submitCount" label="提交数" width="90" align="right" />
              <!-- @vue-generic {ParticipantVO} -->
              <el-table-column v-if="!isHomework" label="计入榜单" width="120" align="center">
                <template #default="{ row }">
                  <el-switch
                    v-model="row.ranked"
                    :active-value="true"
                    :inactive-value="false"
                    :loading="rankedSaving === row.userId"
                    @change="(v: any) => toggleRanked(row, !!v)"
                  />
                </template>
              </el-table-column>
              <!-- @vue-generic {ParticipantVO} -->
              <el-table-column v-if="!classHomework" label="操作" width="110" align="center">
                <template #default="{ row }">
                  <el-button size="small" type="danger" text @click="handleKick(row)">踢出</el-button>
                </template>
              </el-table-column>
            </el-table>
            <p v-if="!manageLoading && participants.length === 0" class="manage-empty">暂无参赛人。</p>
          </el-tab-pane>

          <el-tab-pane v-if="canManage && !isHomework && contest.arenaEnabled === true" name="monitor" label="监考中心">
            <ContestScreenMonitorPanel
              :contest-id="contest.id"
              :contest-title="contest.title"
              :can-rejudge="canRejudgeContest"
              :monitor-enabled="contest.screenSwitchMonitor === true"
              :active="activeTab === 'monitor'"
            />
          </el-tab-pane>
        </el-tabs>
      </el-card>
    </template>

    <!-- 就地编辑比赛（复用比赛管理页弹窗） -->
    <ContestScreenGuard
      v-if="contest"
      :contest-id="contest.id"
      :enabled="!isHomework && contest.arenaEnabled === true && contest.screenSwitchMonitor === true"
      :running="contest.status === 'running'"
      :limit="contest.screenSwitchLimit ?? 3"
      :exempt="isStaff || canManage"
    />

    <ContestEditDialog ref="contestDialogRef" @saved="load" />

    <!-- 就地发起讨论 -->
    <DiscussionEditDialog ref="discDialogRef" @created="onDiscussionCreated" />

    <!-- 本场比赛全部提交情况（阶段179/180） -->
    <ContestSubmissionsDialog ref="subDialogRef" :can-rejudge="canRejudgeContest" />

    <!-- 记录详情弹窗（题目列表「我的提交状态」列，阶段180） -->
    <RecordDetailDialog ref="myDetailRef" />
  </div>
</template>

<style scoped>
.contest-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 16px;
}

.contest-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.contest-back-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 6px 10px;
  color: var(--el-text-color-primary);
  font-size: 14px;
  border-radius: 4px;
  transition: background-color 0.15s, color 0.15s;
  text-decoration: none;
}
.contest-back-btn:hover {
  background-color: var(--el-fill-color-light);
  color: var(--el-color-primary);
  text-decoration: none;
}

.contest-title {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
}

.contest-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.contest-ranking-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 15px;
  font-size: 14px;
  color: var(--el-button-text-color);
  background-color: var(--el-button-bg-color);
  border: 1px solid var(--el-button-border-color);
  border-radius: 4px;
  transition: all 0.1s;
  text-decoration: none;
  white-space: nowrap;
}
.contest-ranking-btn:hover {
  color: var(--el-button-hover-text-color);
  background-color: var(--el-button-hover-bg-color);
  border-color: var(--el-button-hover-border-color);
  text-decoration: none;
}

.contest-desc {
  margin-bottom: 16px;
}

.contest-content {
  color: var(--oj-text-secondary);
  line-height: 1.7;
}

.content-empty {
  padding: 22px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.tab-card {
  margin-top: 16px;
}

.hint-card {
  margin-top: 16px;
}

.view-hint {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 18px 0;
  color: var(--oj-text-muted);
  font-size: 13.5px;
}

.hint-icon {
  font-size: 18px;
}

.discuss-toolbar {
  display: flex;
  justify-content: flex-end;
  margin-bottom: 8px;
}

.discuss-body {
  min-height: 48px;
}

.discuss-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 6px;
  border-bottom: 1px dashed var(--oj-border);
  cursor: pointer;
  transition: background-color 0.12s;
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

.discuss-title-link {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--oj-text);
  font-size: 14px;
}
.discuss-title-link:hover {
  color: var(--oj-accent);
  text-decoration: underline;
  text-underline-offset: 2px;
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

.discuss-empty {
  padding: 22px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.lock-icon {
  margin-left: 6px;
  color: var(--oj-text-muted);
  vertical-align: middle;
}

.prob-title-link {
  color: var(--el-color-primary);
  cursor: pointer;
}

.prob-title-link:hover {
  text-decoration: underline;
}

.prob-title-link.prob-locked {
  color: var(--oj-text-muted);
  cursor: not-allowed;
  text-decoration: none;
}

.prob-action-link {
  color: var(--el-color-primary);
  font-size: 13px;
}
.prob-action-link:hover {
  text-decoration: underline;
}

.prob-action-disabled {
  color: var(--oj-text-muted);
  font-size: 13px;
  cursor: not-allowed;
}

.my-sub-empty {
  color: var(--oj-text-muted);
  font-size: 13px;
}

.my-sub-ac {
  color: var(--oj-success) !important;
  font-weight: 600;
}

.my-sub-blind {
  color: var(--oj-text-secondary) !important;
}

/* ---- 管理 Tab（阶段183） ---- */
.manage-add {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}

.manage-user-select {
  width: 360px;
  max-width: 100%;
}

.manage-realname {
  margin-left: 8px;
  color: var(--oj-text-muted);
  font-size: 12.5px;
}

.manage-user-link {
  color: var(--el-color-primary);
}
.manage-user-link:hover {
  text-decoration: underline;
}

.manage-muted {
  color: var(--oj-text-muted);
}

.manage-empty {
  padding: 22px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}
</style>
