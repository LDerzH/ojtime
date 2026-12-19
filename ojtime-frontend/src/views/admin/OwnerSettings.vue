<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import {
  createLuckBinding,
  deleteLuckBinding,
  listLuckBindings,
  updateLuckBinding,
  type CheckinLuckBinding,
} from '@/api/checkin'
import { listUsers } from '@/api/adminUser'
import type { AdminUserVO } from '@/types/api'
import { adminGetSettings, adminUpdateSettings } from '@/api/setting'
import ChangelogPanel from '@/components/admin/ChangelogPanel.vue'
import MailSettingsCard from '@/components/admin/MailSettingsCard.vue'
import AlertSettingsCard from '@/components/admin/AlertSettingsCard.vue'

/**
 * 站长设置（仅站点所有者可见，不入权限表、不进后台菜单）。
 *
 * 布局仿「系统设置」：右侧 sticky 锚点跳转栏 + 左侧内容区。
 * 目前一个分区「签到运势」：按用户 ID 绑定固定/一次性运势（支持自定义档位）。
 * 以后新功能在此页新增分区即可。
 */
const userStore = useUserStore()
const isOwner = computed(() => userStore.userInfo?.isOwner === true)

/* ---------------- 右侧锚点导航 ---------------- */
const sections: { id: string; label: string }[] = [
  { id: 'sec-luck', label: '签到运势' },
  { id: 'sec-impersonate', label: '账号代登' },
  { id: 'sec-pmforward', label: '私信转发' },
  { id: 'sec-mail', label: '邮件设置' },
  { id: 'sec-alert', label: '健康告警' },
  { id: 'sec-changelog', label: '更新日志' },
]

const activeId = ref('sec-luck')

function getScrollContainer(): HTMLElement | null {
  return document.querySelector('.layout-main') as HTMLElement | null
}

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

/* ---------------- 内置 7 档（随机池） ---------------- */
const BUILTIN_TIERS = [
  { value: 0, name: '大凶', color: '#8a8a8a' },
  { value: 1, name: '凶', color: '#8e5ad9' },
  { value: 2, name: '末吉', color: '#4a90d9' },
  { value: 3, name: '小吉', color: '#f0c400' },
  { value: 4, name: '吉', color: '#4a9e4b' },
  { value: 5, name: '中吉', color: '#f7901f' },
  { value: 6, name: '大吉', color: '#e6a23c' },
]

/* ---------------- 列表 ---------------- */
const loading = ref(false)
const rows = ref<CheckinLuckBinding[]>([])
const filterUserId = ref<number | undefined>(undefined)

async function load() {
  loading.value = true
  try {
    rows.value = await listLuckBindings(filterUserId.value)
  } catch (e) {
    ElMessage.error((e as Error)?.message || '加载失败')
  } finally {
    loading.value = false
  }
}

/* ---------------- 新增/编辑弹窗 ---------------- */
const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const submitting = ref(false)

const form = ref<CheckinLuckBinding>(blankForm())

function blankForm(): CheckinLuckBinding {
  return {
    userId: undefined as unknown as number,
    tierValue: 6,
    tierName: '大吉',
    tierColor: '#e6a23c',
    tierDesc: '',
    mode: 'PERMANENT',
    targetDate: '',
    enabled: true,
    remark: '',
  }
}

/** 是否使用自定义档位（值 >= 100） */
const customMode = ref(false)

function openCreate() {
  editingId.value = null
  form.value = blankForm()
  customMode.value = false
  dialogVisible.value = true
}

function openEdit(row: CheckinLuckBinding) {
  editingId.value = row.id ?? null
  form.value = {
    userId: row.userId,
    tierValue: row.tierValue,
    tierName: row.tierName,
    tierColor: row.tierColor || '',
    tierDesc: row.tierDesc || '',
    mode: row.mode,
    targetDate: row.targetDate || '',
    enabled: row.enabled !== false,
    remark: row.remark || '',
  }
  customMode.value = (row.tierValue ?? 0) >= 100
  dialogVisible.value = true
}

function pickBuiltin(t: { value: number; name: string; color: string }) {
  customMode.value = false
  form.value.tierValue = t.value
  form.value.tierName = t.name
  form.value.tierColor = t.color
}

function enableCustom() {
  customMode.value = true
  form.value.tierValue = 100
  form.value.tierName = ''
  form.value.tierColor = '#c0392b'
}

async function submit() {
  if (!form.value.userId) {
    ElMessage.warning('请填写目标用户 ID')
    return
  }
  if (!form.value.tierName?.trim()) {
    ElMessage.warning('请填写运势名称')
    return
  }
  if (form.value.mode === 'ONCE' && !form.value.targetDate) {
    ElMessage.warning('一次性绑定必须选择日期')
    return
  }
  submitting.value = true
  try {
    const payload: CheckinLuckBinding = {
      ...form.value,
      tierValue: customMode.value ? 100 : form.value.tierValue,
      targetDate: form.value.mode === 'ONCE' ? form.value.targetDate : undefined,
    }
    if (editingId.value) {
      await updateLuckBinding(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      await createLuckBinding(payload)
      ElMessage.success('已新增')
    }
    dialogVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '保存失败')
  } finally {
    submitting.value = false
  }
}

async function removeRow(row: CheckinLuckBinding) {
  if (!row.id) return
  try {
    await ElMessageBox.confirm(`确定删除「用户 ${row.userId} · ${row.tierName}」这条绑定吗？`, '删除确认', {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteLuckBinding(row.id)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '删除失败')
  }
}

function modeLabel(m: string) {
  return m === 'ONCE' ? '一次性' : '永久'
}

onMounted(load)

/* ---------------- 账号代登 ---------------- */
const impUserId = ref<number | undefined>(undefined)
const impSubmitting = ref(false)
const impSearching = ref(false)
const impUsers = ref<AdminUserVO[]>([])
let impSearchRequest = 0

function impersonationLabel(user: AdminUserVO) {
  const name = user.realname ? `${user.realname} · @${user.username}` : `@${user.username}`
  return `${name}（ID ${user.id}）`
}

async function searchImpersonationUsers(value: string) {
  const request = ++impSearchRequest
  const keyword = value.trim()
  impUsers.value = []
  impSearching.value = !!keyword
  if (!keyword) return
  try {
    const result = await listUsers({ keyword, page: 1, size: 30 })
    if (request !== impSearchRequest) return
    impUsers.value = result.items.filter((user) => !user.isOwner && !user.isSystem && (user.status ?? 0) === 0)
    const exact = impUsers.value.findIndex((user) => String(user.id) === keyword || user.username.toLowerCase() === keyword.toLowerCase())
    if (exact > 0) impUsers.value.unshift(...impUsers.value.splice(exact, 1))
  } catch {
    // 请求层展示错误，保留搜索入口以便重试。
  } finally {
    if (request === impSearchRequest) impSearching.value = false
  }
}

async function doImpersonate() {
  const target = impUsers.value.find((user) => user.id === impUserId.value)
  if (!target || impSubmitting.value) {
    ElMessage.warning('请先选择目标账号')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确定以 ${impersonationLabel(target)} 的身份浏览吗？本次操作会写入审计日志。`,
      '代登确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  impSubmitting.value = true
  try {
    const res = await userStore.impersonateUser(target.id)
    ElMessage.success(`已以 ${res.username} 身份登录`)
    // 跳首页，以目标身份浏览（顶部悬浮条可返回）
    window.location.href = '/dashboard'
  } catch (e) {
    ElMessage.error((e as Error)?.message || '代登失败')
  } finally {
    impSubmitting.value = false
  }
}

/* ---------------- 私信转发到 QQ ---------------- */
const pfEnabled = ref(false)
const pfUrl = ref('')
const pfToken = ref('')
const pfLoading = ref(false)
const pfSaving = ref(false)

async function loadPmForward() {
  pfLoading.value = true
  try {
    const m = await adminGetSettings()
    pfEnabled.value = (m['pmforward.enabled'] ?? 'false') === 'true'
    pfUrl.value = m['pmforward.url'] ?? ''
    pfToken.value = m['pmforward.token'] ?? ''
  } catch {
    /* 拦截器已提示 */
  } finally {
    pfLoading.value = false
  }
}

async function savePmForward() {
  pfSaving.value = true
  try {
    await adminUpdateSettings({
      'pmforward.enabled': pfEnabled.value ? 'true' : 'false',
      'pmforward.url': pfUrl.value.trim(),
      'pmforward.token': pfToken.value.trim(),
    })
    ElMessage.success('已保存')
    await loadPmForward()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '保存失败')
  } finally {
    pfSaving.value = false
  }
}

/* ---------------- 邮件设置 / 健康告警（mail.* + alert.*） ---------------- */
const siteSettings = ref<Record<string, string>>({})
const osSettingsLoading = ref(false)

async function loadSiteSettings() {
  osSettingsLoading.value = true
  try {
    siteSettings.value = await adminGetSettings()
  } catch {
    /* 拦截器已提示 */
  } finally {
    osSettingsLoading.value = false
  }
}

onMounted(() => {
  loadPmForward()
  loadSiteSettings()
})
</script>

<template>
  <div v-if="isOwner" class="owner-settings">
    <div class="os-layout">
      <div class="os-main">
        <el-card shadow="never">
          <template #header>
            <div class="card-head">
              <span class="card-title">站长设置</span>
              <span class="card-desc">仅站点所有者可见 · 不入权限表 · 不进后台菜单</span>
            </div>
          </template>

          <!-- ============ 分区：签到运势 ============ -->
          <section id="sec-luck" class="os-section">
            <div class="section-head">
              <h3 class="section-title">签到运势</h3>
              <p class="section-sub">
                每个用户可绑定多条运势。签到时优先从当天启用的指定日期绑定中随机选一条。
                当天没有指定日期绑定时，从启用的永久绑定中随机选一条。没有有效绑定时，从内置 7 档中随机抽取。
              </p>
            </div>

            <div class="toolbar">
              <el-input
                v-model.number="filterUserId"
                placeholder="按用户 ID 筛选"
                clearable
                style="width: 180px"
                @keyup.enter="load"
              />
              <el-button @click="load">筛选</el-button>
              <el-button type="primary" @click="openCreate">新增绑定</el-button>
            </div>

            <el-table v-loading="loading" :data="rows" border stripe style="width: 100%">
              <el-table-column prop="userId" label="用户 ID" width="90" />
              <el-table-column prop="username" label="用户名" width="120">
                <template #default="{ row }">
                  <span><UserName :user-id="row.userId" :name="row.username || '—'" plain /></span>
                </template>
              </el-table-column>
              <el-table-column label="运势" min-width="140">
                <template #default="{ row }">
                  <span class="luck-dot" :style="{ background: row.tierColor || '#999' }" />
                  <span class="luck-name">{{ row.tierName }}</span>
                  <span class="luck-val">(#{{ row.tierValue }})</span>
                </template>
              </el-table-column>
              <el-table-column label="模式" width="90">
                <template #default="{ row }">{{ modeLabel(row.mode) }}</template>
              </el-table-column>
              <el-table-column label="生效日期" width="120">
                <template #default="{ row }">{{ row.targetDate || '—' }}</template>
              </el-table-column>
              <el-table-column label="启用" width="80">
                <template #default="{ row }">
                  <el-tag v-if="row.enabled !== false" type="success" size="small">启用</el-tag>
                  <el-tag v-else type="info" size="small">停用</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="remark" label="备注" min-width="120" show-overflow-tooltip />
              <!-- @vue-generic {CheckinLuckBinding} -->
              <el-table-column label="操作" width="140" fixed="right">
                <template #default="{ row }">
                  <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
                  <el-button link type="danger" @click="removeRow(row)">删除</el-button>
                </template>
              </el-table-column>
              <template #empty>
                <span class="table-empty">暂无绑定</span>
              </template>
            </el-table>
          </section>

          <!-- ============ 分区：账号代登 ============ -->
          <section id="sec-impersonate" class="os-section">
            <div class="section-head">
              <h3 class="section-title">账号代登</h3>
              <p class="section-sub">
                按实名、用户名或用户 ID 搜索，选中账号后可代登浏览（仅站点所有者可用）。
                代登期间页面顶部会显示醒目悬浮条，可一键返回站长账号。
                <b>不可代登站点所有者/系统账号；每次代登均写入审计日志。</b>
              </p>
            </div>
            <div class="toolbar">
              <el-select
                v-model="impUserId"
                aria-label="搜索代登账号"
                placeholder="输入实名、用户名或 ID"
                filterable
                remote
                clearable
                :remote-method="searchImpersonationUsers"
                :loading="impSearching"
                :disabled="impSubmitting"
                no-data-text="没有匹配的可代登账号"
                style="width: min(360px, 100%)"
              >
                <el-option
                  v-for="user in impUsers"
                  :key="user.id"
                  :label="impersonationLabel(user)"
                  :value="user.id"
                />
              </el-select>
              <el-button type="danger" :disabled="!impUserId || impSearching" :loading="impSubmitting" @click="doImpersonate">
                以此用户身份登录
              </el-button>
            </div>
          </section>

          <!-- ============ 分区：私信转发 ============ -->
          <section id="sec-pmforward" class="os-section" v-loading="pfLoading">
            <div class="section-head">
              <h3 class="section-title">私信转发（到 QQ）</h3>
              <p class="section-sub">
                开启后，任何人给<b>站长</b>发站内私信时，系统会把「发件人 + 正文」
                异步转发到下方配置的 OpenClaw 网关，由网关转发到站长的 QQ。
                转发失败不影响发信；私信内容仅作转发，不会被执行。
              </p>
            </div>
            <el-form label-width="140px" style="max-width: 640px">
              <el-form-item label="启用私信转发">
                <el-switch v-model="pfEnabled" active-text="开" inactive-text="关" />
              </el-form-item>
              <el-form-item label="网关端点 URL">
                <el-input
                  v-model="pfUrl"
                  placeholder="如 http://127.0.0.1:14613/hooks/agent"
                />
              </el-form-item>
              <el-form-item label="网关 Token">
                <el-input
                  v-model="pfToken"
                  type="password"
                  show-password
                  placeholder="留空或不改动则保留原值"
                />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" :loading="pfSaving" @click="savePmForward">保存</el-button>
              </el-form-item>
            </el-form>
          </section>

          <!-- ============ 分区：邮件设置 ============ -->
          <section id="sec-mail" class="os-section">
            <div class="section-head">
              <h3 class="section-title">邮件设置</h3>
              <p class="section-sub">
                站点发送通知邮件使用的 SMTP 配置；健康告警的邮件通道也复用这里的设置。
              </p>
            </div>
            <MailSettingsCard :settings="siteSettings" :loading="osSettingsLoading" />
          </section>

          <!-- ============ 分区：健康告警 ============ -->
          <section id="sec-alert" class="os-section">
            <div class="section-head">
              <h3 class="section-title">健康告警</h3>
              <p class="section-sub">
                网站每分钟自动探测，异常时通过邮件或微信通知站长；保存后下一次探测即生效。
              </p>
            </div>
            <AlertSettingsCard :settings="siteSettings" :loading="osSettingsLoading" />
          </section>

          <!-- ============ 分区：更新日志 ============ -->
          <section id="sec-changelog" class="os-section">
            <div class="section-head">
              <h3 class="section-title">更新日志</h3>
              <p class="section-sub">
                记录每次版本迭代的改动要点，站长可直接在此新增 / 编辑 / 删除。
              </p>
            </div>
            <ChangelogPanel />
          </section>
        </el-card>
      </div>

      <!-- 右侧 sticky 锚点导航 -->
      <nav class="os-nav" aria-label="站长设置分区导航">
        <div class="os-nav-title">目录</div>
        <ul class="os-nav-list">
          <li v-for="s in sections" :key="s.id">
            <a
              class="os-nav-link"
              :class="{ active: activeId === s.id }"
              href="javascript:void(0)"
              @click.prevent="scrollToSection(s.id)"
            >{{ s.label }}</a>
          </li>
        </ul>
      </nav>
    </div>

    <!-- 新增/编辑弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="editingId ? '编辑绑定' : '新增绑定'"
      width="520px"
      append-to-body
    >
      <el-form label-width="90px" label-position="left">
        <el-form-item label="用户 ID">
          <el-input v-model.number="form.userId" placeholder="目标用户 ID（必填）" />
        </el-form-item>

        <el-form-item label="模式">
          <el-radio-group v-model="form.mode">
            <el-radio value="PERMANENT">永久</el-radio>
            <el-radio value="ONCE">仅指定日期</el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item v-if="form.mode === 'ONCE'" label="日期">
          <el-date-picker
            v-model="form.targetDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择生效日期"
            style="width: 100%"
          />
        </el-form-item>

        <el-form-item label="运势">
          <div class="tier-grid">
            <button
              v-for="t in BUILTIN_TIERS"
              :key="t.value"
              type="button"
              class="tier-chip"
              :class="{ active: !customMode && form.tierValue === t.value }"
              :style="{ '--chip-color': t.color }"
              @click="pickBuiltin(t)"
            >{{ t.name }}</button>
            <button
              type="button"
              class="tier-chip tier-custom"
              :class="{ active: customMode }"
              @click="enableCustom"
            >自定义</button>
          </div>
        </el-form-item>

        <template v-if="customMode">
          <el-form-item label="名称">
            <el-input v-model="form.tierName" placeholder="自定义运势名称，如「天选之人」" />
          </el-form-item>
          <el-form-item label="颜色">
            <el-color-picker v-model="form.tierColor" />
            <span class="tier-preview" :style="{ color: form.tierColor || '#999' }">
              {{ form.tierName || '预览' }}
            </span>
          </el-form-item>
          <el-form-item label="文案">
            <el-input v-model="form.tierDesc" placeholder="运势描述（可选）" />
          </el-form-item>
        </template>

        <el-form-item label="启用">
          <el-switch v-model="form.enabled" />
        </el-form-item>

        <el-form-item label="备注">
          <el-input v-model="form.remark" placeholder="给自己看的备注（可选）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>

  <el-empty v-else description="无权访问" />
</template>

<style scoped>
.os-layout {
  display: flex;
  align-items: flex-start;
  gap: 28px;
}

.os-main {
  flex: 1 1 auto;
  min-width: 0;
  max-width: 1200px;
}

.owner-settings :deep([id^='sec-']) {
  scroll-margin-top: 24px;
}

/* ===== 右侧 sticky 锚点导航 ===== */
.os-nav {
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

.os-nav-title {
  padding: 0 8px 8px;
  margin-bottom: 6px;
  font-family: var(--oj-font-serif);
  font-size: 14px;
  font-weight: 700;
  color: var(--oj-text);
  border-bottom: 1px dashed var(--oj-border-dashed);
}

.os-nav-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.os-nav-link {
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

.os-nav-link:hover {
  color: var(--oj-accent);
  background: var(--oj-bg);
}

.os-nav-link.active {
  color: var(--oj-accent);
  font-weight: 600;
  border-left-color: var(--oj-accent);
  background: var(--oj-bg);
}

@media (max-width: 1100px) {
  .os-nav {
    display: none;
  }

  .os-main {
    flex: 1 1 auto;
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

.os-section + .os-section {
  margin-top: 32px;
}

.section-head {
  margin-bottom: 16px;
}

.section-title {
  margin: 0;
  font-family: var(--oj-font-serif);
  font-size: 17px;
  color: var(--oj-text);
}

.section-sub {
  margin: 8px 0 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--oj-text-muted);
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.luck-dot {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  margin-right: 6px;
  vertical-align: middle;
}

.luck-name {
  vertical-align: middle;
}

.luck-val {
  margin-left: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.table-empty {
  color: var(--oj-text-muted);
  font-size: 13px;
}

/* ===== 运势选择 chip ===== */
.tier-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.tier-chip {
  min-width: 54px;
  padding: 6px 10px;
  font-family: var(--oj-font-serif);
  font-size: 14px;
  color: var(--oj-text);
  background: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.tier-chip:hover {
  border-color: var(--chip-color, var(--oj-accent));
  color: var(--chip-color, var(--oj-accent));
}

.tier-chip.active {
  color: #fff;
  background: var(--chip-color, var(--oj-accent));
  border-color: var(--chip-color, var(--oj-accent));
  font-weight: 700;
}

.tier-custom {
  --chip-color: var(--oj-accent);
}

.tier-preview {
  margin-left: 12px;
  font-family: var(--oj-font-serif);
  font-size: 15px;
  font-weight: 700;
}
</style>
