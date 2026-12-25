import { defineStore } from 'pinia'
import { getMyFeatures } from '@/api/feature'
import { useUserStore } from '@/stores/user'

/**
 * 「我的可用功能」状态（阶段68）：按班级开关控制前端功能显隐。
 *
 * - 登录后由路由守卫调用 {@link load} 拉取（幂等：同一登录态只拉一次，force 可强制刷新）。
 * - 教师/管理员后端恒返回全部可用；学生按所在班级并集。
 * - 目前有 shop（商城/兑换）与 ai（AI 答疑）；哇点中心（/coin）、AI 兑换次数等入口按 shop 开关联动（153），
 *   AI 答疑气泡 / /ai 页面 / AI 次数兑换按 ai 开关联动。
 *
 * 关键（153 修复）：已拿到的 features 会持久化到 localStorage，启动时用缓存初始化；
 * 已登录但请求失败 / 401 / 403 时，**保留上一次已知值**，绝不静默降级成「全部可用」，
 * 否则被禁用班级的学生在弱网/接口异常时会漏过门禁。
 */

/** 默认值（后端不可用 / 未登录时兜底：默认可用） */
const DEFAULTS: Record<string, boolean> = {
  shop: true,
  ai: true,
}

/** localStorage 缓存键 */
const CACHE_KEY = 'ojtime_features'

/** 读取本地缓存（损坏 / 缺失返回 null）。 */
function readCache(): Record<string, boolean> | null {
  try {
    const raw = localStorage.getItem(CACHE_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw) as unknown
    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
      return { ...DEFAULTS, ...(parsed as Record<string, boolean>) }
    }
  } catch {
    // 缓存损坏：忽略，按无缓存处理
  }
  return null
}

/** 写入本地缓存（写失败静默，如隐私模式）。 */
function writeCache(features: Record<string, boolean>) {
  try {
    localStorage.setItem(CACHE_KEY, JSON.stringify(features))
  } catch {
    // 忽略
  }
}

/** 清除本地缓存。 */
function clearCache() {
  try {
    localStorage.removeItem(CACHE_KEY)
  } catch {
    // 忽略
  }
}

interface FeaturesState {
  /** 是否已有「已知值」（来自缓存或本次会话拉取）——供路由守卫判定 */
  loaded: boolean
  /** 本会话已拉取时对应的登录 token（token 变化即需重新拉取）；内存态，不持久化 */
  fetchedToken: string | null
  /** feature → 是否可用（缺省 = 可用） */
  features: Record<string, boolean>
}

export const useFeaturesStore = defineStore('features', {
  state: (): FeaturesState => {
    const cached = readCache()
    return {
      loaded: cached !== null,
      fetchedToken: null,
      features: cached ?? { ...DEFAULTS },
    }
  },

  getters: {
    /** 商城功能是否可用 */
    shopEnabled: (state): boolean => state.features.shop !== false,
    /** AI 答疑是否可用 */
    aiEnabled: (state): boolean => state.features.ai !== false,
    /** 某功能是否可用（未取到 → 默认可用） */
    isEnabled: (state) => (key: string): boolean => state.features[key] !== false,
  },

  actions: {
    /**
     * 拉取可用功能（幂等：同一登录态只拉一次；force=true 强制刷新）。
     *
     * - 未登录：保持默认（可用）兜底，不发请求。
     * - 已登录且成功：更新并持久化到 localStorage。
     * - 已登录但失败 / 401 / 403：保留上一次已知值（缓存），绝不降级成「全部可用」。
     */
    async load(force = false) {
      const userStore = useUserStore()
      const token = userStore.token || ''

      // 幂等：同一登录态已拉取过则跳过（force 可强制刷新）
      if (!force && this.fetchedToken === token && this.loaded) return

      // 未登录：保持默认可用（游客不可能是「某班学生」，无需门禁）
      if (!token) {
        if (!this.loaded) this.features = { ...DEFAULTS }
        this.loaded = true
        this.fetchedToken = ''
        return
      }

      try {
        const data = await getMyFeatures()
        this.features = { ...DEFAULTS, ...(data || {}) }
        writeCache(this.features)
      } catch {
        // 已登录但请求失败 / 401 / 403：保留上一次已知值，绝不降级成「全部可用」
        const cached = readCache()
        if (cached) {
          this.features = cached
        } else {
          console.warn('[features] 拉取「我的可用功能」失败，暂按默认（全部可用）处理')
          this.features = { ...DEFAULTS }
        }
      } finally {
        this.loaded = true
        this.fetchedToken = token
      }
    },

    /** 重置（登出 / 代登时调用，避免上个用户的开关残留；同时清本地缓存） */
    reset() {
      this.loaded = false
      this.fetchedToken = null
      this.features = { ...DEFAULTS }
      clearCache()
    },
  },
})
