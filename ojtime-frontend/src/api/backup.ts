import request from './request'
import type { BackupFileVO, BackupResultVO } from '@/types/api'

/**
 * 备份 / 恢复管理接口（阶段100，后端挂载于 /api/admin/backup）。
 *
 * 注意：request baseURL 已是 `/api`，故路径写 `/admin/backup`（**勿写 /api/api**）。
 * 响应拦截器已统一解包 {code,message,data}，返回值即 data 载荷。
 *
 * 权限点：全部需 `system.backup`；其中「恢复」额外要求「仅站点所有者」。
 */

// ---------------------------------------------------------------------------
// 数据库备份
// ---------------------------------------------------------------------------

/** 一键备份（POST /admin/backup）。返回生成的备份文件信息。 */
export function createBackup() {
  return request.post<unknown, BackupResultVO>('/admin/backup')
}

/** 备份文件列表（GET /admin/backup/list）。 */
export function listBackups() {
  return request.get<unknown, BackupFileVO[]>('/admin/backup/list')
}

/**
 * 下载备份文件（GET /admin/backup/download/{name}）。
 *
 * ⚠️ 后端返回二进制流（非 JSON）。沿用项目既有 blob 下载范式
 * （见 api/myfile.ts · adminDownloadMyFile）：`responseType:'blob'`，
 * request 响应拦截器对非 {code,message,data} 结构会原样返回 response.data（即 Blob）。
 */
export function downloadBackupBlob(name: string) {
  return request.get<unknown, Blob>(`/admin/backup/download/${encodeURIComponent(name)}`, {
    responseType: 'blob',
  })
}

/** 删除备份文件（DELETE /admin/backup/{name}）。 */
export function deleteBackup(name: string) {
  return request.delete<unknown, null>(`/admin/backup/${encodeURIComponent(name)}`)
}

/**
 * 恢复数据库（POST /admin/backup/restore/{name}）—— **危险操作**。
 * 除 `system.backup` 外还要求「仅站点所有者」；confirm 须等于当前站点名做二次确认。
 */
export function restoreBackup(name: string, confirm: string) {
  return request.post<unknown, BackupResultVO>(`/admin/backup/restore/${encodeURIComponent(name)}`, {
    confirm,
  })
}

// ---------------------------------------------------------------------------
// 文件数据备份
// ---------------------------------------------------------------------------

/**
 * 一键文件备份（POST /admin/backup/files）。
 *
 * @param includeSubmissions 是否包含提交源码（完整备份）
 */
export function createFilesBackup(includeSubmissions: boolean) {
  return request.post<unknown, BackupResultVO>(
    '/admin/backup/files',
    null,
    { params: { includeSubmissions } },
  )
}

/** 文件备份列表（GET /admin/backup/files/list）。 */
export function listFilesBackups() {
  return request.get<unknown, BackupFileVO[]>('/admin/backup/files/list')
}

/** 文件备份汇总（GET /admin/backup/files/summary）：总份数、总占用等。 */
export function getFilesSummary() {
  return request.get<unknown, {
    count: number
    totalBytes: number
    totalSizeText: string
    liteCount: number
    fullCount: number
  }>('/admin/backup/files/summary')
}

/** 下载文件备份（GET /admin/backup/files/download/{name}）。二进制流。 */
export function downloadFilesBackupBlob(name: string) {
  return request.get<unknown, Blob>(`/admin/backup/files/download/${encodeURIComponent(name)}`, {
    responseType: 'blob',
  })
}

/** 删除文件备份（DELETE /admin/backup/files/{name}）。 */
export function deleteFilesBackup(name: string) {
  return request.delete<unknown, null>(`/admin/backup/files/${encodeURIComponent(name)}`)
}

/**
 * 恢复文件数据（POST /admin/backup/files/restore/{name}）—— **危险操作**。
 * 需 `system.backup` + 仅站点所有者；confirm 须等于当前站点名做二次确认。
 */
export function restoreFilesBackup(name: string, confirm: string) {
  return request.post<unknown, BackupResultVO>(
    `/admin/backup/files/restore/${encodeURIComponent(name)}`,
    { confirm },
  )
}

export interface SiteRecoveryPoint {
  name: string
  capturedAt: string
  verifiedAt: string | null
}

export interface SiteBackupSchedule {
  enabled: boolean
  time: string
  retentionDays: number
}

export interface SiteBackupStatus {
  available: boolean
  backup: 'ready' | 'running' | 'failed' | 'unavailable'
  rehearsal: SiteBackupStatus['backup'] | null
  points: SiteRecoveryPoint[]
  schedule: SiteBackupSchedule
  lastScheduled: { startedAt: string; result: 'success' | 'failed' } | null
  automaticRunning: boolean
}

export function getSiteBackupStatus(rehearsal?: string) {
  return request.get<unknown, SiteBackupStatus>('/admin/backup/site', { params: { rehearsal } })
}

export function createSiteBackup() {
  return request.post<unknown, null>('/admin/backup/site')
}

export function rehearseSiteBackup(name: string) {
  return request.post<unknown, null>(`/admin/backup/site/${encodeURIComponent(name)}/rehearse`)
}

export function saveSiteBackupSchedule(schedule: SiteBackupSchedule) {
  return request.put<unknown, SiteBackupSchedule>('/admin/backup/site/schedule', schedule)
}
