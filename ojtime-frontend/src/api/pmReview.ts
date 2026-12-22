import request from './request'

/**
 * 私信内容复审（/api/admin/pm-reviews，阶段212）。
 *
 * 私信按年级送审：命中后消息存为 pending，收件人看不到（仅发件人与管理员可见）；
 * AI 语义复审通过则自动投递，否则留在本队列由管理员最终确认。
 */

export interface PmReviewItem {
  id: number
  fromId: number
  fromName: string | null
  toId: number
  toName: string | null
  content: string
  fileName: string | null
  reviewStatus: string
  reviewLabel: string | null
  reviewReason: string | null
  reviewEngine: string | null
  createdAt: string
  reviewedAt: string | null
  /** AI 复审结论：true=建议投递 false=建议拦截 null=未得出结论 */
  aiReviewAllow: boolean | null
  aiReviewReason: string | null
  aiReviewedAt: string | null
}

export interface PmReviewPage {
  items: PmReviewItem[]
  total: number
  page: number
  size: number
  pendingCount: number
  aiApprovedCount: number
}

/** 审核队列（默认只列待审） */
export function listPmReviews(params: {
  status?: 'pending' | 'approved' | 'rejected' | 'aiApproved' | 'all'
  page?: number
  size?: number
}) {
  return request.get<unknown, PmReviewPage>('/admin/pm-reviews', { params })
}

/** 通过：私信正常投递给收件人 */
export function approvePmReview(id: number) {
  return request.post(`/admin/pm-reviews/${id}/approve`)
}

/** 驳回：收件人永远看不到这条私信 */
export function rejectPmReview(id: number, reason: string) {
  return request.post(`/admin/pm-reviews/${id}/reject`, { reason })
}
