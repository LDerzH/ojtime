<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Delete, Edit, Plus } from '@element-plus/icons-vue'
import {
  createRole,
  deleteRole,
  listPermissions,
  listRoles,
  listRoleUsers,
  updateRole,
} from '@/api/role'
import type { PermGroup, RoleVO } from '@/types/api'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()

/**
 * 角色管理（阶段31 / 阶段34 / 阶段50）：自定义角色 + 权限点自由组合。
 *
 * - 权限点按分组勾选，支持全局全选 / 反选 / 清空与组内全选。
 * - <b>阶段34：角色可自由编辑与删除</b>；内置角色仅保留「内置」标记作信息展示。
 * - <b>游客 / 未实名组 / 待审组为系统受保护角色</b>：不可删除、不可改名（可调权限点）。
 * - <b>阶段50：排除权限（deny）机制已废除</b>——权限 = 各角色授予权限点并集，不再做减法。
 * - 站点所有者权限恒为全量。一个用户可多角色，最终权限 = 所有角色权限点并集（在「用户名册」分配）。
 */

const loading = ref(false)
const items = ref<RoleVO[]>([])
const catalog = ref<PermGroup[]>([])

const membersVisible = ref(false)
const membersLoading = ref(false)
const membersRole = ref<RoleVO | null>(null)
const membersPage = ref(1)
const members = ref<{ id: number; username: string }[]>([])
let membersRequest = 0

async function loadMembers() {
  if (!membersRole.value) return
  const request = ++membersRequest
  membersLoading.value = true
  members.value = []
  try {
    const result = await listRoleUsers(membersRole.value.id, membersPage.value)
    if (request === membersRequest) members.value = result
  } catch {
    // 请求拦截器统一显示错误信息。
  } finally {
    if (request === membersRequest) membersLoading.value = false
  }
}

function openMembers(role: RoleVO) {
  membersRole.value = role
  membersPage.value = 1
  membersVisible.value = true
  void loadMembers()
}

async function load() {
  loading.value = true
  try {
    const [roles, perms] = await Promise.all([listRoles(), listPermissions()])
    items.value = roles
    catalog.value = perms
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
const editingId = ref<number | null>(null)
const editingBuiltin = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  name: '',
  description: '',
  sort: 0,
})

/** 勾选状态（授予）：key → boolean */
const checked = reactive<Record<string, boolean>>({})

const rules: FormRules = {
  name: [{ required: true, message: '请填写角色名称', trigger: 'blur' }],
}

function clearChecked() {
  for (const k of Object.keys(checked)) delete checked[k]
}

function resetForm() {
  form.name = ''
  form.description = ''
  form.sort = 0
  clearChecked()
  formRef.value?.clearValidate()
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  editingBuiltin.value = false
  editOriginName.value = ''
  resetForm()
  const maxSort = items.value.reduce((m, x) => Math.max(m, x.sort ?? 0), 0)
  form.sort = maxSort + 10
  dialogVisible.value = true
}

function openEdit(row: RoleVO) {
  dialogMode.value = 'edit'
  editingId.value = row.id
  editingBuiltin.value = row.builtin
  editOriginName.value = row.name
  resetForm()
  form.name = row.name
  form.description = row.description ?? ''
  form.sort = row.sort ?? 0
  for (const k of row.permissions) checked[k] = true
  dialogVisible.value = true
}

/** 系统内置受保护角色（与后端 PROTECTED_ROLE_NAMES 一致）：不可删除 / 不可改名。 */
const PROTECTED_ROLE_NAMES = ['游客', '未实名组', '待审组']
function isProtected(row: RoleVO): boolean {
  return PROTECTED_ROLE_NAMES.includes(row.name)
}

/** 当前编辑的是否为受保护角色（弹窗内禁用改名输入）。 */
const editingProtected = computed(() => editingId.value != null && editingBuiltin.value && PROTECTED_ROLE_NAMES.includes(editOriginName.value))
const editOriginName = ref('')

const allKeys = computed(() => catalog.value.flatMap((g) => g.permissions.map((p) => p.key)))
const selectedKeys = computed(() => allKeys.value.filter((k) => checked[k]))

// ---------------- 授予区 ----------------
function groupCheckedKeys(g: PermGroup): string[] {
  return g.permissions.map((p) => p.key).filter((k) => checked[k])
}

function groupAllChecked(g: PermGroup): boolean {
  return g.permissions.length > 0 && g.permissions.every((p) => checked[p.key])
}

function groupIndeterminate(g: PermGroup): boolean {
  const n = groupCheckedKeys(g).length
  return n > 0 && n < g.permissions.length
}

function toggleGroup(g: PermGroup, value: boolean | string | number) {
  const on = Boolean(value)
  for (const p of g.permissions) checked[p.key] = on
}

function selectAll() {
  for (const k of allKeys.value) checked[k] = true
}

function invertAll() {
  for (const k of allKeys.value) checked[k] = !checked[k]
}

function clearAll() {
  for (const k of allKeys.value) checked[k] = false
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
    // 阶段34：所有角色（含内置）均可自由提交权限点（阶段50：排除权限已废除）
    const payload = {
      name: form.name,
      description: form.description,
      sort: form.sort,
      permissions: selectedKeys.value,
    }
    if (dialogMode.value === 'create') {
      await createRole(payload)
      ElMessage.success('角色已创建')
    } else if (editingId.value != null) {
      await updateRole(editingId.value, payload)
      ElMessage.success('角色已保存')
    }
    dialogVisible.value = false
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

async function handleDelete(row: RoleVO) {
  // 阶段34：内置角色同样允许删除（不再拦截）
  const affected = row.userCount ?? 0
  try {
    await ElMessageBox.confirm(
      `确定删除角色「${row.name}」吗？将解除 ${affected} 名用户与该角色的关联（这些用户的权限随后按其它角色 / 档位重新计算）。`,
      '提示',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    const n = await deleteRole(row.id)
    ElMessage.success(n ? `已删除，影响 ${n} 名用户` : '已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

onMounted(load)
</script>

<template>
  <div class="role-manage">
    <el-card shadow="never">
      <div class="toolbar">
          <div class="toolbar-hint">
            角色 = 一组权限点的组合。一个用户可拥有多个角色，最终权限为「所有角色授予的权限点并集」。
            <b>所有角色（含内置学生 / 教师 / 管理员）均可自由编辑与删除</b>；内置角色仅以「内置」标记提示。
            站点所有者的权限恒为全量。
          </div>
        <el-button v-if="userStore.can('role.manage')" type="primary" :icon="Plus" @click="openCreate">新建角色</el-button>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="角色名" min-width="140">
          <template #default="{ row }">
            <span class="role-name">{{ row.name }}</span>
            <el-tag v-if="row.builtin" size="small" type="info" effect="plain" class="builtin-tag">
              内置
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="描述" min-width="240">
          <template #default="{ row }">
            <span class="desc-cell">{{ row.description || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="授予权限" width="100" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.permissionCount }}</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {RoleVO} -->
        <el-table-column label="绑定用户" width="100" align="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openMembers(row)">{{ row.userCount }}</el-button>
          </template>
        </el-table-column>
        <el-table-column label="排序" width="80" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.sort }}</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {RoleVO} -->
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button v-if="userStore.can('role.manage')" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="userStore.can('role.manage') && !isProtected(row)"
              size="small"
              type="danger"
              :icon="Delete"
              @click="handleDelete(row)"
            >
              删除
            </el-button>
            <el-tag v-else-if="userStore.can('role.manage') && isProtected(row)" size="small" type="info" effect="plain">
              受保护
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="membersVisible" :title="`${membersRole?.name || ''} · 绑定用户`" width="min(600px, 94vw)">
      <el-table v-loading="membersLoading" :data="members" empty-text="暂无绑定用户">
        <el-table-column prop="id" label="用户 ID" width="110" />
        <el-table-column label="用户名">
          <template #default="{ row }">
            <UserName :user-id="row.id" :name="row.username" plain />
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-model:current-page="membersPage" :page-size="50" :total="membersRole?.userCount || 0"
        layout="prev, pager, next" @current-change="loadMembers" />
    </el-dialog>

    <el-dialog
      v-model="dialogVisible"
      class="role-manage-dialog"
      :title="dialogMode === 'create' ? '新建角色' : '编辑角色'"
      width="760px"
      top="5vh"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
        <el-form-item label="角色名" prop="name">
          <el-input
            v-model="form.name"
            placeholder="如「出题组」"
            maxlength="32"
            show-word-limit
            :disabled="editingProtected"
          />
          <span v-if="editingProtected" class="protected-hint">系统内置角色，不可改名</span>
        </el-form-item>
        <el-form-item label="描述">
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="2"
            placeholder="角色说明（可选）"
            maxlength="255"
            show-word-limit
          />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" :step="10" />
          <span class="field-hint inline">数字越小越靠前</span>
        </el-form-item>

        <el-form-item label="权限点">
          <div class="perm-panel">
            <div class="perm-toolbar">
              <span class="perm-count">
                授予 <b class="oj-num">{{ selectedKeys.length }}</b> / {{ allKeys.length }}
              </span>
              <div class="perm-btns">
                <el-button size="small" @click="selectAll">全选</el-button>
                <el-button size="small" @click="invertAll">反选</el-button>
                <el-button size="small" @click="clearAll">清空</el-button>
              </div>
            </div>

            <el-alert
              v-if="editingBuiltin"
              type="info"
              :closable="false"
              show-icon
              title="内置角色：现已可自由编辑权限点（保存后立即对该角色下的用户生效）"
              class="perm-lock"
            />

            <div class="perm-groups">
              <div v-for="g in catalog" :key="g.group" class="perm-group">
                <div class="perm-group-head">
                  <el-checkbox
                    :model-value="groupAllChecked(g)"
                    :indeterminate="groupIndeterminate(g)"
                    @change="(v: boolean | string | number) => toggleGroup(g, v)"
                  >
                    <span class="group-name">{{ g.group }}</span>
                  </el-checkbox>
                  <span class="group-count">{{ groupCheckedKeys(g).length }}/{{ g.permissions.length }}</span>
                </div>
                <div class="perm-items">
                  <el-checkbox
                    v-for="p in g.permissions"
                    :key="p.key"
                    v-model="checked[p.key]"
                    class="perm-item"
                  >
                    <span class="perm-label">{{ p.label }}</span>
                    <span class="perm-key oj-mono">{{ p.key }}</span>
                  </el-checkbox>
                </div>
              </div>
            </div>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style>
/* 非 scoped：el-dialog 默认 teleport 到 body，需全局选择器才能命中。
   让弹窗高度自适应视口，面板与页脚都能完整看到（内容超出时弹窗体滚动）。 */
.role-manage-dialog {
  display: flex;
  flex-direction: column;
  max-height: 90vh;
  margin-bottom: 0;
}

.role-manage-dialog .el-dialog__body {
  overflow-y: auto;
  flex: 1 1 auto;
}
</style>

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
  max-width: 720px;
  line-height: 1.6;
}

.role-name {
  font-weight: 600;
}

.protected-hint {
  margin-left: 10px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.builtin-tag {
  margin-left: 6px;
}

.desc-cell {
  color: var(--oj-text-secondary);
  font-size: 13px;
}

.field-hint {
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
}

.field-hint.inline {
  margin-left: 10px;
}

/* ---------------- 权限点面板 ---------------- */
.perm-panel {
  width: 100%;
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-bg);
  padding: 12px 14px;
}

.perm-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
  flex-wrap: wrap;
  gap: 8px;
}

.perm-count {
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.perm-btns {
  display: flex;
  gap: 8px;
}

.perm-lock {
  margin-bottom: 10px;
}

.perm-groups {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 12px 18px;
  max-height: 30vh;
  overflow-y: auto;
  padding-right: 4px;
}

.perm-group {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  padding: 8px 10px;
  background-color: var(--oj-card-bg);
}

.perm-group-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  border-bottom: 1px dashed var(--oj-border-dashed);
  padding-bottom: 6px;
  margin-bottom: 6px;
}

.group-name {
  font-weight: 700;
  font-family: var(--oj-font-serif);
}

.group-count {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.perm-items {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.perm-item {
  height: 26px;
  margin-right: 0;
}

.perm-label {
  font-size: 13px;
}

.perm-key {
  margin-left: 6px;
  font-size: 11px;
  color: var(--oj-text-muted);
  opacity: 0.7;
}
</style>
