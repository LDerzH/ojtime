<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ArrowRight, Refresh } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { adminReviewLinks } from '@/constants/adminNavigation'
import { listReplyReviews } from '@/api/replyReview'
import { listPmReviews } from '@/api/pmReview'
import { adminListReports } from '@/api/report'
import { listPendingRealname } from '@/api/realname'
import { getPendingSolutionCount } from '@/api/solution'
import RLink from '@/components/RLink.vue'

const user = useUserStore()
const queues = [
  { key: 'reply', permission: 'discuss.moderate', load: async () => (await listReplyReviews({ status: 'pending', size: 1 })).total },
  { key: 'pm', permission: 'discuss.moderate', load: async () => (await listPmReviews({ status: 'pending', size: 1 })).total },
  { key: 'report', permission: 'content.moderate', load: async () => (await adminListReports({ status: 'pending' })).filter(row => row.status === 'pending').length },
  { key: 'realname', permission: 'realname.review', load: async () => (await listPendingRealname({ size: 1 })).total },
  { key: 'solution', permission: 'solution.moderate', load: async () => (await getPendingSolutionCount()).count },
] as const
const visibleQueues = computed(() => queues.filter(queue => user.can(queue.permission)))
const counts = ref<Partial<Record<typeof queues[number]['key'], number>>>({})
const loading = ref(false)
let requestId = 0

async function refresh() {
  const id = ++requestId
  loading.value = true
  const results = await Promise.allSettled(visibleQueues.value.map(async queue => [queue.key, await queue.load()] as const))
  if (id !== requestId) return
  counts.value = Object.fromEntries(results.flatMap(result => result.status === 'fulfilled' ? [result.value] : []))
  loading.value = false
}

watch(visibleQueues, refresh, { immediate: true })
</script>

<template>
  <div class="admin-home">
    <header class="workspace-header">
      <h1>管理首页</h1>
    </header>

    <section v-if="user.userInfo?.isOwner || user.can('system.setting')"
      class="review-workspace release-workspace" aria-labelledby="release-heading">
      <div class="workspace-section-head">
        <h2 id="release-heading">网站修改与发布约定</h2>
      </div>
      <ol>
        <li>网站功能改动先在独立分支提交并验证，再把该分支同步到 GitHub。记录分支、提交号和验证结果，登记进入待发布清单。</li>
        <li>常规发布窗口为每周一 <strong>10:00–10:30（北京时间）</strong>。通过验收的改动一起发布，遇到比赛、签到或集中使用时顺延。</li>
        <li>通过浏览器协助修改、且无法访问仓库时，请整理改动方案和验收条件，交给有仓库权限的维护者处理。</li>
      </ol>
      <details class="release-commands">
        <summary>服务器 Git 与 GitHub 操作</summary>
        <p>有 OJTime 服务器终端权限时，进入仓库并为任务建立独立工作区。下方分支名、目录和文件名请替换成当前任务的实际值。</p>
        <pre><code>cd /home/LDerzH/ojtime
git status --short
git worktree add -b fix/task-name /tmp/ojtime-task-name main
cd /tmp/ojtime-task-name</code></pre>
        <p>修改并验证后，提交本次文件，再同步到 GitHub 的同名分支。</p>
        <pre><code>git add -- path/to/changed-file
git commit -m "Describe the change"
bash scripts/sync-github-branch.sh</code></pre>
        <p>服务器脚本使用已经配置的 GitHub SSH 授权。只有网页权限的 Agent 需要交接给有服务器或仓库权限的维护者。常规发布合入 <code>main</code> 后，才使用服务器已有的同步脚本更新 GitHub 主分支。</p>
        <pre><code>/home/LDerzH/ojtime-github/sync-source.sh</code></pre>
      </details>
      <p>公告、题库等日常内容操作按站长授权处理。紧急修复或提前上线由站长明确安排。</p>
    </section>

    <section class="review-workspace" aria-labelledby="review-heading">
      <div class="workspace-section-head">
        <h2 id="review-heading">审核待办</h2>
        <el-button v-if="visibleQueues.length" :icon="Refresh" :loading="loading" text @click="refresh">刷新</el-button>
      </div>
      <div v-if="visibleQueues.length" class="queue-grid" v-loading="loading">
        <RLink v-for="queue in visibleQueues" :key="queue.key" :to="adminReviewLinks[queue.key].to" class="queue-card">
          <span>{{ adminReviewLinks[queue.key].label }}</span>
          <strong v-if="counts[queue.key] != null">{{ counts[queue.key] }}</strong>
          <small v-else>{{ loading ? '读取中' : '计数暂不可用' }}</small>
          <el-icon><ArrowRight /></el-icon>
        </RLink>
      </div>
      <p v-else class="empty-note">你当前没有待办队列的查看权限。</p>
      <RLink v-if="user.can('user.view')" :to="adminReviewLinks.avatar.to" class="avatar-link">
        头像检查 <el-icon><ArrowRight /></el-icon>
      </RLink>
    </section>
  </div>
</template>

<style scoped>
.admin-home { display: grid; gap: 14px; }
.workspace-header h1 { margin: 0; color: var(--oj-text); font-size: clamp(23px, 3.5vw, 29px); }
.review-workspace { padding: 18px 20px; border: 1px solid var(--el-border-color); border-radius: 13px; background: var(--el-bg-color); }
.workspace-section-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 12px; }
.workspace-section-head h2 { margin: 0; font-size: 18px; }
.release-workspace ol { margin: 0; padding-left: 22px; line-height: 1.7; }
.release-workspace li + li { margin-top: 4px; }
.release-workspace p { margin: 10px 0 0; color: var(--oj-text-secondary); font-size: 13px; }
.release-commands { margin-top: 12px; }
.release-commands summary { cursor: pointer; color: var(--el-color-primary); }
.release-commands pre { overflow-x: auto; padding: 10px; border-radius: 6px; background: var(--el-fill-color-light); }
.queue-grid { display: grid; gap: 10px; grid-template-columns: repeat(auto-fit, minmax(min(100%, 152px), 1fr)); }
.queue-card {
  display: grid; grid-template-columns: 1fr auto; align-items: end; gap: 8px; min-height: 84px;
  padding: 12px; border: 1px solid var(--el-border-color); border-radius: 9px;
  color: var(--oj-text); text-decoration: none;
}
.queue-card:hover, .queue-card:focus-visible { border-color: var(--el-color-primary); background: var(--el-color-primary-light-9); }
.queue-card span { grid-column: 1 / -1; font-size: 14px; }
.queue-card strong { font-size: 28px; line-height: 1; font-variant-numeric: tabular-nums; }
.queue-card small, .empty-note { color: var(--oj-text-secondary); }
.queue-card .el-icon { color: var(--el-color-primary); }
.avatar-link { display: inline-flex; align-items: center; gap: 6px; margin-top: 14px; }
</style>
