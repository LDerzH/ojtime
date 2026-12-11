import { defineStore } from 'pinia'
import { getDisplayedBadges } from '@/api/badge'
import type { BadgeLiteVO, BadgeVO } from '@/types/api'

interface BadgeState {
  /** userId → 佩戴中的徽章（缓存） */
  cache: Record<number, BadgeLiteVO[]>
  cheaters: Record<number, number>
  loadedAt: Record<number, number>
  /** 待批量拉取的 userId 队列 */
  pending: number[]
  /** 防抖定时器句柄 */
  timer: ReturnType<typeof setTimeout> | null
}

/**
 * 名字旁徽章缓存：按 userId 批量拉取「佩戴中」的徽章，避免列表 N+1。
 *
 * <p>{@link ensure} 会在短防抖窗口内合并同一页内多个用户名的请求，
 * 一次 {@code GET /api/badges/displayed?userIds=...} 拉全。</p>
 */
export const useBadgeStore = defineStore('badges', {
  state: (): BadgeState => ({
    cache: {},
    cheaters: {},
    loadedAt: {},
    pending: [],
    timer: null,
  }),

  actions: {
    /** 读取缓存（未加载返回 undefined，加载中/无徽章返回 []）。 */
    get(userId?: number | null): BadgeLiteVO[] | undefined {
      if (userId === null || userId === undefined) return undefined
      return this.cache[userId]
    },

    /** 确保某用户的佩戴徽章已加载（命中缓存即返回）。 */
    ensure(userId?: number | null) {
      if (userId === null || userId === undefined) return
      if (this.cache[userId] !== undefined && Date.now() - (this.loadedAt[userId] ?? 0) < 60000) return
      delete this.cache[userId]
      if (!this.pending.includes(userId)) this.pending.push(userId)
      this.schedule()
    },

    schedule() {
      if (this.timer) return
      this.timer = setTimeout(() => {
        this.timer = null
        void this.flush()
      }, 40)
    },

    async flush() {
      const ids = [...new Set(this.pending)]
      this.pending = []
      const uncached = ids.filter((id) => this.cache[id] === undefined)
      const need = uncached.slice(0, 200)
      if (uncached.length > 200) {
        this.pending.push(...uncached.slice(200))
        this.schedule()
      }
      if (need.length === 0) return
      // 先占位，避免同一批重复请求
      need.forEach((id) => {
        this.cache[id] = []
        this.loadedAt[id] = Date.now()
      })
      try {
        const res = await getDisplayedBadges(need)
        for (const item of res) {
          this.cache[item.userId] = item.badges
          const until = Date.parse(item.cheaterUntil ?? '')
          if (until > Date.now()) {
            if (this.cheaters[item.userId] !== until) {
              window.setTimeout(() => {
                if (this.cheaters[item.userId] !== until) return
                delete this.cheaters[item.userId]
                this.invalidate(item.userId)
                this.ensure(item.userId)
              }, until - Date.now())
            }
            this.cheaters[item.userId] = until
          } else {
            delete this.cheaters[item.userId]
          }
        }
      } catch {
        // 失败保持空数组，错误提示由 request 拦截器统一弹出
      }
    },

    /** 本地更新某用户佩戴徽章（如本人设置后立刻生效）。 */
    setLocal(userId: number, badges: BadgeVO[] | BadgeLiteVO[]) {
      this.cache[userId] = badges
        .filter((b) => ('displayed' in b ? (b as BadgeVO).displayed : true))
        .map((b) => ({
          key: b.key,
          name: b.name,
          description: b.description,
          icon: b.icon,
          display: b.display,
          bgColor: b.bgColor ?? null,
          textColor: b.textColor ?? null,
          fontSize: b.fontSize ?? null,
          bold: b.bold ?? null,
        }))
    },

    /** 失效某用户缓存（下次 ensure 重新拉取）。 */
    invalidate(userId: number) {
      delete this.cache[userId]
      delete this.loadedAt[userId]
    },
  },
})
