<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { setUserRoles } from '@/api/role'
import type { AdminUserVO, RoleVO } from '@/types/api'

const props = defineProps<{ roleOptions: RoleVO[]; limited?: boolean }>()

const emit = defineEmits<{ (e: 'success'): void }>()

const visible = ref(false)
const saving = ref(false)
const target = ref<AdminUserVO | null>(null)
const selected = ref<number[]>([])

/** 由父组件调用：传入目标用户，打开分配角色弹窗。 */
function open(row: AdminUserVO) {
  target.value = row
  selected.value = (row.roles ?? []).map((r) => r.id)
    .filter(id => props.roleOptions.some(role => role.id === id))
  visible.value = true
}

async function saveRoles() {
  if (!target.value) return
  if (target.value.isOwner || target.value.isSystem) {
    ElMessage.warning('受保护账号（站点所有者/系统账号）权限恒为全量，不可修改角色')
    return
  }
  saving.value = true
  try {
    await setUserRoles(target.value.id, selected.value)
    ElMessage.success('角色已更新')
    visible.value = false
    emit('success')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="分配角色" width="520px" destroy-on-close>
    <template v-if="target">
      <p class="role-target">
        用户：<b class="oj-mono"><UserName :user-id="target.id" :name="target.username" plain /></b>
        <span class="muted">{{ limited ? '（仅切换基础学生角色）' : '（可多选）' }}</span>
      </p>
      <el-checkbox-group v-model="selected" :max="limited ? 1 : undefined" class="role-checkbox-group">
        <el-checkbox v-for="r in roleOptions" :key="r.id" :value="r.id" class="role-checkbox">
          <span class="role-opt-name">{{ r.name }}</span>
          <el-tag v-if="r.builtin" size="small" type="info" effect="plain">内置</el-tag>
          <span class="role-opt-count oj-num">{{ r.permissionCount }} 权限点</span>
        </el-checkbox>
      </el-checkbox-group>
    </template>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="saveRoles">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.role-target {
  margin: 0 0 12px;
  font-size: 14px;
  color: var(--oj-text-secondary);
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
