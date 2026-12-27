import request from './request'

export interface AttendanceSession {
  id: number
  startedAt: string
  deadline: string
  network: string | null
}

export type AttendanceStatus = 'PRESENT' | 'LEAVE' | 'VERIFY' | 'PENDING' | 'ABSENT' | 'WAITING'
export type AttendanceCorrection = 'AUTO' | 'PRESENT' | 'LEAVE' | 'ABSENT' | 'SEAT'

export interface AttendanceSeatLayout {
  room: string
  rows: number
  columns: number
  axis: 'ROW' | 'COLUMN'
  serpentine: boolean
  corner: 'FRONT_LEFT' | 'FRONT_RIGHT' | 'BACK_LEFT' | 'BACK_RIGHT'
}

export interface AttendanceSeatLayouts {
  session: AttendanceSeatLayout | null
  rooms: AttendanceSeatLayout[]
}

export interface AttendanceStudent {
  userId: number
  username: string
  realname: string | null
  cultureClass?: string | null
  seat: string | null
  signedAt: string | null
  loginAt: string | null
  loginAfterStart: boolean
  ip: string | null
  status: AttendanceStatus
  reportedName: boolean
  seatConflict: boolean
  networkMismatch: boolean
  sharedIp: boolean
  deviceShared: boolean
}

export interface AttendanceLeave {
  id: number
  userId: number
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

const DEVICE_KEY = 'ojtime_device_id'

/** 浏览器设备标识：首次签到生成并存入 localStorage，用于识别同一设备为多个账号签到。 */
function deviceId() {
  try {
    let id = localStorage.getItem(DEVICE_KEY)
    if (!id) {
      id = (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
        ? crypto.randomUUID()
        : `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}-${Math.random().toString(36).slice(2)}`)
        .replace(/[^A-Za-z0-9_-]/g, '')
      localStorage.setItem(DEVICE_KEY, id)
    }
    return id
  } catch {
    return ''
  }
}

/** 当前学生的签到快照。实时客户端标记供部署期间识别仍在运行旧轮询的页面。 */
export function activeAttendance() {
  return request.get<unknown, ActiveAttendance[]>('/attendance/active', {
    headers: { 'X-OJTime-Live': '1' },
  })
}

/** 学生本人的一条请假申请（「我的请假」用，含班级名与点名场次时间）。 */
export interface MyLeave {
  id: number
  clazzId: number
  clazzName: string
  sessionId: number | null
  sessionStartedAt: string | null
  beginsAt: string | null
  endsAt: string | null
  reason: string
  status: 'PENDING' | 'APPROVED' | 'REJECTED'
  createdAt: string
}

export interface LeaveApplyPayload {
  clazzId: number
  /** 针对某一场点名请假（签到弹窗路径）；按时间请假传 null */
  sessionId?: number | null
  beginsAt?: string | null
  endsAt?: string | null
  reason: string
}

/** 我的全部请假申请（跨班级，待审批优先）。 */
export function myLeaves() {
  return request.get<unknown, MyLeave[]>('/attendance/leaves')
}

/** 提交请假申请（按时间范围，或指定点名场次）。 */
export function applyLeave(payload: LeaveApplyPayload) {
  return request.post<unknown, number>('/attendance/leaves', payload)
}

/** 撤回自己尚未审批的请假申请。 */
export function cancelLeave(id: number) {
  return request.delete<unknown, void>(`/attendance/leaves/${id}`)
}

export function attendanceApi(clazzId: number) {
  const root = `/clazz/${clazzId}/attendance`
  const session = (id: number) => `${root}/sessions/${id}`

  return {
    overview: (before?: number) => request.get<unknown, AttendanceOverview>(root, { params: { before } }),
    detail: (id: number) => request.get<unknown, AttendanceDetail>(session(id)),
    seatLayouts: (id: number) => request.get<unknown, AttendanceSeatLayouts>(`${session(id)}/seat-layout`),
    saveSeatLayout: (id: number, layout: AttendanceSeatLayout, rememberRoom: boolean) =>
      request.put<unknown, AttendanceSeatLayout>(`${session(id)}/seat-layout`, { layout, rememberRoom }),
    exportWorkbook: (params: { sessionId: number } | { from: string; to: string }) =>
      request.get<unknown, Blob>(`${root}/export`, { params, responseType: 'blob' }),
    start: (minutes: number, network: string) =>
      request.post<unknown, number>(`${root}/sessions`, { minutes, network }),
    deadline: (id: number, close: boolean, minutes: number) =>
      request.post(`${session(id)}/deadline`, { close, minutes }),
    sign: (id: number, seat: string, name: string) =>
      request.post(`${session(id)}/sign`, { seat, name, deviceId: deviceId() }),
    leave: (sessionId: number | null, beginsAt: string | null, endsAt: string | null, reason: string) =>
      request.post(`${root}/leaves`, { sessionId, beginsAt, endsAt, reason }),
    review: (id: number, approved: boolean) => request.post(`${root}/leaves/${id}`, { approved }),
    correct: (id: number, userId: number, status: AttendanceCorrection, reason: string, seat?: string) =>
      request.post(`${session(id)}/students/${userId}`, { status, reason, seat }),
    changes: (id: number, userId: number) =>
      request.get<unknown, AttendanceChange[]>(`${session(id)}/students/${userId}/changes`),
  }
}
