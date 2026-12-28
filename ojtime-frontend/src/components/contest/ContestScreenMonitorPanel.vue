<script setup lang="ts">
/**
 * Thin host wrapper for ContestScreenMonitorPanel.
 * Implementation lives in private ojtime-studio-engine (packages/contest-sdk).
 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { getContestParticipants, getContestScreenSwitchReport } from '@/api/contest'
import ContestSubmissionsDialog from '@/components/contest/ContestSubmissionsDialog.vue'
import { loadStudioContestSdk, type MountedSdkHandle } from '@/integrations/studioSdkLoader'

const props = defineProps<{
  contestId: number
  contestTitle?: string
  canRejudge?: boolean
  monitorEnabled: boolean
  active: boolean
}>()

const hostRef = ref<HTMLElement | null>(null)
const errorMsg = ref('')
const subDialogRef = ref<InstanceType<typeof ContestSubmissionsDialog> | null>(null)
let handle: MountedSdkHandle | null = null

function adapterProps() {
  return {
    contestId: props.contestId,
    contestTitle: props.contestTitle,
    canRejudge: props.canRejudge,
    monitorEnabled: props.monitorEnabled,
    active: props.active,
    getOverview: (cid: number) => getContestScreenSwitchReport(cid),
    getParticipants: (cid: number) => getContestParticipants(cid),
    onOpenSubmissions: (cid: number, title: string, userId: number) => {
      subDialogRef.value?.open(cid, title, userId)
    },
  }
}

onMounted(async () => {
  if (!hostRef.value) return
  try {
    const sdk = await loadStudioContestSdk()
    if (!hostRef.value) return
    handle = sdk.mountContestProctor(hostRef.value, adapterProps())
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : 'Studio 监考中心组件暂不可用'
  }
})

watch(
  () => [props.contestId, props.contestTitle, props.canRejudge, props.monitorEnabled, props.active],
  () => { handle?.update(adapterProps()) },
)

onBeforeUnmount(() => {
  handle?.unmount()
  handle = null
})
</script>

<template>
  <el-alert v-if="errorMsg" type="info" :closable="false" show-icon :title="errorMsg" />
  <div v-else ref="hostRef" />
  <ContestSubmissionsDialog ref="subDialogRef" :can-rejudge="canRejudge === true" />
</template>
