import request from './request'

/**
 * 个性化学习规划 · 学生端接口（/api/plan，权限点 plan.use）。
 *
 * request 响应拦截器已统一解包 {code,message,data}，返回值即 data 载荷。
 * 字段与后端 com.ojtime.web.plan.dto 对齐，禁止臆造。
 */

/** 今日任务组简要信息（PlanTodayVO.GroupBrief） */
export interface PlanGroupBrief {
  id: number
  createdAt: string | null
  finishedAt: string | null
}

/** 今日任务项（PlanTodayVO.Item） */
export interface PlanTaskItem {
  itemId: number
  problemId: number
  pid: string
  title: string
  kpId: number
  /** basic / adv */
  level: string
  isRetest: boolean
  /** todo / ac / given_up */
  status: string
  /** 该生是否已提交过本题（record EXISTS，含 CE） */
  submitted: boolean
  /** 是否已经通过 */
  ac: boolean
}

/** GET /api/plan/today 响应（PlanTodayVO） */
export interface PlanTodayVO {
  group: PlanGroupBrief | null
  items: PlanTaskItem[]
  completedGroupsToday: number
  empty: boolean
  emptyReason: string | null
}

/** 我的知识点地图单行（MyMapKpVO） */
export interface MyMapKp {
  kpId: number
  name: string
  sortOrder: number
  /** unlearned / learning / retest / mastered */
  state: string
  stateSince: string | null
  solved: number
  solvedAdv: number
  retestDueAt: string | null
  /** 服务端生成的「还差什么」中文提示 */
  hintText: string
}

/** 今日任务组：有进行中组直接返回，无则服务端持锁生成 */
export function getPlanToday() {
  return request.get<unknown, PlanTodayVO>('/plan/today')
}

/** 放弃任务项（强校验：本人进行中组、todo、至少提交过一次）；返回最新 today */
export function giveUpPlanItem(itemId: number) {
  return request.post<unknown, PlanTodayVO>(`/plan/items/${itemId}/give-up`)
}

/** 我的知识点地图（四态 + 服务端中文提示） */
export function getMyMap() {
  return request.get<unknown, MyMapKp[]>('/plan/my-map')
}
