<script setup lang="ts">
import type { BatchResultVO } from '@/types/api'

/**
 * 批量操作结果展示面板（阶段100）。
 *
 * 统一呈现 BatchResultVO：请求数 / 成功数 / 失败数 + 失败明细表。
 * 供「批量操作」页各 Tab 复用。
 */
defineProps<{
  result: BatchResultVO | null
  /** 目标单位名称（如「用户」「题目」「私信」），用于文案 */
  unit?: string
}>()
</script>

<template>
  <div v-if="result" class="batch-result">
    <el-alert
      :type="result.failed > 0 ? 'warning' : 'success'"
      :closable="false"
      show-icon
      class="result-alert"
    >
      <template #default>
        共处理 <b>{{ result.requested }}</b> {{ unit || '项' }}，
        成功 <b class="ok">{{ result.success }}</b>，
        失败 <b class="fail">{{ result.failed }}</b>。
      </template>
    </el-alert>

    <el-table v-if="result.failures && result.failures.length" :data="result.failures" size="small" stripe class="fail-table">
      <el-table-column label="目标 ID" width="140">
        <template #default="{ row }">#{{ row.id }}</template>
      </el-table-column>
      <el-table-column label="失败原因" min-width="260" show-overflow-tooltip>
        <template #default="{ row }">{{ row.reason }}</template>
      </el-table-column>
    </el-table>
  </div>
</template>

<style scoped>
.batch-result {
  margin-top: 16px;
}

.result-alert {
  margin-bottom: 12px;
}

.ok {
  color: var(--el-color-success);
}

.fail {
  color: var(--el-color-danger);
}

.fail-table {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
}
</style>
