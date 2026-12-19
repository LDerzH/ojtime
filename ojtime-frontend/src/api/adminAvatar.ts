import request from './request'

/**
 * 头像审核接口（/api/admin/avatars，阶段207）。
 *
 * 口径：用户上传头像后立即展示，管理员事后主动检查，不合格的下架（不再显示）。
 * 查询需 user.view；下架/恢复需 user.manage。
 */

export interface AdminAvatarItem {
  userId: number
  username: string
  realname: string | null
  fileId: number | null
  avatarUrl: string | null
  rejected: boolean
  rejectedAt: string | null
  rejectReason: string | null
}

export interface AdminAvatarPage {
  items: AdminAvatarItem[]
  total: number
  page: number
  size: number
  rejectedCount: number
}

/** 头像列表（只含有头像的用户） */
export function listAvatars(params: {
  status?: 'all' | 'visible' | 'rejected'
  page?: number
  size?: number
  keyword?: string
}) {
  return request.get<unknown, AdminAvatarPage>('/admin/avatars', { params })
}

/** 下架头像 */
export function rejectAvatar(userId: number, reason?: string) {
  return request.post(`/admin/avatars/${userId}/reject`, { reason: reason ?? null })
}

/** 恢复显示（撤销误判） */
export function restoreAvatar(userId: number) {
  return request.post(`/admin/avatars/${userId}/restore`)
}
