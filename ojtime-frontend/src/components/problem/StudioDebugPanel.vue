<script setup lang="ts">
/**
 * Thin host wrapper for StudioDebugPanel.
 * Implementation lives in private ojtime-studio-engine (packages/contest-sdk).
 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { StudioStandard } from '@/types/studio'
import { loadStudioContestSdk, type MountedSdkHandle } from '@/integrations/studioSdkLoader'

const props = defineProps<{
  pid: string
  contestId?: number | null
  loginToken: string
  source: string
  standard: StudioStandard
  stdin: string
  breakpoints: number[]
}>()

const emit = defineEmits<{ highlight: [line: number | null] }>()

const hostRef = ref<HTMLElement | null>(null)
const errorMsg = ref('')
let handle: MountedSdkHandle | null = null

function adapterProps() {
  return {
    pid: props.pid,
    contestId: props.contestId,
    loginToken: props.loginToken,
    source: props.source,
    standard: props.standard,
    stdin: props.stdin,
    breakpoints: props.breakpoints,
    onHighlight: (line: number | null) => emit('highlight', line),
  }
}

onMounted(async () => {
  if (!hostRef.value) return
  try {
    const sdk = await loadStudioContestSdk()
    if (!hostRef.value) return
    handle = sdk.mountStudioDebugPanel(hostRef.value, adapterProps())
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : 'Studio 调试面板暂不可用'
  }
})

watch(
  () => [props.pid, props.contestId, props.loginToken, props.source, props.standard, props.stdin, props.breakpoints],
  () => { handle?.update(adapterProps()) },
  { deep: true },
)

onBeforeUnmount(() => {
  handle?.unmount()
  handle = null
  emit('highlight', null)
})
</script>

<template>
  <el-alert v-if="errorMsg" type="info" :closable="false" show-icon :title="errorMsg" />
  <div v-else ref="hostRef" />
</template>
