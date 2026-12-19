import request from './request'

export interface Deadline {
  id: number
  kind: 'contest' | 'homework'
  title: string
  state: 'upcoming' | 'running' | 'ended'
  beginAt: string | null
  endAt: string | null
  problemCount: number
  submitted: number | null
}

export interface DashboardOverview {
  deadlines: Deadline[]
  practice?: { pid: string; title: string } | null
  training?: { id: number; title: string; stage: number; stages: number; stageTitle: string } | null
  reviews: { clazzId: number; name: string; pending: number }[]
  feedback?: { homeworkId: number; students: number; pid: string | null; struggling: number } | null
}

export function getOverview() {
  return request.get<unknown, DashboardOverview>('/dashboard/overview')
}
