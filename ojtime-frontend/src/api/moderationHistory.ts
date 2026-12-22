import request from './request'
import type { MuteRowVO } from '@/types/api'

export type AccountReviewKind = 'realname' | 'avatar' | 'reply' | 'pm'

export interface AccountReviewEntry {
  id: number
  userId: number
  username: string | null
  subjectId: number | null
  action: 'approve' | 'reject' | 'fill' | 'restore' | 'auto'
  reason: string | null
  occurredAt: string
}

export function listAccountReviewHistory(kind: AccountReviewKind, before: number, admin: boolean, userId?: number, subjectId?: number) {
  const prefix = admin ? '/admin' : '/auth'
  return request.get<unknown, AccountReviewEntry[]>(`${prefix}/moderation/reviews/${kind}`, {
    params: { before, userId: admin ? userId : undefined, subjectId: admin ? subjectId : undefined },
  })
}

export function listMyMutes() {
  return request.get<unknown, MuteRowVO[]>('/auth/moderation/mutes')
}
