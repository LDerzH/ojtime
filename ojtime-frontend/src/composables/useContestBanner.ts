import type { ContestBannerVO } from '@/types/api'

/**
 * 比赛横幅默认样式共用逻辑（比赛列表页顶部轮播 / 首页轮播共用）。
 *
 * 没上传图片的比赛按 id 从预设深色渐变里挑一个，保证同一比赛颜色稳定。
 */

/**
 * 预设渐变（与站点暖色系主色 #b03a2e 呼应，鲜艳但不过分刺眼）。
 *
 * 配色思路：两端用中等饱和度的颜色，不直接用纯红→纯黄那种硬跳；
 * 再配合 bannerBackground 叠的纹理、光晕、虚线网格，避免大面积纯色块显得生硬。
 */
const GRADIENTS = [
  // 砖红 → 橙金（主色延伸，最贴站点调性）
  'linear-gradient(135deg, #c0564a 0%, #e8a33d 100%)',
  // 蓝 → 青绿（明快，与暖色形成对比）
  'linear-gradient(135deg, #3d8fa8 0%, #5fc79a 100%)',
  // 紫 → 粉（鲜亮但饱和度降一档）
  'linear-gradient(135deg, #8355b8 0%, #e07a9a 100%)',
  // 宝蓝 → 亮青（清爽不刺眼）
  'linear-gradient(135deg, #3a5a8c 0%, #4fa8b8 100%)',
  // 橙 → 金（暖调，带夕阳感）
  'linear-gradient(135deg, #e0724f 0%, #e8b04a 100%)',
]

/** 按比赛 id 稳定选一个渐变 */
export function bannerBackground(id: number): string {
  const idx = Math.abs(Number(id) || 0) % GRADIENTS.length
  return GRADIENTS[idx]
}

/**
 * 横幅背景（含层次）：渐变 + 两团柔光 + 细虚线网格。
 *
 * 只铺一块纯渐变会显得生硬，叠上下面几层后视觉上更像「设计过的卡片」：
 * - 两团大半径径向光晕（左上偏亮、右下偏暖）制造深度
 * - 一条极淡的斜向细线网格，给大面积色块增加细节
 * 所有装饰都是 CSS 背景层，不增加 DOM 也不影响文字可读性。
 */
export function bannerBackgroundLayered(id: number): string {
  const grad = bannerBackground(id)
  const glow =
    'radial-gradient(900px 420px at 12% -20%, rgba(255, 255, 255, 0.28) 0%, rgba(255, 255, 255, 0) 60%),' +
    'radial-gradient(700px 380px at 92% 120%, rgba(0, 0, 0, 0.16) 0%, rgba(0, 0, 0, 0) 65%),' +
    // 每 26px 一格、透明度 0.07 的细斜线网格
    'repeating-linear-gradient(45deg, rgba(255, 255, 255, 0.07) 0 1px, rgba(255, 255, 255, 0) 1px 26px),' +
    'repeating-linear-gradient(-45deg, rgba(255, 255, 255, 0.07) 0 1px, rgba(255, 255, 255, 0) 1px 26px)'
  return `${glow}, ${grad}`
}

/** 状态文案 */
export function bannerStatusText(status: string): string {
  if (status === 'running') return '进行中'
  if (status === 'upcoming') return '未开始'
  return status || ''
}

/** 时间范围文案：2026-10-21 18:00 ~ 21:10 */
export function bannerTimeRange(b: Pick<ContestBannerVO, 'beginAt' | 'endAt'>): string {
  return `${fmt(b.beginAt)} ~ ${fmt(b.endAt)}`
}

function fmt(v: string | null | undefined): string {
  if (!v) return '—'
  const d = new Date(v)
  if (Number.isNaN(d.getTime())) return String(v)
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

/** 赛制展示文案 */
export function bannerRuleText(rule: string): string {
  const map: Record<string, string> = { ACM: 'ACM', OI: 'OI', IOI: 'IOI', LEDO: '乐多' }
  return map[rule] || rule || ''
}
