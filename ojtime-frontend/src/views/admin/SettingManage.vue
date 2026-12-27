<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { adminGetSettings, adminUpdateSettings } from '@/api/setting'
import { useSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'
import SiteSettingsSection from '@/components/admin/SiteSettingsSection.vue'
import FileSettingsSection from '@/components/admin/FileSettingsSection.vue'
import LadderSettingsSection from '@/components/admin/LadderSettingsSection.vue'
import AntiAiSettingsSection from '@/components/admin/AntiAiSettingsSection.vue'
import ToolManage from '@/views/admin/ToolManage.vue'

/**
 * 系统设置管理页（仅管理员）：站点名 + Dashboard Hero 三句文案 + 签到运势（含解签文案）+ 首页倒计时 + 文件 + 天梯 + 邮件。
 *
 * 父组件保留「单次加载 + 主卡片整体保存」的编排逻辑；各设置分区抽为子组件
 * （站点通用 / 文件上传 / 天梯 / 邮件设置），接口与请求结构不变。
 * 评测相关配置（C++ 评测参数 / 评测机配置）已迁至「测评配置」页（/admin/judge-config）；
 * AI 答疑配置已迁至「AI 管理 → AI 答疑配置」；字数限制已迁至「审核中心 → 字数限制设置」。
 */
const settingsStore = useSettingsStore()
const userStore = useUserStore()

const loading = ref(false)
const saving = ref(false)

/** 页内 Tab：基本设置 / 工具管理 */
type SettingTab = 'basic' | 'tools'
const activeTab = ref<SettingTab>('basic')

/** 解析数字设置项，非法/缺失回退默认值 */
function numeric(raw: string | undefined, def: number): number {
  if (raw == null || raw.trim() === '') return def
  const n = Number(raw)
  return Number.isFinite(n) ? n : def
}

const siteName = ref('')
const siteVersion = ref('')
const siteLogoLight = ref('')
const siteLogoDark = ref('')
const footerTagline = ref('')
const footerText = ref('')
const footerIcp = ref('')
const footerGongan = ref('')
const eyebrow = ref('')
const title = ref('')
const subtitle = ref('')
const giftEnabled = ref(false)
// 哇点改名费用（user.renameCoinCost，默认 20；0 = 免费）
const renameCoinCost = ref(20)
// 是否开放注册（auth.allowRegister，默认开启）
const allowRegister = ref(true)
const moduleSaving = ref<Record<string, boolean>>({})
const optionalModules = [
  { key: 'contestAward.enabled', label: '竞赛奖项认证', hint: '关闭后暂停申请和审核，并隐藏主页奖项。已有申请保留。' },
  { key: 'duel.enabled', label: '双人对战', hint: '关闭后隐藏入口并取消排队，已开赛的对局照常结算。' },
  { key: 'specialtyTraining.enabled', label: '专项训练', hint: '关闭后隐藏训练入口并暂停专项服务，现有专项和进度保留。' },
]

async function setModuleEnabled(key: string, label: string, value: boolean | string | number) {
  moduleSaving.value[key] = true
  try {
    const enabled = value === true
    const values = { [key]: String(enabled) }
    await adminUpdateSettings(values)
    settingsStore.apply(values)
    ElMessage.success(`${label}已${enabled ? '开启' : '关闭'}`)
  } catch {
    // 请求层显示错误，开关保留原状态。
  } finally {
    moduleSaving.value[key] = false
  }
}

// 签到运势 7 档（text + color + desc）
const DEFAULT_LUCKS: { text: string; color: string; desc: string }[] = [
  { text: '大吉', color: '#e6a23c', desc: '上上签 · 今日宜刷题，AC 在等你' },
  { text: '中吉', color: '#f7901f', desc: '好运加持，适合挑战难题' },
  { text: '小吉', color: '#f0c400', desc: '稳步推进，今天的努力看得见' },
  { text: '吉', color: '#4a9e4b', desc: '宜按部就班，把计划做扎实' },
  { text: '末吉', color: '#4a90d9', desc: '宜复习巩固，别赶进度' },
  { text: '凶', color: '#8e5ad9', desc: '宜多练基础，少碰玄学题' },
  { text: '大凶', color: '#8a8a8a', desc: '宜停一停，读题比写码更重要' },
]
const lucks = ref<{ text: string; color: string; desc: string }[]>([])

// 首页倒计时（home.countdown）
interface CountdownRow {
  enabled: boolean
  title: string
  target: string
  note: string
}
const countdowns = ref<CountdownRow[]>([])

// 文件上传（file.*，135）
const fileUploadEnabled = ref(true)
const fileMaxSizeMb = ref(5)
const fileAllowedExt = ref('png,jpg,jpeg,gif,webp')
const fileRatePerMinute = ref(20)
const fileQuotaPerUserMb = ref(200)
const filePublicRead = ref(true)
const fileMinFreeMb = ref(1024)
const fileMaxPixels = ref(40000000)

// 天梯（ladder.*）
const ladderEnabled = ref(true)
const ladderInitialRating = ref(1500)
const ladderK = ref(100)
const ladderMinRating = ref(100)
const ladderMaxRating = ref(4000)
const ladderMinParticipants = ref(2)
const ladderIncludeKinds = ref<string[]>(['contest'])
const ladderRules = ref<string[]>([])
const ladderTiers = ref<{ name: string; min: number; color: string }[]>([])
const ladderNote = ref('')

// 防AI作弊（antiai.*）
const antiAiEnabled = ref(true)
const antiAiDefaultVar = ref('answer_buffer')
const antiAiBehaviorPenalty = ref(20)
const antiAiPunishEnabled = ref(true)
// 命中自动升级阶梯（antiai.escalation.*）
const antiAiEscEnabled = ref(false)
const antiAiEscShortDays = ref(7)
const antiAiEscL2 = ref(2)
const antiAiEscL3 = ref(3)
const antiAiEscL4 = ref(5)
const antiAiEscDaysL2 = ref(14)
const antiAiEscDaysL3 = ref(30)
const antiAiEscCoalesce = ref(30)
const antiAiAskTeacher = ref(true)
const antiAiBroadcastExpireDays = ref(14)

// 邮件设置卡片所需的原始设置（由单次 adminGetSettings 结果透传）
const mailSettings = ref<Record<string, string>>({})

function parseLucks(raw?: string) {
  try {
    if (raw) {
      const arr = JSON.parse(raw)
      if (Array.isArray(arr) && arr.length === 7) {
        return arr.map((x, i) => ({
          text: String(x?.text ?? ''),
          color: String(x?.color ?? '#8a8a8a'),
          desc: x?.desc != null ? String(x.desc) : DEFAULT_LUCKS[i].desc,
        }))
      }
    }
  } catch {
    // JSON 损坏时兜底
  }
  return DEFAULT_LUCKS.map((x) => ({ ...x }))
}

function parseCountdown(raw?: string): CountdownRow[] {
  try {
    if (raw) {
      const arr = JSON.parse(raw)
      if (Array.isArray(arr)) {
        return arr.map((x) => ({
          enabled: x?.enabled !== false,
          title: String(x?.title ?? ''),
          target: String(x?.target ?? ''),
          note: x?.note != null ? String(x.note) : '',
        }))
      }
    }
  } catch {
    // JSON 损坏时兜底
  }
  return []
}

/** 解析段位线 JSON；损坏/为空时回退内置默认档（与后端默认一致）。 */
function parseTiers(raw?: string): { name: string; min: number; color: string }[] {
  try {
    if (raw) {
      const arr = JSON.parse(raw)
      if (Array.isArray(arr) && arr.length) {
        return arr.map((x) => ({
          name: String(x?.name ?? ''),
          min: Number(x?.min ?? 0) || 0,
          color: String(x?.color ?? '#8a8a8a'),
        }))
      }
    }
  } catch {
    // JSON 损坏时兜底
  }
  return [
    { name: '灰', min: 0, color: '#8a8a8a' },
    { name: '绿', min: 950, color: '#4a9e4b' },
    { name: '青', min: 1050, color: '#17b3a3' },
    { name: '蓝', min: 1150, color: '#4a90d9' },
    { name: '紫', min: 1250, color: '#8e5ad9' },
    { name: '橙', min: 1400, color: '#e6a23c' },
    { name: '红', min: 1600, color: '#e5484d' },
  ]
}

async function load() {
  loading.value = true
  try {
    const data = await adminGetSettings()
    for (const { key } of optionalModules) settingsStore.apply({ [key]: data[key] ?? 'true' })
    siteName.value = data['site.name'] ?? ''
    siteVersion.value = data['site.version'] ?? '1.0.1'
    siteLogoLight.value = data['site.logoLight'] ?? ''
    siteLogoDark.value = data['site.logoDark'] ?? ''
    footerTagline.value = data['footer.tagline'] ?? ''
    footerText.value = data['footer.text'] ?? ''
    footerIcp.value = data['footer.icp'] ?? ''
    footerGongan.value = data['footer.gongan'] ?? ''
    eyebrow.value = data['dashboard.eyebrow'] ?? ''
    title.value = data['dashboard.title'] ?? ''
    subtitle.value = data['dashboard.subtitle'] ?? ''
    giftEnabled.value = (data['coin.gift_enabled'] ?? 'false') === 'true'
    renameCoinCost.value = numeric(data['user.renameCoinCost'], 20)
    allowRegister.value = (data['auth.allowRegister'] ?? 'true') !== 'false'
    lucks.value = parseLucks(data['checkin.lucks'])
    countdowns.value = parseCountdown(data['home.countdown'])
    // 文件上传（file.*）
    fileUploadEnabled.value = (data['file.uploadEnabled'] ?? 'true') !== 'false'
    fileMaxSizeMb.value = Number(data['file.maxSizeMb'] ?? '5') || 5
    fileAllowedExt.value = data['file.allowedExt'] ?? 'png,jpg,jpeg,gif,webp'
    fileRatePerMinute.value = numeric(data['file.ratePerMinute'], 20)
    fileQuotaPerUserMb.value = numeric(data['file.quotaPerUserMb'], 200)
    filePublicRead.value = (data['file.publicRead'] ?? 'true') !== 'false'
    fileMinFreeMb.value = numeric(data['file.minFreeMb'], 1024)
    fileMaxPixels.value = numeric(data['file.maxPixels'], 40000000)
    // 天梯（ladder.*）
    ladderEnabled.value = (data['ladder.enabled'] ?? 'true') !== 'false'
    ladderInitialRating.value = numeric(data['ladder.initialRating'], 1500)
    ladderK.value = numeric(data['ladder.k'], 100)
    ladderMinRating.value = numeric(data['ladder.minRating'], 100)
    ladderMaxRating.value = numeric(data['ladder.maxRating'], 4000)
    ladderMinParticipants.value = numeric(data['ladder.minParticipants'], 2)
    // 防AI作弊（antiai.*）
    antiAiEnabled.value = (data['antiai.enabled'] ?? 'true') !== 'false'
    antiAiDefaultVar.value = data['antiai.defaultVar'] ?? 'answer_buffer'
    antiAiBehaviorPenalty.value = numeric(data['antiai.behaviorPenalty'], 20)
    antiAiPunishEnabled.value = (data['antiai.punishEnabled'] ?? 'true') !== 'false'
    antiAiEscEnabled.value = (data['antiai.escalation.enabled'] ?? 'false') === 'true'
    antiAiEscShortDays.value = numeric(data['antiai.escalation.shortWindowDays'], 7)
    antiAiEscL2.value = numeric(data['antiai.escalation.l2Short'], 2)
    antiAiEscL3.value = numeric(data['antiai.escalation.l3Short'], 3)
    antiAiEscL4.value = numeric(data['antiai.escalation.l4Short'], 5)
    antiAiEscDaysL2.value = numeric(data['antiai.escalation.cheaterDaysL2'], 14)
    antiAiEscDaysL3.value = numeric(data['antiai.escalation.cheaterDaysL3'], 30)
    antiAiEscCoalesce.value = numeric(data['antiai.escalation.coalesceMinutes'], 30)
    antiAiAskTeacher.value = (data['antiai.escalation.askTeacherBeforeBroadcast'] ?? 'true') !== 'false'
    antiAiBroadcastExpireDays.value = numeric(data['antiai.escalation.broadcastExpireDays'], 14)
    ladderIncludeKinds.value = (data['ladder.includeKinds'] ?? 'contest')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean)
    ladderRules.value = (data['ladder.rules'] ?? '')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean)
    ladderTiers.value = parseTiers(data['ladder.tiers'])
    ladderNote.value = data['ladder.note'] ?? ''
    // 邮件设置卡片初始值
    mailSettings.value = data
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!siteName.value.trim()) {
    ElMessage.warning('站点名不能为空')
    return
  }
  for (const c of countdowns.value) {
    if (!c.title.trim() || !c.target) {
      ElMessage.warning('倒计时每行需填写标题与目标时间')
      return
    }
  }
  saving.value = true
  try {
    const data = await adminUpdateSettings({
      'site.name': siteName.value,
      'site.version': siteVersion.value,
      'site.logoLight': siteLogoLight.value.trim(),
      'site.logoDark': siteLogoDark.value.trim(),
      'footer.tagline': footerTagline.value,
      'footer.text': footerText.value,
      'footer.icp': footerIcp.value,
      'footer.gongan': footerGongan.value,
      'dashboard.eyebrow': eyebrow.value,
      'dashboard.title': title.value,
      'dashboard.subtitle': subtitle.value,
      'coin.gift_enabled': giftEnabled.value ? 'true' : 'false',
      'user.renameCoinCost': String(renameCoinCost.value),
      'auth.allowRegister': allowRegister.value ? 'true' : 'false',
      'checkin.lucks': JSON.stringify(lucks.value),
      'home.countdown': JSON.stringify(countdowns.value),
      'file.uploadEnabled': fileUploadEnabled.value ? 'true' : 'false',
      'file.maxSizeMb': String(fileMaxSizeMb.value),
      'file.allowedExt': fileAllowedExt.value.trim(),
      'file.ratePerMinute': String(fileRatePerMinute.value),
      'file.quotaPerUserMb': String(fileQuotaPerUserMb.value),
      'file.publicRead': filePublicRead.value ? 'true' : 'false',
      'file.minFreeMb': String(fileMinFreeMb.value),
      'file.maxPixels': String(fileMaxPixels.value),
      'ladder.enabled': ladderEnabled.value ? 'true' : 'false',
      'ladder.initialRating': String(ladderInitialRating.value),
      'ladder.k': String(ladderK.value),
      'ladder.minRating': String(ladderMinRating.value),
      'ladder.maxRating': String(ladderMaxRating.value),
      'ladder.minParticipants': String(ladderMinParticipants.value),
      'ladder.includeKinds': ladderIncludeKinds.value.join(','),
      'ladder.rules': ladderRules.value.join(','),
      'ladder.tiers': JSON.stringify(ladderTiers.value),
      'ladder.note': ladderNote.value,
      'antiai.enabled': antiAiEnabled.value ? 'true' : 'false',
      'antiai.defaultVar': antiAiDefaultVar.value.trim() || 'answer_buffer',
      'antiai.behaviorPenalty': String(antiAiBehaviorPenalty.value),
      'antiai.punishEnabled': antiAiPunishEnabled.value ? 'true' : 'false',
      'antiai.escalation.enabled': antiAiEscEnabled.value ? 'true' : 'false',
      'antiai.escalation.shortWindowDays': String(antiAiEscShortDays.value),
      'antiai.escalation.l2Short': String(antiAiEscL2.value),
      'antiai.escalation.l3Short': String(antiAiEscL3.value),
      'antiai.escalation.l4Short': String(antiAiEscL4.value),
      'antiai.escalation.cheaterDaysL2': String(antiAiEscDaysL2.value),
      'antiai.escalation.cheaterDaysL3': String(antiAiEscDaysL3.value),
      'antiai.escalation.coalesceMinutes': String(antiAiEscCoalesce.value),
      'antiai.escalation.askTeacherBeforeBroadcast': antiAiAskTeacher.value ? 'true' : 'false',
      'antiai.escalation.broadcastExpireDays': String(antiAiBroadcastExpireDays.value),
    })
    settingsStore.apply(data)
    ElMessage.success('系统设置已保存')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

/** 右侧锚点导航：分区 id 与标题（顺序即页面自上而下顺序，id 落在各分区/子分区的标题容器上） */
const baseSections: { id: string; label: string }[] = [
  { id: 'sec-site', label: '站点名' },
  { id: 'sec-register', label: '注册' },
  { id: 'sec-footer', label: '页脚' },
  { id: 'sec-hero', label: '首页 Hero 文案' },
  { id: 'sec-coin', label: '哇点功能' },
  { id: 'sec-checkin', label: '签到运势' },
  { id: 'sec-countdown', label: '首页倒计时' },
  { id: 'sec-file', label: '文件上传' },
  { id: 'sec-ladder', label: '天梯' },
  { id: 'sec-antiai', label: '防AI作弊' },
]

/** 仅站点所有者可见的「评测机配置」分区已迁至「测评配置」页（/admin/judge-config）。 */
const sections = computed<{ id: string; label: string }[]>(() => baseSections)

const activeId = ref('sec-site')

/** 本项目滚动容器是 <main class="layout-main">（overflow:auto），非 window */
function getScrollContainer(): HTMLElement | null {
  return document.querySelector('.layout-main') as HTMLElement | null
}

/** 锚点目标到容器顶部预留的偏移，避免标题贴边 */
const SCROLL_OFFSET = 24

function scrollToSection(id: string) {
  const el = document.getElementById(id)
  if (!el) return
  const scroller = getScrollContainer()
  const top = scroller
    ? scroller.scrollTop + el.getBoundingClientRect().top - scroller.getBoundingClientRect().top - SCROLL_OFFSET
    : el.getBoundingClientRect().top + window.scrollY - SCROLL_OFFSET
  if (scroller) scroller.scrollTo({ top: Math.max(0, top), behavior: 'smooth' })
  else window.scrollTo({ top: Math.max(0, top), behavior: 'smooth' })
  activeId.value = id
}

let scrollHandler: (() => void) | null = null

/** 滚动时高亮当前所在分区：取「顶部已越过基准线」的最后一个分区 */
function updateActive() {
  const scroller = getScrollContainer()
  const baseTop = scroller ? scroller.getBoundingClientRect().top : 0
  let current = sections.value[0].id
  for (const s of sections.value) {
    const el = document.getElementById(s.id)
    if (!el) continue
    if (el.getBoundingClientRect().top - baseTop - SCROLL_OFFSET <= 1) current = s.id
  }
  // 滚到底部时高亮最后一项（末节很长，基准线判定可能到不了）
  if (scroller && scroller.scrollTop + scroller.clientHeight >= scroller.scrollHeight - 4) {
    current = sections.value[sections.value.length - 1].id
  }
  activeId.value = current
}

onMounted(() => {
  load()
  const scroller = getScrollContainer()
  scrollHandler = () => updateActive()
  ;(scroller ?? window).addEventListener('scroll', scrollHandler, { passive: true })
  updateActive()
})

onBeforeUnmount(() => {
  if (!scrollHandler) return
  const scroller = getScrollContainer()
  ;(scroller ?? window).removeEventListener('scroll', scrollHandler)
  scrollHandler = null
})
</script>

<template>
  <div class="setting-manage">
    <el-tabs v-model="activeTab" class="setting-tabs">
      <el-tab-pane label="基本设置" name="basic">
    <div class="setting-layout">
      <div class="setting-main">
        <el-card v-loading="loading" shadow="never">
      <template #header>
        <div class="card-head">
          <span class="card-title">系统设置</span>
          <span class="card-desc">站点名称、外观与全局参数（保存后全局生效）</span>
        </div>
      </template>

      <el-form label-width="160px" label-position="left" class="setting-form">
        <SiteSettingsSection
          v-model:siteName="siteName"
          v-model:siteVersion="siteVersion"
          v-model:siteLogoLight="siteLogoLight"
          v-model:siteLogoDark="siteLogoDark"
          v-model:allowRegister="allowRegister"
          :modules="optionalModules.map(module => ({
            ...module,
            enabled: settingsStore.moduleEnabled(module.key),
            saving: moduleSaving[module.key] === true,
          }))"
          @toggle-module="setModuleEnabled"
          v-model:footerTagline="footerTagline"
          v-model:footerText="footerText"
          v-model:footerIcp="footerIcp"
          v-model:footerGongan="footerGongan"
          v-model:eyebrow="eyebrow"
          v-model:title="title"
          v-model:subtitle="subtitle"
          v-model:giftEnabled="giftEnabled"
          v-model:renameCoinCost="renameCoinCost"
          v-model:lucks="lucks"
          v-model:countdowns="countdowns"
        />

        <FileSettingsSection
          v-model:uploadEnabled="fileUploadEnabled"
          v-model:maxSizeMb="fileMaxSizeMb"
          v-model:allowedExt="fileAllowedExt"
          v-model:ratePerMinute="fileRatePerMinute"
          v-model:quotaPerUserMb="fileQuotaPerUserMb"
          v-model:publicRead="filePublicRead"
          v-model:minFreeMb="fileMinFreeMb"
          v-model:maxPixels="fileMaxPixels"
        />

        <LadderSettingsSection v-model:tiers="ladderTiers" />

        <AntiAiSettingsSection
          v-model:enabled="antiAiEnabled"
          v-model:defaultVar="antiAiDefaultVar"
          v-model:behaviorPenalty="antiAiBehaviorPenalty"
          v-model:punishEnabled="antiAiPunishEnabled"
          v-model:escalationEnabled="antiAiEscEnabled"
          v-model:escShortDays="antiAiEscShortDays"
          v-model:escL2="antiAiEscL2"
          v-model:escL3="antiAiEscL3"
          v-model:escL4="antiAiEscL4"
          v-model:escDaysL2="antiAiEscDaysL2"
          v-model:escDaysL3="antiAiEscDaysL3"
          v-model:escCoalesce="antiAiEscCoalesce"
          v-model:askTeacher="antiAiAskTeacher"
          v-model:broadcastExpireDays="antiAiBroadcastExpireDays"
        />

        <el-form-item>
          <el-button
            v-if="userStore.can('system.setting')"
            type="primary"
            :loading="saving"
            @click="save"
          >保存设置</el-button>
        </el-form-item>
      </el-form>
        </el-card>
      </div>

      <!-- 右侧 sticky 锚点导航（窄屏隐藏） -->
      <nav class="setting-nav" aria-label="系统设置分区导航">
        <div class="setting-nav-title">目录</div>
        <ul class="setting-nav-list">
          <li v-for="s in sections" :key="s.id">
            <a
              class="setting-nav-link"
              :class="{ active: activeId === s.id }"
              href="javascript:void(0)"
              @click.prevent="scrollToSection(s.id)"
            >{{ s.label }}</a>
          </li>
        </ul>
      </nav>
    </div>
      </el-tab-pane>

      <el-tab-pane label="工具管理" name="tools" lazy>
        <ToolManage />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.setting-layout {
  display: flex;
  align-items: flex-start;
  gap: 28px;
}

.setting-main {
  flex: 0 1 720px;
  min-width: 0;
}

/* 锚点目标留出上边距，避免标题贴顶 */
.setting-manage :deep([id^='sec-']) {
  scroll-margin-top: 24px;
}

/* ===== 右侧 sticky 锚点导航 ===== */
.setting-nav {
  position: sticky;
  top: 24px;
  flex: 0 0 180px;
  width: 180px;
  box-sizing: border-box;
  padding: 14px 12px;
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  background: var(--oj-card-bg);
}

.setting-nav-title {
  padding: 0 8px 8px;
  margin-bottom: 6px;
  font-family: var(--oj-font-serif);
  font-size: 14px;
  font-weight: 700;
  color: var(--oj-text);
  border-bottom: 1px dashed var(--oj-border-dashed);
}

.setting-nav-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.setting-nav-link {
  display: block;
  padding: 5px 8px;
  font-size: 13px;
  line-height: 1.5;
  color: var(--oj-text-muted);
  text-decoration: none;
  border-left: 2px solid transparent;
  border-radius: 2px;
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease, border-color 0.15s ease;
}

.setting-nav-link:hover {
  color: var(--oj-accent);
  background: var(--oj-bg);
}

.setting-nav-link.active {
  color: var(--oj-accent);
  font-weight: 600;
  border-left-color: var(--oj-accent);
  background: var(--oj-bg);
}

/* 窄屏：右侧导航隐藏，主内容回归单列 */
@media (max-width: 1100px) {
  .setting-nav {
    display: none;
  }

  .setting-main {
    flex: 1 1 auto;
    max-width: 720px;
  }
}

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
</style>
