/**
 * 客观题（objective）前端解析与序列化工具。
 *
 * 控件标记规范（站长定稿，5 种）：
 * - {{ select(n) }}          单选：下一行起的 `- 选项` 列表，答案 = 字母 A/B/C/D
 * - {{ input(n) }}           填空：单行输入，答案 = 字符串（可独立行，也可内嵌在句子里）
 * - {{ multiselect(n) }}     多选：`- 选项` 列表，答案 = 字母数组 ["A","C"]
 * - {{ textarea(n) }}        多行文本，答案 = 字符串（可能含换行）
 * - {{ dropdown(n)[o1,o2] }} 下拉：方括号内选项，答案 = 字符串（可独立行，也可内嵌）
 *
 * 学生答案序列化为 YAML 文本提交（后端 ObjectiveSupport.parseUserAnswer 用 SnakeYAML 解析）。
 * 所有标量一律双引号包裹，避免 YAML 类型推断（yes→布尔、5→数字等）导致判分不一致。
 */

export type ObjectiveControlType = 'select' | 'input' | 'multiselect' | 'textarea' | 'dropdown'

export interface ObjectiveControl {
  /** 题号（控件标记里的 n，原样字符串，如 "1"） */
  key: string
  type: ObjectiveControlType
  /** select/multiselect：`- 选项` 文本；dropdown：方括号内选项 */
  options: string[]
}

export type ObjectiveBlock =
  | { kind: 'markdown'; content: string }
  | { kind: 'control'; control: ObjectiveControl; /** 控件标记前的题目文字（如 `1. 以下哪个是二进制？ `）；无则空串 */ prefix?: string }
  | { kind: 'inline'; parts: InlinePart[] }

export type InlinePart =
  | { kind: 'text'; text: string }
  | { kind: 'control'; control: ObjectiveControl }

/** 学生答案映射：题号 → 单选/填空/下拉/文本为 string，多选为 string[] */
export type ObjectiveAnswers = Record<string, string | string[]>

/** 独立行控件标记：{{ select(16) }}、{{ input(2) }}、{{ dropdown(5)[1,2,3] }}（允许空格） */
const CONTROL_RE =
  /^\s*\{\{\s*(select|input|multiselect|textarea|dropdown)\s*\(\s*(\d+)\s*\)\s*(?:\[\s*([^\]\r\n]*?)\s*\])?\s*\}\}\s*$/

/**
 * 行尾控件标记：`1. 以下哪个是二进制？ {{ select(1) }}`
 * 即标记前带题号/题干文字（Hydro 客观题的标准格式）。
 */
const TRAILING_CONTROL_RE =
  /^([\s\S]*?)\{\{\s*(select|input|multiselect|textarea|dropdown)\s*\(\s*(\d+)\s*\)\s*(?:\[\s*([^\]\r\n]*?)\s*\])?\s*\}\}\s*$/

/** `- 选项` 列表项（兼容 - 与 *） */
const OPTION_RE = /^\s*[-*]\s+(.*)$/

/** 选项序号字母（0→A，超出 26 个退化为数字） */
export function optionLetter(index: number): string {
  if (index >= 0 && index < 26) return String.fromCharCode(65 + index)
  return String(index + 1)
}

/** 解析 dropdown 方括号内选项（支持中英文逗号分隔） */
function parseDropdownOptions(raw: string): string[] {
  return raw
    .split(/[,，]/)
    .map((s) => s.trim())
    .filter((s) => s.length > 0)
}

/** 把一行中内嵌控件（input/dropdown）拆成「文本 + 控件 + 文本…」顺序片段 */
function matchInline(
  line: string,
): { parts: InlinePart[]; controls: ObjectiveControl[] } | null {
  const re =
    /\{\{\s*(input|dropdown)\s*\(\s*(\d+)\s*\)\s*(?:\[\s*([^\]\r\n]*?)\s*\])?\s*\}\}/g
  const parts: InlinePart[] = []
  const controls: ObjectiveControl[] = []
  let last = 0
  let found = false
  let m: RegExpExecArray | null
  while ((m = re.exec(line)) !== null) {
    found = true
    const before = line.slice(last, m.index)
    if (before) parts.push({ kind: 'text', text: before })
    const type = m[1] as ObjectiveControlType
    const key = m[2]
    const options = type === 'dropdown' ? parseDropdownOptions(m[3] ?? '') : []
    const control: ObjectiveControl = { key, type, options }
    controls.push(control)
    parts.push({ kind: 'control', control })
    last = re.lastIndex
  }
  if (!found) return null
  const after = line.slice(last)
  if (after) parts.push({ kind: 'text', text: after })
  return { parts, controls }
}

/**
 * 解析题面 markdown，切成「普通 markdown 段 + 控件段 + 行内控件段」的顺序列表。
 *
 * 规则：
 * - 围栏代码块内的内容不解析控件标记
 * - 独立成行的控件标记（select/input/multiselect/textarea/dropdown）→ control 段；
 *   select/multiselect 标记后连续的 `- 选项` 行作为其选项
 * - 行内夹在文本中的 input/dropdown（如 `输出是：{{ input(2) }}`）→ inline 段
 */
export function parseObjective(content: string): {
  blocks: ObjectiveBlock[]
  controls: ObjectiveControl[]
} {
  const blocks: ObjectiveBlock[] = []
  const controls: ObjectiveControl[] = []
  const lines = (content ?? '').split('\n')
  const md: string[] = []
  let inCode = false

  const flushMd = () => {
    if (md.length) {
      blocks.push({ kind: 'markdown', content: md.join('\n') })
      md.length = 0
    }
  }

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i]

    // 围栏代码块 ```/~~~：成对切换，内部不解析控件标记
    if (/^\s*(```|~~~)/.test(line)) {
      inCode = !inCode
      md.push(line)
      continue
    }
    if (inCode) {
      md.push(line)
      continue
    }

    // 1) 独立成行的控件标记
    const m = line.match(CONTROL_RE)
    if (m) {
      const type = m[1] as ObjectiveControlType
      const key = m[2]
      const options: string[] = []

      if (type === 'dropdown') {
        options.push(...parseDropdownOptions(m[3] ?? ''))
      } else if (type === 'select' || type === 'multiselect') {
        // 消费紧跟其后的 `- 选项` 列表
        while (i + 1 < lines.length) {
          const om = lines[i + 1].match(OPTION_RE)
          if (!om) break
          options.push(om[1].trim())
          i++
        }
      }

      flushMd()
      const control: ObjectiveControl = { key, type, options }
      controls.push(control)
      blocks.push({ kind: 'control', control })
      continue
    }

    // 2) 行尾控件（题号/题干前缀 + {{ ... }}）：Hydro 客观题标准格式。
    //    如 `1. 以下哪个是二进制？ {{ select(1) }}`，其后可跟 `- 选项` 列表。
    const tm = line.match(TRAILING_CONTROL_RE)
    if (tm) {
      const prefix = tm[1]
      const type = tm[2] as ObjectiveControlType
      const key = tm[3]
      const options: string[] = []
      if (type === 'dropdown') {
        options.push(...parseDropdownOptions(tm[4] ?? ''))
      } else if (type === 'select' || type === 'multiselect') {
        while (i + 1 < lines.length) {
          const om = lines[i + 1].match(OPTION_RE)
          if (!om) break
          options.push(om[1].trim())
          i++
        }
      }
      flushMd()
      const control: ObjectiveControl = { key, type, options }
      controls.push(control)
      blocks.push({ kind: 'control', control, prefix })
      continue
    }

    // 3) 行内内嵌控件（仅 input / dropdown，夹在文本里）
    const inline = matchInline(line)
    if (inline) {
      flushMd()
      blocks.push({ kind: 'inline', parts: inline.parts })
      for (const c of inline.controls) controls.push(c)
      continue
    }

    md.push(line)
  }
  flushMd()

  return { blocks, controls }
}

/**
 * 去掉控件标记与 select/multiselect 选项列表，得到纯题面 markdown（供只读展示）。
 */
export function cleanObjectiveMarkdown(content: string): string {
  return parseObjective(content)
    .blocks.map((b) => {
      if (b.kind === 'markdown') return b.content
      // 控件段：保留题干前缀（否则题面文字会丢失）
      if (b.kind === 'control') return b.prefix ?? ''
      return b.parts.filter((p) => p.kind === 'text').map((p) => (p as { text: string }).text).join('')
    })
    .join('\n')
}

/** YAML 双引号字符串转义（保证 SnakeYAML 解析为 String，规避布尔/数字类型推断） */
function yamlQuote(value: string): string {
  return (
    '"' +
    value
      .replace(/\\/g, '\\\\')
      .replace(/"/g, '\\"')
      .replace(/\r/g, '\\r')
      .replace(/\n/g, '\\n')
      .replace(/\t/g, '\\t') +
    '"'
  )
}

/** 把答案映射序列化为后端可解析的 YAML 文本 */
export function serializeAnswers(answers: ObjectiveAnswers): string {
  const lines: string[] = []
  for (const [key, val] of Object.entries(answers)) {
    const k = yamlQuote(key)
    if (Array.isArray(val)) {
      const items = val.map((v) => yamlQuote(String(v)))
      lines.push(`${k}: [${items.join(', ')}]`)
    } else {
      lines.push(`${k}: ${yamlQuote(String(val ?? ''))}`)
    }
  }
  return lines.length ? lines.join('\n') + '\n' : ''
}

/**
 * 按题面标题（# / ## / ### 或加粗小标题）把控件分组，供答题卡分区展示。
 *
 * 返回 [{ title, controls }]；无标题时归入「全部题目」。
 */
export function groupControlsByHeading(
  content: string,
): { title: string; isSub: boolean; controls: ObjectiveControl[] }[] {
  const lines = (content ?? '').split('\n')
  const groups: { title: string; isSub: boolean; controls: ObjectiveControl[] }[] = []
  let currentTitle = ''
  let currentIsSub = false
  let inCode = false

  const push = (ctrl: ObjectiveControl) => {
    if (!currentTitle) currentTitle = '全部题目'
    let g = groups.find((x) => x.title === currentTitle)
    if (!g) {
      g = { title: currentTitle, isSub: currentIsSub, controls: [] }
      groups.push(g)
    }
    g.controls.push(ctrl)
  }

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i]
    if (/^\s*(```|~~~)/.test(line)) {
      inCode = !inCode
      continue
    }
    if (inCode) continue

    // markdown 标题 = 顶级；独立加粗小标题 = 子级
    const h1 = line.match(/^#{1,4}\s+(.*)$/)
    if (h1) {
      currentTitle = h1[1].trim()
      currentIsSub = false
      continue
    }
    const h2 = line.match(/^\*\*(.{0,60}?)\*\*\s*$/)
    if (h2) {
      currentTitle = h2[1].trim()
      currentIsSub = true
      continue
    }

    // 行尾控件（带题干前缀）
    const tm = line.match(TRAILING_CONTROL_RE)
    if (tm) {
      const type = tm[2] as ObjectiveControlType
      const key = tm[3]
      const options: string[] = []
      if (type === 'dropdown') {
        options.push(...parseDropdownOptions(tm[4] ?? ''))
      } else if (type === 'select' || type === 'multiselect') {
        while (i + 1 < lines.length) {
          const om = lines[i + 1].match(OPTION_RE)
          if (!om) break
          options.push(om[1].trim())
          i++
        }
      }
      push({ key, type, options })
      continue
    }
    // 独立行控件
    const m = line.match(CONTROL_RE)
    if (m) {
      const type = m[1] as ObjectiveControlType
      const key = m[2]
      const options: string[] = []
      if (type === 'dropdown') options.push(...parseDropdownOptions(m[3] ?? ''))
      push({ key, type, options })
      continue
    }
  }
  return groups
}

/** 判断某个答案是否为空（未作答） */
export function isAnswerEmpty(val: string | string[] | undefined): boolean {
  if (val === undefined || val === null) return true
  if (Array.isArray(val)) return val.length === 0
  return val.trim() === ''
}

// ---------------------------------------------------------------------------
// 教师编辑用：客观题答案的 YAML 编辑格式（每题一行：`题号: [答案, 分值]`）
// ---------------------------------------------------------------------------

/** 单个题目的答案配置：[答案, 分值]（答案可为字符串或数组） */
export type AnswerEntry = [string | string[], number]

/** 去掉 YAML 双引号包裹并还原转义 */
function yamlUnquote(raw: string): string {
  let s = raw.trim()
  if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) {
    s = s
      .slice(1, -1)
      .replace(/\\"/g, '"')
      .replace(/\\n/g, '\n')
      .replace(/\\r/g, '\r')
      .replace(/\\t/g, '\t')
      .replace(/\\\\/g, '\\')
  } else if (s.length >= 2 && s.startsWith("'") && s.endsWith("'")) {
    s = s.slice(1, -1).replace(/''/g, "'")
  }
  return s
}

/** 把 YAML 编辑文本解析成「题号 → [答案, 分值]」映射。解析失败抛 Error。 */
export function parseAnswerYaml(text: string): Record<string, AnswerEntry> {
  const out: Record<string, AnswerEntry> = {}
  const lines = (text ?? '').split('\n')
  for (let i = 0; i < lines.length; i++) {
    const raw = lines[i]
    const line = raw.trim()
    if (!line || line.startsWith('#')) continue
    // 格式： <key>: [ <答案>, <分值> ]
    const m = line.match(/^("[^"]*"|'[^']*'|\d+)\s*:\s*\[(.*)\]$/)  // eslint-disable-line no-useless-escape
    if (!m) {
      throw new Error(`第 ${i + 1} 行格式错误，应为：题号: [答案, 分值]（例：1: [B, 2]）`)
    }
    const key = m[1].replace(/^["']|["']$/g, '')
    const inner = m[2]

    // 先拆出末位的分值（最后一段未括号包裹的逗号分隔项）
    const parts = splitTopLevel(inner)
    if (parts.length < 2) {
      throw new Error(`第 ${i + 1} 行缺少分值，应为：题号: [答案, 分值]`)
    }
    const scoreRaw = parts[parts.length - 1].trim()
    const score = Number(scoreRaw)
    if (!Number.isFinite(score)) {
      throw new Error(`第 ${i + 1} 行分值不是数字：${scoreRaw}`)
    }
    const ansParts = parts.slice(0, -1)
    let answer: string | string[]
    if (ansParts.length === 1) {
      answer = yamlUnquote(ansParts[0])
    } else {
      answer = ansParts.map((p) => yamlUnquote(p))
    }
    if (Array.isArray(answer) && answer.length === 0) {
      throw new Error(`第 ${i + 1} 行答案不能为空`)
    }
    if (typeof answer === 'string' && answer === '') {
      throw new Error(`第 ${i + 1} 行答案不能为空`)
    }
    out[key] = [answer, score]
  }
  return out
}

/** 按顶层逗号拆分（忽略 [] 与引号内的逗号） */
function splitTopLevel(s: string): string[] {
  const parts: string[] = []
  let depth = 0
  let quote: string | null = null
  let cur = ''
  for (let i = 0; i < s.length; i++) {
    const ch = s[i]
    if (quote) {
      cur += ch
      if (ch === quote && s[i - 1] !== '\\') quote = null
      continue
    }
    if (ch === '"' || ch === "'") {
      quote = ch
      cur += ch
      continue
    }
    if (ch === '[' || ch === '{') {
      depth++
      cur += ch
      continue
    }
    if (ch === ']' || ch === '}') {
      depth--
      cur += ch
      continue
    }
    if (ch === ',' && depth === 0) {
      parts.push(cur)
      cur = ''
      continue
    }
    cur += ch
  }
  if (cur.trim() !== '') parts.push(cur)
  return parts
}

/** 把「题号 → [答案, 分值]」序列化为可编辑的 YAML 文本 */
export function formatAnswerYaml(map: Record<string, AnswerEntry>): string {
  const keys = Object.keys(map).sort((a, b) => Number(a) - Number(b))
  const lines: string[] = []
  for (const k of keys) {
    const [ans, score] = map[k]
    if (Array.isArray(ans)) {
      const items = ans.map((v) => yamlQuote(String(v))).join(', ')
      lines.push(`${k}: [${items}, ${score}]`)
    } else {
      lines.push(`${k}: [${yamlQuote(String(ans))}, ${score}]`)
    }
  }
  return lines.join('\n')
}

/** 把自研存储的 JSON 答案（{"1": ["B", 2]}）转成编辑用 YAML 文本 */
export function answersJsonToYaml(json: string | null | undefined): string {
  if (!json || !json.trim()) return ''
  let obj: Record<string, unknown>
  try {
    obj = JSON.parse(json)
  } catch {
    return ''
  }
  const map: Record<string, AnswerEntry> = {}
  for (const [k, v] of Object.entries(obj)) {
    if (!Array.isArray(v) || v.length < 2) continue
    map[k] = [v[0] as string | string[], Number(v[1]) || 0]
  }
  return formatAnswerYaml(map)
}

/** 把编辑用 YAML 文本转回自研存储的 JSON 字符串（供提交后端） */
export function answerYamlToJson(yamlText: string): string {
  const map = parseAnswerYaml(yamlText)
  const out: Record<string, [string | string[], number]> = {}
  for (const [k, v] of Object.entries(map)) {
    out[k] = [v[0], v[1]]
  }
  return JSON.stringify(out)
}

/** 统计未作答的题号列表 */
export function unansweredKeys(
  controls: ObjectiveControl[],
  answers: ObjectiveAnswers,
): string[] {
  return controls.filter((c) => isAnswerEmpty(answers[c.key])).map((c) => c.key)
}
