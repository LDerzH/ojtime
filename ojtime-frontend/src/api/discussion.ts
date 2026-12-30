import request from './request'
import type {
  ContentVersionVO,
  DiscussionCategory,
  DiscussionCreateRequest,
  DiscussionDetailVO,
  DiscussionListParams,
  DiscussionModerateRequest,
  DiscussionPageVO,
  DiscussionReplyRequest,
  DiscussionReplyVO,
  DiscussionUpdateRequest,
} from '@/types/api'

/**
 * 讨论区接口（/api/discussions，阶段19）。
 *
 * 公开只读：GET 列表 / 详情（未登录也可访问，详情浏览量 +1）。
 * 登录写入：发帖 / 回复走权限点 `discuss.post`；
 * 编辑 / 删除走「作者本人 或 `discuss.moderate`」；
 * 版主操作（置顶 / 精华 / 锁定）走 `discuss.moderate`。
 *
 * request 响应拦截器已统一解包 {code,message,data}，这里返回值即 data 载荷。
 */

/** 分类元数据：值 / 中文标签 / Element 标签色 */
export interface DiscussionCategoryMeta {
  value: DiscussionCategory
  label: string
  tag: 'primary' | 'success' | 'warning' | 'danger' | 'info'
}

/** 分类分组（3 组：公告与反馈 / 学习交流 / 自由讨论） */
export interface DiscussionCategoryGroup {
  label: string
  items: DiscussionCategoryMeta[]
}

/** 分类分组（阶段189：去掉「公告」分类，平铺无分组） */
export const DISCUSSION_CATEGORY_GROUPS: ReadonlyArray<DiscussionCategoryGroup> = [
  {
    label: '',
    items: [
      { value: 'bug', label: '反馈', tag: 'warning' },
      { value: 'help', label: '求助', tag: 'warning' },
      { value: 'algo', label: '算法', tag: 'primary' },
      { value: 'review', label: '复盘', tag: 'success' },
      { value: 'share', label: '分享', tag: 'info' },
      { value: 'chat', label: '闲聊', tag: 'info' },
    ],
  },
]

/** 扁平化的分类元数据（用于 radio / 下拉等） */
export const DISCUSSION_CATEGORIES: ReadonlyArray<DiscussionCategoryMeta> =
  DISCUSSION_CATEGORY_GROUPS.flatMap((g) => g.items)

/** 分类 → 中文标签（未知值原样返回） */
export function categoryLabel(category: string): string {
  return DISCUSSION_CATEGORIES.find((c) => c.value === category)?.label ?? category
}

/** 分类 → Element 标签色 */
export function categoryTag(category: string): 'primary' | 'success' | 'warning' | 'danger' | 'info' {
  return DISCUSSION_CATEGORIES.find((c) => c.value === category)?.tag ?? 'info'
}

/** 分页列表（公开；置顶优先；sort：latest/last_reply/most_replies/most_views/most_likes） */
export function listDiscussions(params: DiscussionListParams = {}) {
  return request.get<unknown, DiscussionPageVO>('/discussions', { params })
}

/** 帖子详情（公开；浏览量 +1，含回复分页列表） */
export function getDiscussion(id: number, params?: { page?: number; size?: number; desc?: boolean }) {
  return request.get<unknown, DiscussionDetailVO>(`/discussions/${id}`, { params })
}

/** 发帖（`discuss.post`） */
export function createDiscussion(data: DiscussionCreateRequest) {
  return request.post<unknown, DiscussionDetailVO>('/discussions', data)
}

/** 编辑（作者 或 `discuss.moderate`） */
export function updateDiscussion(id: number, data: DiscussionUpdateRequest) {
  return request.put<unknown, DiscussionDetailVO>(`/discussions/${id}`, data)
}

/** 删除（软删；作者 或 `discuss.moderate`） */
export function deleteDiscussion(id: number) {
  return request.delete<unknown, null>(`/discussions/${id}`)
}

/** 回复（`discuss.post`；锁定帖拒绝） */
export function createDiscussionReply(id: number, data: DiscussionReplyRequest) {
  return request.post<unknown, DiscussionReplyVO>(`/discussions/${id}/replies`, data)
}

/** 编辑回复（回复作者本人 或 `discuss.moderate`；版本留档） */
export function updateDiscussionReply(id: number, rid: number, data: DiscussionReplyRequest) {
  return request.put<unknown, DiscussionReplyVO>(`/discussions/${id}/replies/${rid}`, data)
}

/** 删除回复（软删；回复作者 或 `discuss.moderate`） */
export function deleteDiscussionReply(id: number, rid: number) {
  return request.delete<unknown, null>(`/discussions/${id}/replies/${rid}`)
}

/** 版主操作：置顶 / 精华 / 锁定（`discuss.moderate`） */
export function moderateDiscussion(id: number, data: DiscussionModerateRequest) {
  return request.post<unknown, DiscussionDetailVO>(`/discussions/${id}/moderate`, data)
}

// ---- 历史版本（作者本人 或 `discuss.moderate`）----

/** 帖子历史版本列表 */
export function listDiscussionVersions(id: number) {
  return request.get<unknown, ContentVersionVO[]>(`/discussions/${id}/versions`)
}

/** 帖子某历史版本正文 */
export function getDiscussionVersion(id: number, versionNo: number) {
  return request.get<unknown, ContentVersionVO>(`/discussions/${id}/versions/${versionNo}`)
}

/** 回滚帖子到某历史版本（`discuss.moderate`） */
export function rollbackDiscussion(id: number, versionNo: number) {
  return request.post<unknown, DiscussionDetailVO>(`/discussions/${id}/versions/${versionNo}/rollback`)
}

/** 回复历史版本列表 */
export function listReplyVersions(id: number, rid: number) {
  return request.get<unknown, ContentVersionVO[]>(`/discussions/${id}/replies/${rid}/versions`)
}

/** 回复某历史版本正文 */
export function getReplyVersion(id: number, rid: number, versionNo: number) {
  return request.get<unknown, ContentVersionVO>(`/discussions/${id}/replies/${rid}/versions/${versionNo}`)
}

/** 回滚回复到某历史版本（`discuss.moderate`） */
export function rollbackReply(id: number, rid: number, versionNo: number) {
  return request.post<unknown, DiscussionReplyVO>(`/discussions/${id}/replies/${rid}/versions/${versionNo}/rollback`)
}
