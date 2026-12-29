import { randomUuid } from '@/utils/uuid'
import { computed, inject, onBeforeUnmount, onMounted, provide, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import request, { TOKEN_KEY } from '@/api/request'
import { useSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'

interface Attempt {
  status: string
  passed: number
  cases: number
  recordId: number
  submittedAt: string
}
interface Performance {
  accepted: boolean
  passed: number
  cases: number
  seconds: number
}
export interface Match {
  id: number
  side: 'A' | 'B'
  difficulty: number
  opponentId: number
  opponent: string
  roundSeconds: number
  endsAt: string
  serverTime: string
  problem: { id: number; pid: string; title: string; content: string; antiAiHint?: string | null }
  attempts: Attempt[]
  outcome: null | {
    rating: { winner: 'A' | 'B' | 'draw' | 'void'; reason: string; deltaA: number | null; deltaB: number | null }
    a: Performance
    b: Performance
  }
}
interface State {
  enabled: boolean
  classRestricted?: boolean
  queued: boolean
  waitSeconds: number
  roundMinutes: number[]
  match: Match | null
}

const sessionKey = Symbol('duel session')

export function useDuelSession() {
  return inject<ReturnType<typeof provideDuelSession>>(sessionKey)!
}

export function formatDuration(seconds: number) {
  const total = Math.floor(seconds)
  return [Math.floor(total / 60), total % 60].map(value => String(value).padStart(2, '0')).join(':')
}

export function provideDuelSession() {
  const route = useRoute()
  const router = useRouter()
  const settingsStore = useSettingsStore()
  const user = useUserStore()
  const state = ref<State>()
  const now = ref(Date.now())
  const clockOffset = ref(0)
  const queueStart = ref(0)
  const busy = ref(false)
  const failed = ref(false)
  const loading = ref(true)
  const queued = computed(() => user.isLoggedIn && state.value?.queued)
  const inDuelSection = computed(() => ['duels', 'ladder', 'duel-history'].includes(String(route.name)))
  const waitLabel = computed(() => formatDuration(Math.max(0, (now.value - queueStart.value) / 1000)))

  const entryAt = ref(0)
  const entrySeconds = computed(() => entryAt.value ? Math.max(1, Math.ceil((entryAt.value - now.value) / 1000)) : 0)
  const canEnableNotifications = ref(typeof Notification !== 'undefined' && Notification.permission === 'default')
  let entryTimer = 0
  let notification: Notification | undefined
  let audio: AudioContext | undefined
  let previousTitle: string | undefined
  const matchTitle = '匹配成功 · OJTime'

  async function enableNotifications() {
    try { await Notification.requestPermission() }
    catch { /* The browser can block permission prompts. */ }
    finally { canEnableNotifications.value = Notification.permission === 'default' }
  }

  function unlockSound() {
    if (typeof AudioContext === 'undefined') return
    audio ??= new AudioContext()
    if (audio.state === 'suspended') void audio.resume().catch(() => {})
  }

  function playMatchSound() {
    if (!audio || audio.state !== 'running') return
    const context = audio
    for (const [index, frequency] of [523.25, 659.25, 783.99].entries()) {
      const start = context.currentTime + index * 0.12
      const tone = context.createOscillator()
      const volume = context.createGain()
      tone.frequency.value = frequency
      volume.gain.setValueAtTime(0.001, start)
      volume.gain.exponentialRampToValueAtTime(0.14, start + 0.025)
      volume.gain.exponentialRampToValueAtTime(0.001, start + 0.21)
      tone.connect(volume).connect(context.destination)
      tone.start(start)
      tone.stop(start + 0.22)
    }
  }

  function clearAttention() {
    if (previousTitle !== undefined && document.title === matchTitle) document.title = previousTitle
    previousTitle = undefined
    notification?.close()
    notification = undefined
  }

  function enterMatch() {
    window.clearTimeout(entryTimer)
    entryAt.value = 0
    if (route.name !== 'duels') {
      void router.replace('/duels').then(() => {
        if (!inactive && document.hidden && previousTitle !== undefined && document.title !== matchTitle) {
          previousTitle = document.title
          document.title = matchTitle
        }
      })
    }
  }

  function announceMatch(match: Match) {
    entryAt.value = now.value + 3000
    entryTimer = window.setTimeout(enterMatch, 3000)
    playMatchSound()
    if (!document.hidden) return
    previousTitle = document.title
    document.title = matchTitle
    window.focus()
    if (typeof Notification === 'undefined' || Notification.permission !== 'granted') return
    try {
      notification = new Notification('双人对战匹配成功', {
        body: '点击返回 OJTime，进入对局。',
        tag: 'ojtime-duel-' + match.id,
        silent: true,
      })
      notification.onclick = () => {
        window.focus()
        clearAttention()
        enterMatch()
      }
    } catch { /* Some browsers require a service worker for desktop notifications. */ }
  }

  function onVisibilityChange() {
    if (!document.hidden) clearAttention()
  }

  let poll = 0
  let clock = 0
  let updating = false
  let revision = 0
  let ticket = randomUuid()
  let inactive = false
  const reloadKey = 'ojtime:duel:reload'


  function leavePage() {
    if (inactive) return
    inactive = true
    revision++
    const authToken = localStorage.getItem(TOKEN_KEY)
    if (!authToken || (!queued.value && !busy.value && !updating)) return
    // A document may be destroyed before Axios finishes. Keep this tab's departure in flight.
    void fetch('/api/duels/queue/pause?ticket=' + ticket, {
      method: 'POST',
      headers: { Authorization: 'Bearer ' + authToken },
      keepalive: true,
    }).catch(() => { /* The server expires missing heartbeats. */ })
  }

  function hidePage() {
    if (queued.value || busy.value || updating) {
      try { sessionStorage.setItem(reloadKey, ticket) } catch { /* Storage is optional. */ }
    }
    leavePage()
  }

  function showPage(event: PageTransitionEvent) {
    if (!event.persisted) return
    inactive = false
    ticket = randomUuid()
    void refresh()
  }

  async function enterPage() {
    let previous: string | null = null
    try {
      const navigation = performance.getEntriesByType('navigation')[0] as PerformanceNavigationTiming
      if (navigation?.type === 'reload') previous = sessionStorage.getItem(reloadKey)
      sessionStorage.removeItem(reloadKey)
    } catch { /* Continue with a normal status request. */ }
    if (!previous) return refresh()
    busy.value = true
    try {
      const next = await request.post<unknown, State>('/duels/queue/resume', null, {
        params: { previous, ticket },
      })
      if (!inactive) apply(next)
    } catch {
      failed.value = true
    } finally {
      busy.value = false
      loading.value = false
    }
  }

  function apply(next: State) {
    now.value = Date.now()
    if (next.queued && (!queued.value || Math.abs(now.value - queueStart.value - next.waitSeconds * 1000) > 1500)) {
      queueStart.value = now.value - next.waitSeconds * 1000
    }
    if (next.match) {
      clockOffset.value = Date.parse(next.match.serverTime) - now.value
    }
    const previous = state.value
    state.value = next.match?.outcome && route.name !== 'duels' ? { ...next, match: null } : next
    settingsStore.setDuelAvailability(next.enabled || next.classRestricted === true)
    if (next.match && !next.match.outcome && previous &&
        previous.match?.id !== next.match.id) {
      announceMatch(next.match)
    }
  }

  async function refresh() {
    if (!user.isLoggedIn || inactive || updating || busy.value) return
    updating = true
    const startedRevision = revision
    try {
      const next = await request.get<unknown, State>('/duels', {
        params: { matchId: state.value?.match?.id, ticket },
      })
      if (revision === startedRevision) {
        apply(next)
        failed.value = false
      }
    } catch {
      if (revision === startedRevision) failed.value = true
    } finally {
      loading.value = false
      updating = false
    }
  }

  async function updateQueue(join: boolean) {
    const startedRevision = revision + 1
    if (join) unlockSound()
    busy.value = true
    revision++
    try {
      if (join) ticket = randomUuid()
      const options = { params: { ticket } }
      const next = join
        ? await request.post<unknown, State>('/duels/queue', null, options)
        : await request.delete<unknown, State>('/duels/queue', options)
      if (!inactive && revision === startedRevision) apply(next)
      failed.value = false
    } catch {
      // 请求层显示错误，轮询会同步实际状态。
    } finally {
      busy.value = false
    }
  }

  function dismissResult() {
    const current = state.value
    if (!current?.match?.outcome) return
    revision++
    state.value = { ...current, match: null }
  }

  watch(() => route.name, (_, previous) => {
    if (previous === 'duels') dismissResult()
  })
  watch(inDuelSection, (entered) => {
    if (entered) void refresh()
  })
  watch(() => user.token, (token) => {
    revision++
    state.value = undefined
    window.clearTimeout(entryTimer)
    entryAt.value = 0
    clearAttention()
    if (token) void refresh()
  })

  onMounted(() => {
    document.addEventListener('visibilitychange', onVisibilityChange)
    window.addEventListener('pagehide', hidePage)
    window.addEventListener('pageshow', showPage)
    void enterPage()
    poll = window.setInterval(() => {
      if (queued.value || inDuelSection.value) void refresh()
    }, 3000)
    clock = window.setInterval(() => { now.value = Date.now() }, 200)
  })
  onBeforeUnmount(() => {
    document.removeEventListener('visibilitychange', onVisibilityChange)
    window.clearTimeout(entryTimer)
    clearAttention()
    if (audio) void audio.close().catch(() => {})
    window.removeEventListener('pagehide', hidePage)
    window.removeEventListener('pageshow', showPage)
    leavePage()
    window.clearInterval(poll)
    window.clearInterval(clock)
  })

  const session = { dismissResult, state, now, clockOffset, busy, failed, loading, queued, waitLabel, refresh, updateQueue, entrySeconds, enterMatch, canEnableNotifications, enableNotifications }
  provide(sessionKey, session)
  return session
}
