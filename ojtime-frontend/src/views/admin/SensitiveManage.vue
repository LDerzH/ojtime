<script setup lang="ts">
import SettingNumber from '@/components/admin/SettingNumber.vue'
import UserName from '@/components/UserName.vue'
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Plus, Upload, Delete, Edit, Search, Download } from '@element-plus/icons-vue'
import {
  createAllowWord,
  createSensitiveWord,
  deleteAllowWord,
  deleteSensitiveWord,
  exportSensitiveWords,
  getSensitiveSettings,
  getSensitiveStats,
  getSensitiveWordStats,
  importSensitiveWords,
  importSensitiveWordsFromFile,
  listAllowWords,
  listSensitiveHits,
  listSensitiveWordLogs,
  listSensitiveWords,
  getOcrSettings,
  getRateLimitSettings,
  getRateLimitStats,
  listSensitiveCooldown,
  clearSensitiveCooldown,
  clearAllSensitiveCooldown,
  testOcrConnection,
  updateOcrSettings,
  updateRateLimitSettings,
  updateSensitiveSettings,
  updateSensitiveWord,
} from '@/api/sensitive'
import type {
  OcrSettingsVO,
  OcrTestResultVO,
  RateLimitSettingsVO,
  RateLimitStatsVO,
  SensitiveAllowWordVO,
  SensitiveHitLogVO,
  SensitiveLevel,
  SensitiveSettingsVO,
  SensitiveStatsVO,
  SensitiveWordLogVO,
  SensitiveWordStatsVO,
  SensitiveWordVO,
} from '@/types/api'
import { formatDateTime } from '@/utils/format'

/**
 * 敏感词管理（权限点 system.sensitive）。
 *
 * Tab：词库 / 豁免词 / 命中日志 / 统计 / 策略。
 * - 分级：1=提示（仅记录）2=拦截（拦 + 达阈值渐进禁言）3=硬拦（首次即禁）。
 * - 发布点命中 → 400 拦截（replace 模式则替换放行），并落命中日志 / 触发自动禁言。
 */

const route = useRoute()

const activeTab = ref('words')

/** 合法 Tab 名（route.query.tab 白名单，防失效参数） */
const VALID_TABS = ['words', 'allow', 'hits', 'logs', 'stats', 'settings', 'ocr', 'rate']

const LEVEL_LABEL: Record<number, string> = { 1: '提示', 2: '拦截', 3: '硬拦' }
const LEVEL_TAG: Record<number, 'info' | 'warning' | 'danger'> = { 1: 'info', 2: 'warning', 3: 'danger' }
const CATEGORIES = ['政治敏感', '违法违规', '辱骂攻击', '广告引流', '色情']
const ACTION_LABEL: Record<string, string> = { block: '拦截', replace: '替换放行', hint: '仅提示' }
const ACTION_TAG: Record<string, 'danger' | 'warning' | 'info'> = { block: 'danger', replace: 'warning', hint: 'info' }
const SOURCE_LABEL: Record<string, string> = { text: '文本', image: '图片' }

// ---------------------------------------------------------------------------
// 词库
// ---------------------------------------------------------------------------
const words = ref<SensitiveWordVO[]>([])
const wordTotal = ref(0)
const wordLoading = ref(false)
const wordQuery = reactive({ keyword: '', level: undefined as number | undefined, enabled: undefined as boolean | undefined, category: undefined as string | undefined, page: 1, size: 20 })

/** 词表默认折叠：默认只展示统计卡与导入 / 导出操作，不铺开词条。 */
const wordsExpanded = ref(false)

/** 词库规模统计（总数 / 启用 / 分级）。 */
const wordStats = ref<SensitiveWordStatsVO | null>(null)
const wordStatsLoading = ref(false)

async function loadWordStats() {
  wordStatsLoading.value = true
  try {
    wordStats.value = await getSensitiveWordStats()
  } finally {
    wordStatsLoading.value = false
  }
}

async function loadWords() {
  wordLoading.value = true
  try {
    const data = await listSensitiveWords({
      keyword: wordQuery.keyword.trim() || undefined,
      level: wordQuery.level,
      enabled: wordQuery.enabled,
      category: wordQuery.category || undefined,
      page: wordQuery.page,
      size: wordQuery.size,
    })
    words.value = data.items
    wordTotal.value = data.total
  } finally {
    wordLoading.value = false
  }
}

/** 展开 / 收起词表（首次展开时拉取词条）。 */
function toggleWords() {
  wordsExpanded.value = !wordsExpanded.value
  if (wordsExpanded.value && words.value.length === 0) {
    loadWords()
  }
}

/** 词库变更后刷新统计（展开态下同时刷新列表）。 */
async function refreshWordBank() {
  await loadWordStats()
  if (wordsExpanded.value) {
    await loadWords()
  }
}

const wordDialog = reactive({ visible: false, editing: null as SensitiveWordVO | null })
const wordForm = reactive({ word: '', level: 2 as SensitiveLevel, enabled: true, category: '', remark: '' })

function openCreateWord() {
  wordDialog.editing = null
  wordForm.word = ''
  wordForm.level = 2
  wordForm.enabled = true
  wordForm.category = ''
  wordForm.remark = ''
  wordDialog.visible = true
}

function openEditWord(row: SensitiveWordVO) {
  wordDialog.editing = row
  wordForm.word = row.word
  wordForm.level = (row.level ?? 2) as SensitiveLevel
  wordForm.enabled = row.enabled
  wordForm.category = row.category ?? ''
  wordForm.remark = row.remark ?? ''
  wordDialog.visible = true
}

async function submitWord() {
  if (!wordForm.word.trim()) {
    ElMessage.warning('请填写词条')
    return
  }
  const payload = { word: wordForm.word.trim(), level: wordForm.level, enabled: wordForm.enabled, category: wordForm.category.trim() || undefined, remark: wordForm.remark.trim() }
  if (wordDialog.editing) {
    await updateSensitiveWord(wordDialog.editing.id, payload)
    ElMessage.success('已保存')
  } else {
    await createSensitiveWord(payload)
    ElMessage.success('已新增')
  }
  wordDialog.visible = false
  refreshWordBank()
}

async function removeWord(row: SensitiveWordVO) {
  await ElMessageBox.confirm(`确定删除词条「${row.word}」？`, '确认', { type: 'warning' })
  await deleteSensitiveWord(row.id)
  ElMessage.success('已删除')
  refreshWordBank()
}

/** 行内快速启用 / 停用。 */
async function toggleWordEnabled(row: SensitiveWordVO) {
  await updateSensitiveWord(row.id, { word: row.word, level: row.level, enabled: row.enabled, remark: row.remark ?? undefined })
  ElMessage.success(row.enabled ? '已启用' : '已停用')
  loadWordStats()
}

const importDialog = reactive({ visible: false, rawText: '', level: 2 as SensitiveLevel, remark: '' })
const importing = ref(false)

/** 导出当前词库 CSV。 */
async function downloadExport() {
  const blob = await exportSensitiveWords()
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `sensitive-words-${new Date().toISOString().slice(0, 10)}.csv`
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  URL.revokeObjectURL(url)
}

/** 下载导入模板（仅表头，与导出格式完全一致）。 */
function downloadTemplate() {
  const content = '\uFEFFword,level,enabled,remark\n'
  const blob = new Blob([content], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = 'sensitive-words-template.csv'
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  URL.revokeObjectURL(url)
}

// ---------------- CSV 文件导入（导出 → 本地改 → 导入 闭环） ----------------
const csvInputRef = ref<HTMLInputElement | null>(null)
const importFileDialog = reactive({ visible: false, file: null as File | null, mode: 'merge' as 'merge' | 'replace' })

function openImportFile() {
  importFileDialog.file = null
  importFileDialog.mode = 'merge'
  importFileDialog.visible = true
}

function pickCsv() {
  csvInputRef.value?.click()
}

function onCsvPicked(e: Event) {
  const input = e.target as HTMLInputElement
  const f = input.files?.[0] ?? null
  if (f) {
    importFileDialog.file = f
  }
  input.value = ''
}

async function submitImportFile() {
  if (!importFileDialog.file) {
    ElMessage.warning('请先选择 CSV 文件')
    return
  }
  const replaceMode = importFileDialog.mode === 'replace'
  if (replaceMode) {
    try {
      await ElMessageBox.confirm(
        `覆盖模式将清空现有全部 ${wordStats.value?.total ?? 0} 条词后再导入，此操作不可撤销！确定继续？`,
        '警告',
        { type: 'warning', confirmButtonText: '清空并导入', cancelButtonText: '取消' },
      )
    } catch {
      return // 用户取消
    }
  }
  importing.value = true
  try {
    const r = await importSensitiveWordsFromFile(importFileDialog.file, importFileDialog.mode)
    const parts = [`新增 ${r.inserted}`]
    if (r.updated) parts.push(`更新 ${r.updated}`)
    if (replaceMode) parts.push(`清除 ${r.removed ?? 0}`)
    parts.push(`跳过 ${r.skipped}`)
    parts.push(`库内共 ${r.total}`)
    ElMessage.success(`导入完成：${parts.join('，')}`)
    importFileDialog.visible = false
    if (r.errors && r.errors.length) {
      ElMessageBox.alert(r.errors.slice(0, 20).join('\n'), '部分行被跳过', { type: 'warning' })
    }
    await refreshWordBank()
  } finally {
    importing.value = false
  }
}

// ---------------------------------------------------------------------------
// 改动留档
// ---------------------------------------------------------------------------
const logs = ref<SensitiveWordLogVO[]>([])
const logTotal = ref(0)
const logLoading = ref(false)
const logQuery = reactive({ action: '', page: 1, size: 20 })
const LOG_ACTION_LABEL: Record<string, string> = { create: '新增', update: '编辑', delete: '删除', import: '导入' }

async function loadLogs() {
  logLoading.value = true
  try {
    const data = await listSensitiveWordLogs({
      action: logQuery.action || undefined,
      page: logQuery.page,
      size: logQuery.size,
    })
    logs.value = data.items
    logTotal.value = data.total
  } finally {
    logLoading.value = false
  }
}

async function submitImport() {
  if (!importDialog.rawText.trim()) {
    ElMessage.warning('请粘贴词条（换行 / 逗号分隔）')
    return
  }
  importing.value = true
  try {
    const r = await importSensitiveWords({ rawText: importDialog.rawText, level: importDialog.level, enabled: true, remark: importDialog.remark.trim() })
    ElMessage.success(`导入完成：新增 ${r.inserted}，跳过 ${r.skipped}，库内共 ${r.total}`)
    importDialog.visible = false
    importDialog.rawText = ''
    refreshWordBank()
  } finally {
    importing.value = false
  }
}

// ---------------------------------------------------------------------------
// 豁免词
// ---------------------------------------------------------------------------
const allows = ref<SensitiveAllowWordVO[]>([])
const allowTotal = ref(0)
const allowLoading = ref(false)
const allowQuery = reactive({ keyword: '', page: 1, size: 20 })

async function loadAllows() {
  allowLoading.value = true
  try {
    const data = await listAllowWords({ keyword: allowQuery.keyword.trim() || undefined, page: allowQuery.page, size: allowQuery.size })
    allows.value = data.items
    allowTotal.value = data.total
  } finally {
    allowLoading.value = false
  }
}

const allowDialog = reactive({ visible: false, word: '', remark: '' })

function openAddAllow(word = '') {
  allowDialog.word = word
  allowDialog.remark = ''
  allowDialog.visible = true
}

async function submitAllow() {
  if (!allowDialog.word.trim()) {
    ElMessage.warning('请填写豁免词')
    return
  }
  await createAllowWord({ word: allowDialog.word.trim(), remark: allowDialog.remark.trim() })
  ElMessage.success('已加入豁免词')
  allowDialog.visible = false
  loadAllows()
}

async function removeAllow(row: SensitiveAllowWordVO) {
  await ElMessageBox.confirm(`确定删除豁免词「${row.word}」？`, '确认', { type: 'warning' })
  await deleteAllowWord(row.id)
  ElMessage.success('已删除')
  loadAllows()
}

// ---------------------------------------------------------------------------
// 命中日志
// ---------------------------------------------------------------------------
const hits = ref<SensitiveHitLogVO[]>([])
const hitTotal = ref(0)
const hitLoading = ref(false)
const hitQuery = reactive({ userId: undefined as number | undefined, action: '', level: undefined as number | undefined, source: '', word: '', page: 1, size: 20 })

async function loadHits() {
  hitLoading.value = true
  try {
    const data = await listSensitiveHits({
      userId: hitQuery.userId,
      action: hitQuery.action || undefined,
      level: hitQuery.level,
      source: hitQuery.source || undefined,
      word: hitQuery.word.trim() || undefined,
      page: hitQuery.page,
      size: hitQuery.size,
    })
    hits.value = data.items
    hitTotal.value = data.total
  } finally {
    hitLoading.value = false
  }
}

/** 词库行内「命中记录」：切到命中日志 Tab 并按该词精确过滤（二期规则→事件跳转）。 */
async function viewWordHits(row: SensitiveWordVO) {
  hitQuery.word = row.word
  hitQuery.page = 1
  activeTab.value = 'hits'
  await loadHits()
  if (hitTotal.value === 0) {
    ElMessage.info(`词条「${row.word}」暂无命中记录`)
  }
}

/** 命中日志快捷动作：加入豁免词。 */
function quickAllow(row: SensitiveHitLogVO) {
  if (!row.word) return
  openAddAllow(row.word)
}

// ---------------------------------------------------------------------------
// 统计
// ---------------------------------------------------------------------------
const stats = ref<SensitiveStatsVO | null>(null)
const statsDays = ref(7)
const statsLoading = ref(false)

async function loadStats() {
  statsLoading.value = true
  try {
    stats.value = await getSensitiveStats(statsDays.value)
  } finally {
    statsLoading.value = false
  }
}

const maxWordCount = () => Math.max(1, ...(stats.value?.topWords.map((w) => w.count) ?? [1]))
const maxUserCount = () => Math.max(1, ...(stats.value?.topUsers.map((u) => u.count) ?? [1]))
const maxDayCount = () => Math.max(1, ...(stats.value?.daily.map((d) => d.count) ?? [1]))

// ---------------------------------------------------------------------------
// 策略
// ---------------------------------------------------------------------------
const settings = reactive<Record<string, string>>({
  'sensitive.enabled': 'true',
  'sensitive.action': 'block',
  'sensitive.muteDuration': '1800',
  'sensitive.muteThreshold': '3',
  'sensitive.muteScope': 'post,solution,pm',
  'sensitive.normalize': 'true',
  'sensitive.muteWindowMinutes': '1440',
  'sensitive.autoMute': 'true',
  'sensitive.exemptStaff': 'true',
})
const settingsLoading = ref(false)
const savingSettings = ref(false)

// ---------------------------------------------------------------------------
// 图片审核（OCR）
// ---------------------------------------------------------------------------
const ocrSettings = reactive<Record<string, string>>({
  'sensitive.ocr.enabled': 'true',
  'sensitive.ocr.provider': 'ark',
  'sensitive.ocr.baseUrl': 'https://ark.cn-beijing.volces.com/api/v3',
  'sensitive.ocr.model': 'doubao-seed-2-0-lite-260428',
  'sensitive.ocr.apiKey': '',
  'sensitive.ocr.timeoutMs': '5000',
  'sensitive.ocr.prompt': '识别图中所有文字，原样输出',
})
const ocrLoading = ref(false)
const ocrSaving = ref(false)
const ocrTesting = ref(false)
const ocrTestResult = ref<OcrTestResultVO | null>(null)
const ocrApiKeyPlaceholder = ref('未配置（留空则不修改）')

async function loadOcrSettings() {
  ocrLoading.value = true
  try {
    const data = await getOcrSettings()
    Object.assign(ocrSettings, data as OcrSettingsVO)
    ocrApiKeyPlaceholder.value = data['sensitive.ocr.apiKey'] ? '已配置，留空 = 不修改' : '未配置（留空则不修改）'
  } finally {
    ocrLoading.value = false
  }
}

async function saveOcrSettings() {
  ocrSaving.value = true
  try {
    const data = await updateOcrSettings({ ...ocrSettings })
    Object.assign(ocrSettings, data as OcrSettingsVO)
    ocrApiKeyPlaceholder.value = data['sensitive.ocr.apiKey'] ? '已配置，留空 = 不修改' : '未配置（留空则不修改）'
    ElMessage.success('图片审核配置已保存')
  } finally {
    ocrSaving.value = false
  }
}

async function testOcr() {
  ocrTesting.value = true
  ocrTestResult.value = null
  try {
    ocrTestResult.value = await testOcrConnection({ ...ocrSettings })
  } finally {
    ocrTesting.value = false
  }
}

// ---------------------------------------------------------------------------
// 限流联动（阶段142）
// ---------------------------------------------------------------------------
const rate = reactive<Record<string, string>>({
  'rate.enabled': 'true',
  'rate.exemptStaff': 'true',
  'rate.onSensitive.enabled': 'true',
  'rate.onSensitive.durationMinutes': '10',
  'rate.onSensitive.scopes': 'post,pm,record,upload',
  'rate.post.enabled': 'true',
  'rate.post.windowSeconds': '60',
  'rate.post.max': '10',
  'rate.pm.enabled': 'true',
  'rate.pm.windowSeconds': '60',
  'rate.pm.max': '10',
  'rate.record.enabled': 'true',
  'rate.record.windowSeconds': '60',
  'rate.record.max': '20',
  'rate.upload.enabled': 'true',
  'rate.upload.windowSeconds': '60',
  'rate.upload.max': '20',
})
const rateLoading = ref(false)
const rateSaving = ref(false)
const rateStats = ref<RateLimitStatsVO | null>(null)
const RATE_SCOPE_OPTIONS = [
  { value: 'post', label: '发帖 / 回复' },
  { value: 'pm', label: '发送私信' },
  { value: 'record', label: '提交评测' },
  { value: 'upload', label: '上传图片' },
]
const rateScopeList = ref<string[]>([])

// ---- 敏感冷却用户管理 ----
const cooldownMap = ref<Record<string, number>>({})
const cooldownUids = computed(() => Object.keys(cooldownMap.value))
const cooldownRows = computed(() =>
  Object.entries(cooldownMap.value).map(([uid, remain]) => ({ uid, remain })),
)

function formatSeconds(sec: number) {
  if (sec <= 0) return '已过期'
  if (sec < 60) return `${sec} 秒`
  const m = Math.floor(sec / 60)
  const s = sec % 60
  return s ? `${m} 分 ${s} 秒` : `${m} 分`
}

async function loadCooldown() {
  try {
    cooldownMap.value = await listSensitiveCooldown()
  } catch {
    cooldownMap.value = {}
  }
}

async function doClearCooldown(uid: string) {
  try {
    const r = await clearSensitiveCooldown(Number(uid))
    ElMessage.success(r.cleared ? `已解除，原剩余 ${formatSeconds(r.clearedSeconds)}` : '该用户已不在冷却中')
    await loadCooldown()
    await loadRateStats()
  } catch {
    /* 拦截器已提示 */
  }
}

async function doClearAllCooldown() {
  try {
    await ElMessageBox.confirm('确定解除全部用户的敏感冷却吗？', '全部解除', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    const r = await clearAllSensitiveCooldown()
    ElMessage.success(`已解除 ${r.clearedCount} 个用户`)
    await loadCooldown()
    await loadRateStats()
  } catch {
    /* 拦截器已提示 */
  }
}

async function loadRateStats() {
  try {
    rateStats.value = await getRateLimitStats()
  } catch {
    rateStats.value = null
  }
}

async function loadRateSettings() {
  rateLoading.value = true
  try {
    const data = await getRateLimitSettings()
    Object.assign(rate, data as RateLimitSettingsVO)
    rateScopeList.value = (rate['rate.onSensitive.scopes'] || '').split(',').filter(Boolean)
    await Promise.all([loadRateStats(), loadCooldown()])
  } finally {
    rateLoading.value = false
  }
}

async function saveRateSettings() {
  rateSaving.value = true
  try {
    rate['rate.onSensitive.scopes'] = rateScopeList.value.join(',')
    const data = await updateRateLimitSettings({ ...rate })
    Object.assign(rate, data as RateLimitSettingsVO)
    rateScopeList.value = (rate['rate.onSensitive.scopes'] || '').split(',').filter(Boolean)
    ElMessage.success('限流策略已保存')
  } finally {
    rateSaving.value = false
  }
}

const SCOPE_OPTIONS = [
  { value: 'post', label: '发帖 / 回复' },
  { value: 'solution', label: '发布题解' },
  { value: 'record', label: '提交评测' },
  { value: 'pm', label: '发送私信' },
]
const scopeList = ref<string[]>([])

async function loadSettings() {
  settingsLoading.value = true
  try {
    const data = await getSensitiveSettings()
    Object.assign(settings, data as SensitiveSettingsVO)
    scopeList.value = (settings['sensitive.muteScope'] || '').split(',').filter(Boolean)
  } finally {
    settingsLoading.value = false
  }
}

async function saveSettings() {
  savingSettings.value = true
  try {
    settings['sensitive.muteScope'] = scopeList.value.join(',')
    // 只提交本页「策略」Tab 真正管理的键，避免把别的模块的键一起带上导致校验失败
    const ALLOWED = [
      'sensitive.enabled', 'sensitive.action', 'sensitive.muteThreshold',
      'sensitive.muteWindowMinutes', 'sensitive.muteDuration', 'sensitive.muteScope',
      'sensitive.autoMute', 'sensitive.normalize', 'sensitive.exemptStaff',
      'spam.enabled', 'spam.windowSeconds', 'spam.maxCount', 'spam.duplicateRatio',
      'spam.sameTargetOnly', 'spam.limitEnabled', 'spam.muteThreshold',
      'spam.muteDuration', 'spam.exemptStaff',
    ]
    const payload: Record<string, string> = {}
    for (const k of ALLOWED) {
      const v = settings[k]
      if (v !== undefined && v !== null) payload[k] = String(v)
    }
    const data = await updateSensitiveSettings(payload)
    Object.assign(settings, data as SensitiveSettingsVO)
    ElMessage.success('策略已保存')
  } finally {
    savingSettings.value = false
  }
}

function onTabChange(name: string | number) {
  if (name === 'words') {
    loadWordStats()
    if (wordsExpanded.value) loadWords()
  }
  else if (name === 'allow') loadAllows()
  else if (name === 'hits') loadHits()
  else if (name === 'logs') loadLogs()
  else if (name === 'stats') loadStats()
  else if (name === 'settings') loadSettings()
  else if (name === 'ocr') loadOcrSettings()
  else if (name === 'rate') loadRateSettings()
}

/**
 * 二期：读取 URL query 定位规则/命中记录（独立 try/catch，任何异常都不阻塞页面）。
 * - tab：跳指定 Tab（白名单校验，失效参数忽略）
 * - keyword：词库 Tab 自动展开并按词条搜索，搜不到给友好提示（不白屏）
 * - word：命中日志 Tab 按命中词精确过滤（依赖后端新版 hits 接口 word 参数）
 */
async function applyRouteQuery() {
  try {
    const q = route.query
    const tab = typeof q.tab === 'string' ? q.tab : ''
    const keyword = typeof q.keyword === 'string' ? q.keyword : ''
    const word = typeof q.word === 'string' ? q.word : ''

    if (tab && VALID_TABS.includes(tab)) {
      activeTab.value = tab as typeof activeTab.value
      onTabChange(tab)
    }

    if (keyword) {
      // 词库默认折叠，带定位参数进来时自动展开
      wordsExpanded.value = true
      wordQuery.keyword = keyword
      wordQuery.page = 1
      await loadWords()
      if (wordTotal.value === 0) {
        ElMessage.info(`未找到词条「${keyword}」，可能已被删除或改名`)
      }
    }

    if (word) {
      hitQuery.word = word
      hitQuery.page = 1
      if (activeTab.value !== 'hits') {
        activeTab.value = 'hits'
      }
      await loadHits()
      if (hitTotal.value === 0) {
        ElMessage.info(`词条「${word}」暂无命中记录`)
      }
    }
  } catch {
    // 定位失败静默处理：页面保持默认态，绝不白屏
  }
}

watch(
  () => route.query,
  (q, old) => {
    // 仅在 query 实际变化时重新定位（同页组件复用时的二次跳转）
    if (JSON.stringify(q) !== JSON.stringify(old)) applyRouteQuery()
  },
)

onMounted(() => {
  loadWordStats()
  applyRouteQuery()
})
</script>

<template>
  <div class="sensitive-manage">
    <div class="page-head">
      <div>
        <h1 class="page-title">敏感词管理</h1>
        <p class="page-sub">分级词库（提示 / 拦截 / 硬拦）+ 渐进禁言 + 命中统计 · 权限点 system.sensitive</p>
      </div>
    </div>

    <el-tabs v-model="activeTab" @tab-change="onTabChange">
      <!-- 词库（导出/导入维护优先；默认不铺开词表） -->
      <el-tab-pane label="词库" name="words">
        <div v-loading="wordStatsLoading" class="word-summary">
          <div class="stat-box">
            <span class="stat-num">{{ wordStats?.total ?? 0 }}</span>
            <span class="stat-label">总词数</span>
          </div>
          <div class="stat-box">
            <span class="stat-num">{{ wordStats?.enabled ?? 0 }}</span>
            <span class="stat-label">启用</span>
          </div>
          <div class="stat-box">
            <span class="stat-num">{{ wordStats?.level1 ?? 0 }}</span>
            <span class="stat-label">1 提示</span>
          </div>
          <div class="stat-box">
            <span class="stat-num">{{ wordStats?.level2 ?? 0 }}</span>
            <span class="stat-label">2 拦截</span>
          </div>
          <div class="stat-box">
            <span class="stat-num">{{ wordStats?.level3 ?? 0 }}</span>
            <span class="stat-label">3 硬拦</span>
          </div>
        </div>

        <div class="toolbar">
          <el-button type="primary" :icon="Upload" @click="openImportFile">导入词库（CSV）</el-button>
          <el-button :icon="Download" @click="downloadExport">导出词库</el-button>
          <el-button @click="downloadTemplate">下载导入模板</el-button>
          <div class="spacer" />
          <el-button @click="toggleWords">{{ wordsExpanded ? '隐藏词表' : '显示词表 / 高级' }}</el-button>
        </div>
        <p class="hint">
          词表默认不铺开；导出 CSV → 本地编辑 → 导入 CSV 即可维护词库（列顺序 word,level,enabled,remark）。
        </p>

        <div v-if="wordsExpanded" class="word-table-wrap">
          <div class="toolbar">
            <el-input v-model="wordQuery.keyword" placeholder="搜索词条" clearable style="width: 200px" @keyup.enter="wordQuery.page = 1; loadWords()">
              <template #prefix><el-icon><Search /></el-icon></template>
            </el-input>
            <el-select v-model="wordQuery.level" placeholder="级别" clearable style="width: 120px">
              <el-option :value="1" label="1 提示" />
              <el-option :value="2" label="2 拦截" />
              <el-option :value="3" label="3 硬拦" />
            </el-select>
            <el-select v-model="wordQuery.enabled" placeholder="启用" clearable style="width: 110px">
              <el-option :value="true" label="启用" />
              <el-option :value="false" label="停用" />
            </el-select>
            <el-select v-model="wordQuery.category" placeholder="分类" clearable style="width: 130px">
              <el-option v-for="c in CATEGORIES" :key="c" :label="c" :value="c" />
            </el-select>
            <el-button :icon="Search" @click="wordQuery.page = 1; loadWords()">查询</el-button>
            <el-button :icon="Refresh" @click="loadWords">刷新</el-button>
            <div class="spacer" />
            <el-button type="primary" :icon="Plus" @click="openCreateWord">新增</el-button>
            <el-button :icon="Upload" @click="importDialog.visible = true">批量粘贴导入</el-button>
          </div>

          <el-table v-loading="wordLoading" :data="words" border stripe>
            <el-table-column prop="word" label="词条" min-width="160" />
            <el-table-column label="分类" width="110">
              <template #default="{ row }">
                <el-tag v-if="row.category" size="small" effect="plain">{{ row.category }}</el-tag>
                <span v-else class="cell-muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="级别" width="110">
              <template #default="{ row }">
                <el-tag :type="LEVEL_TAG[row.level ?? 2]">{{ LEVEL_LABEL[row.level ?? 2] }}</el-tag>
              </template>
            </el-table-column>
            <!-- @vue-generic {SensitiveWordVO} -->
            <el-table-column label="启用" width="90">
              <template #default="{ row }">
                <el-switch v-model="row.enabled" @change="toggleWordEnabled(row)" />
              </template>
            </el-table-column>
            <el-table-column prop="remark" label="备注" min-width="140" />
            <el-table-column label="创建时间" width="170">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
            <!-- @vue-generic {SensitiveWordVO} -->
            <el-table-column label="操作" width="230" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" :icon="Edit" @click="openEditWord(row)">编辑</el-button>
                <el-button link type="danger" :icon="Delete" @click="removeWord(row)">删除</el-button>
                <!-- row 为 el-table 默认 DefaultRow，与同表既有按钮同口径；新调用处显式断言避免新增 TS 报错 -->
                <el-button link type="warning" @click="viewWordHits(row as SensitiveWordVO)">命中记录</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-pagination
            class="pager"
            layout="total, prev, pager, next"
            :total="wordTotal"
            :current-page="wordQuery.page"
            :page-size="wordQuery.size"
            @current-change="(p: number) => { wordQuery.page = p; loadWords() }"
          />
        </div>
      </el-tab-pane>

      <!-- 豁免词 -->
      <el-tab-pane label="豁免词" name="allow">
        <p class="hint">命中豁免词的片段不判命中（术语撞库防误杀）；内容包含任一豁免词时整段跳过过滤。</p>
        <div class="toolbar">
          <el-input v-model="allowQuery.keyword" placeholder="搜索豁免词" clearable style="width: 200px" @keyup.enter="allowQuery.page = 1; loadAllows()">
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
          <el-button :icon="Search" @click="allowQuery.page = 1; loadAllows()">查询</el-button>
          <el-button :icon="Refresh" @click="loadAllows">刷新</el-button>
          <div class="spacer" />
          <el-button type="primary" :icon="Plus" @click="openAddAllow()">新增豁免词</el-button>
        </div>
        <el-table v-loading="allowLoading" :data="allows" border stripe>
          <el-table-column prop="word" label="豁免词" min-width="180" />
          <el-table-column prop="remark" label="备注" min-width="160" />
          <el-table-column label="创建时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <!-- @vue-generic {SensitiveAllowWordVO} -->
          <el-table-column label="操作" width="120" fixed="right">
            <template #default="{ row }">
              <el-button link type="danger" :icon="Delete" @click="removeAllow(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          class="pager"
          layout="total, prev, pager, next"
          :total="allowTotal"
          :current-page="allowQuery.page"
          :page-size="allowQuery.size"
          @current-change="(p: number) => { allowQuery.page = p; loadAllows() }"
        />
      </el-tab-pane>

      <!-- 命中日志 -->
      <el-tab-pane label="命中日志" name="hits">
        <div class="toolbar">
          <el-input-number v-model="hitQuery.userId" :controls="false" placeholder="用户ID" style="width: 130px" />
          <el-select v-model="hitQuery.action" placeholder="动作" clearable style="width: 130px">
            <el-option value="block" label="拦截" />
            <el-option value="replace" label="替换放行" />
            <el-option value="hint" label="仅提示" />
          </el-select>
          <el-select v-model="hitQuery.level" placeholder="级别" clearable style="width: 120px">
            <el-option :value="1" label="1 提示" />
            <el-option :value="2" label="2 拦截" />
            <el-option :value="3" label="3 硬拦" />
          </el-select>
          <el-select v-model="hitQuery.source" placeholder="来源" clearable style="width: 110px">
            <el-option value="text" label="文本" />
            <el-option value="image" label="图片" />
          </el-select>
          <el-input v-model="hitQuery.word" placeholder="命中词精确匹配" clearable style="width: 170px" @keyup.enter="hitQuery.page = 1; loadHits()" />
          <el-button :icon="Search" @click="hitQuery.page = 1; loadHits()">查询</el-button>
          <el-button :icon="Refresh" @click="loadHits">刷新</el-button>
        </div>
        <el-table v-loading="hitLoading" :data="hits" border stripe>
          <el-table-column label="时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="用户" width="150">
            <template #default="{ row }">
              <span v-if="row.userId">
                <UserName :user-id="row.userId" :name="row.username || ('#' + row.userId)" plain />
              </span>
              <span v-else class="cell-muted">匿名</span>
            </template>
          </el-table-column>
          <el-table-column prop="word" label="命中词" width="140" />
          <el-table-column label="级别" width="90">
            <template #default="{ row }">
              <el-tag v-if="row.level" :type="LEVEL_TAG[row.level]">{{ LEVEL_LABEL[row.level] }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="scope" label="场景" width="110" />
          <el-table-column label="来源" width="80">
            <template #default="{ row }">
              <el-tag :type="row.source === 'image' ? 'danger' : 'info'" size="small">{{ SOURCE_LABEL[row.source] || '文本' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="contentExcerpt" label="内容摘要" min-width="200" show-overflow-tooltip />
          <el-table-column label="动作" width="110">
            <template #default="{ row }">
              <el-tag :type="ACTION_TAG[row.action] || 'info'">{{ ACTION_LABEL[row.action] || row.action }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="禁言" width="90">
            <template #default="{ row }">
              <span v-if="row.muteId">#{{ row.muteId }}</span>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <!-- @vue-generic {SensitiveHitLogVO} -->
          <el-table-column label="操作" width="140" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="quickAllow(row)">加入豁免词</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          class="pager"
          layout="total, prev, pager, next"
          :total="hitTotal"
          :current-page="hitQuery.page"
          :page-size="hitQuery.size"
          @current-change="(p: number) => { hitQuery.page = p; loadHits() }"
        />
      </el-tab-pane>

      <!-- 改动留档 -->
      <el-tab-pane label="改动留档" name="logs">
        <div class="toolbar">
          <el-select v-model="logQuery.action" placeholder="动作" clearable style="width: 140px">
            <el-option value="create" label="新增" />
            <el-option value="update" label="编辑" />
            <el-option value="delete" label="删除" />
            <el-option value="import" label="导入" />
          </el-select>
          <el-button :icon="Search" @click="logQuery.page = 1; loadLogs()">查询</el-button>
          <el-button :icon="Refresh" @click="loadLogs">刷新</el-button>
        </div>
        <el-table v-loading="logLoading" :data="logs" border stripe>
          <el-table-column label="时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="动作" width="90">
            <template #default="{ row }">{{ LOG_ACTION_LABEL[row.action] || row.action }}</template>
          </el-table-column>
          <el-table-column prop="word" label="词条" width="150" />
          <el-table-column label="级别" width="80">
            <template #default="{ row }">
              <span v-if="row.level">{{ LEVEL_LABEL[row.level] }}</span>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="改前" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">{{ row.beforeValue || '-' }}</template>
          </el-table-column>
          <el-table-column label="改后" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">{{ row.afterValue || '-' }}</template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip />
          <el-table-column label="操作人" width="120">
            <template #default="{ row }"><UserName :user-id="row.operatorId" :name="row.operatorName || (row.operatorId ? '#' + row.operatorId : '-')" plain /></template>
          </el-table-column>
        </el-table>
        <el-pagination
          class="pager"
          layout="total, prev, pager, next"
          :total="logTotal"
          :current-page="logQuery.page"
          :page-size="logQuery.size"
          @current-change="(p: number) => { logQuery.page = p; loadLogs() }"
        />
      </el-tab-pane>

      <!-- 统计 -->
      <el-tab-pane label="统计" name="stats">
        <div class="toolbar">
          <el-select v-model="statsDays" style="width: 140px" @change="loadStats">
            <el-option :value="1" label="近 1 天" />
            <el-option :value="7" label="近 7 天" />
            <el-option :value="30" label="近 30 天" />
          </el-select>
          <el-button :icon="Refresh" @click="loadStats">刷新</el-button>
          <div class="spacer" />
          <span class="stat-total">窗口内命中：<b>{{ stats?.totalHits ?? 0 }}</b></span>
        </div>
        <div v-loading="statsLoading" class="stats-grid">
          <el-card shadow="never" class="stat-card">
            <template #header>命中 Top 词</template>
            <div v-for="w in stats?.topWords ?? []" :key="w.word" class="bar-row">
              <span class="bar-label">{{ w.word }}</span>
              <el-progress :percentage="Math.round((w.count / maxWordCount()) * 100)" :show-text="false" style="flex:1" />
              <span class="bar-count">{{ w.count }}</span>
            </div>
            <el-empty v-if="!stats?.topWords?.length" description="暂无数据" :image-size="60" />
          </el-card>

          <el-card shadow="never" class="stat-card">
            <template #header>命中 Top 用户</template>
            <div v-for="u in stats?.topUsers ?? []" :key="u.userId ?? u.username ?? 'x'" class="bar-row">
              <span class="bar-label"><UserName :user-id="u.userId" :name="u.username || ('#' + u.userId)" plain /></span>
              <el-progress :percentage="Math.round((u.count / maxUserCount()) * 100)" :show-text="false" status="warning" style="flex:1" />
              <span class="bar-count">{{ u.count }}</span>
            </div>
            <el-empty v-if="!stats?.topUsers?.length" description="暂无数据" :image-size="60" />
          </el-card>

          <el-card shadow="never" class="stat-card">
            <template #header>级别分布</template>
            <div v-for="l in stats?.levels ?? []" :key="l.level ?? 'x'" class="bar-row">
              <span class="bar-label">{{ LEVEL_LABEL[l.level ?? 0] || ('级别 ' + l.level) }}</span>
              <el-progress
                :percentage="Math.round((l.count / Math.max(1, stats?.totalHits ?? 1)) * 100)"
                :show-text="false"
                :status="l.level === 3 ? 'exception' : l.level === 2 ? 'warning' : undefined"
                style="flex:1"
              />
              <span class="bar-count">{{ l.count }}</span>
            </div>
            <el-empty v-if="!stats?.levels?.length" description="暂无数据" :image-size="60" />
          </el-card>

          <el-card shadow="never" class="stat-card">
            <template #header>按天趋势</template>
            <div v-for="d in stats?.daily ?? []" :key="d.day" class="bar-row">
              <span class="bar-label">{{ d.day }}</span>
              <el-progress :percentage="Math.round((d.count / maxDayCount()) * 100)" :show-text="false" status="success" style="flex:1" />
              <span class="bar-count">{{ d.count }}</span>
            </div>
            <el-empty v-if="!stats?.daily?.length" description="暂无数据" :image-size="60" />
          </el-card>
        </div>
      </el-tab-pane>

      <!-- 策略 -->
      <el-tab-pane label="策略" name="settings">
        <div v-loading="settingsLoading" class="settings-form">
          <el-form label-width="160px" style="max-width: 620px">
            <el-form-item label="总开关">
              <el-switch v-model="settings['sensitive.enabled']" active-value="true" inactive-value="false" />
            </el-form-item>
            <el-form-item label="拦截档动作">
              <el-radio-group v-model="settings['sensitive.action']">
                <el-radio value="block">拦截（400，不落库）</el-radio>
                <el-radio value="replace">替换为 *** 后放行</el-radio>
              </el-radio-group>
              <div class="hint">仅作用于 level=2；level=3 硬拦始终拦截。</div>
            </el-form-item>
            <el-form-item label="渐进禁言阈值">
              <SettingNumber v-model="settings['sensitive.muteThreshold']" :min="1" :max="100000" /> 次
              <div class="hint">level=2 在滑动窗口内累计命中达该次数才禁言；level=3 首次即禁。</div>
            </el-form-item>
            <el-form-item label="滑动窗口（分钟）">
              <SettingNumber v-model="settings['sensitive.muteWindowMinutes']" :min="1" :max="525600" />
            </el-form-item>
            <el-form-item label="禁言时长（秒）">
              <SettingNumber v-model="settings['sensitive.muteDuration']" :min="0" :max="2592000" />
              <div class="hint">0 = 永久。</div>
            </el-form-item>
            <el-form-item label="禁言范围">
              <el-select v-model="scopeList" multiple style="width: 100%">
                <el-option v-for="o in SCOPE_OPTIONS" :key="o.value" :value="o.value" :label="o.label" />
              </el-select>
            </el-form-item>
            <el-form-item label="自动禁言">
              <el-switch v-model="settings['sensitive.autoMute']" active-value="true" inactive-value="false" />
            </el-form-item>
            <el-form-item label="繁简归一化">
              <el-switch v-model="settings['sensitive.normalize']" active-value="true" inactive-value="false" />
            </el-form-item>
            <el-form-item label="豁免教师/管理员">
              <el-switch v-model="settings['sensitive.exemptStaff']" active-value="true" inactive-value="false" />
              <div class="hint">开启后 owner / admin / 持 identity.teacher|admin 的账号跳过过滤。</div>
            </el-form-item>

            <el-divider content-position="left">刷屏限流（纯行为判断，不看内容含义）</el-divider>
            <el-form-item label="刷屏检测">
              <el-switch v-model="settings['spam.enabled']" active-value="true" inactive-value="false" />
              <div class="hint">只看「同一人 → 同一接收对象 → 时间窗口内 → 条数超阀值 → 重复内容占比超阀值」四条同时成立，不判断内容含义。分别发给不同的人、隔几分钟发一次、转发通知都不算刷屏。</div>
            </el-form-item>
            <el-form-item label="时间窗口（秒）">
              <SettingNumber v-model="settings['spam.windowSeconds']" :min="5" :max="3600" />
            </el-form-item>
            <el-form-item label="窗口内最多条数">
              <SettingNumber v-model="settings['spam.maxCount']" :min="2" :max="1000" /> 条
            </el-form-item>
            <el-form-item label="重复内容阈值">
              <SettingNumber v-model="settings['spam.duplicateRatio']" :min="10" :max="100" /> %
              <div class="hint">窗口内内容相同的比例达到该值才判刷屏（默认 50%）。</div>
            </el-form-item>
            <el-form-item label="仅同一接收对象">
              <el-switch v-model="settings['spam.sameTargetOnly']" active-value="true" inactive-value="false" />
              <div class="hint">开启后：同一句话分别发给不同的人不计入刷屏（推荐开启）。</div>
            </el-form-item>
            <el-form-item label="累计禁言开关">
              <el-switch v-model="settings['spam.limitEnabled']" active-value="true" inactive-value="false" />
            </el-form-item>
            <el-form-item label="累计几次后禁言">
              <SettingNumber v-model="settings['spam.muteThreshold']" :min="1" :max="1000" /> 次
              <div class="hint">1 小时内累计刷屏次数达到该值就自动禁言。首次命中只拒绝发送，不禁言。</div>
            </el-form-item>
            <el-form-item label="禁言时长（秒）">
              <SettingNumber v-model="settings['spam.muteDuration']" :min="0" :max="2592000" />
              <div class="hint">默认 600 秒（10 分钟）。0 = 永久（不推荐）。</div>
            </el-form-item>
            <el-form-item label="豁免教师/管理员">
              <el-switch v-model="settings['spam.exemptStaff']" active-value="true" inactive-value="false" />
            </el-form-item>

            <el-divider content-position="left">内容审核 AI</el-divider>
            <el-form-item label="配置位置">
              <div class="hint">
                云端审核（阿里云 / AI 助手主备切换）已统一收口到
                <strong>AI 管理 →「内容审核 AI」</strong>，此处不再重复配置。
              </div>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="savingSettings" @click="saveSettings">保存策略</el-button>
              <el-button @click="loadSettings">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
      </el-tab-pane>

      <!-- 图片审核（OCR） -->
      <el-tab-pane label="图片审核" name="ocr">
        <div v-loading="ocrLoading" class="settings-form">
          <p class="hint">
            图片上传后异步 OCR（超时 {{ ocrSettings['sensitive.ocr.timeoutMs'] }}ms）→ 识别文字过敏感词 → 命中记日志 / 按档位处罚。
            <b>先放行后审核</b>，超时 / 失败一律放行，不阻塞上传。
          </p>
          <el-form label-width="170px" style="max-width: 680px">
            <el-form-item label="图片审核总开关">
              <el-switch v-model="ocrSettings['sensitive.ocr.enabled']" active-value="true" inactive-value="false" />
            </el-form-item>
            <el-form-item label="服务商">
              <el-input v-model="ocrSettings['sensitive.ocr.provider']" style="max-width: 220px" />
            </el-form-item>
            <el-form-item label="接口地址 baseUrl">
              <el-input v-model="ocrSettings['sensitive.ocr.baseUrl']" />
            </el-form-item>
            <el-form-item label="模型 model">
              <el-input v-model="ocrSettings['sensitive.ocr.model']" />
              <div class="hint">站长以后改这里即可换模型（默认 doubao-seed-2-0-lite-260428；更准可用 doubao-seed-2-1-pro-260915）。</div>
            </el-form-item>
            <el-form-item label="API Key">
              <el-input v-model="ocrSettings['sensitive.ocr.apiKey']" type="password" show-password :placeholder="ocrApiKeyPlaceholder" />
              <div class="hint">已配置时显示打码值（如 ****1234）；留空或保持打码值 = 不修改。</div>
            </el-form-item>
            <el-form-item label="超时（毫秒）">
              <SettingNumber v-model="ocrSettings['sensitive.ocr.timeoutMs']" :min="500" :max="60000" :step="500" />
              <div class="hint">超时按「未命中」放行，默认 5000ms。</div>
            </el-form-item>
            <el-form-item label="识别提示词">
              <el-input v-model="ocrSettings['sensitive.ocr.prompt']" type="textarea" :rows="2" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="ocrSaving" @click="saveOcrSettings">保存</el-button>
              <el-button @click="loadOcrSettings">重置</el-button>
              <el-button :loading="ocrTesting" @click="testOcr">测试连接</el-button>
            </el-form-item>
            <el-alert
              v-if="ocrTestResult"
              :type="ocrTestResult.ok ? 'success' : 'error'"
              :closable="false"
              :title="ocrTestResult.message"
            />
          </el-form>
        </div>
      </el-tab-pane>

      <!-- 限流联动 -->
      <el-tab-pane label="限流" name="rate">
        <div v-loading="rateLoading" class="settings-form">
          <p class="hint">
            两类限流：<b>敏感词命中联动</b>（命中后冷却一段时间，挡住“频率”）与<b>纯频率限流</b>（窗口内最多 N 次）。
            超限返回 429；<b>禁言挡“内容发布”，限流挡“频率”，二者独立</b>。
          </p>
          <el-alert
            v-if="rateStats"
            :closable="false"
            type="info"
            :title="`运行中：当前处于敏感冷却的用户 ${rateStats.sensitiveLimitedUsers} 个 · 活跃频率窗口 ${rateStats.windowKeys} 个`"
          />

          <!-- 冷却用户管理：命中敏感词后会被限制操作一段时间，这里可手动解除 -->
          <el-card shadow="never" class="cooldown-card">
            <template #header>
              <div class="cooldown-head">
                <span class="cooldown-title">
                  敏感冷却中的用户
                  <el-tag v-if="cooldownUids.length" type="warning" size="small" style="margin-left: 8px">
                    {{ cooldownUids.length }} 人
                  </el-tag>
                  <el-tag v-else type="success" size="small" style="margin-left: 8px">无</el-tag>
                </span>
                <div class="cooldown-actions">
                  <el-button size="small" :icon="Refresh" @click="loadCooldown">刷新</el-button>
                  <el-button
                    size="small"
                    type="danger"
                    plain
                    :disabled="!cooldownUids.length"
                    @click="doClearAllCooldown"
                  >全部解除</el-button>
                </div>
              </div>
            </template>
            <div class="cooldown-hint">
              用户命中敏感词后会被限制操作一段时间（提示「因触发敏感词，操作受限，请 N 秒后再试」）。
              需提前放行时可在此手动解除。
            </div>
            <el-table v-if="cooldownUids.length" :data="cooldownRows" size="small" border>
              <el-table-column prop="uid" label="用户 ID" width="120" />
              <el-table-column label="剩余时间" width="160">
                <template #default="{ row }">{{ formatSeconds(row.remain) }}</template>
              </el-table-column>
              <el-table-column label="操作" width="120" align="center">
                <template #default="{ row }">
                  <el-button type="success" size="small" plain @click="doClearCooldown(row.uid)">
                    解除
                  </el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-empty v-else description="当前没有被限流的用户" :image-size="60" />
          </el-card>
          <el-form label-width="180px" style="max-width: 760px; margin-top: 12px">
            <el-form-item label="限流总开关">
              <el-switch v-model="rate['rate.enabled']" active-value="true" inactive-value="false" />
            </el-form-item>
            <el-form-item label="豁免教师/管理员">
              <el-switch v-model="rate['rate.exemptStaff']" active-value="true" inactive-value="false" />
              <div class="hint">开启后 owner / admin / 持 identity.teacher|admin 的账号不受限流（与敏感词豁免同口径）。</div>
            </el-form-item>

            <el-divider content-position="left">敏感词命中联动限流</el-divider>
            <el-form-item label="命中后联动限流">
              <el-switch v-model="rate['rate.onSensitive.enabled']" active-value="true" inactive-value="false" />
            </el-form-item>
            <el-form-item label="冷却时长（分钟）">
              <SettingNumber v-model="rate['rate.onSensitive.durationMinutes']" :min="1" :max="525600" />
              <div class="hint">命中敏感词后（已达 / 未达禁言阈值均算）该用户在此分钟内受限。</div>
            </el-form-item>
            <el-form-item label="联动作用域">
              <el-select v-model="rateScopeList" multiple style="width: 100%">
                <el-option v-for="o in RATE_SCOPE_OPTIONS" :key="o.value" :value="o.value" :label="o.label" />
              </el-select>
            </el-form-item>

            <el-divider content-position="left">纯频率限流（窗口内最多 N 次）</el-divider>
            <el-table :data="RATE_SCOPE_OPTIONS" size="small" style="width: 100%">
              <el-table-column prop="label" label="操作" width="150" />
              <el-table-column label="启用" width="90">
                <template #default="{ row }">
                  <el-switch v-model="rate[`rate.${row.value}.enabled`]" active-value="true" inactive-value="false" />
                </template>
              </el-table-column>
              <el-table-column label="窗口（秒）">
                <template #default="{ row }">
                  <SettingNumber
                    v-model="rate[`rate.${row.value}.windowSeconds`]"
                    :min="1"
                    :max="86400"
                    controls-position="right"
                    style="width: 150px"
                  />
                </template>
              </el-table-column>
              <el-table-column label="最大次数">
                <template #default="{ row }">
                  <SettingNumber
                    v-model="rate[`rate.${row.value}.max`]"
                    :min="1"
                    :max="100000"
                    controls-position="right"
                    style="width: 150px"
                  />
                </template>
              </el-table-column>
            </el-table>

            <el-form-item style="margin-top: 16px">
              <el-button type="primary" :loading="rateSaving" @click="saveRateSettings">保存限流策略</el-button>
              <el-button @click="loadRateSettings">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- CSV 导入弹窗 -->
    <el-dialog v-model="importFileDialog.visible" title="导入词库（CSV）" width="560px">
      <p class="hint">
        列顺序：<b>word,level,enabled,remark</b>（与「导出词库」完全一致，UTF-8）。
        level：1 提示 / 2 拦截 / 3 硬拦（缺省 2）；enabled：true/false/1/0/启用/停用（缺省 true）。
      </p>
      <el-radio-group v-model="importFileDialog.mode" style="margin: 6px 0 12px">
        <el-radio value="merge">合并（追加 / 同词同级别更新）</el-radio>
        <el-radio value="replace">覆盖（先清空再导入）</el-radio>
      </el-radio-group>
      <div class="csv-pick" @click="pickCsv">
        <el-icon class="csv-pick-icon"><Upload /></el-icon>
        <div v-if="importFileDialog.file">已选择：<b>{{ importFileDialog.file.name }}</b>（点击重选）</div>
        <div v-else>点击选择 CSV 文件（.csv）</div>
      </div>
      <input ref="csvInputRef" type="file" accept=".csv,text/csv" style="display: none" @change="onCsvPicked" />
      <el-alert
        v-if="importFileDialog.mode === 'replace'"
        type="warning"
        :closable="false"
        style="margin-top: 12px"
        :title="`覆盖模式将清空现有全部 ${wordStats?.total ?? 0} 条词后再导入！`"
      />
      <template #footer>
        <el-button @click="importFileDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="importing" @click="submitImportFile">导入</el-button>
      </template>
    </el-dialog>

    <!-- 词条弹窗 -->
    <el-dialog v-model="wordDialog.visible" :title="wordDialog.editing ? '编辑词条' : '新增词条'" width="460px">
      <el-form label-width="80px">
        <el-form-item label="词条"><el-input v-model="wordForm.word" maxlength="255" /></el-form-item>
        <el-form-item label="级别">
          <el-select v-model="wordForm.level" style="width: 100%">
            <el-option :value="1" label="1 提示（仅记录）" />
            <el-option :value="2" label="2 拦截（拦 + 渐进禁言）" />
            <el-option :value="3" label="3 硬拦（首次即禁）" />
          </el-select>
        </el-form-item>
        <el-form-item label="分类">
          <el-select v-model="wordForm.category" clearable placeholder="可选" style="width: 100%">
            <el-option v-for="c in CATEGORIES" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
        <el-form-item label="启用"><el-switch v-model="wordForm.enabled" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="wordForm.remark" maxlength="255" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="wordDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="submitWord">保存</el-button>
      </template>
    </el-dialog>

    <!-- 导入弹窗 -->
    <el-dialog v-model="importDialog.visible" title="批量导入词条" width="520px">
      <el-form label-width="90px">
        <el-form-item label="级别">
          <el-select v-model="importDialog.level" style="width: 100%">
            <el-option :value="1" label="1 提示" />
            <el-option :value="2" label="2 拦截" />
            <el-option :value="3" label="3 硬拦" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="importDialog.remark" maxlength="255" /></el-form-item>
        <el-form-item label="词条">
          <el-input v-model="importDialog.rawText" type="textarea" :rows="8" placeholder="每行一个词；支持“词,级别”（级别 1/2/3），例：敏感词,2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="importDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="importing" @click="submitImport">导入</el-button>
      </template>
    </el-dialog>

    <!-- 豁免词弹窗 -->
    <el-dialog v-model="allowDialog.visible" title="新增豁免词" width="460px">
      <el-form label-width="80px">
        <el-form-item label="豁免词"><el-input v-model="allowDialog.word" maxlength="255" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="allowDialog.remark" maxlength="255" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="allowDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="submitAllow">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
/* 二期：命中日志中的用户名链接（跳用户 360 档案） */
.hit-user-link {
  color: var(--oj-accent);
  font-size: 13px;
}
.hit-user-link:hover {
  text-decoration: underline;
  text-underline-offset: 2px;
}
.sensitive-manage {
  padding: 4px 0 24px;
}
.page-head {
  margin-bottom: 12px;
}
.page-title {
  margin: 0;
  font-family: var(--oj-font-serif);
  font-size: 24px;
  color: var(--oj-text);
}
.page-sub {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}
.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-bottom: 14px;
}
.spacer {
  flex: 1;
}
.pager {
  margin-top: 14px;
  justify-content: flex-end;
}
.hint {
  font-size: 12px;
  color: var(--oj-text-muted);
  margin: 4px 0 10px;
}
.stat-total {
  font-size: 14px;
  color: var(--oj-text);
}
.stats-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(340px, 100%), 1fr));
  gap: 16px;
}
.stat-card :deep(.el-card__header) {
  font-weight: 600;
}
.bar-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 8px 0;
}
.bar-label {
  width: 96px;
  font-size: 13px;
  color: var(--oj-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.bar-count {
  width: 44px;
  text-align: right;
  font-size: 13px;
  color: var(--oj-text-muted);
}
.settings-form {
  padding-top: 8px;
}
.word-summary {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}
.stat-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 14px 8px;
  border: 1px solid var(--oj-border, #e4e7ed);
  border-radius: 8px;
  background: var(--oj-surface, #fff);
}
.stat-num {
  font-size: 24px;
  font-weight: 700;
  color: var(--oj-text);
  line-height: 1.2;
}
.stat-label {
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
}
.csv-pick {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 22px 12px;
  border: 1px dashed var(--oj-border, #dcdfe6);
  border-radius: 8px;
  cursor: pointer;
  color: var(--oj-text);
  transition: border-color 0.2s, background 0.2s;
}
.csv-pick:hover {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.csv-pick-icon {
  font-size: 28px;
  color: var(--el-color-primary);
}
.word-table-wrap {
  margin-top: 4px;
}

.cooldown-card {
  margin: 16px 0;
  max-width: 760px;
}
.cooldown-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}
.cooldown-title {
  font-weight: 600;
  font-size: 14px;
}
.cooldown-actions {
  display: flex;
  gap: 8px;
}
.cooldown-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.7;
  margin-bottom: 12px;
}
</style>
