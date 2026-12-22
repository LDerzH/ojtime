<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { ref } from 'vue'
import type { BatchRolesResultVO, RoleBriefVO } from '@/types/api'

const visible = ref(false)
const batchRoleResult = ref<BatchRolesResultVO | null>(null)

/** 由父组件调用：传入批量设置角色结果，打开结果弹窗。 */
function open(result: BatchRolesResultVO) {
  batchRoleResult.value = result
  visible.value = true
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="批量设置角色结果" width="620px" destroy-on-close>
    <template v-if="batchRoleResult">
      <p class="result-summary">
        模式：<b>{{ batchRoleResult.mode === 'append' ? '追加' : '覆盖' }}</b>　成功
        <b class="oj-num">{{ batchRoleResult.affected }}</b> 人，无变化
        <b class="oj-num">{{ batchRoleResult.unchanged }}</b> 人，跳过
        <b class="oj-num">{{ batchRoleResult.skipped.length }}</b> 人
      </p>
      <el-alert
        v-if="batchRoleResult.skipped.length"
        type="warning"
        :closable="false"
        show-icon
        class="batch-skip-alert"
      >
        <template #title>被跳过的用户（角色未改动）</template>
        <ul class="batch-skip-list">
          <li v-for="(s, i) in batchRoleResult.skipped" :key="i">
            <UserName :user-id="s.userId" :name="s.username || ('#' + s.userId)" plain />：{{ s.reason }}
          </li>
        </ul>
      </el-alert>
      <el-table :data="batchRoleResult.details" size="small" max-height="360">
        <el-table-column prop="username" label="用户名" min-width="120">
          <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.username" fallback="—" plain /></template>
        </el-table-column>
        <el-table-column label="新增角色" min-width="130">
          <template #default="{ row }">
            <span v-if="row.added && row.added.length">{{ row.added.map((r: RoleBriefVO) => r.name).join('、') }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="移除角色" min-width="130">
          <template #default="{ row }">
            <span v-if="row.removed && row.removed.length">{{ row.removed.map((r: RoleBriefVO) => r.name).join('、') }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="最终角色" min-width="160">
          <template #default="{ row }">
            <span v-if="row.roles && row.roles.length">{{ row.roles.map((r: RoleBriefVO) => r.name).join('、') }}</span>
            <span v-else class="muted">未分配</span>
          </template>
        </el-table-column>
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

.batch-skip-alert {
  margin-bottom: 12px;
}

.batch-skip-list {
  margin: 6px 0 0;
  padding-left: 18px;
  font-size: 12px;
  line-height: 1.7;
}

.muted {
  color: var(--oj-text-muted);
}
</style>
