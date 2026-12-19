<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, Refresh, Search, View } from '@element-plus/icons-vue'
import {
  deleteAdminAiConversation,
  getAdminAiConversation,
  getAiSummary,
  listAiUsers,
  listUserAiConversations,
} from '@/api/adminAi'
import type {
  AdminAiConversationVO,
  AdminAiSummaryVO,
  AdminAiUserVO,
  AiMessageVO,
} from '@/types/api'
import { formatDateTime } from '@/utils/format'
import MarkdownView from '@/components/MarkdownView.vue'

/**
 * 「AI 对话管理」（管理侧，权限点 ai.manage，管理员专属）。
 *
 * 主视角 = 用过 AI 的用户（用户名 / 实名 / 会话数 / 消息数 / 今日提问 / 最后使用）：
 * - 关键词搜索 + 分页；
 * - 点某用户 → 二级视图：该用户的会话列表（标题 / 题目 / 消息数 / 更新时间）；
 * - 点某会话 → 弹窗查看完整对话（只读，assistant 消息渲染 markdown）；
 * - 删除会话（二次确认 → 软删）。
 *
 * 页头由 UserRiskHub 的 Tab 承担（本页 .page-head 被父级 :deep 隐藏）。
 */
const summary = ref<AdminAiSummaryVO | null>(null)

// ---- 用户列表 ----
const userLoading = ref(false)
const users = ref<AdminAiUserVO[]>([])
const userTotal = ref(0)
const userQuery = reactive({ page: 1, size: 20, keyword: '' })

/** 当前钻取的用户；null = 用户列表视图 */
const currentUser = ref<AdminAiUserVO | null>(null)

// ---- 会话列表 ----
const convLoading = ref(false)
const convs = ref<AdminAiConversationVO[]>([])
const convTotal = ref(0)
const convQuery = reactive({ page: 1, size: 20 })

// ---- 对话详情弹窗 ----
const detailVisible = ref(false)
const detailLoading = ref(false)
const detailTitle = ref('')
const detailMessages = ref<AiMessageVO[]>([])

const userLabel = computed(() =>
  currentUser.value
    ? currentUser.value.realname
      ? `${currentUser.value.username}（${currentUser.value.realname}）`
      : currentUser.value.username
    : '',
)

async function loadSummary() {
  try {
    summary.value = await getAiSummary()
  } catch {
    summary.value = null
  }
}

async function loadUsers() {
  userLoading.value = true
  try {
    const data = await listAiUsers({
      keyword: userQuery.keyword.trim() || undefined,
      page: userQuery.page,
      size: userQuery.size,
    })
    users.value = data.items
    userTotal.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    userLoading.value = false
  }
}

function searchUsers() {
  userQuery.page = 1
  loadUsers()
}

function resetUsers() {
  userQuery.keyword = ''
  userQuery.page = 1
  loadUsers()
}

function openUser(row: AdminAiUserVO) {
  currentUser.value = row
  convQuery.page = 1
  loadConvs()
}

function backToUsers() {
  currentUser.value = null
  convs.value = []
  convTotal.value = 0
}

async function loadConvs() {
  if (!currentUser.value) return
  convLoading.value = true
  try {
    const data = await listUserAiConversations(currentUser.value.userId, {
      page: convQuery.page,
      size: convQuery.size,
    })
    convs.value = data.items
    convTotal.value = data.total
  } catch {
    convs.value = []
    convTotal.value = 0
  } finally {
    convLoading.value = false
  }
}

async function openDetail(row: AdminAiConversationVO) {
  detailVisible.value = true
  detailLoading.value = true
  detailTitle.value = row.title
  detailMessages.value = []
  try {
    const data = await getAdminAiConversation(row.id)
    detailTitle.value = data.title || row.title
    detailMessages.value = data.messages
  } catch {
    detailMessages.value = []
  } finally {
    detailLoading.value = false
  }
}

async function removeConv(row: AdminAiConversationVO) {
  try {
    await ElMessageBox.confirm(
      `确定删除会话「${row.title}」？删除后用户侧列表也不再显示。`,
      '删除会话',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消', confirmButtonClass: 'el-button--danger' },
    )
  } catch {
    return // 取消
  }
  try {
    await deleteAdminAiConversation(row.id)
    ElMessage.success('已删除会话')
    convs.value = convs.value.filter((c) => c.id !== row.id)
    convTotal.value = Math.max(0, convTotal.value - 1)
    if (currentUser.value) {
      currentUser.value = {
        ...currentUser.value,
        conversationCount: Math.max(0, currentUser.value.conversationCount - 1),
      }
    }
    if (detailVisible.value && detailTitle.value === row.title) {
      detailVisible.value = false
    }
    loadSummary()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

onMounted(() => {
  loadSummary()
  loadUsers()
})
</script>

<template>
  <div class="ai-manage">
    <div class="page-head">
      <div class="oj-eyebrow">admin.ai</div>
      <h1 class="page-title">AI 对话管理</h1>
      <p class="page-sub">查看全站 AI 使用情况：按用户钻取会话与完整对话，可软删会话。</p>
    </div>

    <!-- 顶部汇总 -->
    <div v-if="summary" class="ai-summary">
      <div class="summary-item">
        <span class="summary-num oj-num">{{ summary.totalUsers }}</span>
        <span class="summary-label">使用过 AI 的用户</span>
      </div>
      <div class="summary-item">
        <span class="summary-num oj-num">{{ summary.totalConversations }}</span>
        <span class="summary-label">会话总数</span>
      </div>
      <div class="summary-item">
        <span class="summary-num oj-num">{{ summary.todayCount }}</span>
        <span class="summary-label">今日提问</span>
      </div>
    </div>

    <!-- 视图一：用户列表 -->
    <el-card v-if="!currentUser" shadow="never">
      <div class="toolbar">
        <div class="filter-bar">
          <el-input
            v-model="userQuery.keyword"
            placeholder="用户名 / 实名"
            clearable
            class="filter-keyword"
            @keyup.enter="searchUsers"
          />
          <el-button type="primary" :icon="Search" @click="searchUsers">查询</el-button>
          <el-button :icon="Refresh" @click="resetUsers">重置</el-button>
        </div>
      </div>

      <el-table v-loading="userLoading" :data="users" stripe>
        <el-table-column label="用户" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="oj-num"><UserName :user-id="row.userId" :name="row.username" plain /></span>
            <span class="muted">（#{{ row.userId }}）</span>
            <span v-if="row.realname" class="muted">· <UserName :user-id="row.userId" :name="row.realname" plain /></span>
          </template>
        </el-table-column>
        <el-table-column label="会话数" width="90" align="center">
          <template #default="{ row }">
            <span class="oj-num">{{ row.conversationCount }}</span>
          </template>
        </el-table-column>
        <el-table-column label="消息数" width="90" align="center">
          <template #default="{ row }">
            <span class="oj-num">{{ row.messageCount }}</span>
          </template>
        </el-table-column>
        <el-table-column label="今日提问" width="100" align="center">
          <template #default="{ row }">
            <span class="oj-num" :class="{ 'is-hot': row.todayCount > 0 }">{{ row.todayCount }}</span>
          </template>
        </el-table-column>
        <el-table-column label="最后使用" width="180">
          <template #default="{ row }">
            <span class="muted">{{ formatDateTime(row.lastUsedAt) || '-' }}</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {AdminAiUserVO} -->
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" plain @click="openUser(row)">查看会话</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无 AI 使用记录" />
        </template>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="userQuery.page"
          :page-size="userQuery.size"
          :total="userTotal"
          layout="total, prev, pager, next"
          background
          @current-change="loadUsers"
        />
      </div>
    </el-card>

    <!-- 视图二：某用户的会话列表 -->
    <el-card v-else shadow="never">
      <div class="conv-head">
        <el-button text :icon="ArrowLeft" @click="backToUsers">返回用户列表</el-button>
        <span class="conv-user">
          会话 · <b>{{ userLabel }}</b>
          <span class="muted">（共 {{ convTotal }} 个）</span>
        </span>
      </div>

      <el-table v-loading="convLoading" :data="convs" stripe>
        <el-table-column label="标题" min-width="240" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.title || '（无标题）' }}
          </template>
        </el-table-column>
        <el-table-column label="关联题目" width="120" align="center">
          <template #default="{ row }">
            <span v-if="row.problemId">#{{ row.problemId }}</span>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="消息数" width="90" align="center">
          <template #default="{ row }">
            <span class="oj-num">{{ row.messageCount }}</span>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="180">
          <template #default="{ row }">
            <span class="muted">{{ formatDateTime(row.updatedAt) }}</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {AdminAiConversationVO} -->
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }">
            <el-button size="small" :icon="View" @click="openDetail(row)">查看对话</el-button>
            <el-button size="small" type="danger" plain @click="removeConv(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="该用户暂无会话" />
        </template>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="convQuery.page"
          :page-size="convQuery.size"
          :total="convTotal"
          layout="total, prev, pager, next"
          background
          @current-change="loadConvs"
        />
      </div>
    </el-card>

    <!-- 对话详情（只读） -->
    <el-dialog
      v-model="detailVisible"
      :title="`对话内容 · ${detailTitle || '（无标题）'}`"
      width="720px"
      top="6vh"
      append-to-body
    >
      <div v-loading="detailLoading" class="dialog-body">
        <div v-if="!detailLoading && detailMessages.length === 0" class="dialog-empty">
          该会话暂无消息
        </div>
        <div
          v-for="m in detailMessages"
          :key="m.id"
          class="dlg-msg"
          :class="{ 'is-user': m.role === 'user' }"
        >
          <div class="dlg-meta">
            <el-tag size="small" :type="m.role === 'user' ? 'primary' : 'success'" effect="plain">
              {{ m.role === 'user' ? '用户' : 'AI' }}
            </el-tag>
            <span v-if="m.problemId" class="dlg-problem">题目 #{{ m.problemId }}</span>
            <span class="dlg-time">{{ formatDateTime(m.createdAt) }}</span>
          </div>
          <div class="dlg-content">
            <MarkdownView v-if="m.role === 'assistant'" :content="m.content" />
            <div v-else class="dlg-plain">{{ m.content }}</div>
          </div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.ai-manage {
  min-height: 100%;
}

.ai-summary {
  display: flex;
  gap: 12px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.summary-item {
  flex: 1;
  min-width: 140px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 14px 16px;
  border: 1px solid var(--oj-border);
  border-radius: 8px;
  background-color: var(--oj-card-bg);
}

.summary-num {
  font-family: var(--oj-font-serif);
  font-size: 24px;
  font-weight: 700;
  color: var(--oj-text);
}

.summary-label {
  font-size: 12.5px;
  color: var(--oj-text-muted);
}

.toolbar {
  margin-bottom: 14px;
}

.filter-bar {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.filter-keyword {
  width: 240px;
}

.muted {
  color: var(--oj-text-muted);
  font-size: 12.5px;
}

.is-hot {
  color: var(--el-color-danger);
  font-weight: 700;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

.conv-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}

.conv-user {
  font-size: 14px;
  color: var(--oj-text);
}

.dialog-body {
  max-height: 64vh;
  overflow-y: auto;
}

.dialog-empty {
  padding: 30px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.dlg-msg {
  padding: 10px 0;
  border-bottom: 1px dashed var(--oj-border);
}

.dlg-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.dlg-problem {
  color: var(--oj-accent);
}

.dlg-content {
  font-size: 13.5px;
  line-height: 1.65;
  color: var(--oj-text);
}

.dlg-plain {
  white-space: pre-wrap;
  word-break: break-word;
}
</style>
