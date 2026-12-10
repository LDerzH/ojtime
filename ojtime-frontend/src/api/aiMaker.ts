import request from './request'
import type {
  AiMakerMessageVO,
  AiMakerSessionDetailVO,
  AiMakerSessionPageVO,
  AiMakerSessionVO,
} from '@/types/api'

/**
 * AI 造题 · 对话式接口（173 · /api/ai-maker）。
 *
 * 全部需登录，且要求教师 / 管理员身份（identity.teacher 或 identity.admin）。
 * request 响应拦截器已统一解包 {code,message,data}，返回值即 data 载荷。
 */

/** 新建对话 → 返回会话（含 id）。 */
export function createAiMakerSession() {
  return request.post<unknown, AiMakerSessionVO>('/ai-maker/session')
}

/** 我的会话列表（倒序分页）；管理员 all=true 可看全部。 */
export function listAiMakerSessions(page = 1, size = 20, all = false) {
  return request.get<unknown, AiMakerSessionPageVO>('/ai-maker/sessions', {
    params: { page, size, all },
  })
}

/** 会话详情（含全部消息，正序）。 */
export function getAiMakerSession(id: number) {
  return request.get<unknown, AiMakerSessionDetailVO>(`/ai-maker/session/${id}`)
}

/** 发送一条对话消息（异步派发给造题 agent，前端轮询详情拿回复）。 */
export function sendAiMakerMessage(id: number, content: string, attachmentIds: number[] = []) {
  return request.post<unknown, AiMakerMessageVO>(`/ai-maker/session/${id}/message`, {
    content,
    attachmentIds,
  })
}

/** 确认上传（硬闸门）：老师满意后调用，后端此刻签发新令牌并派发建题指令。pid 留空 = 默认 T 系列。 */
export function finalizeAiMakerSession(id: number, pid?: string) {
  return request.post<unknown, AiMakerSessionVO>(`/ai-maker/session/${id}/finalize`, {
    pid: pid ?? null,
  })
}
