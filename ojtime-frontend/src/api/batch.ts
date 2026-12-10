import request from './request'
import type { BatchResultVO } from '@/types/api'

/**
 * 批量操作统一入口（阶段100，后端挂载于 /api/admin/batch）。
 *
 * 各接口按对应权限点精确校验：
 * - 批量禁言 `mute.apply`，批量解封 `mute.lift`
 * - 批量删私信 `pm.delete`，批量删题 `problem.delete` 或 `problem.edit.any`
 * - 导出用户 `user.view`，导出提交记录 `record.view.staff`
 * 返回统一 BatchResultVO（成功 / 失败 / 失败明细）。
 */

/** 批量禁言（POST /admin/batch/mute）。durationSeconds=null 或省略 = 永久。 */
export function batchMute(data: {
  uids: number[]
  scope: string[]
  durationSeconds: number | null
  reason?: string
}) {
  return request.post<unknown, BatchResultVO>('/admin/batch/mute', data)
}

/** 批量解封（POST /admin/batch/unmute）。 */
export function batchUnmute(uids: number[]) {
  return request.post<unknown, BatchResultVO>('/admin/batch/unmute', { uids })
}

/** 批量删私信（软删，POST /admin/batch/pm/delete）。 */
export function batchPmDelete(ids: number[]) {
  return request.post<unknown, BatchResultVO>('/admin/batch/pm/delete', { ids })
}

/** 批量删题（软删，POST /admin/batch/problem/delete）。 */
export function batchProblemDelete(ids: number[]) {
  return request.post<unknown, BatchResultVO>('/admin/batch/problem/delete', { ids })
}

/**
 * 导出用户 Excel（GET /admin/batch/export/users）。
 *
 * ⚠️ 后端返回二进制 xlsx（非 JSON）。沿用项目既有 blob 下载范式
 * （见 api/myfile.ts）：`responseType:'blob'`，由调用方触发保存。
 */
export function exportUsersBlob() {
  return request.get<unknown, Blob>('/admin/batch/export/users', { responseType: 'blob' })
}

/** 导出提交记录 Excel（GET /admin/batch/export/records）。同样为二进制 xlsx。 */
export function exportRecordsBlob() {
  return request.get<unknown, Blob>('/admin/batch/export/records', { responseType: 'blob' })
}
