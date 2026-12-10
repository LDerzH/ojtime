import { defineStore } from 'pinia'
import { login as loginApi, me as meApi, impersonate as impersonateApi } from '@/api/auth'
import { getMyRealname } from '@/api/realname'
import { TOKEN_KEY } from '@/api/request'

/** 代登时暂存站长原 token 的 localStorage key */
export const IMPERSONATE_BACKUP_KEY = 'ojtime_impersonate_backup'
import { hasAnyManagement } from '@/utils/perm'
import { useFeaturesStore } from '@/stores/features'
import type { LoginRequest, RealnameMeVO, UserInfo } from '@/types/api'

interface UserState {
  /** JWT accessToken */
  token: string
  /** 当前用户信息 */
  userInfo: UserInfo | null
  /** 我的实名认证详情（阶段49；由 /api/realname/me 懒加载缓存） */
  realnameMe: RealnameMeVO | null
}

/**
 * 用户状态：登录态 / token / 用户信息。
 *
 * token 持久化到 localStorage，页面刷新后恢复登录态；
 * 用户信息不持久化，刷新后由需要时重新拉取（或由路由守卫触发）。
 */
export const useUserStore = defineStore('user', {
  state: (): UserState => ({
    token: localStorage.getItem(TOKEN_KEY) ?? '',
    userInfo: null,
    realnameMe: null,
  }),

  getters: {
    isLoggedIn: (state) => !!state.token,
    /** 展示名：真实姓名 > 用户名 */
    displayName: (state) => state.userInfo?.realname || state.userInfo?.username || '',
    /** 当前用户权限点集合 */
    permissions: (state) => state.userInfo?.permissions ?? [],
    /** 是否具备某权限点（如 can('problem.create')）；传数组时命中任一即真 */
    can:
      (state) =>
      (key: string | readonly string[]) => {
        const perms = state.userInfo?.permissions ?? []
        if (typeof key === 'string') return perms.includes(key)
        return key.some((k) => perms.includes(k))
      },
    /**
     * 是否拥有任意「管理类」权限点（= 应否显示「管理」入口）。
     * 与后端 /api/admin/** 的 URL 级闸门判定一致；纯学生（仅默认 4 点）为 false。
     */
    hasAnyManagement: (state) => hasAnyManagement(state.userInfo?.permissions),
    /**
     * 是否「教师/管理员身份」：持 identity.teacher 或 identity.admin（站长口径）。
     * 用于「学生专属入口」（如“我的训练”）隐藏，以及“有训练计划”提醒的展示判断。
     * 注意：不能用 hasAnyManagement（学生会持大量基础权限点，会被误判为管理）。
     */
    isTeacherIdentity: (state): boolean => {
      const perms = state.userInfo?.permissions ?? []
      return perms.includes('identity.teacher') || perms.includes('identity.admin')
    },
    /** 实名状态（0/1/2/3）；未知为 null */
    realnameStatus: (state): number | null => state.userInfo?.realnameStatus ?? null,    /**
     * 是否豁免实名门禁。优先用 /api/realname/me 返回的 exempt（后端唯一权威判定）；
     * 未加载时回退为「站点所有者 或 持有 user.manage / realname.review」（与后端 isExempt 一致）。
     */
    isRealnameExempt: (state): boolean => {
      if (state.realnameMe) return !!state.realnameMe.exempt
      const perms = state.userInfo?.permissions ?? []
      return (
        state.userInfo?.isOwner === true ||
        perms.includes('user.manage') ||
        perms.includes('realname.review')
      )
    },
    /** 是否处于站长代登状态（当前身份是用代登登入的） */
    isImpersonating: (state): boolean => !!state.token && !!localStorage.getItem(IMPERSONATE_BACKUP_KEY),
  },

  actions: {
    setToken(token: string) {
      this.token = token
      if (token) {
        localStorage.setItem(TOKEN_KEY, token)
      } else {
        localStorage.removeItem(TOKEN_KEY)
      }
    },

    setUserInfo(info: UserInfo | null) {
      this.userInfo = info
    },

    /** 缓存实名详情（由实名页 / 路由守卫拉取后写入） */
    setRealnameMe(info: RealnameMeVO | null) {
      this.realnameMe = info
    },

    /** 登录：保存 token + 拉取用户信息 */
    async login(payload: LoginRequest) {
      const res = await loginApi(payload)
      this.setToken(res.accessToken)
      // 拉取完整用户信息；失败不影响登录态
      try {
        await this.fetchMe()
      } catch {
        // 忽略：登录本身已成功
      }
      return res
    },

    /** 拉取当前登录用户信息 */
    async fetchMe() {
      const info = await meApi()
      this.setUserInfo(info)
      return info
    },

    /** 拉取并缓存我的实名详情（失败时抛出，由调用方决定是否降级） */
    async fetchRealnameMe() {
      const info = await getMyRealname()
      this.setRealnameMe(info)
      return info
    },

    /** 登出：清空本地状态 */
    logout() {
      this.setToken('')
      this.setUserInfo(null)
      this.setRealnameMe(null)
      // 清掉上个用户的可用功能缓存（阶段68）
      useFeaturesStore().reset()
      // 退出代登遗留的备份也一并清掉
      localStorage.removeItem(IMPERSONATE_BACKUP_KEY)
    },

    /**
     * 站长代登：保存当前（站长）token 到备份，再以目标用户身份登录。
     * 仅站点所有者可用（后端硬校验）。
     */
    async impersonateUser(userId: number) {
      const res = await impersonateApi(userId)
      // 首次代登时保存站长自己的 token（若已在代登中则不覆盖）
      if (!localStorage.getItem(IMPERSONATE_BACKUP_KEY)) {
        localStorage.setItem(IMPERSONATE_BACKUP_KEY, this.token)
      }
      this.setToken(res.accessToken)
      useFeaturesStore().reset()
      try {
        await this.fetchMe()
      } catch {
        // 忽略
      }
      return res
    },

    /** 退出代登：恢复站长自己的 token 与身份。 */
    async stopImpersonate() {
      const backup = localStorage.getItem(IMPERSONATE_BACKUP_KEY)
      if (!backup) return
      localStorage.removeItem(IMPERSONATE_BACKUP_KEY)
      this.setToken(backup)
      useFeaturesStore().reset()
      try {
        await this.fetchMe()
      } catch {
        // 忽略
      }
    },
  },
})
