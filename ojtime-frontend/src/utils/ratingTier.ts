/**
 * OJ 积分分档色系（144 显示升级）。
 *
 * <p>后端按展示值（0~1000）把用户分 8 档并返回档位 key（tier），前端据此上色。
 * 配色沿用站点题目难度色系：红橙黄绿青蓝紫黑。</p>
 */

export interface RatingTierStyle {
  /** 档位 key（与后端 rating.tier.thresholds 的 key 一致） */
  key: string
  /** 中文简称（图例用） */
  label: string
  /** 主色 */
  color: string
}

/** 8 档默认配色（与后端默认阈值一一对应）。 */
export const RATING_TIERS: RatingTierStyle[] = [
  { key: 'red', label: '红', color: '#fe4c61' },
  { key: 'orange', label: '橙', color: '#f39c11' },
  { key: 'yellow', label: '黄', color: '#ffc116' },
  { key: 'green', label: '绿', color: '#52c41a' },
  { key: 'cyan', label: '青', color: '#00c4b4' },
  { key: 'blue', label: '蓝', color: '#3498db' },
  { key: 'purple', label: '紫', color: '#9d3dcf' },
  { key: 'black', label: '黑', color: '#0e1d69' },
]

const TIER_MAP = new Map(RATING_TIERS.map((t) => [t.key, t]))

/** 取档位样式（未知 key 返回 null）。 */
export function tierStyle(key: string | null | undefined): RatingTierStyle | null {
  if (!key) return null
  return TIER_MAP.get(key) ?? null
}

/**
 * 档位颜色（未知 key 回退到站点主色变量）。
 *
 * <p>返回主题化 CSS 变量（定义在 style.css 的 :root / html.dark），
 * 内联 color/background/border 会随深色模式自动切换高亮配色；
 * 经典 hex 仍保留在 RATING_TIERS[].color，供 ECharts 画布等不支持
 * CSS 变量的场景使用。</p>
 */
export function ratingTierColor(key: string | null | undefined): string {
  const tier = tierStyle(key)
  return tier ? `var(--oj-tier-${tier.key})` : 'var(--oj-accent)'
}

/** 档位中文简称（未知 key 返回空串）。 */
export function ratingTierLabel(key: string | null | undefined): string {
  return tierStyle(key)?.label ?? ''
}

/** 档位默认区间标签（仅用于图例展示；真实阈值以后端配置为准）。 */
export const RATING_TIER_RANGES: Record<string, string> = {
  red: '0~99',
  orange: '100~199',
  yellow: '200~299',
  green: '300~399',
  cyan: '400~549',
  blue: '550~699',
  purple: '700~849',
  black: '850~1000',
}
