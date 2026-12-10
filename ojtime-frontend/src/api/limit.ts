import request from './request'

/**
 * 内容字数限制接口（阶段143）。
 *
 * - 公开（需登录）：GET /api/limits —— 各场景上限，供表单做 maxlength / 计数器
 * - 管理端：GET/PUT /api/admin/limit/settings
 *
 * request 拦截器已统一解包 {code,message,data}，故返回类型即 data 载荷（key -> 值 的字符串 map）。
 */
export type LimitMap = Record<string, string>

/** 登录用户读取当前生效上限（含默认值兜底） */
export function getLimits() {
  return request.get<unknown, LimitMap>('/limits')
}

/** 管理员读取字数限制配置 */
export function adminGetLimits() {
  return request.get<unknown, LimitMap>('/admin/limit/settings')
}

/** 管理员批量写入 {key: value}，返回写入后的全部配置 */
export function adminUpdateLimits(data: Record<string, string>) {
  return request.put<unknown, LimitMap>('/admin/limit/settings', data)
}
