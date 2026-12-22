<script setup lang="ts">
import AccountReviewHistory from '@/components/AccountReviewHistory.vue'
import { moderationReasons } from '@/constants/moderationReasons'
import { moderationPrompt } from '@/utils/moderationPrompt'
import UserName from '@/components/UserName.vue'
/**
 * 头像审核（阶段207，被动审核）。
 *
 * 口径：用户上传头像后<b>立即展示</b>，不做前置拦截；管理员在这里事后主动检查，
 * 发现不合格的点「下架」→ 该头像随即不再对外显示（前端回退默认头像）。
 * 误判可「恢复显示」。
 */
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import { listAvatars, rejectAvatar, restoreAvatar, type AdminAvatarItem } from '@/api/adminAvatar'

const loading = ref(false)
const items = ref<AdminAvatarItem[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(30)
const keyword = ref('')
const status = ref<'all' | 'visible' | 'rejected'>('all')
const rejectedCount = ref(0)

async function load() {
  loading.value = true
  try {
    const res = await listAvatars({
      status: status.value,
      page: page.value,
      size: size.value,
      keyword: keyword.value.trim() || undefined,
    })
    items.value = res.items ?? []
    total.value = res.total ?? 0
    rejectedCount.value = res.rejectedCount ?? 0
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  load()
}

function resetFilter() {
  keyword.value = ''
  status.value = 'all'
  page.value = 1
  load()
}

async function doReject(it: AdminAvatarItem) {
  let reason = ''
  try {
    reason = await moderationPrompt('下架头像', `下架后，「${it.username}」的头像将停止展示。下架原因会展示给用户。`,
      moderationReasons.avatar, { confirm: '下架', maxLength: 200 })
  } catch {
    return
  }
  try {
    await rejectAvatar(it.userId, reason || undefined)
    ElMessage.success('已下架')
    load()
  } catch {
    /* 拦截器已提示 */
  }
}

async function doRestore(it: AdminAvatarItem) {
  try {
    await ElMessageBox.confirm(`恢复显示「${it.username}」的头像？`, '恢复头像', {
      confirmButtonText: '恢复',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await restoreAvatar(it.userId)
    ElMessage.success('已恢复显示')
    load()
  } catch {
    /* 拦截器已提示 */
  }
}

function onPageChange(p: number) {
  page.value = p
  load()
}

function onSizeChange(s: number) {
  size.value = s
  page.value = 1
  load()
}

const reviewHistory = ref<InstanceType<typeof AccountReviewHistory>>()

onMounted(load)
</script>

<template>
  <div class="avatar-audit">
    <div class="head">
      <div>
        <h2>头像审核</h2>
        <p class="tip">
          用户上传的头像<strong>默认直接展示</strong>，不做前置拦截。这里是事后主动检查：
          发现不合格的点「下架」，该头像即刻不再对外显示。
          <span v-if="rejectedCount > 0" class="badge">已下架 {{ rejectedCount }} 个</span>
        </p>
      </div>
      <div class="actions">
        <el-input
          v-model="keyword"
          placeholder="搜索用户名/真名"
          clearable
          style="width: 200px"
          @keyup.enter="search"
          @clear="search"
        >
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-select v-model="status" style="width: 130px" @change="search">
          <el-option label="全部头像" value="all" />
          <el-option label="正常显示" value="visible" />
          <el-option label="已下架" value="rejected" />
        </el-select>
        <el-button @click="reviewHistory?.open()">审核记录</el-button>
        <el-button :icon="Refresh" @click="resetFilter">重置</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="items" border stripe>
      <el-table-column label="头像" width="110" align="center">
        <template #default="{ row }">
          <el-image
            :src="row.avatarUrl"
            :preview-src-list="row.avatarUrl ? [row.avatarUrl] : []"
            fit="cover"
            style="width: 64px; height: 64px; border-radius: 8px"
            :style="row.rejected ? 'filter: grayscale(1); opacity: .55' : ''"
          >
            <template #error>
              <div class="img-fallback">无图</div>
            </template>
          </el-image>
        </template>
      </el-table-column>
      <el-table-column prop="username" label="用户名" min-width="140">
          <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.username" fallback="—" hide-badges /></template>
        </el-table-column>
      <el-table-column prop="realname" label="真名" min-width="110">
        <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.realname || '—'" plain /></template>
      </el-table-column>
      <el-table-column label="状态" width="100" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.rejected" type="danger" size="small">已下架</el-tag>
          <el-tag v-else type="success" size="small">显示中</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="下架信息" min-width="180">
        <template #default="{ row }">
          <div v-if="row.rejected">
            <div class="muted">{{ row.rejectedAt }}</div>
            <div v-if="row.rejectReason" class="reason">{{ row.rejectReason }}</div>
          </div>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <!-- @vue-generic {AdminAvatarItem} -->
      <el-table-column label="操作" width="170" align="center" fixed="right">
        <template #default="{ row }">
          <el-button
            v-if="!row.rejected"
            type="danger"
            size="small"
            plain
            @click="doReject(row)"
          >下架</el-button>
          <el-button
            v-else
            type="success"
            size="small"
            plain
            @click="doRestore(row)"
          >恢复</el-button>
          <el-button size="small" text @click="reviewHistory?.open(row.userId)">历史</el-button>
        </template>
      </el-table-column>
    </el-table>

    <AccountReviewHistory ref="reviewHistory" kind="avatar" admin />

    <div class="pager">
      <el-pagination
        :current-page="page"
        :page-size="size"
        :total="total"
        :page-sizes="[30, 60, 100]"
        layout="total, sizes, prev, pager, next, jumper"
        background
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </div>
  </div>
</template>

<style scoped>
.avatar-audit {
  padding: 16px;
}
.head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}
h2 {
  margin: 0 0 6px;
  font-size: 18px;
}
.tip {
  margin: 0;
  font-size: 13px;
  color: var(--el-text-color-secondary);
  max-width: 720px;
  line-height: 1.6;
}
.badge {
  display: inline-block;
  margin-left: 8px;
  padding: 1px 8px;
  border-radius: 10px;
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
  font-size: 12px;
}
.actions {
  display: flex;
  gap: 8px;
  align-items: center;
  flex-wrap: wrap;
}
.img-fallback {
  width: 64px;
  height: 64px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
  background: var(--el-fill-color-light);
  border-radius: 8px;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.reason {
  color: var(--el-color-danger);
  font-size: 12px;
  margin-top: 2px;
}
.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
</style>
