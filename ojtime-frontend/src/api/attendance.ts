import request from './request'

export interface AttendanceSession {
  id: number
  startedAt: string
  deadline: string
  network: string | null
}

export type AttendanceStatus = 'PRESENT' | 'LEAVE' | 'VERIFY' | 'PENDING' | 'ABSENT' | 'WAITING'
export type AttendanceCorrection = 'AUTO' | 'PRESENT' | 'ABSENT'

export interface AttendanceStudent {
  userId: number
  username: string
  realname: string | null
  seat: string | null
  signedAt: string | null
  ip: string | null
  status: AttendanceStatus
  reportedName: boolean
  seatConflict: boolean
  networkMismatch: boolean
  sharedIp: boolean
}

export interface AttendanceLeave {
  id: number
  username: string
  realname: string | null
  sessionId: number | null
  beginsAt: string | null
  endsAt: string | null
  reason: string
  status: 'PENDING' | 'APPROVED' | 'REJECTED'
}

export interface AttendanceOverview {
  manager: boolean
  activeId: number | null
  sessions: AttendanceSession[]
  leaves: AttendanceLeave[]
}

export interface AttendanceDetail {
  session: AttendanceSession
  open: boolean
  serverNow: string
  students: AttendanceStudent[]
}

export interface AttendanceChange {
  actorId: number
  action: 'SEAT' | 'CORRECTION'
  previousValue: string | null
  newValue: string | null
  reason: string | null
  createdAt: string
}

export interface ActiveAttendance {
  clazzId: number
  clazzName: string
  sessionId: number
  startedAt: string
  deadline: string
  serverNow: string
  seat: string | null
  realname: string | null
  signedAt: string | null
  status: AttendanceStatus
}

/** 当前登录学生正在进行的签到（全站轮询用，未登录或后端异常时返回空数组）。 */
export function activeAttendance() {
  return request.get<unknown, ActiveAttendance[]>('/attendance/active')
}

export function attendanceApi(clazzId: number) {
  const root = `/clazz/${clazzId}/attendance`
  const session = (id: number) => `${root}/sessions/${id}`

  return {
    overview: (before?: number) => request.get<unknown, AttendanceOverview>(root, { params: { before } }),
    detail: (id: number) => request.get<unknown, AttendanceDetail>(session(id)),
    start: (minutes: number, network: string) =>
      request.post<unknown, number>(`${root}/sessions`, { minutes, network }),
    deadline: (id: number, close: boolean, minutes: number) =>
      request.post(`${session(id)}/deadline`, { close, minutes }),
    sign: (id: number, seat: string, name: string) =>
      request.post(`${session(id)}/sign`, { seat, name }),
    leave: (sessionId: number | null, beginsAt: string | null, endsAt: string | null, reason: string) =>
      request.post(`${root}/leaves`, { sessionId, beginsAt, endsAt, reason }),
    review: (id: number, approved: boolean) => request.post(`${root}/leaves/${id}`, { approved }),
    correct: (id: number, userId: number, status: AttendanceCorrection, reason: string) =>
      request.post(`${session(id)}/students/${userId}`, { status, reason }),
    changes: (id: number, userId: number) =>
      request.get<unknown, AttendanceChange[]>(`${session(id)}/students/${userId}/changes`),
  }
}
