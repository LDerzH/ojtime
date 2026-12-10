import request from './request'
import type { AuditAlertPageVO } from '@/types/api'

/**
 * 审计告警接口（阶段100，后端挂载于 /api/admin/audit-alerts）。
 *
 * 需管理员专属权限点 `system.audit`。响应拦截器已统一解包 {code,message,data}。
 */

/** 分页查询条件 */
export interface AuditAlertQuery {
  /** true=仅未处理；false=仅已处理；省略=全部 */
  acknowledged?: boolean
  page?: number
  size?: number
}

/** 分页列出审计告警（GET /admin/audit-alerts/list）。 */
export function listAuditAlerts(params: AuditAlertQuery = {}) {
  return request.get<unknown, AuditAlertPageVO>('/admin/audit-alerts/list', { params })
}

/** 标记告警已处理（POST /admin/audit-alerts/{id}/ack）。 */
export function ackAuditAlert(id: number) {
  return request.post<unknown, null>(`/admin/audit-alerts/${id}/ack`)
}
