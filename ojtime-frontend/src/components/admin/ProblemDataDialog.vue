<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'
import type { ProblemListItemVO } from '@/types/api'
import ProblemDataPanel from '@/components/admin/ProblemDataPanel.vue'

const emit = defineEmits<{
  (e: 'changed'): void
}>()

const dataDialogVisible = ref(false)
const panelRef = ref<InstanceType<typeof ProblemDataPanel> | null>(null)
/** 待打开的目标（弹窗内容为 destroy-on-close，面板挂载后再喂给它） */
let pendingRow: ProblemListItemVO | null = null

/** 面板挂载完成后应用待打开的目标 */
function tryOpen() {
  if (panelRef.value && pendingRow) {
    const row = pendingRow
    pendingRow = null
    panelRef.value.open(row)
  }
}

watch(panelRef, tryOpen)

function openDataDialog(row: ProblemListItemVO) {
  pendingRow = row
  dataDialogVisible.value = true
  nextTick(tryOpen)
}

defineExpose({ openDataDialog })
</script>

<template>
  <!-- 测试数据 dialog（薄壳：内容见 ProblemDataPanel） -->
  <el-dialog v-model="dataDialogVisible" title="测试数据管理" width="620px" destroy-on-close>
    <ProblemDataPanel ref="panelRef" @changed="emit('changed')" />
  </el-dialog>
</template>
