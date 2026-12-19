import type { AttendanceStatus, AttendanceStudent } from '@/api/attendance'

export const labels: Record<AttendanceStatus, string> = {
  PRESENT: '已签到', LEAVE: '已请假', VERIFY: '待核实', PENDING: '待审批', ABSENT: '旷课', WAITING: '未签到',
}

export function dateText(value: string | null | undefined) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'
}

export function anomalies(row: AttendanceStudent) {
  return [
    row.reportedName && '姓名待核实',
    row.seatConflict && '座位冲突',
    row.networkMismatch && '网段不符',
    row.sharedIp && '共享 IP',
    row.loginAfterStart && '开签后登录',
    row.deviceShared && '同设备多账号',
  ].filter(Boolean).join('、')
}
