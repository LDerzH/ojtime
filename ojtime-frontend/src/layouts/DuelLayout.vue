<script setup lang="ts">
import PageOutlet from '@/components/layout/PageOutlet.vue'
import DuelNavigation from '@/components/DuelNavigation.vue'
</script>

<template>
  <div class="duel-layout">
    <DuelNavigation />
    <PageOutlet :depth="2" />
  </div>
</template>

<style scoped>
.duel-layout { min-width: 0; }
</style>
