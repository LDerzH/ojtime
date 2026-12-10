<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { batchGradeUsernames } from '@/api/adminUser'
import type { AdminUserVO, BatchGradeResultVO } from '@/types/api'

defineProps<{ gradeOptions: string[] }>()

const emit = defineEmits<{
  (e: 'success', result: BatchGradeResultVO): void
  (e: 'busy', value: boolean): void
}>()

const visible = ref(false)
const selectedRows = ref<AdminUserVO[]>([])
const batchGradeValue = ref('')
const batching = ref(false)

const selectedCount = computed(() => selectedRows.value.length)

/** 由父组件调用：传入本次勾选的用户，打开弹窗。 */
function open(rows: AdminUserVO[]) {
  selectedRows.value = rows
  batchGradeValue.value = ''
  visible.value = true
}

async function doBatchGrade() {
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先勾选用户')
    return
  }
  const grade = batchGradeValue.value.trim()
  if (!grade) {
    ElMessage.warning('请填写要设置的年级')
    return
  }
  batching.value = true
  emit('busy', true)
  try {
    const res = await batchGradeUsernames({
      usernames: selectedRows.value.map((r) => r.username),
      grade,
    })
    visible.value = false
    ElMessage.success(`已设置 ${res.updated} 人，用户不存在 ${res.notFound} 人`)
    batchGradeValue.value = ''
    emit('success', res)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    batching.value = false
    emit('busy', false)
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="批量设年级" width="440px" destroy-on-close>
    <p class="role-target">
      将为已选 <b class="oj-num">{{ selectedCount }}</b> 人设置年级
    </p>
    <el-select
      v-model="batchGradeValue"
      placeholder="选择或输入年级"
      filterable
      allow-create
      default-first-option
      class="batch-grade-input"
    >
      <el-option v-for="g in gradeOptions" :key="g" :label="g" :value="g" />
    </el-select>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="batching" @click="doBatchGrade">确定设置</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.batch-grade-input {
  width: 220px;
}

.role-target {
  margin: 0 0 12px;
  font-size: 14px;
  color: var(--oj-text-secondary);
}
</style>
