<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { resetPassword, verifyResetToken } from '@/api/auth'
import { useSettingsStore } from '@/stores/settings'
import { useThemeStore } from '@/stores/theme'
import RLink from '@/components/RLink.vue'
import logoBlue from '@/assets/ojtime-logo.png'
import logoWhite from '@/assets/ojtime-logo-white.png'

/**
 * 重置密码页（公开，路由 /reset-password?token=xxx）。
 *
 * 流程：读 token → 调后端校验 → 有效则显示设新密码表单，无效/过期则显示失效提示。
 */
const route = useRoute()
const router = useRouter()
const settingsStore = useSettingsStore()
const themeStore = useThemeStore()

const token = ref('')
const checking = ref(true)
const valid = ref(false)
const submitting = ref(false)

const formRef = ref<FormInstance>()
const form = reactive({ newPassword: '', confirmPassword: '' })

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
          callback(new Error('两次输入的密码不一致'))
        } else {
          callback()
        }
      },
      trigger: 'blur',
    },
  ],
}

async function check() {
  checking.value = true
  try {
    if (!token.value) {
      valid.value = false
      return
    }
    const res = await verifyResetToken(token.value)
    valid.value = !!res?.valid
  } catch {
    valid.value = false
  } finally {
    checking.value = false
  }
}

async function handleSubmit() {
  try {
    await formRef.value?.validate()
  } catch {
    return
  }
  submitting.value = true
  try {
    await resetPassword(token.value, form.newPassword)
    ElMessage.success('密码已重置，请用新密码登录')
    setTimeout(() => router.push('/login'), 900)
  } catch {
    // 失败原因（链接失效/密码不合规）由 request 拦截器统一弹出
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  settingsStore.load()
  token.value = typeof route.query.token === 'string' ? route.query.token : ''
  check()
})
</script>

<template>
  <div class="reset-page">
    <div class="reset-shell">
      <header class="reset-head">
        <img
          class="reset-brand"
          :src="themeStore.isDark ? logoWhite : logoBlue"
          :alt="settingsStore.siteName"
        />
        <div class="reset-sub">重置登录密码</div>
      </header>

      <el-card v-loading="checking" class="reset-card" shadow="never">
        <template v-if="valid">
          <el-form
            ref="formRef"
            :model="form"
            :rules="rules"
            label-position="top"
            @keyup.enter="handleSubmit"
          >
            <el-form-item label="新密码" prop="newPassword">
              <el-input
                v-model="form.newPassword"
                type="password"
                show-password
                placeholder="至少 6 位"
              />
            </el-form-item>
            <el-form-item label="确认新密码" prop="confirmPassword">
              <el-input
                v-model="form.confirmPassword"
                type="password"
                show-password
                placeholder="再次输入新密码"
              />
            </el-form-item>
            <el-button
              type="primary"
              class="submit-btn"
              :loading="submitting"
              @click="handleSubmit"
            >
              设置新密码
            </el-button>
          </el-form>
        </template>

        <template v-else-if="!checking">
          <div class="invalid">
            <div class="invalid-title">链接无效或已过期</div>
            <p class="invalid-desc">
              重置链接有效期 30 分钟，且只能使用一次。请返回登录页重新发起「忘记密码」。
            </p>
            <RLink to="/login" class="submit-btn el-button el-button--primary">返回登录</RLink>
          </div>
        </template>
      </el-card>

      <footer class="reset-foot">
        <span class="oj-mono">{{ settingsStore.siteName }} · V{{ settingsStore.siteVersion }}</span>
      </footer>
    </div>
  </div>
</template>

<style scoped>
.reset-page {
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

.reset-shell {
  width: 100%;
  max-width: 400px;
}

.reset-head {
  text-align: center;
  margin-bottom: 28px;
}

.reset-brand {
  display: block;
  width: 240px;
  max-width: 72%;
  height: auto;
  margin: 0 auto;
}

.reset-sub {
  margin-top: 12px;
  font-size: 13px;
  letter-spacing: 2px;
  color: var(--oj-text-secondary);
}

.reset-card {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
}

.reset-card :deep(.el-card__body) {
  padding: 24px 28px 28px;
}

.submit-btn {
  width: 100%;
  margin-top: 4px;
  letter-spacing: 4px;
  font-weight: 600;
}

.invalid {
  text-align: center;
  padding: 8px 0;
}

.invalid-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--oj-text);
  margin-bottom: 10px;
}

.invalid-desc {
  font-size: 13px;
  color: var(--oj-text-muted);
  line-height: 1.7;
  margin: 0 0 18px;
}

.reset-foot {
  margin-top: 24px;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 12px;
  letter-spacing: 1px;
}
</style>
