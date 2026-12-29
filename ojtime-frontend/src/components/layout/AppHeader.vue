<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, defineAsyncComponent, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import {
  ArrowDown,
  Calendar,
  ChatDotRound,
  Checked,
  CopyDocument,
  Edit,
  FolderOpened,
  Lock,
  Menu,
  Moon,
  Setting,
  Star,
  Sunny,
  SwitchButton,
  User,
} from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { useThemeStore } from '@/stores/theme'
import { useSettingsStore } from '@/stores/settings'
import { useFeaturesStore } from '@/stores/features'
import UserAvatar from '@/components/UserAvatar.vue'
import UserRenameDialog from '@/components/UserRenameDialog.vue'
import RLink from '@/components/RLink.vue'
import { changePassword } from '@/api/auth'
import { getCoinMe } from '@/api/coin'
import { getMyLeaderStatus, getMyLedClazzGroups } from '@/api/clazz'
import type { LedClazzGroup } from '@/api/clazz'
import { subscribeLive } from '@/composables/liveUpdates'
import { formatUnread, usePmUnread } from '@/composables/usePmUnread'
import { activeContestNavKind } from '@/composables/useContestNavKind'

const ClazzLedGroupsDialog = defineAsyncComponent(() => import('@/components/ClazzLedGroupsDialog.vue'))
const LeaveCenterDialog = defineAsyncComponent(() => import('@/components/LeaveCenterDialog.vue'))

/**
 * 全站顶部导航条（自 Layout.vue 抽出）：品牌 logo、横向导航、主题切换、哇点、
 * 用户下拉（个人主页 / 消息中心 / 修改密码 / 退出登录），以及未读私信红点轮询。
 *
 * 行为与拆分前一致：未读红点进入即拉一次、之后每 30s 轮询，路由切换时刷新。
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const themeStore = useThemeStore()
const settingsStore = useSettingsStore()
const featuresStore = useFeaturesStore()

const ledGroups = ref<LedClazzGroup[]>([])
const ledGroupsOpen = ref(false)
const ledGroupsLoading = ref(false)
const ledGroupsFailed = ref(false)
const ledGroupsOwner = ref<number | null>(null)
const showLedGroups = computed(() =>
  userStore.isLoggedIn && ledGroupsOwner.value !== null && ledGroupsOwner.value === userStore.userInfo?.id,
)

const activeUserId = computed(() => userStore.isLoggedIn ? userStore.userInfo?.id : undefined)
let statusRequest = 0
let rosterRequest = 0

function clearLedGroups() {
  rosterRequest++
  ledGroupsOwner.value = null
  ledGroupsOpen.value = false
  ledGroups.value = []
  ledGroupsLoading.value = false
}

async function refreshLeaderStatus() {
  const request = ++statusRequest
  const userId = activeUserId.value
  if (userId == null || document.hidden) return
  let leads = false
  try {
    leads = await getMyLeaderStatus()
  } catch {
    // 下次返回页面时重新检查。
  }
  if (request !== statusRequest || activeUserId.value !== userId) return
  if (leads) ledGroupsOwner.value = userId
  else clearLedGroups()
}

watch(activeUserId, () => {
  clearLedGroups()
  void refreshLeaderStatus()
}, { immediate: true })

onMounted(() => {
  window.addEventListener('focus', refreshLeaderStatus)
  document.addEventListener('visibilitychange', refreshLeaderStatus)
})
onUnmounted(() => {
  statusRequest++
  rosterRequest++
  window.removeEventListener('focus', refreshLeaderStatus)
  document.removeEventListener('visibilitychange', refreshLeaderStatus)
})

async function openLedGroups() {
  if (!showLedGroups.value) return
  const userId = ledGroupsOwner.value
  menuOpen.value = false
  ledGroupsOpen.value = true
  if (ledGroupsLoading.value) return
  const request = ++rosterRequest
  ledGroupsLoading.value = true
  ledGroupsFailed.value = false
  ledGroups.value = []
  try {
    const groups = await getMyLedClazzGroups()
    if (request !== rosterRequest || activeUserId.value !== userId) return
    ledGroups.value = groups
    if (!groups.length) clearLedGroups()
  } catch {
    if (request === rosterRequest && activeUserId.value === userId) ledGroupsFailed.value = true
  } finally {
    if (request === rosterRequest && activeUserId.value === userId) ledGroupsLoading.value = false
  }
}

function updateLedGroup(updated: LedClazzGroup) {
  ledGroups.value = ledGroups.value.map(group => group.id === updated.id ? updated : group)
}

// 顶部横向导航项
interface NavItem {
  path: string
  label: string
  /** 需要的权限点（不填则所有登录用户可见；传数组命中任一即可） */
  perm?: string | string[]
  /** 仅登录用户可见（未登录隐藏） */
  loginOnly?: boolean
  /** 仅对该教师/管理生效的入口：隐藏给教师/管理（如学生入口） */
  hideForStaff?: boolean
}

// 顶部导航项（「我的提交」「题解」已下沉到页脚站内链接行）
const navItems: NavItem[] = [
  { path: '/dashboard', label: '首页' },
  { path: '/problems', label: '题库' },
  { path: '/training', label: '题单' },
  { path: '/specialty-training', label: '训练', loginOnly: true },
  // 测试站专用：个人训练导航开启（生产站仍保持隐藏）
  // 2026-12-01 站长要求先不暴露个人训练：入口注释（/journey 路由保留，直连可访问）
  // { path: '/journey', label: '个人训练', loginOnly: true },
  // 2026-11-11 旧训练系统软下线（个性化学习规划替代）：移除「训练」「我的训练」入口，路由同步摘除
  { path: '/homework', label: '作业' },
  { path: '/contests', label: '比赛' },
  { path: '/ranking', label: '排行榜' },
  { path: '/ladder', label: '对战' },
  { path: '/announcements', label: '公告' },
  { path: '/discussions', label: '讨论' },
  // 2026-11-18 plan 模块尚未上线（后端接口未部署齐），先摘除学生端导航入口，与旧线上对齐；
  // 后端 plan 模块部署完成后恢复此行。视图文件保留在 src/views/plan。
  // { path: '/plan/today', label: '我的训练', perm: 'plan.use', loginOnly: true },
]

// 窄屏汉堡抽屉（方案A，150）：内容必须覆盖桌面 .nav-center 的全部导航项，
// 因此与桌面共用同一份可见项计算结果，避免两处逻辑漂移、漏项。
const visibleNavItems = computed(() =>
  navItems.filter(
    (item) =>
      (item.path !== '/duels' || settingsStore.duelEnabled) &&
      (item.path !== '/specialty-training' || settingsStore.moduleEnabled('specialtyTraining.enabled')) &&
      (!item.perm || userStore.can(item.perm)) &&
      (!item.loginOnly || userStore.isLoggedIn) &&
      !(item.hideForStaff && userStore.isTeacherIdentity) &&
      (item.path !== '/specialty-training' || !userStore.isTeacherIdentity || userStore.can('training.create')),
  ).map(item => {
    if (item.path !== '/ladder') return item
    return userStore.isLoggedIn && settingsStore.duelEnabled && featuresStore.isEnabled('duel')
      ? { ...item, path: '/duels' }
      : { ...item, label: '天梯' }
  }),
)

function isNavActive(path: string) {
  if (path === '/duels') return activePath.value === '/duels' || activePath.value === '/ladder'
  if (path.startsWith('/plan/')) return activePath.value === '/plan'
  if (activePath.value === '/contests' && activeContestNavKind.value === 'homework') {
    return path === '/homework'
  }
  if (activePath.value === '/homework' && activeContestNavKind.value === 'contest') {
    return path === '/contests'
  }
  return activePath.value === path
}

// 汉堡菜单开合
const menuOpen = ref(false)
// 「我的请假」弹窗（学生端：按时间请假 + 查看/撤回自己的请假申请）
const leaveDialogOpen = ref(false)
function openRenameFromMenu() {
  menuOpen.value = false
  openRenameDialog()
}
function openPwdFromMenu() {
  menuOpen.value = false
  openPwdDialog()
}
function openLeaveFromMenu() {
  menuOpen.value = false
  leaveDialogOpen.value = true
}
function logoutFromMenu() {
  menuOpen.value = false
  handleLogout()
}

// 「管理」入口的显隐：只要有任意管理类权限点即显示（userStore.hasAnyManagement），
// 不再维护写死的管理权限点清单；具体管理页（题目/比赛/用户/角色…）由
// AdminHome 宫格与路由守卫按各自权限点控制。

// 当前是否在管理区
const inAdmin = computed(() => route.path.split('/')[1] === 'admin')

// 高亮当前一级菜单
const activePath = computed(() => {
  const seg = route.path.split('/')[1] ?? ''
  return `/${seg}`
})

watch(() => route.path, () => {
  if (activePath.value !== '/contests' && activePath.value !== '/homework') {
    activeContestNavKind.value = null
  }
})

const displayName = computed(
  () => userStore.displayName || userStore.userInfo?.username || '未登录',
)

/** 当前登录用户 id（个人主页入口） */
const myProfileId = computed(() => userStore.userInfo?.id)

/** 实名认证入口提示：非豁免且未通过时显示小圆点 */
const realnameUnfinished = computed(
  () => !userStore.isRealnameExempt && userStore.realnameStatus !== 2,
)

const coinBalance = ref<number | null>(null)

/**
 * 未读私信数（导航红点）。
 * 复用全局共享数据源（usePmUnread → /api/messages/threads），
 * 与左下角新消息悬浮窗（PmToast）同源，避免重复轮询。
 */
const { totalUnread, refresh: refreshUnread } = usePmUnread()

onMounted(async () => {
  // 146：拉取系统设置（公开接口），供游客态判断是否开放注册；幂等，失败静默
  settingsStore.load()
  // 153：拉取「我的可用功能」——顶栏哇点胶囊按班级商城开关显隐；幂等，失败静默（保留已知值）
  featuresStore.load()
  if (userStore.isLoggedIn && !userStore.userInfo) {
    try {
      await userStore.fetchMe()
    } catch {
      // 拉取失败不阻塞页面
    }
  }
  if (userStore.isLoggedIn) {
    try {
      coinBalance.value = (await getCoinMe()).balance
    } catch {
      // 拉取失败不阻塞页面
    }
    // 未读红点由 usePmUnread 共享数据。
  }
})

watch(() => userStore.isLoggedIn, (loggedIn, _, onCleanup) => {
  if (loggedIn) onCleanup(subscribeLive('settings', () => void settingsStore.refreshDuelAvailability()))
}, { immediate: true })

watch(() => route.path, (next, previous) => {
  if (next === '/messages' || previous === '/messages') void refreshUnread()
})

async function handleLogout() {
  try {
    await ElMessageBox.confirm('确定退出登录吗？', '提示', {
      confirmButtonText: '退出',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  userStore.logout()
  router.push('/login')
}

// ---------------------------------------------------------------------------
// 修改密码（顶部用户下拉菜单入口；自助改密）
// ---------------------------------------------------------------------------
const pwdDialogVisible = ref(false)
const pwdSaving = ref(false)
const pwdFormRef = ref<FormInstance>()
const pwdForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
})

const pwdRules: FormRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (_rule, value, callback) => {
        if (value !== pwdForm.newPassword) {
          callback(new Error('两次输入的新密码不一致'))
        } else {
          callback()
        }
      },
      trigger: 'blur',
    },
  ],
}

function openPwdDialog() {
  pwdForm.oldPassword = ''
  pwdForm.newPassword = ''
  pwdForm.confirmPassword = ''
  pwdFormRef.value?.clearValidate()
  pwdDialogVisible.value = true
}

async function submitPwd() {
  const form = pwdFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  pwdSaving.value = true
  try {
    await changePassword({
      oldPassword: pwdForm.oldPassword,
      newPassword: pwdForm.newPassword,
    })
    ElMessage.success('密码修改成功')
    pwdDialogVisible.value = false
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    pwdSaving.value = false
  }
}

// ---------------------------------------------------------------------------
// 修改用户名（顶部用户下拉菜单入口；自助改名，145）
// ---------------------------------------------------------------------------
const renameDialogRef = ref<InstanceType<typeof UserRenameDialog>>()

function openRenameDialog() {
  renameDialogRef.value?.open()
}

/** 改名成功：刷新顶栏哇点数（首次免费不扣，收费时余额减少） */
async function onRenamed() {
  try {
    coinBalance.value = (await getCoinMe()).balance
  } catch {
    // 拉取失败不阻塞
  }
}
</script>

<template>
  <!-- 顶部横向导航条 -->
  <header class="layout-nav">
    <div class="nav-inner">
      <div class="nav-left">
        <router-link to="/dashboard" class="nav-brand">
          <img
            :src="settingsStore.resolvedLogo(themeStore.isDark)"
            :alt="settingsStore.siteName"
            class="brand-img"
          />
        </router-link>
      </div>

      <nav class="nav-center">
        <router-link
          v-for="item in visibleNavItems"
          :key="item.path"
          :to="item.path"
          class="nav-link"
          :class="{ 'is-active': isNavActive(item.path) }"
        >
          {{ item.label }}
        </router-link>

        <button v-if="showLedGroups" type="button" class="nav-link group-nav-button" @click="openLedGroups">
          我的小组
        </button>

        <!-- 管理入口：只要有任意管理类权限点即显示（含自定义角色），点击进入管理控制台 -->
        <router-link
          v-if="userStore.hasAnyManagement"
          to="/admin"
          class="nav-link"
          :class="{ 'is-active': inAdmin }"
        >
          管理
        </router-link>
      </nav>

      <div class="nav-right">
        <el-tooltip
          :content="themeStore.isDark ? '切换到亮色主题' : '切换到暗色主题'"
          placement="bottom"
        >
          <button class="theme-toggle" type="button" @click="themeStore.toggle()">
            <el-icon v-if="themeStore.isDark"><Sunny /></el-icon>
            <el-icon v-else><Moon /></el-icon>
          </button>
        </el-tooltip>
        <router-link
          v-if="coinBalance !== null && featuresStore.shopEnabled"
          to="/coin"
          class="coin-badge"
        >
          <el-icon class="coin-badge-icon"><Star /></el-icon>
          哇点 <span class="oj-num coin-num">{{ coinBalance }}</span>
        </router-link>
        <!-- 146：游客态显示登录 / 注册入口（注册受 auth.allowRegister 开关控制） -->
        <template v-if="!userStore.isLoggedIn">
          <RLink to="/login" class="nav-login-btn el-button el-button--text">登录</RLink>
          <RLink
            v-if="settingsStore.allowRegister"
            :to="{ path: '/login', query: { tab: 'register' } }"
            class="nav-register-btn el-button el-button--primary"
          >
            注册
          </RLink>
        </template>
        <el-dropdown v-else trigger="hover" class="user-dropdown">
          <span class="username">
            <span class="user-avatar-wrap">
              <UserAvatar
                class="user-avatar"
                :avatar-url="userStore.userInfo?.avatarUrl"
                :name="userStore.displayName"
                :user-id="userStore.userInfo?.id"
                :size="26"
              />
              <!-- 未读私信气泡（红底白字，类似微信） -->
              <span v-if="totalUnread > 0" class="pm-unread-badge">
                {{ formatUnread(totalUnread) }}
              </span>
            </span>
            <span class="username-text"><UserName :user-id="userStore.userInfo?.id" :name="displayName" plain /></span>
            <el-icon class="user-caret"><ArrowDown /></el-icon>
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item>
                <RLink :to="`/user/${myProfileId}`" class="dd-link">
                  <el-icon class="dd-icon"><User /></el-icon>
                  我的主页
                </RLink>
              </el-dropdown-item>
              <el-dropdown-item>
                <RLink to="/messages" class="dd-link">
                  <el-icon class="dd-icon"><ChatDotRound /></el-icon>
                  消息中心
                </RLink>
              </el-dropdown-item>
              <el-dropdown-item>
                <RLink to="/settings/profile" class="dd-link">
                  <el-icon class="dd-icon"><Edit /></el-icon>
                  编辑资料
                </RLink>
              </el-dropdown-item>
              <el-dropdown-item>
                <RLink to="/my-files" class="dd-link">
                  <el-icon class="dd-icon"><FolderOpened /></el-icon>
                  我的文件
                </RLink>
              </el-dropdown-item>
              <el-dropdown-item>
                <RLink to="/paste" class="dd-link">
                  <el-icon class="dd-icon"><CopyDocument /></el-icon>
                  云剪贴板
                </RLink>
              </el-dropdown-item>
              <el-dropdown-item>
                <RLink to="/realname" class="dd-link">
                  <el-icon class="dd-icon"><Checked /></el-icon>
                  实名认证
                  <el-tag
                    v-if="realnameUnfinished"
                    size="small"
                    type="warning"
                    effect="plain"
                    class="rn-tag"
                  >
                    未完成
                  </el-tag>
                </RLink>
              </el-dropdown-item>
              <el-dropdown-item v-if="userStore.isTeacherIdentity">
                <RLink :to="{ name: 'clazz-attendance' }" class="dd-link">
                  <el-icon class="dd-icon"><Calendar /></el-icon>
                  班级签到
                </RLink>
              </el-dropdown-item>
              <el-dropdown-item v-if="!userStore.isTeacherIdentity" :icon="Calendar" @click="leaveDialogOpen = true">
                我的请假
              </el-dropdown-item>
              <el-dropdown-item v-if="userStore.userInfo?.isOwner === true">
                <RLink :to="{ name: 'admin-owner-settings' }" class="dd-link">
                  <el-icon class="dd-icon"><Setting /></el-icon>
                  站长设置
                </RLink>
              </el-dropdown-item>
              <el-dropdown-item :icon="Edit" divided @click="openRenameDialog">
                修改用户名
              </el-dropdown-item>
              <el-dropdown-item :icon="Lock" @click="openPwdDialog">
                修改密码
              </el-dropdown-item>
              <el-dropdown-item :icon="SwitchButton" @click="handleLogout">
                退出登录
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <!-- 150：窄屏汉堡菜单按钮（仅 ≤600px 可见，桌面 display:none） -->
        <button
          class="nav-hamburger"
          type="button"
          aria-label="打开菜单"
          @click="menuOpen = true"
        >
          <el-icon><Menu /></el-icon>
        </button>
      </div>
    </div>
  </header>

  <!-- 150：窄屏汉堡抽屉（方案A）——承载桌面 .nav-center 全部导航项 + 用户区入口 -->
  <el-drawer
    v-model="menuOpen"
    title="菜单"
    direction="rtl"
    size="280px"
    append-to-body
    class="nav-drawer"
  >
    <nav class="drawer-nav">
      <router-link
        v-for="item in visibleNavItems"
        :key="item.path"
        :to="item.path"
        class="drawer-link"
        :class="{ 'is-active': isNavActive(item.path) }"
        @click="menuOpen = false"
      >
        {{ item.label }}
      </router-link>
      <button v-if="showLedGroups" type="button" class="drawer-link group-nav-button" @click="openLedGroups">
        我的小组
      </button>
      <router-link
        v-if="userStore.hasAnyManagement"
        to="/admin"
        class="drawer-link"
        :class="{ 'is-active': inAdmin }"
        @click="menuOpen = false"
      >
        管理
      </router-link>
    </nav>

    <div class="drawer-divider"></div>

    <div class="drawer-user">
      <!-- 游客态：登录 / 注册 -->
      <template v-if="!userStore.isLoggedIn">
        <RLink to="/login" class="drawer-btn el-button el-button--default" @click="menuOpen = false">
          登录
        </RLink>
        <RLink
          v-if="settingsStore.allowRegister"
          :to="{ path: '/login', query: { tab: 'register' } }"
          class="drawer-btn el-button el-button--primary"
          @click="menuOpen = false"
        >
          注册
        </RLink>
      </template>
      <!-- 登录态：个人信息入口 + 账户操作 -->
      <template v-else>
        <RLink :to="`/user/${myProfileId}`" class="drawer-user-head" @click="menuOpen = false">
          <UserAvatar
            :avatar-url="userStore.userInfo?.avatarUrl"
            :name="displayName"
            :user-id="userStore.userInfo?.id"
            :size="32"
          />
          <span class="drawer-username"><UserName :user-id="userStore.userInfo?.id" :name="displayName" plain no-profile /></span>
        </RLink>
        <RLink to="/messages" class="drawer-link" @click="menuOpen = false">
          消息中心
          <span v-if="totalUnread > 0" class="drawer-count">{{ formatUnread(totalUnread) }}</span>
        </RLink>
        <RLink to="/settings/profile" class="drawer-link" @click="menuOpen = false">
          编辑资料
        </RLink>
        <RLink to="/my-files" class="drawer-link" @click="menuOpen = false">
          我的文件
        </RLink>
        <RLink to="/paste" class="drawer-link" @click="menuOpen = false">
          云剪贴板
        </RLink>
        <RLink to="/realname" class="drawer-link" @click="menuOpen = false">
          实名认证
          <el-tag v-if="realnameUnfinished" size="small" type="warning" effect="plain">
            未完成
          </el-tag>
        </RLink>
        <RLink
          v-if="userStore.isTeacherIdentity"
          :to="{ name: 'clazz-attendance' }"
          class="drawer-link"
          @click="menuOpen = false"
        >
          班级签到
        </RLink>
        <button v-if="!userStore.isTeacherIdentity" class="drawer-link" type="button" @click="openLeaveFromMenu">
          我的请假
        </button>
        <RLink
          v-if="featuresStore.shopEnabled"
          to="/coin"
          class="drawer-link"
          @click="menuOpen = false"
        >
          哇点中心
          <span v-if="coinBalance !== null" class="drawer-count">{{ coinBalance }}</span>
        </RLink>
        <RLink v-if="userStore.userInfo?.isOwner === true" :to="{ name: 'admin-owner-settings' }"
          class="drawer-link" @click="menuOpen = false">
          站长设置
        </RLink>
        <button class="drawer-link" type="button" @click="openRenameFromMenu">修改用户名</button>
        <button class="drawer-link" type="button" @click="openPwdFromMenu">修改密码</button>
        <button class="drawer-link drawer-logout" type="button" @click="logoutFromMenu">
          退出登录
        </button>
      </template>
    </div>
  </el-drawer>

  <!-- 修改密码 dialog -->
  <el-dialog
    v-model="pwdDialogVisible"
    title="修改密码"
    width="440px"
    append-to-body
    destroy-on-close
  >
    <el-form
      ref="pwdFormRef"
      :model="pwdForm"
      :rules="pwdRules"
      label-width="96px"
      @submit.prevent
    >
      <el-form-item label="原密码" prop="oldPassword">
        <el-input
          v-model="pwdForm.oldPassword"
          type="password"
          show-password
          autocomplete="current-password"
          placeholder="请输入原密码"
        />
      </el-form-item>
      <el-form-item label="新密码" prop="newPassword">
        <el-input
          v-model="pwdForm.newPassword"
          type="password"
          show-password
          autocomplete="new-password"
          placeholder="至少 6 位"
        />
      </el-form-item>
      <el-form-item label="确认新密码" prop="confirmPassword">
        <el-input
          v-model="pwdForm.confirmPassword"
          type="password"
          show-password
          autocomplete="new-password"
          placeholder="再次输入新密码"
          @keyup.enter="submitPwd"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="pwdDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="pwdSaving" @click="submitPwd">确定</el-button>
    </template>
  </el-dialog>


  <ClazzLedGroupsDialog v-if="ledGroupsOpen" :groups="ledGroups" :loading="ledGroupsLoading"
    :failed="ledGroupsFailed" @close="ledGroupsOpen = false" @retry="openLedGroups" @update="updateLedGroup" />

  <!-- 修改用户名 dialog（自助，145） -->
  <UserRenameDialog ref="renameDialogRef" @success="onRenamed" />

  <!-- 我的请假（学生端，头像下拉 / 移动端抽屉入口） -->
  <LeaveCenterDialog v-if="leaveDialogOpen" @close="leaveDialogOpen = false" />
</template>

<style scoped>
/* ===== 顶部导航条 ===== */
.layout-nav {
  flex-shrink: 0;
  background-color: var(--oj-nav-bg, var(--oj-sidebar-bg));
  border-bottom: 1px solid var(--oj-border);
}

.nav-inner {
  display: flex;
  align-items: center;
  gap: 40px;
  height: 64px;
  padding: 0 48px;
  max-width: 1440px;
  margin: 0 auto;
}

.nav-left {
  flex-shrink: 0;
}

.nav-brand {
  display: inline-flex;
  align-items: center;
  line-height: 1;
}

.brand-img {
  height: 40px;
  object-fit: contain;
}

.nav-center {
  flex: 1;
  display: flex;
  align-items: center;
  gap: 32px;
  /* 窄屏收缩：允许压缩到 0 并在内部横向滚动，避免撑破页面（149） */
  min-width: 0;
  overflow-x: auto;
  overflow-y: hidden;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.nav-center::-webkit-scrollbar {
  display: none;
}

.nav-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 15px;
  color: var(--oj-nav-text, var(--oj-sidebar-text));
  text-decoration: none;
  transition: color 0.15s;
  padding: 4px 0;
  border-bottom: 2px solid transparent;
}

.nav-link:hover {
  color: var(--oj-nav-text-hover, var(--oj-accent));
}

.nav-link.is-active {
  color: var(--oj-accent);
  font-weight: 600;
}

.group-nav-button {
  background: transparent;
  border: 0;
  font-family: inherit;
  cursor: pointer;
  text-align: start;
}

.nav-dropdown {
  outline: none;
}

.nav-msg-badge {
  display: inline-flex;
  align-items: center;
  line-height: 1;
}

.nav-msg-badge :deep(.el-badge__content) {
  top: 6px;
  right: 4px;
  font-size: 10px;
  height: 15px;
  line-height: 15px;
  padding: 0 4px;
}

.nav-right {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 14px;
}

.theme-toggle {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background: transparent;
  color: var(--oj-text-secondary);
  font-size: 16px;
  cursor: pointer;
  transition: color 0.15s, border-color 0.15s, background-color 0.15s;
}

.theme-toggle:hover {
  color: var(--oj-accent);
  border-color: var(--oj-accent);
  background-color: var(--el-color-primary-light-9);
}

/* 150：汉堡按钮——桌面隐藏，仅窄屏显示 */
.nav-hamburger {
  display: none;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background: transparent;
  color: var(--oj-text-secondary);
  font-size: 18px;
  cursor: pointer;
  transition: color 0.15s, border-color 0.15s;
}

.nav-hamburger:hover {
  color: var(--oj-accent);
  border-color: var(--oj-accent);
}

.username {
  color: var(--oj-nav-text, var(--oj-text-secondary));
  font-size: 14px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  outline: none;
}

.username-text {
  max-width: 140px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-avatar {
  vertical-align: middle;
}

/* 用户名/头像旁的未读私信气泡（红底白字，微信风） */
.user-avatar-wrap {
  position: relative;
  display: inline-flex;
  vertical-align: middle;
}

.pm-unread-badge {
  position: absolute;
  top: -6px;
  right: -8px;
  box-sizing: border-box;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  font-size: 10px;
  font-weight: 700;
  line-height: 1;
  color: #fff;
  background-color: #f56c6c;
  border: 1.5px solid var(--oj-nav-bg, var(--oj-sidebar-bg));
  border-radius: 999px;
  pointer-events: none;
}

.username:hover .pm-unread-badge {
  background-color: #e64a4a;
}

.username:hover {
  color: var(--oj-accent);
}

.user-caret {
  font-size: 12px;
}

.user-dropdown {
  outline: none;
}

/* 下拉菜单项内的 RLink：占满整项，图标+文字统一可点、可右键 */
.dd-link {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  color: inherit;
  font-size: inherit;
  text-decoration: none;
}

.dd-icon {
  font-size: 14px;
}

.dd-link .rn-tag {
  margin-left: 6px;
}

.rn-tag {
  margin-left: 6px;
}

.coin-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 10px;
  font-size: 13px;
  color: var(--oj-accent);
  background-color: var(--el-color-primary-light-9);
  border: 1px solid var(--oj-border);
  border-radius: 999px;
  text-decoration: none;
  transition: background-color 0.15s;
}

.coin-badge:hover {
  background-color: var(--el-color-primary-light-8);
}

.coin-badge-icon {
  font-size: 14px;
}

.coin-num {
  font-weight: 700;
}

@media (max-width: 768px) {
  .nav-inner {
    gap: 16px;
    padding: 0 20px;
  }
  .nav-center {
    gap: 16px;
  }
  .nav-link {
    font-size: 14px;
  }
}

/* 窄屏（≤600px）：顶栏恢复单行（150，方案A）——
   左：品牌 logo（缩小）；右：主题/用户区/登录注册 + 汉堡按钮；
   原 .nav-center 导航项全部收进汉堡抽屉。桌面（>600px）外观不变。 */
@media (max-width: 600px) {
  .nav-inner {
    flex-wrap: nowrap;
    height: 56px;
    min-height: 56px;
    gap: 8px;
    padding: 0 12px;
  }
  .nav-left {
    order: 1;
  }
  /* 导航项收入汉堡抽屉，顶栏不再展示 */
  .nav-center {
    display: none;
  }
  .nav-right {
    order: 2;
    margin-left: auto;
    gap: 8px;
  }
  .brand-img {
    height: 30px;
  }
  /* 窄屏精简：只留头像，隐藏用户名/下拉箭头/哇点胶囊，避免拥挤 */
  .username-text,
  .user-caret,
  .coin-badge {
    display: none;
  }
  .nav-hamburger {
    display: inline-flex;
  }
}

/* ===== 150：汉堡抽屉（方案A）========== */
.nav-drawer :deep(.el-drawer__body) {
  padding: 8px 0 16px;
}

.drawer-nav {
  display: flex;
  flex-direction: column;
}

.drawer-link {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
  padding: 11px 20px;
  font-size: 15px;
  font-family: inherit;
  color: var(--oj-nav-text, var(--oj-text-secondary));
  text-align: left;
  text-decoration: none;
  background: transparent;
  border: 0;
  cursor: pointer;
  transition: color 0.15s, background-color 0.15s;
}

.drawer-link:hover {
  color: var(--oj-accent);
  background-color: var(--el-color-primary-light-9);
}

.drawer-link.is-active {
  color: var(--oj-accent);
  font-weight: 600;
}

.drawer-divider {
  height: 1px;
  margin: 8px 0;
  background-color: var(--oj-border);
}

.drawer-user {
  display: flex;
  flex-direction: column;
}

.drawer-user-head {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 10px 20px;
  font-size: 15px;
  font-family: inherit;
  font-weight: 600;
  color: var(--oj-text);
  text-align: left;
  background: transparent;
  border: 0;
  cursor: pointer;
}

.drawer-username {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.drawer-count {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  font-size: 12px;
  color: #fff;
  background-color: var(--oj-accent);
  border-radius: 999px;
}

.drawer-btn {
  margin: 6px 20px;
}

.drawer-logout {
  color: var(--el-color-danger);
}

.drawer-logout:hover {
  color: var(--el-color-danger);
  background-color: var(--el-color-danger-light-9);
}
</style>
