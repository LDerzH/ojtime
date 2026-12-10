import request from './request'

/**
 * 邮件管理接口（POST /api/admin/mail/test）。
 *
 * 注意：request 的响应拦截器已统一解包 {code,message,data}。
 */

/** 测试邮件返回体 */
export interface MailTestResult {
  ok: boolean
  message: string
}

/**
 * 发送测试邮件（仅管理员）。
 *
 * 成功返回 { ok:true, message }；
 * 失败（未配置 / SMTP 报错）后端返回 400，拦截器统一弹错，调用方只需处理成功分支。
 */
export function sendTestMail(to: string) {
  return request.post<unknown, MailTestResult>('/admin/mail/test', { to })
}
