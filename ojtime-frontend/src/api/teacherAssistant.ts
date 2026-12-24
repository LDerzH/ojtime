import request, { TOKEN_KEY } from './request'

export interface TeacherAssistantContext {
  content: string
  maxChars: number
}

/**
 * 教师 AI 学情助手（/api/teacher-ai/assistant）。
 *
 * 复用教师个人 AI 配置（/api/teacher-ai/config）与 SSE 事件协议（meta / reasoning /
 * content / done / error，另增 tool / fallback 两类事件）。
 */

export interface TeacherAssistantStatus {
  /** own | site | rule */
  mode: string
  configured: boolean
  providerName?: string
  model?: string
  message?: string
}

export interface ToolTraceItem {
  name: string
  label: string
  ok: boolean
  summary?: string
}

export interface TeacherAssistantMessage {
  id: number
  /** user | assistant */
  role: string
  content: string
  reasoning?: string | null
  toolTrace?: ToolTraceItem[] | null
  createdAt?: string
}

export interface TeacherAssistantConversation {
  id: number
  title: string
  lastMessage?: string | null
  lastRole?: string | null
  createdAt: string
  updatedAt: string
}

export interface TeacherAssistantConversationDetail {
  id: number
  title: string
  createdAt: string
  updatedAt: string
  messages: TeacherAssistantMessage[]
}

/** 助手状态：是否已有可用 AI、实际使用的模型、引导文案 */
export function getAssistantStatus() {
  return request.get<unknown, TeacherAssistantStatus>('/teacher-ai/assistant/status')
}

/** 我的会话列表（按更新时间倒序） */
export function listAssistantConversations() {
  return request.get<unknown, { total: number; items: TeacherAssistantConversation[] }>(
    '/teacher-ai/assistant/conversations',
  )
}

/** 某会话详情（含全部消息） */
export function getAssistantConversation(id: number) {
  return request.get<unknown, TeacherAssistantConversationDetail>(
    `/teacher-ai/assistant/conversations/${id}`,
  )
}

/** 软删会话 */
export function deleteAssistantConversation(id: number) {
  return request.delete<unknown, null>(`/teacher-ai/assistant/conversations/${id}`)
}

export interface AssistantStreamHandlers {
  /** 会话 id（先于正文到达） */
  onMeta?: (conversationId: number) => void
  /** 思考过程增量 */
  onReasoning?: (delta: string) => void
  /** 正文增量 */
  onContent?: (delta: string) => void
  /** 只读工具调用进度 */
  onTool?: (evt: {
    phase: 'start' | 'end'
    name: string
    label: string
    ok?: boolean
    summary?: string
  }) => void
  /** 模型不支持工具调用，已降级为预取数据模式 */
  onFallback?: (message: string) => void
  /** 结束 */
  onDone?: (info: {
    provider?: string
    model?: string
    conversationId?: number
    rounds?: number
    toolMode?: string
  }) => void
}

/**
 * 流式提问（POST，SSE 响应）。与 api/aiStream.ts 同一套分帧解析：
 * 用 fetch + ReadableStream 读 SSE，边收边回调。
 */
export async function teacherAssistantStream(
  body: { conversationId?: number | null; content: string },
  handlers: AssistantStreamHandlers,
  signal?: AbortSignal,
): Promise<void> {
  const token = localStorage.getItem(TOKEN_KEY)
  const resp = await fetch('/api/teacher-ai/assistant/chat/stream', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: JSON.stringify({
      conversationId: body.conversationId ?? undefined,
      content: body.content,
    }),
    signal,
  })

  if (!resp.ok) {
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
  let sawDone = false

  for (;;) {
    let done: boolean
    let value: Uint8Array | undefined
    try {
      const r = await reader.read()
      done = r.done
      value = r.value
    } catch (e) {
      if (sawDone) break
      if (signal?.aborted) break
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
      } else if (eventName === 'tool') {
        handlers.onTool?.({
          phase: payload?.phase === 'end' ? 'end' : 'start',
          name: String(payload?.name ?? ''),
          label: String(payload?.label ?? '调用工具'),
          ok: payload?.ok !== false,
          summary: payload?.summary != null ? String(payload.summary) : '',
        })
      } else if (eventName === 'fallback') {
        handlers.onFallback?.(String(payload?.message ?? '当前模型不支持工具调用，已切换为预取数据模式'))
      } else if (eventName === 'done') {
        sawDone = true
        handlers.onDone?.({
          provider: payload?.provider,
          model: payload?.model,
          conversationId:
            payload?.conversationId != null ? Number(payload.conversationId) : undefined,
          rounds: payload?.rounds != null ? Number(payload.rounds) : undefined,
          toolMode: payload?.toolMode,
        })
      } else if (eventName === 'error') {
        failed = String(payload?.message ?? 'AI 调用失败')
      }
    }
  }

  if (failed) throw new Error(failed)
  if (!sawDone && !signal?.aborted) throw new Error('连接中断，回答可能不完整')
}

/** 读取我写的自定义上下文（老师自己写的背景/偏好，提问时会带给 AI）。 */
export function getAssistantContext() {
  return request.get<unknown, TeacherAssistantContext>('/teacher-ai/assistant/context')
}

/** 保存我的自定义上下文（传空串即清空）。 */
export function saveAssistantContext(content: string) {
  return request.put<unknown, TeacherAssistantContext>('/teacher-ai/assistant/context', { content })
}
