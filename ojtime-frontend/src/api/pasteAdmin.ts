import request from './request'
import type {
  AdminPasteBatchDeleteRequest,
  AdminPasteDetailVO,
  AdminPastePageVO,
  AdminPasteStatsVO,
  AdminPasteUpdateRequest,
} from '@/types/api'

/**
 * 云剪贴板后台管理接口（157 · /api/admin/pastes，管理员专属）。
 *
 * 全部需权限点 `paste.manage`；管理员可看任意条目（含 private）、编辑、物理删除。
 */

/** 分页列表（keyword 模糊标题/内容/作者；visibility=private|public） */
export function adminListPastes(params: {
  keyword?: string
  visibility?: 'private' | 'public' | ''
  page?: number
  size?: number
} = {}) {
  return request.get<unknown, AdminPastePageVO>('/admin/pastes', { params })
}

/** 统计概览：总数 / 公开 / 私有 / 今日新增 / 占用存储 */
export function adminPasteStats() {
  return request.get<unknown, AdminPasteStatsVO>('/admin/pastes/stats')
}

/** 详情（含 content 全文 + ownerName） */
export function adminGetPaste(id: number) {
  return request.get<unknown, AdminPasteDetailVO>(`/admin/pastes/${id}`)
}

/** 编辑 title / content / visibility */
export function adminUpdatePaste(id: number, body: AdminPasteUpdateRequest) {
  return request.put<unknown, AdminPasteDetailVO>(`/admin/pastes/${id}`, body)
}

/** 物理删除 */
export function adminDeletePaste(id: number) {
  return request.delete<unknown, null>(`/admin/pastes/${id}`)
}

/** 批量物理删除（上限 200 个）→ 实际删除条数 */
export function adminBatchDeletePastes(body: AdminPasteBatchDeleteRequest) {
  return request.post<unknown, number>('/admin/pastes/batch-delete', body)
}

/** 完整可复制链接（`location.origin + /paste/{shortId}`） */
export function adminFullPasteUrl(shortId: string) {
  return `${window.location.origin}/paste/${shortId}`
}
