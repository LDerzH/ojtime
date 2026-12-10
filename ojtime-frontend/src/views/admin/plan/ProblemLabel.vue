<script setup lang="ts">
/**
 * 教练端 · 题目标注（/admin/plan/label，权限 plan.label.manage）。
 *
 * - 服务端分页（默认 20/页），禁止全量拉题
 * - 过滤：知识点 / 档位（basic/adv）/ 关键字（题号或标题）/ 仅看未标注
 * - 单题标注：KpSelect + 档位选择；可取消标注
 * - 批量条：表格多选后统一标注（单事务语义由后端 /kp/batch 保证，全成功才提交）
 * - 难度批量转换：convert-difficulty 必须先 dryRun 预览，确认后才落库
 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Refresh, Search, SwitchButton } from '@element-plus/icons-vue'
import {
  batchSetProblemKp,
  convertDifficulty,
  listProblemLabels,
  listKps,
  removeProblemKp,
  setProblemKp,
  type DifficultyConvertVO,
  type KpVO,
  type ProblemKpRow,
} from '@/api/adminPlan'
import { KP_LEVEL_OPTIONS, KP_LEVEL_LABEL, type KpLevel } from '@/constants/plan'
import { difficultyTagStyle, formatDateTime } from '@/utils/format'
import KpSelect from './components/KpSelect.vue'

const PAGE_SIZE = 20

const loading = ref(false)
const kps = ref<KpVO[]>([])
const rows = ref<ProblemKpRow[]>([])
const total = ref(0)
const page = ref(1)

const filters = reactive({
  kpId: null as number | null,
  level: '' as '' | KpLevel,
  keyword: '',
  unlabeled: false,
})

async function loadKps() {
  try {
    kps.value = await listKps(false, false)
  } catch {
    // 拦截器统一提示；知识点下拉失败不阻塞题目列表
  }
}

async function loadPage() {
  loading.value = true
  try {
    const data = await listProblemLabels({
      kpId: filters.kpId ?? undefined,
      level: filters.level || undefined,
      keyword: filters.keyword?.trim() || undefined,
      unlabeled: filters.unlabeled || undefined,
      page: page.value,
      size: PAGE_SIZE,
    })
    rows.value = data.rows
    total.value = data.total
  } catch {
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  page.value = 1
  loadPage()
}

function handleReset() {
  filters.kpId = null
  filters.level = ''
  filters.keyword = ''
  filters.unlabeled = false
  page.value = 1
  loadPage()
}

function handlePageChange(p: number) {
  page.value = p
  loadPage()
}

onMounted(() => {
  // 两块数据独立容错：知识点下拉挂掉不影响题目表
  Promise.allSettled([loadKps(), loadPage()])
})

// ---------------------------------------------------------------------------
// 单题标注
// ---------------------------------------------------------------------------
const editVisible = ref(false)
const editSaving = ref(false)
const editing = ref<ProblemKpRow | null>(null)
const editForm = reactive({ kpId: null as number | null, level: 'basic' as KpLevel })

function openEdit(row: ProblemKpRow) {
  editing.value = row
  editForm.kpId = row.kpId
  editForm.level = (row.level as KpLevel) || 'basic'
  editVisible.value = true
}

async function handleEditSave() {
  if (!editing.value) return
  if (editForm.kpId == null) {
    ElMessage.warning('请先选择知识点')
    return
  }
  editSaving.value = true
  try {
    await setProblemKp(editing.value.problemId, editForm.kpId, editForm.level)
    ElMessage.success('标注已保存')
    editVisible.value = false
    await loadPage()
  } catch {
    // 拦截器统一提示
  } finally {
    editSaving.value = false
  }
}

async function handleRemove(row: ProblemKpRow) {
  try {
    await ElMessageBox.confirm(
      `确定取消「${row.pid} ${row.title}」的知识点标注吗？`,
      '取消标注',
      { confirmButtonText: '取消标注', cancelButtonText: '返回', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await removeProblemKp(row.problemId)
    ElMessage.success('已取消标注')
    await loadPage()
  } catch {
    // 拦截器统一提示
  }
}

// ---------------------------------------------------------------------------
// 批量标注
// ---------------------------------------------------------------------------
const selected = ref<ProblemKpRow[]>([])
const batchSaving = ref(false)
const batchForm = reactive({ kpId: null as number | null, level: 'basic' as KpLevel })

function onSelectionChange(sel: ProblemKpRow[]) {
  selected.value = sel
}

async function handleBatchApply() {
  if (!selected.value.length) return
  if (batchForm.kpId == null) {
    ElMessage.warning('请先选择要统一标注的知识点')
    return
  }
  try {
    await ElMessageBox.confirm(
      `将选中的 ${selected.value.length} 道题统一标注为所选知识点的「${KP_LEVEL_LABEL[batchForm.level]}」档？后端单事务处理，全部成功才生效。`,
      '批量标注确认',
      { confirmButtonText: '执行标注', cancelButtonText: '取消', type: 'info' },
    )
  } catch {
    return
  }
  batchSaving.value = true
  try {
    const items = selected.value.map((r) => ({
      problemId: r.problemId,
      kpId: batchForm.kpId as number,
      level: batchForm.level,
    }))
    const res = await batchSetProblemKp(items)
    ElMessage.success(`批量标注完成：请求 ${res.requested} 道，写入 ${res.written} 道`)
    selected.value = []
    await loadPage()
  } catch {
    // 拦截器统一提示
  } finally {
    batchSaving.value = false
  }
}

// ---------------------------------------------------------------------------
// 难度批量转换（先 dryRun 预览，再确认落库）
// ---------------------------------------------------------------------------
const convertVisible = ref(false)
const convertSaving = ref(false)
const convertThreshold = ref<number | undefined>(undefined)
const convertResult = ref<DifficultyConvertVO | null>(null)

function openConvert() {
  convertThreshold.value = undefined
  convertResult.value = null
  convertVisible.value = true
}

async function runPreview() {
  convertSaving.value = true
  try {
    convertResult.value = await convertDifficulty(convertThreshold.value ?? null, true)
  } catch {
    convertResult.value = null
  } finally {
    convertSaving.value = false
  }
}

async function runApply() {
  if (!convertResult.value) return
  try {
    await ElMessageBox.confirm(
      `预览将改动 ${convertResult.value.changed} 道题的档位，确认正式执行？`,
      '难度转换落库',
      { confirmButtonText: '确认执行', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  convertSaving.value = true
  try {
    const vo = await convertDifficulty(convertThreshold.value ?? null, false)
    convertResult.value = vo
    ElMessage.success(`已执行：实际更新 ${vo.updated} 道题`)
    await loadPage()
  } catch {
    // 拦截器统一提示
  } finally {
    convertSaving.value = false
  }
}

function levelTagType(level: string | null): 'success' | 'warning' | 'info' {
  if (level === 'basic') return 'success'
  if (level === 'adv') return 'warning'
  return 'info'
}

/** 难度转换预览行只带 kpId，知识点名从本地清单映射 */
function kpNameOf(kpId: number): string {
  return kps.value.find((k) => k.id === kpId)?.name ?? `#${kpId}`
}
</script>

<template>
  <div class="problem-label vpage">
    <div class="page-head">
      <div>
        <div class="oj-eyebrow">problem.label</div>
        <h1 class="page-title">题目标注</h1>
        <p class="page-sub">
          把题目挂到精编知识点并区分基础/提高档；服务端分页，支持单题与批量标注、难度批量转换。
        </p>
      </div>
      <div class="head-actions">
        <el-button :icon="Refresh" :loading="loading" @click="loadPage">刷新</el-button>
        <el-button :icon="SwitchButton" @click="openConvert">难度批量转换</el-button>
      </div>
    </div>

    <!-- 过滤条件 -->
    <el-card shadow="never" class="filter-card">
      <div class="filter-row">
        <div class="filter-item filter-kp">
          <span class="filter-label">知识点</span>
          <KpSelect v-model="filters.kpId" :kps="kps" placeholder="全部知识点" />
        </div>
        <div class="filter-item">
          <span class="filter-label">档位</span>
          <el-select v-model="filters.level" placeholder="全部档位" clearable style="width: 130px">
            <el-option
              v-for="opt in KP_LEVEL_OPTIONS"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
        </div>
        <div class="filter-item">
          <span class="filter-label">关键字</span>
          <el-input
            v-model="filters.keyword"
            placeholder="题号 / 标题"
            clearable
            style="width: 200px"
            @keyup.enter="handleSearch"
          />
        </div>
        <el-checkbox v-model="filters.unlabeled">仅看未标注</el-checkbox>
        <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
        <el-button :icon="Refresh" @click="handleReset">重置</el-button>
      </div>
    </el-card>

    <!-- 批量标注条 -->
    <el-card v-if="selected.length" shadow="never" class="batch-card">
      <div class="batch-row">
        <span class="batch-count">已选 <b>{{ selected.length }}</b> 道题，统一标注为：</span>
        <div class="batch-kp">
          <KpSelect v-model="batchForm.kpId" :kps="kps" placeholder="选择知识点" />
        </div>
        <el-radio-group v-model="batchForm.level">
          <el-radio v-for="opt in KP_LEVEL_OPTIONS" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </el-radio>
        </el-radio-group>
        <el-button type="primary" :loading="batchSaving" @click="handleBatchApply">
          执行批量标注
        </el-button>
      </div>
    </el-card>

    <el-card shadow="never">
      <el-table
        v-loading="loading"
        :data="rows"
        stripe
        border
        row-key="problemId"
        @selection-change="onSelectionChange"
      >
        <el-table-column type="selection" width="46" reserve-selection />
        <el-table-column prop="pid" label="题号" width="110" />
        <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip />
        <el-table-column label="难度" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.difficulty != null" :style="difficultyTagStyle(row.difficulty)" size="small">
              {{ row.difficulty }}
            </el-tag>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="知识点 / 档位" min-width="200">
          <template #default="{ row }">
            <template v-if="row.kpId">
              <span class="kp-name">{{ row.kpName }}</span>
              <el-tag size="small" :type="levelTagType(row.level)" effect="plain" class="level-tag">
                {{ row.level ? KP_LEVEL_LABEL[row.level as KpLevel] : '—' }}
              </el-tag>
            </template>
            <el-tag v-else size="small" type="info" effect="plain">未标注</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="170">
          <template #default="{ row }">
            {{ row.updatedAt ? formatDateTime(row.updatedAt) : '—' }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="openEdit(row as ProblemKpRow)">
              {{ row.kpId ? '改标注' : '标注' }}
            </el-button>
            <el-button
              v-if="row.kpId"
              size="small"
              type="danger"
              plain
              :icon="Delete"
              @click="handleRemove(row as ProblemKpRow)"
            >
              取消
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="没有符合条件的题目" />
        </template>
      </el-table>

      <div class="pager">
        <el-pagination
          :current-page="page"
          :page-size="PAGE_SIZE"
          :total="total"
          layout="total, prev, pager, next, jumper"
          background
          @current-change="handlePageChange"
        />
      </div>
    </el-card>

    <!-- 单题标注 dialog -->
    <el-dialog
      v-model="editVisible"
      :title="editing ? `标注 · ${editing.pid} ${editing.title}` : '标注'"
      width="520px"
      destroy-on-close
    >
      <el-form label-width="92px">
        <el-form-item label="知识点" required>
          <KpSelect v-model="editForm.kpId" :kps="kps" placeholder="选择知识点" />
        </el-form-item>
        <el-form-item label="档位">
          <el-radio-group v-model="editForm.level">
            <el-radio v-for="opt in KP_LEVEL_OPTIONS" :key="opt.value" :value="opt.value">
              {{ opt.label }}
            </el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="editSaving" @click="handleEditSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 难度批量转换 dialog -->
    <el-dialog v-model="convertVisible" title="难度批量转换档位" width="760px" destroy-on-close>
      <el-alert type="info" :closable="false" show-icon class="convert-tip">
        按题目难度把已标注题的 basic/adv 档位重算一遍；难度为空的题跳过。请先预览，确认后再正式执行。
      </el-alert>
      <div class="convert-controls">
        <span class="filter-label">难度阈值（可选）</span>
        <el-input-number
          v-model="convertThreshold"
          :min="1"
          :max="9"
          controls-position="right"
          placeholder="留空用后端默认"
          class="threshold-input"
        />
        <el-button type="primary" :loading="convertSaving" @click="runPreview">
          预览（dryRun）
        </el-button>
        <el-button
          type="warning"
          :disabled="!convertResult"
          :loading="convertSaving"
          @click="runApply"
        >
          确认执行
        </el-button>
      </div>

      <template v-if="convertResult">
        <el-descriptions :column="3" border size="small" class="convert-stats">
          <el-descriptions-item label="扫描题数">{{ convertResult.scanned }}</el-descriptions-item>
          <el-descriptions-item label="将改动">{{ convertResult.changed }}</el-descriptions-item>
          <el-descriptions-item label="实际更新">{{ convertResult.updated }}</el-descriptions-item>
          <el-descriptions-item label="难度为空跳过">{{ convertResult.skippedNull }}</el-descriptions-item>
          <el-descriptions-item label="已删题跳过">{{ convertResult.skippedDeleted }}</el-descriptions-item>
          <el-descriptions-item label="本次模式">
            {{ convertResult.dryRun ? '预览（未落库）' : '已落库' }}
          </el-descriptions-item>
        </el-descriptions>
        <el-table :data="convertResult.rows" size="small" border max-height="320">
          <el-table-column prop="pid" label="题号" width="100" />
          <el-table-column prop="title" label="标题" min-width="160" show-overflow-tooltip />
          <el-table-column prop="kpId" label="知识点" min-width="120" show-overflow-tooltip>
            <template #default="{ row }">{{ kpNameOf(row.kpId) }}</template>
          </el-table-column>
          <el-table-column label="难度" width="70" align="center">
            <template #default="{ row }">{{ row.difficulty ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="档位变化" width="130" align="center">
            <template #default="{ row }">
              <el-tag size="small" type="info" effect="plain">{{ row.fromLevel }}</el-tag>
              <span class="arrow">→</span>
              <el-tag size="small" type="warning" effect="plain">{{ row.toLevel }}</el-tag>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 14px;
  color: var(--oj-text-muted);
}

.head-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.filter-card {
  margin-bottom: 14px;
}

.filter-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.filter-item {
  display: flex;
  align-items: center;
  gap: 8px;
}

.filter-kp {
  width: 260px;
}

.filter-label {
  font-size: 13px;
  color: var(--oj-text-muted);
  white-space: nowrap;
}

.batch-card {
  margin-bottom: 14px;
  border-color: var(--el-color-primary-light-5);
}

.batch-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.batch-count {
  font-size: 14px;
}

.batch-kp {
  width: 240px;
}

.kp-name {
  font-weight: 600;
  margin-right: 6px;
}

.level-tag {
  margin-right: 4px;
}

.muted {
  color: var(--oj-text-muted);
  font-size: 12px;
}

.pager {
  margin-top: 14px;
  display: flex;
  justify-content: flex-end;
}

.convert-tip {
  margin-bottom: 12px;
}

.convert-controls {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}

.threshold-input {
  width: 180px;
}

.convert-stats {
  margin-bottom: 12px;
}

.arrow {
  margin: 0 4px;
  color: var(--oj-text-muted);
}
</style>
