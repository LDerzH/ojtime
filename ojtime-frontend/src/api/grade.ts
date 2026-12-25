import request from './request'
import type { ClazzBriefVO, GradeUpsertRequest, GradeVO } from '@/types/api'

/**
 * 年级字典接口（阶段49）。
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}。
 */

/** 启用中的年级（下拉用；任意登录用户可读；实名门禁白名单内） */
export function listEnabledGrades(campusId?: number) {
  return request.get<unknown, GradeVO[]>('/grades', {
    params: campusId != null ? { campusId } : undefined,
  })
}

/** 某年级下的教学班简要列表（实名表单「选班级」用；任意登录用户可读，实名门禁白名单内） */
export function listClassesByGrade(gradeId: number) {
  return request.get<unknown, ClazzBriefVO[]>(`/grades/${gradeId}/classes`)
}

/** 全部年级（管理页；需 grade.manage 或 system.setting；不传 campusId = 按本人校区） */
export function listAllGrades(campusId?: number) {
  return request.get<unknown, GradeVO[]>('/admin/grades', {
    params: campusId != null ? { campusId } : undefined,
  })
}

/** 新建年级（需 grade.manage） */
export function createGrade(data: GradeUpsertRequest) {
  return request.post<unknown, GradeVO>('/admin/grades', data)
}

/** 编辑年级（需 grade.manage） */
export function updateGrade(id: number, data: GradeUpsertRequest) {
  return request.put<unknown, GradeVO>(`/admin/grades/${id}`, data)
}

/** 删除年级（需 grade.manage；被引用时后端拒绝） */
export function deleteGrade(id: number) {
  return request.delete<unknown, null>(`/admin/grades/${id}`)
}
