<script setup lang="ts">
import { moderationReasons } from '@/constants/moderationReasons'
import ReasonPresets from '@/components/admin/ReasonPresets.vue'
import { moderationPrompt } from '@/utils/moderationPrompt'
import { useUserStore } from '@/stores/user'
import UserName from '@/components/UserName.vue'
import RLink from '@/components/RLink.vue'
import { computed, onMounted, reactive, ref } from 'vue'
import { Search, Refresh, Plus, View, Close, CircleCheck, RefreshLeft } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listAntiAiViolations,
  revokeAntiAiViolation,
  restoreAntiAiViolation,
  markCheater,
  unmarkCheater,
} from '@/api/adminAntiAi'
import type { AntiAiViolationVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'

/** 作弊标记有效期 7 天（与后端 cheaterUntil 的 168 小时一致） */
const CHEATER_MARK_MS = 168 * 60 * 60 * 1000
function isCheaterExpired(row: AntiAiViolationVO) {
  return Date.parse(row.createdAt) + CHEATER_MARK_MS < Date.now()
}

const restorableActions = new Set(['标记作弊者一周', '取消本次提交并标记作弊者一周'])

const permissions = useUserStore()
const canMark = computed(() => permissions.can('antiai.mark'))
const canRevoke = computed(() => permissions.can('antiai.revoke'))

const loading = ref(false)
const items = ref<AntiAiViolationVO[]>([])
const total = ref(0)

const query = reactive({
  page: 1,
  size: 20,
  userId: '' as string,
  problemId: '' as string,
  status: 'all' as 'all' | 'active' | 'expired' | 'revoked',
  source: 'all' as 'all' | 'auto' | 'manual',
})

// 手动标记弹框
const markDialogVisible = ref(false)
const markForm = reactive({
  userId: '',
  reason: '',
})

// 代码详情弹框
const codeDialogVisible = ref(false)
const currentCode = ref('')
const currentVar = ref('')

async function load() {
  loading.value = true
  try {
    const data = await listAntiAiViolations({
      page: query.page,
      size: query.size,
      userId: query.userId ? Number(query.userId) : undefined,
      problemId: query.problemId ? Number(query.problemId) : undefined,
      status: query.status,
      source: query.source,
    })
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

function handlePageChange(p: number) {
  query.page = p
  load()
}

function handleSizeChange(s: number) {
  query.size = s
  query.page = 1
  load()
}

// 查看代码全文
function viewCode(row: AntiAiViolationVO) {
  currentCode.value = row.codeSnippet || ''
  currentVar.value = row.matchedVar || ''
  codeDialogVisible.value = true
}

// 撤销处罚
async function handleRevoke(row: AntiAiViolationVO) {
  try {
    const reason = await moderationPrompt('撤销处罚',
      `撤销「${row.username || '#' + row.userId}」的这条作弊处罚。原因可选。`,
      moderationReasons.antiAiRevoke, { confirm: '确认撤销', optional: true })
    await revokeAntiAiViolation(row.id, reason || undefined)
    ElMessage.success('已撤销处罚')
    load()
  } catch {
    // 用户取消或失败
  }
}

// 恢复已撤销的处罚（撤销的逆操作）
async function handleRestore(row: AntiAiViolationVO) {
  try {
    await ElMessageBox.confirm(
      `确定恢复「${row.username || '#' + row.userId}」这条已撤销的作弊处罚吗？将按原有效期重新计算状态。`,
      '恢复处罚',
      { confirmButtonText: '确认恢复', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await restoreAntiAiViolation(row.id)
    ElMessage.success('已恢复处罚')
    load()
  } catch {
    // 错误由拦截器统一提示
  }
}

// 已过期记录重新标记 7 天（新建一条手动标记）
async function handleRemark(row: AntiAiViolationVO) {
  try {
    await ElMessageBox.confirm(
      `确定对「${row.username || '#' + row.userId}」重新标记作弊者 7 天吗？将新建一条手动标记记录。`,
      '重新标记作弊者',
      { confirmButtonText: '确认标记', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await markCheater(row.userId, '过期后重新标记')
    ElMessage.success('已重新标记为作弊者')
    load()
  } catch {
    // 错误由拦截器统一提示
  }
}

// 打开手动标记弹框
function openMarkDialog() {
  markForm.userId = ''
  markForm.reason = ''
  markDialogVisible.value = true
}

// 提交手动标记
async function submitMark() {
  if (!markForm.userId.trim()) {
    ElMessage.warning('请输入用户 ID')
    return
  }
  const uid = Number(markForm.userId.trim())
  if (!uid || uid <= 0) {
    ElMessage.warning('用户 ID 格式不正确')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确定要手动标记用户 ID ${uid} 为作弊者吗？本次标记为期一周，并立即发出强制提醒。`,
      '手动标记作弊者',
      {
        confirmButtonText: '确认标记',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
    await markCheater(uid, markForm.reason || undefined)
    ElMessage.success('已标记为作弊者')
    markDialogVisible.value = false
    load()
  } catch {
    // 用户取消或失败
  }
}

// ---- 解除作弊者标记 ----
const unmarkDialogVisible = ref(false)
const unmarkForm = reactive({ userId: '' })

function openUnmarkDialog() {
  unmarkForm.userId = ''
  unmarkDialogVisible.value = true
}

async function submitUnmark() {
  const raw = unmarkForm.userId.trim()
  if (!raw) {
    ElMessage.warning('请输入用户 ID')
    return
  }
  const uid = Number(raw)
  if (!uid || uid <= 0) {
    ElMessage.warning('用户 ID 格式不正确')
    return
  }
  await doUnmark(uid)
}

/** 列表行内直接解除某用户的作弊标记。 */
async function handleUnmarkUser(uid: number) {
  await doUnmark(uid)
}

async function doUnmark(uid: number) {
  try {
    await ElMessageBox.confirm(
      `确定解除用户 ID ${uid} 的作弊者标记吗？将同时撤销其全部未撤销的违规处罚，并恢复行为分与角色。`,
      '解除作弊标记',
      { confirmButtonText: '确认解除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await unmarkCheater(uid)
    ElMessage.success('已解除作弊者标记')
    unmarkDialogVisible.value = false
    load()
  } catch {
    /* 拦截器已提示 */
  }
}

onMounted(load)
</script>

<template>
  <div class="admin-page anti-ai-page">
    <div class="page-head">
      <h2 class="page-title">AI 作弊记录</h2>
      <p class="page-desc">
        记录检测命中和手动标记。标记有效期为七天，期间隐藏徽章并以灰色显示姓名。
      </p>
    </div>

    <!-- 操作栏 -->
    <div class="action-bar">
      <div class="filter-bar">
        <el-input
          v-model="query.userId"
          placeholder="用户 ID"
          clearable
          style="width: 140px"
          @keyup.enter="onSearch"
        />
        <el-input
          v-model="query.problemId"
          placeholder="题目 ID"
          clearable
          style="width: 140px"
          @keyup.enter="onSearch"
        />
        <el-select v-model="query.status" style="width: 120px" @change="onSearch">
          <el-option label="全部状态" value="all" />
          <el-option label="生效中" value="active" />
          <el-option label="已过期" value="expired" />
          <el-option label="已撤销" value="revoked" />
        </el-select>
        <el-select v-model="query.source" style="width: 120px" @change="onSearch">
          <el-option label="全部来源" value="all" />
          <el-option label="自动检测" value="auto" />
          <el-option label="手动标记" value="manual" />
        </el-select>
        <el-button type="primary" :icon="Search" @click="onSearch">搜索</el-button>
        <el-button :icon="Refresh" @click="load">刷新</el-button>
      </div>
      <div class="actions-right">
        <el-button v-if="canRevoke" type="success" :icon="CircleCheck" @click="openUnmarkDialog">解除作弊标记</el-button>
        <el-button v-if="canMark" type="danger" :icon="Plus" @click="openMarkDialog">手动标记</el-button>
      </div>
    </div>

    <!-- 列表 -->
    <el-table v-loading="loading" :data="items" stripe>
      <el-table-column prop="id" label="ID" width="70" />
      <!-- @vue-generic {AntiAiViolationVO} -->
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag v-if="row.revoked" type="info" size="small">已撤销</el-tag>
          <el-tag v-else-if="isCheaterExpired(row)" type="info" size="small">已过期</el-tag>
          <el-tag v-else type="danger" size="small">生效中</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="来源" width="90">
        <template #default="{ row }">
          <el-tag v-if="row.source === 'manual'" type="warning" size="small">手动</el-tag>
          <el-tag v-else size="small">自动</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="级别" width="80">
        <template #default="{ row }">
          <el-tag v-if="(row.escalationLevel ?? 1) >= 4" type="danger" size="small">L{{ row.escalationLevel }}</el-tag>
          <el-tag v-else-if="(row.escalationLevel ?? 1) === 3" type="danger" size="small" effect="light">L3</el-tag>
          <el-tag v-else-if="(row.escalationLevel ?? 1) === 2" type="warning" size="small">L2</el-tag>
          <el-tag v-else type="info" size="small">L1</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="createdAt" label="时间" width="170">
        <template #default="{ row }">
          {{ formatDateTime(row.createdAt) }}
        </template>
      </el-table-column>
      <el-table-column label="用户" width="160">
        <template #default="{ row }">
          <div class="user-cell">
            <span class="uname"><UserName :user-id="row.userId" :name="row.username || '#' + row.userId" hide-badges /></span>
            <span v-if="row.realname" class="rname"><UserName :user-id="row.userId" :name="row.realname" plain /></span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="题目" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <RLink v-if="row.problemPid" :to="`/problems/${encodeURIComponent(row.problemPid)}`" class="admin-object-link" target="_blank">
            {{ row.problemTitle || row.problemPid }}
          </RLink>
          <span v-else>{{ row.problemTitle || '—' }}</span>
          <div v-if="row.recordId && permissions.can('record.view.staff')">
            <RLink :to="`/records/${row.recordId}`" class="admin-object-link" target="_blank">查看提交</RLink>
          </div>
          <div v-if="row.contestId">
            <RLink :to="`/contests/${row.contestId}`" class="admin-object-link" target="_blank">{{ row.contestTitle || '查看比赛' }}</RLink>
          </div>
        </template>
      </el-table-column>
      <el-table-column prop="matchedVar" label="命中变量" width="160" show-overflow-tooltip>
        <template #default="{ row }">
          <code v-if="row.matchedVar" class="matched-var">{{ row.matchedVar }}</code>
          <span v-else class="muted">-</span>
        </template>
      </el-table-column>
      <el-table-column prop="actionTaken" label="执行处罚" min-width="200" show-overflow-tooltip />
      <!-- @vue-generic {AntiAiViolationVO} -->
      <el-table-column label="代码片段" width="200">
        <template #default="{ row }">
          <div v-if="row.codeSnippet" class="code-cell">
            <pre class="code-snippet">{{ row.codeSnippet }}</pre>
            <el-button
              link
              type="primary"
              size="small"
              :icon="View"
              @click.stop="viewCode(row)"
            >
              查看代码片段
            </el-button>
          </div>
          <span v-else class="muted">-</span>
        </template>
      </el-table-column>
      <el-table-column label="撤销信息" width="180" v-if="query.status === 'revoked' || query.status === 'all'">
        <template #default="{ row }">
          <div v-if="row.revoked" class="revoke-info">
            <div class="revoke-by"><UserName :user-id="row.revokedBy" :name="row.revokedByUsername || '管理员 #' + row.revokedBy" plain /></div>
            <div class="revoke-time">{{ formatDateTime(row.revokedAt!) }}</div>
            <div v-if="row.revokeReason" class="revoke-reason" :title="row.revokeReason">
              {{ row.revokeReason }}
            </div>
          </div>
          <span v-else class="muted">-</span>
        </template>
      </el-table-column>
      <!-- @vue-generic {AntiAiViolationVO} -->
      <el-table-column v-if="canRevoke" label="操作" width="190" fixed="right">
        <template #default="{ row }">
          <template v-if="!row.revoked && !isCheaterExpired(row)">
            <el-button
              type="warning"
              link
              size="small"
              :icon="Close"
              @click="handleRevoke(row)"
            >
              撤销处罚
            </el-button>
            <el-button
              type="success"
              link
              size="small"
              :icon="CircleCheck"
              @click="handleUnmarkUser(row.userId)"
            >
              解除标记
            </el-button>
          </template>
          <el-button
            v-else-if="row.revoked && restorableActions.has(row.actionTaken ?? '')"
            type="primary"
            link
            size="small"
            :icon="RefreshLeft"
            @click="handleRestore(row)"
          >
            恢复处罚
          </el-button>
          <el-button
            v-else-if="!row.revoked"
            type="danger"
            link
            size="small"
            :icon="Plus"
            @click="handleRemark(row)"
          >
            重新标记
          </el-button>
          <span v-else class="muted">已撤销</span>
        </template>
      </el-table-column>
    </el-table>

    <!-- 分页 -->
    <div class="pagination-bar">
      <el-pagination
        v-model:current-page="query.page"
        v-model:page-size="query.size"
        :total="total"
        :page-sizes="[20, 50, 100]"
        layout="total, sizes, prev, pager, next, jumper"
        background
        @size-change="handleSizeChange"
        @current-change="handlePageChange"
      />
    </div>

    <!-- 解除作弊标记弹框 -->
    <el-dialog v-model="unmarkDialogVisible" title="解除作弊者标记" width="460px">
      <el-form label-width="90px">
        <el-form-item label="用户 ID">
          <el-input v-model="unmarkForm.userId" placeholder="请输入要解除标记的用户 ID" clearable />
        </el-form-item>
      </el-form>
      <div class="dialog-hint">
        解除后将：移除作弊者标记（名字不再变灰）、撤销该用户全部未撤销的违规处罚、
        恢复被扣的行为分与角色。
      </div>
      <template #footer>
        <el-button @click="unmarkDialogVisible = false">取消</el-button>
        <el-button type="success" @click="submitUnmark">确认解除</el-button>
      </template>
    </el-dialog>

    <!-- 手动标记弹框 -->
    <el-dialog v-model="markDialogVisible" title="手动标记作弊者" width="480px">
      <el-form label-width="100px">
        <el-form-item label="用户 ID">
          <el-input v-model="markForm.userId" placeholder="请输入用户 ID" />
        </el-form-item>
        <el-form-item label="标记原因">
          <ReasonPresets :presets="moderationReasons.antiAiMark" @select="markForm.reason = $event" />
          <el-input
            v-model="markForm.reason"
            type="textarea"
            :rows="3"
            placeholder="请输入标记原因（可选）"
            maxlength="500"
            show-word-limit
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="markDialogVisible = false">取消</el-button>
        <el-button type="danger" @click="submitMark">确认标记</el-button>
      </template>
    </el-dialog>

    <!-- 代码详情弹框 -->
    <el-dialog v-model="codeDialogVisible" title="代码片段" width="680px">
      <div v-if="currentVar" class="code-var-hint">
        命中变量：<code class="matched-var">{{ currentVar }}</code>
      </div>
      <pre class="code-full">{{ currentCode }}</pre>
    </el-dialog>
  </div>
</template>

<style scoped>
.anti-ai-page {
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

.actions-right {
  display: flex;
  gap: 8px;
}

.user-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.user-cell.clickable {
  cursor: pointer;
}

.user-cell.clickable:hover .uname {
  color: var(--el-color-primary);
}

.uname {
  font-weight: 500;
}

.rname {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.prob-pid {
  color: var(--oj-text-muted);
  font-family: var(--oj-mono-font);
  font-size: 13px;
  margin-right: 4px;
}

.matched-var {
  background-color: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
  padding: 1px 6px;
  border-radius: 3px;
  font-size: 12px;
  font-family: var(--oj-mono-font);
}

.code-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.code-snippet {
  margin: 0;
  padding: 6px 8px;
  background-color: var(--oj-bg-soft);
  border-radius: 3px;
  font-family: var(--oj-mono-font);
  font-size: 12px;
  line-height: 1.4;
  white-space: pre-wrap;
  word-break: break-all;
  color: var(--oj-text);
  max-height: 48px;
  overflow: hidden;
}

.code-full {
  margin: 0;
  padding: 12px;
  background-color: var(--oj-bg-soft);
  border-radius: 6px;
  font-family: var(--oj-mono-font);
  font-size: 13px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-all;
  color: var(--oj-text);
  max-height: 400px;
  overflow: auto;
}

.code-var-hint {
  margin-bottom: 10px;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.revoke-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 12px;
}

.revoke-by {
  font-weight: 500;
  color: var(--oj-text);
}

.revoke-time {
  color: var(--oj-text-muted);
  font-size: 11px;
}

.revoke-reason {
  color: var(--oj-text-muted);
  font-size: 11px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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

.dialog-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.7;
  background: var(--el-fill-color-lighter);
  padding: 10px 12px;
  border-radius: 6px;
  margin-top: 4px;
}
</style>
