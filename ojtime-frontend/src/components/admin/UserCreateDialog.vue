<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { createUser } from '@/api/adminUser'
import { listEnabledCampuses } from '@/api/campus'
import { useUserStore } from '@/stores/user'
import { listEnabledGrades } from '@/api/grade'
import type { AdminUserCreateRequest, CampusVO, GradeVO } from '@/types/api'

const emit = defineEmits<{ (e: 'success'): void }>()

const visible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const gradeOptions = ref<GradeVO[]>([])
const campusOptions = ref<CampusVO[]>([])
const campusId = ref<number>()
const canSelectCampus = () => useUserStore().can('user.manage.school')
const form = reactive<
  Required<Pick<AdminUserCreateRequest, 'username' | 'email' | 'password' | 'realname' | 'grade' | 'clazz' | 'cultureClass'>>
>({
  username: '',
  email: '',
  password: '',
  realname: '',
  grade: '',
  clazz: '',
  cultureClass: '',
})

const rules: FormRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    {
      pattern: /^(?=.*[A-Za-z_])[A-Za-z0-9_]{3,32}$/,
      message: '3-32 位字母、数字或下划线，且不能为纯数字',
      trigger: 'blur',
    },
  ],
  email: [
    { required: true, message: '请输入邮箱', trigger: 'blur' },
    {
      pattern: /^[^@\s]+@[^@\s]+\.[^@\s]+$/,
      message: '邮箱格式不正确',
      trigger: 'blur',
    },
  ],
  password: [{ min: 6, message: '密码至少 6 位（留空则默认 123456）', trigger: 'blur' }],
}

/** 拉取启用中的年级字典（失败静默，拦截器已提示）。 */
async function loadGrades() {
  try {
    gradeOptions.value = await listEnabledGrades(campusId.value)
  } catch {
    /* 拦截器统一提示 */
  }
}

/** 由父组件调用：重置表单并打开弹窗。 */
async function open() {
  campusId.value = undefined
  campusOptions.value = []
  gradeOptions.value = []
  form.username = ''
  form.email = ''
  form.password = ''
  form.realname = ''
  form.grade = ''
  form.clazz = ''
  form.cultureClass = ''
  formRef.value?.clearValidate()
  visible.value = true
  if (canSelectCampus()) {
    campusOptions.value = await listEnabledCampuses().catch(() => [])
    campusId.value = campusOptions.value.length === 1 ? campusOptions.value[0]?.id : undefined
  }
  void loadGrades()
}

async function submitCreate() {
  const formEl = formRef.value
  if (!formEl) return
  try {
    await formEl.validate()
  } catch {
    return
  }
  saving.value = true
  try {
    await createUser({
      campusId: campusId.value,
      username: form.username.trim(),
      email: form.email.trim(),
      password: form.password || undefined,
      realname: form.realname.trim() || undefined,
      grade: form.grade.trim() || undefined,
      clazz: form.clazz.trim() || undefined,
      cultureClass: form.cultureClass.trim() || undefined,
    })
    ElMessage.success(`已添加用户 ${form.username.trim()}`)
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
  <el-dialog v-model="visible" title="添加用户" width="460px" destroy-on-close>
    <el-form ref="formRef" :model="form" :rules="rules" label-width="88px" @submit.prevent>
      <el-form-item label="用户名" prop="username">
        <el-input v-model="form.username" placeholder="3-32 位字母/数字/下划线（不能为纯数字）" />
      </el-form-item>
      <el-form-item label="邮箱" prop="email">
        <el-input v-model="form.email" placeholder="用于找回与通知，全站唯一" />
      </el-form-item>
      <el-form-item label="密码" prop="password">
        <el-input
          v-model="form.password"
          type="password"
          show-password
          placeholder="留空则默认 123456"
          autocomplete="new-password"
        />
        <div class="form-hint">留空则默认密码 123456，建议学生首次登录后修改</div>
      </el-form-item>
      <el-form-item label="姓名">
        <el-input v-model="form.realname" placeholder="选填" />
      </el-form-item>
      <el-form-item v-if="canSelectCampus()" label="校区">
        <el-select v-model="campusId" placeholder="选择校区" style="width: 100%"
                   @change="form.grade = ''; form.clazz = ''; loadGrades()">
          <el-option v-for="campus in campusOptions" :key="campus.id" :label="campus.name" :value="campus.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="年级">
        <el-select
          v-model="form.grade"
          :disabled="canSelectCampus() && campusId == null"
          clearable
          filterable
          placeholder="选填，选择年级"
          style="width: 100%"
        >
          <el-option v-for="g in gradeOptions" :key="g.id" :label="g.name" :value="g.name" />
        </el-select>
        <div class="form-hint">姓名非空且已选年级时，该用户视为「已实名」；年级需先在年级字典中维护</div>
      </el-form-item>
      <el-form-item label="教学班">
        <el-input v-model="form.clazz" placeholder="选填，需与已有教学班名称一致" />
      </el-form-item>
      <el-form-item label="文化课班级">
        <el-input v-model="form.cultureClass" maxlength="32" placeholder="选填，如 高一3班" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submitCreate">确定添加</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.form-hint {
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
}
</style>
