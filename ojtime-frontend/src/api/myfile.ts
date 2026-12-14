import request from './request'
import type {
  AdminUserFilePageVO,
  MyFilePageVO,
  MyFileQuotaVO,
  MyFileShareVO,
  MyFileUploadVO,
  MyFileVO,
  SharePublicInfoVO,
} from '@/types/api'

/**
 * 「我的文件」模块接口（136 · /api/my-files）。
 *
 * 说明：
 * - 上传走 multipart/form-data；需要登录（学生/教师/管理员皆可）。
 * - 所有接口仅返回本人数据；下载地址 `downloadUrl` 形如 `/api/my-files/{id}/download`。
 * - 分享（方案 B）：生成随机 token 链接，别人拿链接即可下载（无需登录）。
 */

/** 上传文件（非图片；pdf/zip/文档/代码/文本…）。 */
export function uploadMyFile(file: File) {
  const form = new FormData()
  form.append('file', file)
  return request.post<unknown, MyFileUploadVO>('/my-files', form)
}

/** 我的文件分页列表（含配额汇总）。 */
export function listMyFiles(params: { page?: number; size?: number } = {}) {
  return request.get<unknown, MyFilePageVO>('/my-files', { params })
}

/** 配额（已用 / 上限）。 */
export function myFileQuota() {
  return request.get<unknown, MyFileQuotaVO>('/my-files/quota')
}

/** 重命名（仅改展示名）。 */
export function renameMyFile(id: number, fileName: string) {
  return request.patch<unknown, MyFileVO>(`/my-files/${id}`, { fileName })
}

/** 软删。 */
export function deleteMyFile(id: number) {
  return request.delete<unknown, null>(`/my-files/${id}`)
}

/** 私有下载地址（需登录；<a href>/location 直接用）。 */
export function myFileDownloadUrl(id: number) {
  return `/api/my-files/${id}/download`
}

// ---------------------------------------------------------------------------
// 在线预览（138）
// ---------------------------------------------------------------------------
// 说明：`/api/my-files/**` 需 JWT（仅 Authorization 头，无 Cookie / 无 query token），
// 因此 <iframe>/<img> 直接指 URL 会 401。预览一律用 axios 带鉴权取数据后再本地渲染。

/** 内联预览数据（Blob；pdf / 图片用；带鉴权）。 */
export function myFilePreviewBlob(id: number) {
  return request.get<unknown, Blob>(`/my-files/${id}/preview`, { responseType: 'blob' })
}

/** 内联预览文本（txt / md / csv；带鉴权）。 */
export function myFilePreviewText(id: number) {
  return request.get<unknown, string>(`/my-files/${id}/preview`, { responseType: 'text' })
}

/** 下载原文件（Blob；带鉴权；由调用方触发保存）。 */
export function myFileDownloadBlob(id: number) {
  return request.get<unknown, Blob>(`/my-files/${id}/download`, { responseType: 'blob' })
}

/** 管理端内联预览数据（Blob；带鉴权）。 */
export function adminMyFilePreviewBlob(id: number) {
  return request.get<unknown, Blob>(`/admin/my-files/${id}/preview`, { responseType: 'blob' })
}

// ---------------------------------------------------------------------------
// 分享（方案 B）
// ---------------------------------------------------------------------------

/** 生成分享链接。expireDays：默认 7；0 = 永久。 */
export function createShare(id: number, expireDays?: number) {
  return request.post<unknown, MyFileShareVO>(`/my-files/${id}/share`, { expireDays })
}

/** 某文件的分享列表。 */
export function listShares(id: number) {
  return request.get<unknown, MyFileShareVO[]>(`/my-files/${id}/shares`)
}

/** 撤销分享。 */
export function revokeShare(shareId: number) {
  return request.delete<unknown, null>(`/my-files/shares/${shareId}`)
}

// ---------------------------------------------------------------------------
// 公开分享访问（无需登录）
// ---------------------------------------------------------------------------

/** 分享展示信息（GET /api/s/{token}/info）。 */
export function shareInfo(token: string) {
  return request.get<unknown, SharePublicInfoVO>(`/s/${token}/info`)
}

/** 分享下载地址（无需登录）。 */
export function shareDownloadUrl(token: string) {
  return `/api/s/${token}`
}

/** 拼完整的分享链接（给复制用）。 */
export function fullShareUrl(token: string) {
  return `${window.location.origin}/s/${token}`
}

// ---------------------------------------------------------------------------
// 管理端（137 · file.manage）
// ---------------------------------------------------------------------------

/** 管理端用户文件分页（GET /api/admin/my-files）。owner = 用户名或 id；shared = 有无分享。 */
export function adminListMyFiles(
  params: { ownerId?: number; owner?: string; shared?: boolean; page?: number; size?: number } = {},
) {
  return request.get<unknown, AdminUserFilePageVO>('/admin/my-files', { params })
}

/** 管理端删除任意文件（DELETE /api/admin/my-files/{id}）。 */
export function adminDeleteMyFile(id: number) {
  return request.delete<unknown, null>(`/admin/my-files/${id}`)
}

/** 管理端下载地址（GET /api/admin/my-files/{id}/download）。 */
export function adminMyFileDownloadUrl(id: number) {
  return `/api/admin/my-files/${id}/download`
}

/** 管理端下载（带鉴权 header，返回 Blob；由调用方触发保存）。 */
export function adminDownloadMyFile(id: number) {
  return request.get<unknown, Blob>(`/admin/my-files/${id}/download`, { responseType: 'blob' })
}

/** 该文件的分享列表（GET /api/admin/my-files/{id}/shares）。 */
export function adminListFileShares(id: number) {
  return request.get<unknown, MyFileShareVO[]>(`/admin/my-files/${id}/shares`)
}

export function setMyFileReferenceVisibility(id: number, enabled: boolean) {
  return request.patch<unknown, null>(`/my-files/${id}/reference-visibility`, { enabled })
}

/** 文件的固定站内预览地址。 */
export function myFileReferenceUrl(id: number) {
  return `${window.location.origin}/my-files/${id}`
}
