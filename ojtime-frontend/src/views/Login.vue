<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { register as registerApi, forgotPassword } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { useSettingsStore } from '@/stores/settings'
import { useThemeStore } from '@/stores/theme'
import logoBlue from '@/assets/ojtime-logo.png'
import logoWhite from '@/assets/ojtime-logo-white.png'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const settingsStore = useSettingsStore()
const themeStore = useThemeStore()

const activeTab = ref<'login' | 'register'>(route.query.tab === 'register' ? 'register' : 'login')
const loading = ref(false)

// 忘记密码弹窗
const forgotVisible = ref(false)
const forgotEmail = ref('')
const forgotLoading = ref(false)

function openForgot() {
  // 若用户名框里填的是邮箱，直接带入
  const u = loginForm.username.trim()
  forgotEmail.value = /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(u) ? u : ''
  forgotVisible.value = true
}

async function submitForgot() {
  const email = forgotEmail.value.trim()
  if (!email) {
    ElMessage.warning('请输入邮箱')
    return
  }
  if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) {
    ElMessage.warning('邮箱格式不正确')
    return
  }
  forgotLoading.value = true
  try {
    const res = await forgotPassword(email)
    ElMessage.success(res?.message || '如果该邮箱已注册，我们会发送重置密码邮件')
    forgotVisible.value = false
  } catch {
    // 邮件未配置 / 限流 等错误由 request 拦截器统一弹出
  } finally {
    forgotLoading.value = false
  }
}

const loginFormRef = ref<FormInstance>()
const registerFormRef = ref<FormInstance>()

const loginForm = reactive({ username: '', password: '' })
const registerForm = reactive({
  username: '',
  email: '',
  password: '',
  confirmPassword: '',
  realname: '',
  school: '',
})

const loginRules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

const registerRules: FormRules = {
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
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    {
      validator: (_rule, value, callback) => {
        if (value !== registerForm.password) {
          callback(new Error('两次输入的密码不一致'))
        } else {
          callback()
        }
      },
      trigger: 'blur',
    },
  ],
}

async function handleLogin() {
  try {
    await loginFormRef.value?.validate()
  } catch {
    return
  }
  loading.value = true
  try {
    await userStore.login({
      username: loginForm.username,
      password: loginForm.password,
    })
    ElMessage.success('登录成功')
    const redirect = (route.query.redirect as string) || '/dashboard'
    router.push(redirect)
  } catch {
    // 错误提示已由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

async function handleRegister() {
  try {
    await registerFormRef.value?.validate()
  } catch {
    return
  }
  loading.value = true
  try {
    await registerApi({
      username: registerForm.username,
      email: registerForm.email,
      password: registerForm.password,
      realname: registerForm.realname || undefined,
      school: registerForm.school || undefined,
    })
    ElMessage.success('注册成功，请登录')
    loginForm.username = registerForm.username
    loginForm.password = ''
    activeTab.value = 'login'
  } catch {
    // 错误提示已由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  // 登录页公开可读，拉取站点名（失败静默降级到默认值）
  settingsStore.load()
})

// 站点关闭注册时，若当前停在注册 tab 则切回登录
watch(
  () => settingsStore.allowRegister,
  (ok) => {
    if (!ok && activeTab.value === 'register') activeTab.value = 'login'
  },
)
</script>

<template>
  <div class="login-page">
    <div class="login-shell">
      <header class="login-head">
        <img
          class="login-brand"
          :src="themeStore.isDark ? logoWhite : logoBlue"
          :alt="settingsStore.siteName"
        />
        <div class="login-sub">自研在线评测系统 · Online Judge</div>
      </header>

      <el-card class="login-card" shadow="never">
        <el-tabs v-model="activeTab" stretch>
          <el-tab-pane label="登录" name="login">
            <el-form
              ref="loginFormRef"
              :model="loginForm"
              :rules="loginRules"
              label-position="top"
              @keyup.enter="handleLogin"
            >
              <el-form-item label="用户名" prop="username">
                <el-input v-model="loginForm.username" placeholder="请输入用户名" />
              </el-form-item>
              <el-form-item label="密码" prop="password">
                <el-input
                  v-model="loginForm.password"
                  type="password"
                  show-password
                  placeholder="请输入密码"
                />
              </el-form-item>
              <div class="forgot-row">
                <el-button link type="primary" @click="openForgot">忘记密码？</el-button>
              </div>
              <el-button
                type="primary"
                class="submit-btn"
                :loading="loading"
                @click="handleLogin"
              >
                登录
              </el-button>
            </el-form>
          </el-tab-pane>

          <el-tab-pane v-if="settingsStore.allowRegister" label="注册" name="register">
            <el-form
              ref="registerFormRef"
              :model="registerForm"
              :rules="registerRules"
              label-position="top"
              @keyup.enter="handleRegister"
            >
              <el-form-item label="用户名" prop="username">
                <el-input v-model="registerForm.username" placeholder="3-32 位字母/数字/下划线（不能为纯数字）" />
              </el-form-item>
              <el-form-item label="邮箱" prop="email">
                <el-input v-model="registerForm.email" placeholder="用于找回与通知，全站唯一" />
              </el-form-item>
              <el-form-item label="密码" prop="password">
                <el-input
                  v-model="registerForm.password"
                  type="password"
                  show-password
                  placeholder="至少 6 位"
                />
              </el-form-item>
              <el-form-item label="确认密码" prop="confirmPassword">
                <el-input
                  v-model="registerForm.confirmPassword"
                  type="password"
                  show-password
                  placeholder="再次输入密码"
                />
              </el-form-item>
              <el-form-item label="真实姓名（可选）" prop="realname">
                <el-input v-model="registerForm.realname" placeholder="选填" />
              </el-form-item>
              <el-form-item label="学校（可选）" prop="school">
                <el-input v-model="registerForm.school" placeholder="选填" />
              </el-form-item>
              <el-button
                type="primary"
                class="submit-btn"
                :loading="loading"
                @click="handleRegister"
              >
                注册
              </el-button>
            </el-form>
          </el-tab-pane>
        </el-tabs>
      </el-card>

      <footer class="login-foot">
        <span class="oj-mono">{{ settingsStore.siteName }} · V{{ settingsStore.siteVersion }}</span>
      </footer>
    </div>

    <el-dialog v-model="forgotVisible" title="找回密码" width="380px" append-to-body>
      <p class="forgot-tip">
        输入注册时使用的邮箱，我们会发送一封包含重置链接的邮件（链接 30 分钟内有效）。
      </p>
      <el-input
        v-model="forgotEmail"
        placeholder="请输入注册邮箱"
        @keyup.enter="submitForgot"
      />
      <template #footer>
        <el-button @click="forgotVisible = false">取消</el-button>
        <el-button type="primary" :loading="forgotLoading" @click="submitForgot">发送重置邮件</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.login-page {
  min-height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background-color: var(--oj-bg);
  background-image:
    radial-gradient(circle at 1px 1px, var(--oj-border-dashed) 1px, transparent 0);
  background-size: 26px 26px;
  padding: 40px 16px;
  box-sizing: border-box;
}

.login-shell {
  width: 100%;
  max-width: 400px;
}

.login-head {
  text-align: center;
  margin-bottom: 28px;
}

.login-brand {
  display: block;
  width: 240px;
  max-width: 72%;
  height: auto;
  margin: 0 auto;
}

.login-sub {
  margin-top: 12px;
  font-size: 13px;
  letter-spacing: 2px;
  color: var(--oj-text-secondary);
}

.login-card {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
}

.login-card :deep(.el-card__body) {
  padding: 24px 28px 28px;
}

.login-card :deep(.el-tabs__item) {
  font-size: 15px;
  letter-spacing: 2px;
}

.submit-btn {
  width: 100%;
  margin-top: 4px;
  letter-spacing: 4px;
  font-weight: 600;
}

.forgot-row {
  display: flex;
  justify-content: flex-end;
  margin: -8px 0 4px;
}

.forgot-row :deep(.el-button) {
  font-size: 13px;
  padding: 0;
}

.forgot-tip {
  margin: 0 0 12px;
  font-size: 13px;
  color: var(--oj-text-muted);
  line-height: 1.7;
}

.login-foot {
  margin-top: 24px;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 12px;
  letter-spacing: 1px;
}
</style>
