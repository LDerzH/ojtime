import request from './request'
import type {
  AiChatReplyVO,
  AiConversationDetailVO,
  AiConversationListVO,
  AiHistoryPageVO,
  AiStatusVO,
  ChatMessage,
} from '@/types/api'

/**
 * AI 答疑接口（/api/ai）。
 *
 * 全部需登录；提问走权限点 `ai.use`（所有登录用户）。
 * request 响应拦截器已统一解包 {code,message,data}，返回值即 data 载荷。
 */

/** AI 答疑状态（开关 / 是否已配置 / 今日剩余次数） */
export function getAiStatus() {
  return request.get<unknown, AiStatusVO>('/ai/status')
}

/** 用哇点兑换 AI 使用次数（1 哇点 = 1 次）。返回 { creditRemain } */
export function exchangeAiCredit(count: number) {
  return request.post<unknown, { creditRemain: number }>('/ai/credit/exchange', { count })
}

/**
 * 提问：body { messages, problemId?, conversationId? }，返回 { reply, provider, model, conversationId }。
 * - 不传 conversationId → 后端新建会话；
 * - 传 conversationId → 续聊该会话（非本人/已删则后端退化为新建）。
 */
export function aiChat(
  messages: ChatMessage[],
  problemId?: number | null,
  conversationId?: number | null,
) {
  return request.post<unknown, AiChatReplyVO>('/ai/chat', {
    messages,
    problemId: problemId ?? undefined,
    conversationId: conversationId ?? undefined,
  })
}

/** 我的历史消息（分页，倒序；旧接口，保留） */
export function getAiHistory(page = 1, size = 20) {
  return request.get<unknown, AiHistoryPageVO>('/ai/history', { params: { page, size } })
}

/** 我的会话列表（未删，按更新时间倒序，分页） */
export function listAiConversations(page = 1, size = 50) {
  return request.get<unknown, AiConversationListVO>('/ai/conversations', {
    params: { page, size },
  })
}

/** 某会话详情（含全部消息；非本人 → 404） */
export function getAiConversation(id: number) {
  return request.get<unknown, AiConversationDetailVO>(`/ai/conversations/${id}`)
}

/** 软删会话 */
export function deleteAiConversation(id: number) {
  return request.delete<unknown, null>(`/ai/conversations/${id}`)
}
