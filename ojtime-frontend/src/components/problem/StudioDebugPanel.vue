<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watchEffect } from 'vue'
import { mountDebugger } from './studio/debug-panel.mjs'
import type { EventBatch, Project, Session, Standard, Transport } from './studio/debug-panel.mjs'

const props = defineProps<{
  pid: string
  contestId?: number | null
  loginToken: string
  source: string
  standard: Standard
  stdin: string
  breakpoints: number[]
}>()
const emit = defineEmits<{ highlight: [line: number | null] }>()
const root = ref<HTMLElement>()
const diagnostics = ref<string[]>([])
const stoppedAt = ref<{ line: number; project: Project } | null>(null)
const highlightedLine = computed(() => {
  const match = stoppedAt.value
  return match?.project.source === props.source && match.project.standard === props.standard ? match.line : null
})

let dispose: (() => void) | undefined
let ticket: { token: string; expiresAt: string } | undefined
let issuing: Promise<{ token: string; expiresAt: string }> | undefined
const base = '/api/studio/' + encodeURIComponent(props.pid)
const authorization = 'Bearer ' + props.loginToken

async function request<T>(path: string, body?: unknown, credential?: string, signal?: AbortSignal): Promise<T> {
  const headers = new Headers({ Authorization: authorization })
  if (credential) headers.set('X-Studio-Ticket', credential)
  if (body !== undefined) headers.set('Content-Type', 'application/json')
  const suffix = props.contestId != null
    ? (path.includes('?') ? '&' : '?') + 'contestId=' + encodeURIComponent(String(props.contestId))
    : ''
  const response = await fetch(base + path + suffix, {
    headers, method: body === undefined ? 'GET' : 'POST',
    body: body === undefined ? undefined : JSON.stringify(body),
    signal, cache: 'no-store',
  })
  const result = await response.json().catch(() => ({}))
  if (!response.ok) {
    throw Object.assign(new Error(result.error?.message ?? result.message ?? 'Studio 调试服务暂不可用。'), {
      status: response.status,
    })
  }
  return result
}

async function getTicket() {
  if (ticket && Date.parse(ticket.expiresAt) > Date.now()) return ticket
  issuing ??= request<NonNullable<typeof ticket>>('/ticket', {}).finally(() => { issuing = undefined })
  ticket = await issuing
  return ticket
}

async function studioRequest<T>(path: string, body?: unknown, signal?: AbortSignal): Promise<T> {
  const credential = await getTicket()
  try {
    return await request<T>(path, body, credential.token, signal)
  } catch (error) {
    if ((error as { status?: number }).status !== 403) throw error
    if (ticket === credential) ticket = undefined
    return request<T>(path, body, (await getTicket()).token, signal)
  }
}

const studio: Transport = {
  createDebug: (project) => studioRequest<Session>('/sessions', project),
  getSession: (id) => studioRequest<Session>('/sessions/' + id),
  debug: (id, action, expectedSequence) =>
    studioRequest<Session>('/sessions/' + id + '/' + action, { expectedSequence }),
  subscribe(id, onBatch, { onDisconnect }) {
    const controller = new AbortController()
    let cursor = 0
    let timer: ReturnType<typeof setTimeout> | undefined
    async function poll() {
      try {
        const batch = await studioRequest<EventBatch>('/sessions/' + id + '/events?after=' + cursor,
          undefined, controller.signal)
        if (controller.signal.aborted) return
        onBatch(batch)
        const last = batch.events.at(-1)
        if (last) cursor = last.sequence
        const behind = cursor < batch.lastSequence
        if (behind || ['starting', 'running', 'pausing', 'paused'].includes(batch.status)) {
          timer = setTimeout(poll, behind ? 0 : 850)
        }
      } catch (error) {
        if (!controller.signal.aborted) {
          onDisconnect()
          if (![401, 403, 404].includes((error as { status?: number }).status ?? 0)) {
            timer = setTimeout(poll, 3500)
          }
        }
      }
    }
    void poll()
    return () => {
      controller.abort()
      clearTimeout(timer)
    }
  },
}

onMounted(() => {
  if (!root.value) return
  dispose = mountDebugger(root.value, {
    studio,
    readProject() {
      if (!props.source.trim()) throw new Error('请先输入代码。')
      diagnostics.value = []
      return {
        source: props.source, standard: props.standard, stdin: props.stdin,
        breakpoints: props.breakpoints.map((line) => ({ file: 'main.cpp', line })),
      }
    },
    onLocation(location, project) {
      stoppedAt.value = location?.file === 'main.cpp' && location.line && project
        ? { line: location.line, project } : null
    },
    onDiagnostics(items) {
      diagnostics.value = items.map(({ line, message }) => line ? `第 ${line} 行 ${message}` : message)
    },
  })
})

watchEffect(() => emit('highlight', highlightedLine.value))
onBeforeUnmount(() => {
  dispose?.()
  emit('highlight', null)
})
</script>

<template>
  <section class="studio-debug" aria-label="Studio 调试">
    <p class="studio-instructions">点击编辑器左侧添加断点。启动调试时使用上方的自测输入。</p>
    <div ref="root" />
    <ul v-if="diagnostics.length" class="studio-diagnostics">
      <li v-for="(diagnostic, index) in diagnostics" :key="index">{{ diagnostic }}</li>
    </ul>
  </section>
</template>

<style scoped>
.studio-debug {
  padding: 12px;
  border-top: 1px solid var(--el-border-color);
  overflow-wrap: anywhere;
}
.studio-instructions, .studio-debug :deep(.debug-meta) {
  margin: 6px 0;
  color: var(--el-text-color-secondary);
}
.studio-debug :deep(h2), .studio-debug :deep(h3) {
  margin: 8px 0;
  font-size: 14px;
}
.studio-debug :deep(.debug-actions), .studio-debug :deep(.replay) {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}
.studio-debug :deep(button) {
  padding: 4px 8px;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  background: var(--el-bg-color);
  color: var(--el-text-color-primary);
  cursor: pointer;
}
.studio-debug :deep(button.primary:enabled) {
  border-color: var(--el-color-primary);
  color: var(--el-color-primary);
}
.studio-debug :deep(button:disabled) {
  opacity: .55;
  cursor: default;
}
.studio-debug :deep(.changed) {
  color: var(--el-color-primary);
}
.studio-diagnostics {
  color: var(--el-color-danger);
}
</style>
