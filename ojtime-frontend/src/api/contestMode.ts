import request from '@/api/request'

/** 备赛学生 */
export interface ContestModeUser {
  userId: number
  username: string
  realname?: string | null
  grade?: string | null
  school?: string | null
}

/** 查询备赛名单 */
export function listContestModeUsers(params?: {
  page?: number
  size?: number
  keyword?: string
}) {
  return request.get<unknown, { items: ContestModeUser[]; total: number }>(
    '/admin/contest-mode/users',
    { params },
  )
}

/** 加入备赛名单（按用户 id） */
export function addContestModeUser(userId: number) {
  return request.post<unknown, ContestModeUser>(`/admin/contest-mode/users/${userId}`)
}

/** 移出备赛名单 */
export function removeContestModeUser(userId: number) {
  return request.delete<unknown, { ok: boolean }>(`/admin/contest-mode/users/${userId}`)
}

/** 批量加入备赛名单（按用户名） */
export function batchAddContestModeUsers(usernames: string[]) {
  return request.post<unknown, { added: number }>('/admin/contest-mode/users/batch-add', { usernames })
}
