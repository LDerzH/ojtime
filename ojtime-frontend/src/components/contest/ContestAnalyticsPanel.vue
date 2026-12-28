<script setup lang="ts">
/**
 * Thin host wrapper for ContestAnalyticsPanel.
 * Implementation lives in private ojtime-studio-engine (packages/contest-sdk).
 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { getContestRanking } from '@/api/contest'
import RecordDetailDialog from '@/components/contest/RecordDetailDialog.vue'
import type { ContestDetailVO } from '@/types/api'
import { contestRuleLabel, formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import { loadStudioContestSdk, type MountedSdkHandle } from '@/integrations/studioSdkLoader'

const props = defineProps<{
  contest: ContestDetailVO
  active: boolean
  isStaff: boolean
}>()

const router = useRouter()
const userStore = useUserStore()
const hostRef = ref<HTMLElement | null>(null)
const errorMsg = ref('')
const detailRef = ref<InstanceType<typeof RecordDetailDialog> | null>(null)
let handle: MountedSdkHandle | null = null

function adapterProps() {
  return {
    contest: { id: props.contest.id, rule: props.contest.rule },
    active: props.active,
    isStaff: props.isStaff,
    userId: userStore.userInfo?.id ?? null,
    getRanking: (cid: number) => getContestRanking(cid),
    onOpenRanking: (cid: number) => { void router.push(`/contests/${cid}/ranking`) },
    onOpenRecordDetail: (recordId: number) => { detailRef.value?.open(recordId) },
    contestRuleLabel,
    formatDateTime,
  }
}

onMounted(async () => {
  if (!hostRef.value) return
  try {
    const sdk = await loadStudioContestSdk()
    if (!hostRef.value) return
    handle = sdk.mountContestAnalytics(hostRef.value, adapterProps())
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : 'Studio 赛后分析组件暂不可用'
  }
})

watch(
  () => [props.contest.id, props.contest.rule, props.active, props.isStaff, userStore.userInfo?.id],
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
  <RecordDetailDialog ref="detailRef" />
</template>
