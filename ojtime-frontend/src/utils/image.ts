/**
 * 前端图片处理工具（135）。
 *
 * 头像等场景：在浏览器端先把图片等比缩到指定最大边，再上传，省带宽 +
 * 少占配额。用 canvas 实现，纯前端、无额外依赖。
 */

/** 读取 File 为 ImageBitmap/HTMLImageElement（用 createImageBitmap 优先，失败回退 <img>）。 */
async function loadImage(file: File): Promise<HTMLImageElement | ImageBitmap> {
  if (typeof createImageBitmap === 'function') {
    try {
      // imageOrientation: 按 EXIF 方向摆正（避免手机竖拍头像被转 90°）
      return await createImageBitmap(file, { imageOrientation: 'from-image' })
    } catch {
      // 回退 <img>
    }
  }
  return await new Promise<HTMLImageElement>((resolve, reject) => {
    const url = URL.createObjectURL(file)
    const img = new Image()
    img.onload = () => {
      URL.revokeObjectURL(url)
      resolve(img)
    }
    img.onerror = () => {
      URL.revokeObjectURL(url)
      reject(new Error('图片解码失败'))
    }
    img.src = url
  })
}

function dimensions(src: HTMLImageElement | ImageBitmap): { w: number; h: number } {
  if (src instanceof HTMLImageElement) {
    return { w: src.naturalWidth || src.width, h: src.naturalHeight || src.height }
  }
  return { w: src.width, h: src.height }
}

/**
 * 等比缩小图片到最大边不超过 `maxSize`，输出 JPEG（>256KB 场景）或 PNG。
 *
 * <p>若原图已不超过 `maxSize` 且不是需要强制转码的场景，直接返回原 File（不重复编码）。</p>
 *
 * @param file    原始图片文件
 * @param maxSize 允许的最大边（像素），默认 256
 * @returns 处理后的 File（可能等于入参）
 */
export async function shrinkImage(file: File, maxSize = 256): Promise<File> {
  const bmp = await loadImage(file)
  const { w, h } = dimensions(bmp)
  const longest = Math.max(w, h)
  // 已足够小 → 原样返回（不动，避免二次损失）
  if (longest <= maxSize) {
    if (bmp instanceof ImageBitmap) bmp.close()
    return file
  }
  const scale = maxSize / longest
  const tw = Math.max(1, Math.round(w * scale))
  const th = Math.max(1, Math.round(h * scale))

  const canvas = document.createElement('canvas')
  canvas.width = tw
  canvas.height = th
  const ctx = canvas.getContext('2d')
  if (!ctx) {
    if (bmp instanceof ImageBitmap) bmp.close()
    return file
  }
  ctx.drawImage(bmp as CanvasImageSource, 0, 0, tw, th)
  if (bmp instanceof ImageBitmap) bmp.close()

  const hasAlpha = file.type === 'image/png' || file.type === 'image/webp'
  const outType = hasAlpha ? 'image/png' : 'image/jpeg'
  const blob = await new Promise<Blob | null>((resolve) =>
    canvas.toBlob(resolve, outType, 0.9),
  )
  if (!blob) return file

  const baseName = (file.name || 'avatar').replace(/\.[^.]+$/, '')
  const ext = outType === 'image/png' ? 'png' : 'jpg'
  return new File([blob], `${baseName}.${ext}`, { type: outType })
}
