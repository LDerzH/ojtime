<script setup lang="ts">
import { useRoute } from 'vue-router'
import { useSettingsStore } from '@/stores/settings'

/**
 * 全站页脚（自 Layout.vue 抽出）：站名 + 说明、站内链接行、版权 + 附加文案 + 备案。
 *
 * 行为与拆分前一致：随内容滚动；内容不足一页时仍贴在最底部。
 */
const route = useRoute()
const settingsStore = useSettingsStore()

/** 页脚 © 年份（当前年） */
const currentYear = new Date().getFullYear()

interface NavItem {
  path: string
  label: string
}

// 页脚站内链接行
const footerLinks: NavItem[] = [
  { path: '/records', label: '我的提交' },
  { path: '/solutions', label: '题解' },
  { path: '/status', label: '状态' },
  { path: '/links', label: '友链' },
]

/** 页脚站内链接当前项高亮（按一级路径匹配，兼容 /records/:id 等子路径） */
function isFooterActive(path: string): boolean {
  return `/${route.path.split('/')[1] ?? ''}` === path
}
</script>

<template>
  <!-- 全站页脚：随内容滚动；内容不足一页时仍贴在最底部 -->
  <footer class="oj-footer">
    <div class="oj-footer-inner">
      <!-- 左：站名 + 说明 -->
      <div class="oj-footer-brand">
        <span class="oj-footer-name">{{ settingsStore.siteName }}</span>
        <span v-if="settingsStore.footerTagline" class="oj-footer-tagline">
          {{ settingsStore.footerTagline }}
        </span>
      </div>

      <!-- 中：站内链接行（hover 品牌色、当前项高亮） -->
      <nav class="oj-footer-links">
        <template v-for="(item, idx) in footerLinks" :key="item.path">
          <span v-if="idx > 0" class="oj-footer-links-sep">·</span>
          <router-link
            :to="item.path"
            class="oj-footer-links-a"
            :class="{ 'is-active': isFooterActive(item.path) }"
          >
            {{ item.label }}
          </router-link>
        </template>
      </nav>

      <!-- 右：版权 + 版本 -->
      <div class="oj-footer-copy">
        <span>© {{ currentYear }} {{ settingsStore.siteName }}</span>
        <span class="oj-footer-sep">·</span>
        <span class="oj-footer-version">v{{ settingsStore.siteVersion }}</span>
        <template v-if="settingsStore.footerText">
          <span class="oj-footer-sep">·</span>
          <span class="oj-footer-extra">{{ settingsStore.footerText }}</span>
        </template>
      </div>
    </div>

    <!-- 备案行：单独一行、居中、更小更淡 -->
    <div v-if="settingsStore.footerIcp || settingsStore.footerGongan" class="oj-footer-beian">
      <a
        v-if="settingsStore.footerIcp"
        href="https://beian.miit.gov.cn/"
        target="_blank"
        rel="noopener noreferrer"
        class="oj-footer-icp-link"
      >{{ settingsStore.footerIcp }}</a>
      <span
        v-if="settingsStore.footerIcp && settingsStore.footerGongan"
        class="oj-footer-icp-sep"
      >·</span>
      <a
        v-if="settingsStore.footerGongan"
        href="https://beian.mps.gov.cn/"
        target="_blank"
        rel="noopener noreferrer"
        class="oj-footer-icp-link oj-footer-gongan-link"
      ><img src="/beian.png" alt="" class="oj-footer-beian-ico" />{{ settingsStore.footerGongan }}</a>
    </div>
  </footer>
</template>

<style scoped>
/* ===== 页脚 ===== */
.oj-footer {
  flex-shrink: 0;
  background-color: var(--oj-bg);
  /* 顶部一条更淡的纸张分隔线（不支持 color-mix 时回退 --oj-border） */
  border-top: 1px solid var(--oj-border);
  border-top: 1px solid color-mix(in srgb, var(--oj-border) 55%, transparent);
}

.oj-footer-inner {
  max-width: 1280px;
  box-sizing: border-box;
  margin: 0 auto;
  padding: 14px 48px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px 24px;
  flex-wrap: wrap;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--oj-text-muted);
}

/* 备案行：整行居中、更小更淡 */
.oj-footer-beian {
  display: flex;
  justify-content: center;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 8px;
  max-width: 1280px;
  box-sizing: border-box;
  margin: 0 auto;
  padding: 0 48px 14px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--oj-text-muted);
}

/* 左：站名（衬线，稍重）+ 说明小字 */
.oj-footer-brand {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: nowrap;
  white-space: nowrap;
  min-width: 0;
}

.oj-footer-name {
  font-family: var(--oj-font-serif);
  font-size: 15px;
  font-weight: 700;
  letter-spacing: 0.6px;
  color: var(--oj-text-secondary);
}

.oj-footer-tagline {
  font-size: 12.5px;
  color: var(--oj-text-muted);
}

/* 中：站内链接行（hover 品牌色，当前项高亮） */
.oj-footer-links {
  display: flex;
  align-items: center;
  flex-wrap: nowrap;
  white-space: nowrap;
  gap: 2px 8px;
  font-size: 12.5px;
}

.oj-footer-links-sep {
  color: var(--oj-border-strong);
  user-select: none;
}

.oj-footer-links-a {
  color: var(--oj-text-muted);
  text-decoration: none;
  transition: color 0.15s;
}

.oj-footer-links-a:hover {
  color: var(--oj-accent);
}

.oj-footer-links-a.is-active {
  color: var(--oj-accent);
  font-weight: 600;
}

/* 右：版权 + 版本 + 附加文案 */
.oj-footer-copy {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  white-space: nowrap;
  font-size: 12.5px;
}

.oj-footer-sep {
  color: var(--oj-border-strong);
}

.oj-footer-extra {
  color: var(--oj-text-muted);
}

.oj-footer-icp-sep {
  color: var(--oj-border-strong);
}

.oj-footer-icp-link {
  color: var(--oj-text-muted);
  opacity: 0.85;
  text-decoration: none;
  transition: color 0.15s, opacity 0.15s;
}

/* 公安备案：图标 + 文字水平居中对齐 */
.oj-footer-gongan-link {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}

.oj-footer-beian-ico {
  width: 14px;
  height: 14px;
  display: inline-block;
  vertical-align: middle;
  flex-shrink: 0;
}

.oj-footer-icp-link:hover {
  color: var(--oj-accent);
  opacity: 1;
}

@media (max-width: 768px) {
  .oj-footer-inner {
    padding: 12px 16px;
    gap: 8px 14px;
    font-size: 11.5px;
    justify-content: center;
  }
  .oj-footer-brand {
    flex-wrap: wrap;
    justify-content: center;
  }
  .oj-footer-tagline {
    display: none;
  }
  /* 窄屏放不下站内链接行，隐藏之（入口页脚另可点） */
  .oj-footer-links {
    display: none;
  }
  .oj-footer-beian {
    padding: 0 16px 12px;
    font-size: 11px;
  }
}
</style>
