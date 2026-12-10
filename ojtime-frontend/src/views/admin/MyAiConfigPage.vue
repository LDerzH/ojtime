<script setup lang="ts">
import MyAiConfig from '@/components/admin/MyAiConfig.vue'
import RLink from '@/components/RLink.vue'

/**
 * 「我的 AI 配置」独立页（路由 /admin/my-ai，2026-11-20）。
 *
 * 站长定：不再共享站点 AI，每位教师配置并使用自己的 AI。
 * 本页从「AI 管理」合并页中抽出，作为管理控制台的一张独立卡片入口。
 */
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="oj-eyebrow">admin.my-ai</div>
      <h1 class="page-title">我的 AI 配置</h1>
      <p class="page-sub">
        配置你自己的 AI 服务。个人训练里的「AI 拟题」与「生成学习路线」都使用这份配置，
        不共享站点 AI。任何兼容 OpenAI 协议的服务都能填。
      </p>
    </div>

    <el-card shadow="never" class="card">
      <MyAiConfig />
    </el-card>

    <div class="foot">
      <RLink to="/admin" class="nav-btn">
        <el-button>返回管理控制台</el-button>
      </RLink>
    </div>
  </div>
</template>

<style scoped>
.page {
  max-width: 900px;
}
.page-head {
  margin-bottom: 18px;
}
.card {
  border-radius: 12px;
}
.foot {
  margin-top: 18px;
}
</style>
