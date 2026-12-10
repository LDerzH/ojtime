<script setup lang="ts">
import AiMakerCard from '@/components/admin/AiMakerCard.vue'
import { useUserStore } from '@/stores/user'

/**
 * AI 造题 —— 独立功能页（172）。
 *
 * 从管理控制台的「AI 造题」卡片进入，承载造题需求提交与任务结果。
 * 仅教师 / 管理员身份可访问（路由 meta.perm 已限；此处再兜底提示）。
 */
const userStore = useUserStore()
</script>

<template>
  <div class="ai-maker-page">
    <div class="page-head">
      <div class="page-head-left">
        <div class="oj-eyebrow">admin.ai-maker</div>
        <h1 class="page-title">AI 造题</h1>
      </div>
    </div>

    <AiMakerCard v-if="userStore.isTeacherIdentity" />
    <el-empty v-else description="仅教师 / 管理员可使用 AI 造题" />
  </div>
</template>

<style scoped>
.ai-maker-page {
  max-width: 1100px;
  margin: 0 auto;
}

.page-head {
  margin-bottom: 18px;
}

.page-head-left {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.page-title {
  margin: 0;
  font-size: 26px;
  font-weight: 700;
  color: var(--oj-text);
}
</style>
