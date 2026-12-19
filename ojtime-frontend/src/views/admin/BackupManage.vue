<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { Delete, Download, FolderOpened, Refresh, Upload, WarnTriangleFilled } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createBackup,
  createFilesBackup,
  deleteBackup,
  deleteFilesBackup,
  downloadBackupBlob,
  downloadFilesBackupBlob,
  listBackups,
  listFilesBackups,
  restoreBackup,
  restoreFilesBackup,
  getFilesSummary,
  getSiteBackupStatus,
  createSiteBackup,
  rehearseSiteBackup,
  type SiteBackupStatus,
  type SiteBackupSchedule,
  saveSiteBackupSchedule,
} from '@/api/backup'
import { TOKEN_KEY } from '@/api/request'
import { adminGetSettings, adminUpdateSettings } from '@/api/setting'
import type { BackupFileVO } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { useSettingsStore } from '@/stores/settings'
import { formatDateTime } from '@/utils/format'

/**
 * 备份 / 恢复（管理侧，权限点 system.backup）。
 *
 * 两个 Tab：
 * - 数据库备份：pg_dump 生成 .dump 文件
 * - 文件数据备份：rsync 硬链接增量快照（每次一个完整快照目录，下载时实时打包 tar.gz）
 */

const userStore = useUserStore()
const settingsStore = useSettingsStore()

/** 仅站点所有者可见「恢复」 */
const isOwner = computed(() => userStore.userInfo?.isOwner === true)
/** 站点名（恢复二次确认须输入它） */
const siteName = computed(() => settingsStore.siteName || 'OJTime')

const activeTab = ref('site')
const siteBackup = ref<SiteBackupStatus>()
const siteTask = ref(false)
const rehearsalName = ref(sessionStorage.getItem('ojtime-backup-rehearsal') || '')
let pollTimer: number | undefined
const scheduleDraft = ref<SiteBackupSchedule>()
const scheduleSaving = ref(false)

function applySiteStatus(status: SiteBackupStatus) {
  siteBackup.value = status
  if (!scheduleDraft.value) scheduleDraft.value = { ...status.schedule }
}

async function saveSchedule() {
  if (!scheduleDraft.value) return
  scheduleSaving.value = true
  try {
    scheduleDraft.value = await saveSiteBackupSchedule(scheduleDraft.value)
    ElMessage.success('已保存自动备份设置')
  } catch {
    // 请求错误由统一拦截器提示。
  } finally {
    scheduleSaving.value = false
  }
}

function backupTimestamp(value: string | null) {
  if (!value) return '尚未验证'
  const iso = value.replace(/^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})Z$/, '$1-$2-$3T$4:$5:$6Z')
  return formatDateTime(iso)
}

async function refreshSiteBackup() {
  applySiteStatus(await getSiteBackupStatus(rehearsalName.value || undefined))
}

async function pollSiteBackup() {
  if (activeTab.value !== 'site' || document.hidden) return
  const token = localStorage.getItem(TOKEN_KEY)
  if (!token) return
  const query = new URLSearchParams()
  if (rehearsalName.value) query.set('rehearsal', rehearsalName.value)
  try {
    // Finalizing a recovery point briefly restarts the backend.
    const response = await fetch(`/api/admin/backup/site?${query}`, {
      headers: { Authorization: `Bearer ${token}` },
      signal: AbortSignal.timeout(5000),
    })
    if (!response.ok) return
    const result = await response.json()
    if (result.code === 0) applySiteStatus(result.data)
  } catch {
    // The next poll reconnects after the backup process resumes the service.
  }
}

async function startSiteBackup() {
  try {
    await ElMessageBox.confirm(
      '将备份数据库、所有站点文件及部署配置。最终封存时网站会短暂停写，完成后自动恢复服务。',
      '创建全站备份',
      { type: 'info', confirmButtonText: '开始备份', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  siteTask.value = true
  try {
    await createSiteBackup()
    if (siteBackup.value) siteBackup.value.backup = 'running'
    ElMessage.success('全站备份已启动，可以离开此页')
  } catch {
    // 请求错误由统一拦截器提示。
  } finally {
    siteTask.value = false
  }
}

async function startRehearsal(name: string) {
  siteTask.value = true
  try {
    await rehearseSiteBackup(name)
    rehearsalName.value = name
    sessionStorage.setItem('ojtime-backup-rehearsal', name)
    if (siteBackup.value) siteBackup.value.rehearsal = 'running'
    ElMessage.success('已开始隔离恢复演练')
  } catch {
    // 请求错误由统一拦截器提示。
  } finally {
    siteTask.value = false
  }
}

const siteBusy = computed(() =>
  siteTask.value || siteBackup.value?.automaticRunning
    || siteBackup.value?.backup === 'running' || siteBackup.value?.rehearsal === 'running',
)

// ---------------------------------------------------------------------------
// 备份目录设置
// ---------------------------------------------------------------------------
const backupDir = ref('')
const backupDirEditing = ref(false)
const backupDirDraft = ref('')
const backupDirSaving = ref(false)

async function loadBackupDir() {
  try {
    const s = await adminGetSettings()
    backupDir.value = s['backup.dir'] || ''
  } catch {
    // 忽略：读取失败不影响主功能
  }
}

function editBackupDir() {
  backupDirDraft.value = backupDir.value
  backupDirEditing.value = true
}

async function saveBackupDir() {
  const v = backupDirDraft.value.trim()
  if (!v) {
    ElMessage.warning('备份目录不能为空')
    return
  }
  backupDirSaving.value = true
  try {
    const s = await adminUpdateSettings({ 'backup.dir': v })
    backupDir.value = s['backup.dir'] || v
    backupDirEditing.value = false
    ElMessage.success('备份目录已更新')
    await loadDb()
    await loadFiles()
  } catch {
    // 拦截器已提示
  } finally {
    backupDirSaving.value = false
  }
}

function cancelEditBackupDir() {
  backupDirEditing.value = false
}

// ---------------------------------------------------------------------------
// Tab 1：数据库备份
// ---------------------------------------------------------------------------
const dbLoading = ref(false)
const dbItems = ref<BackupFileVO[]>([])
const dbBackingUp = ref(false)

async function loadDb() {
  dbLoading.value = true
  try {
    dbItems.value = await listBackups()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    dbLoading.value = false
  }
}

async function doDbBackup() {
  try {
    await ElMessageBox.confirm(
      '将立即对数据库执行一次完整备份（pg_dump），期间可能短暂占用 IO。继续？',
      '立即备份',
      { type: 'warning', confirmButtonText: '开始备份', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  dbBackingUp.value = true
  try {
    const res = await createBackup()
    ElMessage.success(`备份完成：${res.name}（${res.sizeText}）`)
    await loadDb()
  } catch {
    // 拦截器已提示
  } finally {
    dbBackingUp.value = false
  }
}

const dbDownloading = ref<string>('')

async function doDbDownload(row: BackupFileVO) {
  dbDownloading.value = row.name
  try {
    const blob = await downloadBackupBlob(row.name)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = row.name
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch {
    // 拦截器已提示
  } finally {
    dbDownloading.value = ''
  }
}

async function doDbDelete(row: BackupFileVO) {
  try {
    await ElMessageBox.confirm(
      `确定删除备份「${row.name}」？该操作不可撤销。`,
      '删除备份',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteBackup(row.name)
    ElMessage.success('已删除')
    await loadDb()
  } catch {
    // 拦截器已提示
  }
}

const dbRestoreVisible = ref(false)
const dbRestoring = ref(false)
const dbRestoreRow = ref<BackupFileVO | null>(null)
const dbConfirmText = ref('')

function openDbRestore(row: BackupFileVO) {
  dbRestoreRow.value = row
  dbConfirmText.value = ''
  dbRestoreVisible.value = true
}

const dbRestoreConfirmOk = computed(() => dbConfirmText.value.trim() === siteName.value)

async function doDbRestore() {
  if (!dbRestoreRow.value || !dbRestoreConfirmOk.value) return
  dbRestoring.value = true
  try {
    const res = await restoreBackup(dbRestoreRow.value.name, dbConfirmText.value.trim())
    ElMessage.success(`已从 ${res.name} 恢复数据库`)
    dbRestoreVisible.value = false
    await loadDb()
  } catch {
    // 拦截器已提示
  } finally {
    dbRestoring.value = false
  }
}

// ---------------------------------------------------------------------------
// Tab 2：文件数据备份
// ---------------------------------------------------------------------------
const filesLoading = ref(false)
const filesItems = ref<BackupFileVO[]>([])
const filesBackingUp = ref(false)
const filesSummary = ref<{ count: number; totalSizeText: string; liteCount: number; fullCount: number } | null>(null)

async function loadFilesSummary() {
  try {
    filesSummary.value = await getFilesSummary()
  } catch {
    filesSummary.value = null
  }
}

async function loadFiles() {
  filesLoading.value = true
  try {
    filesItems.value = await listFilesBackups()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    filesLoading.value = false
  }
  void loadFilesSummary()
}

/** 判断文件备份类型：full（含提交）/ lite（不含提交） */

async function doFilesBackup(includeSubmissions: boolean) {
  const tip = includeSubmissions
    ? '将生成一份完整快照（题目测试数据、上传文件、用户私有文件、附件和提交源码）。未变化的文件会硬链接到上一次快照，只占很少额外磁盘。继续？'
    : '将生成一份精简快照（题目测试数据、上传文件、用户私有文件、附件，不含提交源码）。未变化的文件会硬链接到上一次精简快照，只占很少额外磁盘。继续？'
  try {
    await ElMessageBox.confirm(tip, '文件数据备份', {
      type: 'warning',
      confirmButtonText: '开始备份',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  filesBackingUp.value = true
  try {
    const res = await createFilesBackup(includeSubmissions)
    ElMessage.success(`备份完成：${res.name}（${res.sizeText}）`)
    await loadFiles()
  } catch {
    // 拦截器已提示
  } finally {
    filesBackingUp.value = false
  }
}

const filesDownloading = ref<string>('')

async function doFilesDownload(row: BackupFileVO) {
  filesDownloading.value = row.name
  try {
    const blob = await downloadFilesBackupBlob(row.name)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    // 快照是目录，后端实时打包为 tar.gz
    a.download = `${row.name}.tar.gz`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch {
    // 拦截器已提示
  } finally {
    filesDownloading.value = ''
  }
}

async function doFilesDelete(row: BackupFileVO) {
  try {
    await ElMessageBox.confirm(
      `确定删除文件备份「${row.name}」？该操作不可撤销。`,
      '删除备份',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteFilesBackup(row.name)
    ElMessage.success('已删除')
    await loadFiles()
  } catch {
    // 拦截器已提示
  }
}

const filesRestoreVisible = ref(false)
const filesRestoring = ref(false)
const filesRestoreRow = ref<BackupFileVO | null>(null)
const filesConfirmText = ref('')

function openFilesRestore(row: BackupFileVO) {
  filesRestoreRow.value = row
  filesConfirmText.value = ''
  filesRestoreVisible.value = true
}

const filesRestoreConfirmOk = computed(() => filesConfirmText.value.trim() === siteName.value)

async function doFilesRestore() {
  if (!filesRestoreRow.value || !filesRestoreConfirmOk.value) return
  filesRestoring.value = true
  try {
    const res = await restoreFilesBackup(filesRestoreRow.value.name, filesConfirmText.value.trim())
    ElMessage.success(`已从 ${res.name} 恢复文件数据`)
    filesRestoreVisible.value = false
    await loadFiles()
  } catch {
    // 拦截器已提示
  } finally {
    filesRestoring.value = false
  }
}

// ---------------------------------------------------------------------------
// 生命周期
// ---------------------------------------------------------------------------
onMounted(() => {
  loadDb()
  loadFiles()
  loadBackupDir()
  void refreshSiteBackup().catch(() => undefined)
  pollTimer = window.setInterval(pollSiteBackup, 6000)
})
onUnmounted(() => window.clearInterval(pollTimer))
</script>

<template>
  <div class="backup-manage">
    <div class="page-head">
      <div class="oj-eyebrow">admin.backup</div>
      <h1 class="page-title">备份 / 恢复</h1>
      <p class="page-sub">创建全站恢复点，验证数据库、文件和应用能否一起恢复。</p>
    </div>

    <el-alert
      v-if="activeTab !== 'site'"
      type="info"
      :closable="false"
      show-icon
      class="notice"
      title="备份说明"
    >
      <template #default>
        <div class="notice-line">
          <span>
            备份目录：
            <template v-if="!backupDirEditing">
              <code class="dir-code">{{ backupDir || '（未设置）' }}</code>
              <el-button size="small" text type="primary" @click="editBackupDir">修改</el-button>
            </template>
            <template v-else>
              <el-input
                v-model="backupDirDraft"
                size="small"
                class="dir-input"
                placeholder="绝对路径，如 /data/backups/ojtime"
                clearable
                @keyup.enter="saveBackupDir"
              />
              <el-button size="small" type="primary" :loading="backupDirSaving" @click="saveBackupDir">保存</el-button>
              <el-button size="small" @click="cancelEditBackupDir">取消</el-button>
            </template>
          </span>
          <span>系统每天自动备份数据库，保留最近 <b>7</b> 份（超出自动轮转清理）。</span>
        </div>
      </template>
    </el-alert>

    <el-tabs v-model="activeTab" class="backup-tabs">
      <el-tab-pane label="全站备份" name="site">
        <el-card shadow="never">
          <div class="toolbar">
            <el-button
              v-if="isOwner"
              type="primary"
              :disabled="!siteBackup?.available || siteBusy"
              @click="startSiteBackup"
            >创建全站备份</el-button>
            <el-button :icon="Refresh" @click="refreshSiteBackup().catch(() => undefined)">刷新</el-button>
            <span v-if="siteBackup?.backup === 'running' || siteBackup?.automaticRunning">正在备份，完成后自动刷新</span>
          </div>
          <el-alert
            v-if="siteBackup && !siteBackup.available"
            title="服务器尚未启用全站备份任务"
            type="warning"
            :closable="false"
            class="notice"
          />
          <el-alert
            v-else-if="siteBackup?.backup === 'failed'"
            title="上一次全站备份失败，可重新创建"
            type="error"
            :closable="false"
            class="notice"
          />
          <p class="page-sub">恢复点包含数据库、题目数据、提交源码、上传与附件、网站发布产物和部署配置。隔离演练不会覆盖线上数据。</p>
          <section v-if="isOwner && scheduleDraft && siteBackup?.available" class="site-schedule">
            <h2>自动备份</h2>
            <el-form inline label-position="top" @submit.prevent="saveSchedule">
              <el-form-item label="每日自动备份">
                <el-switch v-model="scheduleDraft.enabled" aria-label="每日自动备份" />
              </el-form-item>
              <el-form-item label="执行时间（北京时间）">
                <el-input v-model="scheduleDraft.time" type="time" aria-label="执行时间" />
              </el-form-item>
              <el-form-item label="保留天数">
                <el-input-number v-model="scheduleDraft.retentionDays" :min="1" :max="365" :precision="0" aria-label="保留天数" />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" plain native-type="submit" :loading="scheduleSaving">保存设置</el-button>
              </el-form-item>
            </el-form>
            <p class="page-sub">新备份成功后，会自动删除超过保留天数的全站备份，并保留最新恢复点。封存时后端会短暂重启。</p>
            <p v-if="siteBackup.lastScheduled" class="page-sub">
              最近自动备份 {{ formatDateTime(siteBackup.lastScheduled.startedAt) }} ·
              {{ siteBackup.lastScheduled.result === 'success' ? '成功' : '失败' }}
            </p>
          </section>
          <el-table :data="siteBackup?.points || []" empty-text="暂无全站恢复点">
            <el-table-column prop="name" label="恢复点" min-width="280" />
            <el-table-column label="备份时间" min-width="175">
              <template #default="{ row }">{{ backupTimestamp(row.capturedAt) }}</template>
            </el-table-column>
            <el-table-column label="最近恢复验证" min-width="180">
              <template #default="{ row }">
                <span v-if="row.name === rehearsalName && siteBackup?.rehearsal === 'running'">验证中</span>
                <span v-else-if="row.name === rehearsalName && siteBackup?.rehearsal === 'failed'">本次验证失败</span>
                <span v-else>{{ backupTimestamp(row.verifiedAt) }}</span>
              </template>
            </el-table-column>
            <el-table-column v-if="isOwner" label="操作" width="142">
              <template #default="{ row }">
                <el-button link type="primary" :disabled="siteBusy" @click="startRehearsal(row.name)">
                  恢复演练
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-tab-pane>
      <!-- Tab 1：数据库备份 -->
      <el-tab-pane label="数据库备份" name="db">
        <el-card shadow="never">
          <div class="toolbar">
            <el-button
              v-if="userStore.can('system.backup')"
              type="primary"
              :icon="Upload"
              :loading="dbBackingUp"
              @click="doDbBackup"
            >
              立即备份
            </el-button>
            <el-button :icon="Refresh" @click="loadDb">刷新</el-button>
          </div>

          <el-table v-loading="dbLoading" :data="dbItems" stripe>
            <el-table-column label="文件名" min-width="260" show-overflow-tooltip>
              <template #default="{ row }">
                <span class="file-name">{{ row.name }}</span>
              </template>
            </el-table-column>
            <el-table-column label="大小" width="140">
              <template #default="{ row }">{{ row.sizeText || row.size + ' B' }}</template>
            </el-table-column>
            <el-table-column label="备份时间" width="180">
              <template #default="{ row }">{{ formatDateTime(row.modifiedAt) }}</template>
            </el-table-column>
            <!-- @vue-generic {BackupFileVO} -->
            <el-table-column label="操作" width="240" fixed="right">
              <template #default="{ row }">
                <el-button
                  size="small"
                  :icon="Download"
                  :loading="dbDownloading === row.name"
                  @click="doDbDownload(row)"
                >
                  下载
                </el-button>
                <el-button
                  v-if="isOwner"
                  size="small"
                  type="danger"
                  plain
                  :icon="Refresh"
                  @click="openDbRestore(row)"
                >
                  恢复
                </el-button>
                <el-button
                  v-if="userStore.can('system.backup')"
                  size="small"
                  type="danger"
                  :icon="Delete"
                  @click="doDbDelete(row)"
                >
                  删除
                </el-button>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty description="暂无备份文件" />
            </template>
          </el-table>
        </el-card>
      </el-tab-pane>

      <!-- Tab 2：文件数据备份 -->
      <el-tab-pane label="文件数据备份" name="files">
        <el-card shadow="never">
          <div class="files-intro">
            <el-icon :size="18"><FolderOpened /></el-icon>
            <span>
              以 rsync 硬链接增量方式备份题目测试数据（problem）、公共上传文件（upload）、用户私有文件（myfiles）、附件（attachments）。
              可选是否包含提交源码（submissions）。每次生成一个完整快照，未变化的文件硬链接到上一次同类快照，只占很少额外磁盘。
            </span>
          </div>

          <div class="toolbar">
            <el-button
              v-if="userStore.can('system.backup')"
              type="primary"
              :icon="Upload"
              :loading="filesBackingUp"
              @click="doFilesBackup(false)"
            >
              增量备份（精简）
            </el-button>
            <el-button
              v-if="userStore.can('system.backup')"
              :loading="filesBackingUp"
              @click="doFilesBackup(true)"
            >
              增量备份（完整）
            </el-button>
            <el-button :icon="Refresh" @click="loadFiles">刷新</el-button>
            <div v-if="filesSummary" class="files-summary">
              <span class="summary-item">共 <b>{{ filesSummary.count }}</b> 份</span>
              <span class="summary-item">总占用 <b>{{ filesSummary.totalSizeText }}</b></span>
              <span class="summary-item muted">精简 {{ filesSummary.liteCount }} · 完整 {{ filesSummary.fullCount }}</span>
            </div>
          </div>

          <el-alert
            v-if="filesBackingUp"
            type="info"
            :closable="false"
            show-icon
            class="backup-progress-notice"
            title="正在生成快照"
          >
            <template #default>
              正在生成文件快照，首次全量备份可能需要几分钟。请不要关闭页面，完成后列表会自动刷新。
            </template>
          </el-alert>

          <el-table v-loading="filesLoading" :data="filesItems" stripe>
            <el-table-column label="快照名称" min-width="300" show-overflow-tooltip>
              <template #default="{ row }">
                <span class="file-name">{{ row.name }}</span>
              </template>
            </el-table-column>
            <el-table-column label="占用空间" width="140">
              <template #default="{ row }">{{ row.sizeText || row.size + ' B' }}</template>
            </el-table-column>
            <el-table-column label="类型" width="160">
              <template #default="{ row }">
                <el-tag v-if="row.name.includes('-full-')" type="warning" size="small">完整</el-tag>
                <el-tag v-else type="success" size="small">精简</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="备份时间" width="180">
              <template #default="{ row }">{{ formatDateTime(row.modifiedAt) }}</template>
            </el-table-column>
            <!-- @vue-generic {BackupFileVO} -->
            <el-table-column label="操作" width="240" fixed="right">
              <template #default="{ row }">
                <el-button
                  size="small"
                  :icon="Download"
                  :loading="filesDownloading === row.name"
                  @click="doFilesDownload(row)"
                >
                  下载
                </el-button>
                <el-button
                  v-if="isOwner"
                  size="small"
                  type="danger"
                  plain
                  :icon="Refresh"
                  @click="openFilesRestore(row)"
                >
                  恢复
                </el-button>
                <el-button
                  v-if="userStore.can('system.backup')"
                  size="small"
                  type="danger"
                  :icon="Delete"
                  @click="doFilesDelete(row)"
                >
                  删除
                </el-button>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty description="暂无文件备份" />
            </template>
          </el-table>
        </el-card>
      </el-tab-pane>
    </el-tabs>

    <!-- 数据库恢复二次确认 -->
    <el-dialog v-model="dbRestoreVisible" title="恢复数据库" width="560px" class="restore-dialog">
      <el-alert
        type="error"
        :closable="false"
        show-icon
        :icon="WarnTriangleFilled"
        title="危险操作：会覆盖数据库、不可逆"
      >
        <template #default>
          <div class="danger-text">
            将使用备份「<b>{{ dbRestoreRow?.name }}</b>」<b>覆盖并重建</b>当前数据库，
            现有数据（用户、题目、提交等）都会被替换为备份时的状态，且<b>无法撤销</b>。
            恢复过程中服务可能短暂不可用。
          </div>
        </template>
      </el-alert>

      <el-descriptions :column="1" border size="small" class="restore-desc">
        <el-descriptions-item label="备份文件">{{ dbRestoreRow?.name }}</el-descriptions-item>
        <el-descriptions-item label="备份大小">{{ dbRestoreRow?.sizeText }}</el-descriptions-item>
        <el-descriptions-item label="备份时间">{{ formatDateTime(dbRestoreRow?.modifiedAt) }}</el-descriptions-item>
      </el-descriptions>

      <p class="confirm-hint">
        请输入站点名 <b>{{ siteName }}</b> 以确认执行恢复：
      </p>
      <el-input
        v-model="dbConfirmText"
        :placeholder="`输入 ${siteName}`"
        clearable
        @keyup.enter="dbRestoreConfirmOk && doDbRestore()"
      />
      <p v-if="isOwner === false" class="confirm-hint owner-warn">
        提示：恢复仅站点所有者可用。
      </p>

      <template #footer>
        <el-button @click="dbRestoreVisible = false">取消</el-button>
        <el-button
          type="danger"
          :disabled="!dbRestoreConfirmOk"
          :loading="dbRestoring"
          @click="doDbRestore"
        >
          确认恢复
        </el-button>
      </template>
    </el-dialog>

    <!-- 文件恢复二次确认 -->
    <el-dialog v-model="filesRestoreVisible" title="恢复文件数据" width="560px" class="restore-dialog">
      <el-alert
        type="error"
        :closable="false"
        show-icon
        :icon="WarnTriangleFilled"
        title="危险操作：会覆盖现有文件、不可逆"
      >
        <template #default>
          <div class="danger-text">
            将使用备份「<b>{{ filesRestoreRow?.name }}</b>」<b>覆盖</b>当前存储目录下的文件数据。
            恢复前系统会自动将现有目录重命名加 <code>.bak-时间戳</code> 后缀作为应急备份，
            但请确认你清楚自己在做什么。
          </div>
        </template>
      </el-alert>

      <el-descriptions :column="1" border size="small" class="restore-desc">
        <el-descriptions-item label="备份文件">{{ filesRestoreRow?.name }}</el-descriptions-item>
        <el-descriptions-item label="备份大小">{{ filesRestoreRow?.sizeText }}</el-descriptions-item>
        <el-descriptions-item label="备份时间">{{ formatDateTime(filesRestoreRow?.modifiedAt) }}</el-descriptions-item>
      </el-descriptions>

      <p class="confirm-hint">
        请输入站点名 <b>{{ siteName }}</b> 以确认执行恢复：
      </p>
      <el-input
        v-model="filesConfirmText"
        :placeholder="`输入 ${siteName}`"
        clearable
        @keyup.enter="filesRestoreConfirmOk && doFilesRestore()"
      />
      <p v-if="isOwner === false" class="confirm-hint owner-warn">
        提示：恢复仅站点所有者可用。
      </p>

      <template #footer>
        <el-button @click="filesRestoreVisible = false">取消</el-button>
        <el-button
          type="danger"
          :disabled="!filesRestoreConfirmOk"
          :loading="filesRestoring"
          @click="doFilesRestore"
        >
          确认恢复
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.site-schedule {
  margin: 1rem 0;
  padding: 1rem;
  border: 1px solid var(--el-border-color-light);
  border-radius: var(--el-border-radius-base);
}

.site-schedule h2 {
  margin: 0 0 .75rem;
  font-size: 1rem;
}

.backup-manage {
  min-height: 100%;
}

.page-head {
  margin-bottom: 20px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.notice {
  margin-bottom: 16px;
}

.notice-line {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  line-height: 1.6;
}

.notice-line code {
  font-family: var(--oj-font-mono, monospace);
  background: var(--el-fill-color-light);
  padding: 1px 6px;
  border-radius: 3px;
}

.dir-code {
  margin-right: 8px;
}

.dir-input {
  width: 360px;
  margin-right: 8px;
  vertical-align: middle;
}

.backup-tabs {
  margin-top: 8px;
}

.toolbar {
  margin-bottom: 16px;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.files-summary {
  margin-left: auto;
  display: flex;
  gap: 16px;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.files-summary .summary-item b {
  color: var(--oj-text);
  font-weight: 600;
}

.backup-progress-notice {
  margin-bottom: 12px;
}

.muted {
  opacity: 0.7;
}

.files-intro {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 12px 16px;
  margin-bottom: 16px;
  background: var(--el-fill-color-light);
  border-radius: 6px;
  font-size: 13px;
  color: var(--oj-text);
  line-height: 1.6;
}

.files-intro .el-icon {
  margin-top: 2px;
  color: var(--el-color-primary);
  flex-shrink: 0;
}

.file-name {
  font-family: var(--oj-font-mono, monospace);
  font-size: 13px;
}

.restore-desc {
  margin: 16px 0;
}

.confirm-hint {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--oj-text);
}

.owner-warn {
  margin-top: 8px;
  color: var(--el-color-warning);
}

.danger-text {
  line-height: 1.7;
}

.danger-text code {
  font-family: var(--oj-font-mono, monospace);
  background: var(--el-fill-color-light);
  padding: 1px 6px;
  border-radius: 3px;
}
</style>
