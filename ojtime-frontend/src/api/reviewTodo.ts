/**
 * 统一待办工作台 · 接口薄封装（信息架构重构一期）。
 *
 * 本文件不新增任何后端接口，只把四类现成审核接口聚合成同一层调用面，
 * 供 ReviewTodo.vue 使用；处置动作直接透传既有 api 模块。
 *
 * 四类队列与权限（与后端 Controller / Service 的 PermissionService 校验一致）：
 * - 内容复审 /api/admin/reply-reviews   权限 discuss.moderate
 * - 私信复审 /api/admin/pm-reviews       权限 discuss.moderate
 * - 头像审核 /api/admin/avatars          查看 user.view；下架/恢复 user.manage
 * - 举报处理 /api/admin/reports          权限 content.moderate
 */
import {
  listReplyReviews,
  approveReplyReview,
  rejectReplyReview,
  type ReplyReviewItem,
  type ReplyReviewPage,
} from './replyReview'
import {
  listPmReviews,
  approvePmReview,
  rejectPmReview,
  type PmReviewItem,
  type PmReviewPage,
} from './pmReview'
import {
  listAvatars,
  rejectAvatar,
  restoreAvatar,
  type AdminAvatarItem,
  type AdminAvatarPage,
} from './adminAvatar'
import { adminListReports, handleReport } from './report'
import type { ReportVO, ReportHandleRequest } from '@/types/api'

/** 四类待办的 pending 计数（头像队列无 pending 概念，取「待检查」= 正常显示中的头像数） */
export interface ReviewTodoCounts {
  /** 内容复审待审数 */
  reply: number
  /** 私信复审待审数 */
  pm: number
  /** 头像待检查数（当前正常显示、尚未下架的头像） */
  avatar: number
  /** 举报待处理数 */
  report: number
}

// ---------------- 列表查询（透传既有模块） ----------------

export function fetchReplyReviews(params: { status?: 'pending' | 'approved' | 'rejected' | 'aiApproved' | 'all'; page?: number; size?: number }) {
  return listReplyReviews(params)
}

export function fetchPmReviews(params: { status?: 'pending' | 'approved' | 'rejected' | 'aiApproved' | 'all'; page?: number; size?: number }) {
  return listPmReviews(params)
}

export function fetchAvatars(params: { status?: 'all' | 'visible' | 'rejected'; page?: number; size?: number; keyword?: string }) {
  return listAvatars(params)
}

export function fetchReports(status?: string) {
  return adminListReports(status ? { status } : {})
}

// ---------------- 处置动作（透传既有模块） ----------------

export function approveReply(id: number) {
  return approveReplyReview(id)
}

export function rejectReply(id: number) {
  return rejectReplyReview(id)
}

export function approvePm(id: number) {
  return approvePmReview(id)
}

export function rejectPm(id: number) {
  return rejectPmReview(id)
}

export function rejectAvatarByUser(userId: number, reason?: string) {
  return rejectAvatar(userId, reason)
}

export function restoreAvatarByUser(userId: number) {
  return restoreAvatar(userId)
}

export function handleReportById(id: number, data: ReportHandleRequest) {
  return handleReport(id, data)
}

/**
 * 汇总四类待办数量。
 *
 * 各请求相互独立，单个失败不影响其它计数（失败项计 0），
 * 调用方按当前用户权限决定是否展示对应徽标，无权限的队列可不调用。
 */
export async function fetchReviewTodoCounts(enabled: {
  reply: boolean
  pm: boolean
  avatar: boolean
  report: boolean
}): Promise<ReviewTodoCounts> {
  const tasks: Promise<void>[] = []
  const counts: ReviewTodoCounts = { reply: 0, pm: 0, avatar: 0, report: 0 }

  if (enabled.reply) {
    tasks.push(
      listReplyReviews({ status: 'pending', page: 1, size: 1 })
        .then((p: ReplyReviewPage) => {
          counts.reply = p.pendingCount ?? p.total ?? 0
        })
        .catch(() => {}),
    )
  }
  if (enabled.pm) {
    tasks.push(
      listPmReviews({ status: 'pending', page: 1, size: 1 })
        .then((p: PmReviewPage) => {
          counts.pm = p.pendingCount ?? p.total ?? 0
        })
        .catch(() => {}),
    )
  }
  if (enabled.avatar) {
    tasks.push(
      // 头像审核是被动巡检：上传即展示，没有「待审」状态，
      // 用正常显示中的头像总数作为「待检查」口径。
      listAvatars({ status: 'visible', page: 1, size: 1 })
        .then((p: AdminAvatarPage) => {
          counts.avatar = p.total ?? 0
        })
        .catch(() => {}),
    )
  }
  if (enabled.report) {
    tasks.push(
      adminListReports({ status: 'pending' })
        .then((rows: ReportVO[]) => {
          counts.report = Array.isArray(rows) ? rows.length : 0
        })
        .catch(() => {}),
    )
  }

  await Promise.all(tasks)
  return counts
}

export type {
  ReplyReviewItem,
  ReplyReviewPage,
  PmReviewItem,
  PmReviewPage,
  AdminAvatarItem,
  AdminAvatarPage,
  ReportVO,
}
