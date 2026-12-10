import request from './request'
import type {
  TrainingCreateRequest,
  TrainingDetailVO,
  TrainingPageVO,
  TrainingUpdateRequest,
} from '@/types/api'

/**
 * 题单模块接口（/api/training，注意后端路径为单数 training）。
 */

/** 题单列表查询参数 */
export interface TrainingListParams {
  page?: number
  size?: number
  keyword?: string
}

/** 分页查询我可见的题单列表 */
export function listTraining(params: TrainingListParams = {}) {
  return request.get<unknown, TrainingPageVO>('/training', { params })
}

/** 查询题单详情（含有序题目列表 + 完成情况） */
export function getTraining(id: number) {
  return request.get<unknown, TrainingDetailVO>(`/training/${id}`)
}

/** 创建题单（教师/管理员） */
export function createTraining(data: TrainingCreateRequest) {
  return request.post<unknown, TrainingDetailVO>('/training', data)
}

/** 更新题单（教师仅自己的题单，管理员任意） */
export function updateTraining(id: number, data: TrainingUpdateRequest) {
  return request.put<unknown, TrainingDetailVO>(`/training/${id}`, data)
}

/** 软删除题单 */
export function deleteTraining(id: number) {
  return request.delete<unknown, null>(`/training/${id}`)
}
