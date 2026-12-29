<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/api/request'
import type { AdminUserVO } from '@/types/api'

type Grant = {
  solutionReview: boolean
  problemEdit: boolean
  problemData: boolean
  recordRejudge: boolean
  discussReview: boolean
  contentReview: boolean
}
const student = ref<AdminUserVO>()
const grant = ref<Grant>()
const visible = ref(false)
const saving = ref(false)

async function open(row: AdminUserVO) {
  if (visible.value || saving.value) return
  saving.value = true
  try {
    grant.value = await request.get<unknown, Grant>(`/admin/users/${row.id}/student-community`)
    student.value = row
    visible.value = true
  } finally {
    saving.value = false
  }
}

async function save() {
  if (!student.value || !grant.value || saving.value) return
  saving.value = true
  try {
    await request.put(`/admin/users/${student.value.id}/student-community`, grant.value)
    visible.value = false
    ElMessage.success('社区协作权限已保存')
  } finally {
    saving.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="分配社区协作权限" width="490px">
    <template v-if="student && grant">
      <p class="grant-target">{{ student.realname || student.username }}</p>
      <div class="grant-list">
        <el-checkbox v-model="grant.solutionReview">审核本校区学生的待审题解</el-checkbox>
        <el-checkbox v-model="grant.problemEdit">新建题目草稿、编辑本校区公开题目</el-checkbox>
        <el-checkbox v-model="grant.problemData">上传及编辑本校区题目测试数据（含本人草稿，不含进行中比赛题）</el-checkbox>
        <el-checkbox v-model="grant.recordRejudge">重测本校区学生的提交记录</el-checkbox>
        <el-checkbox v-model="grant.discussReview">审核本校区学生的待审讨论回复</el-checkbox>
        <el-checkbox v-model="grant.contentReview">处理本校区学生内容的举报（不含私信举报）</el-checkbox>
      </div>
    </template>
    <template #footer>
      <el-button :disabled="saving" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="save">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.grant-target {
  margin: 0 0 12px;
  font-weight: 600;
}

.grant-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.grant-list :deep(.el-checkbox) {
  height: auto;
  margin-right: 0;
  white-space: normal;
}
</style>
