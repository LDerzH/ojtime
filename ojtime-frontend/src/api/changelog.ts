import request from './request'

/**
 * 更新日志（changelog）模块接口。
 *
 * - GET  /api/changelogs          列表（登录可见）
 * - GET  /api/admin/changelogs    管理列表（管理员）
 * - POST /api/admin/changelogs    创建
 * - PUT  /api/admin/changelogs/{id} 更新
 * - DELETE /api/admin/changelogs/{id} 删除
 */

export interface ChangelogItem {
  id: number
  version: string
  releasedAt: string // YYYY-MM-DD
  items: string // markdown 列表
  note: string | null
  createdBy: number | null
  createdByName: string | null
  createdAt: string
  updatedAt: string
}

export interface ChangelogUpsertForm {
  version?: string
  releasedAt?: string
  items?: string
  note?: string
}

/** GET /api/changelogs 列表（登录可见） */
export function getChangelogs() {
  return request.get<unknown, ChangelogItem[]>('/changelogs')
}

/** GET /api/admin/changelogs 管理列表 */
export function adminGetChangelogs() {
  return request.get<unknown, ChangelogItem[]>('/admin/changelogs')
}

/** POST /api/admin/changelogs 创建 */
export function adminCreateChangelog(data: ChangelogUpsertForm) {
  return request.post<unknown, ChangelogItem>('/admin/changelogs', data)
}

/** PUT /api/admin/changelogs/{id} 更新 */
export function adminUpdateChangelog(id: number, data: ChangelogUpsertForm) {
  return request.put<unknown, ChangelogItem>(`/admin/changelogs/${id}`, data)
}

/** DELETE /api/admin/changelogs/{id} 删除 */
export function adminDeleteChangelog(id: number) {
  return request.delete<unknown, void>(`/admin/changelogs/${id}`)
}
