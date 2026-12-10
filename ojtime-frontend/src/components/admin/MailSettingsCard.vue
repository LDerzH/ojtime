<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { adminUpdateSettings } from '@/api/setting'
import { sendTestMail } from '@/api/mail'
import { useUserStore } from '@/stores/user'

/**
 * 系统设置 —— 邮件设置卡片（mail.* + site.baseUrl）。
 *
 * 独立子组件：初始值来自父组件单次 GET 的结果（prop settings）；保存 / 测试邮件在组件内完成。
 * 请求路径、payload 结构、文案与样式与拆分前完全一致。
 */
const props = defineProps<{
  settings: Record<string, string>
  loading: boolean
}>()

const userStore = useUserStore()

const mailEnabled = ref(false)
const mailHost = ref('')
const mailPort = ref(465)
const mailUsername = ref('')
const mailPassword = ref('')
const mailFrom = ref('')
const mailFromName = ref('OJTime 在线评测')
const mailSsl = ref(true)
const siteBaseUrl = ref('')
const testTo = ref('')
const testing = ref(false)
const savingMail = ref(false)

function initFrom(data: Record<string, string>) {
  mailEnabled.value = (data['mail.enabled'] ?? 'false') === 'true'
  mailHost.value = data['mail.host'] ?? ''
  mailPort.value = Number(data['mail.port'] ?? '465') || 465
  mailUsername.value = data['mail.username'] ?? ''
  mailPassword.value = data['mail.password'] ?? ''
  mailFrom.value = data['mail.from'] ?? ''
  mailFromName.value = data['mail.fromName'] ?? 'OJTime 在线评测'
  mailSsl.value = (data['mail.ssl'] ?? 'true') !== 'false'
  siteBaseUrl.value = data['site.baseUrl'] ?? ''
}

watch(() => props.settings, (data) => initFrom(data || {}), { immediate: true })

async function saveMail() {
  if (mailEnabled.value && !mailHost.value.trim()) {
    ElMessage.warning('开启邮件服务时必须填写 SMTP 服务器地址')
    return
  }
  if (!siteBaseUrl.value.trim()) {
    ElMessage.warning('站点基地址不能为空')
    return
  }
  savingMail.value = true
  try {
    await adminUpdateSettings({
      'site.baseUrl': siteBaseUrl.value.trim(),
      'mail.enabled': mailEnabled.value ? 'true' : 'false',
      'mail.host': mailHost.value.trim(),
      'mail.port': String(mailPort.value),
      'mail.username': mailUsername.value.trim(),
      // 留空 / 仅掩码 = 后端保留原值
      'mail.password': mailPassword.value.trim(),
      'mail.from': mailFrom.value.trim(),
      'mail.fromName': mailFromName.value.trim(),
      'mail.ssl': mailSsl.value ? 'true' : 'false',
    })
    ElMessage.success('邮件设置已保存')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    savingMail.value = false
  }
}

async function sendTest() {
  if (!testTo.value.trim()) {
    ElMessage.warning('请填写收件人邮箱')
    return
  }
  testing.value = true
  try {
    const res = await sendTestMail(testTo.value.trim())
    ElMessage.success(res?.message || '测试邮件已发送')
  } catch {
    // 失败原因（SMTP 摘要）由拦截器弹出
  } finally {
    testing.value = false
  }
}
</script>

<template>
  <el-card id="sec-mail" v-loading="loading" shadow="never" class="mail-card">
    <template #header>
      <div class="card-head">
        <span class="card-title">邮件设置</span>
        <span class="card-desc">SMTP 发信配置（用于「忘记密码」邮件重置）</span>
      </div>
    </template>

    <el-alert
      v-if="!mailEnabled"
      type="info"
      :closable="false"
      show-icon
      title="邮件服务当前未开启"
      description="未配置 SMTP 账号时，「忘记密码」无法发信；填写下方配置并开启后可先点「发送测试邮件」自检。"
      class="mail-alert"
    />

    <el-form label-width="160px" label-position="left" class="setting-form">
      <el-divider content-position="left">基础</el-divider>

      <el-form-item label="开启邮件服务">
        <el-switch v-model="mailEnabled" />
        <span class="switch-hint">关闭时所有发信失败，接口返回「邮件服务未配置」</span>
      </el-form-item>

      <el-form-item label="站点基地址">
        <el-input v-model="siteBaseUrl" placeholder="http://120.53.91.100" maxlength="200" />
        <div class="form-hint">重置密码邮件里的链接前缀（如 <code>http://120.53.91.100</code>），末尾可带不带 /</div>
      </el-form-item>

      <el-form-item label="发件人名称">
        <el-input v-model="mailFromName" placeholder="OJTime 在线评测" maxlength="80" />
        <div class="form-hint">收件人看到的发件人显示名</div>
      </el-form-item>

      <el-divider content-position="left">SMTP 服务器</el-divider>

      <el-form-item label="SMTP 服务器">
        <el-input v-model="mailHost" placeholder="如 smtp.qq.com" maxlength="200" />
      </el-form-item>

      <el-form-item label="端口">
        <el-input-number v-model="mailPort" :min="1" :max="65535" />
        <span class="switch-hint">QQ 邮箱：465（SSL）或 587（STARTTLS）</span>
      </el-form-item>

      <el-form-item label="使用 SSL">
        <el-switch v-model="mailSsl" />
        <span class="switch-hint">465 端口开 SSL；587 端口关 SSL（自动走 STARTTLS）；本地调试可关</span>
      </el-form-item>

      <el-form-item label="SMTP 用户名">
        <el-input v-model="mailUsername" placeholder="通常是发件邮箱，如 xxx@qq.com" maxlength="200" />
      </el-form-item>

      <el-form-item label="SMTP 授权码">
        <el-input
          v-model="mailPassword"
          type="password"
          show-password
          placeholder="授权码（留空/仅掩码=不改）"
          maxlength="300"
        />
        <div class="form-hint">
          不是邮箱登录密码，而是邮箱后台开启 SMTP 后生成的<b>授权码</b>；仅回显掩码，不会明文返回
        </div>
      </el-form-item>

      <el-form-item label="发件地址">
        <el-input v-model="mailFrom" placeholder="留空则用 SMTP 用户名" maxlength="200" />
        <div class="form-hint">多数邮箱要求发件地址与登录用户名一致，建议留空</div>
      </el-form-item>

      <el-divider content-position="left">测试</el-divider>

      <el-form-item label="发送测试邮件">
        <div class="mail-test-row">
          <el-input v-model="testTo" placeholder="收件邮箱，如 me@example.com" class="mail-test-input" />
          <el-button :loading="testing" @click="sendTest">发送测试邮件</el-button>
        </div>
        <div class="form-hint">测试用当前<b>已保存</b>的配置发信；改完配置请先「保存邮件设置」再测试</div>
      </el-form-item>

      <el-form-item>
        <el-button
          v-if="userStore.can('system.setting')"
          type="primary"
          :loading="savingMail"
          @click="saveMail"
        >保存邮件设置</el-button>
      </el-form-item>
    </el-form>
  </el-card>
</template>

<style scoped>
.card-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
}

.card-title {
  font-family: var(--oj-font-serif);
  font-size: 20px;
  font-weight: 700;
  color: var(--oj-text);
}

.card-desc {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.setting-form {
  max-width: 640px;
}

.form-hint {
  margin-top: 6px;
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
}

.form-hint code {
  font-family: var(--oj-font-mono, monospace);
  color: var(--oj-accent);
}

.switch-hint {
  margin-left: 12px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.mail-card {
  max-width: 720px;
  margin-top: 20px;
}

.mail-alert {
  margin-bottom: 16px;
}

.mail-test-row {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
}

.mail-test-input {
  max-width: 320px;
}
</style>
