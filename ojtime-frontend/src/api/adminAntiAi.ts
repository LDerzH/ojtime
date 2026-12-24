import request from './request'
import type { AntiAiBroadcastPageVO, AntiAiViolationPageVO, AntiAiViolationVO } from '@/types/api'

/**
 * 防AI作弊管理接口（/api/admin/anti-ai）。
 *
 * 需管理员权限（system.setting 或 content.moderate）。
 */

/** 分页查询 AI 作弊违规记录 */
export function listAntiAiViolations(params: {
  page?: number
  size?: number
  userId?: number
  problemId?: number
  status?: 'all' | 'active' | 'expired' | 'revoked'
  source?: 'all' | 'auto' | 'manual'
}) {
  return request.get<unknown, AntiAiViolationPageVO>('/admin/anti-ai/violations', { params })
}

/** 获取单条违规记录详情 */
export function getAntiAiViolation(id: number) {
  return request.get<unknown, AntiAiViolationVO>(`/admin/anti-ai/violations/${id}`)
}

/** 撤销单条作弊处罚 */
export function revokeAntiAiViolation(id: number, reason?: string) {
  return request.post<unknown, void>(`/admin/anti-ai/violations/${id}/revoke`, { reason })
}

/** 恢复单条已撤销的作弊处罚 */
export function restoreAntiAiViolation(id: number) {
  return request.post<unknown, void>(`/admin/anti-ai/violations/${id}/restore`)
}

/** 手动标记用户为作弊者 */
export function markCheater(userId: number, reason?: string) {
  return request.post<unknown, void>(`/admin/anti-ai/users/${userId}/mark`, { reason })
}

/** 解除用户作弊者标记 */
export function unmarkCheater(userId: number) {
  return request.post<unknown, void>(`/admin/anti-ai/users/${userId}/unmark`)
}

// ---------------------------------------------------------------------------
// L3 全班通报前的班主任确认
// ---------------------------------------------------------------------------

/** 通报确认列表（班主任只能看到本人班级；管理员看全部） */
export function listAntiAiBroadcasts(params: {
  page?: number
  size?: number
  status?: 'all' | 'PENDING' | 'SENT' | 'DECLINED' | 'EXPIRED'
}) {
  return request.get<unknown, AntiAiBroadcastPageVO>('/admin/anti-ai/broadcasts', { params })
}

/** 确认是否通报全班、是否点名 */
export function decideAntiAiBroadcast(id: number, broadcast: boolean, showName = false) {
  return request.post<unknown, void>(`/admin/anti-ai/broadcasts/${id}/decide`, { broadcast, showName })
}
