/**
 * 个性化学习规划 · 前端常量（方案 §6.2：四态文案/颜色集中管理）。
 *
 * 四态：unlearned 未学 / learning 学习中 / retest 待复测 / mastered 掌握。
 * 颜色与 element-plus 主题协调，统一走 --el-* CSS 变量，亮/暗主题自动适配。
 */

/** 知识点掌握状态（与后端 enums/KpState 对齐） */
export type KpState = 'unlearned' | 'learning' | 'retest' | 'mastered'

/** 标注档位（与后端 enums/KpLevel 对齐） */
export type KpLevel = 'basic' | 'adv'

/** 任务项状态（与后端 enums/TaskItemStatus 对齐） */
export type TaskItemStatus = 'todo' | 'ac' | 'given_up'

/** 状态变更日志 reason（与后端 enums/LogReason 对齐） */
export type KpLogReason =
  | 'judge'
  | 'teach'
  | 'manual'
  | 'init'
  | 'batch_init'
  | 'retest_fail'
  | 'open'

export const KP_STATE_LABEL: Record<KpState, string> = {
  unlearned: '未学',
  learning: '学习中',
  retest: '待复测',
  mastered: '已掌握',
}

export const KP_STATE_OPTIONS: { value: KpState; label: string }[] = [
  { value: 'unlearned', label: KP_STATE_LABEL.unlearned },
  { value: 'learning', label: KP_STATE_LABEL.learning },
  { value: 'retest', label: KP_STATE_LABEL.retest },
  { value: 'mastered', label: KP_STATE_LABEL.mastered },
]

/** el-tag type 映射（四态四色） */
export const KP_STATE_TAG_TYPE: Record<KpState, 'info' | 'primary' | 'warning' | 'success'> = {
  unlearned: 'info',
  learning: 'primary',
  retest: 'warning',
  mastered: 'success',
}

/**
 * 状态格配色（StateCell / MyMap 共用）。
 * 全部引用 element-plus 主题变量，暗色模式下由 element-plus dark vars 自动接管。
 */
export const KP_STATE_STYLE: Record<KpState, { bg: string; color: string; border: string }> = {
  unlearned: {
    bg: 'var(--el-fill-color-light)',
    color: 'var(--el-text-color-secondary)',
    border: 'var(--el-border-color)',
  },
  learning: {
    bg: 'var(--el-color-primary-light-9)',
    color: 'var(--el-color-primary)',
    border: 'var(--el-color-primary-light-5)',
  },
  retest: {
    bg: 'var(--el-color-warning-light-9)',
    color: 'var(--el-color-warning-dark-2)',
    border: 'var(--el-color-warning-light-5)',
  },
  mastered: {
    bg: 'var(--el-color-success-light-9)',
    color: 'var(--el-color-success-dark-2)',
    border: 'var(--el-color-success-light-5)',
  },
}

export const KP_LEVEL_LABEL: Record<KpLevel, string> = {
  basic: '基础',
  adv: '提高',
}

export const KP_LEVEL_OPTIONS: { value: KpLevel; label: string }[] = [
  { value: 'basic', label: KP_LEVEL_LABEL.basic },
  { value: 'adv', label: KP_LEVEL_LABEL.adv },
]

export const TASK_ITEM_STATUS_LABEL: Record<TaskItemStatus, string> = {
  todo: '待完成',
  ac: '已通过',
  given_up: '已放弃',
}

/** 日志 reason 中文文案（student_kp_log.reason） */
export const KP_LOG_REASON_LABEL: Record<string, string> = {
  judge: '评测',
  teach: '上课讲授',
  manual: '教练手动调整',
  init: '批量设起点',
  batch_init: '批量设起点',
  retest_fail: '复测未通过',
  open: '系统自动开放',
}

/** 学习规划六个权限点（与后端 PermKeys PLAN_* 对齐） */
export const PLAN_PERMS = {
  use: 'plan.use',
  kpManage: 'plan.kp.manage',
  labelManage: 'plan.label.manage',
  teachManage: 'plan.teach.manage',
  boardView: 'plan.board.view',
  stateManage: 'plan.state.manage',
} as const
