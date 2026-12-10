import request from './request'
import type { LadderMeVO, LadderVO, RecomputeResultVO } from '@/types/api'

/**
 * 天梯（Elo 积分）接口。
 *
 * - GET /api/ladder      天梯榜（公开，分页）
 * - GET /api/ladder/me   我的天梯分 + 涨跌明细（需登录）
 * - POST /api/admin/ladder/recompute  全量重算（owner/admin）
 */

/** 天梯榜查询参数 */
export interface LadderListParams {
  page?: number
  size?: number
}

/** 天梯榜（分页，公开） */
export function getLadder(params: LadderListParams = {}) {
  return request.get<unknown, LadderVO>('/ladder', { params })
}

/** 我的天梯分 + 涨跌明细 */
export function getLadderMe() {
  return request.get<unknown, LadderMeVO>('/ladder/me')
}

/** 全量重算天梯（管理员） */
export function recomputeLadder() {
  return request.post<unknown, RecomputeResultVO>('/admin/ladder/recompute')
}
