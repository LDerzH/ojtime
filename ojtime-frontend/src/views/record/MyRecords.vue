<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { RefreshLeft, Search } from '@element-plus/icons-vue'
import { listRecords } from '@/api/record'
import { listClazz } from '@/api/clazz'
import { searchUsers } from '@/api/message'
import type { ClazzListItemVO, RecordDetailVO } from '@/types/api'
import StatusTag from '@/components/StatusTag.vue'
import RLink from '@/components/RLink.vue'
import { useUserStore } from '@/stores/user'

defineOptions({ name: 'MyRecords' })

import { formatDateTime, formatMemoryKb, formatTimeMs } from '@/utils/format'
import { statusLabel } from '@/utils/judge'
import { useListQuery } from '@/composables/useListQuery'

/**
 * 我的提交 / 某人提交。
 *
 * - 筛选栏：状态 / 语言 / 题目关键词 / 时间范围 /（有查看他人代码权限）用户 / 班级；
 * - 支持从个人主页「查看全部」带 `?uid=` 进入，查看公开用户的记录；
 * - 目标用户关闭了公开开关时，后端返回 403，页面展示友好提示。
 *
 * URL 短名：page, size, status, lang, kw(关键字), uid(用户ID), cid(比赛ID), clazzId(班级ID), pid(题目ID), from, to
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

/** 是否具备「查看他人提交」权限（教师/管理员） */
const canViewStaff = computed(() => userStore.can('record.view.staff'))

const loading = ref(false)
const items = ref<RecordDetailVO[]>([])
const total = ref(0)
/** 加载失败（网络/服务异常） */
const loadFailed = ref(false)
/** 无权限查看（目标用户未公开记录） */
const denied = ref(false)

// 列表状态全部进 URL
const { state, reset: resetQuery } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
    status: '',
    lang: '',
    kw: '',
    uid: undefined as number | undefined, // 未设置 = undefined（空框不显示 0）
    cid: undefined as number | undefined, // 比赛 ID（未设置 = undefined）
    pid: undefined as number | undefined, // 题目 ID（未设置 = undefined）
    clazzId: undefined as number | undefined,
    from: '',
    to: '',
  },
  debounceKeys: ['kw'],
  // 兼容旧链接：/records?userId=&problemId=&contestId=（旧长名 → 短名 uid/pid/cid）
  // 由 useListQuery 在初始化时统一迁移（2026-10-20 修复：此前在组件内手改 state，
  // 会与 URL 反向同步赛跑，导致旧参数名链接筛选全丢 → 显示全量记录、用户框显示 0）。
  legacyMap: { userId: 'uid', problemId: 'pid', contestId: 'cid' },
})

/** 日期范围（与 state.from/state.to 双向同步） */
const dateRange = ref<string[] | null>(null)
/** 比赛 ID 输入框原始值（字符串） */
const contestRaw = ref('')
/** 目标用户展示名 */
const viewingUname = ref('')

// state.from/state.to → dateRange 同步
watch([() => state.from, () => state.to], ([f, t]) => {
  if (f && t) {
    dateRange.value = [f, t]
  } else {
    dateRange.value = null
  }
}, { immediate: true })

// dateRange → state.from/state.to 同步
watch(dateRange, (val) => {
  if (val && val.length === 2) {
    state.from = val[0]
    state.to = val[1]
  } else {
    state.from = ''
    state.to = ''
  }
})

// state.cid → contestRaw 同步（数字 → 字符串）
watch(() => state.cid, (val) => {
  contestRaw.value = (val ?? 0) > 0 ? String(val) : ''
}, { immediate: true })

// contestRaw → state.cid 同步（字符串 → 数字，仅有效数字）
watch(contestRaw, (val) => {
  const n = Number(val)
  if (val.trim() !== '' && Number.isInteger(n) && n > 0) {
    if (state.cid !== n) state.cid = n
  } else {
    if (state.cid != null) state.cid = undefined
  }
})

/** 状态筛选项（含判题中） */
const statusOptions = [
  'AC',
  'WA',
  'TLE',
  'MLE',
  'RE',
  'CE',
  'SE',
  'CANCELED',
  'WAITING',
  'JUDGING',
].map((v) => ({ value: v, label: `${v} ${statusLabel(v)}` }))

const clazzOptions = ref<ClazzListItemVO[]>([])
const clazzLoading = ref(false)
const clazzLoadFailed = ref(false)

async function loadClasses() {
  if (!canViewStaff.value || clazzLoading.value) return
  clazzLoading.value = true
  clazzLoadFailed.value = false
  try {
    const options: ClazzListItemVO[] = []
    let page = 1
    while (true) {
      const result = await listClazz({ page, size: 100 })
      options.push(...result.items)
      if (!result.items.length || page * result.size >= result.total) break
      page++
    }
    clazzOptions.value = options
  } catch {
    clazzLoadFailed.value = true
  } finally {
    clazzLoading.value = false
  }
}

watch(canViewStaff, (allowed) => {
  if (allowed) void loadClasses()
}, { immediate: true })

/** 用户远程搜索（仅教师/管理员可用） */
interface UserOption {
  id: number
  username: string
  realname?: string | null
}
const userOptions = ref<UserOption[]>([])
const userSearching = ref(false)

async function remoteSearchUser(kw: string) {
  const k = kw.trim()
  if (!k) {
    userOptions.value = []
    return
  }
  userSearching.value = true
  try {
    userOptions.value = (await searchUsers(k)) as UserOption[]
  } catch {
    userOptions.value = []
  } finally {
    userSearching.value = false
  }
}

function onUserChange(val: number) {
  const opt = userOptions.value.find((o) => o.id === val)
  viewingUname.value = opt ? opt.realname || opt.username : ''
}

/** 是否正在查看「他人」的记录：
 * 仅当“已登录且用户信息就绪”且 uid 存在、且不等于本人 id 时才算他人。
 * 本人 / uid 为空 / 用户信息尚未就绪 → 一律按「自己」处理（不显示他人提示）。 */
const viewingOther = computed(() => {
  const me = userStore.userInfo?.id
  return me != null && targetUid.value != null && targetUid.value !== me
})

const viewingLabel = computed(
  () =>
    viewingUname.value ||
    resolvedUserName.value ||
    (targetUid.value != null ? `用户 #${targetUid.value}` : ''),
)

/** 统一取正整数筛选值：NaN/0/负数/未设置 → undefined（『全部』） */
function posInt(v: unknown): number | undefined {
  const n = Number(v)
  return Number.isInteger(n) && n > 0 ? n : undefined
}

/** 目标用户 id（合法正整数，否则视为未设置） */
const targetUid = computed(() => posInt(state.uid))
/** 目标题目 id（合法正整数，否则视为未设置） */
const targetPid = computed(() => posInt(state.pid))
/** 比赛/作业 id */
const targetCid = computed(() => posInt(state.cid))

function buildParams() {
  const params: NonNullable<Parameters<typeof listRecords>[0]> = { page: state.page, size: state.size }
  if (state.status) params.status = state.status
  if (state.lang) params.language = state.lang
  if (state.kw.trim()) params.keyword = state.kw.trim()
  if (state.from && state.to) {
    params.from = state.from
    params.to = state.to
  }
  if (targetUid.value != null) params.userId = targetUid.value
  if (canViewStaff.value) params.clazzId = posInt(state.clazzId)
  // 比赛/作业 ID：纯数字精确匹配
  if (targetCid.value != null) params.contestId = targetCid.value
  // 题目 ID 精确筛选
  if (targetPid.value != null) params.problemId = targetPid.value
  return params
}

let loadId = 0
async function load() {
  const requestId = ++loadId
  loading.value = true
  loadFailed.value = false
  denied.value = false
  try {
    const data = await listRecords(buildParams())
    if (requestId !== loadId) return
    items.value = data.items
    total.value = data.total
    resolveLabelsFromItems(data.items)
  } catch (e) {
    if (requestId !== loadId) return
    items.value = []
    total.value = 0
    const status = (e as { response?: { status?: number } })?.response?.status
    if (status === 403) {
      denied.value = true
    } else {
      loadFailed.value = true
    }
  } finally {
    if (requestId === loadId) loading.value = false
  }
}

/** 从列表结果中解析「用户名」「题目名」用于顶部提示（数据自带，无需额外请求）。
 * 列表为空时降级为「用户 #id / 题目 #id」。 */
const resolvedUserName = ref('')
const resolvedProblemLabel = ref('')
function resolveLabelsFromItems(list: RecordDetailVO[]) {
  // 用户名
  if (targetUid.value != null) {
    const row = list.find((r) => r.userId === targetUid.value)
    resolvedUserName.value = row ? (row.realname || row.username || '') : ''
  } else {
    resolvedUserName.value = ''
  }
  // 题目名（优先「题号 · 标题」，兼顾两者）
  if (targetPid.value != null) {
    // 1) 跳转来源带过来的题号/题名（最可靠：不依赖列表是否有记录）
    const qPpid = typeof route.query.ppid === 'string' ? route.query.ppid : ''
    const qPtitle = typeof route.query.ptitle === 'string' ? route.query.ptitle : ''
    if (qPpid || qPtitle) {
      resolvedProblemLabel.value = qPtitle ? `${qPpid} ${qPtitle}`.trim() : qPpid
      return
    }
    // 2) 从列表行取
    const row = list.find((r) => r.problemId === targetPid.value)
    if (row) {
      resolvedProblemLabel.value = row.problemTitle
        ? `${row.problemPid ?? ''} ${row.problemTitle}`.trim()
        : (row.problemPid ?? '')
    } else {
      resolvedProblemLabel.value = ''
    }
  } else {
    resolvedProblemLabel.value = ''
  }
}

function onSearch() {
  state.page = 1
  load()
}

function onReset() {
  resetQuery()
  dateRange.value = null
  contestRaw.value = ''
  viewingUname.value = ''
}

/** 「返回我的提交」：清掉目标用户，回到本人视角 */
function backToMine() {
  state.uid = undefined
  contestRaw.value = ''
  viewingUname.value = ''
}

/** 清除题目筛选 */
function clearProblemFilter() {
  state.pid = undefined
}

function goDetail(row: RecordDetailVO) {
  router.push(`/records/${row.id}`)
}

watch(() => route.query, load, { deep: true })

onMounted(() => {
  load()
})
</script>

<template>
  <div class="my-records">
    <div class="page-head">
      <div class="oj-eyebrow">judge.records</div>
      <h1 class="page-title">{{ viewingOther ? '提交记录' : '我的提交' }}</h1>
      <p class="page-sub">
        {{
          viewingOther
            ? `正在查看 ${viewingLabel} 的提交记录，点击任意一行可查看详情。`
            : '这里记录你的每一次提交与判题结果，点击任意一行可查看详情。'
        }}
      </p>
      <p class="status-legend">
        状态：AC 通过 · WA 答案错误 · PE 格式错误 · TLE 超时 · MLE 超内存 ·
        RE 运行错误 · CE 编译错误 · SE 系统错误 · CANCELED 已取消成绩
      </p>
    </div>

    <!-- 筛选栏 -->
    <el-card shadow="never" class="filter-card">
      <div class="filter-head">
        <span class="filter-title">筛选</span>
        <div class="f-actions">
          <el-button type="primary" :icon="Search" @click="onSearch">查询</el-button>
          <el-button :icon="RefreshLeft" @click="onReset">重置</el-button>
        </div>
      </div>
      <el-form :inline="true" class="filter-form" @submit.prevent>
        <el-form-item label="状态">
          <el-select v-model="state.status" placeholder="全部" clearable class="f-status">
            <el-option
              v-for="s in statusOptions"
              :key="s.value"
              :label="s.label"
              :value="s.value"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="语言">
          <el-select v-model="state.lang" placeholder="全部" clearable class="f-lang">
            <el-option label="C++" value="cpp" />
            <el-option label="Python" value="python" />
            <el-option label="Java" value="java" />
          </el-select>
        </el-form-item>

        <el-form-item label="题目">
          <el-input
            v-model="state.kw"
            placeholder="题号或题名"
            clearable
            class="f-kw"
            @keyup.enter="onSearch"
          />
        </el-form-item>

        <el-form-item label="比赛/作业">
          <el-input
            v-model="contestRaw"
            placeholder="比赛/作业 ID"
            clearable
            class="f-contest"
            @keyup.enter="onSearch"
          />
        </el-form-item>

        <el-form-item v-if="canViewStaff" label="教学班">
          <el-select
            v-model="state.clazzId"
            filterable
            clearable
            :loading="clazzLoading"
            :no-data-text="clazzLoadFailed ? '班级加载失败，请重新打开下拉框重试' : '暂无可选班级'"
            placeholder="全部班级"
            class="f-clazz"
            @change="state.page = 1"
            @visible-change="(open) => { if (open && clazzLoadFailed) void loadClasses() }"
          >
            <el-option
              v-for="clazz in clazzOptions"
              :key="clazz.id"
              :label="clazz.gradeName ? `${clazz.gradeName} · ${clazz.name}` : clazz.name"
              :value="clazz.id"
            />
          </el-select>
        </el-form-item>

        <el-form-item v-if="canViewStaff" label="用户">
          <el-select
            v-model="state.uid"
            filterable
            remote
            clearable
            :remote-method="remoteSearchUser"
            :loading="userSearching"
            placeholder="用户名/实名/ID"
            class="f-user"
            @change="onUserChange"
          >
            <el-option
              v-for="u in userOptions"
              :key="u.id"
              :label="u.realname ? `${u.realname}（${u.username}）` : u.username"
              :value="u.id"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="时间" class="f-date-item">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            class="f-date"
          />
        </el-form-item>
      </el-form>

      <div v-if="viewingOther" class="scope-hint">
        <span>正在查看 <b><UserName :user-id="targetUid" :name="viewingLabel" plain /></b> 的提交记录</span>
        <el-button link type="primary" size="small" @click="backToMine">返回我的提交</el-button>
      </div>

      <div v-if="targetPid != null" class="scope-hint">
        <span>已按题目筛选：<b>{{ resolvedProblemLabel || `#${targetPid}` }}</b></span>
        <el-button link type="primary" size="small" @click="clearProblemFilter">清除题目筛选</el-button>
      </div>
    </el-card>

    <el-card shadow="never">
      <div v-if="denied" class="empty-wrap">
        <el-empty description="该用户未公开提交记录">
          <template #description>
            <p>该用户未公开提交记录。</p>
            <p class="hint">对方关闭了「提交记录公开」开关，仅本人与教师/管理员可见。</p>
          </template>
          <el-button type="primary" plain @click="backToMine">返回我的提交</el-button>
        </el-empty>
      </div>

      <div v-else-if="loadFailed" class="empty-wrap">
        <el-empty description="提交列表加载失败">
          <template #description>
            <p>提交列表加载失败。</p>
            <p class="hint">请稍后重试，或刷新页面。</p>
          </template>
          <el-button type="primary" plain @click="load">重试</el-button>
        </el-empty>
      </div>

      <template v-else>
        <el-table v-if="items.length" v-loading="loading" :data="items" stripe @row-click="goDetail">
          <el-table-column label="提交人" width="140" show-overflow-tooltip>
            <template #default="{ row }">
              <RLink
                v-if="row.userId"
                :to="`/user/${row.userId}`"
                class="submitter-link"
                :class="{ 'cheater': row.flaggedCheater }"
                stop
              ><UserName :user-id="row.userId" :name="row.realname || row.username || `#${row.userId}`" plain no-profile /></RLink>
              <span v-else class="oj-num">-</span>
            </template>
          </el-table-column>
          <el-table-column label="题目" min-width="220" show-overflow-tooltip>
            <template #default="{ row }">
              <span class="oj-num prob-pid">#{{ row.problemPid }}</span>
              <span class="prob-title">{{ row.problemTitle || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="120">
            <template #default="{ row }">
              <StatusTag :status="row.status" :blind="row.blind" />
            </template>
          </el-table-column>
          <el-table-column label="得分" width="90" align="right" class-name="oj-num">
            <template #default="{ row }">{{ row.blind ? '未知' : (row.score ?? '-') }}</template>
          </el-table-column>
          <el-table-column prop="language" label="语言" width="100" />
          <el-table-column label="耗时" width="110" align="right" class-name="oj-num">
            <template #default="{ row }">{{ row.blind ? '未知' : formatTimeMs(row.timeMs) }}</template>
          </el-table-column>
          <el-table-column label="内存" width="110" align="right" class-name="oj-num">
            <template #default="{ row }">{{ row.blind ? '未知' : formatMemoryKb(row.memoryKb) }}</template>
          </el-table-column>
          <el-table-column label="提交时间" min-width="160" class-name="oj-num">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
        </el-table>

        <el-empty v-else-if="!loading" description="没有符合条件的提交记录">
          <template #description>
            <p>没有符合条件的提交记录。</p>
            <p class="hint">试试调整筛选条件，或点击「重置」查看全部。</p>
          </template>
        </el-empty>

        <div v-if="items.length" class="pager">
          <el-pagination
            v-model:current-page="state.page"
            v-model:page-size="state.size"
            :total="total"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next, jumper"
            @current-change="load"
            @size-change="load"
          />
        </div>
      </template>
    </el-card>
  </div>
</template>

<style scoped>
.empty-wrap .hint,
.hint {
  color: var(--oj-text-muted);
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

.page-sub {
  margin: 8px 0 0;
  color: var(--oj-text-secondary);
  font-size: 14px;
}

.status-legend {
  margin: 6px 0 0;
  color: var(--oj-text-muted);
  font-size: 12.5px;
  line-height: 1.6;
}

/* 筛选栏 */
.filter-card {
  margin-bottom: 16px;
}

.filter-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.filter-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--oj-text);
}

.f-actions {
  display: flex;
  gap: 8px;
}

/* 表单网格：控件等宽对齐，两行匀整 */
.filter-form {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px 16px;
  align-items: center;
}

.filter-form :deep(.el-form-item) {
  margin: 0;
  display: flex;
  min-width: 0;
}

.filter-form :deep(.el-form-item__label) {
  flex: 0 0 auto;
  white-space: nowrap;
}

.filter-form :deep(.el-form-item__content) {
  flex: 1;
  min-width: 0;
}

/* 控件占满格宽，行内对齐 */
.f-status,
.f-lang,
.f-kw,
.f-contest,
.f-user,
.f-clazz,
.f-date {
  width: 100%;
}

/* 时间范围占两格，用户占一格 */
.f-date-item {
  grid-column: span 2;
}

.filter-form :deep(.el-date-editor) {
  width: 100%;
}

.scope-hint {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding: 8px 12px;
  margin-top: 4px;
  font-size: 13px;
  color: var(--oj-text-secondary);
  background-color: var(--el-fill-color-light);
  border-radius: 3px;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

:deep(.el-table__row) {
  cursor: pointer;
}

/* 题目列：编号（次要）+ 题目名（主） */
.prob-pid {
  color: var(--oj-text-muted, #909399);
  font-size: 13px;
  margin-right: 8px;
}

.prob-title {
  color: var(--oj-text);
}

.submitter-link {
  font-weight: 500;
}

.submitter-link.cheater {
  color: var(--oj-text-muted) !important;
  text-decoration: line-through;
  text-decoration-color: var(--oj-text-muted);
  text-decoration-thickness: 1px;
}

/* 窄屏：单列堆叠，避免溢出 */
@media (max-width: 960px) {
  .filter-form {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .f-date-item {
    grid-column: span 2;
  }
}

@media (max-width: 683px) {
  .filter-form {
    grid-template-columns: 1fr;
  }
  .f-date-item {
    grid-column: span 1;
  }
  .page-title {
    font-size: 24px;
  }
  .pager {
    justify-content: center;
  }
}
</style>
