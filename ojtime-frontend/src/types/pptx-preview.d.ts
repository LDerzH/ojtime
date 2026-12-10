/**
 * `pptx-preview` 无自带类型声明（npm 包未随附 .d.ts），此处补一份最小 ambient 声明。
 * 仅覆盖本站用到的 API：init() → preview()/renderSingleSlide()/destroy()。
 */
declare module 'pptx-preview' {
  export interface PptxPreviewOptions {
    width?: number
    height?: number
    /** 未设置（默认）→ 纵向堆叠全部幻灯片；'slide' → 单页 + 翻页按钮 */
    mode?: string
  }

  export interface PptxPreviewer {
    /** 渲染 pptx（ArrayBuffer / Uint8Array / Blob）。返回 Promise。 */
    preview(data: ArrayBuffer | Uint8Array | Blob): Promise<void>
    renderSingleSlide(index: number): void
    destroy(): void
    slideCount?: number
  }

  /** 在容器里创建预览器。 */
  export function init(el: HTMLElement, options?: PptxPreviewOptions): PptxPreviewer
}
