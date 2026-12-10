<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { CircleCheckFilled, CircleCloseFilled } from '@element-plus/icons-vue'
import { verifyEmailChange } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { useSettingsStore } from '@/stores/settings'
import RLink from '@/components/RLink.vue'

/**
 * 邮箱修改验证结果页（151，公开，路由 /verify-email?token=xxx）。
 *
 * 用户在「修改个人资料」申请换邮箱后，会收到发往「新邮箱」的验证邮件；
 * 点击其中的链接进入本页 → 调后端完成换绑 → 展示成功/失败原因。
 * 公开：用户可能未登录 / 在不同设备操作。
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const settingsStore = useSettingsStore()

const token = ref('')
const checking = ref(true)
const success = ref(false)
const message = ref('')
const newEmail = ref('')

onMounted(async () => {
  settingsStore.load()
  token.value = typeof route.query.token === 'string' ? route.query.token : ''
  if (!token.value) {
    checking.value = false
    success.value = false
    message.value = '验证链接缺少 token，请从邮件中重新打开完整链接'
    return
  }
  try {
    const res = await verifyEmailChange(token.value)
    success.value = true
    message.value = res?.message || '邮箱修改成功'
    newEmail.value = res?.email || ''
    // 若为当前登录用户，刷新其用户信息（邮箱已变更）
    if (userStore.isLoggedIn) void userStore.fetchMe().catch(() => {})
  } catch (e) {
    success.value = false
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    message.value = err?.response?.data?.message || err?.message || '验证失败，链接可能已失效'
  } finally {
    checking.value = false
  }
})

function goHome() {
  router.push('/dashboard')
}
function goProfile() {
  if (userStore.isLoggedIn) router.push('/settings/profile')
  else router.push('/login')
}
</script>

<template>
  <div class="verify-page">
    <div class="verify-shell">
      <el-card v-loading="checking" class="verify-card" shadow="never">
        <div v-if="!checking" class="result" :class="success ? 'ok' : 'fail'">
          <el-icon class="result-icon">
            <CircleCheckFilled v-if="success" />
            <CircleCloseFilled v-else />
          </el-icon>
          <div class="result-title">
            {{ success ? '邮箱修改成功' : '邮箱验证失败' }}
          </div>
          <p class="result-desc">
            {{ message }}
            <template v-if="success && newEmail">
              <br />当前邮箱已更新为 <b class="oj-mono">{{ newEmail }}</b>。
            </template>
          </p>
          <div class="result-actions">
            <RLink
              v-if="success && userStore.isLoggedIn"
              to="/settings/profile"
              class="el-button el-button--primary"
            >
              返回个人资料
            </RLink>
            <RLink to="/dashboard" class="el-button el-button--default">返回首页</RLink>
          </div>
        </div>
      </el-card>
      <footer class="verify-foot">
        <span class="oj-mono">{{ settingsStore.siteName }} · V{{ settingsStore.siteVersion }}</span>
      </footer>
    </div>
  </div>
</template>

<style scoped>
.verify-page {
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

.verify-shell {
  width: 100%;
  max-width: 440px;
}

.verify-card {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
}

.verify-card :deep(.el-card__body) {
  padding: 32px 28px;
}

.result {
  text-align: center;
}

.result-icon {
  font-size: 52px;
  margin-bottom: 14px;
}

.result.ok .result-icon {
  color: var(--el-color-success);
}

.result.fail .result-icon {
  color: var(--el-color-danger);
}

.result-title {
  font-size: 17px;
  font-weight: 700;
  color: var(--oj-text);
  margin-bottom: 10px;
}

.result-desc {
  font-size: 13px;
  color: var(--oj-text-muted);
  line-height: 1.8;
  margin: 0 0 20px;
}

.result-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
}

.verify-foot {
  margin-top: 24px;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 12px;
  letter-spacing: 1px;
}
</style>
