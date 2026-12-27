import request from './request'
import type {
  ContestBannerVO,
  ContestCreateRequest,
  ContestDetailVO,
  ContestMySubmissionsVO,
  ContestPageVO,
  ContestUpdateRequest,
  ContestAiAnalysisGenerateRequest,
  ContestAiAnalysisDetailVO,
  ContestAiAnalysisListItemVO,
  ContestAiAnalysisTaskVO,
  ParticipantVO,
  RankingVO,
  RejudgeResultVO,
} from '@/types/api'

/**
 * 比赛/作业模块接口（/api/contests）。
 */

/** 比赛列表查询参数 */
export interface ContestListParams {
  page?: number
  size?: number
  /** contest | homework */
  kind?: string
  /** upcoming | running | ended */
  status?: string
  keyword?: string
}

/** 分页查询比赛/作业列表 */
export function listContests(params: ContestListParams = {}) {
  return request.get<unknown, ContestPageVO>('/contests', { params })
}

/** 查询比赛横幅（未开始 + 进行中，公开接口）：比赛列表页顶部 / 首页轮播 */
export function listContestBanners() {
  return request.get<unknown, ContestBannerVO[]>('/contests/banner-list')
}

/** 查询比赛详情（含题目列表、参与状态） */
export function getContest(id: number) {
  return request.get<unknown, ContestDetailVO>(`/contests/${id}`)
}

/** 学生自主报名比赛/作业 */
export function registerContest(id: number) {
  return request.post<unknown, null>(`/contests/${id}/register`)
}

/** 查询榜单（ACM 罚时 / OI 总分）。campusId 传了就是校区榜（多校区改造 R5） */
export function getContestRanking(id: number, campusId?: number) {
  return request.get<unknown, RankingVO>(`/contests/${id}/ranking`, {
    params: campusId != null ? { campusId } : undefined,
  })
}

/** 查询参与者列表 */
export function getContestParticipants(id: number) {
  return request.get<unknown, ParticipantVO[]>(`/contests/${id}/participants`)
}

/** 创建比赛/作业（教师/管理员） */
export function createContest(data: ContestCreateRequest) {
  return request.post<unknown, ContestDetailVO>('/contests', data)
}

/** 更新比赛/作业（教师仅自己的赛，管理员任意） */
export function updateContest(id: number, data: ContestUpdateRequest) {
  return request.put<unknown, ContestDetailVO>(`/contests/${id}`, data)
}

/** 软删除比赛/作业 */
export function deleteContest(id: number) {
  return request.delete<unknown, null>(`/contests/${id}`)
}

/** 整场重测：重置本场比赛全部提交（仅创建者/管理员）（阶段179） */
export function rejudgeContest(id: number) {
  return request.post<unknown, RejudgeResultVO>(`/contests/${id}/rejudge`)
}

/** 我的提交状态（阶段180）：当前用户在本比赛每题的代表提交（按赛制差异化；OI 进行中盲测保护） */
export function getMyContestSubmissions(id: number) {
  return request.get<unknown, ContestMySubmissionsVO>(`/contests/${id}/my-submissions`)
}

/** 批量添加参与者（教师/管理员，owner 规则） */
export function addContestParticipants(id: number, userIds: number[]) {
  return request.post<unknown, ParticipantVO[]>(`/contests/${id}/participants`, { userIds })
}

/** 设置参赛人是否计入榜单（阶段183，教师/管理员，owner 规则） */
export function setContestParticipantRanked(id: number, userId: number, ranked: boolean) {
  return request.post<unknown, ParticipantVO[]>(`/contests/${id}/participants/${userId}/ranked`, { ranked })
}

/** 踢出参赛人（阶段183，教师/管理员，owner 规则）：删参与记录（保留提交）+ 排除榜单 */
export function kickContestParticipant(id: number, userId: number) {
  return request.delete<unknown, ParticipantVO[]>(`/contests/${id}/participants/${userId}`)
}

/** 查询被踢出（排除名单）的用户 id 列表（阶段184，教师/管理员，owner 规则）：批量加入时用于跳过、不拉回被踢出成员 */
export function getContestExcludedUsers(id: number) {
  return request.get<unknown, number[]>(`/contests/${id}/excluded-users`)
}

// ---------------------------------------------------------------------------
// 比赛 AI 分析
// ---------------------------------------------------------------------------

/** 获取 AI 分析列表（按榜单排名排序） */
export function getContestAiAnalysisList(
  id: number,
  params?: { classId?: number; userId?: number },
) {
  return request.get<unknown, ContestAiAnalysisListItemVO[]>(`/contests/${id}/ai-analysis`, { params })
}

/** 批量生成 AI 分析 */
export function generateContestAiAnalysis(
  id: number,
  data: ContestAiAnalysisGenerateRequest,
) {
  return request.post<unknown, ContestAiAnalysisTaskVO>(`/contests/${id}/ai-analysis/generate`, data)
}

/** 查询后台 AI 分析任务进度 */
export function getContestAiAnalysisTask(id: number, taskId: string) {
  return request.get<unknown, ContestAiAnalysisTaskVO>(`/contests/${id}/ai-analysis/tasks/${taskId}`)
}

/** 获取单个学生的详细 AI 分析报告 */
export function getContestAiAnalysisDetail(id: number, userId: number) {
  return request.get<unknown, ContestAiAnalysisDetailVO>(`/contests/${id}/ai-analysis/${userId}`)
}

export interface ScreenSwitchReportPayload {
  logId?: number | null
  eventType?: 'hidden' | 'blur' | 'exit_fullscreen' | 'paste'
  problemPid?: string
  durationMs?: number
}
export interface ScreenSwitchReportResult { logId: number | null; totalCount: number; limit: number }
export interface ScreenSwitchMyStatus { totalCount: number; limit: number }
export interface ScreenSwitchSummary {
  userId: number; username: string; realname: string; count: number
  switchCount?: number; pasteCount?: number
  totalDurationMs: number; lastAt: string; flagged: boolean
}
export interface ScreenSwitchLogItem {
  id: number; userId: number; username: string; realname: string
  problemPid: string | null; eventType: string; leftAt: string
  returnedAt: string | null; durationMs: number | null
}
export interface HeartbeatStatus {
  userId: number; activePid: string | null; lastSeenAt: string; online: boolean
}
export interface ScreenSwitchOverview {
  limit: number; totalEvents: number; flaggedUsers: number
  summaries: ScreenSwitchSummary[]; logs: ScreenSwitchLogItem[]
  heartbeats?: HeartbeatStatus[]
}
export function sendContestHeartbeat(id: number, problemPid?: string) {
  return request.post<unknown, { ok: boolean; serverTime: string }>(`/contests/${id}/screen-switch/heartbeat`, {
    problemPid: problemPid || '',
  })
}

export function reportContestScreenSwitch(id: number, data: ScreenSwitchReportPayload) {
  return request.post<unknown, ScreenSwitchReportResult>(`/contests/${id}/screen-switch`, data)
}
export function getMyContestScreenSwitch(id: number) {
  return request.get<unknown, ScreenSwitchMyStatus>(`/contests/${id}/screen-switch/my`)
}
export function getContestScreenSwitchReport(id: number, userId?: number) {
  return request.get<unknown, ScreenSwitchOverview>(`/contests/${id}/screen-switch`, {
    params: userId != null ? { userId } : undefined,
  })
}
