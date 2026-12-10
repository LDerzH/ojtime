import request from './request'
import type { AdminPmPageVO, AdminThreadPageVO } from '@/types/api'

/**
 * 私信管理接口（阶段99，后端挂载于 /api/admin/pm）。
 *
 * 注意：request baseURL 已是 `/api`，故此处路径写 `/admin/pm`（**勿写 /api/api**）。
 * 响应拦截器已统一解包 {code,message,data}，返回值即 data 载荷。
 *
 * 权限点：查看 pm.view / 软删 pm.delete / 恢复 pm.restore。
 */

/** 全部会话（分页；可选 userId 过滤为其参与的会话） */
export function listAllThreads(params: { userId?: number; page?: number; size?: number }) {
  return request.get<unknown, AdminThreadPageVO>('/admin/pm/threads', { params })
}

/** 任意两人对话（分页、时间升序）；includeDeleted=true 含已软删 */
export function getConversation(
  a: number,
  b: number,
  params: { includeDeleted?: boolean; page?: number; size?: number },
) {
  return request.get<unknown, AdminPmPageVO>(`/admin/pm/with/${a}/${b}`, { params })
}

/** 软删私信（pm.delete） */
export function deletePm(id: number) {
  return request.delete<unknown, void>(`/admin/pm/${id}`)
}

/** 恢复私信（pm.restore） */
export function restorePm(id: number) {
  return request.post<unknown, void>(`/admin/pm/${id}/restore`)
}

/** 回收站（仅已软删，分页、按软删时间倒序） */
export function listPmRecycle(params: { page?: number; size?: number }) {
  return request.get<unknown, AdminPmPageVO>('/admin/pm/recycle', { params })
}
