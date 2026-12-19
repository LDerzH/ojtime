<script setup lang="ts">
import { computed } from 'vue'

// The settings API stores strings. Keep that contract even when the numeric control is cleared.
const model = defineModel<string>({ required: true })
const value = computed({
  get: () => model.value == null || model.value === '' ? undefined : Number(model.value),
  set: (next: number | null | undefined) => { model.value = next == null ? '' : String(next) },
})
</script>

<template>
  <el-input-number v-model="value" />
</template>
