import request from './request'
import type { CheckinResultVO, CheckinStatusVO } from '@/types/api'

/**
 * 每日签到模块接口（/api/checkin）。
 */

/** 签到（一天一次） */
export function checkin() {
  return request.post<unknown, CheckinResultVO>('/checkin')
}

/** 今日是否已签 + 连续天数 */
export function getCheckinStatus() {
  return request.get<unknown, CheckinStatusVO>('/checkin/status')
}

/** 特权可用性（是否站点所有者）——仅站长可见入口用 */
export function getCheckinPrivilegeConfig() {
  return request.get<unknown, { owner: boolean }>('/checkin/privilege/config')
}

/** 站长特权：指定运势重签（覆盖当天/指定日期）。仅站点所有者可调。 */
export function checkinPrivilegeDraw(payload: { luck: number; date?: string }) {
  return request.post<unknown, CheckinResultVO>('/checkin/privilege/draw', payload)
}

/* ---------------- 站长设置 · 用户运势绑定（仅站点所有者） ---------------- */

export interface CheckinLuckBinding {
  id?: number
  userId: number
  username?: string
  tierValue?: number
  tierName: string
  tierColor?: string
  tierDesc?: string
  mode: 'PERMANENT' | 'ONCE'
  targetDate?: string
  enabled?: boolean
  remark?: string
  createdAt?: string
}

/** 绑定列表（可按 userId 过滤） */
export function listLuckBindings(userId?: number) {
  return request.get<unknown, CheckinLuckBinding[]>('/checkin/privilege/bindings', {
    params: userId ? { userId } : undefined,
  })
}

/** 新增绑定 */
export function createLuckBinding(payload: CheckinLuckBinding) {
  return request.post<unknown, CheckinLuckBinding>('/checkin/privilege/bindings', payload)
}

/** 编辑绑定 */
export function updateLuckBinding(id: number, payload: CheckinLuckBinding) {
  return request.put<unknown, CheckinLuckBinding>(`/checkin/privilege/bindings/${id}`, payload)
}

/** 删除绑定 */
export function deleteLuckBinding(id: number) {
  return request.delete<unknown, void>(`/checkin/privilege/bindings/${id}`)
}
