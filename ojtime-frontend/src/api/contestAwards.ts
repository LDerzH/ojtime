import request from './request'

export const competitions = ['CSP-J', 'CSP-S', 'NOIP', 'NOI'] as const
export const awardStatuses = {
  pending: '待审核',
  approved: '已通过',
  rejected: '已驳回',
  revoked: '已撤销',
} as const

export type AwardStatus = keyof typeof awardStatuses

export interface PublicAward {
  id: number
  competition: typeof competitions[number]
  year: number
  score: number | null
  prize: string
}

export interface AwardApplication extends PublicAward {
  userId: number
  applicantName: string
  certificateNumber: string | null
  proofUrl: string | null
  proofKind: string | null
  status: AwardStatus
  displayed: boolean
  scoreDisplayed: boolean
  reviewReason: string | null
}

export function getPublicAwards(userId: number) {
  return request.get<unknown, PublicAward[]>(`/contest-awards/users/${userId}`)
}

export function getMyAwards() {
  return request.get<unknown, AwardApplication[]>('/contest-awards/mine')
}

export function setAwardDisplayed(id: number, displayed: boolean) {
  return request.put<unknown, void>(`/contest-awards/${id}/display`, null, { params: { displayed } })
}

export function setAwardScoreDisplayed(id: number, scoreDisplayed: boolean) {
  return request.put<unknown, void>(`/contest-awards/${id}/display`, null, { params: { scoreDisplayed } })
}

export interface OierSyncStatus {
  lastSuccessAt: string | null
  failureSince: string | null
}

export function getAwardQueue(status: AwardStatus, page: number) {
  return request.get<unknown, { items: AwardApplication[]; hasMore: boolean; syncStatus?: OierSyncStatus }>('/contest-awards/review', {
    params: { status, page },
  })
}

export function correctAward(id: number, fields: URLSearchParams) {
  return request.put<unknown, void>(`/contest-awards/review/${id}`, fields)
}

export function reviewAward(id: number, decision: Exclude<AwardStatus, 'pending'>, reason?: string) {
  const data = new URLSearchParams({ decision })
  if (reason) data.set('reason', reason)
  return request.post<unknown, void>(`/contest-awards/review/${id}`, data)
}

export async function downloadAwardProof(award: AwardApplication, reviewing: boolean) {
  const blob = await request.get<unknown, Blob>(`/contest-awards/${award.id}/proof`, {
    params: { reviewing },
    responseType: 'blob',
  })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `award-proof.${award.proofKind}`
  link.click()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}

export interface OierAwardRecord {
  id: number
  contestName: string
  competition: PublicAward['competition'] | null
  year: number
  score: number | null
  prize: string
  school: string
  grade: string
}

export function getOierAwardRecords() {
  return request.get<unknown, OierAwardRecord[]>('/contest-awards/lookup')
}

export function submitOierAwards(recordIds: number[]) {
  return request.post<unknown, number>('/contest-awards/lookup', recordIds)
}

export interface CampusOierSchoolsItem {
  campusId: number
  campusName: string
  oierSchools: string
}

export function getEditableCampusOierSchools() {
  return request.get<unknown, CampusOierSchoolsItem[]>('/contest-awards/schools')
}

export function updateCampusOierSchools(campusId: number, oierSchools: string) {
  return request.put<unknown, CampusOierSchoolsItem>('/contest-awards/schools', { campusId, oierSchools })
}
