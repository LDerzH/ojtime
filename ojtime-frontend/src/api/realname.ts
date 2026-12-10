import request from './request'
import type {
  RealnameMeVO,
  RealnamePendingPageVO,
  RealnameReviewRequest,
  RealnameSettingsVO,
  RealnameSubmitRequest,
} from '@/types/api'

/**
 * 实名认证接口（/api/realname，阶段49）。
 *
 * 后端契约（见 RealnameController）：
 * - GET  /realname/me                 我的实名状态（登录即可）
 * - POST /realname/submit             提交实名（登录即可）
 * - GET  /realname/pending            待审列表（需 realname.review）
 * - POST /realname/{userId}/approve   审核通过（需 realname.review；可纠正姓名/年级/班级）
 * - POST /realname/{userId}/reject    审核拒绝（需 realname.review）
 * - GET  /realname/settings           读三态角色绑定（需 realname.review 或 system.setting）
 * - PUT  /realname/settings           写三态角色绑定（同上）
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}。
 */

/** 我的实名状态 */
export function getMyRealname() {
  return request.get<unknown, RealnameMeVO>('/realname/me')
}

/** 提交实名认证 */
export function submitRealname(data: RealnameSubmitRequest) {
  return request.post<unknown, RealnameMeVO>('/realname/submit', data)
}

/** 待审实名分页列表（需 realname.review） */
export function listPendingRealname(params: { page?: number; size?: number; keyword?: string } = {}) {
  return request.get<unknown, RealnamePendingPageVO>('/realname/pending', { params })
}

/** 审核通过（可携带纠正后的 realname / gradeId / clazzId） */
export function approveRealname(userId: number, data: RealnameReviewRequest = {}) {
  return request.post<unknown, RealnameMeVO>(`/realname/${userId}/approve`, data)
}

/** 审核拒绝（带理由） */
export function rejectRealname(userId: number, data: RealnameReviewRequest = {}) {
  return request.post<unknown, RealnameMeVO>(`/realname/${userId}/reject`, data)
}

/** 管理员代实名：替指定用户填写并直接通过（需 realname.review） */
export function fillRealname(userId: number, data: RealnameReviewRequest) {
  return request.post<unknown, RealnameMeVO>(`/realname/${userId}/fill`, data)
}

/** 读三态角色绑定 */
export function getRealnameSettings() {
  return request.get<unknown, RealnameSettingsVO>('/realname/settings')
}

/** 写三态角色绑定（null 表示清空该项） */
export function updateRealnameSettings(data: RealnameSettingsVO) {
  return request.put<unknown, RealnameSettingsVO>('/realname/settings', data)
}
