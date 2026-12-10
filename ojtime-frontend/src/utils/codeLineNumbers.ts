/**
 * 围栏代码块「按需显示行号」共享工具。
 *
 * 语法（写在 fenced info 字符串里，大小写不敏感）：
 *   ```cpp showLineNumbers   → 从 1 开始显示行号
 *   ```cpp ln                → 同上，简写
 *   ```cpp ln=10             → 从 10 开始编号（截取代码片段场景）
 * 不带参数的代码块维持原样；`input1` / `output1` 等样例块由调用方单独分支处理。
 *
 * 渲染链有两套（发布渲染 marked / 编辑器预览 markdown-it），本模块把
 * 「解析 info 参数」「把高亮后的 HTML 按源码行拆行」「拼装带行号槽的行结构」
 * 三件事收敛到一处，两边只负责套自己的容器外壳，避免两套实现漂移。
 *
 * 行号本身由 CSS counter + `::before` 生成（见 assets/code-line-numbers.css）：
 * 伪元素不在 DOM 文本里，因此 `code.textContent` 仍是纯代码，复制按钮
 * （MarkdownView / md-editor-v3 都读 textContent）不会把行号带进剪贴板；
 * 行号槽同时设了 user-select:none，手动选择复制也不会带上行号。
 */
import { LANG_RE } from '@/utils/highlight'

/** 行号参数：是否显示 + 起始编号（恒 >= 1） */
export interface LineNumberOption {
  show: boolean
  start: number
}

/** 解析后的 fenced info */
export interface FenceInfo {
  /** 语言名（通过 LANG_RE 校验的小写形式；无语言时为空串） */
  lang: string
  /** 除语言与行号参数外的其余参数（原样用空格连接，如 title=xxx） */
  attrs: string
  /** 行号参数 */
  line: LineNumberOption
}

/** 无值行号开关：showLineNumbers / ln（大小写不敏感） */
const LN_FLAG_RE = /^(?:showlinenumbers|ln)$/i
/** 带值行号开关：showLineNumbers=10 / ln=10；值非法时回退从 1 开始 */
const LN_VALUE_RE = /^(?:showlinenumbers|ln)=(.*)$/i

/** 解析起始行号：非正整数一律回退 1（`ln=abc`、`ln=0`、`ln=-3` → 1） */
function parseStart(raw: string): number {
  const n = Number.parseInt(raw, 10)
  if (!Number.isFinite(n) || n < 1) return 1
  return n
}

/**
 * 解析 fenced info 字符串。
 * 无法识别的多余参数原样保留在 attrs 里（不报错、不吞内容）。
 */
export function parseFenceInfo(info?: string | null): FenceInfo {
  const tokens = (info ?? '').trim().split(/\s+/).filter(Boolean)
  let lang = ''
  let show = false
  let start = 1
  const attrs: string[] = []

  for (const tk of tokens) {
    if (LN_FLAG_RE.test(tk)) {
      show = true
      continue
    }
    const vm = LN_VALUE_RE.exec(tk)
    if (vm) {
      show = true
      start = parseStart(vm[1] ?? '')
      continue
    }
    // 第一个合法语言名当语言，其余进 attrs
    if (!lang && LANG_RE.test(tk)) {
      lang = tk.toLowerCase()
      continue
    }
    attrs.push(tk)
  }

  return { lang, attrs: attrs.join(' '), line: { show, start } }
}

/** 源码行数（末尾换行不额外算一行；空内容算 1 行，与「空代码块显示第 1 行」一致） */
export function countCodeLines(code: string): number {
  if (!code) return 1
  const body = code.endsWith('\n') ? code.slice(0, -1) : code
  if (!body) return 1
  return body.split('\n').length
}

const TAG_RE = /<(?:\/?[a-zA-Z][\w:-]*)(?:"[^"]*"|'[^']*'|[^>"'])*>/y

/**
 * 把 highlight.js 产出的 HTML 按行拆开。
 *
 * hljs 的 `<span class="hljs-*">` 会跨多个换行，直接 split('\n') 会切坏标签，
 * 因此按「标签 / 文本」逐段推进：遇到换行时先闭掉当前所有未闭合标签，
 * 换行后在新行开头按原样重新打开，保证每行 HTML 自闭合、可独立塞进行结构。
 */
export function splitHighlightedLines(html: string): string[] {
  const lines: string[] = []
  const stack: string[] = []
  let buf = ''
  let i = 0

  /** 收尾当前行：补闭合标签 → 入结果 → 重开标签继续 */
  const flush = () => {
    let closing = ''
    for (let s = stack.length - 1; s >= 0; s--) {
      const name = /^<\s*([a-zA-Z][\w:-]*)/.exec(stack[s] ?? '')?.[1] ?? ''
      if (name) closing += `</${name}>`
    }
    lines.push(buf + closing)
    buf = stack.join('')
  }

  while (i < html.length) {
    const lt = html.indexOf('<', i)
    if (lt < 0) {
      const rest = html.slice(i)
      const parts = rest.split('\n')
      for (let k = 0; k < parts.length; k++) {
        if (k > 0) flush()
        buf += parts[k] ?? ''
      }
      break
    }

    if (lt > i) {
      const parts = html.slice(i, lt).split('\n')
      for (let k = 0; k < parts.length; k++) {
        if (k > 0) flush()
        buf += parts[k] ?? ''
      }
      i = lt
      continue
    }

    TAG_RE.lastIndex = lt
    const m = TAG_RE.exec(html)
    if (!m) {
      // 不是合法标签（如裸 '<'），当普通文本处理
      buf += '<'
      i = lt + 1
      continue
    }
    const raw = m[0]
    const nm = /^<\s*(\/?)\s*([a-zA-Z][\w:-]*)/.exec(raw)
    const isClose = nm?.[1] === '/'
    const name = (nm?.[2] ?? '').toLowerCase()
    const isVoid = /^(br|hr|img|input|wbr|source|col)$/.test(name)
    const selfClose = /\/>$/.test(raw)

    if (isClose) {
      for (let s = stack.length - 1; s >= 0; s--) {
        const openName = /^<\s*([a-zA-Z][\w:-]*)/.exec(stack[s] ?? '')?.[1]?.toLowerCase()
        if (openName === name) {
          stack.splice(s, 1)
          break
        }
      }
    } else if (!selfClose && !isVoid) {
      stack.push(raw)
    }

    buf += raw
    i = lt + raw.length
  }

  lines.push(buf)
  return lines
}

/**
 * 行号槽的 CSS 变量（起始行号 + 行号列宽）。
 * 宽度按「最大行号位数」估算（ch 单位随等宽字体自适应），最少 2 位。
 */
export function lineNumberStyle(start: number, lineCount: number): string {
  const maxNo = start + Math.max(0, lineCount - 1)
  const digits = Math.max(2, String(maxNo).length)
  // CSS counter 在每行 counter-increment 后才取值，故 reset 须置为 start-1
  return `--md-code-ln-reset:${start - 1};--md-code-ln-width:${digits + 0.5}ch;`
}

/**
 * 拼装带行号槽的行结构（放在 `<pre><code class="... md-code-ln">` 内部）。
 *
 * 每行一个 `.md-code-ln-row`（grid：行号槽 + 代码），行与行之间保留字面换行，
 * textContent 因此天然是「原代码 + 换行」，复制得到的内容与源码一致。
 * 容器是 flex column，纯空白文本节点不参与渲染，不会多出空行。
 */
export function buildLineNumberedHtml(
  highlightedHtml: string,
  lineCount: number,
  trailingNewline = false,
): string {
  const lines = splitHighlightedLines(highlightedHtml)
  // 去掉多出来的尾随空行（hljs 常在末尾补一个换行）
  while (lines.length > lineCount && (lines[lines.length - 1] ?? '').trim() === '') {
    lines.pop()
  }
  const rows: string[] = []
  for (let i = 0; i < lineCount; i++) {
    rows.push(
      '<span class="md-code-ln-row">' +
        '<span class="md-code-ln-num" aria-hidden="true"></span>' +
        `<span class="md-code-ln-body">${lines[i] ?? ''}</span>` +
        '</span>',
    )
  }
  // 起始行号由调用方通过 code 上的 CSS 变量下发（见 lineNumberStyle）
  // 源码本身以换行结尾时补一个纯空白文本节点，让 textContent 与原始代码完全一致
  // （flex 容器里的纯空白文本节点不参与渲染，不会多出空行）
  return rows.join('\n') + (trailingNewline ? '\n' : '')
}
