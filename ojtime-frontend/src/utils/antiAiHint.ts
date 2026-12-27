/**
 * 将防 AI 蜜罐提示精准插入「题目描述」小节正文中（避开标题、代码块、表格、样例）。
 * 供普通题目页与 Contest Arena 共用，保证刷题与比赛策略完全一致。
 */
const HINT_SKIP_RE = /^(#{1,6}\s|```|~~~|\||<)/

function headingLevel(line: string): number {
  const m = /^(#{1,6})\s/.exec(line.trim())
  return m ? m[1].length : 0
}

function isPlainLine(line: string): boolean {
  const t = line.trim()
  if (!t) return false
  if (HINT_SKIP_RE.test(t)) return false
  if (/^([-*+]\s|\d+\.\s|>\s)/.test(t)) return false
  if (/^\*\*.*\*\*[:：]?$/.test(t)) return false
  return true
}

const HINT_DANGER_HEAD_RE = /输出|样例|数据范围|数据规模|提示|说明\s*\/|附件|下载|字幕/
const HINT_DESC_HEAD_RE = /题目描述|问题描述|题目说明|题目背景|题目概述|题目大意|^说明$|描述/

function looksLikeSentenceEnd(line: string): boolean {
  const t = line.trim()
  return /[。！？.!?：:；;”"』】)\]]$/.test(t)
}

export function injectAntiAiHint(content: string, hint?: string | null): string {
  if (!hint) return content
  const lines = content.split('\n')
  const heads: { line: number; title: string; level: number }[] = []
  for (let i = 0; i < lines.length; i++) {
    const lv = headingLevel(lines[i])
    if (lv > 0) heads.push({ line: i, title: lines[i].replace(/^#+\s*/, '').trim(), level: lv })
  }

  function plainRowsIn(from: number, to: number): number[] {
    const rows: number[] = []
    let inFence = false
    for (let i = from; i < to; i++) {
      const t = lines[i].trim()
      if (/^(```|~~~)/.test(t)) {
        inFence = !inFence
        continue
      }
      if (inFence) continue
      if (isPlainLine(lines[i])) rows.push(i)
    }
    return rows
  }

  const sections = heads.map((h, idx) => ({
    title: h.title,
    from: h.line + 1,
    to: idx + 1 < heads.length ? heads[idx + 1].line : lines.length,
  }))

  const candidates = sections
    .filter((sec) => !HINT_DANGER_HEAD_RE.test(sec.title))
    .map((sec) => {
      const score = HINT_DESC_HEAD_RE.test(sec.title) ? 0 : sec.title.includes('说明') ? 1 : 2
      return { ...sec, score }
    })
    .sort((a, b) => a.score - b.score)

  const tryInsert = (from: number, to: number): string | null => {
    const rows = plainRowsIn(from, to)
    if (rows.length === 0) return null
    const ended = rows.filter((i) => looksLikeSentenceEnd(lines[i]))
    const pool = ended.length > 0 ? ended : rows
    const pick = pool[Math.floor(pool.length / 2)]
    lines.splice(pick + 1, 0, '', hint, '')
    return lines.join('\n')
  }

  for (const sec of candidates) {
    const out = tryInsert(sec.from, sec.to)
    if (out) return out
  }

  const rows = plainRowsIn(0, lines.length)
  if (rows.length > 0) {
    const ended = rows.filter((i) => looksLikeSentenceEnd(lines[i]))
    const pool = ended.length > 0 ? ended : rows
    const pick = pool[Math.min(1, pool.length - 1)]
    lines.splice(pick + 1, 0, '', hint, '')
    return lines.join('\n')
  }
  return `${content}\n\n${hint}`
}
