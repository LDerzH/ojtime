import { computed, onMounted, onUnmounted, ref } from 'vue'
import { listThreads } from '@/api/message'
import { TOKEN_KEY } from '@/api/request'
import { notifyNewPm } from '@/composables/usePmNotifier'
import type { ThreadVO } from '@/types/api'

/**
 * 私信未读的**全局共享**数据源（阶段：私信未读提醒 UI）。
 *
 * 站点里同时有两处要展示未读：顶栏用户名旁的小气泡（AppHeader）与
 * 左下角新消息悬浮窗（PmToast）。为避免两处各自轮询，这里用一个模块级单例：
 * 首个消费者挂载时启动轮询、最后一个卸载时停止轮询；所有消费者共享同一份
 * `threads` 响应式数据。
 *
 * 数据取自 `GET /api/messages/threads`（ThreadVO[]，含每个对端的 `unread`）。
 * 未登录（无 token）时不发请求；请求失败（401/403/网络）静默，不打扰用户。
 */

/** 轮询间隔：新消息更及时，又不过密 */
const POLL_MS = 15000

const threads = ref<ThreadVO[]>([])
let timer: number | null = null
let consumers = 0

/**
 * 上一次的快照：用来判断**是否真的有新消息到达**。
 * 不能只看未读总数：若用户正停在私信页，消息一到就被标记已读，
 * 总数可能根本不变 → 会漏提醒。因此同时比对「每个会话的 lastAt」。
 * 首次拉取时只记录、不提醒。
 */
let lastTotalUnread: number | null = null
let lastThreadStamp = ''

/**
 * 会话快照签名：只用「其他用户 + 最后消息时间」。
 *
 * ⚠️ 不能把 unread 放进去：用户读消息时 unread 会从 1→0 变化，
 * 会把“已读”误判成“新消息”，导致重复响铃。
 */
function threadSignature(): string {
  return threads.value
    .map((t) => `${t.otherUserId}@${t.lastAt}`)
    .sort()
    .join('|')
}

/** 去重：同一个「会话@时间」只提醒一次 */
const notifiedKeys = new Set<string>()

/** 键的保底容量：避免长时间累积内存 */
const MAX_NOTIFIED_KEYS = 500

/**
 * 限流：两次提醒之间的最小间隔（毫秒）。
 *
 * 防刷屏：对方连续发很多条时（每 15s 轮询只能发现一批，但用户可能频繁
 * 刷新/切页触发），这个间隔保证声音和通知不会连珠炮式弹出。
 */
const NOTIFY_COOLDOWN_MS = 5000

/** 上一次实际提醒的时间戳 */
let lastNotifyAt = 0

/** 冷却期内累积的新消息数（合并到下一次提醒里告知） */
let pendingCount = 0
/** 冷却期内的发送者（取最新一个） */
let pendingSender = ''
let pendingPreview = ''
/** 冷却结束后的补发定时器 */
let flushTimer: number | null = null

function isLoggedIn(): boolean {
  return !!localStorage.getItem(TOKEN_KEY)
}

/** 立即拉取一次会话列表（未登录则清空）。失败静默。 */
export async function refreshPmUnread(): Promise<void> {
  if (!isLoggedIn()) {
    threads.value = []
    return
  }
  try {
    threads.value = await listThreads()
  } catch {
    // 静默：403（未实名）、401、网络错误都不打扰用户
    return
  }
}

/**
 * 实际发出提醒（响铃 + 后台时系统通知）。
 * @param count 本次合并了多少条新消息（>1 时通知正文会标注）
 */
function fireNotify(sender: string, preview: string, count: number): void {
  lastNotifyAt = Date.now()
  const body = count > 1 ? `发来 ${count} 条新消息：${preview}` : preview
  notifyNewPm({
    sender,
    preview: body,
    onClick: () => {
      window.location.href = '/messages'
    },
  })
}

/**
 * 拉取会话列表，并在「有新消息」时触发提醒（提示音 + 后台时系统通知）。
 *
 * 说明：`refreshPmUnread` 保持纯拉取语义；本函数用于轮询，负责提醒的差量判断。
 * 未读**减少**（用户读了消息）或不变时都不响。
 */
async function pollAndNotify(): Promise<void> {
  const beforeTotal = lastTotalUnread
  const beforeStamp = lastThreadStamp
  await refreshPmUnread()
  if (!isLoggedIn()) {
    lastTotalUnread = null
    lastThreadStamp = ''
    return
  }
  const now = threads.value.reduce((s, t) => s + (t.unread || 0), 0)
  const stamp = threadSignature()
  // 首次拉取：只建立基线，不提醒
  if (beforeTotal === null) {
    lastTotalUnread = now
    lastThreadStamp = stamp
    return
  }
  lastTotalUnread = now
  lastThreadStamp = stamp

  // 判定“有新消息”：只看「未读增加」或「出现新的 会话@时间」。
  // 注意：已读（unread 变小）不构成新消息。
  if (now <= beforeTotal && stamp === beforeStamp) return

  // 取最新到达的会话（lastAt 最新的那个）
  const latest = threads.value
    .slice()
    .sort((a, b) => new Date(b.lastAt).getTime() - new Date(a.lastAt).getTime())[0]
  if (!latest) return

  // ⚠️ 方向判断：只有「对端发来的」才提醒。
  // 自己刚发出一条消息时，该会话的 lastAt 也会变（stamp 变），unread 却不增，
  // 若不看方向就会把自己发出的消息当成「对方给我发消息」弹窗（已踩过的坑）。
  if (latest.lastFromMe) return

  // 去重：同一个「会话@时间」只提醒一次（防轮询/已读抖动重复响铃）
  const key = `${latest.otherUserId}@${latest.lastAt}`
  if (notifiedKeys.has(key)) return
  notifiedKeys.add(key)
  if (notifiedKeys.size > MAX_NOTIFIED_KEYS) {
    // 超量后清空重置（实际使用中极少触发）
    notifiedKeys.clear()
    notifiedKeys.add(key)
  }
  const sender = latest.otherRealname || latest.otherUsername
  const preview = summarize(latest.lastContent)

  // ---- 限流控制（防刷屏）----
  const nowTs = Date.now()
  const sinceLast = nowTs - lastNotifyAt
  if (sinceLast < NOTIFY_COOLDOWN_MS) {
    // 冷却中：累积，等冷却结束合并提醒一次
    pendingCount += 1
    pendingSender = sender
    pendingPreview = preview
    if (flushTimer === null) {
      flushTimer = window.setTimeout(
        () => {
          flushTimer = null
          fireNotify(pendingSender, pendingPreview, pendingCount)
          pendingCount = 0
          pendingSender = ''
          pendingPreview = ''
        },
        NOTIFY_COOLDOWN_MS - sinceLast,
      )
    }
    return
  }
  lastNotifyAt = nowTs
  fireNotify(sender, preview, 1)
}

/** 通知里用的内容摘要（Markdown 简化 + 截断） */
function summarize(raw: string): string {
  if (!raw) return ''
  let s = raw.trim()
  if (/^(!\[[^\]]*\]\([^)]*\)\s*)+$/.test(s)) return '[图片]'
  s = s.replace(/!\[[^\]]*\]\([^)]*\)/g, '[图片]')
  s = s.replace(/\[([^\]]*)\]\([^)]*\)/g, '$1')
  s = s.replace(/[*`_~#]/g, '')
  s = s.replace(/\s+/g, ' ').trim()
  return s.length > 60 ? `${s.slice(0, 60)}…` : s
}

let pageHidden = false

/** 后台时的低频轮询间隔：保证切到后台也能收到新消息并弹系统通知 */
const POLL_MS_HIDDEN = 30000

/** 当前生效的轮询间隔 */
let currentInterval = POLL_MS

/** 按可见性选择轮询间隔（前台 15s 更及时；后台 30s 省资源但不停） */
function restartTimer(): void {
  if (timer !== null) {
    window.clearInterval(timer)
    timer = null
  }
  if (consumers <= 0) return
  currentInterval = pageHidden ? POLL_MS_HIDDEN : POLL_MS
  timer = window.setInterval(pollAndNotify, currentInterval)
}

function handleVisibility(): void {
  pageHidden = document.hidden
  if (consumers <= 0) return
  // 可见性变化：立即刷新一次（拿最新数据）+ 切到对应频率继续轮询
  void pollAndNotify()
  restartTimer()
}

// 全局只监听一次（模块级）
if (typeof document !== 'undefined') {
  document.addEventListener('visibilitychange', handleVisibility)
}

function ensurePolling(): void {
  if (timer !== null) return
  // 注意：后台也要轮询（否则切到后台收不到新消息，无法弹系统通知）
  void pollAndNotify()
  restartTimer()
}

function stopPolling(): void {
  if (timer !== null) {
    window.clearInterval(timer)
    timer = null
  }
}

/** 未读会话（unread>0），按最后消息时间倒序（最近的在最前） */
const unreadThreads = computed<ThreadVO[]>(() =>
  threads.value
    .filter((t) => t.unread > 0)
    .slice()
    .sort((a, b) => new Date(b.lastAt).getTime() - new Date(a.lastAt).getTime()),
)

/** 未读私信总条数（= 各对端未读之和，与 /api/messages/unread-count 语义一致） */
const totalUnread = computed(() => threads.value.reduce((s, t) => s + (t.unread || 0), 0))

/** 最近一条未读会话（悬浮窗展示用） */
const latestUnread = computed<ThreadVO | null>(() => unreadThreads.value[0] ?? null)

/**
 * 在组件 setup 中调用以接入共享未读数据。
 * 返回的 `threads` 是模块级共享 ref，多个组件读同一份。
 */
export function usePmUnread() {
  onMounted(() => {
    consumers += 1
    ensurePolling()
  })
  onUnmounted(() => {
    consumers = Math.max(0, consumers - 1)
    if (consumers === 0) stopPolling()
  })

  return {
    threads,
    unreadThreads,
    totalUnread,
    latestUnread,
    refresh: refreshPmUnread,
  }
}

/** 未读数展示文案：>99 → `99+` */
export function formatUnread(n: number): string {
  if (n <= 0) return ''
  return n > 99 ? '99+' : String(n)
}
