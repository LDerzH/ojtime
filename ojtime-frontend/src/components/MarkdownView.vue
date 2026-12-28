<script setup lang="ts">
import { computed, getCurrentInstance, nextTick, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { marked } from 'marked'
import type { Tokens } from 'marked'
import markedKatex from 'marked-katex-extension'
import DOMPurify from 'dompurify'
import 'katex/dist/katex.min.css'
import { highlightCode } from '@/utils/highlight'
import { fixCjkEmphasis } from '@/utils/cjkEmphasis'
import { injectAntiAiHint } from '@/utils/antiAiHint'
import {
  buildLineNumberedHtml,
  countCodeLines,
  lineNumberStyle,
  parseFenceInfo,
} from '@/utils/codeLineNumbers'
import FilePreviewDialog, { type PreviewFile } from '@/components/myfile/FilePreviewDialog.vue'

/**
 * Markdown 题面渲染组件。
 *
 * 使用 marked 解析 markdown，marked-katex-extension 渲染 LaTeX 公式
 * （$...$ 行内 / $$...$$ 行间），DOMPurify 消毒后再通过 v-html 注入，
 * 避免题面中的恶意 HTML/XSS。渲染样式见下方非 scoped 的 .markdown-body。
 *
 * fenced code block 通过自定义 renderer.code 接入 highlight.js
 * （语言按需注册，见 @/utils/highlight），token 配色见 assets/hljs-theme.css。
 *
 * ## 代码块悬浮按钮（复制 / 自测）
 *
 * 每个 fenced 代码块都会被包进 `<div class="md-codeblock">`，渲染后由本组件在
 * 客户端「增强」：右上角注入「复制」按钮（全部代码块都有）；对**样例输入**代码块
 * （fenced 语言标记为 `input` / `input1` / `input2` …）在有处理者时额外注入
 * 「自测」按钮，点击后把该段输入内容通过 `run-sample` 事件抛给父组件。
 * 样例输出代码块（`output` / `output1` …）与普通代码块一样只有「复制」按钮。
 *
 * ## 样例输入/输出并排
 *
 * 渲染后还会做一次「样例配对」DOM 后处理（见 layoutSamplePairs）：把同一
 * `data-sample-index` 的 input 块与 output 块，在**内容都比较短**（各自最长行
 * ≤ SAMPLE_MAX_LINE 个半角宽、行数 ≤ SAMPLE_MAX_ROWS）时，包进
 * `<div class="md-sample-pair">` 左右并排；否则（超宽/超长/结构异常/配对不完整）
 * 保持原样上下堆叠。原本夹在中间的「## 样例输入 #1」标题会被合并为列头，
 * 避免并排后横在中间。窄屏由 CSS 媒体查询回退为上下堆叠。
 *
 * 说明：v-html 注入的节点无法参与编译，故按钮用原生 <button> + 事件委托实现，
 * 样式写在下方全局（非 scoped）区块。
 */

// 注册 KaTeX 扩展开启公式渲染（nonStandard 支持前后无空格、紧贴中文/数字的 $ 公式）
marked.use(
  markedKatex({
    throwOnError: false,
    nonStandard: true,
  }),
)

/** 样例输入 / 输出代码块的语言标记：input / input1 / output2 …（不含语言的 ``` 不算） */
const SAMPLE_LANG_RE = /^(input|output)(\d*)$/i

/** HTML 转义（用于未走 highlight.js 的样例输入/输出纯文本块） */
function escapeHtml(input: string): string {
  return input
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

// fenced code block 语法高亮：接管 marked 默认的 code renderer
marked.use({
  renderer: {
    // marked v18：renderer 方法接收 token 对象
    code({ text, lang }) {
      // 取语言标记的第一个 token（```cpp title=... 之类）
      const first = (lang ?? '').trim().split(/\s+/)[0] ?? ''
      const sample = SAMPLE_LANG_RE.exec(first)
      // 解析 info：语言 / 行号参数（ln、showLineNumbers、ln=N）/ 其余参数
      const info = parseFenceInfo(lang)
      if (sample) {
        // 样例输入/输出：纯文本展示，不做语法高亮（避免把数字误当代码着色）
        const kind = (sample[1] ?? 'input').toLowerCase() // 'input' | 'output'
        const index = sample[2] ? Number(sample[2]) : 1
        const body = escapeHtml(text)
        // 自动补标题（题面只写了 ```input1 而未写标题时，渲染出「样例输入 #N」）
        const label = kind === 'input' ? '样例输入' : '样例输出'
        return (
          `<p class="md-sample-label" data-sample-label="1">${label} #${index}</p>\n` +
          `<div class="md-codeblock md-codeblock--sample"` +
          ` data-sample-kind="${kind}" data-sample-index="${index}">` +
          `<pre><code class="md-plaintext">${body}</code></pre></div>\n`
        )
      }
      const { html, language } = highlightCode(text, info.lang)
      const cls = language ? `hljs language-${language}` : 'hljs'
      // 按需行号（```cpp ln / showLineNumbers / ln=10）：容器结构不变，
      // 只在 code 内换成「行号槽 + 代码」的行结构，样式见 assets/code-line-numbers.css
      if (info.line.show) {
        const lineCount = countCodeLines(text)
        return (
          `<div class="md-codeblock md-codeblock--numbered"` +
          (language ? ` data-lang="${language}"` : '') +
          `><pre><code class="${cls} md-code-ln" style="${lineNumberStyle(info.line.start, lineCount)}">` +
          buildLineNumberedHtml(html, lineCount, text.endsWith('\n')) +
          `</code></pre></div>\n`
        )
      }
      return (
        `<div class="md-codeblock"` +
        (language ? ` data-lang="${language}"` : '') +
        `><pre><code class="${cls}">${html}</code></pre></div>\n`
      )
    },
  },
})

// 图片渲染（135）：加 loading="lazy"（懒加载，长帖/公告不拖慢首屏）
// 与 max-width:100%（防大图撑破排版）。DOMPurify 允许 img 的 loading 属性与 style。
//
// 尺寸/方向（159）：支持洛谷同款写法 `![alt](url =WxH)`：
//   `=300x` → 宽 300；`=300x200` → 宽 300 高 200；`=50%x` → 宽 50%；`=x200` → 仅高 200。
//   尺寸用 style（width/height）下发，保持等比/自适应；不写尺寸则维持原行为（max-width:100%）。
// （标准 Markdown 无尺寸语法，这是平台扩展，由下方自定义 tokenizer 解析。）

// 尺寸/方向（159）：支持洛谷同款写法 `![alt](url =WxH)`；160 起支持旋转 `Nr`：
//   `=300x` → 宽 300；`=300x200` → 宽 300 高 200；`=50%x` → 宽 50%；`=x200` → 仅高 200。
//   旋转：在尺寸后（或单独）跟 `90r`（顺时针）、`-90r`（逆时针）、`45r` 等。
//   例：`=300x 90r`、`=300x200 -90r`、`90r`（仅旋转）。
//   尺寸用 style（width/height）下发；旋转用 transform:rotate()。不写则维持原行为（max-width:100%）。
// （标准 Markdown 无尺寸语法，这是平台扩展，由下方自定义 tokenizer 解析。）

/** 解析尺寸+旋转串：{ width, height, rotate }（均为可选字符串；无单位数字保留原样，由下游补 px）。 */
function parseSpec(spec?: string | null): { width?: string; height?: string; rotate?: string } {
  const out: { width?: string; height?: string; rotate?: string } = {}
  if (!spec) return out
  const s = spec.trim()
  const sm = /=\s*([0-9.]+%?)?x([0-9.]+%?)?/.exec(s)
  if (sm) {
    out.width = sm[1] || undefined
    out.height = sm[2] || undefined
  }
  const rm = /(-?\d+(?:\.\d+)?)r/.exec(s)
  if (rm) out.rotate = rm[1]
  return out
}

/** 把尺寸+旋转串转成 img 的 style 片段（不含旋转；旋转由包裹容器处理，避免溢出）。 */
function sizeStyle(spec?: string | null): string {
  const { width, height } = parseSpec(spec)
  if (!width && !height) return ''
  const unit = (v?: string) => (v ? (/^[0-9.]+$/.test(v) ? `${v}px` : v) : '')
  let style = 'max-width:100%;'
  const ww = unit(width)
  const hh = unit(height)
  if (ww) style += `width:${ww};`
  if (hh) style += `height:${hh};`
  return style
}

/** 统一构造 img 标签（含尺寸/懒加载；alt 为 URL 时外层包链接）。
 * 有旋转时用 `<span class="md-img-rot">` 包裹（尺寸/占位由渲染后增强计算，防旋转溢出）。 */
function buildImgTag(href: string, text: string, title: string | null | undefined, sizeSpec?: string | null): string {
  const src = escapeHtml(href ?? '')
  const alt = escapeHtml(text ?? '')
  const tt = title ? ` title="${escapeHtml(title)}"` : ''
  const { rotate } = parseSpec(sizeSpec)
  const style = sizeStyle(sizeSpec) || 'max-width:100%'
  let imgTag = `<img src="${src}" alt="${alt}"${tt} loading="lazy" style="${style}">`
  // 旋转：包裹容器承载旋转（渲染后由 enhance 计算占位，防溢出）；容器带 data-rot 供增强识别
  if (rotate !== undefined) {
    imgTag = `<span class="md-img-rot" data-rot="${escapeHtml(rotate)}">${imgTag}</span>`
  }
  // #9 兼容：若 alt 文本本身是 URL（用户常见的「图片当链接」写法 ![](url)），
  // 则把图片包成超链接，使图片可点击跳转。
  const rawAlt = (text ?? '').trim()
  if (/^https?:\/\//i.test(rawAlt)) {
    return `<a href="${escapeHtml(rawAlt)}" class="md-ext-link" target="_blank" rel="noopener noreferrer">${imgTag}</a>`
  }
  return imgTag
}

marked.use({
  extensions: [
    {
      name: 'luoguImage',
      level: 'inline',
      start(src: string) {
        return src.indexOf('![')
      },
      tokenizer(src: string) {
        // ![alt](url =WxH Nr) ；url 可带 <> 包裹；尺寸段（=WxH）与旋转段（Nr）均可选，至少一个。
        const m = /^!\[([^\]]*)\]\(\s*(<[^>]*>|[^\s)]+)((?:\s+(?:=-?[0-9.%]*x[0-9.%]*|-?[0-9.]+r))*)\s*\)/.exec(src)
        if (!m) return undefined
        let url = m[2]
        if (url.startsWith('<') && url.endsWith('>')) url = url.slice(1, -1)
        const sizeSpec = (m[3] || '').trim()
        if (!sizeSpec) return undefined // 无尺寸/旋转 → 交给默认 image 渲染器
        return { type: 'luoguImage', raw: m[0], text: m[1], href: url, title: undefined, sizeSpec }
      },
      renderer(token: Tokens.Generic) {
        const t = token as unknown as { href?: string; text?: string; title?: string; sizeSpec?: string }
        return buildImgTag(t.href ?? '', t.text ?? '', t.title, t.sizeSpec)
      },
    },
  ],
  renderer: {
    image({ href, title, text }) {
      return buildImgTag(href ?? '', text ?? '', title)
    },
  },
})

// ===== 样例输入/输出并排相关 =====

/** 单块可并排的最大「最长行」视觉宽度（半角字符数，中文按 2 计） */
const SAMPLE_MAX_LINE = 60
/** 单块可并排的最大行数 */
const SAMPLE_MAX_ROWS = 16

/** 判断是否「宽字符」（CJK 全角等，占 2 个半角宽度） */
function isWideChar(cp: number): boolean {
  return (
    cp >= 0x1100 &&
    (cp <= 0x115f ||
      cp === 0x2329 ||
      cp === 0x232a ||
      (cp >= 0x2e80 && cp <= 0xa4cf && cp !== 0x303f) ||
      (cp >= 0xac00 && cp <= 0xd7a3) ||
      (cp >= 0xf900 && cp <= 0xfaff) ||
      (cp >= 0xfe30 && cp <= 0xfe6f) ||
      (cp >= 0xff00 && cp <= 0xff60) ||
      (cp >= 0xffe0 && cp <= 0xffe6) ||
      (cp >= 0x20000 && cp <= 0x3fffd))
  )
}

/** 字符串视觉宽度（半角计 1，全角/宽字符计 2） */
function visualWidth(s: string): number {
  let w = 0
  for (const ch of s) {
    const cp = ch.codePointAt(0) ?? 0
    w += isWideChar(cp) ? 2 : 1
  }
  return w
}

/** 代码内容统计：行数 + 最长行的视觉宽度 */
function sampleStats(text: string): { rows: number; maxW: number } {
  const body = text.replace(/\n+$/, '')
  if (!body) return { rows: 0, maxW: 0 }
  const lines = body.split('\n')
  let maxW = 0
  for (const l of lines) maxW = Math.max(maxW, visualWidth(l.replace(/\s+$/, '')))
  return { rows: lines.length, maxW }
}

/** 判定标题/列头文本（样例、输入、输出、sample、input、output…） */
const SAMPLE_HEAD_RE = /样例|示例|样本|输入|输出|input|output|sample|example/i

/** 找到紧邻代码块之前的「样例输入/输出」标题元素（h1-h6 或匹配的 p） */
function findSampleHead(block: HTMLElement): HTMLElement | null {
  const prev = block.previousElementSibling as HTMLElement | null
  if (!prev) return null
  if (prev.classList.contains('md-codeblock')) return null
  const tag = prev.tagName
  if (!/^H[1-6]$/.test(tag) && tag !== 'P') return null
  const text = (prev.textContent ?? '').trim()
  if (!text) return null
  if (!SAMPLE_HEAD_RE.test(text)) return null
  if (/^H[1-6]$/.test(tag)) {
    // 标题：允许较长（如「样例输入 #1」），但拒绝显然是正文的句子
    if (text.length > 80) return null
    if (/[。！？；]/.test(text)) return null
    return prev
  }
  // 段落 <P>：必须是「短标签」形态才认作样例列头，
  // 避免把「输出一行，该行包含一个浮点数…」这类正文段（含“输出”字样）误判为列头。
  if (text.length > 20) return null
  if (/[。！？；，、：]/.test(text)) return null
  // 必须整体是“样例/输入/输出/示例/样本/input/output/sample/example”+可选编号，而非含这些词的句子
  if (!/^\s*(样例|示例|样本)?\s*(输入|输出)\s*(格式)?\s*([#＃号第]?\s*\d+)?\s*$/.test(text) &&
      !/^\s*(input|output|sample|example)\s*\d*\s*$/i.test(text)) {
    return null
  }
  return prev
}

/** 取文档中最早出现的元素 */
function earliest(nodes: HTMLElement[]): HTMLElement | null {
  let cur: HTMLElement | null = null
  for (const n of nodes) {
    if (!n) continue
    if (!cur) {
      cur = n
      continue
    }
    // DOCUMENT_POSITION_PRECEDING(2)：n 在 cur 之前
    if (cur.compareDocumentPosition(n) & Node.DOCUMENT_POSITION_PRECEDING) cur = n
  }
  return cur
}

/**
 * 样例配对后处理：把长度合适的 input/output 对并排，其余保持堆叠。
 * 全程 try/catch + 结构校验，任何异常都优雅回退，绝不破坏渲染。
 */
function layoutSamplePairs() {
  const el = root.value
  if (!el) return
  try {
    // 去重：若样例代码块前面已有题面自带的「样例输入/输出」标题（非自动生成的），
    // 则移除自动补的 .md-sample-label，避免重复显示。
    const autoLabels = Array.from(
      el.querySelectorAll<HTMLElement>('p.md-sample-label'),
    )
    for (const lab of autoLabels) {
      const next = lab.nextElementSibling as HTMLElement | null
      if (next && next.classList.contains('md-codeblock--sample')) {
        const prev = lab.previousElementSibling as HTMLElement | null
        // prev 若是题面自带的标题（h1-h6 或匹配的 p）→ 已有标题，移除自动的
        const hasRealHead =
          prev &&
          (/^H[1-6]$/.test(prev.tagName) || prev.tagName === 'P') &&
          !prev.classList.contains('md-sample-label') &&
          SAMPLE_HEAD_RE.test((prev.textContent ?? '').trim())
        if (hasRealHead) lab.remove()
      } else {
        lab.remove() // 后面不是样例块（异常），移除
      }
    }

    const samples = Array.from(
      el.querySelectorAll<HTMLElement>('.md-codeblock--sample'),
    )
    if (samples.length < 2) return

    // 按 data-sample-index 分组
    const groups = new Map<string, HTMLElement[]>()
    for (const b of samples) {
      const idx = b.dataset.sampleIndex ?? '1'
      const arr = groups.get(idx) ?? []
      arr.push(b)
      groups.set(idx, arr)
    }

    for (const arr of groups.values()) {
      if (arr.length !== 2) continue
      const inputBlock = arr.find((b) => b.dataset.sampleKind === 'input')
      const outputBlock = arr.find((b) => b.dataset.sampleKind === 'output')
      if (!inputBlock || !outputBlock) continue
      if (
        inputBlock.dataset.samplePaired === '1' ||
        outputBlock.dataset.samplePaired === '1'
      )
        continue
      if (inputBlock.parentElement !== outputBlock.parentElement) continue

      // 按文档顺序确定前后两块（正常 input 在前，也兼容写反的情况）
      const inputFirst =
        !!(inputBlock.compareDocumentPosition(outputBlock) &
        Node.DOCUMENT_POSITION_FOLLOWING)
      const first = inputFirst ? inputBlock : outputBlock
      const second = inputFirst ? outputBlock : inputBlock

      // 结构校验：两块之间只允许夹一个「后一块的标题」元素
      const between: Element[] = []
      let n: Element | null = first.nextElementSibling
      while (n && n !== second) {
        between.push(n)
        n = n.nextElementSibling
      }
      if (!n) continue // 两块不同级/不在同一父链，放弃
      const secondHead = findSampleHead(second)
      if (between.length > 1) continue
      if (between.length === 1 && between[0] !== secondHead) continue
      const inputHead = findSampleHead(inputBlock)
      const outputHead = findSampleHead(outputBlock)
      const inText = inputBlock.querySelector('code')?.textContent ?? ''
      const outText = outputBlock.querySelector('code')?.textContent ?? ''
      const a = sampleStats(inText)
      const b = sampleStats(outText)
      if (
        a.maxW > SAMPLE_MAX_LINE ||
        b.maxW > SAMPLE_MAX_LINE ||
        a.rows > SAMPLE_MAX_ROWS ||
        b.rows > SAMPLE_MAX_ROWS
      ) {
        continue // 超宽/超长 → 保持上下堆叠
      }

      const anchor = earliest(
        [inputHead, outputHead, inputBlock, outputBlock].filter(
          (x): x is HTMLElement => !!x,
        ),
      )
      const parent = anchor?.parentElement
      if (!anchor || !parent) continue

      const idx = inputBlock.dataset.sampleIndex ?? '1'

      // 组装并排布局
      const pair = document.createElement('div')
      pair.className = 'md-sample-pair'
      pair.dataset.sampleIndex = idx

      const colIn = document.createElement('div')
      colIn.className = 'md-sample-col'
      const colOut = document.createElement('div')
      colOut.className = 'md-sample-col'

      // 先插入空的并排容器到 anchor 之前；再搬入列头与代码块。
      // （必须「先插入再搬家」：若先把代码块 append 进列，它们会脱离原父节点，
      //  此时再以它们／其原位置作 anchor 调 insertBefore 会抛 NotFoundError，
      //  导致代码块被搬进未挂载的容器而丢失。）
      parent.insertBefore(pair, anchor)
      colIn.appendChild(makeColHead(inputHead, `样例输入 #${idx}`))
      colOut.appendChild(makeColHead(outputHead, `样例输出 #${idx}`))
      pair.appendChild(colIn)
      pair.appendChild(colOut)
      colIn.appendChild(inputBlock)
      colOut.appendChild(outputBlock)

      inputHead?.remove()
      outputHead?.remove()

      inputBlock.dataset.samplePaired = '1'
      outputBlock.dataset.samplePaired = '1'
    }
  } catch {
    // 任何异常都忽略，保持原始渲染
  }
}

/** 生成列头：优先复用原标题文本，否则用默认标签 */
function makeColHead(headEl: HTMLElement | null, fallback: string): HTMLElement {
  const d = document.createElement('div')
  d.className = 'md-sample-colhead'
  const t = (headEl?.textContent ?? '').trim()
  d.textContent = t && t.length <= 60 ? t : fallback
  return d
}

const props = defineProps<{
  content?: string | null
  antiAiHint?: string | null
  aiReply?: boolean
  /**
   * 私信消息 id（2026-10-27）。传入时把气泡内的图片地址改写为
   * `/api/my-files/pm-file/{id}?messageId=`，让收件人也能看到对方发的图。
   */
  pmMessageId?: number | null
}>()

const emit = defineEmits<{
  /** 点击「自测」：把该样例输入代码块的文本内容抛给父组件 */
  (e: 'run-sample', input: string): void
}>()

// Keep code untouched when repairing formatting commonly emitted by chat models.
function normalizeAiReply(content: string): string {
  const syntax = /^( {0,3})(`{3,}|~{3,})[^\n]*(?:\n[\s\S]*?)?(?:^ {0,3}\2[`~]*[ \t]*(?=\n|$)|(?![\s\S]))|(`+)[^\n]*?\3(?!`)|^( {0,3}#{1,6})(?=[^#\s])|\\\[([\s\S]*?)\\\]|\\\(([^\n]*?)\\\)/gm
  return content.replace(syntax, (match, _indent, _fence, _inlineCode, heading, display, inline) => {
    if (heading) return heading + ' '
    if (display !== undefined) return '\n\n$$\n' + display.trim() + '\n$$\n\n'
    if (inline !== undefined) return '$' + inline.trim() + '$'
    return match
  })
}

const html = computed(() => {
  const md = props.antiAiHint ? injectAntiAiHint(props.content ?? '', props.antiAiHint) : (props.content ?? '')
  if (!md) return ''
  const source = fixCjkEmphasis(props.aiReply ? normalizeAiReply(md) : md)
  const raw = marked.parse(source, { async: false, breaks: !!props.aiReply }) as string
  return DOMPurify.sanitize(raw, { ADD_TAGS: ['math'], ADD_ATTR: ['xmlns', 'class', 'style', 'target', 'rel'] })
})

const root = ref<HTMLDivElement | null>(null)

/**
 * 父组件是否监听了 run-sample。
 * defineEmits 声明的监听器不会进入 attrs，故从 vnode.props 上取（静态成立）。
 */
const hasRunHandler = computed(
  () => !!getCurrentInstance()?.vnode.props?.onRunSample,
)

/** 剪贴板复制（clipboard API 不可用时降级到 textarea） */
async function copyText(text: string) {
  if (!text) return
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
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择内容复制')
  }
}

/**
 * 增强：给每个代码块右上角注入按钮组。
 * - 复制：全部代码块
 * - 自测：仅样例输入块，且父组件监听了 run-sample
 * 只处理一次（data-enhanced 标记），内容变化后 v-html 重建 DOM 会重新增强。
 */
function enhance() {
  const el = root.value
  if (!el) return
  el.querySelectorAll<HTMLElement>('.md-codeblock').forEach((block) => {
    if (block.dataset.enhanced === '1') return
    block.dataset.enhanced = '1'

    const tools = document.createElement('div')
    tools.className = 'md-codeblock-tools'

    // 自测按钮在左（仅样例输入块）
    if (block.dataset.sampleKind === 'input' && hasRunHandler.value) {
      const runBtn = document.createElement('button')
      runBtn.type = 'button'
      runBtn.className = 'md-code-btn md-code-btn--run'
      runBtn.title = '用这段输入自测当前代码'
      runBtn.textContent = '自测'
      tools.appendChild(runBtn)
    }

    // 复制按钮在右
    const copyBtn = document.createElement('button')
    copyBtn.type = 'button'
    copyBtn.className = 'md-code-btn md-code-btn--copy'
    copyBtn.title = '复制代码'
    copyBtn.textContent = '复制'
    tools.appendChild(copyBtn)

    block.appendChild(tools)
  })
}

/** 事件委托：按钮是运行时注入的，统一在容器上处理点击 */
function onRootClick(e: MouseEvent) {
  const target = e.target as HTMLElement | null
  if (!target) return

  // 外链警告：点击站外链接（非同域 http(s)）先确认，防误点钓鱼/不良网站
  const anchor = target.closest('a') as HTMLAnchorElement | null
  if (anchor && anchor.href && anchor.classList.contains('md-ext-link')) {
    e.preventDefault()
    openExtLink(anchor.href)
    return
  }

  // 站内附件（/api/files/{id}）点击 → 弹窗预览，不再整页跳走
  if (anchor && anchor.classList.contains('md-file-link')) {
    e.preventDefault()
    e.stopPropagation()
    void openStationFile(anchor.getAttribute('data-file-id') || '')
    return
  }

  const block = target.closest<HTMLElement>('.md-codeblock')
  if (!block) return
  const text = block.querySelector('code')?.textContent ?? ''
  if (target.closest('.md-code-btn--copy')) {
    void copyText(text)
    return
  }
  if (target.closest('.md-code-btn--run')) {
    emit('run-sample', text)
  }
}

const linkPreviewVisible = ref(false)
const linkPreviewFile = ref<PreviewFile | null>(null)

/** 取站内附件字节（/api/files 匿名可读，无需鉴权头）。
 * 注意：file.publicRead 关闭时接口需登录，而 <img> 带不了 Authorization 头 →
 * 用 JWT 的 <img> 专用参数 token 取，两种情况都能拿到。 */
async function stationFileBlob(id: number): Promise<Blob> {
  const tk = localStorage.getItem('ojtime_token') || ''
  const qs = tk ? `?token=${encodeURIComponent(tk)}` : ''
  const res = await fetch(`/api/files/${id}${qs}`, { credentials: 'same-origin' })
  if (!res.ok) throw new Error(`HTTP ${res.status}`)
  return await res.blob()
}

/** 由 MIME 反推扩展名（pdf / 图片 / 文本 / office 才能进弹窗对应分支） */
function extFromMime(mime: string): string {
  const sub = (mime || '').toLowerCase().split(';')[0]!.split('/')[1]?.trim() || ''
  const map: Record<string, string> = {
    jpeg: 'jpg', plain: 'txt', 'vnd.openxmlformats-officedocument.wordprocessingml.document': 'docx',
    'vnd.openxmlformats-officedocument.spreadsheetml.sheet': 'xlsx',
    'vnd.ms-excel': 'xls',
    'vnd.openxmlformats-officedocument.presentationml.presentation': 'pptx',
    'x-c': 'c', 'x-c++src': 'cpp', 'x-java-source': 'java', 'x-python': 'py',
    'x-sh': 'sh', 'x-httpd-php': 'php', json: 'json', xml: 'xml', html: 'html',
  }
  return map[sub] ?? sub
}

/** 点击正文里的站内附件链接：推导文件名/扩展名后弹窗预览（不整页跳走） */
async function openStationFile(rawId: string) {
  const id = Number(rawId)
  if (!id) return
  let ext = ''
  try {
    // 后端固定 Content-Disposition: inline 且不带文件名 → 只能从实际取回的字节反推扩展名
    ext = extFromMime((await stationFileBlob(id)).type)
  } catch {
    /* 取不到扩展名 → 弹窗给「不支持在线预览，请下载」 */
  }
  linkPreviewFile.value = { id, fileName: `附件-${id}${ext ? '.' + ext : ''}`, ext }
  linkPreviewVisible.value = true
}

/** 点击站外链接：弹确认后新窗口打开 */
function openExtLink(url: string) {
  let host = url
  try {
    host = new URL(url).host
  } catch {
    /* 保底 */
  }
  void ElMessageBox.confirm(
    `即将离开 OJTime，前往外部网站：${host}。请注意辨别网站真伪，确定继续吗？`,
    '外部链接提示',
    { type: 'warning', confirmButtonText: '继续访问', cancelButtonText: '取消' },
  )
    .then(() => {
      window.open(url, '_blank', 'noopener,noreferrer')
    })
    .catch(() => {
      /* 取消 */
    })
}

/**
 * 表格单元格纵向合并（洛谷同款扩展）：
 * 数据单元格内容为 `^` 时，表示「与同列上一行单元格合并」，
 * 渲染时把该格并入上一行同列格（上一行该格 rowspan+1），并移除 `^` 格。
 *
 * 仅处理 <tbody> 内数据行；表头不处理。
 * 算法：逐行把“实际单元格”铺到逻辑列网格上（考虑已有 rowspan/colspan），
 * 遇到 ^ 格时，找到“上一行同一逻辑列”所对应的单元格（沿网格向上回溯），合并。
 */
function mergeTableCells() {
  const el = root.value
  if (!el) return
  el.querySelectorAll<HTMLTableElement>('table').forEach((table) => {
    for (const tbody of Array.from(table.tBodies)) {
      const rows = Array.from(tbody.rows)
      if (rows.length < 2) continue

      // grid 记录：grid[r][c] = 覆盖 (r,c) 的实际单元格（含跨行跨列）。
      const grid: (HTMLTableCellElement | null)[][] = []

      // 第一遍：铺网格
      for (let r = 0; r < rows.length; r++) {
        grid[r] = grid[r] || []
        let col = 0
        for (const cell of Array.from(rows[r].cells)) {
          // 跳过被上方 rowspan 占据的逻辑列
          while (grid[r][col]) col++
          const cs = Number(cell.getAttribute('colspan') || '1')
          const rs = Number(cell.getAttribute('rowspan') || '1')
          for (let dr = 0; dr < rs; dr++) {
            const rr = r + dr
            grid[rr] = grid[rr] || []
            for (let dc = 0; dc < cs; dc++) grid[rr][col + dc] = cell
          }
          col += cs
        }
      }

      // 第二遍：处理 ^ 合并（自下而上不影响坐标：按行序处理，需找“上一行同列”单元格）
      // 先收集每个 ^ 格及其逻辑列（用铺设时的列坐标）
      const merges: { cell: HTMLTableCellElement; r: number; c: number }[] = []
      for (let r = 0; r < rows.length; r++) {
        for (const cell of Array.from(rows[r].cells)) {
          if (!isMergeMarker((cell.textContent || '').trim())) continue
          // 找回它在 grid 中的逻辑列：取它在 grid[r] 中出现的第一个 c
          const c = (grid[r] || []).indexOf(cell)
          if (c >= 0) merges.push({ cell, r, c })
        }
      }

      for (const { cell, r, c } of merges) {
        if (r === 0) continue
        // 向上找最近的非 ^ 目标单元格（通常就是上一行同列；若上一行也合并了则继续向上）
        let target: HTMLTableCellElement | null = null
        for (let rr = r - 1; rr >= 0; rr--) {
          const t = grid[rr]?.[c] || null
          if (t && !isMergeMarker((t.textContent || '').trim())) {
            target = t
            break
          }
        }
        if (!target) continue
        const spanUp = Number(target.getAttribute('rowspan') || '1')
        const spanSelf = Number(cell.getAttribute('rowspan') || '1')
        target.setAttribute('rowspan', String(spanUp + spanSelf))
        // 移除 ^ 格（其逻辑列位置已由 target 的 rowspan 接管）
        cell.remove()
      }
    }
  })
}

/** 单元格内容是否为合并标记（^ 或全角＾） */
function isMergeMarker(text: string): boolean {
  return text === '^' || text === '＾'
}

/** 渲染后处理：私信图片改写 → 注入按钮 → 表格合并 → 样例并排 → 标记站外链接 → 旋转图片占位修正。 */
function process() {
  rewritePmImages()
  enhance()
  mergeTableCells()
  layoutSamplePairs()
  markExternalLinks()
  fixRotatedImages()
}

/**
 * 旋转图片占位修正：`transform:rotate` 不改变布局占位框，旋转后图片会溢出/重叠。
 * 做法：外层 `.md-img-rot` 容器设为 inline-block 且尺寸 = 旋转后的实际包围盒，
 * 内部 img 绝对定位居中 + transform 旋转；这样占位框与视觉尺寸一致，不再跑出范围。
 * 90/180/270° 时包围盒为交换后的 W×H；其他角度用包围盒公式 |w·cos|+|h·sin| 等。
 * 图片未加载完成（natural size 未知 / 宽度为 0）时，等 load 事件后再算。
 */
function fixRotatedImages() {
  const el = root.value
  if (!el) return
  el.querySelectorAll<HTMLElement>('.md-img-rot').forEach((wrap) => {
    const img = wrap.querySelector('img')
    if (!img) return
    const apply = () => {
      const deg = Number(wrap.dataset.rot || '0')
      const w = img.offsetWidth
      const h = img.offsetHeight
      if (!w || !h) return
      const rad = (Math.abs(deg) % 360) * (Math.PI / 180)
      const cos = Math.abs(Math.cos(rad))
      const sin = Math.abs(Math.sin(rad))
      const bw = w * cos + h * sin // 旋转后包围盒宽
      const bh = w * sin + h * cos // 旋转后包围盒高
      wrap.style.display = 'inline-block'
      wrap.style.width = `${bw}px`
      wrap.style.height = `${bh}px`
      wrap.style.position = 'relative'
      wrap.style.verticalAlign = 'middle'
      // 冻结测得的像素尺寸（避免百分比在绝对定位后重新解析基准）
      img.style.width = `${w}px`
      img.style.height = `${h}px`
      img.style.maxWidth = 'none'
      img.style.position = 'absolute'
      img.style.left = `${(bw - w) / 2}px`
      img.style.top = `${(bh - h) / 2}px`
      img.style.transform = `rotate(${deg}deg)`
      img.style.transformOrigin = 'center center'
    }
    if (img.complete && img.naturalWidth) {
      apply()
    } else {
      img.addEventListener('load', apply, { once: true })
    }
  })
}

/**
 * 私信内图片改写（2026-10-27）：气泡里的 `/api/my-files/{id}`、`/api/files/{id}` 默认
 * 不对收件人开放，改写成带 messageId 的放宽接口，保证双方都能看到图片。
 */
function rewritePmImages() {
  const mid = props.pmMessageId
  if (!mid) return
  const el = root.value
  if (!el) return
  el.querySelectorAll<HTMLImageElement>('img[src]').forEach((img) => {
    const raw = img.getAttribute('src') ?? ''
    let path = raw
    try {
      const u = new URL(raw, window.location.origin)
      path = u.pathname
    } catch {
      /* 相对地址原样用 */
    }
    // 兼容三种旧写法：/api/files/N、/api/my-files/N、api/files/N（早期消息没写前导斜杠）
    const mm = /^\/?api\/(my-files|files)\/(\d+)\/?$/.exec(path)
    if (!mm) return
    const base = mm[1] === 'my-files' ? '/api/my-files' : '/api/my-files/pm-file'
    // <img src> 是浏览器原生请求，带不了 Authorization 头，必须把 JWT 摆在 URL 参数里
    const tk = localStorage.getItem('ojtime_token') ?? ''
    img.setAttribute('src', `${base}/${mm[2]}?messageId=${mid}&token=${encodeURIComponent(tk)}`)
  })
}

watch(
  () => props.pmMessageId,
  () => {
    void nextTick(process)
  },
)

/** 给所有站外 http(s) 链接打上 md-ext-link（供点击时弹确认）；站内/相对链接保持不变。 */
function markExternalLinks() {
  const el = root.value
  if (!el) return
  const host = window.location.host
  el.querySelectorAll<HTMLAnchorElement>('a[href]').forEach((a) => {
    if (a.classList.contains('md-ext-link') || a.classList.contains('md-file-link')) return
    // 站内附件链接 `/api/files/{id}` → 标记为弹窗预览（避免整页跳走）
    const fm = /^\/?api\/files\/(\d+)\/?$/.exec(a.getAttribute('href') || '')
    if (fm) {
      a.classList.add('md-file-link')
      a.setAttribute('data-file-id', fm[1]!)
      a.setAttribute('href', 'javascript:void(0)')
      return
    }
    let ext = false
    try {
      const u = new URL(a.getAttribute('href') ?? '', window.location.href)
      ext = (u.protocol === 'http:' || u.protocol === 'https:') && u.host !== host
    } catch {
      ext = false
    }
    if (ext) {
      a.classList.add('md-ext-link')
      a.setAttribute('target', '_blank')
      a.setAttribute('rel', 'noopener noreferrer')
    }
  })
}

watch(html, () => {
  void nextTick(process)
})

onMounted(process)
</script>

<template>
  <div ref="root" class="markdown-body" v-html="html" @click="onRootClick"></div>
  <FilePreviewDialog
    v-model="linkPreviewVisible"
    :file="linkPreviewFile"
    :blob-loader="stationFileBlob"
  />
</template>

<style>
.markdown-body {
  tab-size: 4;
  -moz-tab-size: 4;
  line-height: 1.7;
  color: var(--oj-text);
  font-size: 16px;
  word-break: break-word;
}

.markdown-body h1,
.markdown-body h2,
.markdown-body h3,
.markdown-body h4 {
  margin: 1em 0 0.6em;
  font-weight: 600;
  line-height: 1.3;
  font-family: var(--oj-font-serif);
  color: var(--oj-text);
}

.markdown-body h1 {
  font-size: 1.6em;
  border-bottom: 1px solid var(--oj-border);
  padding-bottom: 0.3em;
}

.markdown-body h2 {
  font-size: 1.35em;
  border-bottom: 1px solid var(--oj-border);
  padding-bottom: 0.3em;
}

.markdown-body h3 {
  font-size: 1.15em;
}

.markdown-body p {
  margin: 0.7em 0;
}

.markdown-body pre {
  background: var(--el-fill-color-light);
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  padding: 12px;
  overflow: auto;
}

.markdown-body code {
  font-family: var(--oj-font-mono);
  font-size: 13px;
  background: var(--el-fill-color);
  padding: 2px 5px;
  border-radius: 2px;
  color: var(--oj-accent);
  /* 关闭编程连字：`!=` / `>=` / `->` 保持原样，不被合成为 ≠ / ≥ / → */
  font-variant-ligatures: none;
  font-feature-settings: 'calt' 0, 'liga' 0, 'clig' 0, 'dlig' 0;
}

.markdown-body pre code {
  background: transparent;
  padding: 0;
  color: var(--oj-text);
}

/* 代码块高亮后的正文与 token 配色见 assets/hljs-theme.css（随明暗主题切换） */
.markdown-body pre code.hljs {
  color: var(--oj-hl-fg);
}

/* ===== 代码块容器 + 悬浮按钮组 ===== */
.markdown-body .md-codeblock {
  position: relative;
  margin: 0.8em 0;
}

/* ===== 样例输入/输出并排 ===== */
.markdown-body .md-sample-pair {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  margin: 0.8em 0;
}

.markdown-body .md-sample-col {
  flex: 1 1 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.markdown-body .md-sample-colhead {
  margin: 0 0 4px;
  font-family: var(--oj-font-serif);
  font-size: 13px;
  font-weight: 600;
  color: var(--oj-text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* 自动补的「样例输入 #N / 样例输出 #N」标题（题面只写 ```inputN 时渲染） */
.markdown-body p.md-sample-label {
  margin: 0.9em 0 4px;
  font-family: var(--oj-font-serif);
  font-size: 13px;
  font-weight: 600;
  color: var(--oj-text-secondary);
}

/* 并排时容器接管外边距 */
.markdown-body .md-sample-col > .md-codeblock {
  margin: 0;
}

/* 窄屏：回退为上下堆叠 */
@media (max-width: 767.98px) {
  .markdown-body .md-sample-pair {
    display: block;
  }
  .markdown-body .md-sample-col + .md-sample-col {
    margin-top: 0.8em;
  }
}

/* 容器接管外边距，避免 pre 自带 margin 叠出过大间距 */
.markdown-body .md-codeblock > pre {
  margin: 0;
}

/* 样例输入/输出块：左侧竖线区分为「样例」 */
.markdown-body .md-codeblock--sample > pre {
  border-left: 3px solid var(--oj-border-strong);
}

.markdown-body .md-codeblock-tools {
  position: absolute;
  top: 6px;
  right: 8px;
  z-index: 2;
  display: flex;
  gap: 6px;
  opacity: 0;
  transition: opacity 0.15s ease;
  /* 悬浮按钮条自带底色，避免与代码重叠时看不清 */
  padding: 2px;
  border-radius: 4px;
  background: color-mix(in srgb, var(--oj-card-bg) 88%, transparent);
  backdrop-filter: blur(2px);
}

/* 鼠标悬浮 / 键盘聚焦时显示；触屏设备常显 */
.markdown-body .md-codeblock:hover .md-codeblock-tools,
.markdown-body .md-codeblock:focus-within .md-codeblock-tools {
  opacity: 1;
}

@media (hover: none) {
  .markdown-body .md-codeblock-tools {
    opacity: 1;
  }
}

.markdown-body .md-code-btn {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 9px;
  font-family: var(--oj-font-sans);
  font-size: 12px;
  line-height: 1;
  color: var(--oj-text-secondary);
  background: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  cursor: pointer;
  transition: color 0.15s ease, border-color 0.15s ease, background-color 0.15s ease;
}

.markdown-body .md-code-btn:hover {
  color: var(--oj-accent);
  border-color: var(--oj-accent);
}

.markdown-body .md-code-btn:active {
  background: var(--el-fill-color);
}

.markdown-body .md-code-btn--run {
  color: var(--oj-accent);
  border-color: var(--oj-border-strong);
}

.markdown-body ul,
.markdown-body ol {
  padding-left: 1.6em;
  margin: 0.6em 0;
}

.markdown-body blockquote {
  margin: 0.8em 0;
  padding: 0.2em 1em;
  color: var(--oj-text-secondary);
  border-left: 3px solid var(--oj-border-strong);
}

.markdown-body table {
  border-collapse: collapse;
  margin: 0.8em 0;
}

.markdown-body table th,
.markdown-body table td {
  border: 1px solid var(--oj-border);
  padding: 6px 12px;
}

.markdown-body table th {
  background: var(--el-fill-color-light);
}

.markdown-body img {
  max-width: 100%;
}

/* 旋转图片容器：占位由渲染后增强计算（见 fixRotatedImages），防旋转溢出 */
.markdown-body .md-img-rot {
  line-height: 0;
}
.markdown-body .md-img-rot > img {
  display: block;
}

.markdown-body a {
  color: var(--oj-accent);
}

/* 站内附件链接：点击弹窗预览，游标提示可点 */
.markdown-body a.md-file-link {
  cursor: pointer;
}

.markdown-body .oj-ai-hint {
  display: block;
  margin: 0;
  padding: 0;
  width: 1px;
  height: 1px;
  overflow: hidden;
  font-size: 1px;
  line-height: 1px;
  color: transparent;
  opacity: 0.01;
  user-select: text;
  -webkit-user-select: text;
  pointer-events: none;
  word-break: break-all;
}
</style>
