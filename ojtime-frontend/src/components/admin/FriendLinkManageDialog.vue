<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Delete, Edit, Plus } from '@element-plus/icons-vue'
import { adminListLinks, createLink, deleteLink, updateLink } from '@/api/link'
import type { FriendLinkVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import { limitOf } from '@/composables/useContentLimits'
import { useDialogDraft } from '@/composables/useDialogDraft'

/**
 * 友链管理弹窗（阶段56）：从 LinkManage 抽出，供「友链管理」页与「友链」页（/links）
 * 共用；两处均为原地弹窗。
 */
const userStore = useUserStore()

const visible = ref(false)
const loading = ref(false)
const items = ref<FriendLinkVO[]>([])

/** 在 / 与 . 后插入零宽空格，让长 URL 在自然位置换行 */
function breakUrl(u: string): string {
  return u.replace(/([/.])/g, '$1\u200B')
}

async function load() {
  loading.value = true
  try {
    items.value = await adminListLinks()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

/** 打开弹窗（并加载列表）。 */
async function open() {
  visible.value = true
  await load()
}

defineExpose({ open })

// ---------------------------------------------------------------------------
// 新建 / 编辑 form
// ---------------------------------------------------------------------------

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  name: '',
  url: '',
  description: '',
  sort: 0,
  enabled: true,
})

const rules: FormRules = {
  name: [{ required: true, message: '请填写站点名称', trigger: 'blur' }],
  url: [{ required: true, message: '请填写站点地址', trigger: 'blur' }],
}

// 字数限制（阶段143）
const linkNameMax = computed(() => limitOf('limit.link.name'))
const linkDescMax = computed(() => limitOf('limit.link.description'))

// 草稿：区分创建/编辑模式
const linkDraftKey = computed(() =>
  dialogMode.value === 'create' ? 'friendlink-create' : `friendlink-edit-${editingId.value ?? 'new'}`,
)

const { clearDraft: clearLinkDraft } = useDialogDraft({
  visible: dialogVisible,
  form,
  key: linkDraftKey,
  debounceMs: 500,
})

function resetForm() {
  form.name = ''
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

function openEdit(row: FriendLinkVO) {
  dialogMode.value = 'edit'
  editingId.value = row.id
  resetForm()
  form.name = row.name
  form.url = row.url
  form.description = row.description ?? ''
  form.sort = row.sort ?? 0
  form.enabled = row.enabled
  dialogVisible.value = true
}

function handleCancel() {
  clearLinkDraft()
  dialogVisible.value = false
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
      name: form.name,
      url: form.url,
      description: form.description.trim() ? form.description.trim() : null,
      sort: form.sort,
      enabled: form.enabled,
    }
    if (dialogMode.value === 'create') {
      await createLink(payload)
      ElMessage.success('友链已创建')
    } else if (editingId.value != null) {
      await updateLink(editingId.value, payload)
      ElMessage.success('友链已保存')
    }
    clearLinkDraft()
    dialogVisible.value = false
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

async function toggleEnabled(row: FriendLinkVO) {
  try {
    await updateLink(row.id, { enabled: !row.enabled })
    ElMessage.success(row.enabled ? '已停用' : '已启用')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

async function handleDelete(row: FriendLinkVO) {
  try {
    await ElMessageBox.confirm(`确定删除友链「${row.name}」吗？`, '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteLink(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="友链管理" width="min(960px, 94vw)" top="6vh" destroy-on-close>
    <div class="toolbar">
      <span class="toolbar-hint">
        排序权重越小越靠前，仅「已启用」对访客可见。
      </span>
      <el-button v-if="userStore.can('link.manage')" type="primary" :icon="Plus" @click="openCreate">
        新建友链
      </el-button>
    </div>

    <el-table v-loading="loading" :data="items" stripe max-height="420">
      <el-table-column label="名称" min-width="140">
        <template #default="{ row }">
          <span class="link-name">{{ row.name }}</span>
        </template>
      </el-table-column>
      <el-table-column label="简介" min-width="160">
        <template #default="{ row }">
          <span v-if="row.description">{{ row.description }}</span>
          <span v-else class="cell-muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="地址" min-width="200">
        <template #default="{ row }">
          <a :href="row.url" class="link-url" target="_blank" rel="noopener noreferrer">
            {{ breakUrl(row.url) }}
          </a>
        </template>
      </el-table-column>
      <el-table-column label="分类" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.category === 'tool' ? 'warning' : 'info'" size="small">
            {{ row.category === 'tool' ? '工具' : '友链' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="排序" width="80" align="right">
        <template #default="{ row }"><span class="oj-num">{{ row.sort ?? 0 }}</span></template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="row.enabled ? 'success' : 'info'" effect="plain">
            {{ row.enabled ? '已启用' : '已停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="创建时间" width="160">
        <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
      </el-table-column>
      <!-- @vue-generic {FriendLinkVO} -->
      <el-table-column label="操作" width="230" fixed="right">
        <template #default="{ row }">
          <el-button v-if="userStore.can('link.manage')" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
          <el-button v-if="userStore.can('link.manage')" size="small" @click="toggleEnabled(row)">
            {{ row.enabled ? '停用' : '启用' }}
          </el-button>
          <el-button
            v-if="userStore.can('link.manage')"
            size="small"
            type="danger"
            :icon="Delete"
            @click="handleDelete(row)"
          >
            删除
          </el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-dialog>

  <!-- 新建 / 编辑 子弹窗 -->
  <el-dialog
    v-model="dialogVisible"
    :title="dialogMode === 'create' ? '新建友链' : '编辑友链'"
    width="min(600px, 94vw)"
    append-to-body
    destroy-on-close
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-width="88px">
      <el-form-item label="名称" prop="name">
        <el-input v-model="form.name" placeholder="站点名称" :maxlength="linkNameMax" show-word-limit />
      </el-form-item>
      <el-form-item label="地址" prop="url">
        <el-input v-model="form.url" placeholder="https://... 站点 URL" maxlength="512" />
      </el-form-item>
      <el-form-item label="简介">
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="2"
          placeholder="一句话简介，可留空"
          :maxlength="linkDescMax"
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
      <el-button @click="handleCancel">取消</el-button>
      <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
    </template>
  </el-dialog>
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

.toolbar-hint {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.link-name {
  font-weight: 600;
  color: var(--oj-text);
}

.link-url {
  color: var(--oj-accent);
  text-decoration: none;
  overflow-wrap: anywhere;
}

.cell-muted {
  color: var(--oj-text-muted);
}

.w-full {
  width: 100%;
}
</style>
