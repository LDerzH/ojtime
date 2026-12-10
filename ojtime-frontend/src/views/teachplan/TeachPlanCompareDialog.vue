<script setup lang="ts">
import { computed, ref } from 'vue'
import { getTeachPlanComparison } from '@/api/teachPlan'
import type { ClazzComparisonRowVO, ClazzPlanComparisonVO } from '@/types/api'

/**
 * 教学计划 · 多班对比（157 Slice3）：一份计划被多个班级挂载时，横向对比各班
 * 当前阶段 / 各阶段达标状态 / 整体推进进度（只读）。
 */
const visible = ref(false)
const loading = ref(false)
const data = ref<ClazzPlanComparisonVO | null>(null)

async function open(planId: number) {
  visible.value = true
  loading.value = true
  data.value = null
  try {
    data.value = await getTeachPlanComparison(planId)
  } catch {
    data.value = null
  } finally {
    loading.value = false
  }
}

const maxCurrent = computed(() => {
  const list = data.value?.classes ?? []
  return list.reduce((m, r) => Math.max(m, r.currentStageSeq || 0), 0)
})

function statusTag(status: string): { type: 'success' | 'primary' | 'info'; text: string } {
  if (status === 'passed') return { type: 'success', text: '已通过' }
  if (status === 'running') return { type: 'primary', text: '进行中' }
  return { type: 'info', text: '未开始' }
}

function cellStatus(row: ClazzComparisonRowVO, idx: number): string {
  return row.statuses?.[idx]?.status || 'pending'
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="班级进度对比" width="1000px" top="6vh" destroy-on-close append-to-body>
    <div v-loading="loading">
      <template v-if="data">
        <div class="head">
          <b>{{ data.teachPlanTitle }}</b>
          <el-tag v-if="data.teachPlanTerm" size="small" effect="plain" class="ml">{{ data.teachPlanTerm }}</el-tag>
          <span class="muted ml">共 {{ data.stageCount }} 阶段 · {{ data.clazzCount }} 个班级挂载</span>
        </div>
        <div v-if="!data.classes.length" class="muted pad">暂无班级挂载该教学计划。</div>
        <el-table v-else :data="data.classes" size="small" border max-height="520">
          <el-table-column prop="clazzName" label="班级" min-width="140" fixed />
          <el-table-column label="学生" width="70" align="right">
            <template #default="{ row }">{{ row.totalStudents ?? '-' }}</template>
          </el-table-column>
          <el-table-column label="当前阶段" width="90" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="(row.currentStageSeq || 0) >= maxCurrent ? 'danger' : 'primary'" effect="plain">
                第 {{ row.currentStageSeq || 1 }} 阶段
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="已通过" width="80" align="right">
            <template #default="{ row }">{{ row.passedStageCount ?? 0 }} / {{ data.stageCount }}</template>
          </el-table-column>
          <el-table-column label="整体进度" min-width="150">
            <template #default="{ row }">
              <el-progress :percentage="row.progressPercent || 0" :stroke-width="12" />
            </template>
          </el-table-column>
          <el-table-column
            v-for="(st, i) in data.stages"
            :key="st.seq"
            :label="`第 ${st.seq} 阶段`"
            width="110"
            align="center"
          >
            <template #header>
              <el-tooltip :content="st.title" placement="top">
                <span>第 {{ st.seq }} 阶段</span>
              </el-tooltip>
            </template>
            <template #default="{ row }">
              <el-tag size="small" :type="statusTag(cellStatus(row, i)).type" effect="plain">
                {{ statusTag(cellStatus(row, i)).text }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
        <div class="muted tip">按推进最快排序；「当前阶段」高亮为进度最靠前的班级。只读视图。</div>
      </template>
      <div v-else-if="!loading" class="muted pad">加载失败或暂无可对比数据。</div>
    </div>
    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.head {
  margin-bottom: 12px;
}
.muted {
  color: var(--oj-text-muted);
}
.ml {
  margin-left: 8px;
}
.pad {
  padding: 16px 0;
}
.tip {
  margin-top: 10px;
  font-size: 12px;
}
</style>
