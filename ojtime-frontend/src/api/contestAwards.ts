import request from './request'

export const competitions = ['CSP-J', 'CSP-S', 'NOIP', 'NOI'] as const
export const awardStatuses = {
  pending: '待审核',
  approved: '已通过',
  rejected: '已驳回',
  revoked: '已撤销',
} as const

export type AwardStatus = keyof typeof awardStatuses

export function displayAwardDivision(division: string): string {
  // 部分历史申请把 CCF 证书编号填在组别字段。
  const label = division.trim()
  return /^CCF[-－]CSP[-－][A-Z]*\d{4}[-－]\d+$/iu.test(label) ? '' : label
}

export interface PublicAward {
  id: number
  competition: typeof competitions[number]
  year: number
  division: string
  prize: string
}

export interface AwardApplication extends PublicAward {
  userId: number
  applicantName: string
  proofUrl: string | null
  proofKind: string | null
  status: AwardStatus
  displayed: boolean
  reviewReason: string | null
}

export function getPublicAwards(userId: number) {
  return request.get<unknown, PublicAward[]>(`/contest-awards/users/${userId}`)
}

export function getMyAwards() {
  return request.get<unknown, AwardApplication[]>('/contest-awards/mine')
}

export function submitAward(data: FormData) {
  return request.post<unknown, void>('/contest-awards', data)
}

export function setAwardDisplayed(id: number, displayed: boolean) {
  return request.put<unknown, void>(`/contest-awards/${id}/display`, null, { params: { displayed } })
}

export function getAwardQueue(status: AwardStatus, page: number) {
  return request.get<unknown, { items: AwardApplication[]; hasMore: boolean }>('/contest-awards/review', {
    params: { status, page },
  })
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
