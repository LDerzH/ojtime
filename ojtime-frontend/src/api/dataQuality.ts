import request from './request'
import type { DataQualityOverview, DifficultyCountRow, RelevelCandidate } from '@/types/api'

/**
 * 数据健康看板接口（/api/admin/data-quality）。
 *
 * - 读需 permissions：`stats.view`（教师可看）。
 * - 写（批量重标）需 `problem.edit.any`（管理员）。
 */

/** 数据健康总览（含门禁） */
export function getDataQualityOverview() {
  return request.get<unknown, DataQualityOverview>('/admin/data-quality/overview')
}

/** 难度分布（1–10 + 未定级） */
export function getDifficultyDistribution() {
  return request.get<unknown, DifficultyCountRow[]>('/admin/data-quality/difficulty-distribution')
}

/** 待重标清单（onlyChanged=true 只返回建议值与当前值不同的题） */
export function getRelevelCandidates(onlyChanged = false) {
  return request.get<unknown, RelevelCandidate[]>('/admin/data-quality/relevel-candidates', {
    params: { onlyChanged },
  })
}

/** 批量重标难度（管理员），返回实际更新题数 */
export function relevelDifficulty(items: { problemId: number; difficulty: number }[]) {
  return request.post<unknown, number>('/admin/data-quality/relevel', { items })
}
