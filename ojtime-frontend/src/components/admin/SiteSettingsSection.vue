<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { uploadFile } from '@/api/file'
import defaultLogoLight from '@/assets/ojtime-logo.png'
import defaultLogoDark from '@/assets/ojtime-logo-white.png'

/**
 * 系统设置 —— 站点通用分区（站点名 / Logo / 注册开关 / 页脚 / 首页 Hero / 哇点 / 签到运势 / 首页倒计时）。
 *
 * 纯展示子组件：表单数据由父组件（SettingManage）通过 v-model 持有并统一保存；
 * 本组件只渲染分区内容 + 维护自身可增删的列表（运势/倒计时），不改请求/结构/文案/样式。
 */
interface LuckItem {
  text: string
  color: string
  desc: string
}
interface CountdownRow {
  enabled: boolean
  title: string
  target: string
  note: string
}

const siteName = defineModel<string>('siteName', { required: true })
const siteVersion = defineModel<string>('siteVersion', { required: true })
const siteLogoLight = defineModel<string>('siteLogoLight', { required: true })
const siteLogoDark = defineModel<string>('siteLogoDark', { required: true })
const allowRegister = defineModel<boolean>('allowRegister', { required: true })
defineProps<{ modules: { key: string; label: string; hint: string; enabled: boolean; saving: boolean }[] }>()
const emit = defineEmits<{ toggleModule: [key: string, label: string, value: boolean | string | number] }>()
const footerTagline = defineModel<string>('footerTagline', { required: true })
const footerText = defineModel<string>('footerText', { required: true })
const footerIcp = defineModel<string>('footerIcp', { required: true })
const footerGongan = defineModel<string>('footerGongan', { required: true })
const eyebrow = defineModel<string>('eyebrow', { required: true })
const title = defineModel<string>('title', { required: true })
const subtitle = defineModel<string>('subtitle', { required: true })
const giftEnabled = defineModel<boolean>('giftEnabled', { required: true })
const renameCoinCost = defineModel<number>('renameCoinCost', { required: true })
const lucks = defineModel<LuckItem[]>('lucks', { required: true })
const countdowns = defineModel<CountdownRow[]>('countdowns', { required: true })

const logoLightInputRef = ref<HTMLInputElement | null>(null)
const logoDarkInputRef = ref<HTMLInputElement | null>(null)
const logoLightUploading = ref(false)
const logoDarkUploading = ref(false)

const previewLogoLight = computed(() =>
  siteLogoLight.value.trim() || siteLogoDark.value.trim() || defaultLogoLight,
)
const previewLogoDark = computed(() =>
  siteLogoDark.value.trim() || siteLogoLight.value.trim() || defaultLogoDark,
)

function triggerLogoPick(mode: 'light' | 'dark') {
  const input = mode === 'light' ? logoLightInputRef.value : logoDarkInputRef.value
  input?.click()
}

async function onLogoFileChange(mode: 'light' | 'dark', e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  const uploading = mode === 'light' ? logoLightUploading : logoDarkUploading
  uploading.value = true
  try {
    const { url } = await uploadFile(file, 'logo')
    if (mode === 'light') siteLogoLight.value = url
    else siteLogoDark.value = url
    ElMessage.success('Logo 已上传，请点击页面底部「保存设置」生效')
  } catch {
    // 失败原因由 request 拦截器统一弹出
  } finally {
    uploading.value = false
  }
}

function addCountdown() {
  countdowns.value.push({ enabled: true, title: '', target: '', note: '' })
}

function removeCountdown(i: number) {
  countdowns.value.splice(i, 1)
}
</script>

<template>
  <el-form-item id="sec-site" label="站点名">
    <el-input v-model="siteName" placeholder="OJTime" maxlength="64" show-word-limit />
  </el-form-item>

  <el-form-item label="站点版本号">
    <el-input v-model="siteVersion" placeholder="1.0.1" maxlength="32" />
    <div class="form-hint">登录页 / 重置密码页 / 页脚等位置统一显示此版本号；修改后全站同步</div>
  </el-form-item>

  <el-form-item label="站点 Logo">
    <div class="logo-grid">
      <div class="logo-card">
        <div class="logo-card-head">
          <span class="logo-card-title">浅色主题 Logo</span>
          <el-tag size="small" :type="siteLogoLight.trim() ? 'success' : 'info'">
            {{ siteLogoLight.trim() ? '自定义' : '默认内置' }}
          </el-tag>
        </div>
        <div class="logo-preview logo-preview-light">
          <img :src="previewLogoLight" alt="浅色主题 Logo 预览" class="logo-preview-img" />
        </div>
        <div class="logo-actions">
          <input
            ref="logoLightInputRef"
            type="file"
            accept="image/png,image/jpeg,image/webp,image/gif"
            class="logo-file-input"
            @change="onLogoFileChange('light', $event)"
          />
          <el-button size="small" type="primary" :loading="logoLightUploading" @click="triggerLogoPick('light')">
            上传图片
          </el-button>
          <el-button v-if="siteLogoLight.trim()" size="small" text @click="siteLogoLight = ''">
            恢复默认
          </el-button>
        </div>
        <el-input
          v-model="siteLogoLight"
          size="small"
          clearable
          maxlength="500"
          placeholder="留空使用默认 Logo，或粘贴图片地址"
        />
      </div>

      <div class="logo-card">
        <div class="logo-card-head">
          <span class="logo-card-title">深色主题 Logo</span>
          <el-tag size="small" :type="siteLogoDark.trim() ? 'success' : 'info'">
            {{ siteLogoDark.trim() ? '自定义' : '默认内置' }}
          </el-tag>
        </div>
        <div class="logo-preview logo-preview-dark">
          <img :src="previewLogoDark" alt="深色主题 Logo 预览" class="logo-preview-img" />
        </div>
        <div class="logo-actions">
          <input
            ref="logoDarkInputRef"
            type="file"
            accept="image/png,image/jpeg,image/webp,image/gif"
            class="logo-file-input"
            @change="onLogoFileChange('dark', $event)"
          />
          <el-button size="small" type="primary" :loading="logoDarkUploading" @click="triggerLogoPick('dark')">
            上传图片
          </el-button>
          <el-button v-if="siteLogoDark.trim()" size="small" text @click="siteLogoDark = ''">
            恢复默认
          </el-button>
        </div>
        <el-input
          v-model="siteLogoDark"
          size="small"
          clearable
          maxlength="500"
          placeholder="留空使用默认 Logo，或粘贴图片地址"
        />
      </div>
    </div>
    <div class="form-hint">
      支持 PNG / JPG / WebP / GIF（推荐透明背景横向 PNG，高度约 80px）；若仅设置其中一张，另一主题自动复用。修改后需点击页面底部「保存设置」生效。
    </div>
  </el-form-item>

  <el-divider id="sec-register" content-position="left">注册</el-divider>

  <el-form-item label="开放注册">
    <el-switch v-model="allowRegister" />
    <span class="switch-hint">
      关闭后登录页隐藏「注册」，公开注册接口被拒；管理员仍可通过「添加用户 / 批量导入」建号
    </span>
  </el-form-item>

  <el-divider content-position="left">附加模块</el-divider>

  <el-form-item v-for="module in modules" :key="module.key" :label="module.label">
    <el-switch
      :model-value="module.enabled"
      :loading="module.saving"
      :aria-label="`开放${module.label}`"
      @change="emit('toggleModule', module.key, module.label, $event)"
    />
    <span class="switch-hint">{{ module.hint }}</span>
  </el-form-item>

  <el-divider id="sec-footer" content-position="left">页脚</el-divider>

  <el-form-item label="页脚说明">
    <el-input
      v-model="footerTagline"
      placeholder="自研在线评测系统"
      maxlength="200"
      show-word-limit
    />
    <div class="form-hint">页脚左侧站点名旁的小字说明；留空则不显示</div>
  </el-form-item>

  <el-form-item label="页脚附加文案">
    <el-input
      v-model="footerText"
      placeholder="如：联系邮箱 xxx@example.com"
      maxlength="200"
      show-word-limit
    />
    <div class="form-hint">页脚右侧 © 行尾追加的通用文案（联系方式等）；留空则不显示</div>
  </el-form-item>

  <el-form-item label="备案号">
    <el-input
      v-model="footerIcp"
      placeholder="如：京ICP备xxxxxxxx号"
      maxlength="100"
      show-word-limit
    />
    <div class="form-hint">单独显示在页脚底部一行，链向 beian.miit.gov.cn；留空则不显示</div>
  </el-form-item>

  <el-form-item label="公网安备号">
    <el-input
      v-model="footerGongan"
      placeholder="如：冀公网安备xxxxxxxxxxxx号"
      maxlength="100"
      show-word-limit
    />
    <div class="form-hint">与 ICP 备案号同行显示在页脚底部，链向 beian.mps.gov.cn；留空则不显示</div>
  </el-form-item>

  <el-divider id="sec-hero" content-position="left">首页 Hero 文案</el-divider>

  <el-form-item label="眉题（eyebrow）">
    <el-input v-model="eyebrow" placeholder="K12 信息学奥赛训练平台" maxlength="200" />
  </el-form-item>

  <el-form-item label="主标题（title）">
    <el-input
      v-model="title"
      type="textarea"
      :rows="2"
      placeholder="从第一行代码，<br/>到国赛领奖台"
      maxlength="500"
      show-word-limit
    />
    <div class="form-hint">支持 <code>&lt;br/&gt;</code> 换行</div>
  </el-form-item>

  <el-form-item label="副文案（subtitle）">
    <el-input
      v-model="subtitle"
      type="textarea"
      :rows="2"
      placeholder="欢迎回来，{username}。判题引擎已就绪，今天也来刷一题吧。"
      maxlength="2000"
      show-word-limit
    />
    <div class="form-hint"><code>{username}</code> 会被替换为当前登录用户名</div>
  </el-form-item>

  <el-divider id="sec-coin" content-position="left">哇点功能</el-divider>

  <el-form-item label="哇点互赠">
    <el-switch v-model="giftEnabled" />
    <span class="switch-hint">开启后，学生之间可互赠哇点</span>
  </el-form-item>

  <el-form-item label="哇点改名费用">
    <el-input-number v-model="renameCoinCost" :min="0" :max="100000" :step="1" />
    <span class="switch-hint">
      终身首次改名免费；之后每次改名扣此哇点数（0 = 免费），管理员改名不扣费
    </span>
  </el-form-item>

  <el-divider id="sec-checkin" content-position="left">签到运势</el-divider>

  <el-form-item label="运势配置">
    <div class="luck-list">
      <div v-for="(l, i) in lucks" :key="i" class="luck-row">
        <span class="luck-idx">{{ i + 1 }}</span>
        <el-input v-model="l.text" placeholder="运势名称" maxlength="20" class="luck-text" />
        <el-color-picker v-model="l.color" />
        <el-input v-model="l.desc" placeholder="解签文案" maxlength="60" class="luck-desc" />
      </div>
    </div>
    <div class="form-hint">7 档运势，第 1 档最吉祥；每次签到随机抽取一档，desc 为解签文案</div>
  </el-form-item>

  <el-divider id="sec-countdown" content-position="left">首页倒计时</el-divider>

  <el-form-item label="倒计时条目">
    <div class="cd-editor">
      <div v-for="(c, i) in countdowns" :key="i" class="cd-row">
        <el-switch v-model="c.enabled" class="cd-enabled" />
        <el-input v-model="c.title" placeholder="标题，如：距离 CSP-J/S 初赛" maxlength="40" class="cd-title-input" />
        <el-date-picker
          v-model="c.target"
          type="datetime"
          value-format="YYYY-MM-DDTHH:mm:ssZ"
          placeholder="目标时间"
          class="cd-time"
        />
        <el-input v-model="c.note" placeholder="备注（可选）" maxlength="40" class="cd-note-input" />
        <el-button text type="danger" @click="removeCountdown(i)">删除</el-button>
      </div>
      <div v-if="!countdowns.length" class="cd-empty">暂无倒计时，点击下方按钮添加</div>
      <el-button class="cd-add" @click="addCountdown">+ 添加倒计时</el-button>
    </div>
    <div class="form-hint">首页最多显示最近 3 条未过期倒计时（按目标时间升序）；已过期自动隐藏。</div>
  </el-form-item>
</template>

<style scoped>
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

.luck-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.luck-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.luck-idx {
  width: 20px;
  flex-shrink: 0;
  font-size: 13px;
  color: var(--oj-text-muted);
  text-align: center;
}

.luck-text {
  max-width: 140px;
}

.luck-desc {
  flex: 1;
  min-width: 160px;
}

/* 倒计时编辑器 */
.cd-editor {
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 100%;
}

.cd-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.cd-enabled {
  flex-shrink: 0;
}

.cd-title-input {
  width: 200px;
}

.cd-time {
  width: 210px;
}

.cd-note-input {
  width: 140px;
}

.cd-empty {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.cd-add {
  align-self: flex-start;
}
.logo-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  width: 100%;
}

.logo-card {
  flex: 1;
  min-width: 240px;
  max-width: 360px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
  border: 1px solid var(--oj-border-subtle, #e2e8f0);
  border-radius: 8px;
}

.logo-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.logo-card-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--oj-text-primary);
}

.logo-preview {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 64px;
  padding: 8px 12px;
  border-radius: 6px;
  border: 1px dashed var(--oj-border-subtle, #cbd5e1);
}

.logo-preview-light {
  background: #f8fafc;
}

.logo-preview-dark {
  background: #0f172a;
}

.logo-preview-img {
  max-height: 44px;
  max-width: 100%;
  object-fit: contain;
}

.logo-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.logo-file-input {
  display: none;
}
</style>
