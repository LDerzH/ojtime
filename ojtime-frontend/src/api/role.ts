import request from './request'

export function listRoleUsers(id: number, page: number) {
  return request.get<unknown, { id: number; username: string }[]>(`/admin/roles/${id}/users`, { params: { page } })
}
import type {
  PermGroup,
  RoleUpsertRequest,
  RoleVO,
  UserRolesVO,
} from '@/types/api'

/**
 * 角色管理接口（/api/admin/roles、/api/admin/permissions，需 role.manage）。
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}。
 */

/** 角色列表（含权限点数 / 绑定用户数 / 内置标记） */
export function listRoles() {
  return request.get<unknown, RoleVO[]>('/admin/roles')
}

/** 新建角色 */
export function createRole(data: RoleUpsertRequest) {
  return request.post<unknown, RoleVO>('/admin/roles', data)
}

/** 编辑角色（阶段34：内置角色同样可自由编辑） */
export function updateRole(id: number, data: RoleUpsertRequest) {
  return request.put<unknown, RoleVO>(`/admin/roles/${id}`, data)
}

/** 删除角色（阶段34：内置角色同样可删除；返回受影响用户数） */
export function deleteRole(id: number) {
  return request.delete<unknown, number>(`/admin/roles/${id}`)
}

/** 全部权限点（分组 + 中文名），供勾选渲染 */
export function listPermissions() {
  return request.get<unknown, PermGroup[]>('/admin/permissions')
}

/** 某用户的角色 */
export function getUserRoles(userId: number) {
  return request.get<unknown, UserRolesVO>(`/admin/users/${userId}/roles`)
}

/** 全量设置某用户的角色 */
export function setUserRoles(userId: number, roleIds: number[]) {
  return request.put<unknown, UserRolesVO>(`/admin/users/${userId}/roles`, { roleIds })
}
