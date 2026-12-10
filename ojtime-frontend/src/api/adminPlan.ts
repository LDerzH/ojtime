import type { AxiosError } from 'axios'
import request from './request'

/**
 * 个性化学习规划 · 教练端接口（/api/admin，plan.* 权限点）。
 *
 * 字段与后端 com.ojtime.web.plan.dto 一一对齐；request 拦截器统一解包，
 * 调用方拿到的即 data 载荷。
 */

// ---------------------------------------------------------------------------
// 知识点（KpVO / KpUpsertRequest）
// ---------------------------------------------------------------------------

export interface KpVO {
  id: number
  name: string
  sortOrder: number
  problemCount: number
  basicCount: number
  advCount: number
  studentStateCount: number
  taughtCount: number
  prereqKpIds: number[]
  prereqNames: string[]
}

export interface KpUpsertPayload {
  name: string
  sortOrder?: number | null
  /** null=不改前置；[]=清空；非空=全量替换 */
  prereqKpIds?: number[] | null
}

export function listKps(withCount = true, withPrereq = true) {
  return request.get<unknown, KpVO[]>('/admin/kps', {
    params: { withCount, withPrereq },
  })
}

export function createKp(payload: KpUpsertPayload) {
  return request.post<unknown, KpVO>('/admin/kps', payload)
}

export function updateKp(id: number, payload: KpUpsertPayload) {
  return request.put<unknown, KpVO>(`/admin/kps/${id}`, payload)
}

export function deleteKp(id: number) {
  return request.delete<unknown, void>(`/admin/kps/${id}`)
}

// ---------------------------------------------------------------------------
// 标签导入（KpImportRequest / KpImportVO）
// ---------------------------------------------------------------------------

export interface KpImportTagRow {
  tagId: number
  name: string
  dimension: string
  level: number | null
  isLeaf: boolean
  parentId: number | null
  sortOrder: number | null
  path: string | null
  problemCount: number
  suggestedExclude: boolean
  excludeReason: string | null
  selected: boolean
}

export interface KpImportPlan {
  kpId: number | null
  name: string
  sortOrder: number | null
  tagIds: number[]
  tagNames: string[]
  merged: boolean
  problemCount: number
  basicCount: number
  advCount: number
  skippedNullDifficulty: number
  reusedExisting: boolean
}

export interface KpImportProblemRow {
  problemId: number
  pid: string
  title: string
  difficulty: number | null
  candidateTagIds: number[]
  winnerTagId: number | null
  kpName: string | null
  level: string | null
  skipReason: string | null
}

export interface KpImportVO {
  dryRun: boolean
  threshold: number
  tags: KpImportTagRow[]
  kps: KpImportPlan[]
  problems: KpImportProblemRow[]
  summary: Record<string, unknown>
}

export interface KpImportPayload {
  tagIds: number[]
  mergeGroups?: number[][]
  names?: Record<number, string>
  dryRun: boolean
  threshold?: number | null
  overwriteExistingLabel?: boolean
}

export function importFromTags(payload: KpImportPayload) {
  return request.post<unknown, KpImportVO>('/admin/kps/import-from-tags', payload)
}

// ---------------------------------------------------------------------------
// 题目标注（ProblemKpVO）
// ---------------------------------------------------------------------------

export interface ProblemKpRow {
  problemId: number
  pid: string
  title: string
  difficulty: number | null
  kpId: number | null
  kpName: string | null
  level: string | null
  updatedAt: string | null
}

export interface ProblemKpPage {
  page: number
  size: number
  total: number
  rows: ProblemKpRow[]
}

export interface ProblemLabelQuery {
  kpId?: number
  level?: string
  keyword?: string
  unlabeled?: boolean
  page?: number
  size?: number
}

export function listProblemLabels(query: ProblemLabelQuery) {
  return request.get<unknown, ProblemKpPage>('/admin/problems/kp', { params: query })
}

export function setProblemKp(problemId: number, kpId: number, level: string) {
  return request.put<unknown, ProblemKpRow>(`/admin/problems/${problemId}/kp`, { kpId, level })
}

export function removeProblemKp(problemId: number) {
  return request.delete<unknown, void>(`/admin/problems/${problemId}/kp`)
}

export interface ProblemKpBatchItem {
  problemId: number
  kpId: number
  level: string
}

export function batchSetProblemKp(items: ProblemKpBatchItem[]) {
  return request.put<unknown, { requested: number; written: number }>(
    '/admin/problems/kp/batch',
    { items },
  )
}

export interface DifficultyConvertVO {
  dryRun: boolean
  threshold: number
  scanned: number
  changed: number
  updated: number
  skippedNull: number
  skippedDeleted: number
  rows: {
    problemId: number
    kpId: number
    pid: string
    title: string
    difficulty: number | null
    fromLevel: string
    toLevel: string
  }[]
}

export function convertDifficulty(threshold: number | null, dryRun: boolean) {
  return request.post<unknown, DifficultyConvertVO>(
    '/admin/problems/kp/convert-difficulty',
    { threshold, dryRun },
  )
}

// ---------------------------------------------------------------------------
// 上课勾选（TaughtUpsertRequest / TaughtMarkVO / TaughtKpRow）
// ---------------------------------------------------------------------------

export interface TaughtKpRow {
  id: number
  classId: number
  kpId: number
  taughtAt: string
  operatorId: number
  kpName: string
  sortOrder: number
  operatorUsername: string | null
  operatorRealname: string | null
}

export interface TaughtMarkVO {
  classId: number
  className: string
  upserted: number
  replacedDeleted: number
  studentsChecked: number
  openedCells: number
  opened: { studentId: number; username: string; realname: string | null; kpIds: number[] }[]
}

export function listTaught(classId: number) {
  return request.get<unknown, TaughtKpRow[]>(`/admin/classes/${classId}/taught`)
}

export function markTaught(
  classId: number,
  kpIds: number[],
  replace: boolean,
  taughtAt?: string | null,
) {
  return request.post<unknown, TaughtMarkVO>(`/admin/classes/${classId}/taught`, {
    kpIds,
    replace,
    taughtAt: taughtAt ?? null,
  })
}

// ---------------------------------------------------------------------------
// 掌握表看板（BoardVO）
// ---------------------------------------------------------------------------

export interface BoardCell {
  kpId: number
  state: string
  solved: number
  solvedAdv: number
  failStreak: number
}

export interface BoardStudentRow {
  userId: number
  username: string
  realname: string | null
  status: number
  cells: BoardCell[]
}

export interface BoardColumnStat {
  kpId: number
  total: number
  masteredCount: number
  learningCount: number
  retestCount: number
  unlearnedCount: number
  /** 0~1 */
  masteredRatio: number
}

export interface BoardVO {
  clazz: { id: number; name: string }
  kps: { kpId: number; name: string; sortOrder: number }[]
  students: BoardStudentRow[]
  columnStats: BoardColumnStat[]
  attention: unknown[]
  gaps: unknown[]
  total: number
  page: number
  size: number
}

export interface BoardQuery {
  kpIds?: number[]
  studentKeyword?: string
  page?: number
  size?: number
}

export function getClassBoard(classId: number, query: BoardQuery) {
  return request.get<unknown, BoardVO>(`/admin/classes/${classId}/board`, {
    params: {
      kpIds: query.kpIds?.length ? query.kpIds.join(',') : undefined,
      studentKeyword: query.studentKeyword || undefined,
      page: query.page,
      size: query.size,
    },
  })
}

/** CSV 全量导出（blob 直链，不走 JSON 解包） */
export function exportClassBoardCsv(classId: number) {
  return request.get<unknown, Blob>(`/admin/classes/${classId}/board.csv`, {
    responseType: 'blob',
  })
}

// ---------------------------------------------------------------------------
// 学生状态（StudentKpStateVO / StudentKpDetailVO）
// ---------------------------------------------------------------------------

export interface StudentKpState {
  studentId: number
  kpId: number
  state: string
  solved: number
  solvedAdv: number
  failStreak: number
  retestDueAt: string | null
  stateSince: string | null
  createdAt: string | null
  updatedAt: string | null
  virtual: boolean
}

export interface StudentKpLog {
  id: number
  studentId: number
  kpId: number
  fromState: string | null
  toState: string
  submissionId: number | null
  operatorId: number | null
  reason: string
  note: string | null
  createdAt: string
}

export interface StudentKpDetail {
  studentId: number
  username: string
  realname: string | null
  kpId: number
  kpName: string
  state: StudentKpState
  logs: StudentKpLog[]
  logTotal: number
  page: number
  size: number
}

export function listStudentKps(studentId: number) {
  return request.get<unknown, StudentKpState[]>(`/admin/students/${studentId}/kps`)
}

export function getStudentKpDetail(studentId: number, kpId: number, page = 1, size = 20) {
  return request.get<unknown, StudentKpDetail>(
    `/admin/students/${studentId}/kps/${kpId}`,
    { params: { page, size } },
  )
}

export interface KpStateBatchItem {
  studentIds: number[]
  kpIds: number[]
  toState: string
}

/** 批量改状态 / 设起点（plan.state.manage） */
export function batchSetKpState(
  items: KpStateBatchItem[],
  reason = 'batch_init',
  note?: string,
) {
  return request.put<unknown, Record<string, unknown>>('/admin/students/kp-state', {
    items,
    reason,
    note: note ?? null,
  })
}

/** 手动登记复测失败（retest → learning，计数清零、failStreak 不变） */
export function markRetestFail(studentIds: number[], kpIds: number[], note?: string) {
  return request.post<unknown, Record<string, unknown>>(
    '/admin/students/kp-state/retest-fail',
    { studentIds, kpIds, note: note ?? null },
  )
}

/**
 * 从 axios 错误里取环检测返回的环路径名称数组（KpCycleException → ApiResult.data）。
 * 非环错误返回 null。
 */
export function extractCyclePath(error: unknown): string[] | null {
  const axErr = error as AxiosError<{ code: number; message: string; data: unknown }>
  const data = axErr?.response?.data?.data
  if (Array.isArray(data) && data.every((x) => typeof x === 'string')) {
    return data as string[]
  }
  return null
}
