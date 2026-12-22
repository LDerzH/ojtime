<script setup lang="ts">
import UserName from '@/components/UserName.vue'
/**
 * 学生 × 知识点 单点明细抽屉（掌握表点格子打开）。
 *
 * - 数据懒拉：open(studentId, kpId) 后才请求 GET /admin/students/{sid}/kps/{kpId}
 * - 状态日志分页（默认 20/页）
 * - 持 plan.state.manage 才显示「改状态 / 登记复测失败」控件
 */
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  batchSetKpState,
  getStudentKpDetail,
  markRetestFail,
  type StudentKpDetail,
} from '@/api/adminPlan'
import {
  KP_LEVEL_OPTIONS,
  KP_LOG_REASON_LABEL,
  KP_STATE_LABEL,
  KP_STATE_OPTIONS,
  PLAN_PERMS,
} from '@/constants/plan'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import StateCell from './StateCell.vue'

const userStore = useUserStore()

const visible = ref(false)
const loading = ref(false)
const detail = ref<StudentKpDetail | null>(null)

const studentId = ref<number | null>(null)
const kpId = ref<number | null>(null)
const studentName = ref('')

const logPage = ref(1)
const logSize = 20
const savingState = ref(false)

const canManageState = () => userStore.can(PLAN_PERMS.stateManage)

async function open(sid: number, kp: number, name: string) {
  studentId.value = sid
  kpId.value = kp
  studentName.value = name
  logPage.value = 1
  detail.value = null
  visible.value = true
  await loadDetail()
}

defineExpose({ open })

async function loadDetail() {
  if (studentId.value == null || kpId.value == null) return
  loading.value = true
  try {
    detail.value = await getStudentKpDetail(studentId.value, kpId.value, logPage.value, logSize)
  } catch {
    // 拦截器统一提示
  } finally {
    loading.value = false
  }
}

async function changeLogPage(page: number) {
  logPage.value = page
  await loadDetail()
}

async function handleChangeState() {
  if (!detail.value || studentId.value == null || kpId.value == null) return
  try {
    const { value } = await ElMessageBox.prompt('选择目标状态（四态均可，教练手动调整优先于自动规则）', '修改掌握状态', {
      confirmButtonText: '保存',
      cancelButtonText: '取消',
      inputType: 'text',
      inputValue: detail.value.state.state,
      inputValidator: (v) =>
        ['unlearned', 'learning', 'retest', 'mastered'].includes(String(v)) ||
        '只能填 unlearned / learning / retest / mastered',
    })
    const { value: note } = await ElMessageBox.prompt('备注（可空，写入状态日志）', '修改掌握状态', {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      inputValue: '',
    })
    savingState.value = true
    await batchSetKpState(
      [
        {
          studentIds: [studentId.value],
          kpIds: [kpId.value],
          toState: String(value),
        },
      ],
      'manual',
      note || undefined,
    )
    ElMessage.success('状态已更新')
    logPage.value = 1
    await loadDetail()
  } catch (e) {
    if (e !== 'cancel' && e?.toString?.().includes('cancel') === false) {
      // 用户取消不提示；其余错误拦截器已弹
    }
  } finally {
    savingState.value = false
  }
}

async function handleRetestFail() {
  if (studentId.value == null || kpId.value == null) return
  try {
    await ElMessageBox.confirm(
      '确认登记复测失败？状态将从「待复测」回到「学习中」，做题计数清零（连续失败计数不变）。',
      '登记复测失败',
      { confirmButtonText: '确认登记', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  savingState.value = true
  try {
    await markRetestFail([studentId.value], [kpId.value])
    ElMessage.success('已登记复测失败')
    logPage.value = 1
    await loadDetail()
  } catch {
    // 拦截器统一提示
  } finally {
    savingState.value = false
  }
}

function reasonText(reason: string): string {
  return KP_LOG_REASON_LABEL[reason] || reason
}

function stateText(s: string | null): string {
  return s ? KP_STATE_LABEL[s as keyof typeof KP_STATE_LABEL] || s : '（初始）'
}

// 模板引用，避免未使用告警
void KP_STATE_OPTIONS
void KP_LEVEL_OPTIONS
</script>

<template>
  <el-drawer
    v-model="visible"
    size="560px"
    destroy-on-close
  >
    <template #header="{ titleId, titleClass }">
      <span :id="titleId" :class="titleClass">掌握明细 · <UserName :user-id="studentId" :name="studentName" plain /></span>
    </template>
    <div v-loading="loading" class="kp-drawer">
      <template v-if="detail">
        <el-card shadow="never" class="block">
          <template #header>
            <div class="block-head">
              <span>{{ detail.kpName }}</span>
              <StateCell :state="detail.state.state" :cell="null" size="default" />
            </div>
          </template>
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="自己做出">{{ detail.state.solved }} 题</el-descriptions-item>
            <el-descriptions-item label="其中提高题">{{ detail.state.solvedAdv }} 题</el-descriptions-item>
            <el-descriptions-item label="连续没做出">{{ detail.state.failStreak }}</el-descriptions-item>
            <el-descriptions-item label="复测到期">
              {{ detail.state.retestDueAt ? formatDateTime(detail.state.retestDueAt) : '—' }}
            </el-descriptions-item>
            <el-descriptions-item label="状态起始">
              {{ detail.state.stateSince ? formatDateTime(detail.state.stateSince) : '—' }}
            </el-descriptions-item>
            <el-descriptions-item label="数据行">
              {{ detail.state.virtual ? '合成未学行（库内无记录）' : '库内实际行' }}
            </el-descriptions-item>
          </el-descriptions>

          <div v-if="canManageState()" class="state-actions">
            <el-button size="small" type="primary" plain :loading="savingState" @click="handleChangeState">
              修改掌握状态
            </el-button>
            <el-button
              v-if="detail.state.state === 'retest'"
              size="small"
              type="warning"
              plain
              :loading="savingState"
              @click="handleRetestFail"
            >
              登记复测失败
            </el-button>
          </div>
        </el-card>

        <el-card shadow="never" class="block">
          <template #header>
            <div class="block-head">
              <span>状态变化日志</span>
              <span class="muted">共 {{ detail.logTotal }} 条</span>
            </div>
          </template>
          <el-timeline v-if="detail.logs.length">
            <el-timeline-item
              v-for="log in detail.logs"
              :key="log.id"
              :timestamp="formatDateTime(log.createdAt)"
              placement="top"
            >
              <div class="log-line">
                <el-tag size="small" effect="plain">{{ reasonText(log.reason) }}</el-tag>
                <span class="log-transition">
                  {{ stateText(log.fromState) }} → {{ stateText(log.toState) }}
                </span>
              </div>
              <div v-if="log.note" class="log-note">{{ log.note }}</div>
              <div class="log-meta">
                <span v-if="log.submissionId != null">提交 #{{ log.submissionId }}</span>
                <span v-if="log.operatorId != null">操作人 #{{ log.operatorId }}</span>
              </div>
            </el-timeline-item>
          </el-timeline>
          <el-empty v-else description="暂无状态日志" :image-size="60" />
          <div v-if="detail.logTotal > logSize" class="pager">
            <el-pagination
              :current-page="logPage"
              :page-size="logSize"
              :total="detail.logTotal"
              layout="prev, pager, next"
              small
              @current-change="changeLogPage"
            />
          </div>
        </el-card>
      </template>
    </div>
  </el-drawer>
</template>

<style scoped>
.kp-drawer {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.block + .block {
  margin-top: 14px;
}

.block-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-weight: 600;
}

.muted {
  font-size: 12px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}

.state-actions {
  margin-top: 12px;
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.log-line {
  display: flex;
  align-items: center;
  gap: 8px;
}

.log-transition {
  font-size: 13px;
}

.log-note {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.log-meta {
  margin-top: 2px;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
  display: flex;
  gap: 10px;
}

.pager {
  margin-top: 10px;
  display: flex;
  justify-content: center;
}
</style>
