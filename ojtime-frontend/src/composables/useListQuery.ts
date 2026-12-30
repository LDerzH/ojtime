import { nextTick, onScopeDispose, reactive, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

/**
 * 列表页 URL 查询参数同步（通用 composable）。
 *
 * 约定：
 * - 状态集中放一个 reactive state，键名即 URL 短名（page/size/kw/uid/pid…）；
 * - 值等于默认值 → 不写进 URL；未设置的 undefined → 不写进 URL；
 * - state 变化 → 自动写 URL（分页 push 历史，筛选 replace 历史，防抖键延迟写）；
 * - URL 变化（前进/后退/外部跳转）→ 反向同步回 state。
 *
 * 2026-10-20 修复事故：旧实现在组件 setup 里手写 `migrateLegacyQuery` 直接改 state，
 * 与「URL → state」反向同步赛跑，导致 `/records?problemId=807&userId=2` 这类旧参数名
 * 链接的筛选被覆盖成空值（显示全量记录、用户框显示 0），且新版构建里旧函数名被压缩擦除
 * 后连迁移都不再生效。现在统一由本 composable 的 `legacyMap` 在初始化阶段完成
 * 旧参数名 → 新短名迁移，并把 URL 上的旧键替换掉（replace，不新增历史）。
 */

/** 数组类型判断 */
function isArray(v: unknown): v is unknown[] {
  return Array.isArray(v)
}

/** 判断是否默认值（默认值 → 不写入 URL） */
function isDefault(val: unknown, defaultVal: unknown): boolean {
  if (val === undefined || val === null || val === '') return true
  if (isArray(val) && val.length === 0) return true
  // 与传入的实际默认值比较（而非硬编码空串）：这样 tm:'OR'、sort:'' 等
  // 非空字符串默认值也能正确判定为“默认”→ 不写入 URL。
  return val === defaultVal
}

/** 将值序列化为 URL query 字符串值，返回 undefined 表示不写 */
function serializeValue(val: unknown, defaultVal: unknown): string | undefined {
  if (isDefault(val, defaultVal)) return undefined

  if (isArray(val)) {
    return val.length ? val.join(',') : undefined
  }
  if (typeof val === 'boolean') {
    return val ? '1' : '0'
  }
  if (typeof val === 'number') {
    return String(val)
  }
  if (typeof val === 'string') {
    return val || undefined
  }
  return undefined
}

/** 从 URL query 反序列化为 state 值 */
function deserializeValue(raw: string | string[] | undefined, defaultVal: unknown): unknown {
  if (raw == null || raw === '') return defaultVal

  // 数组类型：逗号分隔
  if (isArray(defaultVal)) {
    const str = Array.isArray(raw) ? raw.join(',') : raw
    if (!str) return []
    const parts = str.split(',')
    // 判断元素类型：先看默认值数组首元素；
    // 若默认值是空数组（首元素 undefined，无法表达类型），则按内容推断：
    // 全部是纯数字 → 数字数组，否则字符串数组。
    const first = (defaultVal as unknown[])[0]
    const isNumberArray =
      typeof first === 'number'
        ? true
        : first === undefined && parts.every((p) => p !== '' && !Number.isNaN(Number(p)))
    if (isNumberArray) {
      return parts.map((p) => Number(p)).filter((n) => !Number.isNaN(n))
    }
    return parts
  }

  const str = Array.isArray(raw) ? raw[0] : raw

  // 布尔
  if (typeof defaultVal === 'boolean') {
    return str === '1' || str === 'true'
  }
  // 数字
  if (typeof defaultVal === 'number') {
    const n = Number(str)
    return Number.isNaN(n) ? defaultVal : n
  }
  // 字符串
  if (typeof defaultVal === 'string') {
    return str
  }
  // 默认值为 undefined（“未设置”哨兵，无法从中得知类型）：
  // 按内容推断——纯数字则转 number（如 uid/cid/pid），否则保留字符串。
  // 注意：若无此分支，undefined 默认值会走最后 return str 变成字符串，
  // 导致 “2”（字符串） !== 2（数字）类比较出错（如误判“查看他人记录”）。
  if (defaultVal === undefined && str !== '' && !Number.isNaN(Number(str))) {
    return Number(str)
  }
  return str
}

export interface UseListQueryOptions<T extends Record<string, unknown>> {
  /** 默认值集合（键名 = URL 短名） */
  defaults: T
  pageSizes?: number[]
  replacePage?: boolean
  /** 防抖写入 URL 的键（如关键字输入） */
  debounceKeys?: string[]
  /** 防抖毫秒数，默认 300 */
  debounceMs?: number
  /** 自定义序列化（键 → URL 字符串；返回 undefined 表示不写） */
  serialize?: Partial<Record<keyof T, (v: unknown) => string | undefined>>
  /** 自定义反序列化（URL 字符串 → 值） */
  deserialize?: Partial<Record<keyof T, (v: string) => unknown>>
  /**
   * 旧参数名 → 新短名 的兼容映射（如 { userId: 'uid', problemId: 'pid' }）。
   * 初始化时若 URL 用的是旧名、且新短名未出现在 URL 里，则把旧值迁移过来，
   * 并把 URL 上的旧键替换成新短名（replace）——不回退、不丢筛选。
   */
  legacyMap?: Record<string, keyof T & string>
}

export interface UseListQueryReturn<T extends Record<string, unknown>> {
  state: T
  pageSizes: number[]
  fitPage: (total: number) => boolean
  reset: () => void
  syncUrl: (mode?: 'push' | 'replace') => void
}

export function useListQuery<T extends Record<string, unknown>>(
  options: UseListQueryOptions<T>,
): UseListQueryReturn<T> {
  const { defaults, debounceKeys = [], debounceMs = 300, legacyMap } = options

  const route = useRoute()
  const router = useRouter()
  const pageSizes = options.pageSizes ?? [10, 20, 50]
  const path = route.path

  function readField(key: string) {
    const raw = route.query[key]
    const fallback = defaults[key]
    const value = deserializeValue(raw as string | string[] | undefined, fallback)
    if (key === 'page' && (!Number.isSafeInteger(value) || Number(value) < 1 || Number(value) > 1_000_000)) return fallback
    if (key === 'size' && options.pageSizes && !pageSizes.includes(Number(value))) return fallback
    return value
  }

  /** 旧参数名迁移结果（新短名 → 原始字符串），以及需要在 URL 上清掉的旧键 */
  const migrated: Record<string, string> = {}
  const legacyKeysToDrop: string[] = []
  if (legacyMap) {
    for (const [oldKey, newKey] of Object.entries(legacyMap)) {
      const raw = route.query[oldKey]
      if (Array.isArray(raw)) continue
      const str = typeof raw === 'string' ? raw.trim() : ''
      if (!str) continue
      // 新短名已有显式值 → 以新短名为准，旧键直接丢弃
      const nv = route.query[newKey]
      const existsNew = !(nv == null || nv === '' || Array.isArray(nv))
      if (!existsNew) migrated[newKey] = str
      legacyKeysToDrop.push(oldKey)
    }
  }

  // 从 URL 初始化 state
  function initState(): T {
    const state: Record<string, unknown> = { ...defaults }
    for (const key of Object.keys(defaults)) {
      const def = defaults[key as keyof T]
      let val = readField(key)
      // 旧参数名兼容：仅当新短名为空/默认时用旧值（不覆盖 URL 里的新写法）
      if (migrated[key] !== undefined && isDefault(val, def)) {
        val = deserializeValue(migrated[key], def)
      }
      state[key] = val
    }
    return state as T
  }

  const state = reactive(initState()) as T

  /** 构建 URL query 对象（只含非默认值） */
  function buildQuery(): Record<string, string> {
    const result: Record<string, string> = {}
    for (const key of Object.keys(defaults)) {
      const val = state[key as keyof T]
      const serialized = serializeValue(val, defaults[key as keyof T])
      if (serialized !== undefined) {
        result[key] = serialized
      }
    }
    return result
  }

  /** 判断 key 是否为分页字段 */
  function isPaginationKey(key: string): boolean {
    return key === 'page' || key === 'size'
  }

  let syncingFromRoute = false

  /** 比较当前 state 序列化结果与 route.query 是否相等，相等则跳过导航避免多余历史 */
  function queryMatchesRoute(): boolean {
    const built = buildQuery()
    // 旧参数名待清理 → 认为不相等（需要写一次 URL 把旧键换掉）
    if (legacyKeysToDrop.some((k) => route.query[k] != null)) return false
    const builtKeys = Object.keys(built)
    const routeKeys = Object.keys(route.query).filter(
      (k) => k in defaults && route.query[k] !== undefined && route.query[k] !== '',
    )
    if (builtKeys.length !== routeKeys.length) return false
    for (const k of builtKeys) {
      const rv = route.query[k]
      if (Array.isArray(rv)) {
        // 我们从不写数组到 URL，若 route.query 里有数组则必然不等
        return false
      }
      if (String(rv) !== built[k]) return false
    }
    return true
  }

  /** 写 URL（保留 URL 上不属于本列表的其它参数，如 ppid/ptitle） */
  function syncUrl(mode: 'push' | 'replace' = 'replace') {
    if (route.path !== path || queryMatchesRoute()) return
    const query: Record<string, string> = {}
    for (const [k, v] of Object.entries(route.query)) {
      if (k in defaults) continue // 本列表字段统一由 buildQuery 重建
      if (legacyKeysToDrop.includes(k)) continue // 旧参数名丢弃
      if (Array.isArray(v)) {
        if (v.length) query[k] = v.join(',')
      } else if (v != null && v !== '') {
        query[k] = v
      }
    }
    Object.assign(query, buildQuery())
    const nav = { path, query, hash: route.hash }
    if (mode === 'push') {
      void router.push(nav)
    } else {
      void router.replace(nav)
    }
  }

  const debounceTimers: Record<string, ReturnType<typeof setTimeout>> = {}

  function cancelDebounce() {
    for (const timer of Object.values(debounceTimers)) clearTimeout(timer)
  }
  onScopeDispose(cancelDebounce)

  function triggerSync(key: string) {
    if (debounceKeys.includes(key)) {
      if (debounceTimers[key]) clearTimeout(debounceTimers[key])
      debounceTimers[key] = setTimeout(() => {
        delete debounceTimers[key]
        // 防抖结束按最新 state 写 URL
        syncUrl('replace')
      }, debounceMs)
      return
    }
    syncUrl('replace')
  }

  // 监听 state 变化 → 写 URL
  // 注意：从 URL 反向同步 state 期间由 syncingFromRoute 抑制，避免死循环或参数丢失。
  //
  // ⚠️ 必须用 `() => ({ ...state })` 而不是直接传 `state`：
  // 直接传 reactive 对象 + deep 监听，在本项目里会与 route.query 反向同步打架，
  // 导致页码变更后 URL 写不进去（页签翻页 URL 不变、返回丢页码）。
  // 展开成普通对象后 watch 只在该对象的引用发生变化时触发，行为可控。
  //
  // 注：不需要 firstRun 守卫 —— `() => ({ ...state })` 不是 immediate，
  // 初始化时不会触发；反过来加了 firstRun 反而会把用户的「第一次翻页」吃掉。
  watch(
    () => ({ ...state }),
    (newVal, oldVal) => {
      if (syncingFromRoute) return

      // 找出变更的字段
      const changedKeys: string[] = []
      for (const key of Object.keys(defaults)) {
        const nv = newVal[key as keyof T]
        const ov = oldVal?.[key as keyof T]
        // 数组特殊比较
        if (isArray(nv) && isArray(ov)) {
          if (nv.length !== ov.length || nv.some((v, i) => v !== ov[i])) {
            changedKeys.push(key)
          }
        } else if (nv !== ov) {
          changedKeys.push(key)
        }
      }

      if (changedKeys.length === 0) return

      // 全部是分页字段 → push
      const allPagination = changedKeys.every(isPaginationKey)

      if (allPagination) {
        syncUrl(options.replacePage ? 'replace' : 'push')
      } else {
        // 筛选后从第一页开始，保持关键字输入的防抖策略。
        if ('page' in defaults && state.page !== 1) {
          syncingFromRoute = true
          ;(state as Record<string, unknown>).page = 1
          nextTick(() => { syncingFromRoute = false })
        }
        // 有筛选项变化：取第一个非分页字段的防抖策略
        const firstFilterKey = changedKeys.find((k) => !isPaginationKey(k))!
        triggerSync(firstFilterKey)
      }
    },
  )

  // 监听 route.query 变化（前进/后退）→ 同步回 state
  watch(
    () => route.query,
    () => {
      if (route.path !== path) return
      cancelDebounce()
      syncingFromRoute = true
      try {
        for (const key of Object.keys(defaults)) {
          ;(state as Record<string, unknown>)[key] = readField(key)
        }
      } finally {
        // nextTick 后解除标记：确保 state 变化触发的 watch 回调都已执行完并被抑制
        // 配合 queryMatchesRoute 双重保险，避免回退产生多余历史条目
        nextTick(() => { syncingFromRoute = false })
      }
    },
    { deep: true },
  )

  // 初始化：若 URL 用的是旧参数名，替换成新短名（保留其它参数，不新增历史）
  const invalidPage = ['page', 'size'].some(key =>
    key in defaults && route.query[key] != null && route.query[key] !== String(readField(key)),
  )
  if (invalidPage || legacyKeysToDrop.some((k) => route.query[k] != null)) {
    nextTick(() => syncUrl('replace'))
  }

  /** 重置为默认值 */
  function reset() {
    syncingFromRoute = true
    for (const key of Object.keys(defaults)) {
      ;(state as Record<string, unknown>)[key] = defaults[key as keyof T]
    }
    nextTick(() => {
      syncingFromRoute = false
      syncUrl('replace')
    })
  }

  // 删除末页最后一项或访问旧链接时，改到有效页并由路由监听器重新加载。
  function fitPage(total: number) {
    const last = Math.max(1, Math.ceil(total / Number(state.size)))
    if (Number(state.page) <= last) return true
    syncingFromRoute = true
    ;(state as Record<string, unknown>).page = last
    nextTick(() => { syncingFromRoute = false })
    syncUrl('replace')
    return false
  }

  return {
    state,
    pageSizes,
    fitPage,
    reset,
    syncUrl,
  }
}

export default useListQuery
