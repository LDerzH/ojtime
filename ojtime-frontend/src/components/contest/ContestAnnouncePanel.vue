<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Bell, Document, Download, Upload, Delete, Refresh } from '@element-plus/icons-vue'
import {
  createContestAnnouncement,
  deleteContestAnnouncement,
  deleteContestFile,
  downloadContestFile,
  listContestAnnouncements,
  listContestFiles,
  uploadContestFile,
  type ContestAnnouncementVO,
  type ContestFileVO,
} from '@/api/contestAnnouncement'
import MarkdownView from '@/components/MarkdownView.vue'

/**
 * 比赛「公告」+「文件」面板。
 *
 * - 公告：列表展示；管理员/负责人可发布，勾选「重要」会向所有参赛者
 *   下发**不可关闭**的强制弹窗（赛时修正说明）；
 * - 文件：上传/下载/删除（管理员），参赛者可下载。
 */
const props = defineProps<{ contestId: number; canManage: boolean }>()

// ---------------- 公告 ----------------
const announcements = ref<ContestAnnouncementVO[]>([])
const loadingAnn = ref(false)

async function loadAnnouncements() {
  loadingAnn.value = true
  try {
    announcements.value = await listContestAnnouncements(props.contestId)
  } catch {
    announcements.value = []
  } finally {
    loadingAnn.value = false
  }
}

const annForm = reactive({ title: '', content: '', urgent: false })
const sendingAnn = ref(false)

async function submitAnnouncement() {
  if (!annForm.title.trim() || !annForm.content.trim()) {
    ElMessage.warning('标题和内容都不能为空')
    return
  }
  if (annForm.urgent) {
    try {
      await ElMessageBox.confirm(
        '勾选「重要」会向所有参赛者下发不可关闭的强制弹窗，确定发送？',
        '确认发送赛时公告',
        { type: 'warning', confirmButtonText: '确定发送', cancelButtonText: '取消' },
      )
    } catch {
      return
    }
  }
  sendingAnn.value = true
  try {
    await createContestAnnouncement(props.contestId, {
      title: annForm.title.trim(),
      content: annForm.content.trim(),
      urgent: annForm.urgent,
    })
    ElMessage.success(annForm.urgent ? '已发布，参赛者会收到强制弹窗' : '已发布')
    annForm.title = ''
    annForm.content = ''
    annForm.urgent = false
    await loadAnnouncements()
  } catch (e: any) {
    ElMessage.error(e?.message || '发布失败')
  } finally {
    sendingAnn.value = false
  }
}

async function removeAnnouncement(a: ContestAnnouncementVO) {
  try {
    await ElMessageBox.confirm(`确定删除公告「${a.title}」？`, '删除确认', { type: 'warning' })
  } catch {
    return
  }
  try {
    await deleteContestAnnouncement(props.contestId, a.id)
    ElMessage.success('已删除')
    await loadAnnouncements()
  } catch (e: any) {
    ElMessage.error(e?.message || '删除失败')
  }
}

// ---------------- 文件 ----------------
const files = ref<ContestFileVO[]>([])
const loadingFiles = ref(false)
const uploading = ref(false)
const fileInput = ref<HTMLInputElement>()

async function loadFiles() {
  loadingFiles.value = true
  try {
    files.value = await listContestFiles(props.contestId)
  } catch {
    files.value = []
  } finally {
    loadingFiles.value = false
  }
}

function pickFile() {
  fileInput.value?.click()
}

async function onFileChange(evt: Event) {
  const inp = evt.target as HTMLInputElement
  const f = inp.files?.[0]
  inp.value = ''
  if (!f) return
  if (f.size > 50 * 1024 * 1024) {
    ElMessage.warning('文件过大（最多 50MB）')
    return
  }
  uploading.value = true
  try {
    await uploadContestFile(props.contestId, f)
    ElMessage.success('上传成功')
    await loadFiles()
  } catch (e: any) {
    ElMessage.error(e?.message || '上传失败')
  } finally {
    uploading.value = false
  }
}

async function download(f: ContestFileVO) {
  try {
    await downloadContestFile(props.contestId, f.id, f.filename)
  } catch {
    ElMessage.error('下载失败')
  }
}

async function removeFile(f: ContestFileVO) {
  try {
    await ElMessageBox.confirm(`确定删除文件「${f.filename}」？`, '删除确认', { type: 'warning' })
  } catch {
    return
  }
  try {
    await deleteContestFile(props.contestId, f.id)
    ElMessage.success('已删除')
    await loadFiles()
  } catch (e: any) {
    ElMessage.error(e?.message || '删除失败')
  }
}

// ---------------- 工具 ----------------
function fmtSize(n: number) {
  if (!n) return '0 B'
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  return `${(n / 1024 / 1024).toFixed(2)} MB`
}

function fmtTime(s: string) {
  return new Date(s).toLocaleString('zh-CN')
}

onMounted(() => {
  void loadAnnouncements()
  void loadFiles()
})

defineExpose({ loadAnnouncements, loadFiles })
</script>

<template>
  <div class="ca-panel">
    <!-- 公告 -->
    <section class="ca-section">
      <div class="ca-head">
        <h3><el-icon><Bell /></el-icon> 比赛公告</h3>
        <el-button :icon="Refresh" text size="small" @click="loadAnnouncements">刷新</el-button>
      </div>

      <div v-if="canManage" class="ca-form">
        <el-input v-model="annForm.title" placeholder="公告标题（例：第2题题意修正）" maxlength="200" />
        <el-input
          v-model="annForm.content"
          type="textarea"
          :rows="4"
          placeholder="公告内容，支持 Markdown"
          maxlength="20000"
        />
        <div class="ca-form-foot">
          <el-checkbox v-model="annForm.urgent">
            重要（向所有参赛者下发不可关闭的强制弹窗）
          </el-checkbox>
          <el-button
            type="primary"
            :loading="sendingAnn"
            :disabled="!annForm.title.trim() || !annForm.content.trim()"
            @click="submitAnnouncement"
          >
            发布公告
          </el-button>
        </div>
      </div>

      <div v-loading="loadingAnn" class="ca-list">
        <div v-if="!loadingAnn && announcements.length === 0" class="ca-empty">暂无公告</div>
        <div v-for="a in announcements" :key="a.id" class="ca-item">
          <div class="ca-item-head">
            <span class="ca-item-title">
              <el-tag v-if="a.urgent" type="danger" size="small" effect="dark" class="ca-urgent">重要</el-tag>
              {{ a.title }}
            </span>
            <span class="ca-item-meta">
              <UserName :user-id="a.senderId" :name="a.senderName" plain /> · {{ fmtTime(a.createdAt) }}
              <el-button
                v-if="canManage"
                :icon="Delete"
                text
                size="small"
                type="danger"
                @click="removeAnnouncement(a)"
              />
            </span>
          </div>
          <MarkdownView :content="a.content" class="ca-item-body" />
        </div>
      </div>
    </section>

    <!-- 文件 -->
    <section class="ca-section">
      <div class="ca-head">
        <h3><el-icon><Document /></el-icon> 比赛文件</h3>
        <span>
          <el-button :icon="Refresh" text size="small" @click="loadFiles">刷新</el-button>
          <el-button v-if="canManage" :icon="Upload" size="small" type="primary" :loading="uploading" @click="pickFile">
            上传文件
          </el-button>
          <input ref="fileInput" type="file" hidden @change="onFileChange" />
        </span>
      </div>

      <div v-loading="loadingFiles" class="ca-list">
        <div v-if="!loadingFiles && files.length === 0" class="ca-empty">暂无文件</div>
        <div v-for="f in files" :key="f.id" class="ca-file">
          <span class="ca-file-name" :title="f.filename">{{ f.filename }}</span>
          <span class="ca-file-size">{{ fmtSize(f.sizeBytes) }}</span>
          <span class="ca-file-time">{{ fmtTime(f.createdAt) }}</span>
          <span class="ca-file-ops">
            <el-button :icon="Download" text size="small" @click="download(f)">下载</el-button>
            <el-button
              v-if="canManage"
              :icon="Delete"
              text
              size="small"
              type="danger"
              @click="removeFile(f)"
            />
          </span>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.ca-panel {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.ca-section {
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  padding: 14px 16px;
  background-color: var(--oj-card-bg, transparent);
}

.ca-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.ca-head h3 {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0;
  font-size: 15px;
  color: var(--oj-text);
}

.ca-form {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 16px;
  padding-bottom: 16px;
  border-bottom: 1px dashed var(--oj-border);
}

.ca-form-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.ca-list {
  min-height: 40px;
}

.ca-empty {
  padding: 20px 0;
  text-align: center;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.ca-item {
  padding: 10px 0;
  border-bottom: 1px solid var(--oj-border);
}

.ca-item:last-child {
  border-bottom: none;
}

.ca-item-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 6px;
}

.ca-item-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  font-weight: 600;
  color: var(--oj-text);
  word-break: break-word;
}

.ca-urgent {
  flex-shrink: 0;
}

.ca-item-meta {
  flex-shrink: 0;
  font-size: 12px;
  color: var(--oj-text-muted);
  white-space: nowrap;
}

.ca-item-body {
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--oj-text-secondary);
}

.ca-file {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 8px 0;
  border-bottom: 1px solid var(--oj-border);
  font-size: 13px;
}

.ca-file:last-child {
  border-bottom: none;
}

.ca-file-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--oj-text);
}

.ca-file-size,
.ca-file-time {
  flex-shrink: 0;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.ca-file-ops {
  flex-shrink: 0;
}
</style>
