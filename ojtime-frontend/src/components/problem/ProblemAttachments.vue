<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Download, Upload, Paperclip } from '@element-plus/icons-vue'
import {
  deleteProblemAttachment,
  downloadProblemAttachment,
  listProblemAttachments,
  uploadProblemAttachment,
} from '@/api/problem'
import type { ProblemAttachmentVO } from '@/types/api'

/**
 * 题目附件（题目列表 / 题面 / 编辑弹窗共用）。
 *
 * - 只读模式（manage=false）：题面下方「附件」区，文件名 + 大小 + 下载；无附件则不渲染。
 * - 管理模式（manage=true）：编辑弹窗「附件」tab，可多文件上传 + 删除。
 *
 * 权限由后端把关（上传/删除需 problem.edit）；本组件仅在 manage 模式下做入口展示。
 */
const props = withDefaults(
  defineProps<{
    problemId: number | null
    /** 是否管理态（上传 / 删除）；默认只读 */
    manage?: boolean
  }>(),
  { manage: false },
)

const list = ref<ProblemAttachmentVO[]>([])
const loading = ref(false)
const uploading = ref(false)
const progress = ref(0)

const hasItems = computed(() => list.value.length > 0)

function formatSize(bytes: number | null | undefined): string {
  if (bytes == null) return '—'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

async function load() {
  if (props.problemId == null) {
    list.value = []
    return
  }
  loading.value = true
  try {
    list.value = await listProblemAttachments(props.problemId)
  } catch {
    // 提示由拦截器统一弹出；失败保持空列表
    list.value = []
  } finally {
    loading.value = false
  }
}

watch(() => props.problemId, load, { immediate: true })

/** el-upload 手动上传（auto-upload=false，on-change 逐个文件触发） */
async function onPick(uploadFile: { raw?: File }) {
  const file = uploadFile.raw
  if (!file || props.problemId == null || !props.manage) return
  uploading.value = true
  progress.value = 0
  try {
    await uploadProblemAttachment(props.problemId, file, (p) => (progress.value = p))
    ElMessage.success(`「${file.name}」上传成功`)
    await load()
  } catch {
    // 失败原因（类型 / 超限 / 权限）由拦截器弹出后端 message
  } finally {
    uploading.value = false
    progress.value = 0
  }
}

async function onDelete(row: ProblemAttachmentVO) {
  if (props.problemId == null) return
  try {
    await ElMessageBox.confirm(`确定删除附件「${row.filename}」吗？`, '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteProblemAttachment(props.problemId, row.id)
    ElMessage.success('已删除')
    await load()
  } catch {
    // 拦截器提示
  }
}

async function onDownload(row: ProblemAttachmentVO) {
  if (props.problemId == null) return
  try {
    const blob = await downloadProblemAttachment(props.problemId, row.id)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = row.filename || `attachment-${row.id}`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch {
    // 拦截器提示
  }
}
</script>

<template>
  <!-- 只读：无附件时不占用题面空间 -->
  <section v-if="!manage && hasItems" class="pattach">
    <div class="pattach-title">
      <el-icon><Paperclip /></el-icon>
      <span>附件（{{ list.length }}）</span>
    </div>
    <ul class="pattach-list">
      <li v-for="row in list" :key="row.id" class="pattach-item">
        <button type="button" class="pattach-name" @click="onDownload(row)">
          <el-icon><Download /></el-icon>
          <span class="pattach-fname">{{ row.filename }}</span>
        </button>
        <span class="pattach-size oj-num">{{ formatSize(row.sizeBytes) }}</span>
        <el-button size="small" text type="primary" @click="onDownload(row)">下载</el-button>
      </li>
    </ul>
  </section>

  <!-- 管理态：上传 + 删除 -->
  <section v-else-if="manage" class="pattach-manage" v-loading="loading">
    <div class="pattach-bar">
      <el-upload
        :auto-upload="false"
        :show-file-list="false"
        multiple
        :disabled="uploading"
        :on-change="onPick"
      >
        <el-button type="primary" :icon="Upload" :loading="uploading">上传附件</el-button>
      </el-upload>
      <span class="pattach-hint">支持多选；任意类型（zip / pdf / 图片 / 文档…），单文件 ≤ 50MB</span>
    </div>
    <el-progress v-if="uploading" :percentage="progress" :stroke-width="6" class="pattach-progress" />

    <el-table v-if="hasItems" :data="list" size="small" class="pattach-table">
      <el-table-column prop="filename" label="文件名" min-width="240" show-overflow-tooltip />
      <el-table-column label="大小" width="120">
        <template #default="{ row }">
          <span class="oj-num">{{ formatSize(row.sizeBytes) }}</span>
        </template>
      </el-table-column>
      <!-- @vue-generic {ProblemAttachmentVO} -->
      <el-table-column label="操作" width="150" align="right">
        <template #default="{ row }">
          <el-button size="small" text type="primary" @click="onDownload(row)">下载</el-button>
          <el-button size="small" text type="danger" :icon="Delete" @click="onDelete(row)">
            删除
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-empty v-else description="暂无附件，点上方按钮上传" :image-size="72" />
  </section>
</template>

<style scoped>
.pattach {
  margin-top: 22px;
  border-top: 1px dashed var(--oj-border, #e4e7ed);
  padding-top: 14px;
}

.pattach-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-weight: 600;
  color: var(--oj-text, #303133);
  margin-bottom: 8px;
}

.pattach-list {
  list-style: none;
  margin: 0;
  padding: 0;
}

.pattach-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 0;
}

.pattach-name {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: none;
  background: transparent;
  padding: 0;
  cursor: pointer;
  color: var(--oj-accent, #409eff);
  font-size: 14px;
  max-width: 70%;
  text-align: left;
}

.pattach-fname {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pattach-size {
  color: var(--oj-text-secondary, #909399);
  font-size: 13px;
  margin-left: auto;
}

.pattach-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.pattach-hint {
  color: #909399;
  font-size: 12px;
}

.pattach-progress {
  margin-top: 10px;
}

.pattach-table {
  margin-top: 12px;
}

@media (max-width: 640px) {
  .pattach-size {
    display: none;
  }
}
</style>
