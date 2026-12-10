import { ElMessage } from 'element-plus'

/**
 * 统一的「复制到剪贴板」工具。
 *
 * 站点多数环境走 HTTP（非安全上下文），`navigator.clipboard` 不可用，
 * 因此统一在这里做降级：Clipboard API → textarea + execCommand('copy')。
 *
 * @returns 是否复制成功（失败时已弹出警告，调用方可不再重复提示）
 */
export async function copyToClipboard(text: string, okMsg = '已复制到剪贴板'): Promise<boolean> {
  if (!text) return false
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
    } else {
      const ta = document.createElement('textarea')
      ta.value = text
      ta.style.position = 'fixed'
      ta.style.opacity = '0'
      document.body.appendChild(ta)
      ta.select()
      document.execCommand('copy')
      document.body.removeChild(ta)
    }
    ElMessage.success(okMsg)
    return true
  } catch {
    ElMessage.warning(`复制失败，请手动复制：${text}`)
    return false
  }
}
