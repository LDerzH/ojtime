<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { batchSetUserRoles } from '@/api/adminUser'
import type { AdminUserVO, BatchRolesResultVO, RoleVO } from '@/types/api'

defineProps<{ roleOptions: RoleVO[]; limited?: boolean }>()

const emit = defineEmits<{ (e: 'success', result: BatchRolesResultVO): void }>()

const visible = ref(false)
const selectedRows = ref<AdminUserVO[]>([])
const saving = ref(false)
const mode = ref<'append' | 'replace'>('append')
const selectedRoleIds = ref<number[]>([])

const selectedCount = computed(() => selectedRows.value.length)

/** 由父组件调用：传入本次勾选的用户，打开弹窗。 */
function open(rows: AdminUserVO[]) {
  selectedRows.value = rows
  mode.value = 'append'
  selectedRoleIds.value = []
  visible.value = true
}

async function submit() {
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先勾选用户')
    return
  }
  if (mode.value === 'append' && selectedRoleIds.value.length === 0) {
    ElMessage.warning('追加模式下请至少选择一个角色')
    return
  }
  // 覆盖模式二次确认
  if (mode.value === 'replace') {
    const tip =
      selectedRoleIds.value.length === 0
        ? '覆盖模式且未选择任何角色：将清空所选用户的全部角色，是否继续？'
        : '覆盖模式：将清空所选用户原有角色，仅保留所选角色，是否继续？'
    try {
      await ElMessageBox.confirm(tip, '二次确认', {
        type: 'warning',
        confirmButtonText: '确认覆盖',
        cancelButtonText: '取消',
      })
    } catch {
      return
    }
  }
  saving.value = true
  try {
    const res = await batchSetUserRoles({
      userIds: selectedRows.value.map((r) => r.id),
      roleIds: selectedRoleIds.value,
      mode: mode.value,
    })
    visible.value = false
    ElMessage.success(
      `成功 ${res.affected} 人，无变化 ${res.unchanged} 人，跳过 ${res.skipped.length} 人`,
    )
    emit('success', res)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="批量设置角色" width="560px" destroy-on-close>
    <p class="role-target">
      将为已选 <b class="oj-num">{{ selectedCount }}</b> 人设置角色
      <span class="muted">（站点所有者会被自动跳过）</span>
    </p>
    <el-radio-group v-if="!limited" v-model="mode" class="batch-mode-group">
      <el-radio-button value="append">追加（保留原有角色）</el-radio-button>
      <el-radio-button value="replace">覆盖（清空后重设）</el-radio-button>
    </el-radio-group>
    <p v-if="limited" class="batch-mode-tip">仅切换负责班级学生的基础角色，其他角色会保留。</p>
    <p v-else class="batch-mode-tip">
      <template v-if="mode === 'append'">在原有角色基础上追加所选角色，已存在的自动跳过。</template>
      <template v-else>先清空所选用户的原有角色，再设为下方所选角色（不选则清空）。</template>
    </p>
    <el-checkbox-group v-model="selectedRoleIds" :max="limited ? 1 : undefined" class="role-checkbox-group">
      <el-checkbox v-for="r in roleOptions" :key="r.id" :value="r.id" class="role-checkbox">
        <span class="role-opt-name">{{ r.name }}</span>
        <el-tag v-if="r.builtin" size="small" type="info" effect="plain">内置</el-tag>
        <span class="role-opt-count oj-num">{{ r.permissionCount }} 权限点</span>
      </el-checkbox>
    </el-checkbox-group>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">确认</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.role-target {
  margin: 0 0 12px;
  font-size: 14px;
  color: var(--oj-text-secondary);
}

.batch-mode-group {
  margin-bottom: 8px;
}

.batch-mode-tip {
  margin: 0 0 12px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--oj-text-muted);
}

.muted {
  color: var(--oj-text-muted);
}

.role-checkbox-group {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.role-checkbox {
  height: auto;
  margin-right: 0;
}

.role-opt-name {
  font-weight: 600;
  margin-right: 6px;
}

.role-opt-count {
  margin-left: 8px;
  font-size: 12px;
  color: var(--oj-text-muted);
}
</style>
