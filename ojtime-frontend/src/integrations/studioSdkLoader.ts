/**
 * Runtime loader for the decoupled @ojtime/studio-contest-sdk hosted by ojtime-studio-engine.
 * Proprietary Contest Arena, Proctor Center, Post-Contest Analytics, and Studio Debug UI
 * live exclusively in the private ojtime-studio-engine repository.
 */
export interface MountedSdkHandle<T = Record<string, unknown>> {
  unmount: () => void
  update: (next: Partial<T>) => void
}

export interface ContestSdkModule {
  mountContestArena: (el: HTMLElement, adapter: Record<string, unknown>) => MountedSdkHandle
  mountContestProctor: (el: HTMLElement, adapter: Record<string, unknown>) => MountedSdkHandle
  mountContestAnalytics: (el: HTMLElement, adapter: Record<string, unknown>) => MountedSdkHandle
  mountStudioDebugPanel: (el: HTMLElement, adapter: Record<string, unknown>) => MountedSdkHandle
}

export class StudioSdkUnavailableError extends Error {
  constructor(message = 'Studio Contest SDK 服务暂不可用') {
    super(message)
    this.name = 'StudioSdkUnavailableError'
  }
}

const CSS_LINK_ID = 'ojtime-studio-contest-sdk-css'
let loadingPromise: Promise<ContestSdkModule> | null = null

function sdkBaseUrl(): string {
  const override = (import.meta.env.VITE_STUDIO_SDK_URL as string | undefined)?.trim()
  if (override) return override.replace(/\/+$/, '')
  return '/api/studio/sdk'
}

function ensureStylesheet(base: string) {
  if (typeof document === 'undefined') return
  if (document.getElementById(CSS_LINK_ID)) return
  const link = document.createElement('link')
  link.id = CSS_LINK_ID
  link.rel = 'stylesheet'
  link.href = `${base}/contest-sdk.css`
  document.head.appendChild(link)
}

export function loadStudioContestSdk(): Promise<ContestSdkModule> {
  if (loadingPromise) return loadingPromise
  const base = sdkBaseUrl()
  ensureStylesheet(base)
  loadingPromise = import(/* @vite-ignore */ `${base}/contest-sdk.js`)
    .then((mod) => mod as ContestSdkModule)
    .catch((err) => {
      loadingPromise = null
      throw new StudioSdkUnavailableError(
        err instanceof Error ? err.message : '无法加载 Studio Contest SDK',
      )
    })
  return loadingPromise
}
