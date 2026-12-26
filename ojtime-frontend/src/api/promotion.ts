import request from './request'
import type { PromotionPlanVO } from '@/types/api'

/**
 * 学年末「新的学年」升年级接口（阶段99）。仅管理员（identity.admin）可调用。
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}。
 */

/** 预览升年级计划（只读；仅管理员） */
export function getGradePromotionPreview(campusId: number) {
  return request.get<unknown, PromotionPlanVO>('/admin/grade-promotion/preview', { params: { campusId } })
}

/** 执行升年级（单事务；仅管理员；存在阻断项时后端 400） */
export function applyGradePromotion(campusId: number) {
  return request.post<unknown, PromotionPlanVO>('/admin/grade-promotion/apply', undefined, { params: { campusId } })
}
