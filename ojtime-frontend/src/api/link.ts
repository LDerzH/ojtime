import request from './request'
import type { FriendLinkVO, LinkUpsertRequest } from '@/types/api'

/**
 * 友情链接模块接口（/api/links、/api/admin/links）。
 */

/** 公开列表（仅启用，sort asc、id asc） */
export function listLinks() {
  return request.get<unknown, FriendLinkVO[]>('/links')
}

/** 后台全量列表（含未启用） */
export function adminListLinks() {
  return request.get<unknown, FriendLinkVO[]>('/admin/links')
}

/** 创建友链（link.manage） */
export function createLink(data: LinkUpsertRequest) {
  return request.post<unknown, FriendLinkVO>('/admin/links', data)
}

/** 更新友链（link.manage） */
export function updateLink(id: number, data: LinkUpsertRequest) {
  return request.put<unknown, FriendLinkVO>(`/admin/links/${id}`, data)
}

/** 删除友链（link.manage） */
export function deleteLink(id: number) {
  return request.delete<unknown, null>(`/admin/links/${id}`)
}
