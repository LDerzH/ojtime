import request from './request'
import type {
  AdminAiConversationPageVO,
  AdminAiSummaryVO,
  AdminAiUserPageVO,
  AiConversationDetailVO,
} from '@/types/api'

/**
 * 管理端 · AI 对话管理接口（阶段163，后端挂载于 /api/admin/ai）。
 *
 * 权限点：ai.manage（管理员专属）。
 * 注意：request baseURL 已是 `/api`，故路径写 `/admin/ai`（勿写 /api/api）。
 */

/** 顶部汇总：用过 AI 的用户数 / 会话数 / 今日提问数 */
export function getAiSummary() {
  return request.get<unknown, AdminAiSummaryVO>('/admin/ai/summary')
}

/** 用过 AI 的用户分页（关键词匹配用户名 / 实名） */
export function listAiUsers(params: { keyword?: string; page?: number; size?: number }) {
  return request.get<unknown, AdminAiUserPageVO>('/admin/ai/users', { params })
}

/** 某用户的会话分页（未删，倒序） */
export function listUserAiConversations(
  userId: number,
  params: { page?: number; size?: number },
) {
  return request.get<unknown, AdminAiConversationPageVO>(
    `/admin/ai/users/${userId}/conversations`,
    { params },
  )
}

/** 某会话全部消息 */
export function getAdminAiConversation(id: number) {
  return request.get<unknown, AiConversationDetailVO>(`/admin/ai/conversations/${id}`)
}

/** 软删会话 */
export function deleteAdminAiConversation(id: number) {
  return request.delete<unknown, null>(`/admin/ai/conversations/${id}`)
}
