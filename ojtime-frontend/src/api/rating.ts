import request from './request'
import type { OjRatingDetailVO, OjRatingEntryVO, OjRatingRecomputeVO, UserViolationVO } from '@/types/api'

/**
 * OJ 积分（综合排行）接口（144）。
 *
 * - GET /api/rating                    积分榜（公开只读；clazzId 可选 = 班内榜）
 * - GET /api/rating/users/{userId}     单用户构成明细（公开只读）
 * - GET/PUT /api/admin/rating/settings 管理端参数读写（owner/admin）
 * - POST /api/admin/rating/recompute   全量重算（owner/admin）
 *
 * request 拦截器已统一解包 {code,message,data}，故返回类型即 data 载荷。
 */

/** 积分榜查询参数 */
export interface OjRatingParams {
  limit?: number
  /** 分页偏移：返回的名次从 offset+1 开始连续编号（排行榜翻页用） */
  offset?: number
  /** 可选：班级 id（不传=全站；传=该班内部榜） */
  clazzId?: number
}

/** 积分榜（单值） */
export function getOjRating(params: OjRatingParams = {}) {
  return request.get<unknown, OjRatingEntryVO[]>('/rating', { params })
}

/** 单用户 OJ 积分构成明细 */
export function getOjRatingDetail(userId: number) {
  return request.get<unknown, OjRatingDetailVO>(`/rating/users/${userId}`)
}

/** 管理端：OJ 积分配置（字符串 map） */
export type OjRatingSettingsMap = Record<string, string>

/** 管理员读取 OJ 积分配置 */
export function adminGetOjRatingSettings() {
  return request.get<unknown, OjRatingSettingsMap>('/admin/rating/settings')
}

/** 管理员批量写入 OJ 积分配置，返回写入后的全部配置 */
export function adminUpdateOjRatingSettings(data: Record<string, string>) {
  return request.put<unknown, OjRatingSettingsMap>('/admin/rating/settings', data)
}

/** 管理员全量重算 OJ 积分 */
export function adminRecomputeOjRating() {
  return request.post<unknown, OjRatingRecomputeVO>('/admin/rating/recompute')
}

/**
 * 单用户每条违规的当前扣分（B 批新增，只读，system.setting 权限）。
 * 无该权限的用户不要调用（后端 403）；不落库、不触发重算。
 */
export function adminGetUserViolations(userId: number) {
  return request.get<unknown, UserViolationVO>(`/admin/rating/users/${userId}/violations`)
}

export function getMyRatingViolations() {
  return request.get<unknown, UserViolationVO>('/rating/me/violations')
}
