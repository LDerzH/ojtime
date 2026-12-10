import { TOKEN_KEY } from './request'
import type { ChatMessage } from '@/types/api'

/**
 * AI 答疑流式接口（阶段215）。
 *
 * 用 fetch + ReadableStream 读 SSE，边收边回调，前端能实时显示「思考过程」逐字冒出。
 * 不用 EventSource 的原因：EventSource 只支持 GET，而提问需要 POST 带 body。
 */

export interface StreamHandlers {
  /** 会话 id（先于正文到达） */
  onMeta?: (conversationId: number) => void
  /** 思考过程增量 */
  onReasoning?: (delta: string) => void
  /** 正文增量 */
  onContent?: (delta: string) => void
  /** 结束 */
  onDone?: (info: { provider?: string; model?: string; conversationId?: number }) => void
}

/** 流式提问；异常统一抛 Error（message 可直接展示）。 */
export async function aiChatStream(
  messages: ChatMessage[],
  problemId: number | null | undefined,
  conversationId: number | null | undefined,
  handlers: StreamHandlers,
  signal?: AbortSignal,
): Promise<void> {
  const token = localStorage.getItem(TOKEN_KEY)
  const resp = await fetch('/api/ai/chat/stream', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: JSON.stringify({
      messages: messages.map((m) => ({ role: m.role, content: m.content })),
      problemId: problemId ?? undefined,
      conversationId: conversationId ?? undefined,
    }),
    signal,
  })

  if (!resp.ok) {
    // 非 200：后端可能返回 JSON 错误体
    let msg = `请求失败（HTTP ${resp.status}）`
    try {
      const j = await resp.json()
      if (j?.message) msg = j.message
    } catch {
      /* 忽略 */
    }
    throw new Error(msg)
  }
  if (!resp.body) throw new Error('浏览器不支持流式响应')

  const reader = resp.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let failed: string | null = null
  /** 是否已收到 done 事件（业务上已完整结束） */
  let sawDone = false

  // SSE 分帧：以空行分隔事件，每帧可能有多个 data: 行
  for (;;) {
    let done: boolean
    let value: Uint8Array | undefined
    try {
      const r = await reader.read()
      done = r.done
      value = r.value
    } catch (e) {
      // 关键容错：CDN（EdgeOne）在流结束时会 RST 连接，Chrome 抛 network error。
      // 但此时正文与 done 事件往往已经完整收到，不能因此判定失败。
      if (sawDone) break
      throw new Error('连接中断，回答可能不完整')
    }
    if (done) break
    buffer += decoder.decode(value!, { stream: true })

    let idx: number
    while ((idx = buffer.indexOf('\n\n')) >= 0) {
      const raw = buffer.slice(0, idx)
      buffer = buffer.slice(idx + 2)

      let eventName = 'message'
      const dataLines: string[] = []
      for (const line of raw.split('\n')) {
        if (line.startsWith('event:')) {
          eventName = line.slice(6).trim()
        } else if (line.startsWith('data:')) {
          dataLines.push(line.slice(5).trim())
        }
      }
      if (dataLines.length === 0) continue
      let payload: any
      try {
        payload = JSON.parse(dataLines.join('\n'))
      } catch {
        continue
      }

      if (eventName === 'meta') {
        if (payload?.conversationId != null) handlers.onMeta?.(Number(payload.conversationId))
      } else if (eventName === 'reasoning') {
        handlers.onReasoning?.(String(payload?.delta ?? ''))
      } else if (eventName === 'content') {
        handlers.onContent?.(String(payload?.delta ?? ''))
      } else if (eventName === 'done') {
        sawDone = true
        handlers.onDone?.({
          provider: payload?.provider,
          model: payload?.model,
          conversationId: payload?.conversationId != null ? Number(payload.conversationId) : undefined,
        })
      } else if (eventName === 'error') {
        failed = String(payload?.message ?? 'AI 调用失败')
      }
    }
  }

  if (failed) throw new Error(failed)
}
