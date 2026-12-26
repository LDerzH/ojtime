<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Delete, Edit, Plus, Refresh, Search } from '@element-plus/icons-vue'
import {
  createGrade,
  deleteGrade,
  listAllGrades,
  updateGrade,
} from '@/api/grade'
import { applyGradePromotion, getGradePromotionPreview } from '@/api/promotion'
import { listEnabledCampuses } from '@/api/campus'
import type { CampusVO, GradeVO, PromotionPlanVO, PromotionGradeStepVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'

/**
 * 年级字典管理（权限点 grade.manage）。
 *
 * 年级用于实名认证表单与教学班（clazz）的「所属年级」下拉；
 * 停用的年级不再出现在下拉，但存量引用保留；删除被引用的年级会被后端拒绝。
 */
const userStore = useUserStore()

const canManage = () => userStore.can('grade.manage')

/** 「新的学年」升年级：仅管理员（identity.admin）可见。 */
const canPromote = () => userStore.can('identity.admin')

const loading = ref(false)
const items = ref<GradeVO[]>([])
const keyword = ref('')

// 校区（多校区改造 P1）：年级必须挂在某个校区下
const campuses = ref<CampusVO[]>([])

async function loadCampuses() {
  try {
    campuses.value = await listEnabledCampuses()
  } catch {
    campuses.value = []
  }
}

const filtered = () => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return items.value
  return items.value.filter((g) => g.name.toLowerCase().includes(kw))
}

async function load() {
  loading.value = true
  try {
    items.value = await listAllGrades()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  // 前端过滤（接口返回全量）
  load()
}

function handleReset() {
  keyword.value = ''
  load()
}

// ---------------------------------------------------------------------------
// 新建 / 编辑 dialog
// ---------------------------------------------------------------------------
const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  campusId: null as number | null,
  name: '',
  sort: 0,
  enabled: true,
})

const rules: FormRules = {
  campusId: [{ required: true, message: '请选择所属校区', trigger: 'change' }],
  name: [{ required: true, message: '请填写年级名称', trigger: 'blur' }],
}

function resetForm() {
  form.campusId = campuses.value.length === 1 ? campuses.value[0].id : null
  form.name = ''
  form.sort = 0
  form.enabled = true
  formRef.value?.clearValidate()
}

async function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  await loadCampuses()
  resetForm()
  dialogVisible.value = true
}

function openEdit(row: GradeVO) {
  dialogMode.value = 'edit'
  editingId.value = row.id
  resetForm()
  form.campusId = row.campusId ?? null
  form.name = row.name
  form.sort = row.sort ?? 0
  form.enabled = row.enabled
  dialogVisible.value = true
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
      campusId: form.campusId ?? undefined,
      name: form.name.trim(),
      sort: form.sort,
      enabled: form.enabled,
    }
    if (dialogMode.value === 'create') {
      await createGrade(payload)
      ElMessage.success('年级已创建')
    } else if (editingId.value != null) {
      await updateGrade(editingId.value, payload)
      ElMessage.success('年级已保存')
    }
    dialogVisible.value = false
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

async function toggleEnabled(row: GradeVO) {
  try {
    await updateGrade(row.id, { enabled: !row.enabled })
    ElMessage.success(row.enabled ? '已停用' : '已启用')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

async function handleDelete(row: GradeVO) {
  try {
    await ElMessageBox.confirm(`确定删除年级「${row.name}」吗？已被教学班 / 用户引用的年级无法删除。`, '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteGrade(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

// ---------------------------------------------------------------------------
// 「新的学年」升年级（阶段99；仅管理员）
// ---------------------------------------------------------------------------
const promoCampusId = ref<number>()
const promoVisible = ref(false)
const promoLoading = ref(false)
const promoApplying = ref(false)
const promoPlan = ref<PromotionPlanVO | null>(null)

async function openPromo() {
  promoPlan.value = null
  promoCampusId.value = campuses.value.length === 1 ? campuses.value[0]?.id : undefined
  promoVisible.value = true
  await loadPromo()
}

async function loadPromo() {
  promoPlan.value = null
  const campusId = promoCampusId.value
  if (campusId == null) return
  promoLoading.value = true
  try {
    const plan = await getGradePromotionPreview(campusId)
    if (campusId === promoCampusId.value) promoPlan.value = plan
  } catch {
    promoPlan.value = null
  } finally {
    promoLoading.value = false
  }
}

function stepText(step: PromotionPlanVO['gradeSteps'][number]) {
  if (step.kind === 'GRADUATE') {
    return `${step.fromName ?? '?'} → 毕业`
  }
  return `${step.fromName ?? '?'} → ${step.toName ?? '?'}`
}

async function confirmPromo() {
  const campusId = promoCampusId.value
  if (!promoPlan.value?.executable || campusId == null) return
  try {
    await ElMessageBox.confirm(
      '确定执行「新的学年」升年级吗？该操作会立即：凡持启用年级的用户（含教师/管理员）升一档，最高档毕业（清年级、账号保留；仅学生清班，教师/管理员班级保留）；教学班升档改名，最高档班级软删。操作不可撤销，请先确认预览。',
      '新的学年 · 二次确认',
      { confirmButtonText: '确认执行', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  if (campusId !== promoCampusId.value) return
  promoApplying.value = true
  try {
    const res = await applyGradePromotion(campusId)
    ElMessage.success(
      `升年级完成：升级 ${res.promotedStudents} 人（毕业 ${res.graduatedStudents} 人），改班名 ${res.renamedClazzes} 个，软删班 ${res.softDeletedClazzes} 个`,
    )
    promoVisible.value = false
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出；执行失败（如状态变化）刷新预览
    loadPromo()
  } finally {
    promoApplying.value = false
  }
}

onMounted(() => {
  loadCampuses()
  load()
})
</script>

<template>
  <div class="grade-manage">
    <el-card shadow="never">
      <div class="toolbar">
        <div class="filter-bar">
          <el-input
            v-model="keyword"
            placeholder="搜索年级名称"
            clearable
            class="filter-keyword"
            @keyup.enter="handleSearch"
          />
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
        <div class="toolbar-actions">
          <el-button v-if="canManage()" type="primary" :icon="Plus" @click="openCreate">新建年级</el-button>
          <el-button v-if="canPromote()" type="danger" plain @click="openPromo">新的学年</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="filtered()" stripe>
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column label="校区" width="140">
          <template #default="{ row }">{{ row.campusName || '—' }}</template>
        </el-table-column>
        <el-table-column label="年级名称" min-width="180">
          <template #default="{ row }">
            <span class="grade-name">{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column label="排序" width="100" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.sort ?? 0 }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.enabled ? 'success' : 'info'" effect="plain">
              {{ row.enabled ? '已启用' : '已停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.updatedAt || row.createdAt) }}</template>
        </el-table-column>
        <!-- @vue-generic {GradeVO} -->
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button v-if="canManage()" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canManage()" size="small" @click="toggleEnabled(row)">
              {{ row.enabled ? '停用' : '启用' }}
            </el-button>
            <el-button
              v-if="canManage()"
              size="small"
              type="danger"
              :icon="Delete"
              @click="handleDelete(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无年级，请先新建" />
        </template>
      </el-table>
    </el-card>

    <!-- 新建 / 编辑 dialog -->
    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新建年级' : '编辑年级'"
      width="480px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="88px">
        <el-form-item label="所属校区" prop="campusId">
          <el-select v-model="form.campusId" placeholder="请选择校区" class="w-full">
            <el-option v-for="c in campuses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="如：初一 / 高一 / 2026级" maxlength="32" show-word-limit />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" :step="1" class="w-full" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 「新的学年」升年级预览（阶段99；仅管理员） -->
    <el-dialog
      v-model="promoVisible"
      title="新的学年 · 升年级预览"
      width="760px"
      destroy-on-close
    >
      <el-select v-model="promoCampusId" placeholder="选择要升年级的校区"
                 :disabled="promoLoading || promoApplying" @change="loadPromo">
        <el-option v-for="campus in campuses" :key="campus.id" :label="campus.name" :value="campus.id" />
      </el-select>
      <div v-loading="promoLoading" class="promo-body">
        <template v-if="promoPlan">
          <el-alert
            v-if="!promoPlan.executable"
            type="error"
            :closable="false"
            show-icon
            title="存在阻断项，无法执行（请先修正年级字典）"
            class="promo-alert"
          >
            <ul class="promo-list">
              <li v-for="(b, i) in promoPlan.blockers" :key="i">{{ b }}</li>
            </ul>
          </el-alert>
          <el-alert
            v-else
            type="success"
            :closable="false"
            show-icon
            title="校验通过，可执行"
            class="promo-alert"
          />

          <el-alert
            v-if="promoPlan.warnings.length"
            type="warning"
            :closable="false"
            show-icon
            title="提示"
            class="promo-alert"
          >
            <ul class="promo-list">
              <li v-for="(w, i) in promoPlan.warnings" :key="i">{{ w }}</li>
            </ul>
          </el-alert>

          <el-descriptions :column="2" border size="small" class="promo-desc">
            <el-descriptions-item label="升级用户">{{ promoPlan.promotedStudents }} 人</el-descriptions-item>
            <el-descriptions-item label="毕业用户">{{ promoPlan.graduatedStudents }} 人</el-descriptions-item>
            <el-descriptions-item label="教学班改名">{{ promoPlan.renamedClazzes }} 个</el-descriptions-item>
            <el-descriptions-item label="最高档班级软删">{{ promoPlan.softDeletedClazzes }} 个</el-descriptions-item>
          </el-descriptions>

          <h4 class="promo-h">升档 / 毕业（含教师·管理员）</h4>
          <el-table :data="[...promoPlan.gradeSteps, ...(promoPlan.graduation ? [promoPlan.graduation] : [])]" size="small" border>
            <!-- @vue-generic {PromotionGradeStepVO} -->
            <el-table-column label="变化" min-width="180">
              <template #default="{ row }">
                <el-tag v-if="row.kind === 'GRADUATE'" type="warning" size="small" effect="plain">毕业</el-tag>
                <el-tag v-else type="success" size="small" effect="plain">升档</el-tag>
                <span class="promo-step">{{ stepText(row) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="学生数" width="100" align="right">
              <template #default="{ row }">{{ row.studentCount }}</template>
            </el-table-column>
          </el-table>

          <template v-if="promoPlan.clazzChanges.length">
            <h4 class="promo-h">教学班升档 / 改名</h4>
            <el-table :data="promoPlan.clazzChanges" size="small" border>
              <el-table-column prop="clazzId" label="班级ID" width="80" />
              <el-table-column label="班名变化" min-width="200">
                <template #default="{ row }">
                  <span>{{ row.oldName }}</span>
                  <span v-if="row.renamed"> → {{ row.newName }}</span>
                  <el-tag v-else size="small" type="info" effect="plain" class="promo-tag">仅升档不改名</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="memberCount" label="成员" width="80" align="right" />
            </el-table>
          </template>

          <template v-if="promoPlan.clazzSoftDeletes.length">
            <h4 class="promo-h">最高档班级（软删）</h4>
            <el-table :data="promoPlan.clazzSoftDeletes" size="small" border>
              <el-table-column prop="clazzId" label="班级ID" width="80" />
              <el-table-column prop="oldName" label="班名" min-width="180" />
              <el-table-column prop="memberCount" label="成员" width="80" align="right" />
            </el-table>
          </template>

          <template v-if="promoPlan.skipped.length">
            <el-collapse class="promo-skip">
              <el-collapse-item :title="`跳过项（${promoPlan.skipped.length}）`">
                <ul class="promo-list">
                  <li v-for="(s, i) in promoPlan.skipped" :key="i">
                    [{{ s.type }}] {{ s.name || ('#' + s.refId) }}：{{ s.reason }}
                  </li>
                </ul>
              </el-collapse-item>
            </el-collapse>
          </template>
        </template>
        <el-empty v-else-if="!promoLoading" :description="promoCampusId == null ? '请选择校区' : '预览加载失败'" />
      </div>
      <template #footer>
        <el-button @click="promoVisible = false">取消</el-button>
        <el-button :loading="promoLoading" :disabled="promoCampusId == null || promoApplying" @click="loadPromo">重新预览</el-button>
        <el-button
          type="danger"
          :loading="promoApplying"
          :disabled="!promoPlan?.executable || promoLoading"
          @click="confirmPromo"
        >
          执行升年级
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  flex-wrap: wrap;
  gap: 8px;
}

.filter-bar {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.filter-keyword {
  width: 240px;
}

.grade-name {
  font-weight: 600;
  color: var(--oj-text);
}

.w-full {
  width: 100%;
}

.toolbar-actions {
  display: flex;
  gap: 8px;
  align-items: center;
}

.promo-body {
  min-height: 80px;
}

.promo-alert {
  margin-bottom: 12px;
}

.promo-list {
  margin: 4px 0 0;
  padding-left: 18px;
}

.promo-list li {
  line-height: 1.7;
}

.promo-desc {
  margin-bottom: 12px;
}

.promo-h {
  margin: 16px 0 8px;
  font-size: 14px;
  color: var(--oj-text);
}

.promo-step {
  margin-left: 8px;
}

.promo-tag {
  margin-left: 8px;
}

.promo-skip {
  margin-top: 12px;
}
</style>
