<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import PageOutlet from '@/components/layout/PageOutlet.vue'
import { computed, defineAsyncComponent } from 'vue'
import { useRoute } from 'vue-router'
import { useUserStore } from '@/stores/user'
import AppHeader from '@/components/layout/AppHeader.vue'
import AppFooter from '@/components/layout/AppFooter.vue'
import AiWidget from '@/components/AiWidget.vue'
import AnnouncePopup from '@/components/AnnouncePopup.vue'
import PmToast from '@/components/PmToast.vue'
import { useDuelSession } from '@/composables/useDuelSession'
import ForceNoticePopup from '@/components/ForceNoticePopup.vue'
import AttendancePopup from '@/components/AttendancePopup.vue'

/**
 * 全站布局外壳：顶部导航条（AppHeader）+ 通栏内容区 + 全站页脚（AppFooter）+ 右下角 AI 悬浮气泡。
 *
 * 顶部导航与页脚已抽为子组件，本组件仅保留整体骨架与内容区容器；结构 / 样式 / 行为不变。
 */
const userStore = useUserStore()
const { queued, waitLabel, busy, updateQueue, canEnableNotifications, enableNotifications } = useDuelSession()
const route = useRoute()
const isAdmin = computed(() => route.path === '/admin' || route.path.startsWith('/admin/'))
const AdminNavigation = defineAsyncComponent(() => import('@/components/layout/AdminNavigation.vue'))

/** 退出代登：恢复站长身份并回到管理页。 */
async function backToOwner() {
  await userStore.stopImpersonate()
  window.location.href = '/admin/owner-settings'
}
</script>

<template>
  <div class="layout">
    <AppHeader />

    <div v-if="queued" class="contest-mode-bar duel-queue-bar">
      <span class="cm-dot" aria-hidden="true" />
      <span class="cm-text">正在匹配 · 已等待 <strong class="cm-no elapsed">{{ waitLabel }}</strong></span>
      <div class="queue-actions">
        <button v-if="canEnableNotifications" class="imp-back queue-notification" type="button" @click="enableNotifications">
          开启桌面提醒
        </button>
        <button class="imp-back queue-cancel" type="button" :disabled="busy" @click="updateQueue(false)">
          取消匹配
        </button>
      </div>
    </div>

    <!-- 站长代登状态悬浮条（仅代登期间显示，可一键退回站长账号） -->
    <div v-if="userStore.isImpersonating" class="impersonate-bar">
      <span class="imp-dot" />
      <span class="imp-text">
        正在以 <b><UserName :user-id="userStore.userInfo?.id" :name="userStore.userInfo?.username || '该用户'" plain /></b> 的身份浏览（站长代登）
      </span>
      <button class="imp-back" type="button" @click="backToOwner">
        返回站长账号
      </button>
    </div>

    <!-- 备赛模式常驻提醒条（学生处于备赛状态时显示） -->
    <div v-if="userStore.userInfo?.contestMode" class="contest-mode-bar">
      <span class="cm-dot" />
      <span class="cm-text">
        你当前处于<b>备赛模式</b>，你的备赛编号为 <b class="cm-no">{{ userStore.userInfo?.contestNo || '—' }}</b>：
        在题库做题时需按 <b>备赛编号/题目编号/题目编号.cpp</b> 提交文件夹，
        且代码开头必须用 <code>freopen</code> 将标准输入、标准输出重定向到本题编号对应的 <code>.in</code> / <code>.out</code>
        文件（文件名需与题目编号完全一致），否则判 0。
      </span>
    </div>

    <!-- 通栏内容区（两侧大留白） -->
    <main class="layout-main">
      <div class="content-wrapper" :class="{ 'admin-wrapper': isAdmin }">
        <AdminNavigation v-if="isAdmin" />
        <div :class="{ 'admin-page': isAdmin }">
          <AdminNavigation v-if="isAdmin" workspace-tabs />
          <PageOutlet :depth="1" />
        </div>
      </div>

      <AppFooter />
    </main>

    <!-- 右下角 AI 答疑悬浮气泡（所有登录页通用） -->
    <AiWidget v-if="userStore.isLoggedIn" />

    <!-- 左下角新私信悬浮提醒（登录用户，有未读时出现） -->
    <PmToast v-if="userStore.isLoggedIn" />

    <!-- 强制弹窗消息（不可关闭，必须点「我已知晓」） -->
    <ForceNoticePopup v-if="userStore.isLoggedIn" />

    <!-- 课堂签到强制弹窗（教师发起签到后出现，完成签到或签到结束才消失） -->
    <AttendancePopup v-if="userStore.isLoggedIn" />

    <!-- 公告进站弹窗（阶段176；仅登录用户，有未读待弹公告时弹出一次） -->
    <AnnouncePopup v-if="userStore.isLoggedIn" />
  </div>
</template>

<style scoped>
.layout {
  height: 100%;
  display: flex;
  flex-direction: column;
  background-color: var(--oj-bg);
}

/* ===== 站长代登悬浮条 ===== */
.impersonate-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 20px;
  font-size: 13px;
  color: #fff;
  background: linear-gradient(90deg, #c0392b, #e0603c);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.15);
}
.imp-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #ffe08a;
  box-shadow: 0 0 0 3px rgba(255, 224, 138, 0.3);
  flex-shrink: 0;
}
.imp-text {
  flex: 1;
  min-width: 0;
}
.imp-back {
  flex-shrink: 0;
  padding: 4px 14px;
  font-size: 13px;
  color: #c0392b;
  background: #fff;
  border: none;
  border-radius: 3px;
  cursor: pointer;
  font-weight: 600;
}
.imp-back:hover {
  background: #fff2ee;
}

/* ===== 备赛模式提醒条 ===== */
.contest-mode-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 20px;
  font-size: 13px;
  color: #fff;
  background: linear-gradient(90deg, #1f6feb, #3d8bfd);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.15);
}
.cm-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #b6dcff;
  box-shadow: 0 0 0 3px rgba(182, 220, 255, 0.3);
  flex-shrink: 0;
}
.cm-text {
  flex: 1;
  min-width: 0;
  line-height: 1.6;
}
.cm-text code {
  padding: 1px 5px;
  border-radius: 3px;
  background: rgba(255, 255, 255, 0.18);
  font-family: var(--oj-font-mono, ui-monospace, monospace);
  font-size: 12px;
}
.cm-no {
  padding: 1px 8px;
  border-radius: 3px;
  background: rgba(255, 255, 255, 0.25);
  font-family: var(--oj-font-mono, ui-monospace, monospace);
  letter-spacing: 1px;
}

.duel-queue-bar {
  flex-shrink: 0;
  flex-wrap: wrap;
  background: linear-gradient(90deg, #115e59, #0f766e);
}
.duel-queue-bar .cm-dot {
  background: #99f6e4;
  box-shadow: 0 0 0 3px rgba(153, 246, 228, 0.25);
}
.duel-queue-bar .cm-text { flex: 1 0 auto; }
.elapsed { font-variant-numeric: tabular-nums; }
.queue-actions { display: flex; flex-wrap: wrap; gap: 8px; }
.queue-cancel { color: #115e59; }
.queue-cancel:hover { background: #ccfbf1; }
.queue-cancel:disabled { opacity: .7; cursor: wait; }
.queue-notification { color: #fff; background: rgba(0, 0, 0, .2); }
.queue-notification:hover { background: rgba(0, 0, 0, .3); }

/* ===== 内容区 ===== */
.layout-main {
  flex: 1;
  overflow: auto;
  display: flex;
  flex-direction: column;
  background-color: var(--oj-bg);
}

.content-wrapper {
  flex: 1 0 auto;
  width: 100%;
  box-sizing: border-box;
  max-width: 1280px;
  margin: 0 auto;
  padding: 40px 48px 80px;
}

.admin-wrapper {
  display: grid;
  grid-template-columns: 188px minmax(0, 1fr);
  align-items: start;
  gap: clamp(16px, 2vw, 30px);
  max-width: 1540px;
  padding: 26px clamp(18px, 3vw, 42px) 60px;
}

.admin-page { min-width: 0; }
.admin-page :deep(.admin-object-link) { color: var(--el-color-primary); }
.admin-page :deep(.admin-object-link:hover) { text-decoration: underline; }
@media (max-width: 960px) {
  .admin-wrapper { grid-template-columns: minmax(0, 1fr); }
}

@media (max-width: 768px) {
  .content-wrapper {
    padding: 24px 20px 60px;
  }
}
</style>
