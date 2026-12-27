<script setup lang="ts">
import AccountReviewHistory from '@/components/AccountReviewHistory.vue'
import { moderationReasons } from '@/constants/moderationReasons'
import ReasonPresets from '@/components/admin/ReasonPresets.vue'
import UserName from '@/components/UserName.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import {
  approveRealname,
  getRealnameSettings,
  listPendingRealname,
  rejectRealname,
  updateRealnameSettings,
} from '@/api/realname'
import { listEnabledGrades } from '@/api/grade'
import { listClazz } from '@/api/clazz'
import { listRoles } from '@/api/role'
import { useUserStore } from '@/stores/user'
import type {
  ClazzListItemVO,
  GradeVO,
  RealnamePendingItemVO,
  RealnameSettingsVO,
  RoleVO,
} from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useListQuery } from '@/composables/useListQuery'

/**
 * 实名审核（管理侧，权限点 realname.review）。
 *
 * - 审核区：待审列表 `GET /api/realname/pending`；通过 `POST /api/realname/{userId}/approve`
 *   （弹窗可纠正 姓名/年级/班级）；拒绝 `POST /api/realname/{userId}/reject`。
 * - 设置区：三态角色绑定 `GET/PUT /api/realname/settings`（未提交 / 待审核 / 已通过 → 角色）。
 */
const route = useRoute()
const userStore = useUserStore()

const activeTab = ref<'review' | 'settings'>('review')

// ---------------------------------------------------------------------------
// 审核区
// ---------------------------------------------------------------------------
const loading = ref(false)
const items = ref<RealnamePendingItemVO[]>([])
const total = ref(0)
const { state, reset: resetQuery } = useListQuery({
  defaults: { page: 1, size: 20, kw: '' },
  debounceKeys: ['kw'],
})

async function load() {
  loading.value = true
  try {
    const data = await listPendingRealname({
      page: state.page,
      size: state.size,
      keyword: state.kw || undefined,
    })
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  state.page = 1
  load()
}

function handleReset() {
  resetQuery()
}

// --- 年级 / 班级选项（审核纠正用；管理员可读全部班级）---
const grades = ref<GradeVO[]>([])
const classes = ref<ClazzListItemVO[]>([])

async function loadOptions() {
  try {
    grades.value = await listEnabledGrades()
  } catch {
    grades.value = []
  }
  try {
    const page = await listClazz({ page: 1, size: 200 })
    classes.value = page.items
  } catch {
    classes.value = []
  }
}

function classesOfGrade(gradeId: number | undefined | null): ClazzListItemVO[] {
  if (gradeId == null) return classes.value
  return classes.value.filter((c) => c.gradeId === gradeId)
}

// --- 通过 dialog ---
const approveVisible = ref(false)
const approving = ref(false)
const approveTarget = ref<RealnamePendingItemVO | null>(null)
const approveForm = reactive({
  realname: '',
  cultureClass: '',
  gradeId: undefined as number | undefined,
  clazzId: undefined as number | undefined,
})

function openApprove(row: RealnamePendingItemVO) {
  approveTarget.value = row
  approveForm.realname = row.realname ?? ''
  approveForm.cultureClass = row.cultureClass ?? ''
  approveForm.gradeId = row.gradeId ?? undefined
  approveForm.clazzId = row.clazzId ?? undefined
  approveVisible.value = true
}

async function confirmApprove() {
  const target = approveTarget.value
  if (!target) return
  if (!approveForm.realname.trim()) {
    ElMessage.warning('请填写真实姓名')
    return
  }
  approving.value = true
  try {
    await approveRealname(target.userId, {
      realname: approveForm.realname.trim(),
      cultureClass: approveForm.cultureClass.trim(),
      gradeId: approveForm.gradeId,
      clazzId: approveForm.clazzId,
    })
    ElMessage.success('已通过')
    approveVisible.value = false
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    approving.value = false
  }
}

// --- 拒绝 dialog ---
const rejectVisible = ref(false)
const rejecting = ref(false)
const rejectTarget = ref<RealnamePendingItemVO | null>(null)
const rejectReason = ref('')
const reviewHistory = ref<InstanceType<typeof AccountReviewHistory>>()

function openReject(row: RealnamePendingItemVO) {
  rejectTarget.value = row
  rejectReason.value = ''
  rejectVisible.value = true
}

async function confirmReject() {
  const target = rejectTarget.value
  if (!target) return
  rejecting.value = true
  try {
    await rejectRealname(target.userId, { reason: rejectReason.value.trim() || undefined })
    ElMessage.success('已拒绝')
    rejectVisible.value = false
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    rejecting.value = false
  }
}

// ---------------------------------------------------------------------------
// 设置区：三态角色绑定
// ---------------------------------------------------------------------------
const settingsLoading = ref(false)
const settingsSaving = ref(false)
const roles = ref<RoleVO[]>([])
const settings = reactive<RealnameSettingsVO>({
  unverifiedRoleId: null,
  unverifiedRoleName: null,
  pendingRoleId: null,
  pendingRoleName: null,
  approvedRoleId: null,
  approvedRoleName: null,
})

/** 角色下拉选项：listRoles 失败（无 role.manage）时至少回显当前已配置角色名 */
const roleOptions = computed(() => {
  const opts = roles.value.map((r) => ({ id: r.id, name: r.name }))
  for (const [id, name] of [
    [settings.unverifiedRoleId, settings.unverifiedRoleName],
    [settings.pendingRoleId, settings.pendingRoleName],
    [settings.approvedRoleId, settings.approvedRoleName],
  ] as [number | null, string | null][]) {
    if (id != null && !opts.some((o) => o.id === id)) {
      opts.push({ id, name: name ?? `角色 #${id}` })
    }
  }
  return opts
})

const roleListAvailable = computed(() => roles.value.length > 0)

async function loadSettings() {
  settingsLoading.value = true
  try {
    const data = await getRealnameSettings()
    Object.assign(settings, data)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    settingsLoading.value = false
  }
}

async function loadRoles() {
  try {
    roles.value = await listRoles()
  } catch {
    roles.value = []
  }
}

async function saveSettings() {
  settingsSaving.value = true
  try {
    const data = await updateRealnameSettings({
      unverifiedRoleId: settings.unverifiedRoleId,
      unverifiedRoleName: settings.unverifiedRoleName,
      pendingRoleId: settings.pendingRoleId,
      pendingRoleName: settings.pendingRoleName,
      approvedRoleId: settings.approvedRoleId,
      approvedRoleName: settings.approvedRoleName,
    })
    Object.assign(settings, data)
    ElMessage.success('已保存')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    settingsSaving.value = false
  }
}

watch(() => route.query, load, { deep: true })

onMounted(() => {
  load()
  loadOptions()
  loadSettings()
  loadRoles()
})
</script>

<template>
  <div class="realname-review">
    <el-card shadow="never">
      <el-button v-if="userStore.can('realname.review')" text type="primary" @click="reviewHistory?.open()">
        实名审核记录
      </el-button>
      <el-tabs v-model="activeTab">
        <!-- ============ 审核区 ============ -->
        <el-tab-pane label="待审列表" name="review">
          <div class="toolbar">
            <div class="filter-bar">
              <el-input
                v-model="state.kw"
                placeholder="搜索用户名 / 姓名 / 文化课班级"
                clearable
                class="filter-keyword"
                @keyup.enter="handleSearch"
              />
              <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
              <el-button :icon="Refresh" @click="handleReset">重置</el-button>
            </div>
          </div>

          <el-table v-loading="loading" :data="items" stripe>
            <el-table-column prop="userId" label="ID" width="80" />
            <el-table-column prop="username" label="用户名" min-width="130">
          <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.username" fallback="—" hide-badges /></template>
        </el-table-column>
            <el-table-column label="真实姓名" min-width="120">
              <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.realname || '-'" plain /></template>
            </el-table-column>
            <el-table-column label="年级" min-width="110">
              <template #default="{ row }">{{ row.gradeName || '-' }}</template>
            </el-table-column>
            <el-table-column label="教学班" min-width="140">
              <template #default="{ row }">{{ row.clazzName || '未分班' }}</template>
            </el-table-column>
            <el-table-column label="文化课班级" min-width="120" show-overflow-tooltip>
              <template #default="{ row }">{{ row.cultureClass || '-' }}</template>
            </el-table-column>
            <el-table-column label="提交时间" width="170">
              <template #default="{ row }">{{ formatDateTime(row.submitAt) }}</template>
            </el-table-column>
            <!-- @vue-generic {RealnamePendingItemVO} -->
            <el-table-column label="操作" width="235" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-if="userStore.can('realname.review')"
                  size="small"
                  type="primary"
                  @click="openApprove(row)"
                >
                  通过
                </el-button>
                <el-button
                  v-if="userStore.can('realname.review')"
                  size="small"
                  type="danger"
                  @click="openReject(row)"
                >
                  拒绝
                </el-button>
                <el-button size="small" text @click="reviewHistory?.open(row.userId)">历史</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty description="暂无待审核的实名申请" />
            </template>
          </el-table>

          <div class="pager">
            <el-pagination
              v-model:current-page="state.page"
              v-model:page-size="state.size"
              :total="total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next, jumper"
              @current-change="load"
              @size-change="handleSearch"
            />
          </div>
        </el-tab-pane>

        <!-- ============ 设置区 ============ -->
        <el-tab-pane label="角色绑定设置" name="settings">
          <div v-loading="settingsLoading" class="settings-wrap">
            <el-alert
              type="info"
              :closable="false"
              show-icon
              class="settings-tip"
              title="按实名状态自动换挂角色"
              description="用户提交 / 通过 / 被拒时，系统自动把其角色切换为下表对应角色（提交后挂「待审核」角色，通过后挂「已通过」角色）。留空表示不换角色。"
            />

            <el-form label-width="130px" class="settings-form">
              <el-form-item label="未提交 / 已拒绝">
                <el-select
                  v-model="settings.unverifiedRoleId"
                  placeholder="选择角色（留空 = 不换）"
                  clearable
                  class="w-full"
                >
                  <el-option v-for="r in roleOptions" :key="r.id" :label="r.name" :value="r.id" />
                </el-select>
              </el-form-item>
              <el-form-item label="待审核">
                <el-select
                  v-model="settings.pendingRoleId"
                  placeholder="选择角色（留空 = 不换）"
                  clearable
                  class="w-full"
                >
                  <el-option v-for="r in roleOptions" :key="r.id" :label="r.name" :value="r.id" />
                </el-select>
              </el-form-item>
              <el-form-item label="已通过">
                <el-select
                  v-model="settings.approvedRoleId"
                  placeholder="选择角色（留空 = 不换）"
                  clearable
                  class="w-full"
                >
                  <el-option v-for="r in roleOptions" :key="r.id" :label="r.name" :value="r.id" />
                </el-select>
              </el-form-item>
              <el-form-item>
                <el-button type="primary" :loading="settingsSaving" @click="saveSettings">保存设置</el-button>
              </el-form-item>
            </el-form>

            <p v-if="!roleListAvailable" class="roles-hint">
              未能加载全部角色（需要 role.manage 权限），当前仅显示已配置角色。可联系管理员在「角色管理」中查看。
            </p>
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 通过 dialog（可纠正姓名 / 年级 / 班级） -->
    <el-dialog v-model="approveVisible" title="通过实名认证" width="520px" destroy-on-close>
      <el-form :model="approveForm" label-width="96px">
        <el-form-item label="用户名">
          <span><UserName :user-id="approveTarget?.userId" :name="approveTarget?.username" plain /></span>
        </el-form-item>
        <el-form-item label="真实姓名">
          <el-input v-model="approveForm.realname" placeholder="真实姓名" maxlength="32" />
        </el-form-item>
        <el-form-item label="年级">
          <el-select v-model="approveForm.gradeId" placeholder="选择年级" clearable class="w-full" @change="approveForm.clazzId = undefined">
            <el-option v-for="g in grades" :key="g.id" :label="g.name" :value="g.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="教学班">
          <el-select v-model="approveForm.clazzId" placeholder="选择教学班（可选）" clearable class="w-full">
            <el-option
              v-for="c in classesOfGrade(approveForm.gradeId)"
              :key="c.id"
              :label="c.name"
              :value="c.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="文化课班级">
          <el-input v-model="approveForm.cultureClass" placeholder="如 高一3班（可选）" maxlength="32" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="approveVisible = false">取消</el-button>
        <el-button type="primary" :loading="approving" @click="confirmApprove">确认通过</el-button>
      </template>
    </el-dialog>

    <AccountReviewHistory ref="reviewHistory" kind="realname" admin />

    <!-- 拒绝 dialog -->
    <el-dialog v-model="rejectVisible" title="拒绝实名认证" width="480px" destroy-on-close>
      <p class="reject-user">用户：<UserName :user-id="rejectTarget?.userId" :name="rejectTarget?.username" plain />（{{ rejectTarget?.realname || '未填姓名' }}）</p>
      <ReasonPresets :presets="moderationReasons.realname" @select="rejectReason = $event" />
      <el-input
        v-model="rejectReason"
        type="textarea"
        :rows="3"
        maxlength="200"
        show-word-limit
        placeholder="请填写拒绝理由，用户可查看"
      />
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="rejecting" :disabled="!rejectReason.trim()" @click="confirmReject">确认拒绝</el-button>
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

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.settings-wrap {
  max-width: 560px;
}

.settings-tip {
  margin-bottom: 18px;
}

.settings-form {
  margin-top: 8px;
}

.w-full {
  width: 100%;
}

.roles-hint {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.reject-user {
  margin: 0 0 12px;
  font-size: 14px;
  color: var(--oj-text-secondary);
}
</style>
