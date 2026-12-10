<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { Link as LinkIcon, Setting } from '@element-plus/icons-vue'
import { listLinks } from '@/api/link'
import type { FriendLinkVO } from '@/types/api'
import FriendLinkManageDialog from '@/components/admin/FriendLinkManageDialog.vue'
import { useUserStore } from '@/stores/user'

/**
 * 友链页（/links）—— 公开可读，入口在页脚「站内链接」行。
 *
 * 展示后端公开接口返回的已启用友链（sort asc、id asc），点开新窗口。
 * 阶段56：管理员（link.manage）可直接在页面弹出「友链管理」弹窗（原地）。
 */
const userStore = useUserStore()
const items = ref<FriendLinkVO[]>([])
const loading = ref(false)
const manageRef = ref<InstanceType<typeof FriendLinkManageDialog> | null>(null)

function openManage() {
  manageRef.value?.open()
}

/** 在 / 与 . 后插入零宽空格，让长 URL 在自然位置换行（避免孤立单字符） */
function breakUrl(u: string): string {
  return u.replace(/([/.])/g, '$1\u200B')
}

async function load() {
  loading.value = true
  try {
    items.value = await listLinks()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="links-page" v-loading="loading">
    <div class="page-head">
      <div class="head-row">
        <div>
          <div class="oj-eyebrow">community.links</div>
          <h1 class="page-title">友情链接</h1>
        </div>
        <el-button v-if="userStore.can('link.manage')" plain :icon="Setting" @click="openManage">
          管理友链
        </el-button>
      </div>
      <p class="page-sub">志同道合的伙伴站点，点开即新窗口跳转。</p>
    </div>

    <div v-if="items.length" class="grid">
      <a
        v-for="l in items"
        :key="l.id"
        :href="l.url"
        class="link-card"
        target="_blank"
        rel="noopener noreferrer"
      >
        <span class="link-icon">
          <el-icon><LinkIcon /></el-icon>
        </span>
        <span class="link-body">
          <span class="link-name">{{ l.name }}</span>
          <span v-if="l.description" class="link-desc">{{ l.description }}</span>
          <span class="link-url">{{ breakUrl(l.url) }}</span>
        </span>
      </a>
    </div>

    <el-empty v-else-if="!loading" description="暂无友链" />

    <FriendLinkManageDialog ref="manageRef" />
  </div>
</template>

<style scoped>
.links-page {
  min-height: 100%;
}

.page-head {
  margin-bottom: 24px;
}

.head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 14px;
  color: var(--oj-text-muted);
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 16px;
}

.link-card {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding: 20px 22px;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  text-decoration: none;
  transition: border-color 0.15s, transform 0.15s, box-shadow 0.15s;
}

.link-card:hover {
  border-color: var(--oj-accent);
  transform: translateY(-2px);
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.06);
}

.link-icon {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: 3px;
  border: 1px solid var(--oj-border);
  background-color: var(--el-color-primary-light-9);
  color: var(--oj-accent);
  font-size: 20px;
}

.link-body {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.link-name {
  font-family: var(--oj-font-serif);
  font-size: 17px;
  font-weight: 700;
  color: var(--oj-text);
}

.link-desc {
  margin-top: 6px;
  font-size: 13px;
  line-height: 1.5;
  color: var(--oj-text-secondary);
}

.link-url {
  margin-top: 8px;
  font-family: var(--oj-font-mono);
  font-size: 12px;
  color: var(--oj-text-muted);
  overflow-wrap: anywhere;
}

@media (max-width: 768px) {
  .grid {
    grid-template-columns: 1fr;
  }
}
</style>
