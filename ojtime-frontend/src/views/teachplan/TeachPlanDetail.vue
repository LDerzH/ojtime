<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowDown, ArrowUp, ArrowLeft, CopyDocument, DataLine, Delete, Download, Plus, Upload } from '@element-plus/icons-vue'
import { listTags } from '@/api/problem'
import { listEnabledGrades } from '@/api/grade'
import { exportTeachPlan, getTeachPlan, saveTeachPlanStages, updateTeachPlan } from '@/api/teachPlan'
import type { GradeVO, ProblemTag, TeachPlanStageItemDTO, TeachPlanVO } from '@/types/api'
import { downloadBlob } from '@/utils/download'
import TeachPlanImportDialog from './TeachPlanImportDialog.vue'
import TeachPlanCopyDialog from './TeachPlanCopyDialog.vue'
import TeachPlanCompareDialog from './TeachPlanCompareDialog.vue'
import RLink from '@/components/RLink.vue'
import { useGoBack } from '@/composables/useGoBack'

/**
 * 教学计划详情（155 Slice1）：编辑计划信息 + 阶段列表（增删改、排序、知识点、难度、课时）。
 */
const route = useRoute()
const router = useRouter()
const planId = Number(route.params.id)
const { goBack } = useGoBack('/teach-plans')

interface StageEdit {
  id: number | null
  title: string
  objective: string
  tagIds: number[]
  difficultyMin: number | null
  difficultyMax: number | null
  lessonCount: number
  problemsPerLesson: number
  passRule: string
}

const loading = ref(false)
const savingMeta = ref(false)
const savingStages = ref(false)
const editable = ref(true)
const tags = ref<ProblemTag[]>([])
const grades = ref<GradeVO[]>([])
const importRef = ref<InstanceType<typeof TeachPlanImportDialog> | null>(null)
const copyRef = ref<InstanceType<typeof TeachPlanCopyDialog> | null>(null)
const cmpRef = ref<InstanceType<typeof TeachPlanCompareDialog> | null>(null)
const metaVORef = ref<TeachPlanVO | null>(null)

const meta = reactive({
  title: '',
  term: '' as string | null,
  gradeId: null as number | null,
  description: '' as string | null,
  scope: 'site' as 'site' | 'teacher',
  ownerName: '',
})

const stages = ref<StageEdit[]>([])

function emptyStage(): StageEdit {
  return {
    id: null,
    title: '',
    objective: '',
    tagIds: [],
    difficultyMin: 1,
    difficultyMax: 5,
    lessonCount: 1,
    problemsPerLesson: 2,
    passRule: '',
  }
}

async function load() {
  loading.value = true
  try {
    const p = await getTeachPlan(planId)
    metaVORef.value = p
    meta.title = p.title
    meta.term = p.term ?? ''
    meta.gradeId = p.gradeId ?? null
    meta.description = p.description ?? ''
    meta.scope = p.scope
    meta.ownerName = p.ownerName ?? ''
    editable.value = p.editable !== false
    stages.value = (p.stages || []).map((s) => ({
      id: s.id,
      title: s.title,
      objective: s.objective ?? '',
      tagIds: [...(s.tagIds || [])],
      difficultyMin: s.difficultyMin ?? null,
      difficultyMax: s.difficultyMax ?? null,
      lessonCount: s.lessonCount ?? 1,
      problemsPerLesson: s.problemsPerLesson ?? 2,
      passRule: s.passRule ?? '',
    }))
  } catch {
    // 拦截器已提示
  } finally {
    loading.value = false
  }
}

function addStage() {
  stages.value.push(emptyStage())
}

function removeStage(idx: number) {
  stages.value.splice(idx, 1)
}

function moveStage(idx: number, delta: number) {
  const j = idx + delta
  if (j < 0 || j >= stages.value.length) return
  const arr = stages.value
  const t = arr[idx]
  arr[idx] = arr[j]
  arr[j] = t
}

async function saveMeta() {
  if (!meta.title.trim()) {
    ElMessage.warning('标题不能为空')
    return
  }
  savingMeta.value = true
  try {
    await updateTeachPlan(planId, {
      title: meta.title.trim(),
      term: meta.term || null,
      gradeId: meta.gradeId,
      description: meta.description || null,
      scope: meta.scope,
    })
    ElMessage.success('已保存')
  } catch {
    // 拦截器已提示
  } finally {
    savingMeta.value = false
  }
}

async function saveStages() {
  for (let i = 0; i < stages.value.length; i++) {
    const s = stages.value[i]
    if (!s.title.trim()) {
      ElMessage.warning(`第 ${i + 1} 个阶段名称不能为空`)
      return
    }
    if (
      s.difficultyMin != null &&
      s.difficultyMax != null &&
      s.difficultyMin > s.difficultyMax
    ) {
      ElMessage.warning(`第 ${i + 1} 个阶段难度下界不能大于上界`)
      return
    }
  }
  savingStages.value = true
  try {
    const payload: TeachPlanStageItemDTO[] = stages.value.map((s) => ({
      id: s.id,
      title: s.title.trim(),
      objective: s.objective || null,
      tagIds: s.tagIds,
      difficultyMin: s.difficultyMin,
      difficultyMax: s.difficultyMax,
      lessonCount: s.lessonCount,
      problemsPerLesson: s.problemsPerLesson,
      passRule: s.passRule || null,
    }))
    await saveTeachPlanStages(planId, payload)
    ElMessage.success('阶段已保存')
    await load()
  } catch {
    // 拦截器已提示
  } finally {
    savingStages.value = false
  }
}

function copyPlan() {
  if (metaVORef.value) copyRef.value?.open(metaVORef.value)
}

async function exportPlan() {
  try {
    const blob = await exportTeachPlan(planId)
    downloadBlob(blob, `教学计划-${meta.title}.xlsx`)
  } catch {
    // 拦截器已提示
  }
}

function openCompare() {
  cmpRef.value?.open(planId)
}

function onCopied(np: TeachPlanVO) {
  router.push(`/teach-plans/${np.id}`)
}

async function removePlan() {
  try {
    await ElMessageBox.confirm(`确认删除教学计划「${meta.title}」？`, '删除', { type: 'warning' })
  } catch {
    return
  }
  const { deleteTeachPlan: del } = await import('@/api/teachPlan')
  try {
    await del(planId)
    ElMessage.success('已删除')
    router.push('/teach-plans')
  } catch {
    // 拦截器已提示
  }
}

onMounted(async () => {
  try {
    tags.value = (await listTags()).filter((t) => t.dimension === 'knowledge' && t.isLeaf)
  } catch {
    tags.value = []
  }
  try {
    grades.value = await listEnabledGrades()
  } catch {
    grades.value = []
  }
  await load()
})
</script>

<template>
  <div class="teach-plan-detail" v-loading="loading">
    <div class="page-head">
      <el-button class="back-link" text :icon="ArrowLeft" @click="goBack">← 返回列表</el-button>
      <div class="head-row">
        <h1 class="page-title">{{ meta.title || '教学计划' }}</h1>
        <div class="head-actions">
          <el-button plain :icon="DataLine" @click="openCompare">班级对比</el-button>
          <el-button plain :icon="Download" @click="exportPlan">导出</el-button>
          <el-button plain :icon="CopyDocument" @click="copyPlan">复制</el-button>
          <el-button plain :icon="Upload" :disabled="!editable" @click="importRef?.open({ planId })">
            导入到本计划
          </el-button>
          <el-button v-if="editable" type="danger" plain @click="removePlan">删除</el-button>
        </div>
      </div>
    </div>

    <el-card shadow="never" class="card">
      <template #header><b>基本信息</b></template>
      <el-form label-width="90px" :disabled="!editable">
        <el-form-item label="标题">
          <el-input v-model="meta.title" maxlength="200" />
        </el-form-item>
        <el-form-item label="学期">
          <el-input v-model="meta.term" placeholder="如：2026-秋" style="max-width: 240px" />
        </el-form-item>
        <el-form-item label="适用年级">
          <el-select v-model="meta.gradeId" clearable placeholder="不指定" style="max-width: 240px">
            <el-option v-for="g in grades" :key="g.id" :label="g.name" :value="g.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="总说明">
          <el-input v-model="meta.description" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="共享范围">
          <el-radio-group v-model="meta.scope">
            <el-radio-button value="site">站点共享</el-radio-button>
            <el-radio-button value="teacher">仅个人</el-radio-button>
          </el-radio-group>
          <span class="muted ml">创建者：{{ meta.ownerName || '-' }}</span>
        </el-form-item>
        <el-form-item>
          <el-button v-if="editable" type="primary" :loading="savingMeta" @click="saveMeta">保存信息</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="card">
      <template #header>
        <div class="stages-head">
          <b>阶段列表（按顺序推进）</b>
          <div>
            <el-button v-if="editable" plain :icon="Plus" @click="addStage">新增阶段</el-button>
            <el-button v-if="editable" type="primary" :loading="savingStages" @click="saveStages">
              保存阶段
            </el-button>
          </div>
        </div>
      </template>

      <div v-if="!stages.length" class="empty">还没有阶段，点「新增阶段」或「导入到本计划」开始。</div>

      <div v-for="(s, i) in stages" :key="i" class="stage-row">
        <div class="stage-head">
          <span class="stage-seq">第 {{ i + 1 }} 阶段</span>
          <div class="stage-ops">
            <el-button size="small" text :icon="ArrowUp" :disabled="!editable || i === 0" @click="moveStage(i, -1)" />
            <el-button
              size="small"
              text
              :icon="ArrowDown"
              :disabled="!editable || i === stages.length - 1"
              @click="moveStage(i, 1)"
            />
            <el-button size="small" text type="danger" :icon="Delete" :disabled="!editable" @click="removeStage(i)" />
          </div>
        </div>
        <el-form label-width="90px" :disabled="!editable">
          <el-form-item label="名称">
            <el-input v-model="s.title" maxlength="200" placeholder="如：第 3 阶段 · 循环与数组" />
          </el-form-item>
          <el-form-item label="教学目标">
            <el-input v-model="s.objective" type="textarea" :rows="2" placeholder="自然语言，喂给 AI + 给老师看" />
          </el-form-item>
          <el-form-item label="知识点">
            <el-select
              v-model="s.tagIds"
              multiple
              collapse-tags
              clearable
              filterable
              placeholder="选择知识点标签（可多选）"
              class="wide"
            >
              <el-option v-for="t in tags" :key="t.id" :label="t.name" :value="t.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="难度区间">
            <el-select v-model="s.difficultyMin" clearable class="num">
              <el-option v-for="d in 10" :key="d" :label="String(d)" :value="d" />
            </el-select>
            <span class="tilde">~</span>
            <el-select v-model="s.difficultyMax" clearable class="num">
              <el-option v-for="d in 10" :key="d" :label="String(d)" :value="d" />
            </el-select>
            <span class="hint">（1 最易，10 最难）</span>
          </el-form-item>
          <el-form-item label="课时 / 题量">
            <el-input-number v-model="s.lessonCount" :min="1" :max="30" />
            <span class="tilde">次课，每次</span>
            <el-input-number v-model="s.problemsPerLesson" :min="1" :max="20" />
            <span class="tilde">题</span>
          </el-form-item>
        </el-form>
      </div>
    </el-card>

    <TeachPlanImportDialog ref="importRef" @success="load" />
    <TeachPlanCopyDialog ref="copyRef" @success="onCopied" />
    <TeachPlanCompareDialog ref="cmpRef" />
  </div>
</template>

<style scoped>
.teach-plan-detail {
  min-height: 300px;
}
.page-head {
  margin-bottom: 18px;
}
.back-link {
  color: var(--el-text-color-regular);
  font-size: 14px;
  margin-bottom: 8px;
  display: inline-block;
}
.back-link:hover {
  color: var(--el-color-primary);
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
  margin: 8px 0 0;
  font-size: 28px;
  font-weight: 700;
  color: var(--oj-text);
}
.card {
  margin-bottom: 18px;
}
.stages-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.stage-row {
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  padding: 12px 14px 2px;
  margin-bottom: 14px;
}
.stage-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}
.stage-seq {
  font-weight: 600;
  color: var(--oj-text);
}
.muted {
  color: var(--oj-text-muted);
}
.wide {
  width: 100%;
}
.num {
  width: 84px;
}
.tilde {
  margin: 0 8px;
  color: var(--oj-text-muted);
}
.hint {
  margin-left: 10px;
  color: var(--oj-text-muted);
  font-size: 13px;
}
.ml {
  margin-left: 12px;
}
.empty {
  color: var(--oj-text-muted);
  padding: 12px 0;
}
</style>
