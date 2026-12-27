<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Upload } from '@element-plus/icons-vue'
import {
  downloadUserImportTemplate,
  importUsers,
  previewUserImportByFile,
  previewUserImportByText,
} from '@/api/adminUser'
import type { UserImportPreviewVO, UserImportResultVO } from '@/types/api'

const emit = defineEmits<{ (e: 'success'): void }>()

const visible = ref(false)
const mode = ref<'file' | 'text'>('file')
const file = ref<File | null>(null)
const text = ref('')
const previewing = ref(false)
const preview = ref<UserImportPreviewVO | null>(null)
const importing = ref(false)
const result = ref<UserImportResultVO | null>(null)

/** 由父组件调用：重置状态并打开弹窗。 */
function open() {
  mode.value = 'file'
  file.value = null
  text.value = ''
  preview.value = null
  result.value = null
  visible.value = true
}

/** 上传组件 change：取原始 File（auto-upload=false） */
function onFileChange(uploadFile: { raw?: File }) {
  file.value = uploadFile.raw ?? null
  preview.value = null
  result.value = null
}

function onFileRemove() {
  file.value = null
  preview.value = null
  result.value = null
}

/** 预览结果的合并行（成功 + 非法 + 重复），按行号排序 */
const rowsView = computed(() => {
  const p = preview.value
  if (!p) return []
  const rows: Array<{
    row: number
    userId?: number | null
    username: string
    email?: string | null
    realname: string | null
    grade: string | null
    clazz?: string | null
    cultureClass?: string | null
    password: string
    status: string
    reason: string | null
  }> = []
  for (const v of p.valid) rows.push({ ...v })
  for (const e of p.invalid) rows.push({ row: e.row, username: e.username, email: null, realname: null, grade: null, clazz: null, password: '', status: 'invalid', reason: e.reason })
  for (const e of p.duplicates) rows.push({ row: e.row, userId: e.userId, username: e.username, email: null, realname: null, grade: null, clazz: null, password: '', status: 'duplicate', reason: e.reason })
  rows.sort((a, b) => a.row - b.row)
  return rows
})

const skippedCount = computed(() => {
  const p = preview.value
  return p ? p.invalid.length + p.duplicates.length : 0
})

async function downloadTemplate() {
  try {
    const blob = await downloadUserImportTemplate()
    const url = URL.createObjectURL(blob instanceof Blob ? blob : new Blob([blob as BlobPart]))
    const a = document.createElement('a')
    a.href = url
    a.download = '用户导入模板.xlsx'
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

async function doPreviewImport() {
  if (mode.value === 'file' && !file.value) {
    ElMessage.warning('请先选择 Excel(.xlsx) 或 CSV 文件')
    return
  }
  if (mode.value === 'text' && !text.value.trim()) {
    ElMessage.warning('请粘贴 CSV 内容')
    return
  }
  previewing.value = true
  result.value = null
  try {
    const res =
      mode.value === 'file'
        ? await previewUserImportByFile(file.value as File)
        : await previewUserImportByText(text.value)
    preview.value = res
    if (res.error) {
      ElMessage.warning(res.error)
    }
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    previewing.value = false
  }
}

async function doConfirmImport() {
  const p = preview.value
  if (!p || p.error) return
  if (p.valid.length === 0) {
    ElMessage.warning('没有可导入的行')
    return
  }
  importing.value = true
  try {
    const res = await importUsers(p.valid)
    result.value = res
    ElMessage.success(`导入完成：新增 ${res.inserted}，跳过 ${res.skipped}`)
    emit('success')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    importing.value = false
  }
}

function rowTagType(status: string): 'success' | 'danger' | 'warning' {
  if (status === 'ok') return 'success'
  if (status === 'duplicate') return 'warning'
  return 'danger'
}

function rowStatusText(status: string): string {
  if (status === 'ok') return '✓ 可导入'
  if (status === 'duplicate') return '⚠ 重复'
  return '✗ 非法'
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="批量导入用户" width="880px" top="6vh" destroy-on-close>
    <!-- 步骤 1：下载模板 + 选择文件/粘贴 -->
    <div class="import-steps">
      <el-button :icon="Upload" @click="downloadTemplate">下载 Excel 模板</el-button>
      <span class="muted">模板表头：username,email,password,realname,grade,clazz,campus,culture_class</span>
    </div>

    <el-radio-group v-model="mode" class="import-mode" @change="preview = null; result = null">
      <el-radio-button value="file">上传 Excel/CSV 文件</el-radio-button>
      <el-radio-button value="text">粘贴 CSV 文本</el-radio-button>
    </el-radio-group>

    <div v-if="mode === 'file'" class="import-upload">
      <el-upload
        :auto-upload="false"
        :limit="1"
        accept=".xlsx,.csv"
        :on-change="onFileChange"
        :on-remove="onFileRemove"
      >
        <el-button :icon="Upload">选择文件</el-button>
        <template #tip>
          <div class="el-upload__tip">支持 Excel(.xlsx) 或 UTF-8 CSV（兼容 BOM）；密码留空则使用默认密码 {{ preview?.defaultPassword || '123456' }}</div>
        </template>
      </el-upload>
    </div>
    <el-input
      v-else
      v-model="text"
      type="textarea"
      :rows="8"
      placeholder="username,email,password,realname,grade,clazz,campus,culture_class&#10;zhangsan,zhangsan@example.com,,张三,高一,高一A班,河间校区,高一3班"
      class="import-textarea"
    />

    <div class="import-actions">
      <el-button type="primary" :loading="previewing" @click="doPreviewImport">预览校验</el-button>
      <span v-if="preview && !preview.error" class="muted">
        共 <b class="oj-num">{{ preview.total }}</b> 条，可导入
        <b class="oj-num">{{ preview.valid.length }}</b>，跳过
        <b class="oj-num">{{ skippedCount }}</b>
        <span v-if="preview.willGeneratePassword > 0">
          （其中 <b class="oj-num">{{ preview.willGeneratePassword }}</b> 条将使用默认密码
          {{ preview.defaultPassword }}）
        </span>
      </span>
    </div>

    <!-- 预览表格 -->
    <el-table
      v-if="preview && !preview.error"
      :data="rowsView"
      size="small"
      max-height="340"
      class="import-table"
    >
      <el-table-column prop="row" label="行" width="56" align="center" />
      <el-table-column prop="username" label="用户名" min-width="120">
        <template #default="{ row }"><UserName :user-id="row.userId" :name="row.username" fallback="" plain /></template>
      </el-table-column>
      <el-table-column label="姓名" min-width="90">
        <template #default="{ row }">
          <span v-if="row.realname">{{ row.realname }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="校区 / 年级 / 班级" min-width="160">
        <template #default="{ row }">
          <span v-if="row.campus || row.grade || row.clazz">{{ [row.campus, row.grade, row.clazz].filter(Boolean).join(' / ') }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="文化课班级" min-width="110">
        <template #default="{ row }">
          <span v-if="row.cultureClass">{{ row.cultureClass }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="邮箱" min-width="180">
        <template #default="{ row }">
          <span v-if="row.email">{{ row.email }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="密码" width="120">
        <template #default="{ row }">
          <span v-if="row.status !== 'ok'">-</span>
          <span v-else-if="row.password">已填写</span>
          <span v-else class="muted">默认 {{ preview?.defaultPassword }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="110" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="rowTagType(row.status)" effect="plain">
            {{ rowStatusText(row.status) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="说明" min-width="200">
        <template #default="{ row }">
          <span :class="{ muted: row.status === 'ok' }">{{ row.reason || '—' }}</span>
        </template>
      </el-table-column>
    </el-table>

    <el-alert
      v-if="preview && preview.error"
      :title="preview.error"
      type="error"
      :closable="false"
      show-icon
    />

    <!-- 导入结果 -->
    <el-alert
      v-if="result"
      type="success"
      :closable="false"
      show-icon
      class="import-result"
    >
      <template #title>
        导入完成：新增 <b class="oj-num">{{ result.inserted }}</b> 人，跳过
        <b class="oj-num">{{ result.skipped }}</b> 人，失败
        <b class="oj-num">{{ result.failed.length }}</b> 人
      </template>
      <div class="import-result-note">
        初始密码 <b>{{ result.defaultPassword }}</b>（共
        <b class="oj-num">{{ result.defaultPasswordUsed }}</b> 人使用），建议学生首次登录后及时修改。
      </div>
      <ul v-if="result.failed.length" class="import-fail-list">
        <li v-for="(f, i) in result.failed" :key="i">
          第 {{ f.row }} 行 <UserName :user-id="f.userId" :name="f.username" fallback="(空)" plain />：{{ f.reason }}
        </li>
      </ul>
      <ul v-if="result.warnings.length" class="import-warn-list">
        <li v-for="(w, i) in result.warnings" :key="i">{{ w }}</li>
      </ul>
    </el-alert>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
      <el-button
        type="primary"
        :disabled="!preview || !!preview.error || preview.valid.length === 0"
        :loading="importing"
        @click="doConfirmImport"
      >
        确认导入{{ preview && !preview.error ? `（${preview.valid.length} 条）` : '' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.muted {
  color: var(--oj-text-muted);
}

/* ---------- 批量导入（阶段37） ---------- */
.import-steps {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.import-mode {
  margin-bottom: 12px;
}

.import-upload {
  margin-bottom: 8px;
}

.import-textarea {
  margin-bottom: 8px;
}

.import-actions {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  margin: 8px 0 12px;
}

.import-table {
  margin-bottom: 12px;
}

.import-result {
  margin-top: 12px;
}

.import-result-note {
  margin-top: 6px;
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.import-fail-list,
.import-warn-list {
  margin: 6px 0 0;
  padding-left: 18px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--oj-text-muted);
}
</style>
