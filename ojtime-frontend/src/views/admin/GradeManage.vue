<script setup lang="ts">
import GradeSection from '@/components/admin/GradeSection.vue'

/**
 * 年级管理（薄壳）。
 *
 * 路由 `/admin/grades` 仍指向本页，保证既有入口可用；
 * 实际功能抽到 `@/components/admin/GradeSection.vue`，与「年级班级」合并页
 * （`/admin/grade-clazz` 的「年级字典」Tab）共用同一份实现，避免双份维护。
 */
</script>

<template>
  <GradeSection />
</template>
