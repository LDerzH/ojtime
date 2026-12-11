<script setup lang="ts">
import LimitSettingsSection from '@/components/admin/LimitSettingsSection.vue'
</script>

<template>
  <el-card shadow="never">
    <template #header><h1 class="limits-title">字数限制</h1></template>
    <el-form label-width="160px" label-position="left">
      <LimitSettingsSection />
    </el-form>
  </el-card>
</template>

<style scoped>
.limits-title { margin: 0; font-size: 24px; }
</style>
