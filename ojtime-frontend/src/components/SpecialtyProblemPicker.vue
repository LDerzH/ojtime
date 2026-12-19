<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { listProblems } from '@/api/problem'
import type { ProblemTag } from '@/types/api'
import { problemOptionLabel, type ProblemOption as Option } from '@/utils/problemOption'

const selected = defineModel<string[]>({ required: true })
const props = defineProps<{ tags: ProblemTag[]; initialProblems: Option[] }>()
const tagIds = ref<number[]>([])
const results = ref<Option[]>([])
const labels = new Map(props.initialProblems.map(({ pid, title }) => [pid, title]))
const loading = ref(false)
let version = 0

const options = computed(() => {
  const merged = new Map(results.value.map(problem => [problem.pid, problem]))
  for (const pid of selected.value) {
    if (!merged.has(pid)) merged.set(pid, { pid, title: labels.get(pid) || '' })
  }
  return [...merged.values()]
})

async function search(keyword: string) {
  const request = ++version
  loading.value = true
  try {
    const data = await listProblems({
      keyword: keyword.trim(),
      size: 30,
      isPublic: true,
      tagIds: tagIds.value.length ? tagIds.value : undefined,
      tagMatch: tagIds.value.length > 1 ? 'AND' : undefined,
    })
    if (request !== version) return
    results.value = data.items
    for (const { pid, title } of results.value) labels.set(pid, title)
  } catch {
    if (request === version) results.value = []
  } finally {
    if (request === version) loading.value = false
  }
}

watch(tagIds, () => { void search('') })
</script>

<template>
  <div class="problem-picker">
    <el-select v-model="tagIds" multiple clearable filterable :multiple-limit="20"
      placeholder="按标签筛选（匹配全部所选标签）" aria-label="题目标签">
      <el-option v-for="tag in tags" :key="tag.id" :label="tag.name" :value="tag.id" />
    </el-select>
    <el-select v-model="selected" multiple filterable remote :remote-method="search"
      :loading="loading" :multiple-limit="100" placeholder="搜索题号或题名，可多选"
      aria-label="选择题目" @visible-change="open => { if (open) search('') }">
      <el-option v-for="problem in options" :key="problem.pid" :value="problem.pid"
        :disabled="!!problem.dataIssue && !selected.includes(problem.pid)" :label="problemOptionLabel(problem)" />
    </el-select>
  </div>
</template>

<style scoped>
.problem-picker { width: 100%; display: grid; gap: 8px; }
</style>
