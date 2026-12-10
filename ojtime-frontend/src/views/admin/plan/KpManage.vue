<script setup lang="ts">
/**
 * 教练端 · 知识点维护（/admin/plan/kps）。
 *
 * 读权限：plan.kp.manage 或 plan.board.view；写权限：plan.kp.manage。
 * - 知识点 CRUD + 前置关系维护（全量替换，后端环检测，错误 data 带环路径名称数组）
 * - 标签导入向导（KpImportDialog，dryRun 预览 / 落库两步）
 */
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Delete, Edit, Plus, Refresh, Upload } from '@element-plus/icons-vue'
import {
  createKp,
  deleteKp,
  extractCyclePath,
  listKps,
  updateKp,
  type KpVO,
} from '@/api/adminPlan'
import { PLAN_PERMS } from '@/constants/plan'
import { useUserStore } from '@/stores/user'
import KpSelect from './components/KpSelect.vue'
import KpImportDialog from './KpImportDialog.vue'

const userStore = useUserStore()
const canManage = () => userStore.can(PLAN_PERMS.kpManage)

const loading = ref(false)
const kps = ref<KpVO[]>([])

const sorted = computed(() =>
  [...kps.value].sort((a, b) => a.sortOrder - b.sortOrder || a.id - b.id),
)

async function load() {
  loading.value = true
  try {
    kps.value = await listKps(true, true)
  } catch {
    // 拦截器统一提示
  } finally {
    loading.value = false
  }
}

onMounted(load)

// ---------------------------------------------------------------------------
// 新建 / 编辑
// ---------------------------------------------------------------------------
const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  name: '',
  sortOrder: null as number | null,
  prereqKpIds: [] as number[],
})

const rules: FormRules = {
  name: [{ required: true, message: '请填写知识点名称', trigger: 'blur' }],
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  form.name = ''
  form.sortOrder = null
  form.prereqKpIds = []
  dialogVisible.value = true
}

function openEdit(row: KpVO) {
  dialogMode.value = 'edit'
  editingId.value = row.id
  form.name = row.name
  form.sortOrder = row.sortOrder
  form.prereqKpIds = [...row.prereqKpIds]
  dialogVisible.value = true
}

/** 环检测错误：把后端返回的环路径名称数组显式展示 */
async function showCycleOrThrow(error: unknown): Promise<never> {
  const cycle = extractCyclePath(error)
  if (cycle) {
    await ElMessageBox.alert(
      `检测到前置关系成环，请调整后再保存：\n${cycle.join(' → ')}`,
      '前置关系成环',
      { type: 'error', confirmButtonText: '知道了' },
    )
  }
  throw error
}

async function handleSave() {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  saving.value = true
  try {
    const payload = {
      name: form.name.trim(),
      sortOrder: form.sortOrder,
      prereqKpIds: form.prereqKpIds,
    }
    if (dialogMode.value === 'create') {
      await createKp(payload)
      ElMessage.success('知识点已创建')
    } else if (editingId.value != null) {
      await updateKp(editingId.value, payload)
      ElMessage.success('已保存')
    }
    dialogVisible.value = false
    await load()
  } catch (e) {
    if (extractCyclePath(e)) await showCycleOrThrow(e)
    // 其余错误拦截器已弹消息
  } finally {
    saving.value = false
  }
}

async function handleDelete(row: KpVO) {
  const impact: string[] = []
  if (row.problemCount) impact.push(`题目标注 ${row.problemCount} 道`)
  if (row.studentStateCount) impact.push(`学生状态 ${row.studentStateCount} 行`)
  if (row.taughtCount) impact.push(`班级讲授 ${row.taughtCount} 个`)
  const tip = impact.length
    ? `该知识点存在引用（${impact.join('、')}），后端将拒绝删除。仍要尝试吗？`
    : `确定删除知识点「${row.name}」吗？删除为软删，可由管理员恢复。`
  try {
    await ElMessageBox.confirm(tip, '删除确认', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteKp(row.id)
    ElMessage.success('已删除')
    await load()
  } catch {
    // 拦截器统一提示（含引用拒绝的 400 文案）
  }
}

// ---------------------------------------------------------------------------
// 标签导入
// ---------------------------------------------------------------------------
const importVisible = ref(false)
</script>

<template>
  <div class="kp-manage vpage">
    <div class="page-head">
      <div>
        <div class="oj-eyebrow">knowledge.points</div>
        <h1 class="page-title">知识点维护</h1>
        <p class="page-sub">维护精编知识点清单与前置关系；前置成环时后端拒绝并给出环路径。</p>
      </div>
      <div class="head-actions">
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button v-if="canManage()" :icon="Upload" @click="importVisible = true">
          从标签导入
        </el-button>
        <el-button v-if="canManage()" type="primary" :icon="Plus" @click="openCreate">
          新建知识点
        </el-button>
      </div>
    </div>

    <el-card shadow="never">
      <el-table v-loading="loading" :data="sorted" stripe border>
        <el-table-column prop="id" label="ID" width="72" />
        <el-table-column prop="name" label="名称" min-width="160">
          <template #default="{ row }">
            <span class="kp-name">{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="sortOrder" label="排序" width="80" align="center" />
        <el-table-column label="题数（基础/提高）" width="150" align="center">
          <template #default="{ row }">
            <span class="oj-num">{{ row.problemCount }}</span>
            <span class="muted">（{{ row.basicCount }} / {{ row.advCount }}）</span>
          </template>
        </el-table-column>
        <el-table-column label="前置知识点" min-width="220">
          <template #default="{ row }">
            <template v-if="row.prereqNames.length">
              <el-tag
                v-for="n in row.prereqNames"
                :key="n"
                size="small"
                effect="plain"
                class="prereq-tag"
              >
                {{ n }}
              </el-tag>
            </template>
            <span v-else class="muted">无</span>
          </template>
        </el-table-column>
        <el-table-column prop="studentStateCount" label="学生状态" width="100" align="center" />
        <el-table-column prop="taughtCount" label="讲授班级" width="100" align="center" />
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button v-if="canManage()" size="small" :icon="Edit" @click="openEdit(row as KpVO)">
              编辑
            </el-button>
            <el-button
              v-if="canManage()"
              size="small"
              type="danger"
              :icon="Delete"
              @click="handleDelete(row as KpVO)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无知识点，可新建或从标签库导入" />
        </template>
      </el-table>
    </el-card>

    <!-- 新建 / 编辑 dialog -->
    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新建知识点' : `编辑知识点`"
      width="560px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" maxlength="64" show-word-limit placeholder="知识点名称" />
        </el-form-item>
        <el-form-item label="排序号">
          <el-input-number v-model="form.sortOrder" :min="0" :step="10" controls-position="right" />
          <span class="muted form-hint">留空新增时自动取当前最大值 +10</span>
        </el-form-item>
        <el-form-item label="前置知识点">
          <KpSelect
            v-model="form.prereqKpIds"
            :kps="kps"
            multiple
            :exclude-ids="dialogMode === 'edit' && editingId != null ? [editingId] : []"
            placeholder="选择直接前置（可多选，保存时全量替换并做环检测）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <KpImportDialog v-model="importVisible" @success="load" />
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

.kp-name {
  font-weight: 600;
}

.prereq-tag {
  margin: 2px 4px 2px 0;
}

.muted {
  color: var(--oj-text-muted);
  font-size: 12px;
}

.form-hint {
  margin-left: 10px;
}
</style>
