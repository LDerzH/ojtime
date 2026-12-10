import request from './request'
import type {
  StatsOverviewRow,
  StatsStudentDetail,
  StatsTrainingMatrix,
} from '@/types/api'

/**
 * 进度看板接口（/api/stats）。
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}。
 * 全部接口需登录 + 权限点 stats.view（学生 403）。
 */

/** 班级学生进度概览 */
export function getClazzOverview(clazzId: number) {
  return request.get<unknown, StatsOverviewRow[]>(`/stats/clazz/${clazzId}/overview`)
}

/** 题单完成矩阵（班级 × 题单） */
export function getTrainingMatrix(clazzId: number, trainingId: number) {
  return request.get<unknown, StatsTrainingMatrix>(
    `/stats/clazz/${clazzId}/training/${trainingId}`,
  )
}

/** 单个学生详情（近期提交 / 已 AC / 卡点） */
export function getStudentStats(userId: number) {
  return request.get<unknown, StatsStudentDetail>(`/stats/student/${userId}`)
}
