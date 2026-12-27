import { defineStore } from 'pinia'
import { getUiPrefs, saveUiPrefs } from '@/api/uiPref'
import type { IdeLayout, IdeTheme, UiPrefPatch } from '@/api/uiPref'
import { useUserStore } from '@/stores/user'

/**
 * 在线 IDE 可调设置（184）：字号 / 等宽字体 / 编辑器主题；代码模板（186）。
 *
 * - **跨设备保存**：登录时读写后端 `/api/me/ui-prefs`（存用户账号）；
 *   未登录时降级存 localStorage，仅本机生效。
 * - 全局单例：设置项在此**只读一次**并缓存，所有 CodeEditor 共享，避免每个编辑器各自请求。
 * - 改动即时生效：组件订阅本 store，改属性即可热更新（CodeEditor 用 Compartment 重配）。
 */

/** localStorage 键（未登录兜底 + 登录后本地缓存，减少首屏等待） */
const LS_KEY = 'oj-ide-pref'
const DEFAULT_OPEN_KEY = 'ojtime.ide.defaultOpen'

export const FONT_SIZE_MIN = 10
export const FONT_SIZE_MAX = 32
export const FONT_SIZE_STEP = 1
export const DEFAULT_FONT_SIZE = 13

/**
 * 等宽字体候选（value=存库键；css=实际 font-family 栈；''=跟随默认 CSS 变量）。
 *
 * 185：前六款为**自托管字体**（见 `assets/fonts.css` 的 @font-face → `/fonts/*.woff2`），
 * 不依赖用户本机是否安装；后两款为系统字体（保留兜底）。栈第一项写自托管字体名，
 * 后跟 `ui-monospace, monospace` 通用兜底，确保万无一失。
 *
 * ⚠️ 本列表的 value 键必须与后端 `UserUiPrefService.ALLOWED_FONT_FAMILIES` 完全一致（186 已补齐），
 * 否则写账号会 400。改这里需同步改后端白名单。
 */
export const FONT_FAMILY_OPTIONS: ReadonlyArray<{ value: string; label: string; css: string }> = [
  { value: '', label: '跟随默认', css: '' },
  {
    value: 'jetbrains',
    label: 'JetBrains Mono',
    css: "'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, Consolas, monospace",
  },
  {
    value: 'fira-code',
    label: 'Fira Code',
    css: "'Fira Code', ui-monospace, SFMono-Regular, Menlo, Consolas, monospace",
  },
  {
    value: 'cascadia-code',
    label: 'Cascadia Code',
    css: "'Cascadia Code', ui-monospace, SFMono-Regular, Menlo, Consolas, monospace",
  },
  {
    value: 'source-code-pro',
    label: 'Source Code Pro',
    css: "'Source Code Pro', ui-monospace, SFMono-Regular, Menlo, Consolas, monospace",
  },
  {
    value: 'ibm-plex-mono',
    label: 'IBM Plex Mono',
    css: "'IBM Plex Mono', ui-monospace, SFMono-Regular, Menlo, Consolas, monospace",
  },
  {
    value: 'ubuntu-mono',
    label: 'Ubuntu Mono',
    css: "'Ubuntu Mono', ui-monospace, SFMono-Regular, Menlo, Consolas, monospace",
  },
  {
    value: 'consolas',
    label: 'Consolas（系统）',
    css: "Consolas, 'Courier New', ui-monospace, monospace",
  },
  {
    value: 'system',
    label: '系统等宽',
    css: 'ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace',
  },
  {
    value: 'courier',
    label: 'Courier New（系统）',
    css: "'Courier New', Courier, monospace",
  },
]

const FONT_FAMILY_VALUES = FONT_FAMILY_OPTIONS.map((o) => o.value)

/**
 * 各语言代码模板的内置默认值（186）。用户可在 IDE 设置里改写；改后随账号跨设备保存。
 * key 为语言标识（与判题语言一致），value 为默认骨架。
 */
export const DEFAULT_CODE_TEMPLATES: Readonly<Record<string, string>> = {
  cpp: `#include <bits/stdc++.h>
using namespace std;

int main() {
    ios::sync_with_stdio(false);
    cin.tie(nullptr);

    return 0;
}
`,
  python: `import sys

def main():
    data = sys.stdin.read().split()

if __name__ == '__main__':
    main()
`,
  java: `import java.util.*;

public class Main {
    public static void main(String[] args) {
        Scanner sc = new Scanner(System.in);

    }
}
`,
  pascal: `program Main;
begin

end.
`,
}

/** 可在「代码模板」区编辑的语言列表（至少 cpp/python/java/pascal）。 */
export const TEMPLATE_LANGUAGES: ReadonlyArray<{ value: string; label: string }> = [
  { value: 'cpp', label: 'C++' },
  { value: 'python', label: 'Python' },
  { value: 'java', label: 'Java' },
  { value: 'pascal', label: 'Pascal' },
]

/** 主题候选（只影响 IDE 编辑器配色，不动站点其它部分） */
export const IDE_THEME_OPTIONS: ReadonlyArray<{ value: IdeTheme; label: string }> = [
  { value: 'site', label: '跟随站点' },
  { value: 'light', label: '亮色' },
  { value: 'dark', label: '暗色' },
]

const THEME_VALUES: IdeTheme[] = ['site', 'light', 'dark']

/**
 * IDE 布局档位候选（190）：常规 / 宽屏 / 全屏。
 * value 必须与后端 `UserUiPrefService.ALLOWED_LAYOUTS` 完全一致。
 */
export const LAYOUT_OPTIONS: ReadonlyArray<{ value: IdeLayout; label: string }> = [
  { value: 'normal', label: '常规' },
  { value: 'wide', label: '宽屏' },
  { value: 'fullscreen', label: '全屏' },
]

const LAYOUT_VALUES: IdeLayout[] = ['normal', 'wide', 'fullscreen']

/** 布局默认档：常规（= 现状） */
export const DEFAULT_LAYOUT: IdeLayout = 'normal'

/** 归一化语言键（小写、去空白） */
function normLang(lang: unknown): string {
  return typeof lang === 'string' ? lang.trim().toLowerCase() : ''
}

function clampFontSize(n: unknown): number {
  const v = Math.round(Number(n))
  if (!Number.isFinite(v)) return DEFAULT_FONT_SIZE
  return Math.min(FONT_SIZE_MAX, Math.max(FONT_SIZE_MIN, v))
}

function validFontFamily(v: unknown): string {
  return typeof v === 'string' && FONT_FAMILY_VALUES.includes(v) ? v : ''
}

function validTheme(v: unknown): IdeTheme {
  return typeof v === 'string' && (THEME_VALUES as string[]).includes(v) ? (v as IdeTheme) : 'site'
}

function validLayout(v: unknown): IdeLayout {
  return typeof v === 'string' && (LAYOUT_VALUES as string[]).includes(v)
    ? (v as IdeLayout)
    : DEFAULT_LAYOUT
}

/**
 * 归一化代码模板：以内置默认为底，叠加传入对象里的字符串值。
 * 只接受 string value，非法忽略；未提供的语言沿用默认。
 */
function normalizeTemplates(v: unknown): Record<string, string> {
  const out: Record<string, string> = { ...DEFAULT_CODE_TEMPLATES }
  if (v && typeof v === 'object') {
    for (const [k, val] of Object.entries(v as Record<string, unknown>)) {
      const key = normLang(k)
      if (key && typeof val === 'string') out[key] = val
    }
  }
  return out
}

interface CachedPref {
  fontSize: number
  fontFamily: string
  theme: IdeTheme
  layout: IdeLayout
  codeTemplates: Record<string, string>
}

function readCache(): CachedPref | null {
  try {
    const raw = localStorage.getItem(LS_KEY)
    if (!raw) return null
    const o = JSON.parse(raw) as Partial<CachedPref>
    return {
      fontSize: clampFontSize(o.fontSize),
      fontFamily: validFontFamily(o.fontFamily),
      theme: validTheme(o.theme),
      layout: validLayout(o.layout),
      codeTemplates: normalizeTemplates(o.codeTemplates),
    }
  } catch {
    return null
  }
}

/** 代码模板持久化防抖计时器（模块级，避免每敲一个字都发请求） */
let tplPersistTimer: ReturnType<typeof setTimeout> | null = null

export const useIdePrefStore = defineStore('idePref', {
  state: () => {
    const cached = readCache()
    return {
      fontSize: cached?.fontSize ?? DEFAULT_FONT_SIZE,
      fontFamily: cached?.fontFamily ?? '',
      theme: cached?.theme ?? ('site' as IdeTheme),
      /** IDE 布局档位（190）：normal / wide / fullscreen，随账号跨设备保存 */
      layout: cached?.layout ?? DEFAULT_LAYOUT,
      /** 打开编程题时是否默认展开在线 IDE（桌面端 ≥1024px 生效，存本机 localStorage） */
      defaultOpen: (() => { try { return localStorage.getItem(DEFAULT_OPEN_KEY) === '1' } catch { return false } })(),
      /** 进入全屏前的档位（不持久化）：用于「退出全屏」回到切换前的档 */
      _prevLayout: DEFAULT_LAYOUT as IdeLayout,
      /** 各语言代码模板（186）；以内置默认为底，用户可改，随账号跨设备保存 */
      codeTemplates: cached?.codeTemplates ?? ({ ...DEFAULT_CODE_TEMPLATES } as Record<string, string>),
      /** 已针对哪个登录主体完成加载（'guest' | userId | null=未加载），用于登录态变更后重载 */
      _loadedFor: null as string | null,
      _loading: null as Promise<void> | null,
    }
  },

  getters: {
    /** 实际 font-family 栈；''=交给编辑器用默认 CSS 变量 */
    fontFamilyCss: (state): string =>
      FONT_FAMILY_OPTIONS.find((o) => o.value === state.fontFamily)?.css ?? '',
    isFullscreen: (state): boolean => state.layout === 'fullscreen',
    /** 取某语言的模板文本；未自定义则回落到内置默认（'' 表示该语言无模板）。 */
    templateFor:
      (state) =>
      (lang: string): string => {
        const key = normLang(lang)
        if (!key) return ''
        const t = state.codeTemplates[key]
        return typeof t === 'string' ? t : (DEFAULT_CODE_TEMPLATES[key] ?? '')
      },
  },

  actions: {
    /** 登录主体标识：登录→用户 id（未知时 'auth'），未登录→'guest'。 */
    subjectKey(): string {
      const u = useUserStore()
      if (!u.isLoggedIn) return 'guest'
      return u.userInfo?.id != null ? String(u.userInfo.id) : 'auth'
    },

    /** 首次（或登录态变化后）加载：登录读账号，未登录读 localStorage。 */
    async ensureLoaded(): Promise<void> {
      const key = this.subjectKey()
      if (this._loadedFor === key) return
      if (this._loading) return this._loading
      this._loading = (async () => {
        if (key === 'guest') {
          const cached = readCache()
          this.fontSize = cached?.fontSize ?? DEFAULT_FONT_SIZE
          this.fontFamily = cached?.fontFamily ?? ''
          this.theme = cached?.theme ?? 'site'
          this.layout = cached?.layout ?? DEFAULT_LAYOUT
          this.codeTemplates = cached?.codeTemplates ?? ({ ...DEFAULT_CODE_TEMPLATES } as Record<string, string>)
        } else {
          try {
            const res = await getUiPrefs()
            this.fontSize = clampFontSize(res?.ideFontSize)
            this.theme = validTheme(res?.ideTheme)
            this.fontFamily = validFontFamily(res?.ideFontFamily)
            this.layout = validLayout(res?.ideLayout)
            this.codeTemplates = normalizeTemplates(res?.codeTemplates)
            this.writeCache()
          } catch {
            // 网络/未登录异常 → 保留本地缓存值，不阻塞
          }
        }
        this._loadedFor = key
      })()
      try {
        await this._loading
      } finally {
        this._loading = null
      }
    },

    writeCache() {
      try {
        const c: CachedPref = {
          fontSize: this.fontSize,
          fontFamily: this.fontFamily,
          theme: this.theme,
          layout: this.layout,
          codeTemplates: this.codeTemplates,
        }
        localStorage.setItem(LS_KEY, JSON.stringify(c))
      } catch {
        // localStorage 不可用 → 静默
      }
    },

    /** 保存 IDE 设置（字号 / 字体 / 主题）：本地缓存 +（登录时）写账号，失败静默。 */
    async persist(): Promise<void> {
      this.writeCache()
      if (!useUserStore().isLoggedIn) return
      // 186：字体白名单已与前端选项对齐，所有字体键都可正常写账号（跨设备同步）
      const patch: UiPrefPatch = {
        ideFontSize: this.fontSize,
        ideTheme: this.theme,
        ideFontFamily: this.fontFamily,
        ideLayout: this.layout,
      }
      try {
        await saveUiPrefs(patch)
      } catch {
        // 请求拦截器已提示；本地已缓存，界面不回退
      }
    },

    /** 代码模板改动：立即更新内存 + 本地缓存，写账号做防抖（避免逐字打请求）。 */
    setCodeTemplate(lang: string, text: string): void {
      const key = normLang(lang)
      if (!key) return
      this.codeTemplates = { ...this.codeTemplates, [key]: text }
      this.writeCache()
      this.schedulePersistTemplates()
    },

    /** 把某语言模板恢复为内置默认。 */
    resetCodeTemplate(lang: string): void {
      const key = normLang(lang)
      if (!key) return
      this.codeTemplates = { ...this.codeTemplates, [key]: DEFAULT_CODE_TEMPLATES[key] ?? '' }
      this.writeCache()
      this.schedulePersistTemplates()
    },

    schedulePersistTemplates(): void {
      if (tplPersistTimer) clearTimeout(tplPersistTimer)
      tplPersistTimer = setTimeout(() => {
        tplPersistTimer = null
        void this.persistTemplates()
      }, 600)
    },

    /** 写账号保存代码模板（局部覆盖，不影响其它字段）；未登录仅本地缓存。 */
    async persistTemplates(): Promise<void> {
      if (!useUserStore().isLoggedIn) return
      try {
        await saveUiPrefs({ codeTemplates: { ...this.codeTemplates } })
      } catch {
        // 静默：本地已缓存
      }
    },

    setFontSize(n: number) {
      this.fontSize = clampFontSize(n)
      void this.persist()
    },

    setFontFamily(v: string) {
      this.fontFamily = validFontFamily(v)
      void this.persist()
    },

    setTheme(v: IdeTheme) {
      this.theme = validTheme(v)
      void this.persist()
    },

    /**
     * 切换 IDE 布局档位（190）。
     * 进入全屏时记住当前档（`_prevLayout`），供「退出全屏」还原；
     * 本地缓存 +（登录时）写账号，跨设备同步。
     */
    setLayout(v: IdeLayout) {
      const next = validLayout(v)
      if (next === 'fullscreen' && this.layout !== 'fullscreen') {
        this._prevLayout = this.layout
      }
      this.layout = next
      void this.persist()
    },

    setDefaultOpen(v: boolean) {
      this.defaultOpen = !!v
      try {
        localStorage.setItem(DEFAULT_OPEN_KEY, this.defaultOpen ? '1' : '0')
      } catch {
        // ignore
      }
    },

    /** 退出全屏：回到进入全屏前的档（默认 normal）。 */
    exitFullscreen() {
      this.setLayout(this._prevLayout ?? DEFAULT_LAYOUT)
    },
  },
})
