/**
 * 判题状态工具函数。
 *
 * 统一状态着色规则（前端全局约定）：
 * - AC        → 绿 success
 * - WA        → 红 danger
 * - TLE/MLE/RE/CE → 橙 warning
 * - SE        → 灰 info
 * - 判题中（WAITING/COMPILING/JUDGING）→ 蓝 primary
 */

/** Element Plus el-tag 的 type 取值 */
export type TagType = 'success' | 'danger' | 'warning' | 'info' | 'primary'

/** 结果色调（用于结果卡/横幅的统一着色） */
export type StatusTone = 'ac' | 'wa' | 'warn' | 'se' | 'pending'

/** 非终态（需要轮询） */
const PENDING = new Set(['WAITING', 'COMPILING', 'JUDGING'])

/** 终态集合 */
const TERMINAL = new Set(['AC', 'WA', 'TLE', 'MLE', 'RE', 'CE', 'SE'])

/** 状态 → 英文全称（结果卡主标题用） */
const STATUS_EN: Record<string, string> = {
  WAITING: 'Waiting',
  COMPILING: 'Compiling',
  JUDGING: 'Judging',
  PENDING: 'Pending',
  AC: 'Accepted',
  WA: 'Wrong Answer',
  TLE: 'Time Limit Exceeded',
  MLE: 'Memory Limit Exceeded',
  RE: 'Runtime Error',
  CE: 'Compile Error',
  SE: 'System Error',
  CANCELED: 'Canceled',
}

/** 状态 → 中文简称（结果卡副标题/列表用） */
const STATUS_ZH: Record<string, string> = {
  WAITING: '等待中',
  COMPILING: '编译中',
  JUDGING: '判题中',
  PENDING: '等待中',
  AC: '通过',
  WA: '答案错误',
  TLE: '超时',
  MLE: '超内存',
  RE: '运行错误',
  CE: '编译错误',
  SE: '系统错误',
  CANCELED: '已取消成绩',
}

/** 状态 → 中文文案；未知状态原样返回，空值返回「未知」 */
export function statusLabel(status: string | null | undefined): string {
  if (!status) return '未知'
  return STATUS_ZH[status] ?? status
}

/** 状态 → 英文全称；未知状态原样返回，空值返回「Unknown」 */
export function statusLabelEn(status: string | null | undefined): string {
  if (!status) return 'Unknown'
  return STATUS_EN[status] ?? status
}

/** 状态 → 「英文 中文」双写文案（供结果卡主标题使用）；未知状态原样返回 */
export function statusLabelFull(status: string | null | undefined): string {
  if (!status) return '未知'
  const en = STATUS_EN[status]
  const zh = STATUS_ZH[status]
  if (!en || !zh) return status
  return `${en} ${zh}`
}

/** 状态 → 结果色调（结果卡横幅着色） */
export function statusTone(status: string | null | undefined): StatusTone {
  switch (status) {
    case 'AC':
      return 'ac'
    case 'WA':
      return 'wa'
    case 'TLE':
    case 'MLE':
    case 'RE':
    case 'CE':
      return 'warn'
    case 'SE':
      return 'se'
    case 'CANCELED':
      return 'pending'
    default:
      return 'pending'
  }
}

/** 根据状态返回 el-tag 的 type */
export function statusTagType(status: string | null | undefined): TagType {
  switch (status) {
    case 'AC':
      return 'success'
    case 'WA':
      return 'danger'
    case 'TLE':
    case 'MLE':
    case 'RE':
    case 'CE':
      return 'warning'
    case 'SE':
      return 'info'
    case 'WAITING':
    case 'COMPILING':
    case 'JUDGING':
      return 'primary'
    default:
      return 'info'
  }
}

/** 是否为判题中（非终态）状态 */
export function isPendingStatus(status: string | null | undefined): boolean {
  return !!status && PENDING.has(status)
}

/** 是否为终态 */
export function isTerminalStatus(status: string | null | undefined): boolean {
  return !!status && TERMINAL.has(status)
}
