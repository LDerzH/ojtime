import request from './request'
import type { RecordListPageVO, UserProfileVO } from '@/types/api'

/**
 * 个人主页接口（/api/users/{id}/profile、/api/users/{id}/records）。
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}。
 * 均需登录；未登录返回 401（拦截器跳登录）。
 */

/** 个人主页：公开资料 + 统计 + 徽章 */
export function getUserProfile(userId: number) {
  return request.get<unknown, UserProfileVO>(`/users/${userId}/profile`)
}

/** 某用户的提交记录分页（字段精简：题目/状态/时间/语言） */
export function getUserRecords(userId: number, params: { page?: number; size?: number } = {}) {
  return request.get<unknown, RecordListPageVO>(`/users/${userId}/records`, { params })
}
