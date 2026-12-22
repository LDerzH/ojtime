<script setup lang="ts">
import UserName from '@/components/UserName.vue'
/**
 * 上课勾选讲授对话框（班级管理行操作入口，权限 plan.teach.manage）。
 *
 * - 打开时拉取该班已讲授清单（GET /classes/{id}/taught）回显勾选
 * - 支持增量（默认，幂等 upsert）与 replace 全量替换两种模式
 * - 提交后回传 TaughtMarkVO，由调用方刷新提示（含下游开放格子数）
 */
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  listKps,
  listTaught,
  markTaught,
  type KpVO,
  type TaughtMarkVO,
} from '@/api/adminPlan'
import { formatDateTime } from '@/utils/format'

const props = defineProps<{ classId: number | null; className?: string }>()
const emit = defineEmits<{ (e: 'success', vo: TaughtMarkVO): void }>()

const visible = ref(false)
const loading = ref(false)
const saving = ref(false)
const kps = ref<KpVO[]>([])
const selectedIds = ref<number[]>([])
const replaceMode = ref(false)
const taughtRows = ref<Awaited<ReturnType<typeof listTaught>>>([])

async function open(classId?: number) {
  const cid = classId ?? props.classId
  if (cid == null) return
  visible.value = true
  replaceMode.value = false
  selectedIds.value = []
  taughtRows.value = []
  loading.value = true
  try {
    const [kpList, taught] = await Promise.all([listKps(true, false), listTaught(cid)])
    kps.value = kpList
    taughtRows.value = taught
    selectedIds.value = taught.map((t) => t.kpId)
  } catch {
    // 拦截器统一提示
  } finally {
    loading.value = false
  }
}

defineExpose({ open })

async function handleSubmit() {
  if (props.classId == null) return
  if (!selectedIds.value.length && !replaceMode.value) {
    ElMessage.warning('请先勾选本次课讲授的知识点')
    return
  }
  saving.value = true
  try {
    const vo = await markTaught(props.classId, selectedIds.value, replaceMode.value)
    ElMessage.success(
      `已保存：勾选 ${vo.upserted} 个，检查学生 ${vo.studentsChecked} 人，新开放 ${vo.openedCells} 个知识点`,
    )
    emit('success', vo)
    visible.value = false
  } catch {
    // 拦截器统一提示
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="`勾选讲授知识点${className ? ' · ' + className : ''}`"
    width="640px"
    destroy-on-close
  >
    <div v-loading="loading" class="taught-body">
      <el-alert type="info" :closable="false" show-icon class="tip">
        勾选后系统会自动检查全班学生：前置已掌握的知识点将从「未学」开放为「学习中」；
        退班或取消勾选不会收回已开放的状态。
      </el-alert>

      <div class="mode-line">
        <el-radio-group v-model="replaceMode">
          <el-radio :value="false">增量勾选（保留历史）</el-radio>
          <el-radio :value="true">全量替换（删除清单外的旧记录）</el-radio>
        </el-radio-group>
      </div>

      <el-divider content-position="left">知识点清单（{{ kps.length }}）</el-divider>

      <el-checkbox-group v-model="selectedIds" class="kp-grid">
        <el-checkbox
          v-for="k in [...kps].sort((a, b) => a.sortOrder - b.sortOrder || a.id - b.id)"
          :key="k.id"
          :value="k.id"
          border
          class="kp-check"
        >
          <span class="kp-name">{{ k.name }}</span>
          <span class="kp-count">题 {{ k.problemCount }}</span>
        </el-checkbox>
      </el-checkbox-group>

      <el-divider content-position="left">本班历史讲授（{{ taughtRows.length }}）</el-divider>
      <el-table :data="taughtRows" size="small" max-height="200" border>
        <el-table-column prop="kpName" label="知识点" min-width="140" />
        <el-table-column label="讲授时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.taughtAt) }}</template>
        </el-table-column>
        <el-table-column label="操作人" min-width="120">
          <template #default="{ row }">
            <UserName :user-id="row.operatorId" :name="row.operatorRealname || row.operatorUsername || `#${row.operatorId}`" plain />
          </template>
        </el-table-column>
      </el-table>
    </div>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="handleSubmit">保存勾选</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.taught-body {
  min-height: 120px;
}

.tip {
  margin-bottom: 12px;
}

.mode-line {
  margin: 8px 0;
}

.kp-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  max-height: 320px;
  overflow-y: auto;
  padding: 4px;
}

.kp-check {
  margin-right: 0;
  display: flex;
}

.kp-name {
  font-weight: 600;
}

.kp-count {
  margin-left: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

@media (max-width: 600px) {
  .kp-grid {
    grid-template-columns: 1fr;
  }
}
</style>
