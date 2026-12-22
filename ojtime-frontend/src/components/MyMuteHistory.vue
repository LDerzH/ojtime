<script setup lang="ts">
import { ref } from 'vue'
import { listMyMutes } from '@/api/moderationHistory'
import { muteScopeLabels } from '@/constants/moderationReasons'
import { formatDateTime } from '@/utils/format'
import type { MuteRowVO, MuteScopeKey } from '@/types/api'

const visible = ref(false)
const loading = ref(false)
const failed = ref(false)
const entries = ref<MuteRowVO[]>([])

async function open() {
  visible.value = true
  if (loading.value) return
  entries.value = []
  loading.value = true
  failed.value = false
  try {
    entries.value = await listMyMutes()
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

function status(row: MuteRowVO) {
  if (row.liftedBy || (row.liftedAt && (!row.expiresAt || Date.parse(row.liftedAt) < Date.parse(row.expiresAt)))) {
    return '已解除'
  }
  if (row.expiresAt && Date.parse(row.expiresAt) <= Date.now()) return '已到期'
  return row.active ? '生效中' : '已解除'
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="我的禁言记录" width="min(810px, 95vw)" destroy-on-close>
    <div v-loading="loading">
      <el-table :data="entries" :empty-text="failed ? '禁言记录加载失败' : '暂无禁言记录'" max-height="480">
        <!-- @vue-generic {MuteRowVO} -->
        <el-table-column label="状态" width="90">
          <template #default="{ row }">{{ status(row) }}</template>
        </el-table-column>
        <el-table-column label="限制范围" min-width="125">
          <template #default="{ row }">
            {{ row.scope.map((scope: MuteScopeKey) => muteScopeLabels[scope] || scope).join('、') }}
          </template>
        </el-table-column>
        <el-table-column label="原因" min-width="185">
          <template #default="{ row }">{{ row.reason || '未记录具体原因' }}</template>
        </el-table-column>
        <el-table-column label="开始时间" min-width="150">
          <template #default="{ row }">{{ formatDateTime(row.mutedAt) }}</template>
        </el-table-column>
        <el-table-column label="到期时间" min-width="150">
          <template #default="{ row }">{{ row.expiresAt ? formatDateTime(row.expiresAt) : '永久' }}</template>
        </el-table-column>
      </el-table>
      <el-button v-if="failed" @click="open">重试</el-button>
    </div>
  </el-dialog>
</template>
