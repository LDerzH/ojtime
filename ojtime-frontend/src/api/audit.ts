import request from './request'
import type { AuditActionVO, AuditLogPageVO } from '@/types/api'

/**
 * 审计日志接口（阶段57）。
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}。
 * 权限点：system.audit（管理员专属）。
 */

/** 分页查询条件 */
export interface AuditLogQuery {
  actorId?: number
  action?: string
  targetType?: string
  /** 起始时间（含），ISO-8601 */
  from?: string
  /** 结束时间（含），ISO-8601 */
  to?: string
  keyword?: string
  page?: number
  size?: number
}

/** 分页查询审计日志（时间倒序） */
export function listAuditLogs(params: AuditLogQuery) {
  return request.get<unknown, AuditLogPageVO>('/admin/audit-logs', { params })
}

/** 可选动作清单（筛选下拉用） */
export function listAuditActions() {
  return request.get<unknown, AuditActionVO[]>('/admin/audit-logs/actions')
}
