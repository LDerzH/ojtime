<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import {
  Checked,
  Collection,
  Files,
  Lock,
  MagicStick,
  Medal,
  Picture,
  Refresh,
  Setting,
  Tickets,
  TrendCharts,
  Trophy,
  User,
  BellFilled,
  Warning,
} from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { getUiPrefs, saveUiPrefs } from '@/api/uiPref'
import { USER_DIRECTORY_PERMISSIONS, AI_MANAGEMENT_PERMISSIONS, AUDIT_CENTER_PERMISSIONS } from '@/constants/adminPermissions'
import RLink from '@/components/RLink.vue'

/**
 * 管理控制台 —— 聚齐所有管理入口的宫格卡片页。
 *
 * - 卡片按权限点过滤：只有 `userStore.can(perm)` 为真的卡才显示。
 * - 一个权限都没有时不白屏，给「无管理权限」提示并引导回首页。
 * - 风格：纸张风 + --oj-* token，亮暗双主题，与首页快捷入口磁贴一致。
 */
const userStore = useUserStore()

/** 四区归属（信息架构重构二期）：教学 / 用户与风控 / 运营 / 系统 */
type ZoneKey = 'teaching' | 'plan' | 'risk' | 'ops' | 'system'

interface AdminCard {
  path: string
  title: string
  /** 一句人话说明「这是什么」 */
  desc: string
  /** 需要的权限点（字符串 = 单点；数组 = 命中任一即可） */
  perm: string | string[]
  icon: unknown
  /** 所属分区 */
  zone: ZoneKey
}

/** 分区元数据（顺序即展示顺序） */
const ZONES: { key: ZoneKey; title: string; sub: string }[] = [
  { key: 'teaching', title: '教学管理', sub: '布置作业、维护题库与班级、查看学生进度' },
  // 2026-11-18 plan 模块未整体上线，学习规划分区摘除（卡片同步摘除），后端部署齐后恢复
  // { key: 'plan', title: '学习规划', sub: '精编知识点、题目标注与班级掌握看板，支撑个性化训练任务' },
  { key: 'risk', title: '用户与风控', sub: '名册实名、审核队列、违规处置、积分与角色' },
  { key: 'ops', title: '运营', sub: '通知触达与站点展示位、文件资产' },
  { key: 'system', title: '系统运维', sub: '判题配置、运行监控、备份与全局设置' },
]

/** 管理控制台卡片（二期：按「教学 / 用户与风控 / 运营 / 系统」四区组织；perm 判定逻辑保持不变） */
const otherCards: AdminCard[] = [
  // —— 教学区 ——
  {
    path: '/admin/contests',
    title: '作业与比赛',
    desc: '新建和管理作业、比赛',
    perm: 'contest.create',
    icon: Trophy,
    zone: 'teaching',
  },
  {
    path: '/admin/training',
    title: '题单管理',
    desc: '编排和维护题单',
    perm: 'training.create',
    icon: Collection,
    zone: 'teaching',
  },
  {
    path: '/admin/problems',
    title: '题目管理',
    desc: '维护题面、测试数据和题目配置',
    perm: 'problem.create',
    icon: Files,
    zone: 'teaching',
  },
  {
    path: '/admin/stats',
    title: '学习进度',
    desc: '查看班级与学生的做题进度',
    perm: 'stats.view',
    icon: TrendCharts,
    zone: 'teaching',
  },
  {
    path: '/admin/contest-mode',
    title: '比赛模式',
    desc: '备赛名单管理：文件夹提交 + freopen 校验',
    perm: 'user.manage',
    icon: Trophy,
    zone: 'risk',
  },
  {
    path: '/admin/tags',
    title: '标签管理',
    desc: '维护规范标签与题目挂标',
    perm: 'problem.tag',
    icon: Collection,
    zone: 'teaching',
  },
  {
    path: '/admin/judge-config',
    title: '测评配置',
    desc: '判题机参数：输出限制、资源限制、判题并发等，改完即生效',
    perm: '',
    icon: Setting,
    zone: 'system',
  },
  {
    path: '/admin/grade-clazz',
    title: '年级班级',
    desc: '维护年级字典与教学班',
    perm: ['grade.manage', 'clazz.create'],
    icon: Tickets,
    zone: 'teaching',
  },
  // 2026-11-18 plan 模块未整体上线，卡片摘除（后端部署齐后恢复）
  //   {
  //     path: '/admin/plan/kps',
  //     title: '知识点维护',
  //     desc: '精编知识点清单、前置关系与标签导入，学习规划的数据地基',
  //     perm: ['plan.kp.manage', 'plan.board.view'],
  //     icon: Collection,
  //     zone: 'plan',
  //   },
  //   {
  //     path: '/admin/plan/label',
  //     title: '题目标注',
  //     desc: '题目与知识点/档位标注，服务端分页，支持批量与难度换算',
  //     perm: 'plan.label.manage',
  //     icon: Tickets,
  //     zone: 'plan',
  //   },
  //   {
  //     path: '/admin/plan/board',
  //     title: '掌握看板',
  //     desc: '班级学生 × 知识点四态掌握表、单点明细与 CSV 导出',
  //     perm: 'plan.board.view',
  //     icon: TrendCharts,
  //     zone: 'plan',
  //   },

  // —— 用户与风控区 ——
  {
    // 信息架构重构一期：四类审核（内容/私信/头像/举报）聚合待办
    path: '/admin/review-todo',
    title: '待办工作台',
    desc: '内容复审 / 私信复审 / 头像审核 / 举报处理，一个队列全部处理',
    perm: ['discuss.moderate', 'content.moderate', 'user.view'],
    icon: BellFilled,
    zone: 'risk',
  },
  {
    path: '/admin/users',
    title: '用户名册',
    desc: '管理用户、角色与账号状态',
    perm: USER_DIRECTORY_PERMISSIONS,
    icon: User,
    zone: 'risk',
  },
  {
    path: '/admin/realname',
    title: '实名审核',
    desc: '审核实名申请与三态角色绑定',
    perm: 'realname.review',
    icon: Checked,
    zone: 'risk',
  },
  {
    path: '/admin/oj-rating',
    title: 'OJ 积分',
    desc: '综合排行参数配置与全量重算',
    perm: 'system.setting',
    icon: TrendCharts,
    zone: 'risk',
  },
  {
    path: '/admin/roles',
    title: '角色管理',
    desc: '自定义角色与权限点自由组合',
    perm: 'role.manage',
    icon: Lock,
    zone: 'risk',
  },

  // —— 运营区 ——
  {
    path: '/admin/force-notice',
    title: '强制通知',
    desc: '群发不可关闭的弹窗消息（赛时/重要）',
    perm: 'message.send',
    icon: BellFilled,
    zone: 'ops',
  },
  {
    path: '/admin/banners',
    title: '横幅管理',
    desc: '维护首页横幅与跳转链接',
    perm: 'banner.manage',
    icon: Picture,
    zone: 'ops',
  },
  {
    path: '/admin/badges',
    title: '徽章管理',
    desc: '定义徽章与发放规则',
    perm: 'badge.manage',
    icon: Medal,
    zone: 'ops',
  },
  {
    path: '/admin/files',
    title: '文件管理',
    desc: '站点图床文件与用户上传文件，可查引用与清理',
    perm: 'file.manage',
    icon: Files,
    zone: 'ops',
  },

  // —— 系统区 ——
  {
    // 2026-11-20：教师个人 AI 配置独立成页（不再共享站点 AI）
    path: '/admin/my-ai',
    title: '我的 AI 配置',
    desc: '配置你自己的 AI 服务（baseUrl / 模型 / API Key），AI 拟题与学习路线都使用它',
    perm: ['identity.teacher', 'identity.admin'],
    icon: Setting,
    zone: 'system',
  },
  {
    path: '/admin/ai-hub',
    title: 'AI 管理',
    desc: 'AI 造题 / 答疑配置，一站管理所有 AI 功能',
    // 2026-11-11 旧训练模块下线：训练AI授权 Tab 已移除，同步摘掉 train.ai.grant 权限点
    perm: AI_MANAGEMENT_PERMISSIONS,
    icon: MagicStick,
    zone: 'system',
  },
  {
    path: '/admin/audit-center',
    title: '审核中心',
    desc: '内容审核 / 用户风控 / 敏感词 / 字数限制，审核管理全入口',
    perm: AUDIT_CENTER_PERMISSIONS,
    icon: Warning,
    zone: 'risk',
  },
  {
    path: '/admin/system-tools',
    title: '系统工具',
    desc: '运行监控 / 审计 / 备份恢复，站点运维工具箱',
    perm: ['system.monitor', 'system.audit', 'system.backup'],
    icon: Setting,
    zone: 'system',
  },
  {
    path: '/admin/settings',
    title: '系统设置',
    desc: '站点名称、外观与全局参数',
    perm: 'system.setting',
    icon: Setting,
    zone: 'system',
  },
]

/** 按权限过滤（perm 为空串表示仅站点所有者可见） */
const visibleOther = computed(() =>
  otherCards.filter((c) =>
    c.perm === '' ? userStore.userInfo?.isOwner === true : userStore.can(c.perm),
  ),
)

// ---------------------------------------------------------------------------
// 卡片自定义顺序（192）
// persisting 到后端 /api/me/ui-prefs，按用户保存 → 换设备/浏览器也一致。
// ---------------------------------------------------------------------------

/** 后端保存的 path 顺序（跨设备一致；未保存过为空）。 */
const persisted = ref<string[]>([])
/** 当前渲染顺序（拖拽时实时变更，松手后持久化）。 */
const displayPaths = ref<string[]>([])
/** 是否正在拖拽（拖拽中高亮 + 暂停外部重排）。 */
const dragging = ref(false)
/** 当前被拖动卡片的 path。 */
const dragPath = ref('')
/** 本次拖拽所属分区（二期：拖拽仅限同分区内重排，不跨区）。 */
let dragZone: ZoneKey | '' = ''
/** 本次拖拽开始时的快照（用于取消还原）。 */
let dragOriginal: string[] = []
/** 本次拖拽是否真正落下（未落下视为取消）。 */
let dropped = false

/**
 * 合并出最终顺序：
 * - persisted 中「仍可见」的 path 按保存顺序排在前（已失效/无权限的 path 忽略）；
 * - 其余卡片（新增的、或从未保存过的）按默认顺序补在后。
 */
function mergeOrder(pref: string[], visiblePaths: string[]): string[] {
  const visSet = new Set(visiblePaths)
  const seen = new Set<string>()
  const out: string[] = []
  for (const p of pref) {
    if (visSet.has(p) && !seen.has(p)) {
      seen.add(p)
      out.push(p)
    }
  }
  for (const p of visiblePaths) {
    if (!seen.has(p)) {
      seen.add(p)
      out.push(p)
    }
  }
  return out
}

/** 依据 persisted + 当前可见卡片，重算渲染顺序。 */
function applyOrder() {
  displayPaths.value = mergeOrder(
    persisted.value,
    visibleOther.value.map((c) => c.path),
  )
}

// 首次即时应用（避免先渲染空态）；权限集合变化时（非拖拽中）重排。
watch(
  visibleOther,
  () => {
    if (!dragging.value) applyOrder()
  },
  { immediate: true },
)

const cardByPath = computed(() => {
  const m = new Map<string, AdminCard>()
  otherCards.forEach((c) => m.set(c.path, c))
  return m
})

/** 分区 → 最终渲染卡片（沿用全局自定义顺序，仅按 zone 过滤；空分区不渲染）。 */
const cardsByZone = computed(() => {
  const m = new Map<ZoneKey, AdminCard[]>()
  for (const z of ZONES) m.set(z.key, [])
  for (const p of displayPaths.value) {
    const c = cardByPath.value.get(p)
    if (c) m.get(c.zone)!.push(c)
  }
  return m
})

/** 最终渲染卡片（按自定义顺序；失效 path 已在上游剔除）。 */
const displayCards = computed(() =>
  displayPaths.value
    .map((p) => cardByPath.value.get(p))
    .filter((c): c is AdminCard => !!c),
)

onMounted(async () => {
  try {
    const res = await getUiPrefs()
    persisted.value = Array.isArray(res?.adminCardOrder) ? res.adminCardOrder : []
  } catch {
    // 404 / 网络异常等一律按「无偏好」处理，不阻塞控制台
    persisted.value = []
  }
  if (!dragging.value) applyOrder()
})

/** 把当前顺序保存到后端（顺序未变化则跳过请求）。 */
async function persistOrder() {
  const snapshot = [...displayPaths.value]
  if (JSON.stringify(snapshot) === JSON.stringify(persisted.value)) return
  try {
    await saveUiPrefs(snapshot)
    persisted.value = snapshot
  } catch {
    // 请求拦截器已提示；回退到已保存顺序，避免界面与后端不一致
    applyOrder()
  }
}

/** 恢复默认顺序（保存空数组）。 */
async function resetOrder() {
  try {
    await saveUiPrefs([])
    persisted.value = []
  } catch {
    return
  }
  applyOrder()
}

// -------- 原生 HTML5 拖拽（不引入新依赖；按 path 定位，重排后仍稳定）--------

function onDragStart(path: string, e: DragEvent) {
  dragging.value = true
  dragPath.value = path
  dragZone = cardByPath.value.get(path)?.zone ?? ''
  dragOriginal = [...displayPaths.value]
  dropped = false
  if (e.dataTransfer) {
    e.dataTransfer.effectAllowed = 'move'
    try {
      e.dataTransfer.setData('text/plain', path)
    } catch {
      /* 某些环境不支持 setData，忽略 */
    }
  }
}

/**
 * 拖到某张卡片上：把被拖项移动到该卡片位置（实时视觉反馈）。
 * 二期起仅限同分区内重排：跨分区悬停直接忽略，避免把卡片拖出所属分区。
 */
function onDragOver(path: string) {
  if (!dragging.value || !dragPath.value || path === dragPath.value) return
  const targetCard = cardByPath.value.get(path)
  if (!targetCard || targetCard.zone !== dragZone) return
  // 在「本分区子序列」内做 splice，再按原分区槽位合并回全局顺序
  const zonePaths = displayPaths.value.filter(
    (p) => cardByPath.value.get(p)?.zone === dragZone,
  )
  const from = zonePaths.indexOf(dragPath.value)
  const to = zonePaths.indexOf(path)
  if (from < 0 || to < 0) return
  zonePaths.splice(from, 1)
  zonePaths.splice(to, 0, dragPath.value)
  const zoneSet = new Set(zonePaths)
  const next: string[] = []
  let zi = 0
  for (const p of displayPaths.value) {
    if (zoneSet.has(p)) next.push(zonePaths[zi++])
    else next.push(p)
  }
  displayPaths.value = next
}

function onDrop() {
  if (!dragging.value) return
  // 最终位置已由最后一次 dragover 定格，这里只标记「已落下」
  dropped = true
}

async function onDragEnd() {
  if (!dragging.value) return
  dragging.value = false
  dragPath.value = ''
  dragZone = ''
  if (!dropped) {
    // 拖拽被取消（如按 Esc）→ 还原
    displayPaths.value = dragOriginal
    return
  }
  await persistOrder()
}

/* ---------------- 站长设置（仅站点所有者可见，不入权限表） ---------------- */
const isOwner = computed(() => userStore.userInfo?.isOwner === true)
</script>

<template>
  <div class="admin-home">
    <div class="page-head">
      <div class="page-head-main">
        <div class="oj-eyebrow">teacher.console</div>
        <h1 class="page-title">管理控制台</h1>
        <p class="page-sub">常用入口就这几个，点卡片直达对应功能页。卡片可拖拽调整顺序，顺序会保存到你的账号。</p>
      </div>
      <div class="page-head-actions">
        <RLink
          v-if="isOwner"
          to="/admin/owner-settings"
          class="owner-btn el-button el-button--default"
        >
          <el-icon class="el-icon--left"><MagicStick /></el-icon>
          站长设置
        </RLink>
        <el-button
          v-if="displayCards.length"
          class="reset-btn"
          :icon="Refresh"
          :disabled="dragging"
          text
          @click="resetOrder"
        >
          恢复默认顺序
        </el-button>
      </div>
    </div>

    <!-- 二期：四大分区（教学 / 用户与风控 / 运营 / 系统），无权限的卡照样隐藏，空分区不渲染 -->
    <section
      v-for="z in ZONES"
      :key="z.key"
      v-show="cardsByZone.get(z.key)?.length"
      class="section"
    >
      <div class="section-head">
        <h2 class="section-title">{{ z.title }}</h2>
        <p class="section-sub">{{ z.sub }}</p>
      </div>
      <div class="grid" :class="{ 'is-dragging': dragging }">
        <RLink
          v-for="c in cardsByZone.get(z.key)"
          :key="c.path"
          :to="c.path"
          class="entry-card"
          :class="{ 'card-dragging': dragging && c.path === dragPath }"
          :data-path="c.path"
          draggable="true"
          @dragstart="onDragStart(c.path, $event)"
          @dragover.prevent="onDragOver(c.path)"
          @drop.prevent="onDrop"
          @dragend="onDragEnd"
        >
          <span class="card-icon">
            <el-icon><component :is="c.icon" /></el-icon>
          </span>
          <span class="card-body">
            <span class="card-title">{{ c.title }}</span>
            <span class="card-desc">{{ c.desc }}</span>
          </span>
        </RLink>
      </div>
    </section>

    <el-empty v-if="!displayCards.length" description="你没有管理权限">
      <RLink to="/dashboard" class="el-button el-button--primary">返回首页</RLink>
    </el-empty>
  </div>
</template>

<style scoped>
.admin-home {
  min-height: 100%;
}

.page-head {
  margin-bottom: 24px;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.page-head-main {
  min-width: 0;
  flex: 1;
}

/* 「恢复默认顺序」按钮：窄屏自动换行到下方，不横向溢出 */
.reset-btn {
  flex-shrink: 0;
  color: var(--oj-text-muted);
}

/* 标题行右侧按钮组 */
.page-head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  flex-wrap: wrap;
  justify-content: flex-end;
}

/* 「站长设置」按钮（仅站点所有者可见） */
.owner-btn {
  flex-shrink: 0;
  font-family: var(--oj-font-serif);
  letter-spacing: 2px;
  color: var(--oj-accent);
  border-color: var(--oj-accent);
  background: transparent;
}
.owner-btn:hover,
.owner-btn:focus {
  color: var(--oj-accent);
  border-color: var(--oj-accent);
  background: rgba(192, 57, 43, 0.06);
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 14px;
  color: var(--oj-text-muted);
}

/* ---------- 分组 ---------- */
.section + .section {
  margin-top: 32px;
}

.section-head {
  margin-bottom: 14px;
}

.section-title {
  margin: 0;
  font-family: var(--oj-font-serif);
  font-size: 18px;
  font-weight: 700;
  color: var(--oj-text);
}

.section-sub {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}

/* ---------- 宫格卡片 ---------- */
.grid {
  display: grid;
  /* min(260px, 100%)：窄屏不横向溢出（auto-fill 固定 260px 会在 <260px 容器溢出） */
  grid-template-columns: repeat(auto-fill, minmax(min(260px, 100%), 1fr));
  /* 所有行统一高度 → 整网格卡片完全等高（不再同行内等、跨行参差） */
  grid-auto-rows: 128px;
  gap: 16px;
  min-width: 0;
  /* 同排卡片等高：grid 默认 stretch，显式声明以防被覆盖 */
  align-items: stretch;
}

.entry-card {
  display: flex;
  /* 图标与文字垂直居中，比 flex-start 更整齐 */
  align-items: center;
  gap: 16px;
  width: 100%;
  box-sizing: border-box;
  min-width: 0;
  text-align: left;
  padding: 18px 22px;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  cursor: grab;
  font-family: inherit;
  /* 拖拽时避免选中文字 */
  user-select: none;
  -webkit-user-drag: element;
  /* 强制卡片撑满网格行高：同排所有卡片等高 */
  height: 100%;
  transition: border-color 0.15s, transform 0.15s, box-shadow 0.15s;
}

.entry-card:active {
  cursor: grabbing;
}

/* 拖拽中的卡片：半透明 + 虚线边框，作为视觉反馈 */
.entry-card.card-dragging {
  opacity: 0.45;
  border-style: dashed;
  border-color: var(--oj-accent);
  transform: none;
  box-shadow: none;
}

/* 拖拽进行中：去掉 hover 位移/缓动，避免实时重排时抖动 */
.grid.is-dragging .entry-card {
  transition: none;
}

.grid.is-dragging .entry-card:hover {
  transform: none;
  box-shadow: none;
  border-color: var(--oj-border);
}

.entry-card:hover {
  border-color: var(--oj-accent);
  transform: translateY(-2px);
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.06);
}

.card-icon {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 42px;
  height: 42px;
  border-radius: 3px;
  border: 1px solid var(--oj-border);
  background-color: var(--el-color-primary-light-9);
  color: var(--oj-accent);
  font-size: 22px;
}

.card-body {
  display: flex;
  flex-direction: column;
  justify-content: center;
  min-width: 0;
  /* 横向弹性占满；纵向居中 */
  flex: 1;
}

.card-title {
  font-family: var(--oj-font-serif);
  font-size: 18px;
  font-weight: 700;
  color: var(--oj-text);
  /* 超长标题单行省略，避免换行撑高 */
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.card-desc {
  margin-top: 6px;
  font-size: 13px;
  line-height: 1.5;
  color: var(--oj-text-muted);
  /* 只保留一行：超长省略号截断，不换行不撑高 */
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

@media (max-width: 768px) {
  .grid {
    grid-template-columns: 1fr;
  }
}
</style>
