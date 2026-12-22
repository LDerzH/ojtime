import request from './request'

/**
 * 比赛公告 + 比赛文件接口。
 *
 * 读取：参赛者可见；写入：管理员 / 比赛负责人。
 * urgent 公告会自动向所有参赛者下发强制弹窗。
 */

export interface ContestAnnouncementVO {
  id: number
  contestId: number
  title: string
  content: string
  urgent: boolean
  senderName: string
  senderId?: number | null
  createdAt: string
}

export interface ContestFileVO {
  id: number
  contestId: number
  filename: string
  sizeBytes: number
  contentType: string | null
  uploaderName: string
  createdAt: string
}

/** 比赛公告列表 */
export function listContestAnnouncements(contestId: number) {
  return request.get<unknown, ContestAnnouncementVO[]>(`/contests/${contestId}/announcements`)
}

/** 发布公告（urgent=true 会下发强制弹窗） */
export function createContestAnnouncement(
  contestId: number,
  data: { title: string; content: string; urgent: boolean },
) {
  return request.post<unknown, ContestAnnouncementVO>(`/contests/${contestId}/announcements`, data)
}

/** 删除公告 */
export function deleteContestAnnouncement(contestId: number, annId: number) {
  return request.delete<unknown, null>(`/contests/${contestId}/announcements/${annId}`)
}

/** 比赛文件列表 */
export function listContestFiles(contestId: number) {
  return request.get<unknown, ContestFileVO[]>(`/contests/${contestId}/files`)
}

/** 上传比赛文件 */
export function uploadContestFile(contestId: number, file: File) {
  const fd = new FormData()
  fd.append('file', file)
  return request.post<unknown, ContestFileVO>(`/contests/${contestId}/files`, fd, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

/** 删除比赛文件 */
export function deleteContestFile(contestId: number, fileId: number) {
  return request.delete<unknown, null>(`/contests/${contestId}/files/${fileId}`)
}

/** 下载比赛文件（带鉴权，走 blob） */
export async function downloadContestFile(contestId: number, fileId: number, filename: string) {
  const blob = await request.get<unknown, Blob>(
    `/contests/${contestId}/files/${fileId}/download`,
    { responseType: 'blob' },
  )
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
