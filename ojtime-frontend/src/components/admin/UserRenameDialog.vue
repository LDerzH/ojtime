<script setup lang="ts">
import UserName from '@/components/UserName.vue'
/**
 * 管理员修改用户用户名弹窗（145）。
 *
 * 参照 UserResetPasswordDialog.vue 写法：父组件传 row，管理员特权
 * （不扣费、不消耗免费机会、不受冷却限制），因此本弹窗不显示费用/冷却信息。
 * 成功后 emit('success', updatedVO)，父级可就地刷新名册。
 */
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { renameUser } from '@/api/adminUser'
import type { AdminUserVO } from '@/types/api'

const emit = defineEmits<{ (e: 'success', user: AdminUserVO): void }>()

const visible = ref(false)
const saving = ref(false)
const target = ref<AdminUserVO | null>(null)
const formRef = ref<FormInstance>()
const form = reactive({ newUsername: '' })

const rules: FormRules = {
  newUsername: [
    { required: true, message: '请输入新用户名', trigger: 'blur' },
    {
      pattern: /^(?=.*[A-Za-z_])[A-Za-z0-9_]{3,32}$/,
      message: '用户名需为 3-32 位字母、数字或下划线，且不能为纯数字',
      trigger: 'blur',
    },
  ],
}

/** 由父组件调用：传入目标用户，打开改名弹窗。 */
function open(row: AdminUserVO) {
  target.value = row
  form.newUsername = ''
  formRef.value?.clearValidate()
  visible.value = true
}

async function submit() {
  const el = formRef.value
  if (!el || !target.value) return
  try {
    await el.validate()
  } catch {
    return
  }
  const oldName = target.value.username
  saving.value = true
  try {
    const updated = await renameUser(target.value.id, {
      newUsername: form.newUsername.trim(),
    })
    ElMessage.success(`已将「${oldName}」改名为「${updated.username}」`)
    visible.value = false
    emit('success', updated)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="修改用户名" width="440px" destroy-on-close>
    <template v-if="target">
      <p class="rename-target">
        用户：<b class="oj-mono"><UserName :user-id="target.id" :name="target.username" plain /></b>
        <span class="muted">（管理员修改：不扣哇点、不受冷却限制）</span>
      </p>
      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-width="88px"
        @submit.prevent
      >
        <el-form-item label="新用户名" prop="newUsername">
          <el-input
            v-model="form.newUsername"
            placeholder="3-32 位字母、数字或下划线（不能为纯数字）"
            maxlength="32"
            @keyup.enter="submit"
          />
        </el-form-item>
      </el-form>
    </template>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">确定修改</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.rename-target {
  margin: 0 0 12px;
  font-size: 14px;
  color: var(--oj-text-secondary);
}

.muted {
  color: var(--oj-text-muted);
}

.oj-mono {
  font-family: var(--oj-font-mono, monospace);
}
</style>
