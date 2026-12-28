import { defineStore } from 'pinia'
import { getSettings } from '@/api/setting'
import { APP_VERSION } from '@/constants/version'
import defaultLogoLight from '@/assets/ojtime-logo.png'
import defaultLogoDark from '@/assets/ojtime-logo-white.png'

/**
 * 系统设置状态：启动时拉一次后端 settings 缓存，暴露站点名 / Dashboard 文案。
 *
 * - 默认值与后端 SystemSettingService 保持一致，前后端双重兜底。
 * - 拉取失败静默降级到默认值，不阻塞页面。
 * - 拉取结果持久化到 localStorage，刷新后先用缓存，避免首屏闪默认值。
 */

/** localStorage 存储键 */
const STORAGE_KEY = 'ojtime-settings'

/** 默认值（与后端一致，key 不存在 / 拉取失败时兜底） */
const DEFAULTS: Record<string, string> = {
  'site.name': 'OJTime',
  'site.version': '1.0.1',
  'site.logoLight': '',
  'site.logoDark': '',
  'footer.tagline': '自研在线评测系统',
  'footer.text': '',
  'footer.icp': '',
  'footer.gongan': '',
  'dashboard.eyebrow': 'K12 信息学奥赛训练平台',
  'dashboard.title': '从第一行代码，<br/>到国赛领奖台',
  'dashboard.subtitle': '欢迎回来，{username}。判题引擎已就绪，今天也来刷一题吧。',
  'checkin.lucks':
    '[{"text":"大吉","color":"#e6a23c","desc":"上上签 · 今日宜刷题，AC 在等你"},' +
    '{"text":"中吉","color":"#f7901f","desc":"好运加持，适合挑战难题"},' +
    '{"text":"小吉","color":"#f0c400","desc":"稳步推进，今天的努力看得见"},' +
    '{"text":"吉","color":"#4a9e4b","desc":"宜按部就班，把计划做扎实"},' +
    '{"text":"末吉","color":"#4a90d9","desc":"宜复习巩固，别赶进度"},' +
    '{"text":"凶","color":"#8e5ad9","desc":"宜多练基础，少碰玄学题"},' +
    '{"text":"大凶","color":"#8a8a8a","desc":"宜停一停，读题比写码更重要"}]',
  'home.countdown': '[]',
  'judge.cpp.allowedStds': 'c++11,c++14,c++17,c++20,c++23',
  'judge.cpp.defaultStd': 'c++17',
  'judge.cpp.defaultOptimize': 'true',
  'auth.allowRegister': 'true',
  'duel.enabled': 'true',
  'specialtyTraining.enabled': 'true',
  'contestAward.enabled': 'true',
}

/** 布尔设置解析（与后端 parseBool 一致：true/1/on/yes 为真，false/0/off/no 为假，其余回退默认） */
function parseBoolSetting(v: string | undefined, def: boolean): boolean {
  if (v == null || v.trim() === '') return def
  const t = v.trim().toLowerCase()
  if (['true', '1', 'on', 'yes'].includes(t)) return true
  if (['false', '0', 'off', 'no'].includes(t)) return false
  return def
}

/** 从 localStorage 读取缓存的设置 */
function readCached(): Record<string, string> {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (parsed && typeof parsed === 'object') {
        return parsed as Record<string, string>
      }
    }
  } catch {
    // 缓存损坏时忽略
  }
  return {}
}

/** 写入 localStorage */
function writeCached(settings: Record<string, string>) {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(settings))
  } catch {
    // localStorage 不可用时静默忽略
  }
}

interface SettingsState {
  loaded: boolean
  settings: Record<string, string>
}

export const useSettingsStore = defineStore('settings', {
  state: (): SettingsState => ({
    loaded: false,
    settings: { ...DEFAULTS, ...readCached() },
  }),

  getters: {
    /** 站点名 */
    siteName: (state) => state.settings['site.name'] || DEFAULTS['site.name'],
    /** 站点版本号（后端 settings 中的 site.version；拉取失败兜底 APP_VERSION） */
    siteVersion: (state) =>
      state.settings['site.version']?.trim() || APP_VERSION,
    /** 浅色主题自定义 Logo 地址（可为空） */
    siteLogoLight: (state) => (state.settings['site.logoLight'] ?? '').trim(),
    /** 深色主题自定义 Logo 地址（可为空） */
    siteLogoDark: (state) => (state.settings['site.logoDark'] ?? '').trim(),
    /** 按当前主题解析站点 Logo：优先本主题自定义，其次另一主题自定义，最后回退内置默认图 */
    resolvedLogo: (state) => (isDark: boolean): string => {
      const light = (state.settings['site.logoLight'] ?? '').trim()
      const dark = (state.settings['site.logoDark'] ?? '').trim()
      if (isDark) return dark || light || defaultLogoDark
      return light || dark || defaultLogoLight
    },
    /** 按当前主题解析自定义站点 Logo（均未配置时返回空字符串，供 Favicon 回退默认图标） */
    resolvedCustomLogo: (state) => (isDark: boolean): string => {
      const light = (state.settings['site.logoLight'] ?? '').trim()
      const dark = (state.settings['site.logoDark'] ?? '').trim()
      if (isDark) return dark || light
      return light || dark
    },
    /** 页脚左侧小字说明 */
    footerTagline: (state) =>
      state.settings['footer.tagline'] || DEFAULTS['footer.tagline'],
    /** 页脚附加文案（可为空；空则页脚不显示该段） */
    footerText: (state) => (state.settings['footer.text'] ?? '').trim(),
    /** 备案号（可为空；空则页脚底部不显示备案行） */
    footerIcp: (state) => (state.settings['footer.icp'] ?? '').trim(),
    /** 公网安备号（可为空；空则页脚底部不显示备案行） */
    footerGongan: (state) => (state.settings['footer.gongan'] ?? '').trim(),
    /** Dashboard Hero 眉题 */
    dashboardEyebrow: (state) =>
      state.settings['dashboard.eyebrow'] || DEFAULTS['dashboard.eyebrow'],
    /** Dashboard Hero 主标题（可含 <br/>） */
    dashboardTitle: (state) =>
      state.settings['dashboard.title'] || DEFAULTS['dashboard.title'],
    /** Dashboard Hero 副文案（含 {username} 占位符） */
    dashboardSubtitle: (state) =>
      state.settings['dashboard.subtitle'] || DEFAULTS['dashboard.subtitle'],

    /** C++ 允许的编译标准列表（顺序保留；空/非法回退内置默认） */
    cppAllowedStds: (state): string[] => {
      const raw = state.settings['judge.cpp.allowedStds'] ?? DEFAULTS['judge.cpp.allowedStds']
      const list = raw
        .split(',')
        .map((s) => s.trim().toLowerCase())
        .filter((s) => /^c\+\+\d{2}$/.test(s))
      const uniq = Array.from(new Set(list))
      return uniq.length ? uniq : ['c++11', 'c++14', 'c++17', 'c++20', 'c++23']
    },

    /** C++ 提交默认标准（必须在允许集合内，否则回退集合首个） */
    cppDefaultStd(): string {
      const allowed = this.cppAllowedStds
      const d = (this.settings['judge.cpp.defaultStd'] ?? '').trim().toLowerCase()
      return allowed.includes(d) ? d : allowed[0]
    },

    /** C++ 提交默认是否开 -O2（默认 true） */
    cppDefaultOptimize: (state): boolean =>
      parseBoolSetting(
        state.settings['judge.cpp.defaultOptimize'],
        parseBoolSetting(DEFAULTS['judge.cpp.defaultOptimize'], true),
      ),

    moduleEnabled: (state) => (key: string): boolean => parseBoolSetting(state.settings[key], true),

    duelEnabled: (state): boolean => parseBoolSetting(state.settings['duel.enabled'], true),

    /** 是否开放注册（默认 true；关闭时登录页隐藏注册 tab） */
    allowRegister: (state): boolean =>
      parseBoolSetting(state.settings['auth.allowRegister'], true),
  },

  actions: {
    /** 拉取后端设置（幂等：已加载则跳过），失败静默降级 */
    async load() {
      if (this.loaded) return
      try {
        const data = await getSettings()
        if (data && typeof data === 'object') {
          this.settings = { ...DEFAULTS, ...data }
          writeCached(this.settings)
        }
      } catch {
        // 拉取失败静默降级到默认值
      } finally {
        this.loaded = true
      }
    },

    async refreshModule(key: string) {
      try {
        const data = await getSettings(key)
        if (typeof data[key] === 'string' && this.settings[key] !== data[key]) {
          this.apply({ [key]: data[key] })
        }
      } catch {
        // 保留已知状态，后端仍会检查开关。
      }
    },

    async refreshDuelAvailability() {
      try {
        const data = await getSettings('duel.enabled')
        if (typeof data?.['duel.enabled'] === 'string') {
          this.setDuelAvailability(parseBoolSetting(data['duel.enabled'], true))
        }
      } catch {
        // 保留最近一次状态。
      }
    },

    setDuelAvailability(enabled: boolean) {
      if (this.settings['duel.enabled'] === String(enabled)) return
      this.settings['duel.enabled'] = String(enabled)
      writeCached(this.settings)
    },

    /** 合并一批设置值并持久化（管理端保存后调用，无需重新拉取） */
    apply(values: Record<string, string>) {
      this.settings = { ...this.settings, ...values }
      this.loaded = true
      writeCached(this.settings)
    },

    /** 将副文案中的 {username} 占位符替换为当前用户名 */
    renderSubtitle(username: string) {
      return this.dashboardSubtitle.replace(/\{username\}/g, username || '同学')
    },
  },
})
