import request from './request'
import type { ObjectiveAnswers } from '@/utils/objective'

/**
 * 客观题作答草稿接口（/api/objective-drafts，阶段67）—— 跨设备同步。
 *
 * - 进入题目页优先读服务端草稿，localStorage 仅作离线兜底
 * - 作答变化节流保存到服务端
 * - 提交成功后清除草稿
 *
 * 说明：request 响应拦截器已统一解包 {code,message,data}。
 */

/** 服务端草稿视图 */
export interface ObjectiveDraftVO {
  /** 题号 → 答案（string 或 string[]） */
  answers: ObjectiveAnswers
  /** 最近保存时间（ISO 字符串）；无草稿为 null */
  updatedAt: string | null
}

/** 读取本人某题草稿 */
export function getObjectiveDraft(problemId: number) {
  return request.get<unknown, ObjectiveDraftVO>(`/objective-drafts/${problemId}`)
}

/** 保存本人某题草稿（answers 为空对象表示清空） */
export function saveObjectiveDraft(problemId: number, answers: ObjectiveAnswers) {
  return request.put<unknown, ObjectiveDraftVO>(`/objective-drafts/${problemId}`, { answers })
}

/** 清除本人某题草稿（提交成功 / 重置作答后调用） */
export function clearObjectiveDraft(problemId: number) {
  return request.delete<unknown, void>(`/objective-drafts/${problemId}`)
}
