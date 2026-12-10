import request from './request'
import type {
  MuteApplyRequest,
  MuteBatchRequest,
  MuteBatchResultVO,
  MutePageVO,
  MuteRowVO,
  MuteUserPageVO,
} from '@/types/api'

/**
 * 禁言管理接口（阶段99，后端挂载于 /api/admin/mute）。
 *
 * 注意：request baseURL 已是 `/api`，故此处路径写 `/admin/mute`（**勿写 /api/api**）。
 * 响应拦截器已统一解包 {code,message,data}，返回值即 data 载荷。
 *
 * 权限点：
 * - 禁言 mute.apply
 * - 解封 mute.lift
 * - 查看 mute.view
 */

/** 禁言用户（mute.apply）；durationSeconds=null 表示永久 */
export function applyMute(data: MuteApplyRequest) {
  return request.post<unknown, MuteRowVO>('/admin/mute', data)
}

/** 解除某用户全部生效禁言（mute.lift） */
export function liftMute(uid: number) {
  return request.post<unknown, void>(`/admin/mute/${uid}/lift`)
}

/** 分页列出禁言记录（mute.view）；activeOnly=true 仅看生效中 */
export function listMutes(params: { activeOnly?: boolean; page?: number; size?: number }) {
  return request.get<unknown, MutePageVO>('/admin/mute/list', { params })
}

// ---------------------------------------------------------------------------
// 全用户列表 + 批量 + 历史（禁言页改全用户列表）
// ---------------------------------------------------------------------------

/**
 * 全用户分页列表（mute.apply 或 mute.lift）。
 *
 * @param status  all | muted | unmuted
 * @param keyword 用户名 / 真实姓名 / UID
 */
export function listMuteUsers(params: {
  status?: 'all' | 'muted' | 'unmuted'
  keyword?: string
  page?: number
  size?: number
}) {
  return request.get<unknown, MuteUserPageVO>('/admin/mute/users', { params })
}

/** 批量禁言（mute.apply）；已在禁言中 / 不可禁言者自动跳过 */
export function batchMuteUsers(data: MuteBatchRequest) {
  return request.post<unknown, MuteBatchResultVO>('/admin/mute/batch', data)
}

/** 批量解封（mute.lift）；未禁言者自动跳过 */
export function batchLiftUsers(uids: number[]) {
  return request.post<unknown, MuteBatchResultVO>('/admin/mute/batch-lift', { uids })
}

/** 某用户全部禁言记录（含已解除） */
export function muteHistory(uid: number) {
  return request.get<unknown, MuteRowVO[]>(`/admin/mute/${uid}/history`)
}
