<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { ref } from 'vue'
import { listRejudgeLogs } from '@/api/record'
import type { ProblemListItemVO, RejudgeLogVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'

const historyVisible = ref(false)
const historyLoading = ref(false)
const historyProblemId = ref<number | null>(null)
const historyProblemTitle = ref('')
const historyLogs = ref<RejudgeLogVO[]>([])
const historyTotal = ref(0)
const historyPage = ref(1)
const historySize = ref(10)

function open(row: ProblemListItemVO) {
  historyProblemId.value = row.id
  historyProblemTitle.value = `${row.pid} ${row.title}`
  historyPage.value = 1
  historySize.value = 10
  historyLogs.value = []
  historyTotal.value = 0
  historyVisible.value = true
  loadHistory()
}

async function loadHistory() {
  if (historyProblemId.value == null) return
  historyLoading.value = true
  try {
    const data = await listRejudgeLogs({
      problemId: historyProblemId.value,
      page: historyPage.value,
      size: historySize.value,
    })
    historyLogs.value = data.items
    historyTotal.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    historyLoading.value = false
  }
}

function scopeLabel(s: string): string {
  return s === 'problem' ? '整题' : s === 'record' ? '单条' : s
}

defineExpose({ open })
</script>

<template>
  <!-- 重测历史 dialog -->
  <el-dialog
    v-model="historyVisible"
    :title="`重测历史 · ${historyProblemTitle}`"
    width="720px"
    destroy-on-close
  >
    <el-table v-loading="historyLoading" :data="historyLogs" stripe size="small">
      <el-table-column label="时间" width="170">
        <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作者" width="130">
        <template #default="{ row }"><UserName :user-id="row.operatorId" :name="row.operatorName || '-'" plain /></template>
      </el-table-column>
      <el-table-column label="范围" width="90" align="center">
        <template #default="{ row }">
          <el-tag
            size="small"
            :type="row.scope === 'problem' ? 'warning' : 'info'"
            effect="plain"
          >
            {{ scopeLabel(row.scope) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="目标" width="90" align="center">
        <template #default="{ row }">
          <span v-if="row.scope === 'record'" class="mono">#{{ row.targetId }}</span>
          <span v-else>-</span>
        </template>
      </el-table-column>
      <el-table-column label="影响条数" width="100" align="right">
        <template #default="{ row }">{{ row.recordCount }}</template>
      </el-table-column>
      <el-table-column label="跳过" width="80" align="right">
        <template #default="{ row }">{{ row.skippedCount }}</template>
      </el-table-column>
    </el-table>
    <el-empty
      v-if="!historyLoading && historyLogs.length === 0"
      description="暂无重测记录"
      :image-size="80"
    />
    <div v-if="historyTotal > 0" class="pager">
      <el-pagination
        v-model:current-page="historyPage"
        v-model:page-size="historySize"
        :total="historyTotal"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        @current-change="loadHistory"
        @size-change="loadHistory"
      />
    </div>
    <template #footer>
      <el-button @click="historyVisible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.mono {
  font-family: var(--oj-font-mono, monospace);
}
</style>
