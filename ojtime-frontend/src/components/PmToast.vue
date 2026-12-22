<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Bell } from '@element-plus/icons-vue'
import { formatUnread, usePmUnread } from '@/composables/usePmUnread'
import { useUserStore } from '@/stores/user'
import type { ThreadVO } from '@/types/api'

/**
 * 左下角「新消息」悬浮窗（类似 QQ/微信来消息提示）。
 *
 * - 数据源与顶栏同一份（usePmUnread → /api/messages/threads），有未读私信时出现；
 * - 展示最近一条未读的来源（发信人 + 内容摘要），点整卡跳到该会话；
 * - 右上角 × 关闭后，本批未读不再提示（签名一致即隐藏）；来新消息（未读变化）会再次出现；
 * - 非阻塞浮层，不使用 ElMessageBox；
 * - 正在私信页浏览时隐藏，避免打扰（左侧会话列表已有未读气泡）。
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const { unreadThreads, totalUnread, latestUnread } = usePmUnread()

/** 未读列表变化时的「签名」；用来判断是否有新未读，触发重新弹出 */
const signature = computed(() =>
  unreadThreads.value.map((t) => `${t.otherUserId}:${t.unread}:${t.lastAt}`).join('|'),
)

const onMessagesPage = computed(() => route.path.startsWith('/messages'))

/** 是否需要展示（有未读、已登录、不在私信页、本页还没自动隐藏） */
const eligible = computed(
  () =>
    userStore.isLoggedIn &&
    !!latestUnread.value &&
    !onMessagesPage.value,
)

/** 本次是否可见（自动消失后为 false） */
const visible = ref(false)
let hideTimer: number | undefined

/** 每次进页/刷新/出现新未读：显示并重新计时，停留 6 秒后自动隐藏 */
function showThenAutoHide() {
  if (!eligible.value) {
    visible.value = false
    return
  }
  visible.value = true
  if (hideTimer !== undefined) window.clearTimeout(hideTimer)
  hideTimer = window.setTimeout(() => {
    visible.value = false
    hideTimer = undefined
  }, 6000)
}

// 数据就绪 / 未读变化 / 路由变化 / 登录态变化 时触发
watch(eligible, (v) => {
  if (v) showThenAutoHide()
  else visible.value = false
}, { immediate: true })

watch(signature, () => {
  if (eligible.value) showThenAutoHide()
})

// 首次挂载后，若有未读立即弹一次（覆盖"刷新后重新出现"）
showThenAutoHide()

onBeforeUnmount(() => {
  if (hideTimer !== undefined) window.clearTimeout(hideTimer)
})

function close() {
  visible.value = false
  if (hideTimer !== undefined) {
    window.clearTimeout(hideTimer)
    hideTimer = undefined
  }
}

function open() {
  const t = latestUnread.value
  if (!t) return
  close()
  router.push(`/messages/${t.otherUserId}`)
}

function senderName(t: ThreadVO): string {
  return t.otherRealname || t.otherUsername
}

/** 内容摘要：图片/链接等 Markdown 语法简化，纯文本压缩后截断 */
function preview(raw: string): string {
  if (!raw) return ''
  let s = raw.trim()
  if (/^(!\[[^\]]*\]\([^)]*\)\s*)+$/.test(s)) return '[图片]'
  s = s.replace(/!\[[^\]]*\]\([^)]*\)/g, '[图片]')
  s = s.replace(/\[([^\]]*)\]\([^)]*\)/g, '$1')
  s = s.replace(/[*`_~]/g, '')
  s = s.replace(/\s+/g, ' ').trim()
  return s
}

const previewText = computed(() => {
  const t = latestUnread.value
  if (!t) return ''
  const txt = preview(t.lastContent)
  return txt.length > 60 ? `${txt.slice(0, 60)}…` : txt
})

/** 除最近一条外，还有多少个会话有未读 */
const otherThreads = computed(() => Math.max(0, unreadThreads.value.length - 1))
</script>

<template>
  <Transition name="pm-toast-slide">
    <div v-if="visible" class="pm-toast" role="button" tabindex="0" @click="open" @keydown.enter="open">
      <div class="pm-toast-head">
        <span class="pm-toast-title">
          <el-icon class="pm-toast-bell"><Bell /></el-icon>
          新消息
        </span>
        <span class="pm-toast-right">
          <span v-if="totalUnread > 0" class="pm-toast-count">{{ formatUnread(totalUnread) }}</span>
          <button class="pm-toast-close" type="button" title="关闭" @click.stop="close">×</button>
        </span>
      </div>
      <div v-if="latestUnread" class="pm-toast-body">
        <UserName :user-id="latestUnread.otherUserId" :name="senderName(latestUnread)" class="pm-toast-sender" plain no-profile />
        <span class="pm-toast-text">{{ previewText || '[消息]' }}</span>
      </div>
      <div v-if="otherThreads > 0" class="pm-toast-more">
        还有 {{ otherThreads }} 个会话未读，点击查看全部
      </div>
    </div>
  </Transition>
</template>

<style scoped>
.pm-toast {
  position: fixed;
  left: 20px;
  bottom: 20px;
  z-index: 2200;
  box-sizing: border-box;
  width: 300px;
  max-width: calc(100vw - 32px);
  padding: 10px 12px 12px;
  background-color: var(--oj-card-bg, var(--oj-bg));
  border: 1px solid var(--oj-border);
  border-left: 3px solid var(--oj-accent);
  border-radius: 6px;
  box-shadow: 0 6px 22px rgba(0, 0, 0, 0.18);
  cursor: pointer;
  transition: transform 0.15s ease, box-shadow 0.15s ease;
}

.pm-toast:hover {
  transform: translateY(-2px);
  box-shadow: 0 10px 28px rgba(0, 0, 0, 0.22);
}

.pm-toast-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}

.pm-toast-title {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 13px;
  font-weight: 600;
  color: var(--oj-accent);
}

.pm-toast-bell {
  font-size: 14px;
}

.pm-toast-right {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

/* 未读数角标：红底白字，与顶栏/会话列表一致 */
.pm-toast-count {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  font-size: 11px;
  font-weight: 700;
  line-height: 1;
  color: #fff;
  background-color: #f56c6c;
  border-radius: 999px;
}

.pm-toast-close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  padding: 0;
  font-size: 15px;
  line-height: 1;
  color: var(--oj-text-muted);
  background: transparent;
  border: none;
  border-radius: 4px;
  cursor: pointer;
}

.pm-toast-close:hover {
  color: var(--oj-text);
  background-color: var(--el-fill-color-light);
}

.pm-toast-body {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.pm-toast-sender {
  font-size: 13px;
  font-weight: 600;
  color: var(--oj-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pm-toast-sender :deep(.user-name-text) {
  overflow: hidden;
  text-overflow: ellipsis;
}

.pm-toast-text {
  font-size: 12.5px;
  line-height: 1.5;
  color: var(--oj-text-secondary);
  word-break: break-word;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.pm-toast-more {
  margin-top: 6px;
  padding-top: 6px;
  border-top: 1px dashed var(--oj-border-dashed, var(--oj-border));
  font-size: 12px;
  color: var(--oj-text-muted);
}

/* 滑入动画 */
.pm-toast-slide-enter-active,
.pm-toast-slide-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
}

.pm-toast-slide-enter-from,
.pm-toast-slide-leave-to {
  opacity: 0;
  transform: translateX(-24px);
}

@media (max-width: 600px) {
  .pm-toast {
    left: 12px;
    right: 12px;
    bottom: 12px;
    width: auto;
  }
}
</style>
