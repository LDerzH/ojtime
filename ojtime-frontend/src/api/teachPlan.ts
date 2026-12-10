import request from './request'
import type {
  ClazzPlanComparisonVO,
  ClazzTeachPlanProgressVO,
  ClazzTeachPlanVO,
  StageAdvanceRequest,
  StageAdvanceResultVO,
  TeachPlanImportResultVO,
  TeachPlanStageItemDTO,
  TeachPlanVO,
} from '@/types/api'

/**
 * 教学计划接口（155 Slice1）：/api/teach-plans 与 /api/clazz/{id}/teach-plan。
 *
 * request 响应拦截器已统一解包 {code,message,data}，返回值即 data 载荷。
 */

export interface TeachPlanUpsertBody {
  title?: string
  gradeId?: number | null
  term?: string | null
  description?: string | null
  scope?: 'site' | 'teacher'
}

/** 列表（站点共享 + 我创建的）。 */
export function listTeachPlans() {
  return request.get<unknown, TeachPlanVO[]>('/teach-plans')
}

/** 新建。 */
export function createTeachPlan(data: TeachPlanUpsertBody) {
  return request.post<unknown, TeachPlanVO>('/teach-plans', data)
}

/** 详情（含全部阶段）。 */
export function getTeachPlan(id: number) {
  return request.get<unknown, TeachPlanVO>(`/teach-plans/${id}`)
}

/** 编辑标题/年级/学期/说明/范围。 */
export function updateTeachPlan(id: number, data: TeachPlanUpsertBody) {
  return request.put<unknown, TeachPlanVO>(`/teach-plans/${id}`, data)
}

/** 软删。 */
export function deleteTeachPlan(id: number) {
  return request.delete<unknown, null>(`/teach-plans/${id}`)
}

/** 整体保存阶段列表（新增/改/删/排序）。 */
export function saveTeachPlanStages(id: number, stages: TeachPlanStageItemDTO[]) {
  return request.put<unknown, TeachPlanVO>(`/teach-plans/${id}/stages`, { stages })
}

export interface TeachPlanImportOptions {
  dryRun: boolean
  title?: string
  planId?: number | null
  gradeId?: number | null
  term?: string | null
}

/** 导入（xlsx / csv）。dryRun=true 时仅预览不落库。 */
export function importTeachPlan(file: File, opts: TeachPlanImportOptions) {
  const fd = new FormData()
  fd.append('file', file)
  fd.append('dryRun', String(opts.dryRun))
  if (opts.title) fd.append('title', opts.title)
  if (opts.planId != null) fd.append('planId', String(opts.planId))
  if (opts.gradeId != null) fd.append('gradeId', String(opts.gradeId))
  if (opts.term) fd.append('term', opts.term)
  // 不手动设置 Content-Type：交由浏览器带 boundary
  return request.post<unknown, TeachPlanImportResultVO>('/teach-plans/import', fd)
}

/** 下载导入模板（xlsx）。 */
export function downloadTeachPlanTemplate() {
  return request.get<unknown, Blob>('/teach-plans/import/template', { responseType: 'blob' })
}

// ---------------------------------------------------------------------------
// 复制 / 导出 / 多班对比（157 Slice3）
// ---------------------------------------------------------------------------

/** 复制一份新计划（含全部阶段）。 */
export function copyTeachPlan(
  id: number,
  data: { title?: string; term?: string | null; gradeId?: number | null; scope?: 'site' | 'teacher' } = {},
) {
  return request.post<unknown, TeachPlanVO>(`/teach-plans/${id}/copy`, data)
}

/** 导出为 xlsx（与导入模板同结构）。 */
export function exportTeachPlan(id: number) {
  return request.get<unknown, Blob>(`/teach-plans/${id}/export`, { responseType: 'blob' })
}

/** 多班对比（同一教学计划被多个班级挂载时横向对比）。 */
export function getTeachPlanComparison(id: number) {
  return request.get<unknown, ClazzPlanComparisonVO>(`/teach-plans/${id}/clazz-comparison`)
}

// ---------------------------------------------------------------------------
// 班级挂载
// ---------------------------------------------------------------------------

/** 该班当前挂的计划 + 当前阶段 + 各阶段状态。 */
export function getClazzTeachPlan(clazzId: number) {
  return request.get<unknown, ClazzTeachPlanVO>(`/clazz/${clazzId}/teach-plan`)
}

/** 挂载/切换教学计划。 */
export function bindClazzTeachPlan(clazzId: number, teachPlanId: number) {
  return request.put<unknown, ClazzTeachPlanVO>(`/clazz/${clazzId}/teach-plan`, { teachPlanId })
}

/** 解绑。 */
export function unbindClazzTeachPlan(clazzId: number) {
  return request.delete<unknown, null>(`/clazz/${clazzId}/teach-plan`)
}

// ---------------------------------------------------------------------------
// 阶段推进（156 Slice2）
// ---------------------------------------------------------------------------

/** 阶段进度总览：逐阶段状态 + 达标判定（汇总 + 逐学生）。 */
export function getClazzTeachPlanProgress(clazzId: number) {
  return request.get<unknown, ClazzTeachPlanProgressVO>(`/clazz/${clazzId}/teach-plan/progress`)
}

/** 老师确认推进到下一阶段（body 可带 {generateNext:true} 直接生成下一阶段训练）。 */
export function advanceClazzStage(clazzId: number, seq: number, body: StageAdvanceRequest = {}) {
  return request.post<unknown, StageAdvanceResultVO>(
    `/clazz/${clazzId}/teach-plan/stages/${seq}/advance`,
    body,
  )
}

/** 生成下一阶段训练（生成第 seq+1 阶段；seq=0 → 第 1 阶段）。 */
export function generateNextStage(clazzId: number, seq: number, body: StageAdvanceRequest = {}) {
  return request.post<unknown, StageAdvanceResultVO>(
    `/clazz/${clazzId}/teach-plan/stages/${seq}/generate-next`,
    body,
  )
}
