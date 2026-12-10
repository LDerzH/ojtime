import request from './request'
import type { CoinMeVO, CoinTransactionPageVO, CoinOverviewVO, GiftRequest, GiftResultVO } from '@/types/api'

/**
 * 哇点模块接口（/api/coin）。
 */

/** 余额 + 累计 + 今日签到状态 + 互赠开关 */
export function getCoinMe() {
  return request.get<unknown, CoinMeVO>('/coin/me')
}

/** 我的哇点流水（分页） */
export function listCoinTransactions(params: { page?: number; size?: number } = {}) {
  return request.get<unknown, CoinTransactionPageVO>('/coin/transactions', { params })
}

/** 互赠哇点（登录） */
export function giftCoin(data: GiftRequest) {
  return request.post<unknown, GiftResultVO>('/coin/gift', data)
}

/** 全员哇点总览（需 coin.overview） */
export function getCoinOverview(params: { page?: number; size?: number; keyword?: string } = {}) {
  return request.get<unknown, CoinOverviewVO>('/coin/overview', { params })
}

/** 指定用户的哇点流水（看他人需 coin.overview） */
export function listUserCoinTransactions(userId: number, params: { page?: number; size?: number } = {}) {
  return request.get<unknown, CoinTransactionPageVO>('/coin/transactions', { params: { ...params, userId } })
}

/** 增减哇点（管理/教师；正=加 负=扣） */
export function adjustCoin(data: { userId: number; amount: number; reason?: string }) {
  return request.post<unknown, { balance: number }>('/admin/coin/adjust', data)
}
