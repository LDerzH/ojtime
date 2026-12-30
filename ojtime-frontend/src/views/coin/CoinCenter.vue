<script setup lang="ts">
import ListPager from '@/components/ListPager.vue'
import UserName from '@/components/UserName.vue'
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Star, Trophy, Present, UserFilled } from '@element-plus/icons-vue'
import { getCoinMe, listCoinTransactions, giftCoin, getCoinOverview, listUserCoinTransactions, adjustCoin } from '@/api/coin'
import type { CoinMeVO, CoinTransactionVO, CoinOverviewRow } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useFeaturesStore } from '@/stores/features'
import { useUserStore } from '@/stores/user'
import { useListQuery } from '@/composables/useListQuery'

const route = useRoute()
const userStore = useUserStore()

const me = ref<CoinMeVO>({
  balance: 0,
  total: 0,
  todayCheckedIn: false,
  continuous: 0,
  giftEnabled: false,
})

const transactions = ref<CoinTransactionVO[]>([])
const totalTx = ref(0)
const loadingTx = ref(false)

const featuresStore = useFeaturesStore()

const giftDialogVisible = ref(false)
const gifting = ref(false)
const giftForm = reactive({
  toUsername: '',
  amount: 1,
  message: '',
})

const { state: txState, pageSizes, fitPage } = useListQuery({
  pageSizes: [10, 20, 50],
  defaults: { page: 1, size: 20 },
})

async function loadMe() {
  try {
    me.value = await getCoinMe()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

let loadSequence = 0
async function loadTransactions() {
  const request = ++loadSequence
  loadingTx.value = true
  try {
    const data = await listCoinTransactions({ page: txState.page, size: txState.size })
    if (request !== loadSequence || !fitPage(data.total)) return
    transactions.value = data.items
    totalTx.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    if (request === loadSequence) loadingTx.value = false
  }
}

async function handleGift() {
  const username = giftForm.toUsername.trim()
  if (!username) {
    ElMessage.warning('请填写接收人用户名')
    return
  }
  if (!giftForm.amount || giftForm.amount <= 0) {
    ElMessage.warning('赠送金额必须为正数')
    return
  }
  gifting.value = true
  try {
    const res = await giftCoin({
      toUsername: username,
      amount: giftForm.amount,
      message: giftForm.message || undefined,
    })
    ElMessage.success(`赠送成功，你的余额 ${res.fromBalance} 哇点`)
    giftDialogVisible.value = false
    giftForm.toUsername = ''
    giftForm.amount = 1
    giftForm.message = ''
    await Promise.all([loadMe(), loadTransactions()])
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    gifting.value = false
  }
}

/** 流水的业务标签（related_type → 中文） */
function typeText(t: CoinTransactionVO): string {
  switch (t.relatedType) {
    case 'PROBLEM':
      return '做题奖励'
    case 'CHECKIN':
      return '每日签到'
    case 'GOODS':
      return '商城兑换'
    case 'ADJUST':
      return '管理员调整'
    case 'GIFT':
      return '哇点互赠'
    default:
      return t.relatedType || '其他'
  }
}

watch(() => route.query, loadTransactions, { deep: true })

onMounted(() => {
  loadMe()
  loadTransactions()
})

// ---------------- 哇点管理（需 coin.overview） ----------------
const overviewVisible = ref(false)
const overviewLoading = ref(false)
const overviewRows = ref<CoinOverviewRow[]>([])
const overviewQuery = reactive({ page: 1, size: 20, keyword: '' })
const overviewTotal = ref(0)
const overviewSum = ref(0)
// 当前查看记录的用户（null=未选）
const recordUser = ref<CoinOverviewRow | null>(null)
const recordRows = ref<CoinTransactionVO[]>([])
const recordLoading = ref(false)

async function openOverview() {
  overviewVisible.value = true
  recordUser.value = null
  overviewQuery.page = 1
  overviewQuery.keyword = ''
  await loadOverview()
}

async function loadOverview() {
  overviewLoading.value = true
  try {
    const r = await getCoinOverview({ page: overviewQuery.page, size: overviewQuery.size, keyword: overviewQuery.keyword || undefined })
    overviewRows.value = r.items
    overviewTotal.value = r.total
    overviewSum.value = r.balanceSum
  } catch { /* 拦截器提示 */ } finally {
    overviewLoading.value = false
  }
}

async function viewRecord(row: CoinOverviewRow) {
  recordUser.value = row
  recordLoading.value = true
  try {
    const r = await listUserCoinTransactions(row.id, { page: 1, size: 50 })
    recordRows.value = r.items
  } catch { /* 拦截器提示 */ } finally {
    recordLoading.value = false
  }
}

// 增减哇点
const adjustVisible = ref(false)
const adjustSaving = ref(false)
const adjustForm = reactive({ userId: 0, username: '', amount: 10, reason: '' })

function openAdjust(row: CoinOverviewRow) {
  adjustForm.userId = row.id
  adjustForm.username = row.realname || row.username
  adjustForm.amount = 10
  adjustForm.reason = ''
  adjustVisible.value = true
}

async function doAdjust() {
  if (!adjustForm.amount) { ElMessage.warning('请输入非 0 数量'); return }
  adjustSaving.value = true
  try {
    const r = await adjustCoin({ userId: adjustForm.userId, amount: adjustForm.amount, reason: adjustForm.reason || undefined })
    ElMessage.success(`已调整，现余额 ${r.balance}`)
    adjustVisible.value = false
    await loadOverview()
    if (recordUser.value && recordUser.value.id === adjustForm.userId) await viewRecord(recordUser.value)
  } catch { /* 拦截器提示 */ } finally {
    adjustSaving.value = false
  }
}
</script>

<template>
  <div class="coin-center">
    <div class="page-head">
      <div class="page-head-left">
        <div class="oj-eyebrow">coin.center</div>
        <h1 class="page-title">哇点中心</h1>
      </div>
      <div class="page-head-right">
        <el-button v-if="userStore.can('coin.overview')" :icon="UserFilled" @click="openOverview">
          哇点管理
        </el-button>
        <router-link v-if="featuresStore.shopEnabled" to="/shop" class="shop-entry">
          <el-button type="primary" plain :icon="Present">去商城兑换</el-button>
        </router-link>
      </div>
    </div>

    <!-- 余额大数字卡 -->
    <div class="stat-grid">
      <div class="stat-card">
        <div class="stat-icon"><el-icon><Star /></el-icon></div>
        <div class="stat-body">
          <div class="stat-label">当前余额</div>
          <div class="stat-value oj-num">{{ me.balance }}</div>
          <div class="stat-unit">哇点</div>
        </div>
      </div>
      <div class="stat-card">
        <div class="stat-icon"><el-icon><Trophy /></el-icon></div>
        <div class="stat-body">
          <div class="stat-label">累计获得</div>
          <div class="stat-value oj-num">{{ me.total }}</div>
          <div class="stat-unit">哇点</div>
        </div>
      </div>
    </div>

    <!-- 赠送哇点入口 -->
    <div v-if="me.giftEnabled" class="gift-row">
      <el-button size="large" :icon="Present" @click="giftDialogVisible = true">
        赠送哇点
      </el-button>
    </div>

    <!-- 赠送哇点对话框 -->
    <el-dialog v-model="giftDialogVisible" title="赠送哇点" width="420px">
      <el-form label-width="80px">
        <el-form-item label="接收人">
          <el-input v-model="giftForm.toUsername" placeholder="对方用户名" maxlength="64" />
        </el-form-item>
        <el-form-item label="金额">
          <el-input-number v-model="giftForm.amount" :min="1" :step="1" style="width: 100%" />
        </el-form-item>
        <el-form-item label="赠言">
          <el-input v-model="giftForm.message" placeholder="可选" maxlength="100" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="giftDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="gifting" @click="handleGift">确认赠送</el-button>
      </template>
    </el-dialog>

    <!-- 交易流水 -->
    <el-card shadow="never" class="tx-card">
      <template #header>
        <span class="card-title">交易流水</span>
      </template>

      <ListPager top v-model:page="txState.page" v-model:size="txState.size" :sizes="pageSizes" :total="totalTx" />
      <el-table v-loading="loadingTx" :data="transactions" stripe>
        <!-- @vue-generic {CoinTransactionVO} -->
        <el-table-column label="类型" width="130">
          <template #default="{ row }">
            <el-tag size="small" :type="row.amount > 0 ? 'success' : 'warning'" effect="plain">
              {{ typeText(row) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="原因" min-width="240">
          <template #default="{ row }">
            <span class="reason">{{ row.reason || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="金额" width="120" align="right">
          <template #default="{ row }">
            <span class="oj-num" :class="row.amount > 0 ? 'amount-in' : 'amount-out'">
              {{ row.amount > 0 ? '+' : '' }}{{ row.amount }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="余额" width="100" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.balanceAfter }}</span>
          </template>
        </el-table-column>
        <el-table-column label="时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
      </el-table>

      <div v-if="!loadingTx && transactions.length === 0" class="empty">
        <p class="empty-title">暂无流水，快去 AC 一道题或签到吧</p>
      </div>

      <ListPager v-model:page="txState.page" v-model:size="txState.size" :sizes="pageSizes" :total="totalTx" />
    </el-card>

    <!-- 哇点管理（全员总览 + 单人记录 + 增减） -->
    <el-dialog v-model="overviewVisible" title="哇点管理" width="880px" append-to-body>
      <div class="ov-head">
        <el-input v-model="overviewQuery.keyword" placeholder="搜用户名 / 实名" clearable style="width: 220px" @keyup.enter="loadOverview" />
        <el-button @click="loadOverview">搜索</el-button>
        <span class="ov-sum">全站合计：<b class="oj-num">{{ overviewSum }}</b> 哇点</span>
      </div>
      <el-table v-loading="overviewLoading" :data="overviewRows" height="420" stripe @row-click="viewRecord">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column label="用户名" min-width="130">
          <template #default="{ row }"><UserName :user-id="row.userId" :name="row.username" plain /></template>
        </el-table-column>
        <el-table-column label="姓名" min-width="100">
          <template #default="{ row }"><UserName :user-id="row.userId" :name="row.realname || '—'" plain /></template>
        </el-table-column>
        <el-table-column label="当前哇点" width="110" align="right">
          <template #default="{ row }"><span class="oj-num">{{ row.balance }}</span></template>
        </el-table-column>
        <el-table-column label="累计获得" width="110" align="right">
          <template #default="{ row }"><span class="oj-num">{{ row.total }}</span></template>
        </el-table-column>
        <!-- @vue-generic {CoinOverviewRow} -->
        <el-table-column label="操作" width="160" align="center">
          <template #default="{ row }">
            <el-button size="small" @click.stop="viewRecord(row)">记录</el-button>
            <el-button v-if="userStore.can('coin.adjust')" size="small" type="primary" @click.stop="openAdjust(row)">增减</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager" style="margin-top:10px">
        <el-pagination
          v-model:current-page="overviewQuery.page"
          :page-size="overviewQuery.size"
          :total="overviewTotal"
          layout="total, prev, pager, next"
          @current-change="loadOverview"
        />
      </div>

      <!-- 单人记录 -->
      <div v-if="recordUser" class="ov-record">
        <div class="ov-record-title"><UserName :user-id="recordUser.id" :name="recordUser.realname || recordUser.username" plain /> 的哇点记录</div>
        <el-table v-loading="recordLoading" :data="recordRows" max-height="240" size="small">
          <el-table-column label="时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column prop="reason" label="原因" min-width="180" show-overflow-tooltip />
          <el-table-column label="金额" width="90" align="right">
            <template #default="{ row }">
              <span :style="{ color: row.amount >= 0 ? '#4a9e4b' : '#c0392b' }">{{ row.amount >= 0 ? '+' : '' }}{{ row.amount }}</span>
            </template>
          </el-table-column>
          <el-table-column label="余额" width="90" align="right">
            <template #default="{ row }">{{ row.balanceAfter }}</template>
          </el-table-column>
          <template #empty><span class="muted">暂无记录</span></template>
        </el-table>
      </div>
    </el-dialog>

    <!-- 增减哇点 -->
    <el-dialog v-model="adjustVisible" title="增减哇点" width="380px" append-to-body>
      <el-form label-width="72px">
        <el-form-item label="对象"><span><UserName :user-id="adjustForm.userId" :name="adjustForm.username" plain />（ID {{ adjustForm.userId }}）</span></el-form-item>
        <el-form-item label="数量">
          <el-input-number v-model="adjustForm.amount" :step="10" />
          <div class="adj-tip">正数=增加，负数=扣减</div>
        </el-form-item>
        <el-form-item label="原因"><el-input v-model="adjustForm.reason" placeholder="可选" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="adjustVisible = false">取消</el-button>
        <el-button type="primary" :loading="adjustSaving" @click="doAdjust">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  margin-bottom: 20px;
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.page-head-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.ov-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.ov-sum {
  margin-left: auto;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.ov-record {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px dashed var(--oj-border-dashed);
}

.ov-record-title {
  font-family: var(--oj-font-serif);
  font-weight: 700;
  font-size: 14px;
  margin-bottom: 8px;
}

.adj-tip {
  font-size: 12px;
  color: var(--oj-text-muted);
  margin-left: 10px;
}

.shop-entry {
  text-decoration: none;
}

.page-title {
  margin: 10px 0 0;
  font-size: 30px;
  font-weight: 700;
  color: var(--oj-text);
}

/* 大数字卡 */
.stat-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 16px;
  margin-bottom: 16px;
}

.stat-card {
  display: flex;
  align-items: center;
  gap: 20px;
  padding: 24px 28px;
  background-color: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 3px;
}

.stat-icon {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 56px;
  height: 56px;
  font-size: 28px;
  color: var(--oj-accent);
  background-color: var(--oj-fill-color-light, var(--el-color-primary-light-9));
  border-radius: 3px;
  flex-shrink: 0;
}

.stat-label {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.stat-value {
  font-size: 40px;
  font-weight: 700;
  color: var(--oj-text);
  line-height: 1.1;
}

.stat-unit {
  font-size: 12px;
  color: var(--oj-text-muted);
}

/* 赠送哇点入口 */
.gift-row {
  margin-bottom: 16px;
}

/* 流水 */
.card-title {
  font-weight: 600;
  color: var(--oj-text);
}

.reason {
  color: var(--oj-text-secondary);
}

.amount-in {
  color: var(--oj-success);
  font-weight: 600;
}

.amount-out {
  color: var(--oj-danger);
  font-weight: 600;
}

.empty {
  padding: 40px 0;
  text-align: center;
}

.empty-title {
  margin: 0;
  font-size: 15px;
  color: var(--oj-text-secondary);
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 640px) {
  .stat-grid {
    grid-template-columns: 1fr;
  }
}
</style>
