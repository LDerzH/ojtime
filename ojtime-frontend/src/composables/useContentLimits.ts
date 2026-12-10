import { ref } from 'vue'
import { getLimits, type LimitMap } from '@/api/limit'

/**
 * 内容字数限制（阶段143）前端读取 composable。
 *
 * 模块级单例缓存：首次调用拉取一次 GET /api/limits，之后复用；失败不缓存，下次重试。
 * 各发布表单用 `of(key, fallback)` 取当前上限做 maxlength / 字数计数器。
 *
 * 计数口径与后端一致：按原始字符数（string.length），含 Markdown 符号 / 代码块 / 空白。
 */

/** 内置默认值（与后端 LimitSettings 默认一致，作为拉取失败 / 未配置时的兜底） */
export const LIMIT_DEFAULTS: Record<string, number> = {
  'limit.discussion.title': 100,
  'limit.discussion.content': 30000,
  'limit.discussion.reply': 30000,
  'limit.solution.title': 100,
  'limit.solution.content': 30000,
  'limit.pm.content': 5000,
  'limit.announcement.title': 100,
  'limit.announcement.content': 30000,
  'limit.report.reason': 500,
  'limit.clazz.name': 50,
  'limit.clazz.description': 1000,
  'limit.training.title': 100,
  'limit.training.description': 5000,
  'limit.contest.title': 100,
  'limit.problem.title': 100,
  'limit.problem.content': 100000,
  'limit.link.name': 50,
  'limit.link.description': 200,
  'limit.banner.title': 100,
  'limit.user.nickname': 30,
  'limit.user.signature': 200,
  'limit.record.code': 65536,
  'limit.realname.name': 64,
  'limit.file.name': 128,
}

const limits = ref<LimitMap>({})
let loaded = false
let inflight: Promise<void> | null = null

function ensure() {
  if (loaded || inflight) return
  inflight = getLimits()
    .then((m) => {
      limits.value = m || {}
      loaded = true
    })
    .catch(() => {
      /* 失败不置 loaded，允许下次重试；调用方回退默认值 */
    })
    .finally(() => {
      inflight = null
    })
}

/** 取某场景上限（数字）；未加载 / 非法时回退内置默认或指定 fallback。 */
export function limitOf(key: string, fallback?: number): number {
  ensure()
  const raw = limits.value?.[key]
  const n = raw != null ? Number(raw) : NaN
  if (Number.isFinite(n) && n > 0) return n
  if (fallback != null) return fallback
  return LIMIT_DEFAULTS[key] ?? 0
}

/** 供组件使用的响应式入口。 */
export function useContentLimits() {
  ensure()
  return { limits, of: limitOf }
}
