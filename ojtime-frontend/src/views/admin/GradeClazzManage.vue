<script setup lang="ts">
import { ref } from 'vue'
import GradeSection from '@/components/admin/GradeSection.vue'
import ClazzSection from '@/components/admin/ClazzSection.vue'

/**
 * 「年级班级」合并管理页（路由 `/admin/grade-clazz`）。
 *
 * 把原「年级管理」与「班级管理」两个入口合并为一页，用 Tab 切换：
 * - Tab1「年级字典」→ `GradeSection`（复用原 GradeManage 全部功能）
 * - Tab2「教学班」→ `ClazzSection`（复用原 ClazzManage 全部功能）
 *
 * 两个 Section 的字段 / 校验 / 接口调用 / 权限点判断与原来完全一致；
 * 权限显隐仍由各 Section 内部按 `grade.manage` 与 `clazz.*` 自行判定。
 */
const activeTab = ref<'grade' | 'clazz'>('grade')
</script>

<template>
  <div class="grade-clazz-manage">
    <div class="page-head">
      <div class="oj-eyebrow">grade &amp; clazz</div>
      <h1 class="page-title">年级班级</h1>
      <p class="page-sub">维护年级字典与教学班。</p>
    </div>

    <el-tabs v-model="activeTab" class="gc-tabs">
      <el-tab-pane label="年级字典" name="grade">
        <GradeSection />
      </el-tab-pane>
      <el-tab-pane label="教学班" name="clazz" lazy>
        <ClazzSection />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.grade-clazz-manage {
  min-height: 100%;
}

.page-head {
  margin-bottom: 16px;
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

.gc-tabs {
  margin-top: 4px;
}
</style>
