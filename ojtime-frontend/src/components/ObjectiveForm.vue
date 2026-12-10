<script setup lang="ts">
import { computed, onMounted, watch } from 'vue'
import MarkdownView from '@/components/MarkdownView.vue'
import {
  optionLetter,
  parseObjective,
  type ObjectiveAnswers,
} from '@/utils/objective'

/**
 * 客观题作答表单。
 *
 * 输入题面 markdown（含 {{ select(n) }} 等控件标记），按「普通 markdown 段 → MarkdownView、
 * 控件段 → Element Plus 表单控件」逐段渲染，并把学生答案收集到 v-model 的映射中：
 * 单选/填空/下拉/多行文本 → string，多选 → string[]。
 */

const props = defineProps<{
  content: string
  /** 已作答题号（用于锚点高亮），可选 */
  answeredKeys?: string[]
}>()

const model = defineModel<ObjectiveAnswers>({ required: true })

const parsed = computed(() => parseObjective(props.content))

/** 初始化缺省值：多选 → []，其余 → '' */
function ensureDefaults() {
  const m = model.value
  for (const c of parsed.value.controls) {
    if (!(c.key in m)) {
      m[c.key] = c.type === 'multiselect' ? [] : ''
    }
  }
}
onMounted(ensureDefaults)
watch(() => parsed.value.controls, ensureDefaults, { immediate: true })

/** 取值 / 写值辅助：规避 v-model 的 string | string[] 联合类型问题 */
function getStr(key: string): string {
  const v = model.value[key]
  return typeof v === 'string' ? v : ''
}
function getArr(key: string): string[] {
  const v = model.value[key]
  return Array.isArray(v) ? v : []
}
function setStr(key: string, v: unknown) {
  model.value[key] = typeof v === 'string' ? v : String(v ?? '')
}
function setArr(key: string, v: unknown) {
  model.value[key] = Array.isArray(v) ? (v as string[]) : []
}

/** 选项文本：字母 + 内容 */
function optionLabel(text: string, index: number): string {
  return `${optionLetter(index)}. ${text}`
}
</script>

<template>
  <div class="objective-form">
    <template v-for="(block, idx) in parsed.blocks" :key="idx">
      <MarkdownView v-if="block.kind === 'markdown'" :content="block.content" />

      <!-- 行内控件：文本 + 控件 + 文本 同排 -->
      <div v-else-if="block.kind === 'inline'" class="objective-inline">
        <template v-for="(part, pi) in block.parts" :key="pi">
          <span v-if="part.kind === 'text'" class="inline-text">{{ part.text }}</span>
          <template v-else>
            <el-select
              v-if="part.control.type === 'dropdown'"
              :model-value="getStr(part.control.key)"
              @update:model-value="setStr(part.control.key, $event)"
              placeholder="请选择"
              class="objective-dropdown-inline"
              size="small"
              clearable
            >
              <el-option
                v-for="(opt, oi) in part.control.options"
                :key="oi"
                :label="opt"
                :value="opt"
              />
            </el-select>
            <el-input
              v-else
              :model-value="getStr(part.control.key)"
              @update:model-value="setStr(part.control.key, $event)"
              placeholder="请输入答案"
              class="objective-input-inline"
              size="small"
            />
          </template>
        </template>
      </div>

      <!-- 独立行控件（可带题干前缀，如 `1. 以下哪个是二进制？ `） -->
      <div
        v-else
        :id="`obj-q-${block.control.key}`"
        class="objective-control"
        :class="[`is-${block.control.type}`, { 'is-answered': answeredKeys?.includes(block.control.key) }]"
      >
        <MarkdownView
          v-if="block.prefix && block.prefix.trim()"
          :content="block.prefix"
          class="objective-prefix"
        />
        <!-- 单选 -->
        <el-radio-group
          v-if="block.control.type === 'select'"
          :model-value="getStr(block.control.key)"
          @update:model-value="setStr(block.control.key, $event)"
        >
          <el-radio
            v-for="(opt, oi) in block.control.options"
            :key="oi"
            :value="optionLetter(oi)"
          >
            {{ optionLabel(opt, oi) }}
          </el-radio>
        </el-radio-group>

        <!-- 多选 -->
        <el-checkbox-group
          v-else-if="block.control.type === 'multiselect'"
          :model-value="getArr(block.control.key)"
          @update:model-value="setArr(block.control.key, $event)"
        >
          <el-checkbox
            v-for="(opt, oi) in block.control.options"
            :key="oi"
            :value="optionLetter(oi)"
          >
            {{ optionLabel(opt, oi) }}
          </el-checkbox>
        </el-checkbox-group>

        <!-- 下拉 -->
        <el-select
          v-else-if="block.control.type === 'dropdown'"
          :model-value="getStr(block.control.key)"
          @update:model-value="setStr(block.control.key, $event)"
          placeholder="请选择"
          class="objective-dropdown"
          clearable
        >
          <el-option
            v-for="(opt, oi) in block.control.options"
            :key="oi"
            :label="opt"
            :value="opt"
          />
        </el-select>

        <!-- 填空 -->
        <el-input
          v-else-if="block.control.type === 'input'"
          :model-value="getStr(block.control.key)"
          @update:model-value="setStr(block.control.key, $event)"
          placeholder="请输入答案"
          class="objective-input"
        />

        <!-- 多行文本 -->
        <el-input
          v-else-if="block.control.type === 'textarea'"
          :model-value="getStr(block.control.key)"
          @update:model-value="setStr(block.control.key, $event)"
          type="textarea"
          :rows="4"
          placeholder="请输入答案（支持多行）"
        />
      </div>
    </template>
  </div>
</template>

<style scoped>
.objective-form {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

/* 行内控件：文本与控件同排 */
.objective-inline {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  line-height: 1.7;
  color: var(--oj-text);
}

.objective-inline .inline-text {
  color: var(--oj-text);
}

.objective-input-inline {
  width: 140px;
  display: inline-flex;
}

.objective-dropdown-inline {
  width: 160px;
  display: inline-flex;
}

.objective-control {
  padding: 10px 14px;
  border: 1px dashed var(--oj-border-strong);
  border-radius: 8px;
  background: var(--oj-card-bg);
  transition: box-shadow 0.3s ease, border-color 0.3s ease;
}

/* 已作答：左侧绿色标记 */
.objective-control.is-answered {
  border-color: var(--oj-success, #67c23a);
  box-shadow: inset 3px 0 0 var(--oj-success, #67c23a);
}

/* 跳转高亮闪烁 */
.objective-control.obj-flash {
  border-color: var(--oj-primary, #b5453a);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--oj-primary, #b5453a) 18%, transparent);
}

/* 题干前缀（控件上方的题目文字） */
.objective-prefix {
  margin-bottom: 8px;
  color: var(--oj-text);
  line-height: 1.7;
}

.objective-prefix :deep(p) {
  margin: 0;
}

.objective-control :deep(.el-radio-group),
.objective-control :deep(.el-checkbox-group) {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
}

.objective-control :deep(.el-radio),
.objective-control :deep(.el-checkbox) {
  height: auto;
  margin-right: 0;
  white-space: normal;
}

.objective-control :deep(.el-radio__label),
.objective-control :deep(.el-checkbox__label) {
  white-space: normal;
  line-height: 1.5;
  color: var(--oj-text);
}

.objective-dropdown {
  width: 100%;
  max-width: 320px;
}

.objective-input {
  max-width: 320px;
}
</style>
