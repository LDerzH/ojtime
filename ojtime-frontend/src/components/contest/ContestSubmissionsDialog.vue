<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { RefreshRight } from '@element-plus/icons-vue'
import { listRecords } from '@/api/record'
import { rejudgeContest } from '@/api/contest'
import type { RecordDetailVO } from '@/types/api'
import StatusTag from '@/components/StatusTag.vue'
import RecordDetailDialog from '@/components/contest/RecordDetailDialog.vue'
import { formatDateTime, formatMemoryKb, formatTimeMs } from '@/utils/format'

/**
 * 本场比赛全部提交情况（阶段179 / 阶段180）。
 *
 * 打开时按 contestId 拉取提交列表；教师/管理员看全部，学生只看自己（后端按权限点判定）。
 * 阶段180：点击某行改为**就地弹窗**查看记录详情（不再跳转 /records/:id）；
 *          「整场重测」按钮移入本弹窗（仅 owner/admin 可见）。
 */
const props = defineProps<{
  /** 是否可整场重测（比赛创建者或管理员）；由父组件计算传入 */
  canRejudge?: boolean
}>()

const visible = ref(false)
const router = useRouter()
const loading = ref(false)
const items = ref<RecordDetailVO[]>([])
const total = ref(0)
const contestId = ref<number | null>(null)
const title = ref('')
const userId = ref<number>()
const rejudging = ref(false)

/** 记录详情弹窗引用 */
const detailRef = ref<InstanceType<typeof RecordDetailDialog> | null>(null)

let page = 1
const size = 20

async function fetchPage(reset = false) {
  if (contestId.value == null) return
  if (reset) page = 1
  loading.value = true
  try {
    const data = await listRecords({ contestId: contestId.value, userId: userId.value, page, size })
    items.value = data.items
    total.value = data.total
  } catch {
    items.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function open(id: number, name: string, studentId?: number) {
  userId.value = studentId
  items.value = []
  total.value = 0
  contestId.value = id
  title.value = name
  visible.value = true
  page = 1
  fetchPage()
}

/** 点击行 → 就地弹窗查看记录详情（阶段180） */
function showDetail(row: RecordDetailVO) {
  detailRef.value?.open(row.id)
}

/** 整场重测（二次确认；仅 owner/admin）；成功后刷新列表 */
async function handleRejudge() {
  if (contestId.value == null) return
  try {
    await ElMessageBox.confirm(
      '将把本场比赛的全部提交重新评测（重置为待判题，交评测机重新运行）。该操作可能占用较多评测资源，确定继续吗？',
      '整场重测确认',
      { confirmButtonText: '确认重测', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  rejudging.value = true
  try {
    const r = await rejudgeContest(contestId.value)
    ElMessage.success(`已提交重测：影响 ${r.affected} 条，跳过 ${r.skipped} 条（判题中）`)
    fetchPage(true)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    rejudging.value = false
  }
}

/** 点击提交人 → 跳个人主页（阶段182） */
function goUser(id: number) {
  router.push(`/user/${id}`)
}

defineExpose({ open })
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="`提交记录 · ${title}`"
    width="960px"
    append-to-body
    destroy-on-close
  >
    <el-table v-loading="loading" :data="items" stripe size="small" max-height="60vh" @row-click="showDetail">
      <el-table-column label="提交人" width="140" show-overflow-tooltip>
        <template #default="{ row }">
          <el-link
            v-if="row.userId"
            type="primary"
            :underline="false"
            class="submitter-link"
            @click.stop="goUser(row.userId)"
          ><UserName :user-id="row.userId" :name="row.realname || row.username || `#${row.userId}`" plain no-profile /></el-link>
          <span v-else class="oj-num">-</span>
        </template>
      </el-table-column>
      <el-table-column label="题目" min-width="220" show-overflow-tooltip>
        <template #default="{ row }">
          <span class="oj-num prob-pid">#{{ row.problemPid }}</span>
          <span>{{ row.problemTitle || '-' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="110">
        <template #default="{ row }"><StatusTag :status="row.status" /> <span v-if="row.canceled">已作废</span></template>
      </el-table-column>
      <el-table-column prop="score" label="得分" width="80" align="right" class-name="oj-num" />
      <el-table-column prop="language" label="语言" width="90" />
      <el-table-column label="耗时" width="100" align="right" class-name="oj-num">
        <template #default="{ row }">{{ formatTimeMs(row.timeMs) }}</template>
      </el-table-column>
      <el-table-column label="内存" width="100" align="right" class-name="oj-num">
        <template #default="{ row }">{{ formatMemoryKb(row.memoryKb) }}</template>
      </el-table-column>
      <el-table-column label="提交时间" min-width="160" class-name="oj-num">
        <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
      </el-table-column>
      <template #empty>
        <div class="empty-line">暂无提交</div>
      </template>
    </el-table>

    <div v-if="total > size" class="pager">
      <el-pagination
        :current-page="page"
        :page-size="size"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="(p: number) => { page = p; fetchPage() }"
      />
    </div>

    <template #footer>
      <div class="dlg-footer">
        <el-button
          v-if="props.canRejudge"
          type="warning"
          :icon="RefreshRight"
          :loading="rejudging"
          @click="handleRejudge"
        >
          整场重测
        </el-button>
        <el-button @click="visible = false">关闭</el-button>
      </div>
    </template>
  </el-dialog>

  <!-- 记录详情弹窗（阶段180，就地查看，不再跳转） -->
  <RecordDetailDialog ref="detailRef" />
</template>

<style scoped>
.prob-pid {
  color: var(--oj-text-muted, #909399);
  font-size: 13px;
  margin-right: 8px;
}

.submitter-link {
  font-weight: 500;
}

.pager {
  margin-top: 12px;
  display: flex;
  justify-content: flex-end;
}

.empty-line {
  padding: 24px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.dlg-footer {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
}

:deep(.el-table__row) {
  cursor: pointer;
}
</style>
