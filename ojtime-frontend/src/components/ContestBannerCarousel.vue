<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import type { ContestBannerVO } from '@/types/api'
import {
  bannerBackgroundLayered,
  bannerRuleText,
  bannerStatusText,
  bannerTimeRange,
} from '@/composables/useContestBanner'

/**
 * 比赛横幅轮播：比赛列表页顶部展示「未开始 / 进行中」的比赛。
 *
 * - 有 bannerUrl → 图片 + 底部遮罩（标题 / 时间）
 * - 无图片 → 预设深色渐变 + 大标题 + 状态标签
 * - 点击 → /contests/{id}
 */
const props = withDefaults(
  defineProps<{
    banners: ContestBannerVO[]
    height?: string
  }>(),
  { height: '200px' },
)

const router = useRouter()

const items = computed(() => props.banners ?? [])
/** 单条时静默展示（关掉自动轮播） */
const autoplay = computed(() => items.value.length > 1)

function go(b: ContestBannerVO) {
  router.push(`/contests/${b.id}`)
}
</script>

<template>
  <div v-if="items.length" class="contest-banner-carousel">
    <el-carousel
      :height="height"
      :interval="5000"
      :autoplay="autoplay"
      :arrow="items.length > 1 ? 'hover' : 'never'"
      :indicator-position="items.length > 1 ? 'outside' : 'none'"
      trigger="click"
    >
      <el-carousel-item v-for="b in items" :key="b.id">
        <div
          class="cb-slide"
          :class="{ 'cb-with-image': !!b.bannerUrl }"
          :style="b.bannerUrl ? undefined : { background: bannerBackgroundLayered(b.id) }"
          @click="go(b)"
        >
          <img v-if="b.bannerUrl" :src="b.bannerUrl" alt="" class="cb-blur" aria-hidden="true" />
          <img v-if="b.bannerUrl" :src="b.bannerUrl" :alt="b.title" class="cb-image" />
          <div class="cb-overlay">
            <div class="cb-top">
              <span
                class="cb-status"
                :class="b.status === 'running' ? 'cb-status-running' : 'cb-status-upcoming'"
              >
                <i v-if="b.status === 'running'" class="cb-dot" />
                {{ bannerStatusText(b.status) }}
              </span>
              <span v-if="b.rule" class="cb-rule">{{ bannerRuleText(b.rule) }}</span>
            </div>
            <div class="cb-bottom">
              <h2 class="cb-title">{{ b.title }}</h2>
              <div class="cb-meta">
                <span class="cb-time">{{ bannerTimeRange(b) }}</span>
                <span class="cb-sep">·</span>
                <span>{{ b.problemCount }} 题</span>
              </div>
            </div>
          </div>
        </div>
      </el-carousel-item>
    </el-carousel>
  </div>
</template>

<style scoped>
.contest-banner-carousel {
  margin-bottom: 16px;
}

.contest-banner-carousel :deep(.el-carousel__container) {
  border-radius: 12px;
  overflow: hidden;
}

.contest-banner-carousel :deep(.el-carousel__indicators--outside) {
  margin-top: 6px;
}

.cb-slide {
  position: relative;
  height: 100%;
  border-radius: 12px;
  overflow: hidden;
  cursor: pointer;
  display: flex;
  align-items: flex-end;
  color: #fff;
  transition: transform 0.25s ease, box-shadow 0.25s ease;
}

.cb-slide:hover {
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.22);
}

/* 与首页同一张横幅保持同样的呈现：整图不裁切，空出来的区域用同图模糊铺底 */
.cb-blur {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  transform: scale(1.1);
  filter: blur(20px) saturate(1.12) brightness(0.92);
  pointer-events: none;
}

.cb-image {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: contain;
  display: block;
}

.cb-overlay {
  position: relative;
  z-index: 1;
  width: 100%;
  height: 100%;
  padding: 16px 22px;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  background: linear-gradient(180deg, rgba(0, 0, 0, 0) 30%, rgba(0, 0, 0, 0.55) 100%);
}

/* 无图片时文字直接压在渐变上：遮罩只留极淡一层（防止极亮色底部发矫） */
.cb-slide:not(.cb-with-image) .cb-overlay {
  background: linear-gradient(180deg, rgba(0, 0, 0, 0) 55%, rgba(0, 0, 0, 0.12) 100%);
}

.cb-top {
  display: flex;
  align-items: center;
  gap: 8px;
}

.cb-status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  padding: 3px 10px;
  border-radius: 999px;
  color: #fff;
  backdrop-filter: blur(4px);
}

.cb-status-upcoming {
  background: rgba(250, 140, 22, 0.9);
}

.cb-status-running {
  background: rgba(22, 163, 74, 0.9);
}

.cb-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #fff;
  animation: cb-pulse 1.6s ease-in-out infinite;
}

@keyframes cb-pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.35;
    transform: scale(0.75);
  }
}

.cb-rule {
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.18);
  backdrop-filter: blur(4px);
}

.cb-bottom {
  min-width: 0;
}

.cb-title {
  margin: 0 0 6px;
  font-size: 26px;
  line-height: 1.25;
  font-weight: 700;
  text-shadow: 0 2px 8px rgba(0, 0, 0, 0.45);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cb-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  opacity: 0.92;
  text-shadow: 0 1px 4px rgba(0, 0, 0, 0.45);
}

.cb-sep {
  opacity: 0.6;
}

@media (max-width: 640px) {
  .cb-title {
    font-size: 19px;
  }
  .cb-meta {
    font-size: 12px;
    flex-wrap: wrap;
  }
}
</style>
