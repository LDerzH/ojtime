<script setup lang="ts">
/**
 * 知识点选择器（教练端共用）。
 * 数据源由父组件通过 kps 传入（KpVO 列表，40~60 个一次拉取），
 * 支持单选 / 多选、清空；不含自行请求逻辑，便于多页面复用与控制加载时机。
 */
import { computed } from 'vue'
import type { KpVO } from '@/api/adminPlan'
import { KP_LEVEL_LABEL } from '@/constants/plan'

const props = withDefaults(
  defineProps<{
    modelValue: number | number[] | undefined | null
    kps: KpVO[]
    multiple?: boolean
    clearable?: boolean
    placeholder?: string
    disabled?: boolean
    /** 过滤掉的 kp id（如编辑前置时排除自己） */
    excludeIds?: number[]
  }>(),
  {
    multiple: false,
    clearable: true,
    placeholder: '请选择知识点',
    disabled: false,
    excludeIds: () => [],
  },
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: number | number[] | undefined | null): void
}>()

const options = computed(() => {
  const excl = new Set(props.excludeIds)
  return [...props.kps]
    .filter((k) => !excl.has(k.id))
    .sort((a, b) => a.sortOrder - b.sortOrder || a.id - b.id)
})

function onChange(value: number | number[] | undefined | null) {
  emit('update:modelValue', value)
}

/** 选项副标题：题数统计（基础/提高） */
function subLabel(k: KpVO): string {
  return `题 ${k.problemCount}（${KP_LEVEL_LABEL.basic} ${k.basicCount} / ${KP_LEVEL_LABEL.adv} ${k.advCount}）`
}
</script>

<template>
  <el-select
    :model-value="modelValue"
    :multiple="multiple"
    :clearable="clearable"
    :placeholder="placeholder"
    :disabled="disabled"
    :collapse-tags="multiple"
    :collapse-tags-tooltip="multiple"
    filterable
    class="kp-select"
    @update:model-value="onChange"
  >
    <el-option
      v-for="k in options"
      :key="k.id"
      :label="k.name"
      :value="k.id"
    >
      <span>{{ k.name }}</span>
      <span class="kp-option-sub">{{ subLabel(k) }}</span>
    </el-option>
  </el-select>
</template>

<style scoped>
.kp-select {
  width: 100%;
}

.kp-option-sub {
  float: right;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-left: 12px;
}
</style>
