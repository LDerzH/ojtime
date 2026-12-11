<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { getMonitorSnapshot, getMonitorOnlineUsers } from '@/api/monitor'
import type { MonitorSnapshotVO, MonitorOnlineUserVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'

/**
 * 运行监控（管理侧，权限点 system.monitor）。
 *
 * GET /admin/monitor/snapshot：JVM / CPU / 内存 / 磁盘 / 连接池 / 在线。
 * GET /admin/monitor/online-users：在线名单（最近活跃）。
 * 每 5 秒自动轮询刷新；组件卸载时清理定时器。
 */

const loading = ref(false)
const snap = ref<MonitorSnapshotVO | null>(null)
const lastError = ref('')

// 在线名单
const onlineUsers = ref<MonitorOnlineUserVO[]>([])
const onlineExpanded = ref(false)
const onlineLoading = ref(false)

let timer: ReturnType<typeof setInterval> | null = null

async function load() {
  loading.value = true
  try {
    snap.value = await getMonitorSnapshot()
    lastError.value = ''
  } catch {
    // 拦截器已提示错误；保留上一次数据
    lastError.value = '获取失败（显示上次数据）'
  } finally {
    loading.value = false
  }
}

/** 加载在线名单（仅展开时拉取，降低轮询压力） */
async function loadOnlineUsers() {
  if (!onlineExpanded.value) return
  onlineLoading.value = true
  try {
    onlineUsers.value = await getMonitorOnlineUsers()
  } catch {
    // 拦截器已提示；保留上次名单
  } finally {
    onlineLoading.value = false
  }
}

/** 展开/收起在线名单 */
async function toggleOnline() {
  onlineExpanded.value = !onlineExpanded.value
  if (onlineExpanded.value) await loadOnlineUsers()
}

/** 手动刷新 */
async function refresh() {
  await load()
  await loadOnlineUsers()
}

onMounted(() => {
  load()
  timer = setInterval(() => {
    load()
    loadOnlineUsers()
  }, 5000)
})

onUnmounted(() => {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
})

// ---------------------------------------------------------------------------
// 格式化辅助
// ---------------------------------------------------------------------------
function fmtBytes(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || Number.isNaN(bytes)) return '-'
  if (bytes < 0) return '未限制'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let v = bytes
  let i = 0
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024
    i++
  }
  return `${v >= 100 || i === 0 ? Math.round(v) : v.toFixed(1)} ${units[i]}`
}

/** 0.0–1.0 → 百分数；-1 / 无效 → null */
function loadPct(load: number | null | undefined): number | null {
  if (load === null || load === undefined || load < 0) return null
  return Math.min(100, Math.max(0, Math.round(load * 100)))
}

function pctText(p: number | null): string {
  return p === null ? '不可用' : `${p}%`
}

/** 进度条颜色阈值 */
function barColor(p: number | null): string {
  if (p === null) return 'var(--el-color-info)'
  if (p >= 85) return 'var(--el-color-danger)'
  if (p >= 65) return 'var(--el-color-warning)'
  return 'var(--el-color-success)'
}

function fmtDuration(ms: number | null | undefined): string {
  if (ms === null || ms === undefined || ms < 0) return '-'
  const s = Math.floor(ms / 1000)
  const d = Math.floor(s / 86400)
  const h = Math.floor((s % 86400) / 3600)
  const m = Math.floor((s % 3600) / 60)
  if (d > 0) return `${d} 天 ${h} 小时`
  if (h > 0) return `${h} 小时 ${m} 分`
  return `${m} 分 ${s % 60} 秒`
}

// ---------------------------------------------------------------------------
// 派生指标
// ---------------------------------------------------------------------------
const heapPct = computed(() => {
  const j = snap.value?.jvm
  if (!j) return null
  const max = j.heapMaxBytes > 0 ? j.heapMaxBytes : j.heapCommittedBytes
  if (!max || max <= 0) return null
  return Math.min(100, Math.round((j.heapUsedBytes / max) * 100))
})

const sysMemPct = computed(() => {
  const m = snap.value?.systemMemory
  if (!m || !m.totalBytes) return null
  return Math.min(100, Math.round((m.usedBytes / m.totalBytes) * 100))
})

const diskPct = computed(() => {
  const d = snap.value?.disk
  if (!d || !d.totalBytes) return null
  return Math.min(100, Math.round((d.usedBytes / d.totalBytes) * 100))
})

const dbPoolPct = computed(() => {
  const p = snap.value?.dbPool
  if (!p || !p.available || !p.maxConnections) return null
  return Math.min(100, Math.round((p.totalConnections / p.maxConnections) * 100))
})

/** 进程 CPU 负载（0–100；不可用为 null）。用 computed 避免模板闭包丢失 snap 空值收窄 */
const procCpuPct = computed(() => loadPct(snap.value?.cpu.processCpuLoad ?? -1))
const sysCpuPct = computed(() => loadPct(snap.value?.cpu.systemCpuLoad ?? -1))
</script>

<template>
  <div class="monitor">    <div class="page-head">
      <div class="oj-eyebrow">admin.monitor</div>
      <h1 class="page-title">运行监控</h1>
      <p class="page-sub">
        JVM / CPU / 内存 / 磁盘 / 连接池 / 在线数快照，每 5 秒自动刷新。
        <span v-if="snap">更新时间：{{ formatDateTime(snap.generatedAt) }}</span>
        <el-tag v-if="lastError" type="warning" size="small" effect="plain" class="err-tag">
          {{ lastError }}
        </el-tag>
      </p>
    </div>

    <div class="toolbar">
      <el-button :icon="Refresh" :loading="loading" @click="refresh">手动刷新</el-button>
    </div>

    <template v-if="snap">
      <!-- 概览：关键指标卡 -->
      <el-row :gutter="16" class="cards">
        <el-col :xs="24" :sm="12" :md="6">
          <el-card shadow="never" class="metric-card">
            <div class="metric-label">JVM 堆内存</div>
            <div class="metric-value">
              {{ fmtBytes(snap.jvm.heapUsedBytes) }}
              <span class="metric-sub">/ {{ snap.jvm.heapMaxBytes > 0 ? fmtBytes(snap.jvm.heapMaxBytes) : fmtBytes(snap.jvm.heapCommittedBytes) }}</span>
            </div>
            <el-progress
              :percentage="heapPct ?? 0"
              :color="barColor(heapPct)"
              :stroke-width="8"
              :format="() => pctText(heapPct)"
            />
          </el-card>
        </el-col>
        <el-col :xs="24" :sm="12" :md="6">
          <el-card shadow="never" class="metric-card">
            <div class="metric-label">CPU 负载</div>
            <div class="metric-value">
              {{ pctText(procCpuPct) }}
              <span class="metric-sub">进程</span>
            </div>
            <el-progress
              :percentage="procCpuPct ?? 0"
              :color="barColor(procCpuPct)"
              :stroke-width="8"
              :format="() => pctText(procCpuPct)"
            />
          </el-card>
        </el-col>
        <el-col :xs="24" :sm="12" :md="6">
          <el-card shadow="never" class="metric-card">
            <div class="metric-label">系统内存</div>
            <div class="metric-value">
              {{ fmtBytes(snap.systemMemory.usedBytes) }}
              <span class="metric-sub">/ {{ fmtBytes(snap.systemMemory.totalBytes) }}</span>
            </div>
            <el-progress
              :percentage="sysMemPct ?? 0"
              :color="barColor(sysMemPct)"
              :stroke-width="8"
              :format="() => pctText(sysMemPct)"
            />
          </el-card>
        </el-col>
        <el-col :xs="24" :sm="12" :md="6">
          <el-card shadow="never" class="metric-card">
            <div class="metric-label">磁盘（{{ snap.disk.path }}）</div>
            <div class="metric-value">
              {{ fmtBytes(snap.disk.usedBytes) }}
              <span class="metric-sub">/ {{ fmtBytes(snap.disk.totalBytes) }}</span>
            </div>
            <el-progress
              :percentage="diskPct ?? 0"
              :color="barColor(diskPct)"
              :stroke-width="8"
              :format="() => pctText(diskPct)"
            />
          </el-card>
        </el-col>
      </el-row>

      <!-- 明细 -->
      <el-row :gutter="16" class="panels">
        <el-col :xs="24" :md="12">
          <el-card shadow="never" class="panel">
            <template #header><span class="panel-title">JVM / GC / 线程</span></template>
            <el-descriptions :column="2" border size="small">
              <el-descriptions-item label="堆已用">{{ fmtBytes(snap.jvm.heapUsedBytes) }}</el-descriptions-item>
              <el-descriptions-item label="堆已提交">{{ fmtBytes(snap.jvm.heapCommittedBytes) }}</el-descriptions-item>
              <el-descriptions-item label="堆上限">
                {{ snap.jvm.heapMaxBytes > 0 ? fmtBytes(snap.jvm.heapMaxBytes) : '未限制' }}
              </el-descriptions-item>
              <el-descriptions-item label="非堆已用">{{ fmtBytes(snap.jvm.nonHeapUsedBytes) }}</el-descriptions-item>
              <el-descriptions-item label="GC 次数">{{ snap.jvm.gcCount }}</el-descriptions-item>
              <el-descriptions-item label="GC 耗时">{{ snap.jvm.gcTimeMs }} ms</el-descriptions-item>
              <el-descriptions-item label="当前线程数">{{ snap.jvm.threadCount }}</el-descriptions-item>
              <el-descriptions-item label="峰值线程数">{{ snap.jvm.peakThreadCount }}</el-descriptions-item>
              <el-descriptions-item label="运行时长">{{ fmtDuration(snap.jvm.uptimeMs) }}</el-descriptions-item>
              <el-descriptions-item label="可用处理器">{{ snap.jvm.availableProcessors }}</el-descriptions-item>
              <el-descriptions-item label="Java 版本">{{ snap.jvm.javaVersion }}</el-descriptions-item>
              <el-descriptions-item label="JVM">{{ snap.jvm.vmName }}</el-descriptions-item>
            </el-descriptions>
          </el-card>
        </el-col>

        <el-col :xs="24" :md="12">
          <el-card shadow="never" class="panel">
            <template #header><span class="panel-title">CPU</span></template>
            <el-descriptions :column="2" border size="small">
              <el-descriptions-item label="进程 CPU">{{ pctText(procCpuPct) }}</el-descriptions-item>
              <el-descriptions-item label="系统 CPU">{{ pctText(sysCpuPct) }}</el-descriptions-item>
              <el-descriptions-item label="1 分钟负载">
                {{ snap.cpu.systemLoadAverage < 0 ? '不可用' : snap.cpu.systemLoadAverage.toFixed(2) }}
              </el-descriptions-item>
              <el-descriptions-item label="可用处理器">{{ snap.cpu.availableProcessors }}</el-descriptions-item>
            </el-descriptions>
          </el-card>
        </el-col>

        <el-col :xs="24" :md="12">
          <el-card shadow="never" class="panel">
            <template #header><span class="panel-title">系统内存 / 磁盘</span></template>
            <el-descriptions :column="1" border size="small">
              <el-descriptions-item label="物理内存总量">{{ fmtBytes(snap.systemMemory.totalBytes) }}</el-descriptions-item>
              <el-descriptions-item label="已用 / 空闲">
                {{ fmtBytes(snap.systemMemory.usedBytes) }} / {{ fmtBytes(snap.systemMemory.freeBytes) }}
              </el-descriptions-item>
              <el-descriptions-item label="磁盘路径">{{ snap.disk.path }}</el-descriptions-item>
              <el-descriptions-item label="磁盘总量">{{ fmtBytes(snap.disk.totalBytes) }}</el-descriptions-item>
              <el-descriptions-item label="已用 / 可用">
                {{ fmtBytes(snap.disk.usedBytes) }} / {{ fmtBytes(snap.disk.usableBytes) }}
              </el-descriptions-item>
            </el-descriptions>
          </el-card>
        </el-col>

        <el-col :xs="24" :md="12">
          <el-card shadow="never" class="panel">
            <template #header><span class="panel-title">数据库连接池 / 在线</span></template>
            <el-descriptions :column="1" border size="small">
              <el-descriptions-item label="HikariCP 状态">
                <el-tag :type="snap.dbPool.available ? 'success' : 'info'" size="small" effect="plain">
                  {{ snap.dbPool.available ? (snap.dbPool.poolName || '可用') : '不可用' }}
                </el-tag>
              </el-descriptions-item>
              <el-descriptions-item label="活动 / 空闲连接">
                {{ snap.dbPool.activeConnections }} / {{ snap.dbPool.idleConnections }}
              </el-descriptions-item>
              <el-descriptions-item label="等待线程">{{ snap.dbPool.waitingThreads }}</el-descriptions-item>
              <el-descriptions-item label="总连接 / 上限">
                {{ snap.dbPool.totalConnections }} / {{ snap.dbPool.maxConnections || '-' }}
                <el-progress
                  v-if="dbPoolPct !== null"
                  :percentage="dbPoolPct"
                  :color="barColor(dbPoolPct)"
                  :stroke-width="6"
                  :show-text="false"
                  class="inline-progress"
                />
              </el-descriptions-item>
              <el-descriptions-item label="在线用户数">
                {{ snap.online.onlineUsers }}
                <span class="muted">
                  （最近 {{ snap.online.windowMinutes }} 分钟活跃）
                  <el-button
                    link
                    type="primary"
                    size="small"
                    class="online-toggle"
                    @click="toggleOnline"
                  >
                    {{ onlineExpanded ? '收起名单' : '查看名单' }}
                  </el-button>
                </span>
              </el-descriptions-item>
            </el-descriptions>
            <p v-if="snap.online.note" class="note-text">{{ snap.online.note }}</p>
            <p v-if="snap.requestMetricsNote" class="note-text">{{ snap.requestMetricsNote }}</p>
          </el-card>
        </el-col>

        <el-col v-if="onlineExpanded" :span="24">
          <el-card shadow="never" class="panel">
            <template #header>
              <span class="panel-title">在线名单</span>
              <span class="muted">最近 {{ snap.online.windowMinutes }} 分钟内活跃（{{ onlineUsers.length }} 人，最多显示 500）</span>
            </template>
            <el-table
              v-loading="onlineLoading"
              :data="onlineUsers"
              size="small"
              empty-text="当前无人在线"
              max-height="420"
            >
              <el-table-column prop="username" label="用户名" min-width="140">
          <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.username" fallback="—" plain /></template>
        </el-table-column>
              <el-table-column label="姓名" min-width="120">
                <template #default="{ row }">
                  <UserName :user-id="row.userId ?? row.id" :name="row.realname || '-'" plain />
                </template>
              </el-table-column>
              <el-table-column label="最后活跃" min-width="180">
                <template #default="{ row }">
                  {{ row.lastActiveAt ? formatDateTime(row.lastActiveAt) : '-' }}
                </template>
              </el-table-column>
            </el-table>
          </el-card>
        </el-col>
      </el-row>
    </template>

    <el-empty v-else-if="!loading" description="暂无监控数据" />
  </div>
</template>

<style scoped>
.monitor {
  min-height: 100%;
}

.page-head {
  margin-bottom: 16px;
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

.err-tag {
  margin-left: 8px;
}

.toolbar {
  margin-bottom: 16px;
}

.cards .el-col {
  margin-bottom: 16px;
}

.cards {
  margin-top: 4px;
}

.metric-card {
  height: 100%;
}

.metric-label {
  font-size: 13px;
  color: var(--oj-text-muted);
  margin-bottom: 6px;
}

.metric-value {
  font-family: var(--oj-font-mono, monospace);
  font-size: 20px;
  font-weight: 700;
  color: var(--oj-text);
  margin-bottom: 10px;
}

.metric-sub {
  font-size: 13px;
  font-weight: 400;
  color: var(--oj-text-muted);
}

.panels .el-col {
  margin-bottom: 16px;
}

.panel-title {
  font-weight: 700;
  color: var(--oj-text);
}

.inline-progress {
  margin-top: 6px;
}

.muted {
  color: var(--oj-text-muted);
  font-size: 12px;
  margin-left: 4px;
}

.note-text {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--oj-text-muted);
}

.online-toggle {
  margin-left: 4px;
  vertical-align: baseline;
}
</style>
