<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, ref, watchEffect } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft, Edit } from '@element-plus/icons-vue'
import { getTraining } from '@/api/training'
import TrainingEditDialog from '@/components/admin/TrainingEditDialog.vue'
import MyStatusTag from '@/components/MyStatusTag.vue'
import type { TrainingDetailVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { TRAINING_VISIBILITY_META, trainingVisibilityOf } from '@/utils/trainingVisibility'
import { useUserStore } from '@/stores/user'
import { canWriteScoped } from '@/utils/perm'
import RLink from '@/components/RLink.vue'
import { useGoBack } from '@/composables/useGoBack'

const route = useRoute()
const userStore = useUserStore()
const { goBack } = useGoBack('/training')

const loading = ref(false)
const training = ref<TrainingDetailVO | null>(null)

/** 有编辑权限才显示「编辑题单」（本校区任意（校级可跨校区）/ 本人是 owner） */
const canEditTraining = computed(() => {
  if (!userStore.isLoggedIn) return false
  return canWriteScoped(
    userStore.permissions,
    training.value?.ownerId,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    training.value?.campusId,
    { own: 'training.edit.own', any: 'training.edit.any', school: 'training.edit.school' },
  )
})

const sortedProblems = computed(() =>
  [...(training.value?.problems ?? [])].sort((a, b) => a.sortOrder - b.sortOrder),
)

async function load() {
  loading.value = true
  try {
    training.value = await getTraining(Number(route.params.id))
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

/** 编辑本题单：原地打开题单编辑弹窗（复用题单管理页的 TrainingEditDialog） */
const trainingDialogRef = ref<InstanceType<typeof TrainingEditDialog> | null>(null)
function goEditTraining() {
  if (!training.value) return
  trainingDialogRef.value?.openEdit(training.value.id)
}

onMounted(load)

// 动态页面标题
watchEffect(() => {
  const t = training.value
  if (t) {
    document.title = `${t.title} · 题单 · OJTime`
  }
})
</script>

<template>
  <div class="training-detail" v-loading="loading">
    <template v-if="training">
      <el-card shadow="never">
        <div class="training-header">
          <div class="training-title-row">
            <el-button class="back-link" text :icon="ArrowLeft" @click="goBack">
              返回
            </el-button>
            <h2 class="training-title">{{ training.title }}</h2>
            <el-tag
              size="small"
              :type="TRAINING_VISIBILITY_META[trainingVisibilityOf(training)].type"
              effect="plain"
            >
              {{ TRAINING_VISIBILITY_META[trainingVisibilityOf(training)].label }}
            </el-tag>
            <span class="title-spacer" />
            <el-button v-if="canEditTraining" :icon="Edit" @click="goEditTraining">
              编辑题单
            </el-button>
          </div>
          <div class="training-desc">{{ training.description || '暂无描述' }}</div>
          <div class="training-meta">
            <span>完成进度：{{ training.completedCount }} / {{ training.problemCount }}</span>
            <span>创建者：<UserName :user-id="training.ownerId" :name="training.ownerUsername" plain /></span>
            <span>创建时间：{{ formatDateTime(training.createdAt) }}</span>
          </div>
        </div>
      </el-card>

      <el-card shadow="never" class="problems-card">
        <template #header>
          <span>题目列表（{{ training.problemCount }}）</span>
        </template>
        <el-table :data="sortedProblems" stripe>
          <el-table-column label="" width="70" align="center">
            <template #default="{ row }">
              <MyStatusTag :status="row.myStatus" :problem-id="row.problemId" :ppid="row.pid" :ptitle="row.title" />
            </template>
          </el-table-column>
          <el-table-column label="#" width="80" align="center">
            <template #default="{ row }">{{ row.sortOrder }}</template>
          </el-table-column>
          <el-table-column prop="pid" label="编号" width="110" />
          <el-table-column label="题目" min-width="260">
            <template #default="{ row }">
            <RLink :to="`/problems/${row.pid}`" stop>
                {{ row.title }}
              </RLink>
            </template>
          </el-table-column>
          <el-table-column label="难度" width="90" align="center">
            <template #default="{ row }">
              <el-tag size="small" effect="plain">{{ row.difficulty }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="120" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.solved === true" size="small" type="success">已通过</el-tag>
              <el-tag v-else-if="row.solved === false" size="small" type="info" effect="plain">
                未完成
              </el-tag>
              <span v-else class="muted">-</span>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>

    <!-- 就地编辑题单（复用题单管理页弹窗） -->
    <TrainingEditDialog ref="trainingDialogRef" @saved="load" />
  </div>
</template>

<style scoped>
.training-header {
  margin-bottom: 4px;
}

.training-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.back-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--el-text-color-secondary);
  font-size: 14px;
}
.back-link:hover {
  color: var(--el-color-primary);
}

.title-spacer {
  flex: 1;
}

.training-title {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
}

.training-desc {
  margin-top: 12px;
  color: var(--oj-text-secondary);
}

.training-meta {
  margin-top: 10px;
  display: flex;
  gap: 20px;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.problems-card {
  margin-top: 16px;
}

.muted {
  color: var(--oj-text-muted);
}
</style>
