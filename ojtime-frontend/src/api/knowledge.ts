import request from './request'
import type { KnowledgeImpact, KnowledgeTagNode } from '@/types/api'

/** 知识点树（管理端，含关联在用题数） */
export function getKnowledgeTree(withCount = true) {
  return request.get<unknown, KnowledgeTagNode[]>('/admin/knowledge/tree', {
    params: { withCount },
  })
}

/** 知识点迁移影响 / 覆盖率快照 */
export function getKnowledgeImpact() {
  return request.get<unknown, KnowledgeImpact>('/admin/knowledge/impact')
}
