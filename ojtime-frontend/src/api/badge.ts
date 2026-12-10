import request from './request'
import type {
  AdminBadgeVO,
  BadgeGrantResultVO,
  BadgeUpsertRequest,
  BadgeVO,
  UserDisplayedBadgesVO,
} from '@/types/api'

/**
 * 徽章接口（/api/badges、/api/users/{id}/badges，公开只读；设置佩戴需登录）。
 */

/** 全部徽章定义 + 自己是否获得/佩戴（未登录 obtained/displayed 全 false） */
export function listBadges() {
  return request.get<unknown, BadgeVO[]>('/badges')
}

/** 某用户已获得的徽章（公开，含佩戴标记） */
export function getUserBadges(userId: number) {
  return request.get<unknown, BadgeVO[]>(`/users/${userId}/badges`)
}

/** 批量取多个用户「佩戴中」的徽章（名字旁展示，避免 N+1） */
export function getDisplayedBadges(userIds: number[]) {
  return request.get<unknown, UserDisplayedBadgesVO[]>('/badges/displayed', {
    params: { userIds: userIds.join(',') },
  })
}

/** 设置自己佩戴的徽章（最多 3 枚，只接受已获得的）；返回最新全量定义 */
export function setDisplayedBadges(keys: string[]) {
  return request.put<unknown, BadgeVO[]>('/badges/displayed', { keys })
}

// ---------------------------------------------------------------------------
// 管理接口（/api/admin/badges，需 badge.manage）
// ---------------------------------------------------------------------------

/** 全部徽章（含内置标记 + 获得人数） */
export function adminListBadges() {
  return request.get<unknown, AdminBadgeVO[]>('/admin/badges')
}

/** 新建自定义徽章 */
export function createBadge(data: BadgeUpsertRequest) {
  return request.post<unknown, AdminBadgeVO>('/admin/badges', data)
}

/** 编辑徽章（key 不可改） */
export function updateBadge(key: string, data: BadgeUpsertRequest) {
  return request.put<unknown, AdminBadgeVO>(`/admin/badges/${key}`, data)
}

/** 删除自定义徽章（内置禁删） */
export function deleteBadge(key: string) {
  return request.delete<unknown, null>(`/admin/badges/${key}`)
}

/** 按用户名批量授予徽章（幂等） */
export function grantBadge(key: string, usernames: string[]) {
  return request.post<unknown, BadgeGrantResultVO>(`/admin/badges/${key}/grant`, { usernames })
}

/** 按用户名批量收回徽章（幂等） */
export function revokeBadge(key: string, usernames: string[]) {
  return request.post<unknown, BadgeGrantResultVO>(`/admin/badges/${key}/revoke`, { usernames })
}
