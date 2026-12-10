/**
 * 徽章可选图标（Element Plus 图标名）。
 *
 * <p>与 {@link BadgeIcon.vue} 的映射保持一致；用于徽章管理 / 定制徽章表单的图标选择。
 * 集中在此避免多处重复（BadgeManage.vue、Shop.vue 定制表单）。</p>
 */
export const BADGE_ICON_OPTIONS = [
  'Sunrise',
  'Star',
  'Ship',
  'Trophy',
  'Calendar',
  'AlarmClock',
  'Flag',
  'Medal',
  'GoldMedal',
  'Compass',
  'Timer',
  'Lightning',
] as const

export type BadgeIconName = (typeof BADGE_ICON_OPTIONS)[number]
