import request from './request'
import type {
  AvatarUploadVO,
  FileObjectPageVO,
  FileRefVO,
  FileUploadVO,
} from '@/types/api'

/**
 * 文件 / 图床模块接口（135 · /api/files）。
 *
 * 说明：
 * - 上传走 multipart/form-data；`scope` 为用途标签（common / avatar / banner…）。
 * - 返回的 `url` 形如 `/api/files/{id}`，可直接贴进 Markdown 或 `<img src>`。
 */

/** 上传文件（图片）。scope 可选，默认由后端记为 common。 */
export function uploadFile(file: File, scope?: string) {
  const form = new FormData()
  form.append('file', file)
  if (scope) {
    form.append('scope', scope)
  }
  return request.post<unknown, FileUploadVO>('/files', form)
}

/** 由文件 id 拼访问地址（相对站点根）。 */
export function fileUrl(id: number) {
  return `/api/files/${id}`
}

/**
 * 上传并设为当前用户头像（135 · PUT /api/auth/me/avatar）。
 * 复用上传全套安全校验；失败原因由拦截器弹出。
 */
export function uploadAvatar(file: File) {
  const form = new FormData()
  form.append('file', file)
  return request.put<unknown, AvatarUploadVO>('/auth/me/avatar', form)
}

/** 清除当前用户头像（135 · DELETE /api/auth/me/avatar）。 */
export function clearAvatar() {
  return request.delete<unknown, null>('/auth/me/avatar')
}

// ---------------------------------------------------------------------------
// 管理端（file.manage）
// ---------------------------------------------------------------------------

/** 管理端文件分页列表（GET /api/admin/files），可按 scope 过滤。
 *  137 追加 unreferenced：true=仅未被引用（孤儿图），false=仅被引用。 */
export function adminListFiles(
  params: { page?: number; size?: number; scope?: string; unreferenced?: boolean } = {},
) {
  return request.get<unknown, FileObjectPageVO>('/admin/files', { params })
}

/** 软删文件（DELETE /api/admin/files/{id}）。 */
export function adminDeleteFile(id: number) {
  return request.delete<unknown, null>(`/admin/files/${id}`)
}

/** 137：该图被哪些内容引用（GET /api/admin/files/{id}/refs，实时反查）。 */
export function adminListFileRefs(id: number) {
  return request.get<unknown, FileRefVO[]>(`/admin/files/${id}/refs`)
}
