<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Download, Upload } from '@element-plus/icons-vue'
import { downloadTeachPlanTemplate, importTeachPlan } from '@/api/teachPlan'
import type { TeachPlanImportResultVO } from '@/types/api'

/**
 * 教学计划导入弹窗（155 Slice1）：上传 xlsx/csv → 预览校验（dry-run，不落库）→ 确认落库。
 * 可导入为新计划，也可导入到已有计划（open({ planId })）。
 */
const emit = defineEmits<{ (e: 'success', planId: number): void }>()

const visible = ref(false)
const file = ref<File | null>(null)
const previewing = ref(false)
const importing = ref(false)
const preview = ref<TeachPlanImportResultVO | null>(null)
const result = ref<TeachPlanImportResultVO | null>(null)
const title = ref('')
const planId = ref<number | null>(null)

function open(opts: { planId?: number | null; title?: string } = {}) {
  visible.value = true
  file.value = null
  preview.value = null
  result.value = null
  planId.value = opts.planId ?? null
  title.value = opts.title ?? ''
}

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

async function downloadTemplate() {
  try {
    const blob = await downloadTeachPlanTemplate()
    const url = URL.createObjectURL(blob instanceof Blob ? blob : new Blob([blob as BlobPart]))
    const a = document.createElement('a')
    a.href = url
    a.download = '教学计划导入模板.xlsx'
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch {
    // 拦截器已提示
  }
}

async function doPreview() {
  if (!file.value) {
    ElMessage.warning('请先选择 Excel(.xlsx) 或 CSV 文件')
    return
  }
  previewing.value = true
  result.value = null
  try {
    preview.value = await importTeachPlan(file.value, {
      dryRun: true,
      title: title.value || undefined,
      planId: planId.value,
    })
    if (preview.value.errors.length) {
      ElMessage.warning(preview.value.errors[0])
    }
  } catch {
    // 拦截器已提示
  } finally {
    previewing.value = false
  }
}

async function doConfirm() {
  if (!file.value || !preview.value) return
  if (preview.value.errorRows > 0) {
    ElMessage.warning('存在不合法行，请修正后重新上传')
    return
  }
  importing.value = true
  try {
    result.value = await importTeachPlan(file.value, {
      dryRun: false,
      title: title.value || undefined,
      planId: planId.value,
    })
    ElMessage.success('导入成功')
    if (result.value.planId) emit('success', result.value.planId)
  } catch {
    // 拦截器已提示
  } finally {
    importing.value = false
  }
}

const canConfirm = computed(
  () =>
    !!preview.value &&
    !preview.value.created &&
    preview.value.errorRows === 0 &&
    preview.value.validRows > 0,
)

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="导入教学计划" width="900px" top="6vh" destroy-on-close>
    <div class="imp-steps">
      <el-button :icon="Download" @click="downloadTemplate">下载导入模板</el-button>
      <span class="muted">支持 Excel(.xlsx) 与 UTF-8 CSV；表头：阶段序号,阶段名称,教学目标,知识点,难度下界,难度上界,建议课时,每课题量</span>
    </div>

    <el-form label-width="90px" class="imp-form">
      <el-form-item v-if="!planId" label="计划标题">
        <el-input v-model="title" placeholder="留空则使用「导入的教学计划」" maxlength="200" />
      </el-form-item>
      <el-form-item label="文件">
        <el-upload
          :auto-upload="false"
          :limit="1"
          accept=".xlsx,.csv"
          :on-change="onFileChange"
          :on-remove="onFileRemove"
        >
          <el-button :icon="Upload">选择文件</el-button>
          <template #tip>
            <div class="el-upload__tip">先「预览校验」确认无误，再「确认导入」。</div>
          </template>
        </el-upload>
      </el-form-item>
    </el-form>

    <div class="imp-actions">
      <el-button type="primary" :loading="previewing" @click="doPreview">预览校验</el-button>
      <span v-if="preview" class="muted">
        共 <b class="oj-num">{{ preview.totalRows }}</b> 行，可导入
        <b class="oj-num">{{ preview.validRows }}</b>，错误
        <b class="oj-num">{{ preview.errorRows }}</b>
      </span>
    </div>

    <el-alert
      v-for="(e, i) in preview?.errors || []"
      :key="i"
      :title="e"
      type="error"
      :closable="false"
      show-icon
      class="imp-alert"
    />
    <el-alert
      v-for="(w, i) in preview?.warnings || []"
      :key="'w' + i"
      :title="w"
      type="warning"
      :closable="false"
      class="imp-alert"
    />

    <el-table v-if="preview && preview.stages.length" :data="preview.stages" size="small" max-height="340">
      <el-table-column prop="line" label="行" width="52" align="center" />
      <el-table-column prop="seq" label="序号" width="60" align="center" />
      <el-table-column label="阶段名称" min-width="180">
        <template #default="{ row }">{{ row.title || '—' }}</template>
      </el-table-column>
      <el-table-column label="知识点" min-width="180">
        <template #default="{ row }">
          <span v-if="row.tagNames?.length">{{ row.tagNames.join('、') }}</span>
          <span v-else class="muted">—</span>
          <el-tag
            v-for="(u, i) in row.tagUnmatched || []"
            :key="i"
            size="small"
            type="warning"
            effect="plain"
            class="ml"
          >{{ u }} 未匹配</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="难度" width="90" align="center">
        <template #default="{ row }">
          {{ row.difficultyMin ?? '-' }} ~ {{ row.difficultyMax ?? '-' }}
        </template>
      </el-table-column>
      <el-table-column label="课时/题量" width="110" align="center">
        <template #default="{ row }">{{ row.lessonCount ?? '-' }} / {{ row.problemsPerLesson ?? '-' }}</template>
      </el-table-column>
      <el-table-column label="状态" min-width="160">
        <template #default="{ row }">
          <el-tag v-if="row.error" size="small" type="danger" effect="plain">✗ {{ row.error }}</el-tag>
          <el-tag v-else size="small" type="success" effect="plain">✓ 可导入</el-tag>
        </template>
      </el-table-column>
    </el-table>

    <el-alert
      v-if="result && result.created"
      :title="`导入成功：${result.planTitle}（阶段 ${result.validRows} 个）`"
      type="success"
      :closable="false"
      show-icon
      class="imp-alert"
    />

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
      <el-button type="primary" :disabled="!canConfirm" :loading="importing" @click="doConfirm">
        确认导入{{ preview && canConfirm ? `（${preview.validRows} 个阶段）` : '' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.muted {
  color: var(--oj-text-muted);
}
.imp-steps {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
.imp-form {
  margin-bottom: 4px;
}
.imp-actions {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  margin: 6px 0 10px;
}
.imp-alert {
  margin-bottom: 8px;
}
.ml {
  margin-left: 6px;
}
</style>
