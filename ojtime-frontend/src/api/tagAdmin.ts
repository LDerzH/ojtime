import request from './request'

/**
 * 标签库「管理」接口（后台页 /admin/tags）。
 *
 * 读写分层：读 `problem.tag`（教师起）；写 `problem.tag.manage`（管理员）。
 * 规则：同维度 name 唯一；别名全局唯一且不与任何 name 重复；题目只挂叶子；
 * 删除仅限「叶子 + 无引用」。
 */

/** 标签库维度 */
export type TagDimension = 'knowledge' | 'source' | 'type' | 'year'

/** 标签库管理节点（树/扁平通用） */
export interface AdminTagNode {
  id: number
  name: string
  dimension: TagDimension
  parentId: number | null
  level: number | null
  isLeaf: boolean
  sortOrder: number
  path: string | null
  problemCount: number
  aliases: string[]
  children: AdminTagNode[]
}

/** 搜索命中行 */
export interface AdminTagHit {
  id: number
  name: string
  dimension: TagDimension
  isLeaf: boolean
  path: string | null
  matchedOn: 'name' | 'alias'
  matchedText: string
}

/** 挂在标签下的题目行 */
export interface TaggedProblem {
  id: number
  pid: string
  title: string
  difficulty: number | null
  deleted: boolean
}

/** 新增/编辑标签请求 */
export interface TagUpsertPayload {
  name?: string
  dimension?: string
  parentId?: number | null
  sortOrder?: number | null
  level?: number | null
  aliases?: string[]
}

/** 导入结果 */
export interface TagImportResult {
  ok: boolean
  total: number
  aliasTotal: number
  inserted: number
  updated: number
  errors: string[]
}

/** 标签列表 / 树 */
export function listTags(params: {
  dimension?: string
  parentId?: number | null
  keyword?: string
  tree?: boolean
}) {
  return request.get<unknown, AdminTagNode[]>('/admin/tags', { params })
}

/** 按规范名 / 别名搜索 */
export function searchTags(q: string) {
  return request.get<unknown, AdminTagHit[]>('/admin/tags/search', { params: { q } })
}

/** 新建标签 */
export function createTag(payload: TagUpsertPayload) {
  return request.post<unknown, AdminTagNode>('/admin/tags', payload)
}

/** 编辑标签 */
export function updateTag(id: number, payload: TagUpsertPayload) {
  return request.put<unknown, AdminTagNode>(`/admin/tags/${id}`, payload)
}

/** 删除标签 */
export function deleteTag(id: number) {
  return request.delete<unknown, void>(`/admin/tags/${id}`)
}

/** 新增别名 */
export function addTagAlias(id: number, alias: string) {
  return request.post<unknown, AdminTagNode>(`/admin/tags/${id}/aliases`, { alias })
}

/** 删除别名 */
export function removeTagAlias(id: number, alias: string) {
  return request.delete<unknown, number>(`/admin/tags/${id}/aliases/${encodeURIComponent(alias)}`)
}

/** 该标签下挂的题目 */
export function listTagProblems(id: number, includeDeleted = false) {
  return request.get<unknown, TaggedProblem[]>(`/admin/tags/${id}/problems`, {
    params: { includeDeleted },
  })
}

/** 给题目挂标签 */
export function attachProblemTags(pid: number, tagIds: number[]) {
  return request.post<unknown, number>(`/admin/tags/problems/${pid}/tags`, { tagIds })
}

/** 摘除题目标签 */
export function detachProblemTag(pid: number, tagId: number) {
  return request.delete<unknown, number>(`/admin/tags/problems/${pid}/tags/${tagId}`)
}

/** 导出标签库 JSON */
export function exportTags() {
  return request.get<unknown, { meta: Record<string, unknown>; tags: unknown[] }>('/admin/tags/export')
}

/** 导入标签库 JSON */
export function importTags(payload: unknown) {
  return request.post<unknown, TagImportResult>('/admin/tags/import', payload)
}
