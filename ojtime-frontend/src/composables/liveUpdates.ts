import { TOKEN_KEY } from '@/api/request'
import { useUserStore } from '@/stores/user'
import { effectScope, watch, type EffectScope } from 'vue'

type Topic = 'attendance' | 'messages' | 'notices' | 'settings'
type Signal = Topic | 'ready' | 'ping'

const topics: Topic[] = ['attendance', 'messages', 'notices', 'settings']
const listeners = new Map<Topic, Set<() => void>>()
const ACTIVE_FALLBACK_MS = 20_000
const IDLE_THRESHOLD_MS = 10 * 60_000
const IDLE_MESSAGES_MS = 5 * 60_000
const STREAM_IDLE_MS = 32_000

let connection: AbortController | undefined
let channel: BroadcastChannel | undefined
let fallback: ReturnType<typeof setInterval> | undefined
let lastSignal = 0
let lastFallback = 0
let lastInteraction = 0
let lastMessages = 0
let lastSettings = 0
let token: string | null = null
let authScope: EffectScope | undefined
let denied = false

function refresh(topic?: Topic, degraded = false) {
  for (const kind of topic ? [topic] : topics) {
    const now = Date.now()
    if (kind === 'settings') {
      if (degraded && now - lastSettings < IDLE_MESSAGES_MS) continue
      lastSettings = now
    }
    if (kind === 'messages') lastMessages = now
    listeners.get(kind)?.forEach(callback => callback())
  }
}

function receive(signal: Signal) {
  if (localStorage.getItem(TOKEN_KEY) !== token) return
  lastSignal = Date.now()
  if (signal === 'ready') refresh()
  else if (signal !== 'ping') refresh(signal)
}

async function connect(signal: AbortSignal, notify: (event: Signal) => void) {
  let backoff = 1000
  while (!signal.aborted && token && localStorage.getItem(TOKEN_KEY) === token) {
    const attempt = new AbortController()
    const onStop = () => attempt.abort()
    signal.addEventListener('abort', onStop, { once: true })
    let lastData = Date.now()
    const watchdog = setInterval(() => {
      if (Date.now() - lastData > STREAM_IDLE_MS) attempt.abort()
    }, 5000)
    try {
      const response = await fetch('/api/live/updates', {
        headers: { Authorization: `Bearer ${token}`, Accept: 'text/event-stream' },
        signal: attempt.signal,
        cache: 'no-store',
      })
      if (response.status === 401 || response.status === 403) {
        denied = true
        return
      }
      if (!response.ok || !response.body || !response.headers.get('Content-Type')?.startsWith('text/event-stream')) {
        throw new Error('Live stream unavailable')
      }
      const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
      try {
        let buffer = ''
        let event = ''
        while (!attempt.signal.aborted) {
          const chunk = await reader.read()
          if (chunk.done) break
          lastData = Date.now()
          buffer += chunk.value
          let newline = buffer.indexOf('\n')
          while (newline !== -1) {
            const line = buffer.slice(0, newline).trimEnd()
            buffer = buffer.slice(newline + 1)
            if (line.startsWith('event:')) event = line.slice(6).trim()
            if (!line && event) {
              if (event === 'ready' || event === 'ping' || topics.includes(event as Topic)) {
                notify(event as Signal)
                backoff = 1000
              }
              event = ''
            }
            newline = buffer.indexOf('\n')
          }
        }
      } finally {
        await reader.cancel().catch(() => undefined)
        reader.releaseLock()
      }
    } catch {
      // The normal APIs remain available while the stream reconnects.
    } finally {
      clearInterval(watchdog)
      signal.removeEventListener('abort', onStop)
      attempt.abort()
    }
    if (signal.aborted) break
    await new Promise<void>(resolve => {
      const onAbort = () => {
        clearTimeout(timer)
        resolve()
      }
      const timer = setTimeout(() => {
        signal.removeEventListener('abort', onAbort)
        resolve()
      }, backoff + Math.random() * 500)
      signal.addEventListener('abort', onAbort, { once: true })
    })
    backoff = Math.min(backoff * 2, 60_000)
  }
}

function onInteraction() {
  const now = Date.now()
  const wasIdle = now - lastInteraction >= IDLE_THRESHOLD_MS
  lastInteraction = now
  if (wasIdle && !denied && now - lastSignal >= STREAM_IDLE_MS) {
    lastFallback = now
    refresh(undefined, true)
  }
}

function onVisibility() {
  if (document.hidden) return
  onInteraction()
  if (!denied && Date.now() - lastSignal >= STREAM_IDLE_MS
      && Date.now() - lastFallback >= ACTIVE_FALLBACK_MS) {
    lastFallback = Date.now()
    refresh(undefined, true)
  }
}

function start(userId: number) {
  token = localStorage.getItem(TOKEN_KEY)
  if (!token) return
  denied = false
  const abort = new AbortController()
  connection = abort
  lastSignal = lastFallback = lastInteraction = lastMessages = Date.now()
  lastSettings = 0

  if (typeof BroadcastChannel !== 'undefined' && navigator.locks) {
    const bus = new BroadcastChannel(`ojtime-live-${userId}`)
    channel = bus
    bus.onmessage = ({ data }) => {
      if (data === 'ready' || data === 'ping' || topics.includes(data)) receive(data)
    }
    void navigator.locks.request(`ojtime-live-${userId}`, { signal: abort.signal }, async () => {
      await connect(abort.signal, event => {
        if (!abort.signal.aborted) {
          receive(event)
          bus.postMessage(event)
        }
      })
    }).catch(() => undefined)
  } else {
    void connect(abort.signal, receive)
  }

  fallback = setInterval(() => {
    if (denied || localStorage.getItem(TOKEN_KEY) !== token) return
    const now = Date.now()
    const connected = now - lastSignal < STREAM_IDLE_MS
    const active = !document.hidden && now - lastInteraction < IDLE_THRESHOLD_MS
    if (!connected && active && now - lastFallback >= ACTIVE_FALLBACK_MS) {
      lastFallback = now
      refresh(undefined, true)
    } else if (now - lastMessages >= IDLE_MESSAGES_MS && (!connected || active)) {
      // Preserve background message reminders, including messages generated by older system paths.
      refresh('messages')
    }
  }, 5000)
  document.addEventListener('visibilitychange', onVisibility)
  window.addEventListener('focus', onVisibility)
  window.addEventListener('pointerdown', onInteraction, { passive: true })
  window.addEventListener('keydown', onInteraction)
}

function stop() {
  connection?.abort()
  connection = undefined
  channel?.close()
  channel = undefined
  clearInterval(fallback)
  document.removeEventListener('visibilitychange', onVisibility)
  window.removeEventListener('focus', onVisibility)
  window.removeEventListener('pointerdown', onInteraction)
  window.removeEventListener('keydown', onInteraction)
  token = null
}

export function subscribeLive(topic: Topic, callback: () => void): () => void {
  const callbacks = listeners.get(topic) ?? new Set()
  callbacks.add(callback)
  listeners.set(topic, callbacks)
  if (!authScope) {
    const user = useUserStore()
    authScope = effectScope(true)
    authScope.run(() => watch([() => user.token, () => user.userInfo?.id, () => user.realnameStatus], ([token, id]) => {
      stop()
      if (token && id != null) start(id)
    }, { immediate: true }))
  }
  return () => {
    callbacks.delete(callback)
    if (!callbacks.size) listeners.delete(topic)
    if (!listeners.size) {
      authScope?.stop()
      authScope = undefined
      stop()
    }
  }
}
