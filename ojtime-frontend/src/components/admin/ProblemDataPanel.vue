<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { UploadFile } from 'element-plus'
import { Delete, Download, Plus, Upload } from '@element-plus/icons-vue'
import {
  createProblemDataFile,
  deleteProblemDataFile,
  downloadProblemData,
  downloadProblemDataFile,
  getProblemData,
  saveProblemCaseScores,
  saveProblemSubtasks,
  uploadProblemData,
} from '@/api/problem'
import type { ProblemDataVO, SubtaskVO } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { formatDateTime } from '@/utils/format'
import { canDownloadProblemData, canEditProblemData } from '@/utils/perm'
import ProblemDataFileDialog from '@/components/admin/ProblemDataFileDialog.vue'

/** open() 的入参：题目 id + 判定「是否可编辑数据」所需信息 + 总分 */
export interface ProblemDataTarget {
  id: number
  ownerId?: number | null
  campusId?: number | null
  totalScore?: number | null
}

const emit = defineEmits<{
  (e: 'changed'): void
}>()

const userStore = useUserStore()

const dataProblemId = ref<number | null>(null)
/** 被编辑题目的 owner id / 校区 id（用于判定「是否可编辑该题数据」） */
const dataOwnerId = ref<number | null>(null)
const dataCampusId = ref<number | null>(null)
/** 题目总分（按测试点给分时默认分配依据） */
const dataTotalScore = ref(100)
const dataInfo = ref<ProblemDataVO | null>(null)
const dataFile = ref<File | null>(null)
const dataUploading = ref(false)
const dataProgress = ref(0)

/** 当前编辑中的各测试点分数草稿 */
const scoreDraft = ref<number[]>([])
const savingScores = ref(false)

/** 默认分配：总分平均到各点，余数「从后往前逐个 +1」给最后几个点。 */
function allocateScores(total: number, count: number): number[] {
  if (count <= 0) return []
  const t = Math.max(0, Math.floor(total))
  const base = Math.floor(t / count)
  const remainder = t % count
  const arr = new Array<number>(count).fill(base)
  for (let k = 0; k < remainder; k++) {
    arr[count - 1 - k] += 1
  }
  return arr
}

/** 按 dataInfo + 总分同步分数草稿：显式设置优先，否则用默认规则 */
function syncScoreDraft() {
  const n = dataInfo.value?.caseCount ?? 0
  const cs = dataInfo.value?.caseScores ?? []
  if (n > 0 && cs.length === n) {
    scoreDraft.value = [...cs]
  } else {
    scoreDraft.value = allocateScores(dataTotalScore.value, n)
  }
}

watch(dataInfo, syncScoreDraft)

// —— 子任务分组（阶段66）——
/** 子任务配置草稿 */
const subtaskDraft = ref<SubtaskVO[]>([])
const savingSubtasks = ref(false)

/** 按 dataInfo.subtasks 同步子任务草稿（深拷贝，避免直接改接口返回对象） */
function syncSubtaskDraft() {
  const list = dataInfo.value?.subtasks ?? []
  subtaskDraft.value = list.map((s) => ({
    id: s.id,
    score: s.score ?? 0,
    type: s.type ?? 'sum',
    if: [...(s.if ?? [])],
    cases: [...(s.cases ?? [])],
  }))
}

watch(dataInfo, syncSubtaskDraft)

/** 当前测试点序号列表（供子任务勾选） */
const caseIndexes = computed(() => dataCaseRows.value.map((r) => r.idx))

/** 第 i 个子任务可依赖的其它子任务 id（排除自身与空 id） */
function rowDepOptions(i: number): string[] {
  const self = (subtaskDraft.value[i]?.id ?? '').trim()
  return subtaskDraft.value
    .filter((_, j) => j !== i)
    .map((s) => (s.id ?? '').trim())
    .filter((id) => id.length > 0 && id !== self)
}

function addSubtask() {
  const used = new Set(subtaskDraft.value.map((s) => (s.id ?? '').trim()))
  let n = subtaskDraft.value.length + 1
  let id = n <= 26 ? String.fromCharCode(64 + n) : `S${n}`
  while (used.has(id)) {
    n += 1
    id = n <= 26 ? String.fromCharCode(64 + n) : `S${n}`
  }
  subtaskDraft.value.push({ id, score: 0, type: 'sum', if: [], cases: [] })
}

function removeSubtask(i: number) {
  const removedId = (subtaskDraft.value[i]?.id ?? '').trim()
  subtaskDraft.value.splice(i, 1)
  // 清理其它子任务对该 id 的依赖，避免保存时校验报错
  if (removedId) {
    for (const s of subtaskDraft.value) {
      s.if = (s.if ?? []).filter((d) => d !== removedId)
    }
  }
}

async function doSaveSubtasks(list: SubtaskVO[]) {
  if (dataProblemId.value == null) return
  savingSubtasks.value = true
  try {
    dataInfo.value = await saveProblemSubtasks(dataProblemId.value, list)
    ElMessage.success('子任务配置已保存')
    emit('changed')
  } catch {
    // 错误提示由 request 拦截器统一弹出（后端校验失败返回 400）
  } finally {
    savingSubtasks.value = false
  }
}

/** 保存子任务草稿（前端轻校验，完整校验由后端负责） */
async function saveSubtasks() {
  const cleaned = subtaskDraft.value.map((s) => ({
    id: (s.id ?? '').trim(),
    score: s.score ?? 0,
    type: s.type,
    if: [...(s.if ?? [])],
    cases: [...(s.cases ?? [])],
  })) as SubtaskVO[]
  for (const s of cleaned) {
    if (!s.id) {
      ElMessage.warning('子任务 id 不能为空')
      return
    }
    if (s.score == null || s.score < 0) {
      ElMessage.warning('子任务满分必须为非负整数')
      return
    }
  }
  if (new Set(cleaned.map((s) => s.id)).size !== cleaned.length) {
    ElMessage.warning('子任务 id 不能重复')
    return
  }
  await doSaveSubtasks(cleaned)
}

/** 清空子任务配置，回退阶段62 默认规则 */
async function clearSubtasks() {
  await doSaveSubtasks([])
}

/** 载入指定题目的测试数据（供父组件在打开内嵌面板 / 切换 tab 时调用） */
async function open(target: ProblemDataTarget) {
  dataProblemId.value = target.id
  dataOwnerId.value = target.ownerId ?? null
  dataCampusId.value = target.campusId ?? null
  dataTotalScore.value = target.totalScore && target.totalScore > 0 ? target.totalScore : 100
  dataInfo.value = null
  dataFile.value = null
  dataUploading.value = false
  dataProgress.value = 0
  scoreDraft.value = []
  subtaskDraft.value = []
  await loadDataInfo()
}

async function loadDataInfo() {
  if (dataProblemId.value == null) return
  try {
    dataInfo.value = await getProblemData(dataProblemId.value)
  } catch {
    // 无测试数据时后端返回 404，这里保持 null，界面显示「暂无测试数据」
    dataInfo.value = null
  }
}

function onDataFileChange(file: UploadFile) {
  dataFile.value = (file.raw as File) ?? null
}

function onDataFileRemove() {
  dataFile.value = null
}

async function doUploadData() {
  if (dataProblemId.value == null || !dataFile.value) return
  dataUploading.value = true
  dataProgress.value = 0
  try {
    const res = await uploadProblemData(dataProblemId.value, dataFile.value, (p) => {
      dataProgress.value = p
    })
    ElMessage.success(`上传成功：版本 v${res.version}，测试点 ${res.caseCount} 个`)
    dataInfo.value = res
    dataFile.value = null
    emit('changed')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    dataUploading.value = false
  }
}

/** 是否可编辑测试数据：problem.data+可写本题，或学生数据协作 problem.data.campus（本校区） */
const canEditData = computed(() =>
  canEditProblemData(
    userStore.permissions,
    dataOwnerId.value,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    dataCampusId.value,
  ),
)

/** 是否可下载测试数据：员工限本校区或校级（problem.view.school）/站长；其余同可编辑判定 */
const canDownloadData = computed(() =>
  canDownloadProblemData(
    userStore.permissions,
    dataOwnerId.value,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    dataCampusId.value,
    userStore.userInfo?.isOwner === true,
  ),
)

/** 当前是否交互题数据（交互题只有 .in，无 .out） */
const isInteractiveData = computed(() => dataInfo.value?.checkerType === 'interactive')

interface DataFileCell {
  name: string
  size: number
  lines: number | null
}

interface DataCaseRow {
  idx: number
  inFile: DataFileCell | null
  outFile: DataFileCell | null
}

/** 按测试点号把 .in / .out 归组，方便成对查看与删除 */
const dataCaseRows = computed<DataCaseRow[]>(() => {
  const map = new Map<number, DataCaseRow>()
  for (const f of dataInfo.value?.fileInfos ?? []) {
    const dot = f.name.lastIndexOf('.')
    const idx = Number(f.name.slice(0, dot))
    const ext = f.name.slice(dot + 1)
    let row = map.get(idx)
    if (!row) {
      row = { idx, inFile: null, outFile: null }
      map.set(idx, row)
    }
    const cell: DataFileCell = { name: f.name, size: f.size, lines: f.lines }
    if (ext === 'in' || ext === 'IN') row.inFile = cell
    else if (ext === 'out' || ext === 'OUT' || ext === 'ans' || ext === 'ANS') row.outFile = cell
  }
  return [...map.values()].sort((a, b) => a.idx - b.idx)
})

/** 非 in/out/ans 的其他文件，单独列出 */
const otherDataFiles = computed(() =>
  (dataInfo.value?.fileInfos ?? []).filter((f) => {
    const ext = f.name.slice(f.name.lastIndexOf('.') + 1).toLowerCase()
    return ext !== 'in' && ext !== 'out' && ext !== 'ans'
  }),
)

/** 分数是否为显式设置（否则为默认规则算出） */
const hasExplicitScores = computed(() => {
  const n = dataInfo.value?.caseCount ?? 0
  return n > 0 && (dataInfo.value?.caseScores?.length ?? 0) === n
})

/** 最终分数列表（供表格展示，长度 = 测试点数） */
const effectiveScores = computed(() => {
  const n = dataInfo.value?.caseCount ?? 0
  if (n <= 0) return []
  if (hasExplicitScores.value) return dataInfo.value!.caseScores.slice()
  return allocateScores(dataTotalScore.value, n)
})

/** 保存分数草稿（全量覆盖） */
async function doSaveScores(scores: number[]) {
  if (dataProblemId.value == null) return
  savingScores.value = true
  try {
    dataInfo.value = await saveProblemCaseScores(dataProblemId.value, scores)
    ElMessage.success('测试点分数已保存')
    emit('changed')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    savingScores.value = false
  }
}

/** 保存当前草稿 */
async function saveScores() {
  if (scoreDraft.value.some((v) => v == null || v < 0)) {
    ElMessage.warning('测试点分数必须为非负整数')
    return
  }
  await doSaveScores([...scoreDraft.value])
}

/** 按总分重算（默认规则）并保存 */
async function recalcScores() {
  const n = dataInfo.value?.caseCount ?? 0
  if (n <= 0) return
  scoreDraft.value = allocateScores(dataTotalScore.value, n)
  await doSaveScores([...scoreDraft.value])
}

/** 清空显式设置，回退默认规则 */
async function resetScores() {
  await doSaveScores([])
}

function formatBytes(n: number): string {
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  return `${(n / 1024 / 1024).toFixed(2)} MB`
}

// —— 预览/编辑对话框（子组件）——
const fileDialogRef = ref<InstanceType<typeof ProblemDataFileDialog> | null>(null)

/** 触发浏览器下载（Blob → 临时 a 标签） */
function triggerBlobDownload(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  URL.revokeObjectURL(url)
}

const downloadingAll = ref(false)

/** 下载整套测试数据 zip */
async function doDownloadAll() {
  if (dataProblemId.value == null) return
  downloadingAll.value = true
  try {
    const blob = await downloadProblemData(dataProblemId.value)
    triggerBlobDownload(blob, `${dataProblemId.value}-data-v${dataInfo.value?.version ?? 0}.zip`)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    downloadingAll.value = false
  }
}

const downloadingFile = ref<string | null>(null)

/** 下载单个测试数据文件 */
async function doDownloadFile(name: string) {
  if (dataProblemId.value == null) return
  downloadingFile.value = name
  try {
    const blob = await downloadProblemDataFile(dataProblemId.value, name)
    triggerBlobDownload(blob, name)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    downloadingFile.value = null
  }
}

function openFileDialog(name: string) {
  fileDialogRef.value?.open(name)
}

/** 单文件保存成功：刷新数据信息并通知父级 */
async function onFileSaved() {
  await loadDataInfo()
  emit('changed')
}

// —— 新增测试点 ——
const addDialogVisible = ref(false)
const addIndex = ref(1)
const addIn = ref('')
const addOut = ref('')
const addSaving = ref(false)

function openAddDialog() {
  const rows = dataCaseRows.value
  addIndex.value = (rows.length ? rows[rows.length - 1].idx : 0) + 1
  addIn.value = ''
  addOut.value = ''
  addDialogVisible.value = true
}

async function doAddCase() {
  if (dataProblemId.value == null) return
  const idx = Number(addIndex.value)
  if (!Number.isInteger(idx) || idx <= 0) {
    ElMessage.warning('测试点号必须为正整数')
    return
  }
  addSaving.value = true
  try {
    dataInfo.value = await createProblemDataFile(
      dataProblemId.value,
      `${idx}.in`,
      addIn.value,
      isInteractiveData.value ? undefined : addOut.value,
    )
    ElMessage.success(`测试点 ${idx} 已新增`)
    addDialogVisible.value = false
    emit('changed')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    addSaving.value = false
  }
}

// —— 删除测试点（成对删除） ——
async function removeCase(row: DataCaseRow) {
  if (dataProblemId.value == null || !row.inFile) return
  try {
    await ElMessageBox.confirm(
      `确认删除测试点 ${row.idx}？（${row.inFile.name}${
        row.outFile ? ` 与 ${row.outFile.name} 将一并删除` : ' 将被删除'
      }）`,
      '删除测试点',
      { type: 'warning' },
    )
  } catch {
    return
  }
  try {
    dataInfo.value = await deleteProblemDataFile(dataProblemId.value, row.inFile.name)
    ElMessage.success(`测试点 ${row.idx} 已删除`)
    emit('changed')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

defineExpose({ open })
</script>

<template>
  <div class="problem-data-panel">
    <template v-if="dataInfo">
      <div class="data-toolbar">
        <el-descriptions :column="5" border size="small" style="flex: 1">
          <el-descriptions-item label="版本">
            v{{ dataInfo.version }}
            <el-tooltip content="保存测试文件、分值或子任务会生成新版本。历史成绩保留，需另行选择重测范围。">
              <span class="revision-note" tabindex="0">版本说明</span>
            </el-tooltip>
          </el-descriptions-item>
          <el-descriptions-item label="测试点">{{ dataInfo.caseCount }}</el-descriptions-item>
          <el-descriptions-item label="校验">{{ dataInfo.checkerType }}</el-descriptions-item>
          <el-descriptions-item label="总分">{{ dataTotalScore }}</el-descriptions-item>
          <el-descriptions-item label="更新时间">{{ formatDateTime(dataInfo.createdAt) }}</el-descriptions-item>
        </el-descriptions>
        <el-button
          v-if="canDownloadData"
          type="success"
          :icon="Download"
          :loading="downloadingAll"
          @click="doDownloadAll"
        >
          下载全部 (zip)
        </el-button>
      </div>
      <div v-if="dataCaseRows.length" class="case-table">
        <el-table :data="dataCaseRows" size="small" border max-height="300">
          <el-table-column label="测试点" width="76" align="center">
            <template #default="{ row }">{{ row.idx }}</template>
          </el-table-column>
          <el-table-column label="输入 (.in)">
            <template #default="{ row }">
              <template v-if="row.inFile">
                <el-link type="primary" :underline="false" @click="openFileDialog(row.inFile.name)">
                  {{ row.inFile.name }}
                </el-link>
                <el-button
                  v-if="canDownloadData"
                  link
                  type="primary"
                  size="small"
                  :icon="Download"
                  :loading="downloadingFile === row.inFile.name"
                  class="file-dl-btn"
                  @click.stop="doDownloadFile(row.inFile.name)"
                >下载</el-button>
                <span class="cell-meta">
                  {{ formatBytes(row.inFile.size) }}<template v-if="row.inFile.lines != null"> · {{ row.inFile.lines }} 行</template>
                </span>
              </template>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column label="输出 (.out)">
            <template #default="{ row }">
              <template v-if="row.outFile">
                <el-link type="success" :underline="false" @click="openFileDialog(row.outFile.name)">
                  {{ row.outFile.name }}
                </el-link>
                <el-button
                  v-if="canDownloadData"
                  link
                  type="success"
                  size="small"
                  :icon="Download"
                  :loading="downloadingFile === row.outFile.name"
                  class="file-dl-btn"
                  @click.stop="doDownloadFile(row.outFile.name)"
                >下载</el-button>
                <span class="cell-meta">
                  {{ formatBytes(row.outFile.size) }}<template v-if="row.outFile.lines != null"> · {{ row.outFile.lines }} 行</template>
                </span>
              </template>
              <span v-else class="muted">{{ isInteractiveData ? '交互题无 .out' : '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="分数" width="150" align="center">
            <template #default="{ $index }">
              <el-input-number
                v-if="canEditData"
                v-model="scoreDraft[$index]"
                :min="0"
                :max="100000"
                size="small"
                controls-position="right"
                style="width: 118px"
              />
              <span v-else>{{ effectiveScores[$index] ?? 0 }}</span>
            </template>
          </el-table-column>
          <!-- @vue-generic {DataCaseRow} -->
          <el-table-column v-if="canEditData" label="操作" width="84" align="center">
            <template #default="{ row }">
              <el-button size="small" type="danger" text :icon="Delete" @click="removeCase(row)">
                删除
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        <div v-if="otherDataFiles.length" class="other-files">
          <span class="hint">其他文件：</span>
          <template v-for="f in otherDataFiles" :key="f.name">
            <el-link type="info" :underline="false" class="other-link" @click="openFileDialog(f.name)">
              {{ f.name }} ({{ formatBytes(f.size) }})
            </el-link>
            <el-button
              v-if="canDownloadData"
              link
              type="info"
              size="small"
              :icon="Download"
              :loading="downloadingFile === f.name"
              @click.stop="doDownloadFile(f.name)"
            >下载</el-button>
          </template>
        </div>
        <div v-if="canEditData" class="case-actions">
          <el-button size="small" :icon="Plus" @click="openAddDialog">新增测试点</el-button>
        </div>
        <div v-if="canEditData" class="score-actions">
          <el-button size="small" type="primary" :loading="savingScores" @click="saveScores">
            保存分数
          </el-button>
          <el-button size="small" :disabled="savingScores" @click="recalcScores">
            按总分重算（余数给后点）
          </el-button>
          <el-button
            size="small"
            :disabled="savingScores || !hasExplicitScores"
            @click="resetScores"
          >
            恢复默认
          </el-button>
          <span class="hint">
            默认：各点 = 总分平均分配，余数给后几个点；当前
            <template v-if="hasExplicitScores">已显式设置</template>
            <template v-else>按默认规则</template>
            ，合计 {{ effectiveScores.reduce((a, b) => a + b, 0) }} 分
          </span>
        </div>

        <!-- 子任务分组（阶段66） -->
        <div v-if="canEditData" class="subtask-section">
          <div class="subtask-head">
            <span class="section-title">子任务分组</span>
            <el-button size="small" :icon="Plus" @click="addSubtask">新增子任务</el-button>
          </div>
          <el-table v-if="subtaskDraft.length" :data="subtaskDraft" size="small" border>
            <el-table-column label="id" width="110">
              <template #default="{ row }">
                <el-input v-model="row.id" size="small" placeholder="如 A" />
              </template>
            </el-table-column>
            <el-table-column label="满分" width="120">
              <template #default="{ row }">
                <el-input-number
                  v-model="row.score"
                  :min="0"
                  :max="100000"
                  size="small"
                  controls-position="right"
                  style="width: 100px"
                />
              </template>
            </el-table-column>
            <el-table-column label="计分方式" width="130">
              <template #default="{ row }">
                <el-select v-model="row.type" size="small">
                  <el-option label="sum 求和" value="sum" />
                  <el-option label="min 最低分" value="min" />
                  <el-option label="max 最高分" value="max" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="依赖 if（全部满分才计分）" min-width="180">
              <template #default="{ $index }">
                <el-select
                  v-model="subtaskDraft[$index].if"
                  multiple
                  size="small"
                  placeholder="无依赖"
                  style="width: 100%"
                >
                  <el-option v-for="opt in rowDepOptions($index)" :key="opt" :label="opt" :value="opt" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="包含测试点" min-width="240">
              <template #default="{ row }">
                <el-checkbox-group v-model="row.cases" size="small">
                  <el-checkbox v-for="ci in caseIndexes" :key="ci" :value="ci">{{ ci }}</el-checkbox>
                </el-checkbox-group>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="80" align="center">
              <template #default="{ $index }">
                <el-button size="small" type="danger" text :icon="Delete" @click="removeSubtask($index)">
                  删除
                </el-button>
              </template>
            </el-table-column>
          </el-table>
          <div class="subtask-actions">
            <el-button size="small" type="primary" :loading="savingSubtasks" @click="saveSubtasks">
              保存子任务
            </el-button>
            <el-button
              size="small"
              :disabled="savingSubtasks || !(dataInfo?.subtasks?.length)"
              @click="clearSubtasks"
            >
              清空子任务（回退默认）
            </el-button>
            <span class="hint">
              未配置子任务时：按总分平均分配（余数给后点）。已配置时：题目得分 = Σ 各已计分子任务得分；
              每组按计分方式聚合组内各点得分（不超该组满分）；被依赖的前置组须全部满分，本组才计分。
            </span>
          </div>
        </div>
      </div>
    </template>
    <el-empty v-else description="暂无测试数据" :image-size="80" />

    <template v-if="canEditData">
      <el-divider />

      <div class="upload-row">
        <el-upload
          :auto-upload="false"
          :limit="1"
          accept=".zip"
          :on-change="onDataFileChange"
          :on-remove="onDataFileRemove"
        >
          <el-button :icon="Upload">选择 zip 文件</el-button>
        </el-upload>
        <el-button
          type="primary"
          :loading="dataUploading"
          :disabled="!dataFile"
          @click="doUploadData"
        >
          上传
        </el-button>
      </div>
      <el-progress v-if="dataUploading" :percentage="dataProgress" class="upload-progress" />
    </template>
    <div class="hint">
      测试数据应为 zip 压缩包，内含成对的 .in / .out 文件（如 1.in / 1.out）。
      交互题只需各测试点的 .in（无 .out），交互器单独上传。<br />
      点击上方文件名可在线预览{{ canEditData ? ' / 编辑' : '' }}单个测试点内容。
    </div>
  </div>

  <!-- 测试数据单文件预览 / 编辑 dialog -->
  <ProblemDataFileDialog
    ref="fileDialogRef"
    :problem-id="dataProblemId"
    :can-edit="canEditData"
    :can-download="canDownloadData"
    @saved="onFileSaved"
  />

  <!-- 新增测试点 dialog -->
  <el-dialog v-model="addDialogVisible" title="新增测试点" width="720px" destroy-on-close>
    <el-form label-width="96px">
      <el-form-item label="测试点号">
        <el-input-number v-model="addIndex" :min="1" :max="999999" controls-position="right" />
        <span class="hint">将创建 {{ addIndex }}.in{{ isInteractiveData ? '' : ` 与 ${addIndex}.out` }}</span>
      </el-form-item>
      <el-form-item label=".in 内容">
        <el-input v-model="addIn" type="textarea" :rows="6" class="mono-input" placeholder="输入数据" />
      </el-form-item>
      <el-form-item v-if="!isInteractiveData" label=".out 内容">
        <el-input v-model="addOut" type="textarea" :rows="6" class="mono-input" placeholder="期望输出" />
      </el-form-item>
    </el-form>
    <div class="hint">
      非交互题必须保证 in/out 成对：若同号配对文件已存在则只新增缺失的那个，否则会同时创建两个。
    </div>
    <template #footer>
      <el-button @click="addDialogVisible = false">取消</el-button>
      <el-button
        type="primary"
        :loading="addSaving"
        :disabled="!addIn && !addOut"
        @click="doAddCase"
      >
        创建
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.revision-note { margin-left: 8px; color: var(--el-color-primary); cursor: help; font-size: 12px; }
.hint {
  color: #909399;
  font-size: 13px;
  margin-left: 8px;
}

.data-toolbar {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 8px;
}

.data-toolbar :deep(.el-descriptions) {
  margin: 0;
}

.file-dl-btn {
  margin-left: 4px;
}

.upload-row {
  display: flex;
  gap: 12px;
  align-items: center;
}

.upload-progress {
  margin-top: 12px;
}

/* 测试点文件列表（成对展示） */
.case-table {
  margin-top: 12px;
}

.cell-meta {
  margin-left: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.muted {
  color: var(--el-text-color-placeholder);
}

.other-files {
  margin-top: 8px;
}

.other-link {
  margin-right: 12px;
}

.case-actions {
  margin-top: 10px;
}

/* 子任务分组（阶段66） */
.subtask-section {
  margin-top: 16px;
}

.subtask-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}

.section-title {
  font-weight: 600;
}

.subtask-actions {
  margin-top: 10px;
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.mono-input :deep(textarea) {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 13px;
}
</style>
