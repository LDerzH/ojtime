import request from './request'

/**
 * 回复内容复审（/api/admin/reply-reviews，阶段211）。
 *
 * 内容命中审核后先隐藏（仅作者可见），AI 语义复审通过则自动放出；
 * 无论结果如何都留在本队列，由管理员最终确认。
 */

export interface ReplyReviewItem {
  id: number
  discussionId: number
  content: string | null
  authorId: number
  authorName: string | null
  reviewStatus: string
  reviewLabel: string | null
  reviewReason: string | null
  reviewEngine: string | null
  createdAt: string
  reviewedAt: string | null
  /** AI 复审结论：true=建议放出 false=建议隐藏 null=未得出结论 */
  aiReviewAllow: boolean | null
  /** AI 复审理由 */
  aiReviewReason: string | null
  aiReviewedAt: string | null
}

export interface ReplyReviewPage {
  items: ReplyReviewItem[]
  total: number
  page: number
  size: number
  pendingCount: number
  aiApprovedCount: number
}

/** 审核队列（默认只列待审） */
export function listReplyReviews(params: {
  status?: 'pending' | 'approved' | 'rejected' | 'aiApproved' | 'all'
  page?: number
  size?: number
}) {
  return request.get<unknown, ReplyReviewPage>('/admin/reply-reviews', { params })
}

/** 通过：内容对外显示 */
export function approveReplyReview(id: number) {
  return request.post(`/admin/reply-reviews/${id}/approve`)
}

/** 驳回：保持隐藏 */
export function rejectReplyReview(id: number, reason: string) {
  return request.post(`/admin/reply-reviews/${id}/reject`, { reason })
}
