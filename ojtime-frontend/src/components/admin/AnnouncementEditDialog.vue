<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { createAnnouncement, updateAnnouncement } from '@/api/announcement'
import { useUserStore } from '@/stores/user'
import { listEnabledCampuses } from '@/api/campus'
import type { AnnouncementVO, CampusVO } from '@/types/api'
import MarkdownEditor from '@/components/MarkdownEditor.vue'
import { limitOf } from '@/composables/useContentLimits'
import { useDialogDraft } from '@/composables/useDialogDraft'

const emit = defineEmits<{
  (e: 'saved'): void
}>()

// ---------------------------------------------------------------------------
// 新建 / 编辑 dialog
// ---------------------------------------------------------------------------

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

// 校区（多校区改造 R5b）：'' = 全校公告（需校级权限），否则只在该校区显示
const campuses = ref<CampusVO[]>([])
async function loadCampuses() {
  try {
    campuses.value = await listEnabledCampuses()
  } catch {
    campuses.value = []
  }
}
onMounted(loadCampuses)

const form = reactive({
  campusId: '' as number | '',
  title: '',
  content: '',
  highlight: false,
  pin: 0,
  published: true,
  popup: false,
  popupDeadline: null as string | null,
})

// 字数限制（阶段143）
const titleMax = computed(() => limitOf('limit.announcement.title'))
const contentMax = computed(() => limitOf('limit.announcement.content'))

const rules: FormRules = {
  title: [{ required: true, message: '请填写标题', trigger: 'blur' }],
}

// 草稿：区分创建/编辑模式
const draftKey = computed(() =>
  dialogMode.value === 'create' ? 'announcement-create' : `announcement-edit-${editingId.value ?? 'new'}`,
)

const { clearDraft } = useDialogDraft({
  visible: dialogVisible,
  form,
  key: draftKey,
  debounceMs: 600,
})

function resetForm() {
  form.title = ''
  form.content = ''
  form.highlight = false
  form.pin = 0
  form.campusId = ''
  form.published = true
  form.popup = false
  form.popupDeadline = null
  formRef.value?.clearValidate()
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  resetForm()
  dialogVisible.value = true
}

function openEdit(row: AnnouncementVO) {
  dialogMode.value = 'edit'
  editingId.value = row.id
  resetForm()
  form.title = row.title
  form.content = row.content ?? ''
  form.highlight = row.highlight
  form.pin = row.pin ?? 0
  form.campusId = row.campusId ?? ''
  form.published = row.published
  form.popup = !!row.popup
  form.popupDeadline = row.popupDeadline ?? null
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
  if (form.title.length > titleMax.value || form.content.length > contentMax.value) {
    ElMessage.warning('内容超出字数上限，请删减后再保存')
    return
  }
  if (form.popup && !form.popupDeadline) {
    ElMessage.warning('开启进站弹窗提醒时，请填写弹窗截止时间')
    return
  }
  saving.value = true
  try {
    const payload = {
      campusId: form.campusId === '' ? null : form.campusId,
      schoolWide: form.campusId === '' && canManageSchool(),
      title: form.title,
      content: form.content,
      highlight: form.highlight,
      pin: form.pin,
      published: form.published,
      popup: form.popup,
      popupDeadline: form.popup ? form.popupDeadline : null,
    }
    if (dialogMode.value === 'create') {
      await createAnnouncement(payload)
      ElMessage.success('公告已发布')
    } else if (editingId.value != null) {
      await updateAnnouncement(editingId.value, payload)
      ElMessage.success('公告已保存')
    }
    clearDraft()
    dialogVisible.value = false
    emit('saved')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

defineExpose({ openCreate, openEdit })
function allowedCampuses() {
  const ownCampus = useUserStore().userInfo?.campusId
  return canManageSchool() ? campuses.value : campuses.value.filter(campus => campus.id === ownCampus)
}

function canManageSchool() {
  return useUserStore().can('announcement.manage.school')
}
</script>

<template>
  <!-- 新建 / 编辑 dialog -->
  <el-dialog
    v-model="dialogVisible"
    :title="dialogMode === 'create' ? '新建公告' : '编辑公告'"
    width="1000px"
    destroy-on-close
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
      <el-form-item label="标题" prop="title">
        <el-input v-model="form.title" placeholder="公告标题" :maxlength="titleMax" show-word-limit />
      </el-form-item>
      <el-form-item label="校区">
        <el-select
          v-model="form.campusId"
          :placeholder="canManageSchool() ? '全校公告' : '本校区公告'"
          clearable
          :value-on-clear="''"
          style="width: 260px"
        >
          <el-option v-if="canManageSchool()" label="全校（所有校区）" value="" />
          <el-option v-for="c in allowedCampuses()" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
        <span class="hint-inline" style="margin-left: 8px">
          留空 = 全校公告（需校级权限）；选具体校区 = 只在该校区显示
        </span>
      </el-form-item>
      <el-form-item label="内容">
        <MarkdownEditor
          v-model="form.content"
          placeholder="支持 Markdown 语法"
          :rows="10"
          :maxlength="contentMax"
        />
      </el-form-item>
      <el-row :gutter="12">
        <el-col :span="8">
          <el-form-item label="高亮">
            <el-switch v-model="form.highlight" />
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="置顶权重">
            <el-input-number v-model="form.pin" :min="0" :step="1" class="w-full" />
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="发布">
            <el-switch v-model="form.published" active-text="发布" inactive-text="隐藏" />
          </el-form-item>
        </el-col>
      </el-row>
      <el-row :gutter="12">
        <el-col :span="8">
          <el-form-item label="弹窗提醒">
            <el-switch v-model="form.popup" active-text="开" inactive-text="关" />
          </el-form-item>
        </el-col>
        <el-col :span="16">
          <el-form-item label="截止时间">
            <el-date-picker
              v-model="form.popupDeadline"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ssZ"
              placeholder="弹窗截止时间（过期不再弹）"
              :disabled="!form.popup"
              class="w-full"
            />
          </el-form-item>
        </el-col>
      </el-row>
      <el-form-item v-if="form.popup" label=" ">
        <span class="popup-hint">开启后，用户进站时若未读过此公告，会弹窗提醒一次（仅最新一条），截止时间后自动不再弹。</span>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="handleCancel">取消</el-button>
      <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.w-full {
  width: 100%;
}

.popup-hint {
  font-size: 12.5px;
  color: var(--oj-text-muted, #909399);
  line-height: 1.6;
}
</style>
