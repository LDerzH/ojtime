<script setup lang="ts">
import { ref } from 'vue'
import FileManage from '@/views/admin/FileManage.vue'
import UserFileManage from '@/views/admin/UserFileManage.vue'

/**
 * 「文件管理」合并页（路由 `/admin/files`，权限点 file.manage）。
 *
 * 把原「图床文件」与「用户文件」两个入口合并为一页，用 Tab 切换：
 * - Tab1「图床文件」→ `FileManage`（135 + 137，讨论/公告/题面贴图）
 * - Tab2「用户文件」→ `UserFileManage`（136，学生/老师私人文件）
 *
 * 两个子页面的字段 / 校验 / 接口调用与原来完全一致，仅把各自的页头标题
 * 隐藏（由本页 Tab 承担标题），不改变任何业务逻辑。
 */
const activeTab = ref<'image' | 'user'>('image')
</script>

<template>
  <div class="file-hub">
    <div class="page-head">
      <div class="oj-eyebrow">file.hub</div>
      <h1 class="page-title">文件管理</h1>
      <p class="page-sub">站点图床文件与用户上传文件，可查引用、可清理。</p>
    </div>

    <el-tabs v-model="activeTab" class="hub-tabs">
      <el-tab-pane label="图床文件" name="image">
        <FileManage />
      </el-tab-pane>
      <el-tab-pane label="用户文件" name="user" lazy>
        <UserFileManage />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.file-hub {
  min-height: 100%;
}

.page-head {
  margin-bottom: 12px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}

/* 子页面自身带页头，这里统一隐藏（标题由本页 Tab 承担） */
.file-hub :deep(.page-head) {
  display: none;
}
</style>
