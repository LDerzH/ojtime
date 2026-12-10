import { ref } from 'vue'
import pmSound from '@/assets/pm.mp3'

/**
 * 站内信新消息提醒：提示音 + 系统桌面通知。
 *
 * 设计要点：
 * - **只在页面处于后台/未聚焦时**才弹系统通知；前台只响音 + 现有左下角悬浮卡片，避免打扰；
 * - 提示音全平台可用（含 Windows 7）；桌面通知走 Web Notification API，
 *   在 Win7 / 旧浏览器上可能不可用，此时静默降级，不影响提示音；
 * - 两个开关存 localStorage，默认都开；
 * - 同一批新消息只提醒一次（由调用方按「未读数是否增加」触发，不在轮询里重复触发）。
 */

const LS_SOUND = 'oj.pm.sound'
const LS_DESKTOP = 'oj.pm.desktop'

function readFlag(key: string, def: boolean): boolean {
  try {
    const v = localStorage.getItem(key)
    if (v === null) return def
    return v === '1'
  } catch {
    return def
  }
}

function writeFlag(key: string, v: boolean): void {
  try {
    localStorage.setItem(key, v ? '1' : '0')
  } catch {
    /* 隐私模式下可能抛错，忽略 */
  }
}

/** 提示音开关（默认开） */
export const soundEnabled = ref(readFlag(LS_SOUND, true))
/** 桌面通知开关（默认开） */
export const desktopEnabled = ref(readFlag(LS_DESKTOP, true))

export function setSoundEnabled(v: boolean): void {
  soundEnabled.value = v
  writeFlag(LS_SOUND, v)
  if (v) unlockAudio()
}

export function setDesktopEnabled(v: boolean): void {
  desktopEnabled.value = v
  writeFlag(LS_DESKTOP, v)
  if (v) void ensurePermission()
}

// ---------------- 提示音 ----------------

let audioEl: HTMLAudioElement | null = null
let audioUnlocked = false

/** 默认音量（解锁时会临时静音，所以需要这个常量反复恢复）
 *  站长 2026-10-21 反馈提示音太响，从 0.85 → 0.35 → 0.25。 */
const DEFAULT_VOLUME = 0.25

function getAudio(): HTMLAudioElement | null {
  if (typeof window === 'undefined') return null
  if (!audioEl) {
    audioEl = new Audio(pmSound)
    audioEl.preload = 'auto'
    audioEl.volume = DEFAULT_VOLUME
    audioEl.muted = false
  }
  return audioEl
}

/**
 * 解锁音频播放（浏览器自动播放限制）：
 * 首次用户交互后静音播放一次，之后即可随时播放。
 */
export function unlockAudio(): void {
  if (audioUnlocked) return
  const a = getAudio()
  if (!a) return
  const p = a.play()
  if (p && typeof p.then === 'function') {
    p.then(() => {
      a.pause()
      a.currentTime = 0
      // 无论成败，确保音量恢复正常
      a.volume = DEFAULT_VOLUME
      a.muted = false
      audioUnlocked = true
      console.log('[PM] 音频已解锁')
    }).catch(() => {
      // 解锁失败（未获得用户手势），保持未解锁，下次再试
      a.volume = DEFAULT_VOLUME
      a.muted = false
    })
  } else {
    a.volume = DEFAULT_VOLUME
    a.muted = false
    audioUnlocked = true
  }
}

// 全局只挂一次：首个用户交互即解锁
if (typeof document !== 'undefined') {
  const onFirst = () => {
    unlockAudio()
    document.removeEventListener('pointerdown', onFirst)
    document.removeEventListener('keydown', onFirst)
    document.removeEventListener('touchstart', onFirst)
  }
  document.addEventListener('pointerdown', onFirst, { passive: true })
  document.addEventListener('keydown', onFirst)
  document.addEventListener('touchstart', onFirst, { passive: true })
}

export function playSound(): void {
  if (!soundEnabled.value) return
  const a = getAudio()
  if (!a) return
  try {
    // 关键：解锁时会临时把音量设为 0，若那步异常中断，volume 可能停在 0
    // → 表现为“播了但没声音”。每次播放前强制恢复到正常音量。
    a.volume = DEFAULT_VOLUME
    a.muted = false
    a.currentTime = 0
    const p = a.play()
    if (p && typeof p.then === 'function') {
      p.then(() => {
        console.log('[PM] 播放成功, volume=', a.volume, 'muted=', a.muted, 'duration=', a.duration)
      }).catch((err) => {
        console.warn('[PM] 播放被拦截:', err?.name, err?.message)
      })
    }
  } catch (e) {
    console.warn('[PM] 播放异常:', e)
  }
}

/** 调试：取内部 audio 元素（自检用） */
export function getAudioElement(): HTMLAudioElement | null {
  return getAudio()
}

/** 调试：音频是否已解锁（自检用） */
export function isAudioUnlocked(): boolean {
  return audioUnlocked
}

// ---------------- 桌面通知 ----------------

/** 浏览器是否支持通知 */
export function notificationSupported(): boolean {
  return typeof window !== 'undefined' && 'Notification' in window
}

/** 当前通知权限 */
export function notificationPermission(): NotificationPermission | 'unsupported' {
  if (!notificationSupported()) return 'unsupported'
  return Notification.permission
}

/** 请求通知权限（只在 default 状态时弹系统询问） */
export async function ensurePermission(): Promise<boolean> {
  if (!notificationSupported()) return false
  if (Notification.permission === 'granted') return true
  if (Notification.permission === 'denied') return false
  try {
    const r = await Notification.requestPermission()
    return r === 'granted'
  } catch {
    return false
  }
}

/** 页面是否处于后台/未聚焦 */
export function isPageBackground(): boolean {
  if (typeof document === 'undefined') return false
  // document.hidden 最可靠（切换标签页/最小化时为 true）
  if (document.hidden) return true
  // 兼容：窗口被其他窗口遮挡/失焦时 hasFocus() 为 false
  if (typeof document.hasFocus === 'function') return !document.hasFocus()
  return false
}

interface NotifyOptions {
  sender: string
  preview: string
  onClick?: () => void
}

let lastNotification: Notification | null = null

/**
 * 弹出系统桌面通知。仅当：开关开启 + 权限已授予 + 页面在后台/未聚焦。
 * 返回是否真的弹了。
 */
export function showDesktopNotification(opts: NotifyOptions): boolean {
  if (!desktopEnabled.value) return false
  if (!notificationSupported()) return false
  if (Notification.permission !== 'granted') return false
  if (!isPageBackground()) return false

  try {
    // 关闭上一条，避免堆叠
    if (lastNotification) {
      try {
        lastNotification.close()
      } catch {
        /* 忽略 */
      }
    }
    const n = new Notification(`${opts.sender} 发来一条私信`, {
      body: opts.preview || '[新消息]',
      icon: '/favicon.ico',
      tag: 'ojtime-pm',
      // 静音系统通知自带音（我们有自己的提示音，避免双重响）
      silent: true,
    })
    n.onclick = () => {
      try {
        window.focus()
        opts.onClick?.()
        n.close()
      } catch {
        /* 忽略 */
      }
    }
    lastNotification = n
    return true
  } catch {
    return false
  }
}

export interface PmNotifyPayload {
  sender: string
  preview: string
  onClick?: () => void
}

/**
 * 统一的「新私信到达」处理入口：
 * 1) 响提示音（前台后台都响）
 * 2) 若页面在后台/未聚焦，再弹系统通知
 */
export function notifyNewPm(payload: PmNotifyPayload): void {
  playSound()
  showDesktopNotification(payload)
}
