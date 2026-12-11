<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { adminAdjustCoin, batchAdjustCoin } from '@/api/shop'
import { searchUsers } from '@/api/message'
import type { BatchAdjustResultVO, UserSearchVO } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { useDialogDraft } from '@/composables/useDialogDraft'

/**
 * 哇点发放 / 扣除弹窗（商品管理页入口）。
 *
 * - 单人：`POST /api/admin/coin/adjust`（权限点 coin.adjust，管理员）
 * - 批量：`POST /api/admin/coin/batch`（权限点 coin.batch，教师起）
 *
 * 批量文本格式以后端 `CoinService.batchAdjust` 为准：
 * 每行 `用户名,金额,说明`，逗号（半角/全角）或 tab 分隔；金额 0 跳过。
 */

const userStore = useUserStore()

const canAdjust = computed(() => userStore.can('coin.adjust'))
const canBatch = computed(() => userStore.can('coin.batch'))

const visible = ref(false)
const activeTab = ref<'single' | 'batch'>('single')

// ---------------------------------------------------------------------------
// 单人发放 / 扣除
// ---------------------------------------------------------------------------

const singleForm = reactive({
  userId: null as number | null,
  amount: 1 as number,
  reason: '',
  /** 是否计入「累计获得」：关掉表示补发/补偿/退款 */
  countTotal: true,
})
const userOptions = ref<UserSearchVO[]>([])
const userSearching = ref(false)
const singleSubmitting = ref(false)

function userLabel(u: UserSearchVO): string {
  return u.realname ? `${u.username}（${u.realname}）` : u.username
}

async function searchUsersRemote(keyword: string) {
  const kw = keyword.trim()
  if (!kw) {
    userOptions.value = []
    return
  }
  userSearching.value = true
  try {
    userOptions.value = await searchUsers(kw)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    userSearching.value = false
  }
}

function resetSingle() {
  singleForm.userId = null
  singleForm.amount = 1
  singleForm.reason = ''
  userOptions.value = []
}

async function submitSingle() {
  if (singleForm.userId == null) {
    ElMessage.warning('请选择用户')
    return
  }
  const amount = Math.trunc(singleForm.amount)
  if (!amount) {
    ElMessage.warning('金额不能为 0（正数=发放，负数=扣除）')
    return
  }
  singleSubmitting.value = true
  try {
    const res = await adminAdjustCoin({
      userId: singleForm.userId,
      amount,
      reason: singleForm.reason.trim() || undefined,
      countTotal: singleForm.countTotal,
    })
    const verb = amount > 0 ? '发放' : '扣除'
    ElMessage.success(`${verb}成功，该用户当前余额 ${res.balance}`)
    clearSingleDraft()
    resetSingle()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    singleSubmitting.value = false
  }
}

// ---------------------------------------------------------------------------
// 批量发放 / 扣除
// ---------------------------------------------------------------------------

const batchText = ref('')
const batchResult = ref<BatchAdjustResultVO | null>(null)
const batchSubmitting = ref(false)
/** 批量：是否计入「累计获得」（关掉表示补发/补偿/退款） */
const batchCountTotal = ref(true)

// 草稿：单人表单 + 批量文本，各存一份
const { clearDraft: clearSingleDraft } = useDialogDraft({
  visible,
  form: singleForm,
  key: 'coingrant-single',
  debounceMs: 500,
})
const batchForm = reactive({ text: '' })
const { clearDraft: clearBatchDraft } = useDialogDraft({
  visible,
  form: batchForm,
  key: 'coingrant-batch',
  debounceMs: 500,
  onRestored: (d) => { batchText.value = d.text },
})
// 同步 batchText 到 batchForm 以便草稿监听
watch(batchText, (v) => { batchForm.text = v })

const batchOkCount = computed(() => batchResult.value?.records?.length ?? 0)
const batchFailCount = computed(() => batchResult.value?.messages?.length ?? 0)

async function submitBatch() {
  const text = batchText.value.trim()
  if (!text) {
    ElMessage.warning('请填写批量文本')
    return
  }
  batchSubmitting.value = true
  try {
    const res = await batchAdjustCoin({ coins: batchText.value, draft: false, countTotal: batchCountTotal.value })
    batchResult.value = res
    const ok = res.records?.length ?? 0
    const fail = res.messages?.length ?? 0
    if (fail === 0) {
      ElMessage.success(`批量完成：成功 ${ok} 条`)
      batchText.value = ''
      clearBatchDraft()
    } else {
      ElMessage.warning(`批量完成：成功 ${ok} 条，${fail} 条存在问题`)
    }
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    batchSubmitting.value = false
  }
}

// ---------------------------------------------------------------------------
// 打开 / 重置
// ---------------------------------------------------------------------------

function handleCancel() {
  clearSingleDraft()
  clearBatchDraft()
  visible.value = false
}

/** 由父组件调用：打开弹窗，按权限选择默认 Tab 并重置表单。 */
function open() {
  resetSingle()
  batchText.value = ''
  batchForm.text = ''
  batchResult.value = null
  if (canAdjust.value) {
    activeTab.value = 'single'
  } else if (canBatch.value) {
    activeTab.value = 'batch'
  }
  visible.value = true
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="哇点发放 / 扣除" width="640px" destroy-on-close>
    <el-tabs v-model="activeTab">
      <!-- 单人 -->
      <el-tab-pane v-if="canAdjust" label="单人发放 / 扣除" name="single">
        <el-form label-width="96px" @submit.prevent>
          <el-form-item label="用户" required>
            <el-select
              v-model="singleForm.userId"
              class="w-full"
              filterable
              remote
              clearable
              reserve-keyword
              :remote-method="searchUsersRemote"
              :loading="userSearching"
              placeholder="输入用户名 / 真实姓名搜索"
              value-key="id"
            >
              <el-option
                v-for="u in userOptions"
                :key="u.id"
                :label="userLabel(u)"
                :value="u.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="金额" required>
            <el-input-number v-model="singleForm.amount" :step="1" :precision="0" class="w-full" />
            <div class="field-hint">正数 = 发放，负数 = 扣除；不能为 0</div>
          </el-form-item>
          <el-form-item label="理由">
            <el-input
              v-model="singleForm.reason"
              placeholder="可选，留空默认为「管理员调整」"
              maxlength="100"
              show-word-limit
            />
          </el-form-item>
          <el-form-item label="计入累计">
            <el-switch v-model="singleForm.countTotal" :disabled="singleForm.amount < 0" />
            <div class="field-hint">
              开（默认）：正常发币，计入「累计获得」；
              关：补发 / 补偿 / 退款，余额照加但不抬高累计获得
            </div>
          </el-form-item>
        </el-form>
        <div class="dialog-footer">
          <el-button @click="handleCancel">取消</el-button>
          <el-button type="primary" :loading="singleSubmitting" @click="submitSingle">
            提交
          </el-button>
        </div>
      </el-tab-pane>

      <!-- 批量 -->
      <el-tab-pane v-if="canBatch" label="批量发放 / 扣除" name="batch">
        <el-input
          v-model="batchText"
          type="textarea"
          :rows="6"
          placeholder="每行一个用户，格式：用户名,金额,说明&#10;例：&#10;alice,10,初赛奖励&#10;bob,-5,违规扣款&#10;（金额正数=发放，负数=扣除，0 会被跳过；说明可省略）"
        />
        <div class="field-hint">
          每行「用户名,金额,说明」，逗号或 tab 分隔；金额 0 跳过。
        </div>
        <el-form-item label="计入累计" style="margin-top: 12px">
          <el-switch v-model="batchCountTotal" />
          <div class="field-hint">
            开（默认）：正常发币，计入「累计获得」；
            关：补发 / 补偿 / 退款，余额照加但不抬高累计获得
          </div>
        </el-form-item>
        <div class="dialog-footer">
          <el-button @click="handleCancel">取消</el-button>
          <el-button type="primary" :loading="batchSubmitting" @click="submitBatch">
            提交
          </el-button>
        </div>

        <template v-if="batchResult">
          <el-divider />
          <p class="result-summary">
            成功 <b class="oj-num">{{ batchOkCount }}</b> 条，问题
            <b class="oj-num">{{ batchFailCount }}</b> 条
          </p>
          <el-table
            v-if="batchOkCount > 0"
            :data="batchResult.records"
            size="small"
            max-height="240"
          >
            <el-table-column prop="username" label="用户名" min-width="120">
          <template #default="{ row }"><UserName :user-id="row.userId ?? row.id" :name="row.username" fallback="—" plain /></template>
        </el-table-column>
            <el-table-column label="金额" width="90" align="right">
              <template #default="{ row }">
                <span class="oj-num" :class="row.amount > 0 ? 'amt-in' : 'amt-out'">
                  {{ row.amount > 0 ? `+${row.amount}` : row.amount }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="reason" label="说明" min-width="140" />
          </el-table>
          <ul v-if="batchFailCount > 0" class="fail-list">
            <li v-for="(msg, i) in batchResult.messages" :key="i">{{ msg }}</li>
          </ul>
        </template>
      </el-tab-pane>
    </el-tabs>
  </el-dialog>
</template>

<style scoped>
.w-full {
  width: 100%;
}

.field-hint {
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.5;
  margin-top: 2px;
}

.dialog-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 8px;
}

.result-summary {
  margin: 0 0 8px;
  color: var(--oj-text-secondary);
}

.amt-in {
  color: var(--oj-success, #67c23a);
}

.amt-out {
  color: var(--oj-danger);
}

.fail-list {
  margin: 8px 0 0;
  padding-left: 18px;
  font-size: 13px;
  color: var(--oj-danger);
  line-height: 1.7;
}
</style>
