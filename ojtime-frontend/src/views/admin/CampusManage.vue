<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Delete, Edit, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { createCampus, deleteCampus, listAllCampuses, updateCampus } from '@/api/campus'
import type { CampusVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'

/**
 * 校区管理（多校区改造 P1；权限点 campus.manage）。
 *
 * 层级：校区 → 年级 → 教学班。校区名唯一；停用后不出现在下拉；
 * 下挂年级 / 教学班 / 用户时后端拒绝删除（改用「停用」）。
 */
const userStore = useUserStore()
const canManage = () => userStore.can('campus.manage')

const loading = ref(false)
const items = ref<CampusVO[]>([])
const keyword = ref('')

function parseSchools(raw?: string): string[] {
  if (!raw) return []
  return raw.split(/\r?\n|[,，;；]/).map((s) => s.trim()).filter(Boolean)
}

function filtered() {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return items.value
  return items.value.filter(
    (c) => c.name.toLowerCase().includes(kw) || (c.code || '').toLowerCase().includes(kw),
  )
}

async function load() {
  loading.value = true
  try {
    items.value = await listAllCampuses()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  load()
}

function handleReset() {
  keyword.value = ''
  load()
}

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  name: '',
  code: '',
  sort: 0,
  enabled: true,
  oierSchools: '',
})

const rules: FormRules = {
  name: [{ required: true, message: '请填写校区名称', trigger: 'blur' }],
}

function resetForm() {
  form.name = ''
  form.code = ''
  form.sort = 0
  form.enabled = true
  form.oierSchools = ''
  formRef.value?.clearValidate()
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  resetForm()
  dialogVisible.value = true
}

function openEdit(row: CampusVO) {
  dialogMode.value = 'edit'
  editingId.value = row.id
  resetForm()
  form.name = row.name
  form.code = row.code || ''
  form.sort = row.sort ?? 0
  form.enabled = row.enabled
  form.oierSchools = row.oierSchools || ''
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
      name: form.name.trim(),
      code: form.code.trim() || null,
      sort: form.sort,
      enabled: form.enabled,
      oierSchools: form.oierSchools,
    }
    if (dialogMode.value === 'create') {
      await createCampus(payload)
      ElMessage.success('校区已创建')
    } else if (editingId.value != null) {
      await updateCampus(editingId.value, payload)
      ElMessage.success('校区已保存')
    }
    dialogVisible.value = false
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

async function toggleEnabled(row: CampusVO) {
  try {
    await updateCampus(row.id, { enabled: !row.enabled })
    ElMessage.success(row.enabled ? '已停用' : '已启用')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

async function handleDelete(row: CampusVO) {
  try {
    await ElMessageBox.confirm(
      `确定删除校区「${row.name}」吗？下挂年级 / 教学班 / 用户的校区无法删除（可改为「停用」）。`,
      '提示',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await deleteCampus(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

onMounted(load)
</script>

<template>
  <div class="campus-manage">
    <el-card shadow="never">
      <div class="toolbar">
        <div class="filter-bar">
          <el-input
            v-model="keyword"
            placeholder="搜索校区名称 / 代号"
            clearable
            class="filter-keyword"
            @keyup.enter="handleSearch"
          />
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
        <div class="toolbar-actions">
          <el-button v-if="canManage()" type="primary" :icon="Plus" @click="openCreate">新建校区</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="filtered()" stripe>
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column label="校区名称" min-width="180">
          <template #default="{ row }">
            <span class="campus-name">{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column label="代号" width="100">
          <template #default="{ row }">{{ row.code || '—' }}</template>
        </el-table-column>
        <el-table-column label="OIerDb 匹配校名" min-width="220">
          <template #default="{ row }">
            <div v-if="parseSchools(row.oierSchools).length" class="school-tags">
              <el-tag v-for="s in parseSchools(row.oierSchools)" :key="s" size="small" effect="plain">{{ s }}</el-tag>
            </div>
            <span v-else class="text-muted">未配置</span>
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
        <!-- @vue-generic {CampusVO} -->
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button v-if="canManage()" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canManage()" size="small" @click="toggleEnabled(row)">
              {{ row.enabled ? '停用' : '启用' }}
            </el-button>
            <el-button v-if="canManage()" size="small" type="danger" :icon="Delete" @click="handleDelete(row)">
              删除
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无校区，请先新建" />
        </template>
      </el-table>
    </el-card>

    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新建校区' : '编辑校区'"
      width="480px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="88px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="如：河间校区" maxlength="64" show-word-limit />
        </el-form-item>
        <el-form-item label="代号">
          <el-input v-model="form.code" placeholder="可空，如：HJ" maxlength="32" show-word-limit />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" :step="1" class="w-full" />
        </el-form-item>
        <el-form-item label="OIerDb 校名">
          <el-input
            v-model="form.oierSchools"
            type="textarea"
            :rows="4"
            placeholder="每行填写一个学校名称，支持多个曾用名或简称"
          />
          <div style="font-size:12px;color:var(--oj-text-muted);margin-top:4px;line-height:1.5;">
            支持换行或逗号分隔；保存后自动触发 OIerDb 获奖数据刷新，各校区学生仅匹配本校区配置的校名。
          </div>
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
  </div>
</template>

<style scoped>
.campus-manage .toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.campus-manage .filter-bar {
  display: flex;
  gap: 8px;
  align-items: center;
}
.campus-manage .filter-keyword {
  width: 240px;
}
.campus-manage .campus-name {
  font-weight: 600;
}
.school-tags { display: flex; flex-wrap: wrap; gap: 4px; }
.text-muted { color: var(--oj-text-muted); font-size: 12px; }
</style>
