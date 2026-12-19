<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { listBanners } from '@/api/banner'
import { listContestBanners } from '@/api/contest'
import { useUserStore } from '@/stores/user'
import {
  bannerBackgroundLayered,
  bannerRuleText,
  bannerStatusText,
  bannerTimeRange,
} from '@/composables/useContestBanner'
import type { BannerVO, ContestBannerVO } from '@/types/api'

const router = useRouter()
const userStore = useUserStore()

const banners = ref<BannerVO[]>([])
/** 比赛横幅（未开始 / 进行中），排在运营横幅前面 */
const contestBanners = ref<ContestBannerVO[]>([])

async function loadBanners() {
  try {
    banners.value = await listBanners()
  } catch {
    // 横幅加载失败不影响首页其余内容
    banners.value = []
  }
}

async function loadContestBanners() {
  try {
    contestBanners.value = await listContestBanners()
  } catch {
    contestBanners.value = []
  }
}

/** 首页整体轮播是否展示：运营横幅或比赛横幅任一存在 */
const hasCarousel = computed(() => banners.value.length > 0 || contestBanners.value.length > 0)

/** 点击横幅：http(s) 外链新窗口打开，站内路径走 router */
function openBanner(b: BannerVO) {
  const url = (b.linkUrl || '').trim()
  if (!url) return
  if (/^https?:\/\//i.test(url)) {
    window.open(url, '_blank', 'noopener,noreferrer')
  } else {
    router.push(url)
  }
}

function go(to: string) {
  router.push(to)
}

onMounted(() => {
  void loadBanners()
  if (!userStore.isLoggedIn || userStore.can('contest.view')) void loadContestBanners()
})
</script>

<template>
  <section v-if="!userStore.isLoggedIn || hasCarousel" class="hero" :class="userStore.isLoggedIn ? 'compact' : 'oj-grid-bg'">
    <div v-if="!userStore.isLoggedIn" :inert="hasCarousel" :aria-hidden="hasCarousel"><slot /></div>
    <el-carousel
      :indicator-position="userStore.isLoggedIn && banners.length + contestBanners.length === 1 ? 'none' : undefined"
      v-if="hasCarousel"
      class="hero-carousel"
      :interval="5000"
      :arrow="'hover'"
      trigger="click"
      height="100%"
    >
      <el-carousel-item v-if="!userStore.isLoggedIn">
        <div class="hero-slide hero-slide-inner oj-grid-bg"><slot /></div>
      </el-carousel-item>

      <!-- 比赛横幅（未开始 / 进行中）：排在运营横幅前面 -->
      <el-carousel-item v-for="cb in contestBanners" :key="`contest-${cb.id}`">
        <div
          class="banner-slide contest-hero-slide"
          :class="{ 'ch-no-image': !cb.bannerUrl }"
          :style="cb.bannerUrl ? undefined : { background: bannerBackgroundLayered(cb.id) }"
          @click="go(`/contests/${cb.id}`)"
        >
          <img v-if="cb.bannerUrl" :src="cb.bannerUrl" :alt="cb.title" class="banner-image" />
          <div class="ch-overlay">
            <div class="ch-top">
              <span
                class="ch-status"
                :class="cb.status === 'running' ? 'ch-status-running' : 'ch-status-upcoming'"
              >
                <i v-if="cb.status === 'running'" class="ch-dot" />
                {{ bannerStatusText(cb.status) }}
              </span>
              <span v-if="cb.rule" class="ch-rule">{{ bannerRuleText(cb.rule) }}</span>
            </div>
            <div class="ch-bottom">
              <div class="ch-title">{{ cb.title }}</div>
              <div class="ch-meta">
                {{ bannerTimeRange(cb) }} · {{ cb.problemCount }} 题
              </div>
            </div>
          </div>
        </div>
      </el-carousel-item>

      <!-- 后续页：横幅图片 -->
      <el-carousel-item v-for="b in banners" :key="b.id">
        <div
          class="banner-slide"
          :class="{ 'banner-clickable': !!b.linkUrl }"
          @click="openBanner(b)"
        >
          <img :src="b.imageUrl" :alt="b.title" class="banner-image" />
          <div v-if="b.title" class="banner-caption">{{ b.title }}</div>
        </div>
      </el-carousel-item>
    </el-carousel>
  </section>
</template>

<style scoped>
/* ---- 合并轮播：Hero 与横幅共用同一片区域（Hero 常驻打底，轮播覆盖其上） ---- */
.hero-carousel {
  position: absolute;
  inset: 0;
  z-index: 2;
}

.hero-carousel .el-carousel__container {
  height: 100%;
}

.hero-carousel .el-carousel__arrow {
  z-index: 3;
}

/* 指示器（小白线）：Hero 页为浅底，需保证可见 */
.hero-carousel :deep(.el-carousel__indicators--inside .el-carousel__button) {
  width: 22px;
  height: 4px;
  border-radius: 2px;
  background-color: rgba(0, 0, 0, 0.25);
  opacity: 1;
}

.hero-carousel :deep(.el-carousel__indicator.is-active .el-carousel__button) {
  background-color: var(--oj-accent);
}

/* 第 1 页：Hero 内容（铺满、垂直居中，复用 hero-inner 排版） */
.hero-slide {
  position: relative;
  display: flex;
  align-items: center;
  width: 100%;
  height: 100%;
  overflow: hidden;
}

.hero-slide-inner {
  padding: 28px 40px;
  background-color: var(--oj-card-bg);
}

.banner-slide {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
}

.banner-clickable {
  cursor: pointer;
}

.banner-image {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.banner-caption {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 10px 16px;
  font-size: 14px;
  color: #fff;
  background: linear-gradient(to top, rgba(0, 0, 0, 0.55), rgba(0, 0, 0, 0));
}

/* ============ 首页比赛横幅轮播项（未开始 / 进行中） ============ */
.contest-hero-slide {
  cursor: pointer;
}

.ch-overlay {
  position: absolute;
  inset: 0;
  z-index: 1;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: 18px 28px;
  box-sizing: border-box;
  color: #fff;
  background: linear-gradient(180deg, rgba(0, 0, 0, 0) 30%, rgba(0, 0, 0, 0.55) 100%);
}

/* 无图（默认渐变横幅）：遮罩只留极淡一层，让渐变本色透出来 */
.contest-hero-slide.ch-no-image .ch-overlay {
  background: linear-gradient(180deg, rgba(0, 0, 0, 0) 55%, rgba(0, 0, 0, 0.12) 100%);
}

.ch-top {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ch-status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  padding: 3px 10px;
  border-radius: 999px;
  color: #fff;
}

.ch-status-upcoming {
  background: rgba(250, 140, 22, 0.9);
}

.ch-status-running {
  background: rgba(22, 163, 74, 0.9);
}

.ch-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #fff;
  animation: ch-pulse 1.6s ease-in-out infinite;
}

@keyframes ch-pulse {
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

.ch-rule {
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.18);
}

.ch-bottom {
  min-width: 0;
}

.ch-title {
  font-size: 30px;
  font-weight: 700;
  line-height: 1.25;
  text-shadow: 0 2px 8px rgba(0, 0, 0, 0.45);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ch-meta {
  margin-top: 6px;
  font-size: 14px;
  opacity: 0.92;
  text-shadow: 0 1px 4px rgba(0, 0, 0, 0.45);
}

@media (max-width: 640px) {
  .ch-title {
    font-size: 20px;
  }
  .ch-meta {
    font-size: 12px;
  }
}

/* ---------- Hero（大标题 + 横幅合并轮播区域） ---------- */
.hero {
  align-self: stretch;
  position: relative;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  padding: 28px 40px;
  overflow: hidden;
  /* 合并轮播区域固定高度，保证 Hero 与横幅等高 */
  min-height: 240px;
}

.hero:not(.compact)::after {
  content: '';
  position: absolute;
  right: 0;
  top: 0;
  width: min(200px, 50%);
  aspect-ratio: 1;
  border: 1px dashed var(--oj-border-dashed);
  border-width: 0 0 1px 1px;
  border-radius: 0 0 0 100%;
  opacity: 0.7;
  pointer-events: none;
}

.hero.compact { min-height: 180px; padding: 0; }
@media (max-width: 640px) {
  .hero:not(.compact), .hero-slide-inner { padding: 20px 16px; }
  .hero.compact { min-height: 158px; }
}
</style>
