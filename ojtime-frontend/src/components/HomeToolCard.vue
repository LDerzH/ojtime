<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { listTools, type SiteToolVO } from '@/api/tool'

/**
 * 首页右侧「工具」卡片。
 *
 * 内容来自后台「系统管理 → 工具管理」（site_tool 表），管理员可增删改。
 * 展示为两列方块网格：优先显示短名称，悬停显示完整名称 + 简介。
 */
const items = ref<SiteToolVO[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    items.value = await listTools()
  } catch {
    items.value = []
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <section v-if="items.length || loading" class="recent-card tool-card">
    <div class="section-head">
      <div>
        <div class="oj-eyebrow">tools.board</div>
        <h2 class="section-title">工具</h2>
      </div>
    </div>

    <div v-loading="loading" class="tool-grid">
      <a
        v-for="t in items"
        :key="t.id"
        class="tool-cell"
        :href="t.url"
        target="_blank"
        rel="noopener noreferrer"
        :title="t.description ? `${t.name} — ${t.description}` : t.name"
      >
        {{ t.shortName || t.name }}
      </a>
    </div>
  </section>
</template>

<style scoped>
.tool-card {
  min-width: 0;
}

.tool-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 6px;
  min-height: 30px;
}

.tool-cell {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 7px 4px;
  font-size: 12.5px;
  font-weight: 500;
  line-height: 1.2;
  color: var(--oj-text);
  text-align: center;
  text-decoration: none;
  background-color: var(--el-fill-color-blank, rgba(0, 0, 0, 0.02));
  border: 1px solid var(--oj-border);
  border-radius: 5px;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  transition: all 0.12s ease;
}

.tool-cell:hover {
  color: var(--oj-accent);
  border-color: var(--oj-accent);
  background-color: var(--el-fill-color-light);
}
</style>
