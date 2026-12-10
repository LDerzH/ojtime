<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import PmManage from '@/views/admin/PmManage.vue'
import MuteManage from '@/views/admin/MuteManage.vue'
import AiManage from '@/views/admin/AiManage.vue'
import { useUserStore } from '@/stores/user'

/**
 * 「用户风控」合并页（路由 `/admin/user-risk`）。
 *
 * 把原「私信管理」与「禁言管理」两个入口合并为一页，用 Tab 切换：
 * - Tab1「私信管理」→ `PmManage`（权限点 pm.view）
 * - Tab2「禁言管理」→ `MuteManage`（权限点 mute.view / mute.apply / mute.lift）
 * - Tab3「AI 对话管理」→ `AiManage`（权限点 ai.manage，管理员专属，阶段163）
 *
 * 三个子页面的逻辑与原来一致，仅隐藏各自页头（由本页 Tab 承担标题）。
 * Tab 的可见性按各自权限点判定；默认选中第一个可用的 Tab。
 */
const userStore = useUserStore()
const route = useRoute()

/** 是否有私信管理权限 */
const canPm = computed(() => userStore.can('pm.view'))
/** 是否有禁言管理权限（命中任一即可） */
const canMute = computed(() => userStore.can(['mute.view', 'mute.apply', 'mute.lift']))
/** 是否有 AI 对话管理权限（管理员专属） */
const canAi = computed(() => userStore.can('ai.manage'))

type HubTab = 'pm' | 'mute' | 'ai'

/** 根据是否有权限决定默认选中哪个 Tab（优先私信） */
const activeTab = ref<HubTab>(canPm.value ? 'pm' : canMute.value ? 'mute' : 'ai')

// 权限加载是异步的（userInfo 可能后到）：权限变化后若当前 Tab 不可见则自动切换
watch([canPm, canMute, canAi], () => {
  const avail: HubTab[] = []
  if (canPm.value) avail.push('pm')
  if (canMute.value) avail.push('mute')
  if (canAi.value) avail.push('ai')
  if (avail.length && !avail.includes(activeTab.value)) {
    activeTab.value = avail[0]
  }
})

// 二期：支持 ?tab=mute 定位（违规时间线「查看禁言记录」跳转用）；无权限的 Tab 自动忽略
watch(
  () => route.query.tab,
  (tab) => {
    if (tab !== 'pm' && tab !== 'mute' && tab !== 'ai') return
    const allowed =
      (tab === 'pm' && canPm.value) ||
      (tab === 'mute' && canMute.value) ||
      (tab === 'ai' && canAi.value)
    if (allowed) activeTab.value = tab
  },
  { immediate: true },
)
</script>

<template>
  <div class="user-risk-hub">
    <div class="page-head">
      <div class="oj-eyebrow">user.risk</div>
      <h1 class="page-title">用户风控</h1>
      <p class="page-sub">私信查看与禁言管理，收发消息相关的风控入口。</p>
    </div>

    <el-tabs v-model="activeTab" class="hub-tabs">
      <el-tab-pane v-if="canPm" label="私信管理" name="pm">
        <PmManage />
      </el-tab-pane>
      <el-tab-pane v-if="canMute" label="禁言管理" name="mute" lazy>
        <MuteManage />
      </el-tab-pane>
      <el-tab-pane v-if="canAi" label="AI 对话管理" name="ai" lazy>
        <AiManage />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.user-risk-hub {
  min-height: 100%;
}

.page-head {
  margin-bottom: 12px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}

/* 子页面自身带页头，这里统一隐藏（标题由本页 Tab 承担） */
.user-risk-hub :deep(.page-head) {
  display: none;
}
</style>
