import request from './request'
import type {
  RecordDetailVO,
  RecordJudgeHistoryVO,
  RecordPageVO,
  RejudgeLogPageVO,
  RejudgeResultVO,
  SubmitRequest,
} from '@/types/api'

/**
 * 提交记录模块接口（/api/records）。
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}。
 */

/** 提交代码，创建 WAITING 记录，返回记录详情 */
async function notifyAfterSubmission(submission: Promise<RecordDetailVO>) {
  const result = await submission
  window.dispatchEvent(new Event('oj:submission-created'))
  return result
}

export function submitCode(data: SubmitRequest) {
  return notifyAfterSubmission(request.post<unknown, RecordDetailVO>('/records', data))
}

/**
 * 比赛模式提交：上传 zip 包（文件夹或 zip 压缩包）。
 * 仅备赛状态学生可用；校验失败直接判 0 分。
 */
export function submitContestMode(params: {
  file: File
  problemId: number
  contestId?: number
  std?: string
  optimize?: boolean
}) {
  const form = new FormData()
  form.append('file', params.file)
  form.append('problemId', String(params.problemId))
  if (params.contestId) form.append('contestId', String(params.contestId))
  if (params.std) form.append('std', params.std)
  if (params.optimize !== undefined) form.append('optimize', String(params.optimize))
  return notifyAfterSubmission(request.post<unknown, RecordDetailVO>('/contest-mode/submit', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
  }))
}

/** 查询提交结果（总状态 + 逐点明细），用于判题中轮询 */
export function getRecord(id: number) {
  return request.get<unknown, RecordDetailVO>(`/records/${id}`)
}

/** 查询某条提交的历次评测存档（阶段161）；权限：提交者本人 或 管理员 */
export function getRecordJudgeHistory(id: number) {
  return request.get<unknown, RecordJudgeHistoryVO[]>(`/records/${id}/judge-history`)
}

/** 重测（重新评测）某条提交（仅管理员） */
export function rejudgeRecord(id: number) {
  return request.post<unknown, RecordDetailVO>(`/records/${id}/rejudge`)
}

/** 取消/恢复成绩（教师或管理员）：canceled=true 取消，false 恢复 */
export function cancelRecordScore(id: number, canceled: boolean) {
  return request.post<unknown, RecordDetailVO>(`/records/${id}/${canceled ? 'cancel' : 'uncancel'}`)
}

export interface RejudgeSelection {
  dataVersion?: number
  from?: string
  until?: string
}
export interface RejudgePreview {
  currentVersion: number | null
  versions: number[]
  affected: number
  skipped: number
  accepted: number
  previewToken: string
}

export function previewRejudge(problemId: number, selection: RejudgeSelection) {
  return request.post<unknown, RejudgePreview>(`/problems/${problemId}/rejudge/preview`, selection)
}

export function rejudgeProblem(problemId: number, selection: RejudgeSelection, previewToken: string) {
  return request.post<unknown, RejudgeResultVO>(`/problems/${problemId}/rejudge`, { ...selection, previewToken })
}

/** 查询重测历史（仅管理员），按时间倒序，可按题目过滤 */
export function listRejudgeLogs(
  params: { problemId?: number; page?: number; size?: number } = {},
) {
  return request.get<unknown, RejudgeLogPageVO>('/admin/rejudge-logs', { params })
}

/**
 * 分页查询提交记录列表（供「我的提交」使用）。
 *
 * 支持按 problemId / status 过滤（训练节点页用 problemId 统计本人提交次数）。
 */
export function listRecords(
  params: {
    page?: number
    size?: number
    problemId?: number
    status?: string
    /** 语言：cpp / python / java */
    language?: string
    /** 题目关键词：按题号 pid 或题名模糊匹配 */
    keyword?: string
    /** 提交时间下界（含），YYYY-MM-DD */
    from?: string
    /** 提交时间上界（含），YYYY-MM-DD */
    to?: string
    /** 查看指定用户的提交（172；隐私开关见后端） */
    userId?: number
    /** 按比赛/作业 ID 精确筛选（阶段175） */
    contestId?: number
    clazzId?: number
  } = {},
) {
  return request.get<unknown, RecordPageVO>('/records', { params })
}
