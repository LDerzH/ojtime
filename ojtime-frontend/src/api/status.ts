import request from './request'
import type { SiteStatusVO } from '@/types/api'

/**
 * 站点实时状态接口（/api/status）。
 */

/** 拉取一次状态快照（公开只读） */
export function getStatus() {
  return request.get<unknown, SiteStatusVO>('/status')
}
