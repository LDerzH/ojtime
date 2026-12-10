import request from './request'

/**
 * 站点工具（首页右侧栏「工具」卡片）接口。
 *
 * 公开：GET /api/tools（仅启用）
 * 管理：/api/admin/tools（tool.manage，管理员）
 */

export interface SiteToolVO {
  id: number
  name: string
  shortName: string | null
  url: string
  description: string | null
  sort: number
  enabled: boolean
  createdAt: string
  updatedAt: string
}

export interface SiteToolUpsertRequest {
  name?: string
  shortName?: string | null
  url?: string
  description?: string | null
  sort?: number
  enabled?: boolean
}

/** 公开列表（仅启用，首页右侧栏用） */
export function listTools() {
  return request.get<unknown, SiteToolVO[]>('/tools')
}

/** 管理列表（全部，含停用） */
export function adminListTools() {
  return request.get<unknown, SiteToolVO[]>('/admin/tools')
}

/** 新建工具 */
export function createTool(data: SiteToolUpsertRequest) {
  return request.post<unknown, SiteToolVO>('/admin/tools', data)
}

/** 更新工具 */
export function updateTool(id: number, data: SiteToolUpsertRequest) {
  return request.put<unknown, SiteToolVO>(`/admin/tools/${id}`, data)
}

/** 删除工具 */
export function deleteTool(id: number) {
  return request.delete<unknown, null>(`/admin/tools/${id}`)
}
