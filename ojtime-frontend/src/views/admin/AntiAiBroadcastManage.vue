<script setup lang="ts">
/**
 * AI 通报确认（L3 全班通报前的班主任决策）。
 *
 * <p>学生命中升级到 L3 时，系统不直接通报全班，而是给班主任发一条待确认；
 *班主任在这里决定：要不要通报、要不要点名。超过有效期未处理则自动作废（不通报）。</p>
 */
import { onMounted, reactive, ref } from 'vue'
import { Check, Close, Refresh } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listAntiAiBroadcasts, decideAntiAiBroadcast } from '@/api/adminAntiAi'
import type { AntiAiBroadcastVO } from '@/types/api'
import UserName from '@/components/UserName.vue'
import { formatDateTime } from '@/utils/format'

const loading = ref(false)
const items = ref<AntiAiBroadcastVO[]>([])
const total = ref(0)

const query = reactive({
  page: 1,
  size: 20,
  status: 'PENDING' as 'all' | 'PENDING' | 'SENT' | 'DECLINED' | 'EXPIRED',
})

async function load() {
  loading.value = true
  try {
    const data = await listAntiAiBroadcasts({ page: query.page, size: query.size, status: query.status })
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误由拦截器统一提示
  } finally {
    loading.value = false
  }
}

function onSearch() {
  query.page = 1
  load()
}

function statusLabel(s?: string | null) {
  if (s === 'PENDING') return '待确认'
  if (s === 'SENT') return '已通报'
  if (s === 'DECLINED') return '不通报'
  if (s === 'EXPIRED') return '已作废'
  return s || '-'
}

/** 确认是否通报全校；showName 只在通报时有效 */
async function decide(row: AntiAiBroadcastVO, broadcast: boolean, showName: boolean) {
  const who = row.username || '#' + row.userId
  const tip = broadcast
    ? `将在「${row.clazzName || '#' + row.clazzId}」发一条全班通报（${showName ? '点名：' + who : '不点名'}）。`
    : `不对「${row.clazzName || '#' + row.clazzId}」通报。`
  try {
    await ElMessageBox.confirm(tip, '确认处理', {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      type: broadcast ? 'warning' : 'info',
    })
  } catch {
    return
  }
  try {
    await decideAntiAiBroadcast(row.id, broadcast, showName)
    ElMessage.success(broadcast ? '已通报全班' : '已标记为不通报')
    load()
  } catch {
    // 错误由拦截器统一提示
  }
}

onMounted(load)
</script>

<template>
  <div class="admin-page broadcast-page">
    <div class="page-head">
      <h2 class="page-title">AI 通报确认</h2>
      <p class="page-desc">
        学生多次命中防 AI 检测（升级到 L3）时，系统会在此等你确认：是否向全班通报、是否显示学生名字。
        超期未确认视为不通报。
      </p>
    </div>

    <div class="action-bar">
      <div class="filter-bar">
        <el-select v-model="query.status" style="width: 140px" @change="onSearch">
          <el-option label="待确认" value="PENDING" />
          <el-option label="已通报" value="SENT" />
          <el-option label="不通报" value="DECLINED" />
          <el-option label="已作废" value="EXPIRED" />
          <el-option label="全部" value="all" />
        </el-select>
        <el-button type="primary" :icon="Refresh" @click="load">刷新</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="items" stripe>
      <el-table-column prop="id" label="ID" width="70" />
      <!-- @vue-generic {AntiAiBroadcastVO} -->
      <el-table-column label="学生" width="180">
        <template #default="{ row }">
          <div class="user-cell">
            <span class="uname"><UserName :user-id="row.userId" :name="row.username || '#' + row.userId" hide-badges /></span>
            <span v-if="row.realname" class="rname">
              <UserName :user-id="row.userId" :name="row.realname" plain />
            </span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="班级" width="160">
        <template #default="{ row }">{{ row.clazzName || '#' + row.clazzId }}</template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag v-if="row.status === 'PENDING'" type="danger" size="small">待确认</el-tag>
          <el-tag v-else-if="row.status === 'SENT'" type="success" size="small">
            已通报{{ row.showName ? '（点名）' : '（不点名）' }}
          </el-tag>
          <el-tag v-else-if="row.status === 'DECLINED'" type="info" size="small">不通报</el-tag>
          <el-tag v-else type="info" size="small">已作废</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="命中时间" width="170">
        <template #default="{ row }">{{ row.createdAt ? formatDateTime(row.createdAt) : '-' }}</template>
      </el-table-column>
      <el-table-column label="有效期至" width="170">
        <template #default="{ row }">{{ row.expiresAt ? formatDateTime(row.expiresAt) : '-' }}</template>
      </el-table-column>
      <el-table-column label="处理人" width="150">
        <template #default="{ row }">
          <template v-if="row.decidedBy">
            <UserName :user-id="row.decidedBy" :name="row.decidedByUsername || '#' + row.decidedBy" plain />
            <div class="decide-time">{{ row.decidedAt ? formatDateTime(row.decidedAt) : '' }}</div>
          </template>
          <span v-else class="muted">-</span>
        </template>
      </el-table-column>
      <!-- @vue-generic {AntiAiBroadcastVO} -->
      <el-table-column label="操作" min-width="260" fixed="right">
        <template #default="{ row }">
          <template v-if="row.status === 'PENDING'">
            <el-button type="danger" size="small" :icon="Check" @click="decide(row, true, false)">
              通报（不点名）
            </el-button>
            <el-button type="warning" size="small" :icon="Check" @click="decide(row, true, true)">
              通报（点名）
            </el-button>
            <el-button size="small" :icon="Close" @click="decide(row, false, false)">不通报</el-button>
          </template>
          <span v-else class="muted">{{ statusLabel(row.status) }}</span>
        </template>
      </el-table-column>
    </el-table>

    <div class="pagination-bar">
      <el-pagination
        v-model:current-page="query.page"
        v-model:page-size="query.size"
        :total="total"
        :page-sizes="[20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        background
        @size-change="onSearch"
        @current-change="load"
      />
    </div>
  </div>
</template>

<style scoped>
.broadcast-page {
  padding: 20px 24px;
}

.page-head {
  margin-bottom: 16px;
}

.page-title {
  margin: 0 0 4px 0;
  font-size: 20px;
  font-weight: 600;
}

.page-desc {
  margin: 0;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.action-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
  gap: 12px;
}

.filter-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.user-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.uname {
  font-weight: 500;
}

.rname {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.decide-time {
  font-size: 11px;
  color: var(--oj-text-muted);
}

.muted {
  color: var(--oj-text-muted);
  font-size: 13px;
}

.pagination-bar {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
