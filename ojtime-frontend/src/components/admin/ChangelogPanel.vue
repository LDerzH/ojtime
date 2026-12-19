<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Edit, Delete } from '@element-plus/icons-vue'
import { useDialogDraft } from '@/composables/useDialogDraft'
import {
  adminGetChangelogs,
  adminCreateChangelog,
  adminUpdateChangelog,
  adminDeleteChangelog,
  type ChangelogItem,
  type ChangelogUpsertForm,
} from '@/api/changelog'

/**
 * 更新日志面板（可编辑）。
 * 由「站长设置」内嵌使用：站长可在此新增 / 编辑 / 删除版本更新日志。
 *  - 列表：版本号 / 日期 / 备注 / 要点
 *  - 新增 / 编辑 / 删除（弹窗表单，草稿自动保存）
 */
const loading = ref(false)
const list = ref<ChangelogItem[]>([])

async function loadList() {
  loading.value = true
  try {
    list.value = await adminGetChangelogs()
  } finally {
    loading.value = false
  }
}

// ---- 弹窗 ----
const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)

const form = reactive<ChangelogUpsertForm>({
  version: '',
  releasedAt: new Date().toISOString().slice(0, 10),
  items: '',
  note: '',
})


const dialogTitle = computed(() =>
  dialogMode.value === 'create' ? '新增更新日志' : '编辑更新日志',
)

const draftKey = computed(
  () => `changelog-${dialogMode.value}-${editingId.value ?? 'new'}`,
)

const { clearDraft } = useDialogDraft<ChangelogUpsertForm>({
  visible: dialogVisible,
  form,
  key: draftKey,
  debounceMs: 800,
})

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  form.version = ''
  form.releasedAt = new Date().toISOString().slice(0, 10)
  form.items = ''
  form.note = ''
  dialogVisible.value = true
}

function openEdit(item: ChangelogItem) {
  dialogMode.value = 'edit'
  editingId.value = item.id
  form.version = item.version
  form.releasedAt = item.releasedAt
  form.items = item.items
  form.note = item.note ?? ''
  dialogVisible.value = true
}

function validateForm(): boolean {
  if (!form.version?.trim()) {
    ElMessage.warning('版本号不能为空')
    return false
  }
  if (!form.items?.trim()) {
    ElMessage.warning('改动要点不能为空')
    return false
  }
  return true
}

async function submit() {
  if (!validateForm()) return
  try {
    if (dialogMode.value === 'create') {
      await adminCreateChangelog(form)
      ElMessage.success('已创建')
    } else if (editingId.value != null) {
      await adminUpdateChangelog(editingId.value, form)
      ElMessage.success('已保存')
    }
    clearDraft()
    dialogVisible.value = false
    await loadList()
  } catch {
    // 错误由 request 拦截器提示
  }
}

function cancel() {
  clearDraft()
  dialogVisible.value = false
}

async function handleDelete(item: ChangelogItem) {
  try {
    await ElMessageBox.confirm(
      `确定删除版本 ${item.version} 的更新日志？`,
      '删除确认',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await adminDeleteChangelog(item.id)
    ElMessage.success('已删除')
    await loadList()
  } catch {
    // 错误由 request 拦截器提示
  }
}

onMounted(loadList)
</script>

<template>
  <div class="changelog-panel">
    <div class="panel-toolbar">
      <span class="panel-summary">记录每次版本迭代的改动要点（共 {{ list.length }} 条）</span>
      <el-button type="primary" :icon="Plus" @click="openCreate">新增日志</el-button>
    </div>

    <el-table v-loading="loading" :data="list" stripe style="width: 100%" empty-text="暂无更新日志">
      <el-table-column prop="version" label="版本号" width="140">
        <template #default="{ row }">
          <span class="version-tag">V{{ row.version }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="releasedAt" label="发布日期" width="130" />
      <el-table-column prop="note" label="备注 / 标题" min-width="180" />
      <el-table-column prop="items" label="改动要点" min-width="320">
        <template #default="{ row }">
          <div class="items-preview">{{ row.items }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="createdByName" label="创建人" width="120" />
      <!-- @vue-generic {ChangelogItem} -->
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" :icon="Delete" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 新增/编辑弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="dialogTitle"
      width="720px"
      :close-on-click-modal="false"
      destroy-on-close
      append-to-body
    >
      <el-form label-width="100px" label-position="top">
        <el-form-item label="版本号">
          <el-input v-model="form.version" placeholder="如 1.0.1" maxlength="32" />
        </el-form-item>
        <el-form-item label="发布日期">
          <el-date-picker
            v-model="form.releasedAt"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择日期"
          />
        </el-form-item>
        <el-form-item label="备注 / 标题">
          <el-input v-model="form.note" placeholder="可选，如：大版本更新 / 紧急修复" maxlength="255" show-word-limit />
        </el-form-item>
        <el-form-item label="改动要点">
          <el-input
            v-model="form.items"
            type="textarea"
            :rows="12"
            placeholder="每行一条改动，支持 markdown。如：&#10;- 性能优化：首页加载更快&#10;- 新增功能：xxx"
            maxlength="30000"
            show-word-limit
          />
          <div class="form-hint">支持 markdown 格式，每行一条改动，前面加 - 即可变成列表</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="cancel">取消</el-button>
        <el-button type="primary" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.changelog-panel {
  width: 100%;
}

.panel-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  gap: 12px;
  flex-wrap: wrap;
}

.panel-summary {
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.version-tag {
  display: inline-block;
  padding: 2px 10px;
  background: var(--oj-accent-soft, #ecf5ff);
  color: var(--oj-accent, #409eff);
  border-radius: 4px;
  font-family: var(--oj-font-mono, monospace);
  font-size: 13px;
  font-weight: 600;
}

.items-preview {
  max-height: 120px;
  overflow: hidden;
  color: var(--oj-text-secondary);
  font-size: 13px;
  white-space: pre-wrap;
}

.form-hint {
  margin-top: 4px;
  color: var(--oj-text-muted);
  font-size: 12px;
}
</style>
