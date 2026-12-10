import { defineStore } from 'pinia'

/** 主题模式 */
export type ThemeMode = 'light' | 'dark'

/** localStorage 存储键 */
const STORAGE_KEY = 'ojtime-theme'

/** 从 localStorage 读取并校验主题 */
function readStoredTheme(): ThemeMode {
  try {
    const v = localStorage.getItem(STORAGE_KEY)
    return v === 'dark' ? 'dark' : 'light'
  } catch {
    return 'light'
  }
}

/** 将主题应用到 <html> 的 class（html.dark 触发暗色变量） */
function applyTheme(mode: ThemeMode) {
  const root = document.documentElement
  if (mode === 'dark') {
    root.classList.add('dark')
  } else {
    root.classList.remove('dark')
  }
}

/**
 * 主题状态：亮暗切换 + 持久化。
 *
 * 状态在 store 实例化时即应用（Layout 挂载时实例化），
 * 页面首屏渲染前的 class 由 index.html 内联脚本兜底，避免闪烁。
 */
export const useThemeStore = defineStore('theme', {
  state: () => {
    const initial = readStoredTheme()
    applyTheme(initial)
    return { mode: initial }
  },

  getters: {
    isDark: (state) => state.mode === 'dark',
  },

  actions: {
    setMode(mode: ThemeMode) {
      this.mode = mode
      try {
        localStorage.setItem(STORAGE_KEY, mode)
      } catch {
        // localStorage 不可用时静默忽略，仅本次会话生效
      }
      applyTheme(mode)
    },

    /** 亮 ↔ 暗 切换 */
    toggle() {
      this.setMode(this.mode === 'dark' ? 'light' : 'dark')
    },
  },
})
