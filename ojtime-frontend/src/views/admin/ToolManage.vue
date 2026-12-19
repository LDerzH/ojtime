<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Edit, Delete, Refresh } from '@element-plus/icons-vue'
import {
  adminListTools,
  createTool,
  deleteTool,
  updateTool,
  type SiteToolVO,
} from '@/api/tool'

/**
 * 站点工具管理（系统管理 → 工具管理）。
 *
 * 这里的工具会展示在**首页右侧栏「工具」卡片**（两列方块网格）。
 * 权限：tool.manage（管理员）。
 */

const items = ref<SiteToolVO[]>([])
const loading = ref(false)

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)

const form = reactive({
  name: '',
  shortName: '',
  url: '',
  description: '',
  sort: 0,
  enabled: true,
})

const formRef = ref()

const rules = {
  name: [{ required: true, message: '请填写名称', trigger: 'blur' }],
  url: [
    { required: true, message: '请填写地址', trigger: 'blur' },
    {
      validator: (_r: unknown, v: string, cb: (e?: Error) => void) => {
        if (!v) return cb()
        if (!/^https?:\/\//i.test(v)) return cb(new Error('地址须以 http:// 或 https:// 开头'))
        cb()
      },
      trigger: 'blur',
    },
  ],
}

async function load() {
  loading.value = true
  try {
    items.value = await adminListTools()
  } catch {
    items.value = []
  } finally {
    loading.value = false
  }
}

function resetForm() {
  form.name = ''
  form.shortName = ''
  form.url = ''
  form.description = ''
  form.sort = 0
  form.enabled = true
  formRef.value?.clearValidate()
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  resetForm()
  dialogVisible.value = true
}

function openEdit(row: SiteToolVO) {
  dialogMode.value = 'edit'
  editingId.value = row.id
  resetForm()
  form.name = row.name
  form.shortName = row.shortName ?? ''
  form.url = row.url
  form.description = row.description ?? ''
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
      name: form.name.trim(),
      shortName: form.shortName.trim() || null,
      url: form.url.trim(),
      description: form.description.trim() || null,
      sort: form.sort,
      enabled: form.enabled,
    }
    if (dialogMode.value === 'create') {
      await createTool(payload)
      ElMessage.success('工具已创建')
    } else if (editingId.value != null) {
      await updateTool(editingId.value, payload)
      ElMessage.success('工具已保存')
    }
    dialogVisible.value = false
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function handleDelete(row: SiteToolVO) {
  try {
    await ElMessageBox.confirm(`确定删除工具「${row.name}」？`, '删除确认', { type: 'warning' })
  } catch {
    return
  }
  try {
    await deleteTool(row.id)
    ElMessage.success('已删除')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '删除失败')
  }
}

async function toggleEnabled(row: SiteToolVO) {
  try {
    await updateTool(row.id, { enabled: !row.enabled })
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '操作失败')
  }
}

onMounted(load)
</script>

<template>
  <div class="tool-manage">
    <div class="tm-head">
      <div>
        <h3 class="tm-title">工具管理</h3>
        <p class="tm-sub">
          这里的工具会显示在<b>首页右侧栏「工具」卡片</b>（两列方块）。前台展示优先用短名称，悬停显示全名与简介。
        </p>
      </div>
      <div class="tm-actions">
        <el-button :icon="Refresh" text @click="load">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新建工具</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="items" stripe>
      <el-table-column label="名称" min-width="140">
        <template #default="{ row }">
          <span class="tm-name">{{ row.name }}</span>
        </template>
      </el-table-column>
      <el-table-column label="短名称" width="110">
        <template #default="{ row }">
          <span v-if="row.shortName">{{ row.shortName }}</span>
          <span v-else class="tm-muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="地址" min-width="240">
        <template #default="{ row }">
          <a :href="row.url" target="_blank" rel="noopener noreferrer" class="tm-url">{{ row.url }}</a>
        </template>
      </el-table-column>
      <el-table-column label="排序" width="80" align="right" prop="sort" />
      <!-- @vue-generic {SiteToolVO} -->
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag
            :type="row.enabled ? 'success' : 'info'"
            size="small"
            class="tm-tag"
            @click="toggleEnabled(row)"
          >
            {{ row.enabled ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <!-- @vue-generic {SiteToolVO} -->
      <el-table-column label="操作" width="130" align="center">
        <template #default="{ row }">
          <el-button :icon="Edit" text size="small" @click="openEdit(row)">编辑</el-button>
          <el-button :icon="Delete" text size="small" type="danger" @click="handleDelete(row)" />
        </template>
      </el-table-column>
    </el-table>

    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新建工具' : '编辑工具'"
      width="520px"
      append-to-body
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="88px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="完整名称，如：NOI 2025 大纲" maxlength="64" show-word-limit />
        </el-form-item>
        <el-form-item label="短名称">
          <el-input v-model="form.shortName" placeholder="首页方块显示用，如：NOI大纲（留空则用名称）" maxlength="16" show-word-limit />
        </el-form-item>
        <el-form-item label="地址" prop="url">
          <el-input v-model="form.url" placeholder="https://..." maxlength="512" />
        </el-form-item>
        <el-form-item label="简介">
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="2"
            placeholder="悬停提示用，可留空"
            maxlength="255"
            show-word-limit
          />
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="排序权重">
              <el-input-number v-model="form.sort" :min="0" :step="1" class="w-full" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="启用">
              <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.tool-manage {
  padding: 4px 0;
}

.tm-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}

.tm-title {
  margin: 0 0 4px;
  font-size: 16px;
  color: var(--oj-text);
}

.tm-sub {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--oj-text-muted);
  max-width: 560px;
}

.tm-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.tm-name {
  font-weight: 500;
  color: var(--oj-text);
}

.tm-muted {
  color: var(--oj-text-muted);
}

.tm-url {
  font-size: 12.5px;
  color: var(--oj-accent);
  text-decoration: none;
  word-break: break-all;
}

.tm-url:hover {
  text-decoration: underline;
}

.tm-tag {
  cursor: pointer;
}
</style>
