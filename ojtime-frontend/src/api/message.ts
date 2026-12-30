import request from './request'
import type {
  ConversationDetailVO,
  ConversationMessagePageVO,
  ConversationVO,
  MessagePageVO,
  MessageVO,
  SendMessageRequest,
  ThreadVO,
  UnreadCountVO,
  UserSearchVO,
} from '@/types/api'

/**
 * 私信 / 答疑接口（/api/messages、/api/users）。
 *
 * 全部需登录；发送走权限点 `message.send`（所有登录用户）。
 * 会话恒以当前用户为一端，不会返回他人会话。
 *
 * request 响应拦截器已统一解包 {code,message,data}，返回值即 data 载荷。
 */

/** 我的会话列表（旧接口，按最后消息时间倒序，含未读数；单聊兼容口径） */
export function listThreads() {
  return request.get<unknown, ThreadVO[]>('/messages/threads')
}

/**
 * 会话混排列表（单聊 direct + 群聊 group，按 lastAt 倒序）。
 * 一条 SQL 聚合，无 N+1；群聊行 other* 字段为 null。
 */
export function listConversations() {
  return request.get<unknown, ConversationVO[]>('/messages/conversations')
}

/** 会话详情（群名 / 成员 / 我的角色）；非成员返回 404 */
export function getConversation(id: number) {
  return request.get<unknown, ConversationDetailVO>(`/messages/conversations/${id}`)
}

/**
 * 会话历史消息（keyset 游标分页，禁止 offset 深分页）。
 * items 按 id 倒序（最新在前）；读取即自动已读。
 * @param beforeId 游标：取比该 id 更早的消息；首屏不传
 * @param size 每页条数，默认 50
 */
export function getConversationMessages(
  id: number,
  beforeId?: number | null,
  size = 50,
) {
  return request.get<unknown, ConversationMessagePageVO>(
    `/messages/conversations/${id}/messages`,
    { params: { beforeId: beforeId ?? undefined, size } },
  )
}

/** 建群（仅站长 id=2 且 isOwner=true，后端硬身份校验，其他人 403） */
export function createGroup(title: string, memberIds: number[]) {
  return request.post<unknown, ConversationDetailVO>('/messages/groups', { title, memberIds })
}

/** 拉人进群（仅站长；userIds 去重，上限 200） */
export function addGroupMembers(id: number, userIds: number[]) {
  return request.post<unknown, ConversationDetailVO>(
    `/messages/groups/${id}/members`,
    { userIds },
  )
}

/** 移出群成员（仅站长；群主不可被移，后端兜底） */
export function removeGroupMember(id: number, userId: number) {
  return request.delete<unknown, void>(`/messages/groups/${id}/members/${userId}`)
}

/** 主动退群（站长不可退，后端兜底） */
export function leaveGroup(id: number) {
  return request.post<unknown, void>(`/messages/groups/${id}/leave`)
}

/** 解散群聊（软删除，仅站长；成员与历史消息留库，后端二次校验） */
export function dissolveGroup(id: number) {
  return request.delete<unknown, void>(`/messages/groups/${id}`)
}

/** 与某人的消息（时间升序、分页）；读取即把该人发来的未读标记已读 */
export function getMessagesWith(userId: number, page = 1, size = 50) {
  return request.get<unknown, MessagePageVO>(`/messages/with/${userId}`, {
    params: { page, size },
  })
}

/**
 * 统一发信：toUserId（单聊）与 conversationId（会话，群/单聊）二选一。
 * 传 conversationId 时后端忽略 toUserId。
 */
export function sendMessage(data: SendMessageRequest) {
  return request.post<unknown, MessageVO>('/messages', data)
}

/** 我的未读消息数（导航红点；后端已合并单聊+群聊未读） */
export function getUnreadCount() {
  return request.get<unknown, UnreadCountVO>('/messages/unread-count')
}

/** 按用户名 / 真实姓名搜索用户（空关键词返回空列表） */
export function searchUsers(keyword: string) {
  return request.get<unknown, UserSearchVO[]>('/users/search', { params: { keyword } })
}

/** 当前用户可提问的老师或校区负责人（「向老师提问」选人） */
export function listStaff() {
  return request.get<unknown, UserSearchVO[]>('/users/staff')
}
