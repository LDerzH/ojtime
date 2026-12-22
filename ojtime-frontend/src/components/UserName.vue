<script setup lang="ts">
import { computed, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ChatDotRound } from '@element-plus/icons-vue'
import BadgeIcon from '@/components/BadgeIcon.vue'
import RLink from '@/components/RLink.vue'
import { useBadgeStore } from '@/stores/badges'
import { useUserStore } from '@/stores/user'
import type { BadgeLiteVO } from '@/types/api'

/**
 * 用户名 + 佩戴徽章（名字后小圆角标签，展示徽章 display 文本，带 tooltip：徽章名 + 描述）。
 *
 * <p>用于讨论列表/帖子/回复、排行榜、以及任何需要展示作者的场合。
 * 徽章按 userId 批量缓存（{@link useBadgeStore}），列表内不会产生 N+1。</p>
 *
 * <p>渲染规则：以徽章 {@code display} 文本为主（为空回退徽章名）；若有图标则一并前置。</p>
 */
const props = withDefaults(
  defineProps<{
    userId?: number | null
    /** 展示名（真实姓名优先，调用方决定如何拼） */
    name?: string | null
    /** name 为空时的兜底文案 */
    fallback?: string
    /** 是否提供「发私信」快捷入口（不影响现有调用） */
    message?: boolean
    /** 是否被标记为 AI 作弊者：用户名显示为灰色 */
    flaggedCheater?: boolean
    /** 精简展示，隐藏徽章。 */
    plain?: boolean
    /** 外层已有交互时，由外层负责点击。 */
    noProfile?: boolean
    hideBadges?: boolean
  }>(),
  { fallback: '匿名', message: false, flaggedCheater: false },
)

const router = useRouter()
const userStore = useUserStore()

const canMessage = computed(
  () =>
    props.message &&
    !!props.userId &&
    props.userId !== userStore.userInfo?.id &&
    userStore.isLoggedIn,
)

function goMessage() {
  if (!props.userId) return
  router.push({ path: `/messages/${props.userId}`, query: { name: props.name || props.fallback } })
}

/** 是否可跳转个人主页（有 userId 即可） */
const canProfile = computed(() => Number.isSafeInteger(props.userId) && (props.userId ?? 0) > 0 && !props.noProfile)

const badgeStore = useBadgeStore()

const marked = computed(() => props.userId
  ? badgeStore.cheaters[props.userId] > Date.now()
  : props.flaggedCheater)
const badges = computed(() => marked.value || props.hideBadges || props.plain
  ? []
  : badgeStore.get(props.userId) ?? [])
const text = computed(() => (props.name || props.fallback) + (marked.value ? '（作弊者）' : ''))

/** 名字后展示的文本：徽章 display 优先，空则回退徽章名 */
function badgeLabel(b: BadgeLiteVO): string {
  const d = (b.display ?? '').trim()
  return d || b.name
}

/** tooltip：徽章名 + 描述 */
function badgeTip(b: BadgeLiteVO): string {
  return b.description ? `${b.name} · ${b.description}` : b.name
}

/** 名字旁小标签的自定义样式（阶段60；普通徽章无样式 → 沿用原样式） */
function badgeChipStyle(b: BadgeLiteVO): Record<string, string> {
  const s: Record<string, string> = {}
  if (b.bgColor) s.backgroundColor = b.bgColor
  if (b.textColor) {
    s.color = b.textColor
    s.borderColor = b.textColor
  }
  if (b.bold) s.fontWeight = '700'
  return s
}

watch(
  () => props.userId,
  (v) => badgeStore.ensure(v),
  { immediate: true },
)
</script>

<template>
  <span class="user-name">
    <RLink
      v-if="canProfile"
      :to="`/user/${userId}`"
      class="user-name-text linkable"
      :class="{ 'cheater': marked }"
      :title="`查看 ${text} 的主页`"
      stop
    >{{ text }}</RLink>
    <span v-else class="user-name-text" :class="{ 'cheater': marked }">{{ text }}</span>
    <span v-if="badges.length" class="user-name-badges">
      <el-tooltip v-for="b in badges" :key="b.key" :content="badgeTip(b)" placement="top">
        <span class="user-name-badge" :style="badgeChipStyle(b)">
          <BadgeIcon
            v-if="b.icon"
            :name="b.icon"
            :size="12"
            :text-color="b.textColor"
            :bold="b.bold"
            class="user-name-badge-icon"
          />
          <span class="user-name-badge-text">{{ badgeLabel(b) }}</span>
        </span>
      </el-tooltip>
    </span>
    <el-tooltip v-if="canMessage" content="发私信" placement="top">
      <span class="user-name-msg" role="button" @click.stop.prevent="goMessage">
        <el-icon><ChatDotRound /></el-icon>
      </span>
    </el-tooltip>
  </span>
</template>

<style scoped>
.user-name {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.user-name-text {
  white-space: nowrap;
}

.user-name-text.linkable {
  cursor: pointer;
  transition: color 0.15s;
}

.user-name-text.linkable:hover,
.user-name-text.linkable:focus-visible {
  color: var(--oj-accent);
  text-decoration: underline;
  text-underline-offset: 2px;
}

.user-name-badges {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  flex-wrap: wrap;
}

.user-name-badge {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 0 5px;
  border: 1px solid var(--oj-accent);
  border-radius: 999px;
  background-color: var(--el-color-primary-light-9);
  color: var(--oj-accent);
  font-size: 11px;
  line-height: 1.5;
  white-space: nowrap;
  cursor: default;
}

.user-name-badge-icon {
  font-size: 12px;
  line-height: 1;
}

.user-name-badge-text {
  line-height: 1.5;
}

.user-name-msg {
  display: inline-flex;
  align-items: center;
  color: var(--oj-text-muted);
  font-size: 13px;
  cursor: pointer;
  transition: color 0.15s;
}

.user-name-msg:hover {
  color: var(--oj-accent);
}

.user-name-text.cheater {
  color: var(--oj-text-muted) !important;
}
</style>
