/**
 * 浏览器下载小工具（沿用项目既有 blob 下载范式）。
 *
 * 用法：`downloadBlob(blob, '用户导出-2026-09-30.xlsx')`。
 * 内部 createObjectURL → 临时 <a> → click → revoke，无需常驻 DOM。
 */

/** 触发浏览器下载一个 Blob，并指定保存文件名。 */
export function downloadBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(url)
}

/** 今天的日期戳 YYYY-MM-DD（用于导出文件名）。 */
export function todayStamp(): string {
  return new Date().toISOString().slice(0, 10)
}
