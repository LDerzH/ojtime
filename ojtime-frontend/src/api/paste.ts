import request from './request'
import type { PasteCreatedVO, PastePageVO, PasteVO } from '@/types/api'

/**
 * 云剪贴板接口（157 · /api/pastes，仿洛谷 Luogu Paste）。
 *
 * - 新建 / 列表 / 编辑 / 删除 需登录；查看单条公开（public）条目匿名可读。
 * - 复制链接用 {@link fullPasteUrl}（`location.origin + /paste/{shortId}`）。
 */

export interface PasteSaveBody {
  title?: string
  content: string
  visibility: 'private' | 'public'
}

/** 新建（POST /api/pastes）→ {shortId, url} */
export function createPaste(body: PasteSaveBody) {
  return request.post<unknown, PasteCreatedVO>('/pastes', body)
}

/** 我的列表（GET /api/pastes，分页） */
export function listPastes(params: { page?: number; size?: number } = {}) {
  return request.get<unknown, PastePageVO>('/pastes', { params })
}

/** 查看单条（GET /api/pastes/{shortId}；public 匿名可读） */
export function getPaste(shortId: string) {
  return request.get<unknown, PasteVO>(`/pastes/${shortId}`)
}

/** 编辑（PUT /api/pastes/{shortId}，仅本人） */
export function updatePaste(shortId: string, body: PasteSaveBody) {
  return request.put<unknown, PasteVO>(`/pastes/${shortId}`, body)
}

/** 删除（DELETE /api/pastes/{shortId}，仅本人） */
export function deletePaste(shortId: string) {
  return request.delete<unknown, null>(`/pastes/${shortId}`)
}

/** 完整可复制链接（`location.origin + /paste/{shortId}`） */
export function fullPasteUrl(shortId: string) {
  return `${window.location.origin}/paste/${shortId}`
}
