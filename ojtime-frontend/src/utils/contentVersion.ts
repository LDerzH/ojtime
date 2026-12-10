import type { ContentVersionVO } from '@/types/api'

/**
 * 历史版本弹窗（ContentVersionDialog）的数据源契约。
 *
 * 由各内容页按「内容类型」装配 list / one / rollback 三个取数函数后传入。
 */
export interface VersionSource {
  /** 弹窗标题，如「公告『xxx』历史版本」 */
  title: string
  /** 当前正文（diff 基线） */
  currentContent: string
  /** 是否可回滚（有管理权限） */
  canRollback: boolean
  /** 版本列表 */
  list: () => Promise<ContentVersionVO[]>
  /** 取某版正文 */
  one: (versionNo: number) => Promise<ContentVersionVO>
  /** 回滚到某版 */
  rollback?: (versionNo: number) => Promise<unknown>
}
