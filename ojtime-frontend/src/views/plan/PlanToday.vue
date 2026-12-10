<script setup lang="ts">
/**
 * 学生端 · 今日任务（/plan/today，权限 plan.use）。
 *
 * 数据纪律（方案 §6.2）：
 * - 不做整页轮询；提交评测的状态刷新沿用 record 轮询机制（提交结果页），
 *   本页在挂载、窗口重新可见、以及显式动作（放弃/再来一组/手动刷新）时拉取。
 * - 单点失败不白屏：today 拉取失败只显示错误卡片。
 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Right } from '@element-plus/icons-vue'
import { getPlanToday, giveUpPlanItem, type PlanTodayVO } from '@/api/plan'
import { KP_LEVEL_LABEL, TASK_ITEM_STATUS_LABEL } from '@/constants/plan'
import { formatDateTime } from '@/utils/format'

const loading = ref(false)
const data = ref<PlanTodayVO | null>(null)
const givingId = ref<number | null>(null)

const allFinished = computed(
  () =>
    !!data.value?.group?.finishedAt ||
    (!!data.value?.items.length && data.value.items.every((i) => i.status !== 'todo')),
)

async function load() {
  loading.value = true
  try {
    data.value = await getPlanToday()
  } catch {
    // 拦截器统一提示
  } finally {
    loading.value = false
  }
}

async function handleGiveUp(itemId: number, submitted: boolean) {
  // 前端前置提示（后端有同样强校验，含 CE 也算提交过）
  if (!submitted) {
    ElMessage.warning('需要先提交过本题（含编译错误等任意一次提交）才能放弃')
    return
  }
  try {
    await ElMessageBox.confirm(
      '放弃后本题记为「已放弃」，若为复测题还会影响该知识点的复测进度。确定放弃吗？',
      '确认放弃任务',
      { confirmButtonText: '确认放弃', cancelButtonText: '再想想', type: 'warning' },
    )
  } catch {
    return
  }
  givingId.value = itemId
  try {
    // 后端返回最新 today，直接替换
    data.value = await giveUpPlanItem(itemId)
    ElMessage.success('已放弃')
  } catch {
    // 拦截器统一提示
  } finally {
    givingId.value = null
  }
}

/** 完成后「再来一组」：重新拉 today，服务端生成下一组 */
async function nextGroup() {
  await load()
}

/** 窗口重新可见时刷新题卡状态（替代整页轮询） */
function onVisible() {
  if (document.visibilityState === 'visible') load()
}

onMounted(() => {
  load()
  document.addEventListener('visibilitychange', onVisible)
})

onBeforeUnmount(() => {
  document.removeEventListener('visibilitychange', onVisible)
})

function statusTagType(status: string): 'info' | 'success' | 'danger' {
  if (status === 'ac') return 'success'
  if (status === 'given_up') return 'danger'
  return 'info'
}
</script>

<template>
  <div class="plan-today vpage">
    <div class="page-head">
      <div>
        <div class="oj-eyebrow">personal.plan</div>
        <h1 class="page-title">我的训练 · 今日任务</h1>
        <p class="page-sub">
          今日已完成 <b class="oj-num">{{ data?.completedGroupsToday ?? 0 }}</b> 组；
          任务按你的知识点掌握情况自动生成，做完一组自动出下一组。
        </p>
      </div>
      <div class="head-actions">
        <router-link class="el-button el-button--default" to="/plan/my-map">
          我的知识点地图
          <el-icon class="el-icon--right"><Right /></el-icon>
        </router-link>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <el-card v-loading="loading" shadow="never" class="task-card">
      <template v-if="data?.empty">
        <el-empty description="暂时没有新任务">
          <template #description>
            <p>暂时没有新任务</p>
            <p class="empty-sub">
              {{ data.emptyReason === 'no_task' ? '当前没有可发放的题目，请等老师讲授新知识点或补充题源后再来。' : '稍后再来看看吧。' }}
            </p>
          </template>
          <el-button type="primary" @click="load">重新检查</el-button>
        </el-empty>
      </template>

      <template v-else-if="data">
        <div class="group-meta">
          <span>任务组 #{{ data.group?.id ?? '—' }}</span>
          <span v-if="data.group?.createdAt">建立于 {{ formatDateTime(data.group.createdAt) }}</span>
          <el-tag v-if="allFinished" type="success" effect="plain" size="small">本组已完成</el-tag>
        </div>

        <div class="item-list">
          <div v-for="item in data.items" :key="item.itemId" class="item" :class="`is-${item.status}`">
            <div class="item-main">
              <div class="item-title-line">
                <router-link :to="`/problems/${item.pid}`" class="item-title">
                  <span class="pid">{{ item.pid }}</span> {{ item.title }}
                </router-link>
                <el-tag size="small" effect="plain" type="info">{{ KP_LEVEL_LABEL[item.level as 'basic' | 'adv'] || item.level }}</el-tag>
                <el-tag v-if="item.isRetest" size="small" type="warning" effect="dark">复测题</el-tag>
                <el-tag size="small" :type="statusTagType(item.status)" effect="plain">
                  {{ TASK_ITEM_STATUS_LABEL[item.status as 'todo' | 'ac' | 'given_up'] || item.status }}
                </el-tag>
                <el-tag v-if="item.submitted" size="small" type="info" effect="plain">已提交</el-tag>
                <el-tag v-else size="small" type="warning" effect="plain">未提交</el-tag>
              </div>
              <div class="item-actions">
                <router-link
                  class="el-button el-button--primary el-button--small"
                  :to="`/problems/${item.pid}/submit`"
                >
                  去提交
                </router-link>
                <el-button
                  v-if="item.status === 'todo'"
                  size="small"
                  type="danger"
                  plain
                  :loading="givingId === item.itemId"
                  @click="handleGiveUp(item.itemId, !!item.submitted)"
                >
                  放弃
                </el-button>
              </div>
            </div>
          </div>
        </div>

        <div v-if="allFinished" class="finish-bar">
          <el-button type="primary" size="large" :loading="loading" @click="nextGroup">再来一组</el-button>
        </div>
      </template>

      <el-skeleton v-else :rows="4" animated />
    </el-card>
  </div>
</template>

<style scoped>
.plan-today {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 14px;
  color: var(--oj-text-muted);
}

.head-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.group-meta {
  display: flex;
  align-items: center;
  gap: 14px;
  font-size: 13px;
  color: var(--oj-text-muted);
  margin-bottom: 14px;
}

.item-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.item {
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  padding: 14px 16px;
  background: var(--oj-card-bg);
  transition: border-color 0.15s;
}

.item.is-ac {
  border-color: var(--el-color-success-light-5);
  background: var(--el-color-success-light-9);
}

.item.is-given_up {
  opacity: 0.65;
}

.item-main {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.item-title-line {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  min-width: 0;
}

.item-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--oj-text);
  text-decoration: none;
}

.item-title:hover {
  color: var(--oj-accent);
}

.pid {
  font-family: var(--oj-font-mono);
  color: var(--oj-accent);
}

.item-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.finish-bar {
  margin-top: 18px;
  text-align: center;
}

.empty-sub {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}
</style>
