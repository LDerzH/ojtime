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

export interface LadderAdminPage<T> {
  items: T[]
  total: number
  size: number
}

export interface LadderAdminPlayer {
  id: number
  username: string
  rating: number | null
  matches: number
  updatedAt: string | null
}

export interface LadderAdminParticipant {
  id: number
  username: string
  oldRating: number | null
  newRating: number | null
  delta: number | null
}

export interface LadderAdminBattle {
  id: number
  problemId: number
  pid: string
  title: string
  startedAt: string
  settledAt: string | null
  winner: 'A' | 'B' | 'draw' | null
  reason: string | null
  a: LadderAdminParticipant
  b: LadderAdminParticipant
}

export type LadderPlacement = 'all' | 'ranked' | 'placement' | 'unplayed'

export function getLadderAdminPlayers(params: { page: number; search: string; placement: LadderPlacement }) {
  return request.get<unknown, {
    page: LadderAdminPage<LadderAdminPlayer>
    placementMatches: number
    initialRating: number
  }>('/admin/ladder/players', { params })
}

export function getLadderAdminMatches(params: { page: number; userId?: number }) {
  return request.get<unknown, LadderAdminPage<LadderAdminBattle>>('/admin/ladder/matches', { params })
}
