import request from './request'

/**
 * 强制弹窗消息接口。
 *
 * 用户端：拉取待弹窗消息、确认已读（必须点「我已知晓」）。
 * 管理端：教师/管理员发送、查看最近记录。
 */

export interface ForceNoticeVO {
  id: number
  title: string
  content: string
  senderName: string
  senderId?: number | null
  /** all / clazz / user */
  targetType: string
  targetIds: number[]
  /** normal / urgent */
  level: string
  contestId: number | null
  contestTitle: string | null
  createdAt: string
  expiresAt: string | null
  read: boolean
}

export interface ForceNoticeCreateRequest {
  title: string
  content: string
  targetType: 'all' | 'clazz' | 'user' | 'campus'
  targetIds?: number[]
  level?: 'normal' | 'urgent'
  contestId?: number | null
}

/** 我的待弹窗强制消息（未确认、未过期、定向命中），按时间升序 */
export function listPendingForceNotices() {
  return request.get<unknown, ForceNoticeVO[]>('/force-notices/pending')
}

/** 确认已读（幂等） */
export function ackForceNotice(id: number) {
  return request.post<unknown, null>(`/force-notices/${id}/ack`)
}

/** 发送强制弹窗消息（教师/管理员） */
export function createForceNotice(data: ForceNoticeCreateRequest) {
  return request.post<unknown, ForceNoticeVO>('/admin/force-notices', data)
}

/** 最近发送记录（管理端） */
export function listForceNotices() {
  return request.get<unknown, ForceNoticeVO[]>('/admin/force-notices')
}

export function listForceNoticeClasses() {
  return request.get<unknown, { id: number; name: string }[]>('/admin/force-notices/classes')
}
