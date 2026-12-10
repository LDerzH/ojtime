import request from './request'
import type { MonitorSnapshotVO, MonitorOnlineUserVO } from '@/types/api'

/**
 * 运行监控接口（阶段100，后端挂载于 /api/admin/monitor）。
 *
 * 只读接口，需 `system.monitor`。响应拦截器已统一解包 {code,message,data}。
 */

/** 运行快照（GET /admin/monitor/snapshot）：JVM / CPU / 内存 / 磁盘 / 连接池 / 在线。 */
export function getMonitorSnapshot() {
  return request.get<unknown, MonitorSnapshotVO>('/admin/monitor/snapshot')
}

/** 在线用户名单（GET /admin/monitor/online-users）：最近活跃，按时间降序。 */
export function getMonitorOnlineUsers() {
  return request.get<unknown, MonitorOnlineUserVO[]>('/admin/monitor/online-users')
}
