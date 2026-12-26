import request from './request'

/**
 * 系统设置模块接口（GET/PUT /api/settings、/api/admin/settings）。
 *
 * 注意：request 的响应拦截器已统一解包 {code,message,data}，
 * 因此这里的返回值类型即 data 载荷本身（key -> value 的 map）。
 */

/** 公开设置项：key（点分字符串） -> value */
export type SettingsMap = Record<string, string>

/** 公开 GET /api/settings：返回所有公开设置项（含默认值兜底） */
export function getSettings(key?: string) {
  return request.get<unknown, SettingsMap>('/settings', { params: { keys: key } })
}

/** 管理员 GET /api/admin/settings：读取当前设置 */
export function adminGetSettings() {
  return request.get<unknown, SettingsMap>('/admin/settings')
}

/** 管理员 PUT /api/admin/settings：批量写入 {key: value}，返回写入后的这批值 */
export function adminUpdateSettings(data: Record<string, string>) {
  return request.put<unknown, SettingsMap>('/admin/settings', data)
}

/** 健康告警测试单通道结果 */
export interface AlertTestChannel {
  name: string
  ok: boolean
  detail: string
}

/** 健康告警测试返回体 */
export interface AlertTestResult {
  ok: boolean
  message?: string
  channels: AlertTestChannel[]
}

/** 管理员 POST /api/admin/settings/alert-test：用已保存的配置发送测试告警 */
export function testAlertChannels() {
  return request.post<unknown, AlertTestResult>('/admin/settings/alert-test', {})
}

/** 管理员 POST /api/admin/system/restart：一键重启评测服务（仅站点所有者） */
export function restartJudgeService() {
  return request.post<unknown, { ok: boolean; message: string; delaySeconds?: number }>(
    '/admin/system/restart',
  )
}

/** 站长 GET /api/admin/studio/status：读取 Studio 基础设施运行状态 */
export interface StudioWorkerStatus {
  infraEnabled: boolean
  workerReachable: boolean
  activeRelays: number
}

export function adminGetStudioStatus() {
  return request.get<unknown, StudioWorkerStatus>('/admin/studio/status')
}
