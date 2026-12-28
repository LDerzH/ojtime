/**
 * 同步浏览器标签页 Favicon：
 * - 存在自定义站点 Logo 时，移除默认 icon/shortcut icon，仅保留一个不写死 type 的 link[rel="icon"]，
 *   让浏览器按响应的 Content-Type 解析 PNG/JPG/WebP/GIF。
 * - 未配置自定义 Logo 时，恢复站点默认图标。
 */
export function applyFavicon(customLogoUrl: string): void {
  if (typeof document === 'undefined' || !document.head) return

  document.head
    .querySelectorAll('link[rel="icon"], link[rel="shortcut icon"]')
    .forEach((el) => el.remove())

  const url = (customLogoUrl ?? '').trim()
  if (url) {
    const link = document.createElement('link')
    link.rel = 'icon'
    link.href = url
    document.head.appendChild(link)
    return
  }

  const png = document.createElement('link')
  png.rel = 'icon'
  png.type = 'image/png'
  png.href = '/favicon.png'
  document.head.appendChild(png)

  const ico = document.createElement('link')
  ico.rel = 'shortcut icon'
  ico.type = 'image/x-icon'
  ico.href = '/favicon.ico'
  document.head.appendChild(ico)
}
