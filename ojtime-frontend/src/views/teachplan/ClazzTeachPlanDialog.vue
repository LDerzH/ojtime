<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { DataLine } from '@element-plus/icons-vue'
import { listClazz } from '@/api/clazz'
import {
  advanceClazzStage,
  bindClazzTeachPlan,
  generateNextStage,
  getClazzTeachPlanProgress,
  listTeachPlans,
  unbindClazzTeachPlan,
} from '@/api/teachPlan'
import type {
  ClazzListItemVO,
  ClazzTeachPlanProgressVO,
  StageAdvanceResultVO,
  StageProgressStudentVO,
  StageProgressVO,
  TeachPlanVO,
} from '@/types/api'
import TeachPlanCompareDialog from './TeachPlanCompareDialog.vue'
import RLink from '@/components/RLink.vue'

/**
 * 班级教学计划 · 阶段进度看板（155 Slice1 挂载 + 156 Slice2 达标/推进）。
 *
 * 展示阶段进度条 + 每阶段卡片（对应训练 / 达标汇总 / 查看明细 / 生成训练 / 确认推进）。
 * 权限：读=可见班级；写（挂/换/推进/生成）=train.manage + 班级创建者/管理员（后端校验）。
 */
const visible = ref(false)
const clazzOptions = ref<ClazzListItemVO[]>([])
const planOptions = ref<TeachPlanVO[]>([])
const loading = ref(false)
const binding = ref(false)
const clazzId = ref<number | null>(null)
const pickedPlanId = ref<number | null>(null)
const progress = ref<ClazzTeachPlanProgressVO | null>(null)

const detailVisible = ref(false)
const detailStage = ref<StageProgressVO | null>(null)
const cmpRef = ref<InstanceType<typeof TeachPlanCompareDialog> | null>(null)

const genSeq = ref<number | null>(null)
const advSeq = ref<number | null>(null)

const TYPE_LABEL: Record<string, string> = {
  ac_ratio: 'AC 比例',
  all_ac: '全部 AC',
  exam_pass: '阶段考试',
  'manual': '人工判定',
}

async function open(preClazzId?: number | null) {
  visible.value = true
  progress.value = null
  pickedPlanId.value = null
  clazzId.value = preClazzId ?? null
  if (!clazzOptions.value.length) {
    try {
      const d = await listClazz({ page: 1, size: 200 })
      clazzOptions.value = d.items
    } catch {
      clazzOptions.value = []
    }
  }
  if (!planOptions.value.length) {
    try {
      planOptions.value = await listTeachPlans()
    } catch {
      planOptions.value = []
    }
  }
  if (clazzId.value) await loadProgress()
}

async function loadProgress() {
  if (!clazzId.value) {
    progress.value = null
    return
  }
  loading.value = true
  try {
    progress.value = await getClazzTeachPlanProgress(clazzId.value)
    pickedPlanId.value = progress.value.teachPlanId ?? null
  } catch {
    progress.value = null
  } finally {
    loading.value = false
  }
}

async function onClazzChange() {
  await loadProgress()
}

async function bind() {
  if (!clazzId.value || !pickedPlanId.value) {
    ElMessage.warning('请选择班级与教学计划')
    return
  }
  binding.value = true
  try {
    await bindClazzTeachPlan(clazzId.value, pickedPlanId.value)
    ElMessage.success('已挂载')
    await loadProgress()
  } catch {
    // 拦截器已提示
  } finally {
    binding.value = false
  }
}

async function unbind() {
  if (!clazzId.value) return
  try {
    await ElMessageBox.confirm('确认解绑该班级的教学计划？', '解绑', { type: 'warning' })
  } catch {
    return
  }
  try {
    await unbindClazzTeachPlan(clazzId.value)
    ElMessage.success('已解绑')
    await loadProgress()
  } catch {
    // 拦截器已提示
  }
}

const lastSeq = computed(() => {
  const ss = progress.value?.stages ?? []
  return ss.length ? ss[ss.length - 1].seq : 0
})

/** 当前进行中阶段的掉队预警文案（157 Slice3）。 */
const currentStageWarning = computed(() => {
  const s = progress.value?.stages.find((x) => x.current)
  const sm = s?.summary
  if (!s || !sm || !sm.judged) return ''
  const n = sm.notPassedCount ?? 0
  if (n <= 0) return ''
  const x = sm.laggingCount ?? 0
  const lagPct = sm.lagThreshold != null ? Math.round(sm.lagThreshold * 100) : null
  if (x > 0 && lagPct != null) {
    return `第 ${s.seq} 阶段掉队预警：还有 ${n} 人未达标，其中 ${x} 人明显掉队（通过率 < ${lagPct}%）`
  }
  return `第 ${s.seq} 阶段：还有 ${n} 人未达标`
})

/** 达标明细：未达标优先 + 通过率升序（掉队的排最前）。 */
const detailStudents = computed(() => {
  const list = detailStage.value?.students ? [...detailStage.value.students] : []
  return list.sort((a, b) => {
    if (a.passed !== b.passed) return a.passed ? 1 : -1
    return (a.ratio ?? 0) - (b.ratio ?? 0)
  })
})

function openCompare() {
  if (progress.value?.teachPlanId) cmpRef.value?.open(progress.value.teachPlanId)
}

function detailRowClass({ row }: { row: StageProgressStudentVO }) {
  if (row.lagging) return 'row-lagging'
  if (!row.passed) return 'row-notpassed'
  return ''
}

function isLast(s: StageProgressVO) {
  return s.seq >= lastSeq.value
}

function canGenerate(s: StageProgressVO) {
  return !s.trainPlanId
}

function canAdvance(s: StageProgressVO) {
  if (!s.trainPlanId) return false
  if (s.status === 'passed') return false
  if (isLast(s)) return false
  if (!s.current) return false
  return s.summary?.canAdvance === true
}

function statusTagType(status: string): 'success' | 'primary' | 'info' {
  if (status === 'passed') return 'success'
  if (status === 'running') return 'primary'
  return 'info'
}

function statusText(status: string): string {
  if (status === 'passed') return '已通过'
  if (status === 'running') return '进行中'
  return '未开始'
}

function typeLabel(t?: string | null) {
  return TYPE_LABEL[t || ''] || (t || '—')
}

function openDetail(s: StageProgressVO) {
  detailStage.value = s
  detailVisible.value = true
}

async function genNext(s: StageProgressVO) {
  if (!clazzId.value) return
  genSeq.value = s.seq
  try {
    // 生成第 s.seq 阶段训练 = generateNext(s.seq - 1)
    const r: StageAdvanceResultVO = await generateNextStage(clazzId.value, s.seq - 1, {})
    ElMessage.success(r.message || '已生成训练')
    await loadProgress()
  } catch {
    // 拦截器已提示
  } finally {
    genSeq.value = null
  }
}

async function advance(s: StageProgressVO) {
  if (!clazzId.value || !progress.value) return
  const next = progress.value.stages.find((x) => x.seq === s.seq + 1)
  const willGen = !!next && !next.trainPlanId
  const tip = willGen
    ? `确认推进到第 ${s.seq + 1} 阶段，并顺便生成第 ${s.seq + 1} 阶段训练？`
    : `确认推进到第 ${s.seq + 1} 阶段？`
  try {
    await ElMessageBox.confirm(tip, '确认推进', { type: 'warning' })
  } catch {
    return
  }
  advSeq.value = s.seq
  try {
    const r: StageAdvanceResultVO = await advanceClazzStage(clazzId.value, s.seq, { generateNext: willGen })
    ElMessage.success(r.message || '已推进')
    await loadProgress()
  } catch {
    // 拦截器已提示
  } finally {
    advSeq.value = null
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="班级教学计划 · 进度看板" width="920px" top="6vh" destroy-on-close>
    <el-form label-width="90px" class="bind-row">
      <el-form-item label="班级">
        <el-select v-model="clazzId" filterable placeholder="选择班级" style="width: 220px" @change="onClazzChange">
          <el-option v-for="c in clazzOptions" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
        <el-button class="ml" size="default" @click="loadProgress">刷新</el-button>
      </el-form-item>
      <el-form-item label="教学计划">
        <el-select
          v-model="pickedPlanId"
          filterable
          clearable
          placeholder="选择要挂载的教学计划"
          style="width: 300px"
        >
          <el-option
            v-for="p in planOptions"
            :key="p.id"
            :label="`${p.title}（${p.scope === 'teacher' ? '个人' : '共享'}·${p.stageCount} 阶段）`"
            :value="p.id"
          />
        </el-select>
        <el-button class="ml" type="primary" :loading="binding" :disabled="!clazzId || !pickedPlanId" @click="bind">
          {{ progress?.teachPlanId ? '切换' : '挂载' }}
        </el-button>
        <el-button v-if="progress?.teachPlanId" type="danger" plain @click="unbind">解绑</el-button>
      </el-form-item>
    </el-form>

    <el-divider />

    <div v-loading="loading">
      <div v-if="!progress?.bound" class="muted">该班级当前未挂载教学计划，请选择并「挂载」后查看进度看板。</div>
      <template v-else>
        <div class="cur-head">
          <b>{{ progress.teachPlanTitle }}</b>
          <el-tag size="small" effect="plain" class="ml">
            当前：第 {{ progress.currentStageSeq }} 阶段
          </el-tag>
          <span class="muted ml">共 {{ progress.stageCount }} 阶段 · {{ progress.totalStudents }} 名学生</span>
          <el-button class="ml" size="small" plain :icon="DataLine" @click="openCompare">多班对比</el-button>
        </div>

        <el-alert
          v-if="currentStageWarning"
          :title="currentStageWarning"
          type="warning"
          :closable="false"
          show-icon
          class="warn-alert"
        />

        <el-steps :active="(progress.currentStageSeq || 1) - 1" align-center finish-status="success" class="steps">
          <el-step v-for="s in progress.stages" :key="s.seq" :title="`第 ${s.seq} 阶段`" :description="s.title" />
        </el-steps>

        <div class="stage-cards">
          <el-card
            v-for="s in progress.stages"
            :key="s.seq"
            shadow="never"
            class="stage-card"
            :class="{ cur: s.current }"
          >
            <div class="sc-head">
              <span class="sc-title">第 {{ s.seq }} 阶段 · {{ s.title }}</span>
              <el-tag size="small" :type="statusTagType(s.status)" effect="plain">{{ statusText(s.status) }}</el-tag>
              <el-tag v-if="s.current" size="small" type="primary" effect="dark" class="ml">当前</el-tag>
            </div>

            <div class="sc-row">
              <span class="muted">对应训练：</span>
              <span v-if="s.trainPlanId">
                {{ s.trainPlanTitle || `#${s.trainPlanId}` }}
              </span>
              <span v-else class="muted">未生成</span>
            </div>

            <div v-if="s.summary" class="sc-row">
              <el-tag size="small" effect="plain" class="kind-tag">{{ typeLabel(s.summary.type) }}</el-tag>
              <span :class="s.summary.canAdvance ? 'ok' : 'warn'">
                {{ s.summary.judged ? '' : '⚠ ' }}{{ s.summary.message }}
              </span>
            </div>

            <div class="sc-actions">
              <el-button size="small" :disabled="!s.trainPlanId" @click="openDetail(s)">查看明细</el-button>
              <el-button
                v-if="canGenerate(s)"
                size="small"
                type="primary"
                plain
                :loading="genSeq === s.seq"
                @click="genNext(s)"
              >
                生成训练
              </el-button>
              <el-button
                v-if="!isLast(s) && s.status !== 'passed'"
                size="small"
                type="success"
                :disabled="!canAdvance(s)"
                :loading="advSeq === s.seq"
                @click="advance(s)"
              >
                确认推进
              </el-button>
              <span v-if="!isLast(s) && s.status !== 'passed' && !canAdvance(s) && s.summary?.judged" class="muted">
                未达标
              </span>
            </div>
          </el-card>
        </div>
      </template>
    </div>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>

    <!-- 达标明细 -->
    <el-dialog v-model="detailVisible" :title="detailStage ? `第 ${detailStage.seq} 阶段 · 达标明细` : '达标明细'" width="760px" append-to-body>
      <template v-if="detailStage">
        <div class="detail-head">
          <span>{{ detailStage.title }}</span>
          <span v-if="detailStage.summary" class="muted ml">{{ detailStage.summary.message }}</span>
        </div>
        <el-table :data="detailStudents" size="small" max-height="440" :row-class-name="detailRowClass">
          <el-table-column prop="username" label="学生" min-width="120" />
          <el-table-column label="必做" width="70" align="right">
            <template #default="{ row }">{{ row.requiredCount }}</template>
          </el-table-column>
          <el-table-column label="已 AC" width="80" align="right">
            <template #default="{ row }">{{ row.solvedCount }}</template>
          </el-table-column>
          <el-table-column label="通过率" min-width="150">
            <template #default="{ row }">
              <el-progress :percentage="Math.round((row.ratio || 0) * 100)" :stroke-width="12" />
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.passed" size="small" type="success" effect="plain">达标</el-tag>
              <el-tag v-else-if="row.lagging" size="small" type="danger" effect="dark">明显掉队</el-tag>
              <el-tag v-else size="small" type="danger" effect="plain">未达标</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="还差哪几题" min-width="220">
            <template #default="{ row }">
              <template v-if="(row.missing || []).length">
                <RLink
                  v-for="m in row.missing"
                  :key="m.problemId"
                  :to="`/problems/${m.pid}`"
                  class="miss-link miss-link-warning"
                >{{ m.pid || `#${m.problemId}` }}</RLink>
              </template>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-dialog>
  </el-dialog>

  <TeachPlanCompareDialog ref="cmpRef" />
</template>

<style scoped>
.muted {
  color: var(--oj-text-muted);
}
.ml {
  margin-left: 8px;
}
.bind-row {
  margin-bottom: -10px;
}
.cur-head {
  margin-bottom: 12px;
}
.steps {
  margin: 8px 0 16px;
}
.stage-cards {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.stage-card {
  border: 1px solid var(--el-border-color-lighter);
}
.stage-card.cur {
  border-color: var(--el-color-primary);
}
.sc-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
.sc-title {
  font-weight: 600;
}
.sc-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
  flex-wrap: wrap;
}
.sc-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
  flex-wrap: wrap;
}
.kind-tag {
  flex-shrink: 0;
}
.ok {
  color: var(--el-color-success);
}
.warn {
  color: var(--el-color-warning);
}
.detail-head {
  margin-bottom: 10px;
}
.miss-tag {
  margin: 2px 4px 2px 0;
}
.miss-link {
  margin: 2px 6px 2px 0;
}
.miss-link-warning {
  color: var(--el-color-warning);
}
.warn-alert {
  margin-bottom: 12px;
}
:deep(.row-lagging) {
  background: var(--el-color-danger-light-9);
}
:deep(.row-notpassed) {
  background: var(--el-color-warning-light-9);
}
</style>
