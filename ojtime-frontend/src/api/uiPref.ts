import request from './request'

/**
 * 个人界面偏好（192 管理卡片顺序 + 184 在线 IDE 可调设置 · /api/me/ui-prefs）。
 *
 * 说明：
 * - 仅登录用户可用；后端只操作「当前用户自己」的记录。
 * - 未保存过 → adminCardOrder 返回空数组，IDE 项返回默认值。
 */

export type IdeTheme = 'site' | 'light' | 'dark'

/** IDE 布局档位（190）：常规 / 宽屏 / 全屏 */
export type IdeLayout = 'normal' | 'wide' | 'fullscreen'

export interface UiPrefVO {
  /** 管理控制台卡片顺序（path 数组） */
  adminCardOrder: string[]
  /** IDE 编辑器字号（12~20），默认 13 */
  ideFontSize: number
  /** IDE 等宽字体键（''=跟随默认 / jetbrains / fira-code / … / consolas / system / courier） */
  ideFontFamily: string
  /** IDE 编辑器主题（site=跟随站点 / light / dark） */
  ideTheme: IdeTheme
  /** IDE 布局档位（190）：normal=常规 / wide=宽屏 / fullscreen=全屏 */
  ideLayout: IdeLayout
  /** 各语言代码模板（186）：语言键 → 模板文本 */
  codeTemplates: Record<string, string>
}

/** 局部更新载荷：只传要改的字段，未传字段后端保持原值。 */
export interface UiPrefPatch {
  adminCardOrder?: string[]
  ideFontSize?: number
  ideFontFamily?: string
  ideTheme?: IdeTheme
  /** IDE 布局档位（190） */
  ideLayout?: IdeLayout
  /** 各语言代码模板（186） */
  codeTemplates?: Record<string, string>
}

/** 读取当前用户偏好（无记录 → adminCardOrder: [] + IDE 默认值）。 */
export function getUiPrefs() {
  return request.get<unknown, UiPrefVO>('/me/ui-prefs')
}

/**
 * 保存当前用户偏好（局部覆盖）。
 * 兼容旧调用：直接传 string[] 视为「仅更新 adminCardOrder」。
 */
export function saveUiPrefs(patch: UiPrefPatch | string[]) {
  const body: UiPrefPatch = Array.isArray(patch) ? { adminCardOrder: patch } : patch
  return request.put<unknown, UiPrefVO>('/me/ui-prefs', body)
}
