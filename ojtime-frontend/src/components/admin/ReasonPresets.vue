<script setup lang="ts">
import type { ReasonPreset } from '@/constants/moderationReasons'

defineProps<{ presets: readonly ReasonPreset[] }>()
const emit = defineEmits<{ select: [text: string] }>()
</script>

<template>
  <div class="reason-presets" role="group" aria-label="常用理由">
    <button
      v-for="preset in presets"
      :key="preset.label"
      type="button"
      :title="preset.text"
      @click="emit('select', preset.text)"
    >{{ preset.label }}</button>
  </div>
</template>

<style scoped>
.reason-presets {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin: 4px 0 10px;
}
button {
  padding: 4px 9px;
  border: 1px solid var(--el-border-color);
  border-radius: 5px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-primary);
  font: inherit;
  font-size: 12px;
  line-height: 1.5;
  cursor: pointer;
}
button:hover, button:focus-visible {
  border-color: var(--el-color-primary);
  color: var(--el-color-primary);
}
</style>
