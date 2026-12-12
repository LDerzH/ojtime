import request from './request'
import type { ReportCreateRequest, ReportHandleRequest, ReportVO } from '@/types/api'

/**
 * 内容审核 / 举报模块接口（/api/reports、/api/admin/reports）。
 */

/** 举报讨论/回复（登录即可，重复举报幂等） */
export function createReport(data: ReportCreateRequest) {
  return request.post<unknown, ReportVO>('/reports', data)
}

/** 举报列表（content.moderate）；status 可选（pending/resolved/ignored），userId 可选=按被举报对象作者过滤 */
export function adminListReports(params: { status?: string; userId?: number } = {}) {
  return request.get<unknown, ReportVO[]>('/admin/reports', { params })
}

/** 查看举报目标的原文及附件名称。 */
export function getReportTargetContent(id: number) {
  return request.get<unknown, { text: string | null; attachmentName: string | null }>(`/admin/reports/${id}/content`)
}

/** 处理举报（content.moderate）：delete 删除内容 / ignore 忽略 */
export function handleReport(id: number, data: ReportHandleRequest) {
  return request.post<unknown, ReportVO>(`/admin/reports/${id}/handle`, data)
}

/** 仅加载举报目标关联的图片，使用正常登录鉴权。 */
export function getReportImage(id: number, fileId?: string) {
  return request.get<unknown, Blob>('/admin/reports/' + id + '/image', {
    params: { fileId },
    responseType: 'blob',
  })
}
