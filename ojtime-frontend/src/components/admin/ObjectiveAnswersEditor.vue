<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { MagicStick } from '@element-plus/icons-vue'
import { parseAnswerYaml, parseObjective } from '@/utils/objective'

const props = defineProps<{
  /** 标准答案 YAML 编辑文本 */
  modelValue: string
  /** 题面 markdown（用于「根据题面自动生成题号」） */
  content: string
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', v: string): void
}>()

/** 客观题答案 YAML 校验结果 */
const answerError = ref('')
const answerCount = ref(0)

/** 校验并统计答案行数（响应式，供提示展示） */
watch(
  () => props.modelValue,
  () => {
    if (!props.modelValue.trim()) {
      answerError.value = ''
      answerCount.value = 0
      return
    }
    try {
      const map = parseAnswerYaml(props.modelValue)
      answerError.value = ''
      answerCount.value = Object.keys(map).length
    } catch (e) {
      answerError.value = (e as Error).message
      answerCount.value = 0
    }
  },
  { immediate: true },
)

/** 根据题面里的控件标记，自动生成答案行骨架（保留已填的答案） */
function fillAnswersFromContent() {
  const controls = parseObjective(props.content).controls
  if (!controls.length) {
    ElMessage.warning('题面里没找到 {{ select(n) }} 等控件标记')
    return
  }
  let existing: Record<string, unknown> = {}
  try {
    existing = parseAnswerYaml(props.modelValue)
  } catch {
    existing = {}
  }
  const lines = controls.map((c) => {
    const prev = existing[c.key] as [string | string[], number] | undefined
    if (prev) {
      const ans = Array.isArray(prev[0])
        ? prev[0].map((v) => `"${v}"`).join(', ')
        : `"${prev[0]}"`
      return `${c.key}: [${ans}, ${prev[1]}]`
    }
    // 默认：单选/多选给 "A"，其余空字符串
    const def = c.type === 'select' || c.type === 'multiselect' ? '"A"' : '""'
    return `${c.key}: [${def}, 1]`
  })
  emit('update:modelValue', lines.join('\n'))
}
</script>

<template>
  <div class="config-wrap">
    <div class="config-hint">
      客观题标准答案（每题一行：<code>题号: [答案, 分值]</code>，多选写多个，如
      <code>3: [["A", "C"], 3]</code>）
    </div>
    <el-input
      :model-value="modelValue"
      type="textarea"
      :rows="9"
      class="config-editor"
      placeholder='1: ["B", 2]&#10;2: ["A", 2]'
      @update:model-value="(v: string) => emit('update:modelValue', v)"
    />
    <div class="config-actions">
      <el-button size="small" text :icon="MagicStick" @click="fillAnswersFromContent">
        根据题面自动生成题号
      </el-button>
      <span v-if="answerError" class="config-error">{{ answerError }}</span>
      <span v-else-if="answerCount > 0" class="config-ok">
        已识别 {{ answerCount }} 题答案
      </span>
    </div>
  </div>
</template>

<style scoped>
/* 判题配置（客观题答案编辑器） */
.config-wrap {
  width: 100%;
}

.config-hint {
  margin-bottom: 6px;
  color: var(--oj-text-muted, #909399);
  font-size: 12px;
  line-height: 1.6;
}

.config-hint code {
  padding: 1px 4px;
  border-radius: 3px;
  background: var(--oj-code-bg, rgba(0, 0, 0, 0.05));
  font-family: var(--oj-font-mono, monospace);
  font-size: 12px;
}

.config-editor :deep(textarea) {
  font-family: var(--oj-font-mono, ui-monospace, monospace);
  font-size: 13px;
  line-height: 1.6;
}

.config-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 6px;
}

.config-error {
  color: var(--oj-danger, #f56c6c);
  font-size: 12px;
}

.config-ok {
  color: var(--oj-success, #67c23a);
  font-size: 12px;
}
</style>
