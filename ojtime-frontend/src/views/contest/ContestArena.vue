<script setup lang="ts">
/**
 * Thin host wrapper for OJTime Contest Arena (/contests/:id/arena).
 * Full Arena workspace UI & risk logic live in private ojtime-studio-engine (packages/contest-sdk).
 */
import { computed, createApp, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ElementPlus from 'element-plus'
import { getContest, getMyContestSubmissions, reportContestScreenSwitch, sendContestHeartbeat } from '@/api/contest'
import { getProblemByPid, listProblemAttachments } from '@/api/problem'
import { TOKEN_KEY } from '@/api/request'
import MarkdownView from '@/components/MarkdownView.vue'
import ProblemIdePanel from '@/components/problem/ProblemIdePanel.vue'
import ContestScreenGuard from '@/components/contest/ContestScreenGuard.vue'
import ContestAnnouncePanel from '@/components/contest/ContestAnnouncePanel.vue'
import ContestSubmissionsDialog from '@/components/contest/ContestSubmissionsDialog.vue'
import RecordDetailDialog from '@/components/contest/RecordDetailDialog.vue'
import type { ProblemVO } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { contestRuleLabel, formatMemoryKb, formatTimeMs } from '@/utils/format'
import { loadStudioContestSdk, type MountedSdkHandle } from '@/integrations/studioSdkLoader'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const contestId = computed(() => Number(route.params.id))
const isStaff = computed(() => userStore.can('contest.view.staff'))

const hostRef = ref<HTMLElement | null>(null)
const errorMsg = ref('')
const announceOpen = ref(false)
const announceCanManage = ref(false)
const subDialogRef = ref<InstanceType<typeof ContestSubmissionsDialog> | null>(null)
const detailDialogRef = ref<InstanceType<typeof RecordDetailDialog> | null>(null)
let handle: MountedSdkHandle | null = null

function adapterProps() {
  return {
    contestId: contestId.value,
    initialPid: typeof route.query.pid === 'string' ? route.query.pid : undefined,
    isLoggedIn: userStore.isLoggedIn,
    isStaff: isStaff.value,
    canManage: isStaff.value,
    getContest: async (cid: number) => {
      const data = await getContest(cid)
      if (data.kind === 'homework' || data.arenaEnabled !== true) {
        const msg = data.kind === 'homework' ? '作业不支持竞赛模式' : '本场比赛未开启竞赛模式'
        errorMsg.value = msg
        void router.replace(`/contests/${cid}`)
        throw new Error(msg)
      }
      return data
    },
    getProblemByPid: (pid: string, cid: number) => getProblemByPid(pid, cid),
    listProblemAttachments: (problemId: number) => listProblemAttachments(problemId),
    getMySubmissions: (cid: number) => getMyContestSubmissions(cid),
    reportScreenSwitch: (cid: number, payload: { eventType: string; problemPid?: string }) =>
      reportContestScreenSwitch(cid, payload as Parameters<typeof reportContestScreenSwitch>[1]),
    sendHeartbeat: (cid: number, activePid?: string) => sendContestHeartbeat(cid, activePid),
    downloadAttachment: (problemId: number, att: { id: number; filename: string }) => {
      const token = localStorage.getItem(TOKEN_KEY) || ''
      const a = document.createElement('a')
      a.href = `/api/problems/${problemId}/attachments/${att.id}/download?token=${encodeURIComponent(token)}`
      a.download = att.filename || `attachment-${att.id}`
      a.rel = 'noopener'
      document.body.appendChild(a)
      a.click()
      document.body.removeChild(a)
    },
    onSelectPid: (pid: string) => { void router.replace({ query: { ...route.query, pid } }) },
    onOpenContestDetail: (cid: number) => { void router.push(`/contests/${cid}`) },
    onOpenContestList: () => { void router.push('/contests') },
    onOpenProblemPage: (pid: string, cid: number) => {
      void router.push({ path: `/problems/${pid}`, query: { contestId: cid } })
    },
    onOpenSubmissions: (cid: number, title: string) => { subDialogRef.value?.open(cid, title) },
    onOpenRecordDetail: (recordId: number) => { detailDialogRef.value?.open(recordId) },
    onOpenAnnouncements: (_cid: number, canManage: boolean) => {
      announceCanManage.value = canManage
      announceOpen.value = true
    },
    mountMarkdown: (el: HTMLElement, opts: { content: string; onRunSample?: (input: string) => void }) => {
      const app = createApp(MarkdownView, {
        content: opts.content,
        onRunSample: opts.onRunSample,
      })
      app.use(ElementPlus)
      app.mount(el)
      return () => app.unmount()
    },
    mountIde: (
      el: HTMLElement,
      opts: {
        problem: ProblemVO
        contestId: number
        allowedLanguages: string[]
        disablePaste: boolean
        onSubmitted: () => void
        onPasteBlocked: () => void
        registerRunSample: (fn: (input: string) => void) => void
      },
    ) => {
      const ideRef = ref<InstanceType<typeof ProblemIdePanel> | null>(null)
      const app = createApp(ProblemIdePanel, {
        ref: ideRef,
        problem: opts.problem,
        contestId: opts.contestId,
        contestArena: true,
        allowedLanguages: opts.allowedLanguages,
        disablePaste: opts.disablePaste,
        onSubmitted: opts.onSubmitted,
        onPasteBlocked: opts.onPasteBlocked,
      })
      app.use(ElementPlus)
      app.mount(el)
      opts.registerRunSample((input: string) => ideRef.value?.runSample(input))
      return () => app.unmount()
    },
    mountScreenGuard: (
      el: HTMLElement,
      opts: {
        contestId: number
        enabled: boolean
        running: boolean
        limit: number
        problemPid: string
        exempt: boolean
        onStatus: (st: { active: boolean; isFullscreen: boolean; count: number; flagged: boolean }) => void
      },
    ) => {
      const app = createApp(ContestScreenGuard, {
        contestId: opts.contestId,
        enabled: opts.enabled,
        running: opts.running,
        limit: opts.limit,
        problemPid: opts.problemPid,
        exempt: opts.exempt,
        hideBar: true,
        onStatus: opts.onStatus,
      })
      app.use(ElementPlus)
      app.mount(el)
      return () => app.unmount()
    },
    formatTimeMs,
    formatMemoryKb,
    contestRuleLabel,
  }
}

onMounted(async () => {
  if (!hostRef.value) return
  try {
    const sdk = await loadStudioContestSdk()
    if (!hostRef.value) return
    handle = sdk.mountContestArena(hostRef.value, adapterProps())
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '竞赛工作区 SDK 暂不可用，请返回比赛详情页。'
  }
})

watch([contestId, isStaff, () => userStore.isLoggedIn], () => {
  handle?.update(adapterProps())
})

onBeforeUnmount(() => {
  handle?.unmount()
  handle = null
})
</script>

<template>
  <div v-if="errorMsg" class="arena-fallback">
    <el-result icon="warning" title="竞赛工作区暂不可用" :sub-title="errorMsg">
      <template #extra>
        <el-button type="primary" @click="router.push(`/contests/${contestId}`)">返回比赛详情</el-button>
      </template>
    </el-result>
  </div>
  <div v-else ref="hostRef" />

  <el-drawer v-model="announceOpen" title="比赛公告 / 文件" size="min(92vw, 560px)" append-to-body>
    <ContestAnnouncePanel v-if="contestId" :contest-id="contestId" :can-manage="announceCanManage" />
  </el-drawer>
  <ContestSubmissionsDialog ref="subDialogRef" :can-rejudge="false" />
  <RecordDetailDialog ref="detailDialogRef" />
</template>

<style scoped>
.arena-fallback {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}
</style>
