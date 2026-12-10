import request from './request'
import type { KnowledgeImpact, KnowledgePrerequisite, KnowledgeTagNode } from '@/types/api'

/**
 * 知识点树接口。
 *
 * - 只读树：`/api/knowledge-tree`（登录即可）与 `/api/admin/knowledge/tree`（教师可看）。
 * - 写：`/api/admin/knowledge/**`，需管理员权限点 `problem.tag.manage`。
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}。
 */

/** 知识点树（管理端，含关联在用题数） */
export function getKnowledgeTree(withCount = true) {
  return request.get<unknown, KnowledgeTagNode[]>('/admin/knowledge/tree', {
    params: { withCount },
  })
}

/** 知识点树（公开只读，登录即可） */
export function getPublicKnowledgeTree() {
  return request.get<unknown, KnowledgeTagNode[]>('/knowledge-tree')
}

/** 知识点迁移影响 / 覆盖率快照 */
export function getKnowledgeImpact() {
  return request.get<unknown, KnowledgeImpact>('/admin/knowledge/impact')
}

/** 全部前置关系 */
export function listPrerequisites() {
  return request.get<unknown, KnowledgePrerequisite[]>('/admin/knowledge/prerequisites')
}

/** 新建知识点节点 */
export interface KnowledgeTagUpsert {
  name: string
  code?: string | null
  color?: string | null
  parentId?: number | null
  sort?: number
}

/** 新建知识点节点 */
export function createKnowledgeTag(data: KnowledgeTagUpsert) {
  return request.post<unknown, KnowledgeTagNode>('/admin/knowledge', data)
}

/** 更新知识点节点 */
export function updateKnowledgeTag(id: number, data: KnowledgeTagUpsert) {
  return request.put<unknown, KnowledgeTagNode>(`/admin/knowledge/${id}`, data)
}

/** 删除知识点节点（软删） */
export function deleteKnowledgeTag(id: number) {
  return request.delete<unknown, null>(`/admin/knowledge/${id}`)
}

/** 新增前置关系 */
export function addPrerequisite(tagId: number, prerequisiteTagId: number) {
  return request.post<unknown, null>('/admin/knowledge/prerequisites', {
    tagId,
    prerequisiteTagId,
  })
}

/** 删除前置关系 */
export function removePrerequisite(tagId: number, prerequisiteTagId: number) {
  return request.delete<unknown, null>('/admin/knowledge/prerequisites', {
    params: { tagId, prerequisiteTagId },
  })
}
