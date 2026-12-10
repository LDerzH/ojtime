<script setup lang="ts">
import { ref, computed } from 'vue'
import { Search } from '@element-plus/icons-vue'
import { featureModules, featureStats } from '@/constants/features'

/**
 * 功能总览面板（只读）。
 * 由「站长设置」内嵌使用；展示全站已实现的功能清单，按模块分组可折叠。
 * 数据来源：src/constants/features.ts（与《功能总览.md》文档同步维护）。
 */
const searchText = ref('')

const filteredModules = computed(() => {
  const kw = searchText.value.trim().toLowerCase()
  if (!kw) return featureModules

  return featureModules
    .map((m) => ({
      ...m,
      features: m.features.filter(
        (f) =>
          f.name.toLowerCase().includes(kw) ||
          f.desc.toLowerCase().includes(kw) ||
          f.roles.toLowerCase().includes(kw) ||
          (f.frontend || '').toLowerCase().includes(kw) ||
          (f.backend || '').toLowerCase().includes(kw) ||
          (f.related || '').toLowerCase().includes(kw),
      ),
    }))
    .filter((m) => m.features.length > 0)
})

const totalFiltered = computed(
  () => filteredModules.value.reduce((sum, m) => sum + m.features.length, 0),
)
</script>

<template>
  <div class="features-panel">
    <div class="panel-toolbar">
      <span class="panel-summary">
        共 {{ featureStats.moduleCount }} 个模块 · {{ featureStats.featureCount }} 项功能
      </span>
      <el-input
        v-model="searchText"
        placeholder="搜索功能名、描述、接口、表名..."
        clearable
        class="search-input"
      >
        <template #prefix>
          <el-icon><Search /></el-icon>
        </template>
      </el-input>
    </div>

    <!-- 统计卡片 -->
    <el-row :gutter="16" class="stats-row">
      <el-col :span="6">
        <el-card shadow="never" class="stat-card">
          <div class="stat-label">后端接口</div>
          <div class="stat-value">{{ featureStats.backendEndpoints }}</div>
          <div class="stat-sub">{{ featureStats.backendControllers }} 个 Controller</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never" class="stat-card">
          <div class="stat-label">前端页面</div>
          <div class="stat-value">{{ featureStats.frontendPages }}</div>
          <div class="stat-sub">{{ featureStats.frontendVueFiles }} 个 .vue 文件</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never" class="stat-card">
          <div class="stat-label">数据表</div>
          <div class="stat-value">{{ featureStats.databaseTables }}</div>
          <div class="stat-sub">{{ featureStats.systemSettings }} 项系统设置</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never" class="stat-card">
          <div class="stat-label">代码规模</div>
          <div class="stat-value">{{ featureStats.backendLines }}</div>
          <div class="stat-sub">后端 Java · 前端约 {{ featureStats.frontendLines }} 行</div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 搜索结果提示 -->
    <div v-if="searchText" class="search-info">
      搜索结果：{{ totalFiltered }} 项功能（{{ filteredModules.length }} 个模块）
    </div>

    <!-- 模块折叠面板 -->
    <div class="modules-list">
      <el-collapse v-for="mod in filteredModules" :key="mod.id" class="mod-collapse">
        <el-collapse-item :name="mod.id">
          <template #title>
            <span class="mod-title">
              {{ mod.name }}
              <el-tag size="small" class="mod-count">{{ mod.features.length }}</el-tag>
            </span>
          </template>

          <el-table :data="mod.features" size="default" stripe class="feat-table">
            <el-table-column prop="name" label="功能" width="160" />
            <el-table-column prop="desc" label="用途" min-width="220" />
            <el-table-column prop="roles" label="面向角色" width="140" />
            <el-table-column prop="frontend" label="前端入口" min-width="180">
              <template #default="{ row }">
                <code v-if="row.frontend" class="path-code">{{ row.frontend }}</code>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column prop="backend" label="后端主要接口" min-width="280">
              <template #default="{ row }">
                <code v-if="row.backend" class="path-code small">{{ row.backend }}</code>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column prop="related" label="相关表 / 设置项" min-width="200">
              <template #default="{ row }">
                <span v-if="row.related" class="related-text">{{ row.related }}</span>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
          </el-table>
        </el-collapse-item>
      </el-collapse>
    </div>
  </div>
</template>

<style scoped>
.features-panel {
  width: 100%;
}

.panel-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  gap: 16px;
  flex-wrap: wrap;
}

.panel-summary {
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.search-input {
  width: 320px;
}

.stats-row {
  margin-bottom: 24px;
}

.stat-card {
  border-radius: 10px;
  text-align: center;
  border: 1px solid var(--oj-border-color);
}

.stat-label {
  font-size: 13px;
  color: var(--oj-text-secondary);
  margin-bottom: 6px;
}

.stat-value {
  font-size: 28px;
  font-weight: 700;
  color: var(--oj-primary);
  line-height: 1.2;
}

.stat-sub {
  font-size: 12px;
  color: var(--oj-text-tertiary);
  margin-top: 4px;
}

.search-info {
  margin-bottom: 12px;
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.modules-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.mod-collapse {
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid var(--oj-border-color) !important;
}

.mod-collapse :deep(.el-collapse-item__header) {
  font-weight: 600;
  padding-left: 16px;
  background: var(--oj-bg-elevated);
  border-bottom: none;
}

.mod-collapse :deep(.el-collapse-item__wrap) {
  border-bottom: none;
}

.mod-title {
  display: flex;
  align-items: center;
  gap: 8px;
}

.mod-count {
  font-weight: 400;
  margin-left: 4px;
}

.feat-table {
  margin-top: 4px;
}

.feat-table :deep(.el-table__cell) {
  padding: 10px 12px;
}

.path-code {
  font-family: 'JetBrains Mono', 'Fira Code', monospace;
  font-size: 12px;
  background: var(--oj-bg-soft);
  padding: 2px 6px;
  border-radius: 4px;
  color: var(--oj-primary);
  word-break: break-all;
  line-height: 1.6;
  display: inline-block;
}

.path-code.small {
  font-size: 11.5px;
}

.related-text {
  font-size: 12px;
  color: var(--oj-text-secondary);
  font-family: 'JetBrains Mono', monospace;
}

.muted {
  color: var(--oj-text-tertiary);
}
</style>
