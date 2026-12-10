import request from './request'
import type { RankingEntryVO, RankingType } from '@/types/api'

/**
 * 排行榜接口（/api/ranking，公开只读）。
 *
 * - 不传 clazzId：全站榜；
 * - 传 clazzId：只统计该班级成员，并「班内重新排名」（名次从 1 起，非全站名次）。
 */

/** 榜单请求参数 */
export interface RankingParams {
  /** 榜单类型：ac=总AC题数 / active=近7天AC题数 / coin=累计哇点 */
  type?: RankingType
  limit?: number
  /** 分页偏移：返回的名次从 offset+1 开始连续编号（排行榜翻页用） */
  offset?: number
  /** 可选：班级 id（不传=全站；传=该班内部榜） */
  clazzId?: number
}

/** 取某一类榜单（可选按班级筛选） */
export function getRanking(params: RankingParams = {}) {
  return request.get<unknown, RankingEntryVO[]>('/ranking', { params })
}
