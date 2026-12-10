<script setup lang="ts">
import ClazzSection from '@/components/admin/ClazzSection.vue'

/**
 * 班级管理（薄壳）。
 *
 * 路由 `/admin/clazz` 仍指向本页，保证既有入口可用；
 * 实际功能抽到 `@/components/admin/ClazzSection.vue`，与「年级班级」合并页
 * （`/admin/grade-clazz` 的「教学班」Tab）共用同一份实现，避免双份维护。
 */
</script>

<template>
  <ClazzSection />
</template>
