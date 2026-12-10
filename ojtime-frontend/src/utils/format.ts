/**
 * 通用格式化工具函数。
 */

/** 比赛赛制中文标签：ACM / OI / IOI / 乐多 */
export function contestRuleLabel(rule: string | null | undefined): string {
  switch (rule) {
    case 'ACM':
      return 'ACM'
    case 'OI':
      return 'OI'
    case 'IOI':
      return 'IOI'
    case 'LEDO':
      return '乐多'
    default:
      return rule || '-'
  }
}

/** 时限格式化：ms → 秒/毫秒 */
export function formatTimeMs(ms: number | null | undefined): string {
  if (ms === null || ms === undefined) return '-'
  if (ms >= 1000) {
    const s = ms / 1000
    return Number.isInteger(s) ? `${s} s` : `${s.toFixed(2)} s`
  }
  return `${ms} ms`
}

/** 内存格式化：KB → MB / KB */
export function formatMemoryKb(kb: number | null | undefined): string {
  if (kb === null || kb === undefined) return '-'
  if (kb >= 1024) {
    const mb = kb / 1024
    return Number.isInteger(mb) ? `${mb} MB` : `${mb.toFixed(1)} MB`
  }
  return `${kb} KB`
}

/** ISO 时间 → `YYYY-MM-DD HH:mm`（本地时区） */
export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '-'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso
  const pad = (n: number) => String(n).padStart(2, '0')
  return (
    `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ` +
    `${pad(d.getHours())}:${pad(d.getMinutes())}`
  )
}

/** 难度文本（1-10） */
export function difficultyText(difficulty: number | null | undefined): string {
  if (difficulty === null || difficulty === undefined) return '-'
  return String(difficulty)
}

/**
 * 难度档位（9 档，2026-11-03 站长定）。
 *
 * 颜色对应洛谷体系：1 红 / 2 橙 / 3 黄 / 4 绿 / 5 青 / 6 蓝 / 7 紫 / 8 黑 / 9 黑。
 * 与旧 1–10 档的区别：去掉了「浅蓝」档，两个黑色档合并为一档；存量题目已按颜色就近合并重算
 * （旧 5 青 + 6 浅蓝 → 新 5 青，旧 7 蓝 → 新 6，旧 8 紫 → 新 7，旧 9 → 新 8，旧 10 → 新 9）。
 */
export const DIFFICULTY_LEVELS: { value: number; label: string }[] = [
  { value: 1, label: '1 · 入门（红）' },
  { value: 2, label: '2 · 普及-（橙）' },
  { value: 3, label: '3 · 普及（黄）' },
  { value: 4, label: '4 · 普及+/提高-（绿）' },
  { value: 5, label: '5 · 提高（青）' },
  { value: 6, label: '6 · 提高+/省选-（蓝）' },
  { value: 7, label: '7 · 省选/NOI-（紫）' },
  { value: 8, label: '8 · NOI/NOI+（黑）' },
  { value: 9, label: '9 · NOI+/CTS（黑·金边）' },
]

/** 难度最大值（9 档） */
export const DIFFICULTY_MAX = 9

/** 难度 → 洛谷配色（文字色 / 浅底色 / 档位名），用于难度标签着色 */
export const DIFFICULTY_COLORS: Record<number, { fg: string; bg: string; name: string }> = {
  1: { fg: '#E8344E', bg: '#FFE8EC', name: '入门' },
  2: { fg: '#DE7B00', bg: '#FFEFDC', name: '普及-' },
  3: { fg: '#C99A00', bg: '#FFF6CC', name: '普及' },
  4: { fg: '#3A9E12', bg: '#E6F7DC', name: '普及+/提高-' },
  5: { fg: '#0E9C9C', bg: '#DDF5F5', name: '提高' },
  6: { fg: '#2273B8', bg: '#E1EEFB', name: '提高+/省选-' },
  7: { fg: '#8A2BC0', bg: '#F1E4FB', name: '省选/NOI-' },
  8: { fg: '#3A3A3A', bg: '#E3E3E3', name: 'NOI/NOI+' },
  // 9 档与 8 档同为「黑」，靠金色描边 + 更深的底区分（不另起颜色，保持黑系认知）
  9: { fg: '#111111', bg: '#D5D5D5', name: 'NOI+/CTS' },
}

/**
 * 难度标签样式（实心彩底 + 白字，深色主题下自动提高亮度）。
 *
 * 洛谷那套颜色里黄、橙两档的纯色配白字对比不足，这里 fg 已压暗一档保证可读性。
 */
export function difficultyTagStyle(d: number | null | undefined): Record<string, string> {
  const v = Math.min(Math.max(Math.round(Number(d) || 1), 1), 9)
  const c = DIFFICULTY_COLORS[v]
  const base: Record<string, string> = {
    color: '#FFFFFF',
    backgroundColor: c.fg,
    borderColor: c.fg,
    fontWeight: '600',
    boxShadow: `0 1px 3px ${c.fg}66`,
    padding: '0 8px',
  }
  // 第 9 档（NOI+/CTS）：主体仍是黑色，靠一圈「亮金反光边」与第 8 档区分。
  // 做法：黑色内芯 + 2px 金色 border（黑底向内收一圈给边框让位）+ 外发光。
  if (v === 9) {
    base.color = '#FFFFFF'
    base.backgroundColor = '#0A0A0A'
    base.border = '2px solid #FFD54A'
    base.borderColor = '#FFD54A'
    base.boxShadow =
      '0 0 0 1px #FFEAA0, 0 0 6px 1px rgba(255,213,74,.75), 0 1px 4px rgba(0,0,0,.5)'
    base.backgroundImage = 'linear-gradient(135deg, #1A1A1A 0%, #0A0A0A 100%)'
  }
  return base
}

/** 取某档难度的配色；超出 1–9 范围时夹取到边界 */
export function difficultyColor(d: number | null | undefined) {
  const v = Math.min(Math.max(Math.round(Number(d) || 1), 1), 9)
  return DIFFICULTY_COLORS[v]
}

/** 难度下拉显示文本（仅数字）。 */
export function difficultyOptionLabel(d: number): string {
  return String(d)
}

/**
 * 解析多行/逗号/空白分隔的 id 文本（如批量添加参与者/成员时用户粘贴的 userId 列表），
 * 返回去重后的非负整数数组。非法 token 被静默忽略。
 */
export function parseIdList(text: string | null | undefined): number[] {
  if (!text) return []
  const tokens = text.split(/[\s,;，；]+/).filter(Boolean)
  const ids = new Set<number>()
  for (const t of tokens) {
    const n = Number(t)
    if (Number.isInteger(n) && n > 0) ids.add(n)
  }
  return [...ids]
}
