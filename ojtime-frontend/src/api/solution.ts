import request from './request'
import type {
  ContentVersionVO,
  SolutionCreateRequest,
  SolutionDetailVO,
  SolutionListParams,
  SolutionPageVO,
  SolutionPendingCountVO,
  SolutionReplyRequest,
  SolutionReplyVO,
  SolutionUpdateRequest,
} from '@/types/api'

/**
 * 题解接口（/api/solutions，阶段19·独立模块）。
 *
 * 公开只读：GET 列表 / 详情（未登录也可访问，详情浏览量 +1）。
 * 登录写入：发布走权限点 `solution.post`；
 * 编辑 / 删除走「作者本人 或 `solution.moderate`」。
 *
 * request 响应拦截器已统一解包 {code,message,data}，这里返回值即 data 载荷。
 */

/** 分页列表（公开；created_at 倒序；可按 题目 / 难度 / 关键词 筛） */
export function listSolutions(params: SolutionListParams = {}) {
  return request.get<unknown, SolutionPageVO>('/solutions', { params })
}

/** 题解详情（公开；浏览量 +1） */
export function getSolution(id: number) {
  return request.get<unknown, SolutionDetailVO>(`/solutions/${id}`)
}

/** 发布题解（`solution.post`；problemId 必填） */
export function createSolution(data: SolutionCreateRequest) {
  return request.post<unknown, SolutionDetailVO>('/solutions', data)
}

/** 编辑（作者 或 `solution.moderate`） */
export function updateSolution(id: number, data: SolutionUpdateRequest) {
  return request.put<unknown, SolutionDetailVO>(`/solutions/${id}`, data)
}

/** 删除（软删；作者 或 `solution.moderate`） */
export function deleteSolution(id: number) {
  return request.delete<unknown, null>(`/solutions/${id}`)
}

// ---- 回复 / 楼中楼（对齐讨论区回复）----

/** 回复题解（`solution.post`） */
export function createSolutionReply(id: number, data: SolutionReplyRequest) {
  return request.post<unknown, SolutionReplyVO>(`/solutions/${id}/replies`, data)
}

/** 编辑回复（回复作者本人 或 `solution.moderate`） */
export function updateSolutionReply(id: number, rid: number, data: SolutionReplyRequest) {
  return request.put<unknown, SolutionReplyVO>(`/solutions/${id}/replies/${rid}`, data)
}

/** 删除回复（软删；回复作者 或 `solution.moderate`） */
export function deleteSolutionReply(id: number, rid: number) {
  return request.delete<unknown, null>(`/solutions/${id}/replies/${rid}`)
}

// ---- 审核（`solution.moderate`，教师起）----

/** 审核题解：action=approve/reject，reject 必填 reason（作者可见） */
export function reviewSolution(id: number, action: 'approve' | 'reject', reason?: string, expectedVersion?: string) {
  return request.post<unknown, SolutionDetailVO>(`/solutions/${id}/review`, { action, reason, expectedVersion })
}

/** 待审题解数量（审核入口红点角标用） */
export function getPendingSolutionCount() {
  return request.get<unknown, SolutionPendingCountVO>('/solutions/pending-count')
}

// ---- 历史版本（作者本人 或 `solution.moderate`）----

/** 历史版本列表 */
export function listSolutionVersions(id: number) {
  return request.get<unknown, ContentVersionVO[]>(`/solutions/${id}/versions`)
}

/** 查看某历史版本正文 */
export function getSolutionVersion(id: number, versionNo: number) {
  return request.get<unknown, ContentVersionVO>(`/solutions/${id}/versions/${versionNo}`)
}

/** 回滚到某历史版本（`solution.moderate`） */
export function rollbackSolution(id: number, versionNo: number) {
  return request.post<unknown, SolutionDetailVO>(`/solutions/${id}/versions/${versionNo}/rollback`)
}

export interface SolutionReviewEvent {
  id: number
  round: number
  action: 'submitted' | 'revised' | 'decision' | 'legacy'
  status: 'pending' | 'approved' | 'rejected'
  title: string | null
  content: string | null
  problemId: number | null
  reason: string | null
  occurredAt: string
}

export function listSolutionReviewHistory(id: number, before: number) {
  return request.get<unknown, SolutionReviewEvent[]>(`/solutions/${id}/review-history`, { params: { before } })
}
