import request from './request'
import type {
  ClazzCreateRequest,
  ClazzDetailVO,
  ClazzPageVO,
  ClazzUpdateRequest,
} from '@/types/api'

/**
 * 班级模块接口（/api/clazz）。
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}。
 */

/** 班级列表查询参数 */
export interface ClazzListParams {
  page?: number
  size?: number
  keyword?: string
  /** 校区筛选（多校区改造 R5b） */
  campusId?: number
}

/** 分页查询我的班级（管理员看全部；教师看自己创建 + 加入的；学生看加入的） */
export function listClazz(params: ClazzListParams = {}) {
  return request.get<unknown, ClazzPageVO>('/clazz', { params })
}

/** 查询班级详情（含成员列表） */
export function getClazz(id: number) {
  return request.get<unknown, ClazzDetailVO>(`/clazz/${id}`)
}

/** 创建班级（教师/管理员） */
export function createClazz(data: ClazzCreateRequest) {
  return request.post<unknown, ClazzDetailVO>('/clazz', data)
}

/** 更新班级（教师仅自己的班，管理员任意） */
export function updateClazz(id: number, data: ClazzUpdateRequest) {
  return request.put<unknown, ClazzDetailVO>(`/clazz/${id}`, data)
}

/** 软删除班级 */
export function deleteClazz(id: number) {
  return request.delete<unknown, null>(`/clazz/${id}`)
}

/** 批量添加班级成员（教师/管理员；学生受「唯一班」限制） */
export function addClazzMembers(id: number, userIds: number[]) {
  return request.post<unknown, ClazzDetailVO>(`/clazz/${id}/members`, { userIds })
}

/** 把教师/管理员身份的用户绑进班级（阶段68；目标须持 identity.teacher/admin） */
export function addClazzTeachers(id: number, userIds: number[]) {
  return request.post<unknown, ClazzDetailVO>(`/clazz/${id}/teachers`, { userIds })
}

interface ClassFeatureSettings {
  features: Record<string, boolean>
  aiTeacherId: number | null
}

export function getClazzFeatureSettings(id: number) {
  return request.get<unknown, ClassFeatureSettings>(`/clazz/${id}/feature-settings`)
}

export function updateClazzFeatureSettings(id: number, settings: ClassFeatureSettings) {
  return request.put<unknown, ClassFeatureSettings>(`/clazz/${id}/feature-settings`, settings)
}

/** 移除班级成员（教师/管理员） */
export function updateClazzMemberCultureClass(clazzId: number, userId: number, cultureClass: string) {
  return request.put<unknown, { cultureClass: string | null }>(
    `/clazz/${clazzId}/members/${userId}/culture-class`,
    { cultureClass },
  )
}

export function batchUpdateClazzMemberCultureClasses(
  clazzId: number,
  items: Array<{ key?: string; userId?: number; cultureClass: string }>,
) {
  return request.put<unknown, { updated: number; skipped: string[] }>(
    `/clazz/${clazzId}/members/culture-classes`,
    { items },
  )
}

export function removeClazzMember(id: number, userId: number) {
  return request.delete<unknown, null>(`/clazz/${id}/members/${userId}`)
}

export interface ClazzGroups {
  groups: { id: number; name: string }[]
  memberships: { userId: number; groupId: number; leader: boolean }[]
}

export interface LedClazzGroup {
  clazzId: number
  clazzName: string
  id: number
  name: string
  students: { userId: number; username: string; realname?: string | null; inGroup: boolean; leader: boolean }[]
}

export function getClazzGroups(clazzId: number) {
  return request.get<unknown, ClazzGroups>(`/clazz/${clazzId}/groups`)
}

export function saveClazzGroup(clazzId: number, name: string, groupId?: number) {
  const url = `/clazz/${clazzId}/groups`
  return groupId == null
    ? request.post<unknown, ClazzGroups>(url, { name })
    : request.put<unknown, ClazzGroups>(`${url}/${groupId}`, { name })
}

export function deleteClazzGroup(clazzId: number, groupId: number) {
  return request.delete<unknown, ClazzGroups>(`/clazz/${clazzId}/groups/${groupId}`)
}

export function assignClazzGroup(clazzId: number, groupId: number | null, userIds: number[]) {
  return request.put<unknown, ClazzGroups>(`/clazz/${clazzId}/groups/members`, { groupId, userIds })
}

export function setClazzGroupLeader(clazzId: number, groupId: number, userId: number | null) {
  return request.put<unknown, ClazzGroups>(`/clazz/${clazzId}/groups/${groupId}/leader`, { userId })
}

export function getMyLeaderStatus() {
  return request.get<unknown, boolean>('/clazz/my-led-group-status')
}

export function getMyLedClazzGroups() {
  return request.get<unknown, LedClazzGroup[]>('/clazz/my-led-groups')
}

export function updateLedClazzGroupMember(group: LedClazzGroup, userId: number, add: boolean) {
  return request.put<unknown, LedClazzGroup>(
    `/clazz/${group.clazzId}/groups/${group.id}/led-members/${userId}`, { add },
  )
}
