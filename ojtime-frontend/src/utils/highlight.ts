/**
 * highlight.js 语法高亮（按需注册竞赛常用语言）。
 *
 * 体积控制：只从 `highlight.js/lib/core` 引入核心 + 手动注册少量语言，
 * 避免整包（全量语言 ~ 1MB+）。
 *
 * 主题配色不走 hljs 官方 css（避免亮/暗主题 class 冲突），
 * 统一由 `src/assets/hljs-theme.css` 里的 `.hljs-*` token 样式 + 站点主题变量控制。
 */
import hljs from 'highlight.js/lib/core'
import c from 'highlight.js/lib/languages/c'
import cpp from 'highlight.js/lib/languages/cpp'
import java from 'highlight.js/lib/languages/java'
import python from 'highlight.js/lib/languages/python'
// highlight.js 没有独立的 pascal 文件，delphi 语言自带 pascal / pas 别名
import pascal from 'highlight.js/lib/languages/delphi'
import javascript from 'highlight.js/lib/languages/javascript'
import typescript from 'highlight.js/lib/languages/typescript'
import bash from 'highlight.js/lib/languages/bash'
import json from 'highlight.js/lib/languages/json'
import xml from 'highlight.js/lib/languages/xml'
import markdown from 'highlight.js/lib/languages/markdown'

hljs.registerLanguage('c', c)
hljs.registerLanguage('cpp', cpp)
hljs.registerLanguage('java', java)
hljs.registerLanguage('python', python)
hljs.registerLanguage('pascal', pascal)
hljs.registerLanguage('javascript', javascript)
hljs.registerLanguage('typescript', typescript)
hljs.registerLanguage('bash', bash)
hljs.registerLanguage('json', json)
hljs.registerLanguage('xml', xml)
hljs.registerLanguage('markdown', markdown)

/** 语言名白名单：只允许字母数字与 + - _ . #，防止拼进 class 造成注入 */
export const LANG_RE = /^[a-z0-9_+#.-]+$/i

function escapeHtml(input: string): string {
  return input
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

export interface HighlightResult {
  /** 高亮后的 HTML（已做转义，可安全注入） */
  html: string
  /** 规范化的语言名（小写、已校验），无则空串 */
  language: string
}

/**
 * 高亮一段 fenced code block 内容。
 *
 * - 指定了语言且已注册：定点高亮
 * - 指定了语言但未注册：`highlightAuto` 自动识别（保持配色可读）
 * - 未指定语言 / plaintext：仅转义，不着色
 */
export function highlightCode(code: string, lang?: string | null): HighlightResult {
  const raw = (lang ?? '').trim().split(/\s+/)[0] ?? ''
  const language = LANG_RE.test(raw) ? raw.toLowerCase() : ''

  if (!language || language === 'plaintext' || language === 'text' || language === 'txt') {
    return { html: escapeHtml(code), language }
  }

  try {
    const html = hljs.getLanguage(language)
      ? hljs.highlight(code, { language, ignoreIllegals: true }).value
      : hljs.highlightAuto(code).value
    return { html, language }
  } catch {
    // 极端输入下不让高亮异常吞掉整个题面渲染
    return { html: escapeHtml(code), language }
  }
}

export default hljs
