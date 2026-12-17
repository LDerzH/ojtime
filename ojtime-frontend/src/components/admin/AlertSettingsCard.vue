<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { adminUpdateSettings, testAlertChannels } from '@/api/setting'
import type { AlertTestChannel } from '@/api/setting'
import { useUserStore } from '@/stores/user'

/**
 * 系统设置 —— 健康告警卡片（alert.*）。
 *
 * 宿主机每分钟运行的健康检查（ojtime-healthcheck / ojtime-alert）直接读取数据库里的
 * mail.* + alert.* 配置，保存后下一次探测即生效，无需重启任何服务。
 * 邮件通道复用「邮件设置」的 SMTP；微信通道支持企业微信群机器人 / Server酱 / PushPlus。
 */
const props = defineProps<{
  settings: Record<string, string>
  loading: boolean
}>()

const userStore = useUserStore()

/** 后端约定的「清除已保存密钥」标记（与 AlertSettings.CLEAR_SENTINEL 一致） */
const CLEAR_SENTINEL = '__OJ_CLEAR__'
const MASK = '****'

const alertEnabled = ref(true)
const emailEnabled = ref(true)
const emailTo = ref('')
const cooldownSec = ref(1800)
const restartThreshold = ref(3)
const restartWindowSec = ref(600)

// 微信通道密钥（后端只回显掩码；留空/仅掩码 = 保留原值）
const wecomWebhook = ref('')
const serverchanKey = ref('')
const pushplusToken = ref('')
// 是否已保存过（用于显示「清除」按钮与「保存后清除」提示）
const wecomSaved = ref(false)
const serverchanSaved = ref(false)
const pushplusSaved = ref(false)
// 用户点击了「清除」，保存时发送 CLEAR_SENTINEL
const wecomClear = ref(false)
const serverchanClear = ref(false)
const pushplusClear = ref(false)

const mailEnabled = ref(false)
const savingAlert = ref(false)
const testingAlert = ref(false)
const testResults = ref<AlertTestChannel[]>([])
const testMessage = ref('')

function looksMasked(v: string | undefined) {
  return !!v && v.includes(MASK)
}

function initFrom(data: Record<string, string>) {
  alertEnabled.value = (data['alert.enabled'] ?? 'true') !== 'false'
  emailEnabled.value = (data['alert.email.enabled'] ?? 'true') !== 'false'
  emailTo.value = data['alert.email.to'] ?? ''
  cooldownSec.value = Number(data['alert.cooldownSec'] ?? '1800') || 1800
  restartThreshold.value = Number(data['alert.restartThreshold'] ?? '3') || 3
  restartWindowSec.value = Number(data['alert.restartWindowSec'] ?? '600') || 600
  mailEnabled.value = (data['mail.enabled'] ?? 'false') === 'true'

  const wecom = data['alert.wecom.webhook'] ?? ''
  const sc = data['alert.serverchan.key'] ?? ''
  const pp = data['alert.pushplus.token'] ?? ''
  wecomSaved.value = looksMasked(wecom)
  serverchanSaved.value = looksMasked(sc)
  pushplusSaved.value = looksMasked(pp)
  wecomWebhook.value = wecom
  serverchanKey.value = sc
  pushplusToken.value = pp
  wecomClear.value = false
  serverchanClear.value = false
  pushplusClear.value = false
  testResults.value = []
  testMessage.value = ''
}

watch(() => props.settings, (data) => initFrom(data || {}), { immediate: true })

function markClear(which: 'wecom' | 'serverchan' | 'pushplus') {
  if (which === 'wecom') {
    wecomClear.value = true
    wecomWebhook.value = ''
  } else if (which === 'serverchan') {
    serverchanClear.value = true
    serverchanKey.value = ''
  } else {
    pushplusClear.value = true
    pushplusToken.value = ''
  }
}

function formPayload(): Record<string, string> {
  return {
    'alert.enabled': alertEnabled.value ? 'true' : 'false',
    'alert.email.enabled': emailEnabled.value ? 'true' : 'false',
    'alert.email.to': emailTo.value.trim(),
    'alert.cooldownSec': String(cooldownSec.value),
    'alert.restartThreshold': String(restartThreshold.value),
    'alert.restartWindowSec': String(restartWindowSec.value),
    'alert.wecom.webhook': wecomClear.value ? CLEAR_SENTINEL : wecomWebhook.value.trim(),
    'alert.serverchan.key': serverchanClear.value ? CLEAR_SENTINEL : serverchanKey.value.trim(),
    'alert.pushplus.token': pushplusClear.value ? CLEAR_SENTINEL : pushplusToken.value.trim(),
  }
}

async function saveAlert() {
  if (cooldownSec.value < 60 || cooldownSec.value > 86400) {
    ElMessage.warning('重复提醒间隔需在 60 ~ 86400 秒之间')
    return
  }
  if (restartThreshold.value < 1 || restartThreshold.value > 20) {
    ElMessage.warning('反复重启阈值需在 1 ~ 20 次之间')
    return
  }
  if (restartWindowSec.value < 60 || restartWindowSec.value > 86400) {
    ElMessage.warning('统计时间窗需在 60 ~ 86400 秒之间')
    return
  }
  savingAlert.value = true
  try {
    const data = await adminUpdateSettings(formPayload())
    initFrom(data || {})
    ElMessage.success('健康告警设置已保存，下一次探测（约 1 分钟内）生效')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    savingAlert.value = false
  }
}

async function sendTestAlert() {
  testingAlert.value = true
  testResults.value = []
  testMessage.value = ''
  try {
    const res = await testAlertChannels()
    testResults.value = res?.channels ?? []
    testMessage.value = res?.message ?? ''
    if (res?.ok) {
      ElMessage.success(res.message || '测试告警已发送')
    } else {
      ElMessage.warning(res?.message || '测试告警未全部成功，请查看结果')
    }
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    testingAlert.value = false
  }
}
</script>

<template>
  <el-card id="sec-alert" v-loading="loading" shadow="never" class="alert-card">
    <template #header>
      <div class="card-head">
        <span class="card-title">健康告警</span>
        <span class="card-desc">网站不可用、反复重启、恢复时通过邮件 / 微信通知站长</span>
      </div>
    </template>

    <el-alert
      v-if="!mailEnabled && emailEnabled"
      type="info"
      :closable="false"
      show-icon
      title="站点邮件服务当前未开启"
      description="邮件告警复用上方「邮件设置」里的 SMTP；需要邮件通知时请先到邮件设置开启并测试通过，或仅使用下方微信推送通道。"
      class="alert-tip"
    />

    <el-form label-width="160px" label-position="left" class="setting-form">
      <el-divider content-position="left">触发设置</el-divider>

      <el-form-item label="开启告警">
        <el-switch v-model="alertEnabled" />
        <span class="switch-hint">关闭后健康检查仍会自动重启并写日志，但不发送任何通知</span>
      </el-form-item>

      <el-form-item label="重复提醒间隔">
        <el-input-number v-model="cooldownSec" :min="60" :max="86400" :step="60" />
        <span class="switch-hint">秒；同一故障持续期间每隔这么久再提醒一次（默认 1800 = 30 分钟）</span>
      </el-form-item>

      <el-form-item label="反复重启阈值">
        <el-input-number v-model="restartThreshold" :min="1" :max="20" />
        <span class="switch-hint">次；时间窗内自动重启达到该次数，升级为「反复重启」告警</span>
      </el-form-item>

      <el-form-item label="统计时间窗">
        <el-input-number v-model="restartWindowSec" :min="60" :max="86400" :step="60" />
        <span class="switch-hint">秒；默认 600，即 10 分钟内重启 ≥3 次触发反复重启告警</span>
      </el-form-item>

      <el-divider content-position="left">邮件告警（复用「邮件设置」的 SMTP）</el-divider>

      <el-form-item label="发送邮件">
        <el-switch v-model="emailEnabled" />
        <span class="switch-hint">复用站点已配置的 SMTP 发信；站点邮件服务开启时即可用</span>
      </el-form-item>

      <el-form-item label="收件人邮箱">
        <el-input v-model="emailTo" placeholder="留空 = 发给站点发件邮箱（mail.from）" maxlength="500" />
        <div class="form-hint">多个收件人用英文逗号分隔，如 a@qq.com,b@163.com；留空时发给邮件设置里的发件邮箱</div>
      </el-form-item>

      <el-divider content-position="left">微信提醒（可选，可同时配置多个）</el-divider>

      <el-form-item label="企业微信机器人">
        <div class="secret-row">
          <el-input
            v-model="wecomWebhook"
            :placeholder="wecomSaved ? '已保存（留空不变，填写新值覆盖）' : 'https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=...'"
            maxlength="500"
          />
          <el-button v-if="wecomSaved" link type="danger" @click="markClear('wecom')">清除</el-button>
        </div>
        <div class="form-hint">
          企业微信群 → 群设置 → 群机器人 → 添加机器人，复制 Webhook 地址；
          <span v-if="wecomClear" class="clear-hint">保存后将清除已保存的 Webhook</span>
        </div>
      </el-form-item>

      <el-form-item label="Server酱 SendKey">
        <div class="secret-row">
          <el-input
            v-model="serverchanKey"
            type="password"
            show-password
            :placeholder="serverchanSaved ? '已保存（留空不变，填写新值覆盖）' : 'sct.ftqq.com 微信扫码登录后获取'"
            maxlength="300"
          />
          <el-button v-if="serverchanSaved" link type="danger" @click="markClear('serverchan')">清除</el-button>
        </div>
        <div class="form-hint">
          前往 <code>sct.ftqq.com</code> 微信扫码登录获取 SendKey，推送直达个人微信；
          <span v-if="serverchanClear" class="clear-hint">保存后将清除已保存的 SendKey</span>
        </div>
      </el-form-item>

      <el-form-item label="PushPlus Token">
        <div class="secret-row">
          <el-input
            v-model="pushplusToken"
            type="password"
            show-password
            :placeholder="pushplusSaved ? '已保存（留空不变，填写新值覆盖）' : 'pushplus.plus 微信扫码登录后获取 token'"
            maxlength="300"
          />
          <el-button v-if="pushplusSaved" link type="danger" @click="markClear('pushplus')">清除</el-button>
        </div>
        <div class="form-hint">
          前往 <code>pushplus.plus</code> 微信扫码登录获取 token，推送直达个人微信；
          <span v-if="pushplusClear" class="clear-hint">保存后将清除已保存的 Token</span>
        </div>
      </el-form-item>

      <el-divider content-position="left">保存与测试</el-divider>

      <el-form-item>
        <el-button
          v-if="userStore.can('system.setting')"
          type="primary"
          :loading="savingAlert"
          @click="saveAlert"
        >保存告警设置</el-button>
        <el-button
          v-if="userStore.can('system.setting')"
          :loading="testingAlert"
          @click="sendTestAlert"
        >发送测试告警</el-button>
        <div class="form-hint full-hint">
          测试使用<b>已保存</b>的配置，会向每个已启用的通道各发一条测试消息；改完配置请先保存再测试。
          告警由宿主机每分钟运行的健康检查发送，保存后约 1 分钟内生效。
        </div>
      </el-form-item>

      <el-form-item v-if="testResults.length || testMessage" label="测试结果">
        <div class="test-result">
          <div v-if="testMessage" class="test-message">{{ testMessage }}</div>
          <div v-for="c in testResults" :key="c.name" class="test-row">
            <el-tag :type="c.ok ? 'success' : 'danger'" size="small">{{ c.ok ? '成功' : '失败' }}</el-tag>
            <span class="test-name">{{ c.name }}</span>
            <span class="test-detail">{{ c.detail }}</span>
          </div>
        </div>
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

.alert-card {
  max-width: 720px;
  margin-top: 20px;
}

.alert-tip {
  margin-bottom: 16px;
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

.full-hint {
  width: 100%;
  margin-top: 10px;
}

.switch-hint {
  margin-left: 12px;
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
}

.secret-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}

.clear-hint {
  color: #d9534f;
}

.test-result {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  background: var(--oj-bg);
  font-size: 13px;
}

.test-message {
  margin-bottom: 6px;
  color: var(--oj-text);
}

.test-row {
  display: flex;
  align-items: baseline;
  gap: 8px;
  padding: 3px 0;
}

.test-name {
  flex: 0 0 auto;
  font-weight: 600;
  color: var(--oj-text);
}

.test-detail {
  color: var(--oj-text-muted);
  word-break: break-all;
}
</style>
