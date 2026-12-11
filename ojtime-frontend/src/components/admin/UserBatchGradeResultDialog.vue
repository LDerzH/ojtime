<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { ref } from 'vue'
import type { BatchGradeResultVO } from '@/types/api'

const visible = ref(false)
const batchResult = ref<BatchGradeResultVO | null>(null)

/** 由父组件调用：传入批量设年级结果，打开结果弹窗。 */
function open(result: BatchGradeResultVO) {
  batchResult.value = result
  visible.value = true
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="批量设年级结果" width="560px" destroy-on-close>
    <template v-if="batchResult">
      <p class="result-summary">
        目标年级：<b>{{ batchResult.grade }}</b>　成功
        <b class="oj-num">{{ batchResult.updated }}</b> 人，用户不存在
        <b class="oj-num">{{ batchResult.notFound }}</b> 人
      </p>
      <el-table :data="batchResult.results" size="small" max-height="360">
        <el-table-column prop="username" label="用户名" min-width="140">
          <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.username" fallback="—" plain /></template>
        </el-table-column>
        <el-table-column label="结果" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.ok ? 'success' : 'danger'" effect="plain">
              {{ row.ok ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="message" label="说明" min-width="160" />
      </el-table>
    </template>
    <template #footer>
      <el-button type="primary" @click="visible = false">知道了</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.result-summary {
  margin: 0 0 12px;
  color: var(--oj-text-secondary);
}
</style>
