<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search, User, Delete } from '@element-plus/icons-vue'
import {
  listContestModeUsers,
  addContestModeUser,
  removeContestModeUser,
  batchAddContestModeUsers,
} from '@/api/contestMode'
import { listUsers } from '@/api/adminUser'
import type { ContestModeUser } from '@/api/contestMode'
import type { AdminUserVO } from '@/types/api'

const loading = ref(false)
const items = ref<ContestModeUser[]>([])

const query = reactive({
  page: 1,
  size: 50,
  keyword: '',
})

async function load() {
  loading.value = true
  try {
    const res = await listContestModeUsers(query)
    items.value = res.items
  } finally {
    loading.value = false
  }
}

// 搜索
async function onSearch() {
  query.page = 1
  await load()
}

// 添加单个学生（弹窗搜索用户）
const addDialogVisible = ref(false)
const userSearchLoading = ref(false)
const userSearchResults = ref<AdminUserVO[]>([])
const userSearchKeyword = ref('')

async function searchUsers() {
  if (!userSearchKeyword.value.trim()) return
  userSearchLoading.value = true
  try {
    const res = await listUsers({
      page: 1,
      size: 20,
      keyword: userSearchKeyword.value.trim(),
    })
    userSearchResults.value = res.items
  } finally {
    userSearchLoading.value = false
  }
}

async function addUser(user: AdminUserVO) {
  try {
    await addContestModeUser(user.id)
    ElMessage.success(`已将 ${user.username} 加入备赛名单`)
    addDialogVisible.value = false
    await load()
  } catch {
    // 拦截器统一提示
  }
}

// 批量添加（用户名列表，每行一个）
const batchDialogVisible = ref(false)
const batchUsernames = ref('')

async function doBatchAdd() {
  const names = batchUsernames.value
    .split(/[\s,，、]+/)
    .map((s) => s.trim())
    .filter(Boolean)
  if (names.length === 0) {
    ElMessage.warning('请输入用户名')
    return
  }
  try {
    const res = await batchAddContestModeUsers(names)
    ElMessage.success(`成功加入 ${res.added} 人`)
    batchDialogVisible.value = false
    batchUsernames.value = ''
    await load()
  } catch {
    // 拦截器统一提示
  }
}

// 移出备赛名单
async function removeUser(user: ContestModeUser) {
  try {
    await ElMessageBox.confirm(
      `确定将 ${user.username} 移出备赛名单吗？`,
      '确认移出',
      { type: 'warning' },
    )
    await removeContestModeUser(user.userId)
    ElMessage.success('已移出备赛名单')
    await load()
  } catch (err: any) {
    if (err !== 'cancel') {
      // 拦截器统一提示
    }
  }
}

onMounted(load)
</script>

<template>
  <div class="contest-mode-manage">
    <div class="page-header">
      <h2 class="page-title">
        <el-icon><User /></el-icon>
        比赛模式 — 备赛名单管理
      </h2>
      <p class="page-desc">
        加入备赛名单的学生，提交题目时必须按 NOI 规范上传文件夹且代码含 freopen，否则判 0 分。
      </p>
    </div>

    <!-- 工具栏 -->
    <div class="toolbar">
      <div class="toolbar-left">
        <el-input
          v-model="query.keyword"
          placeholder="搜索用户名/真名/ID"
          clearable
          class="search-input"
          :prefix-icon="Search"
          @keyup.enter="onSearch"
          @clear="onSearch"
        />
        <el-button :icon="Search" type="primary" @click="onSearch">搜索</el-button>
        <el-button :icon="Refresh" @click="load">刷新</el-button>
      </div>
      <div class="toolbar-right">
        <el-button :icon="Plus" type="success" @click="addDialogVisible = true">
          添加学生
        </el-button>
        <el-button @click="batchDialogVisible = true">批量添加</el-button>
      </div>
    </div>

    <!-- 列表 -->
    <el-table :data="items" v-loading="loading" stripe style="width: 100%">
      <el-table-column prop="userId" label="用户ID" width="100" />
      <el-table-column prop="username" label="用户名" width="180">
        <template #default="{ row }">
          <span class="username"><UserName :user-id="row.userId ?? row.id" :name="row.username" plain /></span>
        </template>
      </el-table-column>
      <el-table-column prop="realname" label="真实姓名" width="150">
          <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.realname" fallback="—" plain /></template>
        </el-table-column>
      <el-table-column prop="grade" label="年级" width="120" />
      <el-table-column prop="school" label="学校" min-width="180" />
      <!-- @vue-generic {ContestModeUser} -->
      <el-table-column label="操作" width="120" fixed="right">
        <template #default="{ row }">
          <el-button
            type="danger"
            text
            :icon="Delete"
            @click="removeUser(row)"
          >
            移出
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="empty-tip" v-if="!loading && items.length === 0">
      暂无备赛学生，点击「添加学生」开始吧～
    </div>

    <!-- 添加单个学生弹窗 -->
    <el-dialog v-model="addDialogVisible" title="添加学生到备赛名单" width="500px">
      <div class="add-dialog">
        <el-input
          v-model="userSearchKeyword"
          placeholder="输入用户名 / 真名 / ID 搜索"
          :prefix-icon="Search"
          class="add-search"
          @keyup.enter="searchUsers"
        />
        <el-button type="primary" :loading="userSearchLoading" @click="searchUsers" class="add-search-btn">
          搜索
        </el-button>
      </div>
      <div class="search-results" v-if="userSearchResults.length > 0">
        <div
          v-for="u in userSearchResults"
          :key="u.id"
          class="search-result-item"
        >
          <div class="result-info">
            <span class="result-username"><UserName :user-id="u.id" :name="u.username" plain /></span>
            <span class="result-realname"><UserName :user-id="u.id" :name="u.realname" plain /></span>
          </div>
          <el-button type="primary" size="small" @click="addUser(u)">加入</el-button>
        </div>
      </div>
      <div class="search-empty" v-else-if="!userSearchLoading && userSearchKeyword">
        未找到匹配的用户
      </div>
    </el-dialog>

    <!-- 批量添加弹窗 -->
    <el-dialog v-model="batchDialogVisible" title="批量添加备赛学生" width="500px">
      <p class="batch-hint">每行一个用户名或用户 ID，或用空格 / 逗号分隔：</p>
      <el-input
        v-model="batchUsernames"
        type="textarea"
        :rows="10"
        placeholder="zhangsan&#10;lisi&#10;12345"
      />
      <template #footer>
        <el-button @click="batchDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="doBatchAdd">确认添加</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.contest-mode-manage {
  padding: 20px 24px;
}

.page-header {
  margin-bottom: 20px;
}

.page-title {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 0 0 8px;
  font-size: 22px;
  font-weight: 600;
}

.page-desc {
  margin: 0;
  color: var(--oj-text-secondary);
  font-size: 13px;
}

.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  gap: 12px;
}

.toolbar-left,
.toolbar-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.search-input {
  width: 280px;
}

.username {
  font-family: 'SFMono-Regular', Consolas, monospace;
  font-size: 13px;
}

.empty-tip {
  text-align: center;
  padding: 60px 0;
  color: var(--oj-text-muted);
}

.add-dialog {
  display: flex;
  gap: 10px;
  margin-bottom: 16px;
}

.add-search {
  flex: 1;
}

.search-results {
  max-height: 350px;
  overflow-y: auto;
  border: 1px solid var(--oj-border);
  border-radius: 4px;
}

.search-result-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 14px;
  border-bottom: 1px solid var(--oj-bg-soft);
}

.search-result-item:last-child {
  border-bottom: none;
}

.result-info {
  display: flex;
  align-items: center;
  gap: 10px;
}

.result-username {
  font-family: 'SFMono-Regular', Consolas, monospace;
  font-weight: 500;
}

.result-realname {
  color: var(--oj-text-secondary);
  font-size: 13px;
}

.search-empty {
  text-align: center;
  padding: 30px 0;
  color: var(--oj-text-muted);
}

.batch-hint {
  margin: 0 0 10px;
  color: var(--oj-text-secondary);
  font-size: 13px;
}
</style>
