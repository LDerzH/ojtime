<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { onMounted, reactive, ref, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Delete, Edit, Plus, Promotion } from '@element-plus/icons-vue'
import {
  adminListBadges,
  createBadge,
  deleteBadge,
  grantBadge,
  revokeBadge,
  updateBadge,
} from '@/api/badge'
import type { AdminBadgeVO, BadgeGrantResultVO } from '@/types/api'
import BadgeIcon from '@/components/BadgeIcon.vue'
import { useUserStore } from '@/stores/user'
import { BADGE_ICON_OPTIONS as ICON_OPTIONS } from '@/utils/badgeIcons'
import { useDialogDraft } from '@/composables/useDialogDraft'

const userStore = useUserStore()

const loading = ref(false)
const items = ref<AdminBadgeVO[]>([])

async function load() {
  loading.value = true
  try {
    items.value = await adminListBadges()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

// ---------------------------------------------------------------------------
// 新建 / 编辑 dialog
// ---------------------------------------------------------------------------

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingKey = ref<string | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  key: '',
  name: '',
  description: '',
  icon: '',
  display: '',
  sort: 0,
})

const rules: FormRules = {
  key: [
    { required: true, message: '请填写徽章 key', trigger: 'blur' },
    {
      pattern: /^[a-z0-9_]+$/,
      message: 'key 只能包含小写字母、数字和下划线',
      trigger: 'blur',
    },
  ],
  name: [{ required: true, message: '请填写徽章名称', trigger: 'blur' }],
}

// 草稿：区分创建/编辑模式
const draftKey = computed(() =>
  dialogMode.value === 'create' ? 'badge-create' : `badge-edit-${editingKey.value ?? 'new'}`,
)
const { clearDraft } = useDialogDraft({
  visible: dialogVisible,
  form,
  key: draftKey,
  debounceMs: 600,
})

function resetForm() {
  form.key = ''
  form.name = ''
  form.description = ''
  form.icon = ''
  form.display = ''
  form.sort = 0
  formRef.value?.clearValidate()
}

function openCreate() {
  dialogMode.value = 'create'
  editingKey.value = null
  resetForm()
  // 默认排序放到末尾
  const maxSort = items.value.reduce((m, x) => Math.max(m, x.sort ?? 0), 0)
  form.sort = maxSort + 10
  dialogVisible.value = true
}

function openEdit(row: AdminBadgeVO) {
  dialogMode.value = 'edit'
  editingKey.value = row.key
  resetForm()
  form.key = row.key
  form.name = row.name
  form.description = row.description ?? ''
  form.icon = row.icon ?? ''
  form.display = row.display ?? ''
  form.sort = row.sort ?? 0
  dialogVisible.value = true
}

function handleCancel() {
  clearDraft()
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
      key: form.key,
      name: form.name,
      description: form.description,
      icon: form.icon,
      display: form.display,
      sort: form.sort,
    }
    if (dialogMode.value === 'create') {
      await createBadge(payload)
      ElMessage.success('徽章已创建')
    } else if (editingKey.value != null) {
      await updateBadge(editingKey.value, payload)
      ElMessage.success('徽章已保存')
    }
    dialogVisible.value = false
    clearDraft()
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

async function handleDelete(row: AdminBadgeVO) {
  if (row.builtin) {
    ElMessage.warning('内置徽章不可删除')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确定删除徽章「${row.name}」吗？将同时清除所有用户已获得的该徽章。`,
      '提示',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await deleteBadge(row.key)
    ElMessage.success('已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

// ---------------------------------------------------------------------------
// 授予 / 收回 dialog
// ---------------------------------------------------------------------------

const grantVisible = ref(false)
const grantMode = ref<'grant' | 'revoke'>('grant')
const grantSaving = ref(false)
const grantKey = ref('')
const grantText = ref('')
const grantResult = ref<BadgeGrantResultVO | null>(null)

function openGrant() {
  grantMode.value = 'grant'
  grantKey.value = items.value[0]?.key ?? ''
  grantText.value = ''
  grantResult.value = null
  grantVisible.value = true
}

async function submitGrant() {
  if (!grantKey.value) {
    ElMessage.warning('请选择徽章')
    return
  }
  const usernames = grantText.value
    .split(/[\s,;，；]+/)
    .map((s) => s.trim())
    .filter(Boolean)
  if (usernames.length === 0) {
    ElMessage.warning('请填写至少一个用户名')
    return
  }
  grantSaving.value = true
  try {
    grantResult.value =
      grantMode.value === 'grant'
        ? await grantBadge(grantKey.value, usernames)
        : await revokeBadge(grantKey.value, usernames)
    ElMessage.success(grantMode.value === 'grant' ? '授予完成' : '收回完成')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    grantSaving.value = false
  }
}

const grantBadgeName = () => {
  const b = items.value.find((x) => x.key === grantKey.value)
  return b ? b.name : grantKey.value
}

onMounted(load)
</script>

<template>
  <div class="badge-manage">
    <el-card shadow="never">
      <div class="toolbar">
        <span class="toolbar-hint">
          徽章「display」为挂在用户名后展示的文本，留空则回退显示徽章名。内置徽章不可删除。
        </span>
        <div class="toolbar-actions">
          <el-button v-if="userStore.can('badge.manage')" :icon="Promotion" @click="openGrant">授予 / 收回</el-button>
          <el-button v-if="userStore.can('badge.manage')" type="primary" :icon="Plus" @click="openCreate">新建徽章</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="key" min-width="130">
          <template #default="{ row }">
            <span class="oj-mono">{{ row.key }}</span>
            <el-tag v-if="row.builtin" size="small" type="info" effect="plain" class="builtin-tag">
              内置
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="名称" min-width="120">
          <template #default="{ row }">{{ row.name }}</template>
        </el-table-column>
        <el-table-column label="描述" min-width="180">
          <template #default="{ row }">
            <span class="desc-cell">{{ row.description || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="图标" width="110" align="center">
          <template #default="{ row }">
            <BadgeIcon
              :name="row.icon"
              :size="20"
              :bg-color="row.bgColor"
              :text-color="row.textColor"
              :font-size="row.fontSize"
              :bold="row.bold"
            />
          </template>
        </el-table-column>
        <el-table-column label="display" min-width="120">
          <template #default="{ row }">
            <span v-if="(row.display || '').trim()" class="display-chip">{{ row.display }}</span>
            <span v-else class="muted">{{ row.name }}（回退）</span>
          </template>
        </el-table-column>
        <el-table-column label="排序" width="80" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.sort }}</span>
          </template>
        </el-table-column>
        <el-table-column label="获得人数" width="100" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.awardedCount }}</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {AdminBadgeVO} -->
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button v-if="userStore.can('badge.manage')" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="userStore.can('badge.manage')"
              size="small"
              type="danger"
              :icon="Delete"
              :disabled="row.builtin"
              @click="handleDelete(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 新建 / 编辑 dialog -->
    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新建徽章' : '编辑徽章'"
      width="560px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="key" prop="key">
          <el-input
            v-model="form.key"
            :disabled="dialogMode === 'edit'"
            placeholder="小写字母/数字/下划线，如 my_badge"
            maxlength="50"
          />
          <div v-if="dialogMode === 'edit'" class="field-hint">key 创建后不可修改</div>
        </el-form-item>
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="徽章名称，如「百题斩」" maxlength="100" show-word-limit />
        </el-form-item>
        <el-form-item label="描述">
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="2"
            placeholder="获取条件 / 说明（可选）"
          />
        </el-form-item>
        <el-form-item label="图标">
          <el-select
            v-model="form.icon"
            filterable
            allow-create
            clearable
            default-first-option
            placeholder="选择或输入 Element 图标名"
            class="w-full"
          >
            <el-option v-for="ic in ICON_OPTIONS" :key="ic" :label="ic" :value="ic">
              <span class="icon-option">
                <BadgeIcon :name="ic" :size="16" />
                <span>{{ ic }}</span>
              </span>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="display">
          <el-input
            v-model="form.display"
            placeholder="挂在用户名后的文本，如「★」；留空回退名称"
            maxlength="32"
            show-word-limit
          />
          <div class="field-hint">预览：
            <span v-if="(form.display || '').trim()" class="display-chip">{{ form.display }}</span>
            <span v-else class="muted">{{ form.name || '（名称）' }}（回退）</span>
          </div>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" :step="10" class="w-full" />
          <div class="field-hint">数字越大越靠后</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handleCancel">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 授予 / 收回 dialog -->
    <el-dialog v-model="grantVisible" :title="`授予 / 收回徽章`" width="620px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="徽章">
          <el-select v-model="grantKey" filterable class="w-full grant-select" placeholder="选择徽章">
            <el-option v-for="b in items" :key="b.key" :label="`${b.name}（${b.key}）`" :value="b.key" />
          </el-select>
        </el-form-item>
        <el-form-item label="操作">
          <el-radio-group v-model="grantMode">
            <el-radio-button value="grant">授予</el-radio-button>
            <el-radio-button value="revoke">收回</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="用户名">
          <el-input
            v-model="grantText"
            type="textarea"
            :rows="4"
            class="grant-usernames"
            placeholder="每行一个，或用空格/逗号分隔；支持批量"
          />
        </el-form-item>
      </el-form>

      <div v-if="grantResult" class="grant-result">
        <div class="grant-summary">
          「{{ grantBadgeName() }}」共 {{ grantResult.total }} 项：成功
          <b class="oj-num ok">{{ grantResult.ok }}</b> / 失败
          <b class="oj-num fail">{{ grantResult.failed }}</b>
        </div>
        <el-table :data="grantResult.items" size="small" max-height="240">
          <el-table-column prop="username" label="用户名" min-width="140">
          <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.username" fallback="—" plain /></template>
        </el-table-column>
          <el-table-column label="结果" width="90" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="row.ok ? 'success' : 'danger'" effect="plain">
                {{ row.ok ? 'OK' : '失败' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="message" label="说明" min-width="120" />
        </el-table>
      </div>

      <template #footer>
        <el-button @click="grantVisible = false">关闭</el-button>
        <el-button type="primary" :loading="grantSaving" @click="submitGrant">
          {{ grantMode === 'grant' ? '授予' : '收回' }}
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

.toolbar-hint {
  font-size: 13px;
  color: var(--oj-text-muted);
  max-width: 640px;
}

.toolbar-actions {
  display: flex;
  gap: 8px;
}

.builtin-tag {
  margin-left: 6px;
}

.desc-cell {
  color: var(--oj-text-secondary);
  font-size: 13px;
}

.display-chip {
  display: inline-block;
  padding: 0 6px;
  border: 1px solid var(--oj-accent);
  border-radius: 999px;
  background-color: var(--el-color-primary-light-9);
  color: var(--oj-accent);
  font-size: 12px;
  line-height: 1.6;
  white-space: nowrap;
}

.muted {
  color: var(--oj-text-muted);
  font-size: 12.5px;
}

.field-hint {
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
}

.icon-option {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.grant-result {
  margin-top: 8px;
  border-top: 1px solid var(--oj-border);
  padding-top: 12px;
}

.grant-summary {
  font-size: 13px;
  color: var(--oj-text-secondary);
  margin-bottom: 8px;
}

.grant-summary .ok {
  color: var(--oj-success, #67c23a);
}

.grant-summary .fail {
  color: var(--oj-danger, #f56c6c);
}

.w-full {
  width: 100%;
}
</style>
