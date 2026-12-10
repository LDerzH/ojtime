import request from './request'

/**
 * 通用点赞接口（题解 / 讨论）。所有登录用户可用。
 */

export type ReactionType = 'solution' | 'discussion'

/** 点赞 / 取消（切换）；返回 { liked, count } */
export function toggleReaction(type: ReactionType, id: number) {
  return request.post<unknown, { liked: boolean; count: number }>(`/reactions/${type}/${id}/toggle`)
}
