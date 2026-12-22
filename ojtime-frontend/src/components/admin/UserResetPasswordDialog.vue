<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { resetUserPassword } from '@/api/adminUser'
import type { AdminUserVO } from '@/types/api'

const visible = ref(false)
const saving = ref(false)
const target = ref<AdminUserVO | null>(null)
const formRef = ref<FormInstance>()
const form = reactive({
  newPassword: '',
  confirmPassword: '',
})

const rules: FormRules = {
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (_rule, value, callback) => {
        if (value !== form.newPassword) {
          callback(new Error('两次输入的新密码不一致'))
        } else {
          callback()
        }
      },
      trigger: 'blur',
    },
  ],
}

/** 由父组件调用：传入目标用户，打开重置密码弹窗。 */
function open(row: AdminUserVO) {
  target.value = row
  form.newPassword = ''
  form.confirmPassword = ''
  formRef.value?.clearValidate()
  visible.value = true
}

async function submitReset() {
  const formEl = formRef.value
  if (!formEl || !target.value) return
  try {
    await formEl.validate()
  } catch {
    return
  }
  saving.value = true
  try {
    await resetUserPassword(target.value.id, { newPassword: form.newPassword })
    ElMessage.success(`已重置 ${target.value.username} 的密码`)
    visible.value = false
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="重置密码" width="440px" destroy-on-close>
    <template v-if="target">
      <p class="reset-target">
        用户：<b class="oj-mono"><UserName :user-id="target.id" :name="target.username" plain /></b>
        <span class="muted">（将直接覆盖其登录密码，无需原密码）</span>
      </p>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px" @submit.prevent>
        <el-form-item label="新密码" prop="newPassword">
          <el-input
            v-model="form.newPassword"
            type="password"
            show-password
            autocomplete="new-password"
            placeholder="至少 6 位"
          />
        </el-form-item>
        <el-form-item label="确认新密码" prop="confirmPassword">
          <el-input
            v-model="form.confirmPassword"
            type="password"
            show-password
            autocomplete="new-password"
            placeholder="再次输入新密码"
            @keyup.enter="submitReset"
          />
        </el-form-item>
      </el-form>
    </template>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submitReset">确定重置</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.reset-target {
  margin: 0 0 12px;
  font-size: 14px;
  color: var(--oj-text-secondary);
}

.muted {
  color: var(--oj-text-muted);
}
</style>
