/**
 * 修复「粗体/斜体定界符紧贴中文标点」导致的不生效问题。
 *
 * 背景（CommonMark flanking 规则）：`**第 $1$ 秒（含第 $t$ 秒）**中` 这种写法里，
 * 结束符前是标点 `）`、后面紧跟汉字 `中`，按规则它既不是左向也不是右向定界符，
 * 于是 `**` 原样输出、不会加粗（题面 T0369 就是这个）。开头的
 * `**（重要）**说明`（定界符后紧跟标点、前是汉字）同理。
 *
 * 做法：只在「确实无法开/关」的定界符**内侧**补一个零宽空格 U+200B
 * （不可见），让定界符满足 flanking 条件；正常写法一个字都不改。
 * 围栏代码块与行内代码里的内容不处理。
 */

const ZWSP = '\u200b'
const PUNCT = /[\p{P}\p{S}]/u
const SPACE = /\s/

/** 逐个定界符（* / _ 连续 1~3 个）判断是否需要补零宽空格。 */
function fixDelims(segment: string): string {
  let out = ''
  let i = 0
  while (i < segment.length) {
    const ch = segment[i]
    if (ch !== '*' && ch !== '_') {
      out += ch
      i++
      continue
    }
    let j = i
    while (j < segment.length && segment[j] === ch) j++
    const run = segment.slice(i, j)
    const prev = i > 0 ? segment[i - 1] : ''
    const next = j < segment.length ? segment[j] : ''
    // 只看 1~3 个、两侧都不是空白的定界符；其余（如 ***、行首行尾、空格旁）原样保留
    if (run.length <= 3 && prev !== '' && !SPACE.test(prev) && next !== '' && !SPACE.test(next)) {
      const prevPunct = PUNCT.test(prev)
      const nextPunct = PUNCT.test(next)
      if (nextPunct && !prevPunct) {
        // 后面是标点、前面是普通字符：开不出强调 → 在定界符后补零宽空格
        out += run + ZWSP
      } else if (prevPunct && !nextPunct) {
        // 前面是标点、后面是普通字符：关不上强调 → 在定界符前补零宽空格
        out += ZWSP + run
      } else {
        out += run
      }
    } else {
      out += run
    }
    i = j
  }
  return out
}

/** 一行文本：跳过行内代码后再处理定界符。 */
function fixInline(line: string): string {
  if (!line.includes('*') && !line.includes('_')) return line
  const parts = line.split(/(`+[^`]*`+)/g)
  return parts.map((part, index) => (index % 2 === 1 ? part : fixDelims(part))).join('')
}

/** 整段 Markdown：跳过 ``` / ~~~ 围栏代码块，其余逐行处理。 */
export function fixCjkEmphasis(source: string): string {
  if (!source) return source
  if (!source.includes('*') && !source.includes('_')) return source
  const lines = source.split('\n')
  const out: string[] = []
  let fence: string | null = null
  for (const line of lines) {
    const open = /^\s{0,3}(`{3,}|~{3,})/.exec(line)
    if (open) {
      const marker = open[1]
      if (!fence) {
        fence = marker
      } else if (line.trim().startsWith(fence[0].repeat(fence.length)) && line.trim().replace(/[`~]/g, '') === '') {
        fence = null
      }
      out.push(line)
      continue
    }
    out.push(fence ? line : fixInline(line))
  }
  return out.join('\n')
}
