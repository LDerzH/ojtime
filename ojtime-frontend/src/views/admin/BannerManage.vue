<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules, UploadFile } from 'element-plus'
import { Delete, Edit, Plus, Upload } from '@element-plus/icons-vue'
import {
  adminListBanners,
  createBanner,
  deleteBanner,
  updateBanner,
} from '@/api/banner'
import { uploadFile } from '@/api/file'
import { limitOf } from '@/composables/useContentLimits'
import { useDialogDraft } from '@/composables/useDialogDraft'
import { listEnabledCampuses } from '@/api/campus'
import type { BannerVO, CampusVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()

const loading = ref(false)
const items = ref<BannerVO[]>([])

async function load() {
  loading.value = true
  try {
    items.value = await adminListBanners()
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
const saving = ref(false)
const formRef = ref<FormInstance>()

// 校区（多校区改造 R5b）：'' = 全校可见
const campuses = ref<CampusVO[]>([])
async function loadCampuses() {
  try {
    campuses.value = await listEnabledCampuses()
  } catch {
    campuses.value = []
  }
}

const form = reactive({
  campusId: '' as number | '',
  title: '',
  imageUrl: '',
  linkUrl: '',
  sort: 0,
  enabled: true,
  startAt: null as Date | null,
  endAt: null as Date | null,
})

const rules: FormRules = {
  title: [{ required: true, message: '请填写标题', trigger: 'blur' }],
  imageUrl: [{ required: true, message: '请填写图片地址', trigger: 'blur' }],
}

// 字数限制（阶段143）
const bannerTitleMax = computed(() => limitOf('limit.banner.title'))

// 草稿：区分创建/编辑模式
const draftKey = computed(() =>
  dialogMode.value === 'create' ? 'banner-create' : `banner-edit-${editingId.value ?? 'new'}`,
)
const { clearDraft } = useDialogDraft({
  visible: dialogVisible,
  form,
  key: draftKey,
  debounceMs: 600,
  onRestored: (d) => {
    for (const f of ['startAt', 'endAt'] as const) {
      const v = (d as any)[f]
      if (typeof v === 'string') (form as any)[f] = new Date(v)
    }
  },
})

// ---------------------------------------------------------------------------
// 本地上传（135）：走通用图床 POST /api/files?scope=banner，回填相对地址
// ---------------------------------------------------------------------------
const bannerUploading = ref(false)

async function onBannerPick(upload: UploadFile) {
  const raw = upload?.raw
  if (!raw) return
  bannerUploading.value = true
  try {
    const { url } = await uploadFile(raw, 'banner')
    form.imageUrl = url
    ElMessage.success('图片已上传，可继续调整后保存')
  } catch {
    // 失败原因（类型不符 / 超限 / 超配额 / 太频繁）由 request 拦截器统一弹出
  } finally {
    bannerUploading.value = false
  }
}

function resetForm() {
  form.campusId = ''
  form.title = ''
  form.imageUrl = ''

  form.linkUrl = ''
  form.sort = 0
  form.enabled = true
  form.startAt = null
  form.endAt = null
  formRef.value?.clearValidate()
}

function formCampusId(row: BannerVO) {
  return row.campusId ?? ''
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  resetForm()
  dialogVisible.value = true
}

function openEdit(row: BannerVO) {
  dialogMode.value = 'edit'
  editingId.value = row.id
  resetForm()
  form.campusId = row.campusId ?? ''
  form.campusId = formCampusId(row)
  form.title = row.title
  form.imageUrl = row.imageUrl
  form.linkUrl = row.linkUrl ?? ''
  form.sort = row.sort ?? 0
  form.enabled = row.enabled
  form.startAt = row.startAt ? new Date(row.startAt) : null
  form.endAt = row.endAt ? new Date(row.endAt) : null
  dialogVisible.value = true
}

/**
 * 时间窗状态标签（未开始 / 展示中 / 已结束 / 已停用）。
 * 与后端公开接口口径一致：startAt/endAt 为空表示该侧不限。
 */
function scheduleStatus(row: BannerVO): { label: string; type: 'success' | 'warning' | 'info' } {
  if (!row.enabled) return { label: '已停用', type: 'info' }
  const now = Date.now()
  const start = row.startAt ? new Date(row.startAt).getTime() : null
  const end = row.endAt ? new Date(row.endAt).getTime() : null
  if (start !== null && now < start) return { label: '未开始', type: 'warning' }
  if (end !== null && now > end) return { label: '已结束', type: 'info' }
  return { label: '展示中', type: 'success' }
}

/** 构造完整更新载荷（更新接口时间窗为「整体覆盖」语义，避免部分提交误清时间窗）。 */
function toPayload(row: BannerVO, enabled: boolean) {
  return {
    campusId: row.campusId ?? null,
    title: row.title,
    imageUrl: row.imageUrl,
    linkUrl: row.linkUrl ?? null,
    sort: row.sort ?? 0,
    enabled,
    startAt: row.startAt ?? null,
    endAt: row.endAt ?? null,
  }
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
    if (form.startAt && form.endAt && form.endAt.getTime() < form.startAt.getTime()) {
      ElMessage.warning('下线时间不能早于上线时间')
      saving.value = false
      return
    }
    const payload = {
      campusId: form.campusId === '' ? null : form.campusId,
      schoolWide: form.campusId === '' && canManageSchool(),
      title: form.title,
      imageUrl: form.imageUrl,
      linkUrl: form.linkUrl.trim() ? form.linkUrl.trim() : null,
      sort: form.sort,
      enabled: form.enabled,
      startAt: form.startAt ? form.startAt.toISOString() : null,
      endAt: form.endAt ? form.endAt.toISOString() : null,
    }
    if (dialogMode.value === 'create') {
      await createBanner(payload)
      ElMessage.success('横幅已创建')
    } else if (editingId.value != null) {
      await updateBanner(editingId.value, payload)
      ElMessage.success('横幅已保存')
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

async function toggleEnabled(row: BannerVO) {
  try {
    await updateBanner(row.id, toPayload(row, !row.enabled))
    ElMessage.success(row.enabled ? '已停用' : '已启用')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

async function handleDelete(row: BannerVO) {
  try {
    await ElMessageBox.confirm(`确定删除横幅「${row.title}」吗？`, '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteBanner(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

onMounted(() => {
  load()
  loadCampuses()
})
function allowedCampuses() {
  const ownCampus = useUserStore().userInfo?.campusId
  return canManageSchool() ? campuses.value : campuses.value.filter(campus => campus.id === ownCampus)
}

function canManageSchool() {
  return useUserStore().can('announcement.manage.school')
}
</script>

<template>
  <div class="banner-manage">
    <el-card shadow="never">
      <div class="toolbar">
        <span class="toolbar-hint">
          横幅展示在首页顶部；排序权重越小越靠前。仅「已启用」且当前时间在上线/下线区间内的横幅对访客可见。
        </span>
        <el-button v-if="userStore.can('banner.manage')" type="primary" :icon="Plus" @click="openCreate">新建横幅</el-button>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="预览" width="160">
          <template #default="{ row }">
            <img v-if="row.imageUrl" :src="row.imageUrl" class="banner-thumb" :alt="row.title" />
            <span v-else class="cell-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="标题" min-width="180">
          <template #default="{ row }">{{ row.title }}</template>
        </el-table-column>
        <el-table-column label="跳转地址" min-width="200">
          <template #default="{ row }">
            <a
              v-if="row.linkUrl"
              :href="row.linkUrl"
              class="banner-link"
              target="_blank"
              rel="noopener"
            >{{ row.linkUrl }}</a>
            <span v-else class="cell-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="排序" width="90" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.sort ?? 0 }}</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {BannerVO} -->
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="scheduleStatus(row).type" effect="plain">
              {{ scheduleStatus(row).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="上线时间" width="170">
          <template #default="{ row }">
            <span v-if="row.startAt">{{ formatDateTime(row.startAt) }}</span>
            <span v-else class="cell-muted">不限</span>
          </template>
        </el-table-column>
        <el-table-column label="下线时间" width="170">
          <template #default="{ row }">
            <span v-if="row.endAt">{{ formatDateTime(row.endAt) }}</span>
            <span v-else class="cell-muted">不限</span>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <!-- @vue-generic {BannerVO} -->
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button v-if="userStore.can('banner.manage')" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="userStore.can('banner.manage')" size="small" @click="toggleEnabled(row)">
              {{ row.enabled ? '停用' : '启用' }}
            </el-button>
            <el-button
              v-if="userStore.can('banner.manage')"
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
    </el-card>

    <!-- 新建 / 编辑 dialog -->
    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新建横幅' : '编辑横幅'"
      width="640px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="88px">
        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" placeholder="横幅标题（后台标识）" :maxlength="bannerTitleMax" show-word-limit />
        </el-form-item>
        <el-form-item label="图片地址" prop="imageUrl">
          <div class="img-url-row">
            <el-input
              v-model="form.imageUrl"
              placeholder="https://... 图片 URL（可手填外链，也可点右侧本地上传）"
              maxlength="512"
              class="img-url-input"
            />
            <el-upload
              :auto-upload="false"
              :show-file-list="false"
              accept="image/png,image/jpeg,image/gif,image/webp"
              :on-change="onBannerPick"
            >
              <el-button :icon="Upload" :loading="bannerUploading">上传</el-button>
            </el-upload>
          </div>
        </el-form-item>
        <el-form-item label="校区">
          <el-select
            v-model="form.campusId"
            :placeholder="canManageSchool() ? '全校可见' : '本校区'"
            clearable
            :value-on-clear="''"
            style="width: 260px"
          >
            <el-option v-if="canManageSchool()" label="全校（所有校区）" value="" />
            <el-option v-for="c in allowedCampuses()" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
          <span class="hint-inline" style="margin-left: 8px">
            留空 = 全校可见；选具体校区 = 只在该校区展示
          </span>
        </el-form-item>
        <el-form-item label="跳转地址">
          <el-input v-model="form.linkUrl" placeholder="点击横幅跳转的链接，可留空" maxlength="512" />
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
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="上线时间">
              <el-date-picker
                v-model="form.startAt"
                type="datetime"
                placeholder="可选，留空=立即生效"
                format="YYYY-MM-DD HH:mm"
                class="w-full"
                clearable
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="下线时间">
              <el-date-picker
                v-model="form.endAt"
                type="datetime"
                placeholder="可选，留空=永久生效"
                format="YYYY-MM-DD HH:mm"
                class="w-full"
                clearable
              />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item v-if="form.imageUrl" label="预览">
          <img :src="form.imageUrl" class="banner-preview" alt="预览" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handleCancel">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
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
}

.banner-thumb {
  width: 132px;
  height: 56px;
  object-fit: cover;
  border: 1px solid var(--oj-border);
  border-radius: 2px;
  background-color: var(--oj-card-bg);
}

.banner-preview {
  width: 100%;
  max-height: 180px;
  object-fit: contain;
  border: 1px solid var(--oj-border);
  border-radius: 2px;
}

.img-url-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}

.img-url-input {
  flex: 1;
  min-width: 0;
}

.banner-link {
  color: var(--oj-accent);
  text-decoration: none;
  word-break: break-all;
}

.cell-muted {
  color: var(--oj-text-muted);
}

.w-full {
  width: 100%;
}
</style>
