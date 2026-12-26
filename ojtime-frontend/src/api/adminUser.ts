import request from './request'
import type {
  AdminUserCreateRequest,
  AdminUserDetailVO,
  AdminUserPageVO,
  AdminUserUpdateRequest,
  AdminUserVO,
  BatchGradeRequest,
  BatchGradeResultVO,
  BatchRolesRequest,
  BatchRolesResultVO,
  RenameUsernameRequest,
  ResetPasswordRequest,
  UserImportPreviewVO,
  UserImportResultVO,
  UserImportRowVO,
} from '@/types/api'

/**
 * 学生名册接口（/api/admin/users）。
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}。
 * 全部接口需管理员权限点 user.manage（教师/学生调用返回 403）。
 */

/** 名册列表查询参数 */
export interface AdminUserListParams {
  page?: number
  size?: number
  /** 关键词：匹配用户名或实名 */
  keyword?: string
  /** 年级筛选（阶段97）：年级字典 id，推荐 */
  gradeId?: number
  /** @deprecated 旧年级名文本（阶段97 起后端降级为兜底；users.grade 已停用全空） */
  grade?: string
  /** 班级 id 筛选 */
  clazzId?: number
  /** 角色筛选：真实角色 id（阶段39；值来自 GET /api/admin/roles） */
  roleId?: number
  /** @deprecated 旧档位语义（student|teacher|admin）；UI 已改用 roleId，仅保留兼容 */
  role?: string
  /** 只看未实名 */
  unverified?: boolean
  /** 多校区 R7：校区筛选（校区级管理员恒看本校区，校级 user.view.school 可任选） */
  campusId?: number
}

/** 分页查询学生名册 */
export function listUsers(params: AdminUserListParams = {}) {
  return request.get<unknown, AdminUserPageVO>('/admin/users', { params })
}

/** 用户完整详情（点用户名弹窗） */
export function getUserDetail(id: number) {
  return request.get<unknown, AdminUserDetailVO>(`/admin/users/${id}/detail`)
}

/**
 * 年级取值列表（阶段97：后端改为返回年级字典启用项名称）。
 * 供「批量设年级」弹窗选项使用（原为 users.grade 文本去重，该列已空）。
 */
export function getGrades() {
  return request.get<unknown, string[]>('/admin/users/grades')
}

/**
 * 管理员单个添加用户（阶段38）：字段规则与注册一致。
 *
 * 权限点 user.manage；用户名/邮箱冲突 → 400。密码留空则用默认密码 123456。
 */
export function createUser(data: AdminUserCreateRequest) {
  return request.post<unknown, AdminUserVO>('/admin/users', data)
}

/** 修改用户 实名 / 年级 / 状态 */
export function updateUser(id: number, data: AdminUserUpdateRequest) {
  return request.put<unknown, AdminUserVO>(`/admin/users/${id}`, data)
}

/**
 * 管理员修改指定用户的用户名（权限点 user.manage，145）。
 *
 * 管理员特权：不扣费、不消耗免费机会、不受 7 天冷却限制；仍做格式 / 禁用名 / 唯一性校验。
 * 返回更新后的 AdminUserVO（供名册就地刷新）。
 */
export function renameUser(id: number, data: RenameUsernameRequest) {
  return request.put<unknown, AdminUserVO>(`/admin/users/${id}/rename`, data)
}

/** 批量设置年级（逐人结果，幂等） */
export function batchGradeUsernames(data: BatchGradeRequest) {
  return request.post<unknown, BatchGradeResultVO>('/admin/users/batch-grade', data)
}

/**
 * 批量设置用户角色（阶段42）：mode=append 追加 / replace 覆盖。
 *
 * 权限点 user.manage；站点所有者（LDerzH / admin）会被后端跳过（结果 skipped）。
 */
export function batchSetUserRoles(data: BatchRolesRequest) {
  return request.put<unknown, BatchRolesResultVO>('/admin/users/batch-roles', data)
}

/**
 * 重置指定用户密码（权限点 user.manage，管理员专属）。
 *
 * 站点所有者（is_owner=true，如 LDerzH / admin）不可被重置，后端返回 400。
 */
export function resetUserPassword(id: number, data: ResetPasswordRequest) {
  return request.put<unknown, void>(`/admin/users/${id}/password`, data)
}

// ---------------------------------------------------------------------------
// 批量导入（阶段37）
// ---------------------------------------------------------------------------

/** 下载 CSV 模板（返回 Blob，调用方负责触发下载） */
export function downloadUserImportTemplate() {
  return request.get<unknown, Blob>('/admin/users/import/template', { responseType: 'blob' })
}

/** 预览：上传 CSV 文件（不写库） */
export function previewUserImportByFile(file: File) {
  const form = new FormData()
  form.append('file', file)
  return request.post<unknown, UserImportPreviewVO>('/admin/users/import/preview', form)
}

/** 预览：粘贴 CSV 文本（不写库） */
export function previewUserImportByText(csv: string) {
  return request.post<unknown, UserImportPreviewVO>('/admin/users/import/preview', { csv })
}

/** 确认导入：回传预览通过的行（后端以当前库状态重新校验） */
export function importUsers(rows: UserImportRowVO[]) {
  return request.post<unknown, UserImportResultVO>('/admin/users/import', { rows })
}
