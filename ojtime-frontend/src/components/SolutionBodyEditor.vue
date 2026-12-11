<script setup lang="ts">
import { computed, defineAsyncComponent } from 'vue'
import { solutionFormatWarnings, solutionTemplate } from '@/utils/solutionFormat'

defineProps<{ maxlength?: number }>()
const content = defineModel<string>({ required: true })
const MarkdownEditor = defineAsyncComponent(() => import('@/components/MarkdownEditor.vue'))
const warnings = computed(() => content.value.trim() ? solutionFormatWarnings(content.value) : [])

function insertTemplate() {
  content.value = content.value.trim() ? content.value.trimEnd() + '\n\n' + solutionTemplate : solutionTemplate
}
</script>

<template>
  <div class="solution-body-editor">
    <el-button text type="primary" @click="insertTemplate">
      {{ content.trim() ? '追加题解模板' : '插入题解模板' }}
    </el-button>
    <MarkdownEditor v-model="content" :rows="12" :maxlength="maxlength" placeholder="写下解题思路、关键步骤、复杂度和代码" />
    <ul v-if="warnings.length" class="format-warnings" aria-label="题解格式提示">
      <li v-for="warning in warnings" :key="warning">{{ warning }}</li>
    </ul>
  </div>
</template>

<style scoped>
.solution-body-editor { width: 100%; min-width: 0; }
.format-warnings { margin: 8px 0 0; padding-inline-start: 20px; color: var(--el-color-warning-dark-2); }
</style>
