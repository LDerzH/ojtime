<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CopyDocument, Delete, Download, Plus, Refresh, Upload } from '@element-plus/icons-vue'
import {
  createTeachPlan,
  deleteTeachPlan,
  exportTeachPlan,
  listTeachPlans,
} from '@/api/teachPlan'
import type { TeachPlanVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { downloadBlob } from '@/utils/download'
import TeachPlanImportDialog from './TeachPlanImportDialog.vue'
import TeachPlanCopyDialog from './TeachPlanCopyDialog.vue'
import RLink from '@/components/RLink.vue'

defineOptions({ name: 'TeachPlanList' })


/**
 * 教学计划列表（155 Slice1）：列表 / 新建 / 导入 / 复制 / 导出 / 删除。
 * 复制/导出为 157 Slice3。
 */
const router = useRouter()
const loading = ref(false)
const items = ref<TeachPlanVO[]>([])
const importRef = ref<InstanceType<typeof TeachPlanImportDialog> | null>(null)
const copyRef = ref<InstanceType<typeof TeachPlanCopyDialog> | null>(null)

async function load() {
  loading.value = true
  try {
    items.value = await listTeachPlans()
  } catch {
    items.value = []
  } finally {
    loading.value = false
  }
}

async function createPlan() {
  try {
    const { value } = await ElMessageBox.prompt('请输入教学计划标题', '新建教学计划', {
      inputValue: '',
      inputPlaceholder: '例如：2026 秋季 高一信奥 入门计划',
      inputValidator: (v: string) => (!!v && v.trim().length > 0) || '标题不能为空',
    })
    const p = await createTeachPlan({ title: value.trim(), scope: 'site' })
    ElMessage.success('已创建')
    router.push(`/teach-plans/${p.id}`)
  } catch {
    // 取消或错误
  }
}

function copyPlan(row: TeachPlanVO) {
  copyRef.value?.open(row)
}

async function exportPlan(row: TeachPlanVO) {
  try {
    const blob = await exportTeachPlan(row.id)
    downloadBlob(blob, `教学计划-${row.title}.xlsx`)
  } catch {
    // 拦截器已提示
  }
}

async function removePlan(row: TeachPlanVO) {
  try {
    await ElMessageBox.confirm(`确认删除教学计划「${row.title}」？`, '删除', { type: 'warning' })
  } catch {
    return
  }
  try {
    await deleteTeachPlan(row.id)
    ElMessage.success('已删除')
    await load()
  } catch {
    // 拦截器已提示
  }
}

function openDetail(row: TeachPlanVO) {
  router.push(`/teach-plans/${row.id}`)
}

function onImported(id: number) {
  load()
  router.push(`/teach-plans/${id}`)
}

onMounted(load)
</script>

<template>
  <div class="teach-plan-list">
    <div class="page-head">
      <div class="oj-eyebrow">teach.plans</div>
      <div class="head-row">
        <h1 class="page-title">教学计划</h1>
        <div class="head-actions">
          <el-button type="primary" :icon="Plus" @click="createPlan">新建</el-button>
          <el-button plain :icon="Upload" @click="importRef?.open({})">导入</el-button>
          <el-button plain :icon="Refresh" @click="load">刷新</el-button>
        </div>
      </div>
      <div class="page-tip">站点共享的教学计划（教师均可查看/使用）；「复制」可复制一份新计划；「导出」为 xlsx。</div>
    </div>

    <el-card shadow="never">
      <el-table v-loading="loading" :data="items" stripe @row-click="openDetail">
        <el-table-column label="标题" min-width="240">
          <template #default="{ row }">
            <RLink :to="`/teach-plans/${row.id}`" stop>{{ row.title }}</RLink>
            <el-tag v-if="row.scope === 'teacher'" size="small" effect="plain" class="ml">个人</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="term" label="学期" width="110">
          <template #default="{ row }">{{ row.term || '—' }}</template>
        </el-table-column>
        <el-table-column label="年级" width="110">
          <template #default="{ row }">{{ row.gradeName || '—' }}</template>
        </el-table-column>
        <el-table-column prop="stageCount" label="阶段数" width="90" align="right" class-name="oj-num" />
        <el-table-column label="创建者" width="140">
          <template #default="{ row }">{{ row.ownerName || '-' }}</template>
        </el-table-column>
        <el-table-column label="更新时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="230" align="center">
          <template #default="{ row }">
            <el-button link type="primary" :icon="CopyDocument" @click.stop="copyPlan(row)">复制</el-button>
            <el-button link type="primary" :icon="Download" @click.stop="exportPlan(row)">导出</el-button>
            <el-button
              v-if="row.editable"
              link
              type="danger"
              :icon="Delete"
              @click.stop="removePlan(row)"
            >删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <TeachPlanImportDialog ref="importRef" @success="onImported" />
    <TeachPlanCopyDialog ref="copyRef" @success="load" />
  </div>
</template>

<style scoped>
.page-head {
  margin-bottom: 20px;
}
.head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.head-actions {
  display: flex;
  gap: 10px;
  flex-shrink: 0;
}
.page-title {
  margin: 10px 0 0;
  font-size: 30px;
  font-weight: 700;
  color: var(--oj-text);
}
.page-tip {
  margin-top: 8px;
  color: var(--oj-text-muted);
  font-size: 13px;
}
.ml {
  margin-left: 8px;
}
:deep(.el-table__row) {
  cursor: pointer;
}
</style>
