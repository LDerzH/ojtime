import request from './request'
import type {
  AnnouncementCreateRequest,
  AnnouncementPageVO,
  AnnouncementUpdateRequest,
  AnnouncementVO,
  ContentVersionVO,
} from '@/types/api'

/**
 * 公告模块接口（/api/announcements、/api/admin/announcements）。
 */

/** 公开分页列表（仅已发布，pin DESC、created_at DESC） */
export function listAnnouncements(params: { page?: number; size?: number } = {}) {
  return request.get<unknown, AnnouncementPageVO>('/announcements', { params })
}

/** 公开详情（浏览量 +1） */
export function getAnnouncement(id: number) {
  return request.get<unknown, AnnouncementVO>(`/announcements/${id}`)
}

/** 当前用户待弹窗的最新一条公告（需登录）；无则返回 null（阶段176） */
export function getPendingPopupAnnouncement() {
  return request.get<unknown, AnnouncementVO | null>('/announcements/popup-pending')
}

/** 标记公告弹窗已读（需登录，幂等）（阶段176） */
export function markAnnouncementPopupRead(id: number) {
  return request.post<unknown, null>(`/announcements/${id}/popup-read`)
}

/** 管理员全量列表（含未发布，pin DESC、created_at DESC） */
export function adminListAnnouncements(params: { page?: number; size?: number } = {}) {
  return request.get<unknown, AnnouncementPageVO>('/admin/announcements', { params })
}

/** 创建公告（教师/管理员） */
export function createAnnouncement(data: AnnouncementCreateRequest) {
  return request.post<unknown, AnnouncementVO>('/admin/announcements', data)
}

/** 更新公告（教师/管理员） */
export function updateAnnouncement(id: number, data: AnnouncementUpdateRequest) {
  return request.put<unknown, AnnouncementVO>(`/admin/announcements/${id}`, data)
}

/** 删除公告（教师/管理员） */
export function deleteAnnouncement(id: number) {
  return request.delete<unknown, null>(`/admin/announcements/${id}`)
}

// ---- 历史版本（作者本人 或 公告管理员）----

/** 历史版本列表 */
export function listAnnouncementVersions(id: number) {
  return request.get<unknown, ContentVersionVO[]>(`/announcements/${id}/versions`)
}

/** 查看某历史版本正文 */
export function getAnnouncementVersion(id: number, versionNo: number) {
  return request.get<unknown, ContentVersionVO>(`/announcements/${id}/versions/${versionNo}`)
}

/** 回滚到某历史版本（公告管理员） */
export function rollbackAnnouncement(id: number, versionNo: number) {
  return request.post<unknown, AnnouncementVO>(`/announcements/${id}/versions/${versionNo}/rollback`)
}
