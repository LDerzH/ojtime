import request from './request'
import type {
  OcrSettingsVO,
  OcrTestResultVO,
  SensitiveAllowWordPageVO,
  SensitiveAllowWordVO,
  SensitiveHitPageVO,
  SensitiveImportRequest,
  RateLimitSettingsVO,
  RateLimitStatsVO,
  SensitiveImportResultVO,
  SensitiveSettingsVO,
  SensitiveStatsVO,
  SensitiveWordLogPageVO,
  SensitiveWordPageVO,
  SensitiveWordRequest,
  SensitiveWordStatsVO,
  SensitiveWordVO,
} from '@/types/api'

/**
 * 敏感词管理接口（后端挂载于 /api/admin/sensitive；权限点 system.sensitive）。
 *
 * 注意：request baseURL 已是 `/api`，故路径写 `/admin/sensitive/...`。
 * 响应拦截器统一解包 {code,message,data}，返回值即 data 载荷。
 */

// ---------------- 词库 ----------------

export function listSensitiveWords(params: {
  keyword?: string
  level?: number
  enabled?: boolean
  category?: string
  page?: number
  size?: number
}) {
  return request.get<unknown, SensitiveWordPageVO>('/admin/sensitive/words', { params })
}

export function createSensitiveWord(data: SensitiveWordRequest) {
  return request.post<unknown, SensitiveWordVO>('/admin/sensitive/words', data)
}

export function updateSensitiveWord(id: number, data: SensitiveWordRequest) {
  return request.put<unknown, SensitiveWordVO>(`/admin/sensitive/words/${id}`, data)
}

export function deleteSensitiveWord(id: number) {
  return request.delete<unknown, void>(`/admin/sensitive/words/${id}`)
}

export function importSensitiveWords(data: SensitiveImportRequest) {
  return request.post<unknown, SensitiveImportResultVO>('/admin/sensitive/words/import', data)
}

/** 词库规模统计（概览，不返回词条内容）。 */
export function getSensitiveWordStats() {
  return request.get<unknown, SensitiveWordStatsVO>('/admin/sensitive/words/stats')
}

/**
 * 上传 CSV 导入词库（与「导出词库」同一格式：word,level,enabled,remark）。
 *
 * @param file CSV 文件
 * @param mode merge=合并（默认）/ replace=覆盖（先清空再导入）
 */
export function importSensitiveWordsFromFile(file: File, mode: 'merge' | 'replace') {
  const form = new FormData()
  form.append('file', file)
  form.append('mode', mode)
  return request.post<unknown, SensitiveImportResultVO>('/admin/sensitive/words/import-file', form, {
    // 不手动设置 Content-Type：交由浏览器为 FormData 自动附带 multipart boundary
    timeout: 60000,
  })
}

/** 导出当前词库（CSV）；返回 Blob，调用方自行触发下载。 */
export function exportSensitiveWords() {
  return request.get<unknown, Blob>('/admin/sensitive/words/export', { responseType: 'blob' })
}

/** 改动留档分页。 */
export function listSensitiveWordLogs(params: { action?: string; page?: number; size?: number }) {
  return request.get<unknown, SensitiveWordLogPageVO>('/admin/sensitive/word-logs', { params })
}

// ---------------- 命中日志 ----------------

export function listSensitiveHits(params: {
  userId?: number
  action?: string
  level?: number
  source?: string
  /** 命中词原文精确匹配（二期：规则页反查该词的全部命中记录，需后端新版支持） */
  word?: string
  page?: number
  size?: number
}) {
  return request.get<unknown, SensitiveHitPageVO>('/admin/sensitive/hits', { params })
}

// ---------------- 豁免词 ----------------

export function listAllowWords(params: { keyword?: string; page?: number; size?: number }) {
  return request.get<unknown, SensitiveAllowWordPageVO>('/admin/sensitive/allow-words', { params })
}

export function createAllowWord(data: { word: string; remark?: string }) {
  return request.post<unknown, SensitiveAllowWordVO>('/admin/sensitive/allow-words', data)
}

export function deleteAllowWord(id: number) {
  return request.delete<unknown, void>(`/admin/sensitive/allow-words/${id}`)
}

// ---------------- 统计 ----------------

export function getSensitiveStats(days = 7) {
  return request.get<unknown, SensitiveStatsVO>('/admin/sensitive/stats', { params: { days } })
}

// ---------------- 策略配置 ----------------

export function getSensitiveSettings() {
  return request.get<unknown, SensitiveSettingsVO>('/admin/sensitive/settings')
}

export function updateSensitiveSettings(data: Record<string, string>) {
  return request.put<unknown, SensitiveSettingsVO>('/admin/sensitive/settings', data)
}

// ---------------- 图片审核（OCR）配置 ----------------

/** 读取图片审核配置（apiKey 返回打码值）。 */
export function getOcrSettings() {
  return request.get<unknown, OcrSettingsVO>('/admin/sensitive/ocr/settings')
}

/** 保存图片审核配置（apiKey 留空或填打码值 = 不修改）。 */
export function updateOcrSettings(data: Record<string, string>) {
  return request.put<unknown, OcrSettingsVO>('/admin/sensitive/ocr/settings', data)
}

/** 测试图片审核连接（可传页面当前值覆盖；不传则用已保存配置）。 */
export function testOcrConnection(data?: Record<string, string>) {
  return request.post<unknown, OcrTestResultVO>('/admin/sensitive/ocr/test', data ?? {})
}

// ---------------- 限流联动（阶段142） ----------------

/** 读取限流配置。 */
export function getRateLimitSettings() {
  return request.get<unknown, RateLimitSettingsVO>('/admin/rate/settings')
}

/** 保存限流配置。 */
export function updateRateLimitSettings(data: Record<string, string>) {
  return request.put<unknown, RateLimitSettingsVO>('/admin/rate/settings', data)
}

/** 读取限流运行态统计。 */
export function getRateLimitStats() {
  return request.get<unknown, RateLimitStatsVO>('/admin/rate/stats')
}

/** 当前处于敏感词冷却的用户（uid → 剩余秒数）。 */
export function listSensitiveCooldown() {
  return request.get<unknown, Record<string, number>>('/admin/rate/sensitive')
}

/** 解除某用户的敏感词冷却。 */
export function clearSensitiveCooldown(uid: number) {
  return request.post<unknown, { userId: number; clearedSeconds: number; cleared: boolean }>(
    `/admin/rate/sensitive/${uid}/clear`,
  )
}

/** 清空全部敏感词冷却。 */
export function clearAllSensitiveCooldown() {
  return request.post<unknown, { clearedCount: number }>('/admin/rate/sensitive/clear-all')
}
