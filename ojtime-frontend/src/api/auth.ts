import request from './request'
import type {
  ChangePasswordRequest,
  EmailChangeRequest,
  EmailChangeResult,
  LoginRequest,
  LoginResponse,
  RecordsPublicUpdateRequest,
  RegisterRequest,
  RenameUsernameRequest,
  ShowInRankingUpdateRequest,
  SignatureUpdateRequest,
  UserInfo,
} from '@/types/api'

/**
 * 认证模块接口（POST/GET /api/auth/**）。
 *
 * 注意：request 的响应拦截器已统一解包 {code,message,data}，
 * 因此这里的返回值类型即 data 载荷本身。
 */

/** 登录：成功返回 { accessToken, id, username, permission } */
export function login(data: LoginRequest) {
  return request.post<unknown, LoginResponse>('/auth/login', data)
}

/** 站长代登：无需目标密码，直接以目标用户身份登录（仅站点所有者）。 */
export function impersonate(userId: number) {
  return request.post<unknown, LoginResponse>('/auth/impersonate', { userId })
}

/** 注册：成功返回用户信息（不自动登录） */
export function register(data: RegisterRequest) {
  return request.post<unknown, UserInfo>('/auth/register', data)
}

/** 获取当前登录用户信息（需登录态） */
export function me() {
  return request.get<unknown, UserInfo>('/auth/me')
}

/**
 * 自助修改密码（需登录态）。
 *
 * 原密码错误 / 新密码不合规时后端返回 400（响应拦截器统一弹错），
 * 因此调用方只需处理成功分支。
 */
export function changePassword(data: ChangePasswordRequest) {
  return request.post<unknown, void>('/auth/change-password', data)
}

/**
 * 自助修改用户名（需登录态，145）。
 *
 * 格式 / 禁用名 / 唯一性 / 7 天冷却 / 哇点不足 时后端返回 400（响应拦截器统一弹错），
 * 调用方只需处理成功分支。成功返回更新后的用户信息（含新 username / 余额 / 下次可改名时间）。
 */
export function renameUsername(data: RenameUsernameRequest) {
  return request.post<unknown, UserInfo>('/auth/rename', data)
}

/** 忘记密码返回体 */
export interface ForgotPasswordResult {
  ok: boolean
  message: string
}

/**
 * 申请重置密码（公开）：入参 { email }。
 *
 * 后端为防枚举，无论邮箱是否注册都返回同样的成功文案；
 * 未配置邮件服务 → 400；同邮箱 60 秒内重复请求 → 429。
 */
export function forgotPassword(email: string) {
  return request.post<unknown, ForgotPasswordResult>('/auth/forgot-password', { email })
}

/**
 * 用邮件里的 token 重置密码（公开）：入参 { token, newPassword }。
 *
 * token 无效/过期/已用 或 新密码不合规 → 400（拦截器统一弹错）。
 */
export function resetPassword(token: string, newPassword: string) {
  return request.post<unknown, void>('/auth/reset-password', { token, newPassword })
}

/** 校验重置 token 是否可用（公开），供重置页判断显示表单还是「链接失效」。 */
export function verifyResetToken(token: string) {
  return request.get<unknown, { valid: boolean; message: string }>(
    '/auth/reset-password/verify',
    { params: { token } },
  )
}

/**
 * 修改个性签名（需登录，151 · PUT /api/auth/signature）。
 *
 * 入参 {@code {signature}}，≤140 字，空串 = 清空。超长 → 400。
 * 成功返回更新后的用户信息（含新签名）。
 */
export function updateSignature(data: SignatureUpdateRequest) {
  return request.put<unknown, UserInfo>('/auth/signature', data)
}

export function updateSchool(school: string) {
  return request.put<unknown, UserInfo>('/auth/school', { school })
}

export function updateCultureClass(cultureClass: string) {
  return request.put<unknown, UserInfo>('/auth/culture-class', { cultureClass })
}

/**
 * 修改「提交记录公开」开关（需登录，172 · PUT /api/auth/records-public）。
 *
 * 入参 {@code {recordsPublic}}：true=任何登录用户可查看你的全部提交记录（默认），
 * false=仅你本人+教师/管理员可见。成功返回更新后的用户信息（含新开关值）。
 */
export function updateRecordsPublic(data: RecordsPublicUpdateRequest) {
  return request.put<unknown, UserInfo>('/auth/records-public', data)
}

/**
 * 修改「排行榜显示我」开关（需登录，阶段206 · PUT /api/auth/show-in-ranking）。
 *
 * 仅教师/管理员（持身份权限点）可设置；学生调用返回 403。
 * 入参 {@code {showInRanking}}：true=在排行榜中显示我，false=不显示（默认）。
 * 成功返回更新后的用户信息（含新开关值）。
 */
export function updateShowInRanking(data: ShowInRankingUpdateRequest) {
  return request.put<unknown, UserInfo>('/auth/show-in-ranking', data)
}

/**
 * 申请换绑邮箱（需登录，151 · POST /api/auth/email/change-request）。
 *
 * 入参 {@code {newEmail, password}}。密码错误 / 格式错 / 与当前相同 / 已被占用 /
 * 邮件服务未配置 → 400（拦截器统一弹错）。成功返回 {ok,message}。
 */
export function changeEmailRequest(data: EmailChangeRequest) {
  return request.post<unknown, EmailChangeResult>('/auth/email/change-request', data)
}

/**
 * 校验并完成邮箱换绑（公开，151 · GET /api/auth/email/change-verify?token=xxx）。
 *
 * 用户可能未登录/换设备点邮件链接，故无需登录态。
 * token 无效 / 已使用 / 已过期 / 新邮箱已被占用 → 400（拦截器弹错）。
 */
export function verifyEmailChange(token: string) {
  return request.get<unknown, EmailChangeResult>('/auth/email/change-verify', {
    params: { token },
  })
}
