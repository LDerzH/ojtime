import request from './request'
import type { CampusUpsertRequest, CampusVO } from '@/types/api'

/**
 * 校区接口（多校区改造 P1）。
 *
 * request 响应拦截器已统一解包 {code,message,data}。
 */

/** 启用中的校区（下拉用；任意登录用户可读） */
export function listEnabledCampuses() {
  return request.get<unknown, CampusVO[]>('/campuses')
}

/** 全部校区（管理页；需 campus.manage） */
export function listAllCampuses() {
  return request.get<unknown, CampusVO[]>('/admin/campuses')
}

/** 新建校区（需 campus.manage） */
export function createCampus(data: CampusUpsertRequest) {
  return request.post<unknown, CampusVO>('/admin/campuses', data)
}

/** 编辑校区（需 campus.manage） */
export function updateCampus(id: number, data: CampusUpsertRequest) {
  return request.put<unknown, CampusVO>(`/admin/campuses/${id}`, data)
}

/** 删除校区（需 campus.manage；下挂年级/班级/用户时后端拒绝，可改「停用」） */
export function deleteCampus(id: number) {
  return request.delete<unknown, null>(`/admin/campuses/${id}`)
}
