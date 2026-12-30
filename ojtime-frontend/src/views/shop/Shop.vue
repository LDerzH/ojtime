<script setup lang="ts">
import { useListQuery } from '@/composables/useListQuery'
import ListPager from '@/components/ListPager.vue'
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Goods, MagicStick, Refresh, Setting } from '@element-plus/icons-vue'
import { exchangeGoods, listGoods, listMyCoupons, listOrders, cancelOrder, submitCustomStyle } from '@/api/shop'
import { getCoinMe } from '@/api/coin'
import { exchangeAiCredit, getAiStatus } from '@/api/ai'
import type { CustomBadgeStyle, GoodsVO, MyCouponVO, OrderVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import { useFeaturesStore } from '@/stores/features'
import BadgeIcon from '@/components/BadgeIcon.vue'
import { BADGE_ICON_OPTIONS } from '@/utils/badgeIcons'
import RLink from '@/components/RLink.vue'

const userStore = useUserStore()
const featuresStore = useFeaturesStore()
const aiCreditAvailable = ref(false)

const goods = ref<GoodsVO[]>([])
const loading = ref(false)
const balance = ref(0)
const exchanging = ref<number | null>(null)
/** 我的可用兑换券（福利券）：goodsId → 张数 */
const coupons = ref<MyCouponVO[]>([])

/** 该商品可用的免费券张数 */
function couponCount(goodsId: number) {
  return coupons.value.filter((c) => c.goodsId === goodsId).length
}

async function loadCoupons() {
  try {
    coupons.value = await listMyCoupons()
  } catch {
    coupons.value = []
  }
}

const orders = ref<OrderVO[]>([])
const totalOrders = ref(0)
const route = useRoute()
const { state: orderQuery, pageSizes, fitPage } = useListQuery({
  pageSizes: [10, 20, 50],
  defaults: { page: 1, size: 10 },
})
watch(() => route.query, loadOrders)

async function loadGoods() {
  loading.value = true
  try {
    goods.value = await listGoods()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

async function loadBalance() {
  try {
    balance.value = (await getCoinMe()).balance
  } catch {
    // 忽略
  }
}

let loadSequence = 0
async function loadOrders() {
  const request = ++loadSequence
  try {
    const data = await listOrders({ page: orderQuery.page, size: orderQuery.size })
    if (request !== loadSequence || !fitPage(data.total)) return
    orders.value = data.items
    totalOrders.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

function stockText(g: GoodsVO): string {
  return g.stock < 0 ? '无限' : String(g.stock)
}

/** 订单状态中文映射 */
function statusText(status: string): string {
  switch (status) {
    case 'PENDING':
      return '待处理'
    case 'DONE':
      return '已处理'
    case 'CANCELLED':
      return '已取消'
    default:
      return status
  }
}

function statusTagType(status: string): 'warning' | 'success' | 'info' {
  if (status === 'PENDING') return 'warning'
  if (status === 'DONE') return 'success'
  return 'info'
}

async function handleCancel(o: OrderVO) {
  try {
    await ElMessageBox.confirm(
      `确定取消兑换「${o.goodsName}」吗？已扣除的哇点将原路退回。`,
      '取消订单',
      { confirmButtonText: '取消订单', cancelButtonText: '再想想', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await cancelOrder(o.id)
    ElMessage.success('订单已取消，哇点已退回')
    await Promise.all([loadGoods(), loadBalance(), loadOrders()])
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

async function handleExchange(g: GoodsVO) {
  const free = couponCount(g.id) > 0
  try {
    await ElMessageBox.confirm(
      free
        ? `你有一张「${g.name}」的兑换券，本次将免费兑换（不扣哇点）。确定吗？`
        : `确定用 ${g.price} 哇点兑换「${g.name}」吗？`,
      '兑换确认',
      { confirmButtonText: '兑换', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  exchanging.value = g.id
  try {
    const order = await exchangeGoods({ goodsId: g.id, quantity: 1 })
    ElMessage.success(free && order.priceCost === 0 ? `兑换成功（已使用免费兑换券），已获得「${g.name}」` : `兑换成功，已获得「${g.name}」`)
    await Promise.all([loadGoods(), loadBalance(), loadOrders(), loadCoupons()])
    // 专属定制徽章：兑换后引导填写自定义内容
    if (g.grantType === 'badge_custom') {
      openCustomDialog(order)
    }
  } catch {
    // 错误提示（余额不足/库存不足等）由 request 拦截器统一弹出
  } finally {
    exchanging.value = null
  }
}

// ---------------------------------------------------------------------------
// AI 次数兑换（哇点）
// ---------------------------------------------------------------------------
const aiExVisible = ref(false)
const aiExCount = ref(10)
const aiExchanging = ref(false)

function openAiExchange() {
  aiExCount.value = 10
  aiExVisible.value = true
}

async function doAiExchange() {
  aiExchanging.value = true
  try {
    const r = await exchangeAiCredit(aiExCount.value)
    ElMessage.success(`已兑换 ${aiExCount.value} 次，剩余额度 ${r.creditRemain} 次`)
    aiExVisible.value = false
    await loadBalance()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '兑换失败')
  } finally {
    aiExchanging.value = false
  }
}

// ---------------------------------------------------------------------------
// 专属定制徽章：填写 / 修改自定义内容（阶段60）
// ---------------------------------------------------------------------------
const customDialogVisible = ref(false)
const customSaving = ref(false)
const customOrderId = ref<number | null>(null)

const customForm = reactive({
  name: '',
  icon: 'Star',
  fontSize: 24,
  bold: false,
  bgColor: '#409EFF',
  textColor: '#ffffff',
  description: '',
})

function openCustomDialog(o: OrderVO) {
  customOrderId.value = o.id
  const s = o.customStyle
  customForm.name = s?.name ?? ''
  customForm.icon = s?.icon || 'Star'
  customForm.fontSize = s?.fontSize ?? 24
  customForm.bold = s?.bold ?? false
  customForm.bgColor = s?.bgColor || '#409EFF'
  customForm.textColor = s?.textColor || '#ffffff'
  customForm.description = s?.description ?? ''
  customDialogVisible.value = true
}

async function handleSubmitCustom() {
  if (!customForm.name.trim()) {
    ElMessage.warning('请填写徽章名称')
    return
  }
  if (customOrderId.value == null) return
  customSaving.value = true
  try {
    await submitCustomStyle(customOrderId.value, { ...customForm })
    ElMessage.success('定制内容已提交，等待审核')
    customDialogVisible.value = false
    loadOrders()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    customSaving.value = false
  }
}

/** 定制内容预览样式（背景 / 文字色 / 加粗） */
function previewStyle(s: CustomBadgeStyle): Record<string, string> {
  const out: Record<string, string> = {}
  if (s.bgColor) out.backgroundColor = s.bgColor
  if (s.textColor) out.color = s.textColor
  if (s.bold) out.fontWeight = '700'
  return out
}

/** 定制审核状态文案 / 标签色 */
function grantStatusText(s: string | null): string {
  if (s === 'APPROVED') return '已通过'
  if (s === 'REJECTED') return '已驳回'
  if (s === 'PENDING_REVIEW') return '待审核'
  return ''
}

function grantTagType(s: string | null): 'warning' | 'success' | 'danger' | 'info' {
  if (s === 'APPROVED') return 'success'
  if (s === 'REJECTED') return 'danger'
  if (s === 'PENDING_REVIEW') return 'warning'
  return 'info'
}

onMounted(() => {
  void getAiStatus().then((status) => {
    aiCreditAvailable.value = status.enabled && status.configured && userStore.can('ai.use')
  }).catch(() => { aiCreditAvailable.value = false })
  loadCoupons()
  loadGoods()
  loadBalance()
  loadOrders()
})
</script>

<template>
  <div class="shop">
    <div class="page-head">
      <div class="oj-eyebrow">shop.exchange</div>
      <div class="head-row">
        <h1 class="page-title">商城</h1>
        <RLink v-if="userStore.can('coin.manage')" to="/admin/goods" class="nav-btn">
          <el-button plain :icon="Setting">商品管理</el-button>
        </RLink>
      </div>
      <div class="balance-badge">
        我的余额 <span class="oj-num balance-num">{{ balance }}</span> 哇点
      </div>
    </div>

    <!-- 商品网格 -->
    <div v-loading="loading" class="goods-grid">
      <!-- AI 次数兑换（特殊商品，与哇点 1:1） -->
      <div v-if="featuresStore.shopEnabled && aiCreditAvailable" class="goods-card ai-credit-card">
        <div class="goods-pic goods-pic-ai">
          <el-icon><MagicStick /></el-icon>
        </div>
        <div class="goods-body">
          <div class="goods-name">AI 答疑次数</div>
          <div class="goods-desc">1 哇点 = 1 次，兑换后长期有效，与每日免费额度叠加</div>
          <div class="goods-meta">
            <span class="goods-price oj-num">1 哇点 / 次</span>
            <span class="goods-stock">当前余额 {{ balance }}</span>
          </div>
          <el-button
            type="primary"
            class="goods-btn"
            :disabled="balance <= 0"
            :icon="MagicStick"
            @click="openAiExchange"
          >
            兑换次数
          </el-button>
        </div>
      </div>

      <div v-for="g in goods" :key="g.id" class="goods-card">
        <div v-if="g.picUrl" class="goods-pic">
          <img :src="g.picUrl" :alt="g.name" />
        </div>
        <div v-else class="goods-pic goods-pic-placeholder">
          <el-icon><Goods /></el-icon>
        </div>
        <div class="goods-body">
          <div class="goods-name">{{ g.name }}</div>
          <div class="goods-desc">{{ g.description || '暂无描述' }}</div>
          <div class="goods-meta">
            <span class="goods-price oj-num" :class="{ 'price-free': couponCount(g.id) > 0 }">
              {{ couponCount(g.id) > 0 ? '免费' : `${g.price} 哇点` }}
            </span>
            <span class="goods-stock" :class="{ 'stock-empty': g.stock === 0 }">
              库存 {{ stockText(g) }}
            </span>
          </div>
          <div v-if="couponCount(g.id) > 0" class="coupon-tip">
            🎟 你有 {{ couponCount(g.id) }} 张兑换券，可免费兑换一次
          </div>
          <el-button
            type="primary"
            class="goods-btn"
            :disabled="g.stock === 0 || (couponCount(g.id) === 0 && balance < g.price)"
            :loading="exchanging === g.id"
            :icon="Refresh"
            @click="handleExchange(g)"
          >
            {{ g.stock === 0 ? '已售罄' : couponCount(g.id) > 0 ? '免费兑换' : balance < g.price ? '余额不足' : '兑换' }}
          </el-button>
        </div>
      </div>
    </div>

    <div v-if="!loading && goods.length === 0" class="empty">
      <p class="empty-title">暂无上架商品，敬请期待</p>
    </div>

    <!-- 我的兑换记录 -->
    <el-card shadow="never" class="orders-card">
      <template #header>
        <span class="card-title">我的兑换记录</span>
      </template>
      <ListPager top v-model:page="orderQuery.page" v-model:size="orderQuery.size" :sizes="pageSizes" :total="totalOrders" />
      <el-table :data="orders" stripe>
        <el-table-column label="商品" min-width="180">
          <template #default="{ row }">{{ row.goodsName }}</template>
        </el-table-column>
        <!-- @vue-generic {OrderVO} -->
        <el-table-column label="定制 / 发放" min-width="220">
          <template #default="{ row }">
            <template v-if="row.grantType === 'badge_custom'">
              <div v-if="row.customStyle" class="custom-mini">
                <BadgeIcon
                  :name="row.customStyle.icon"
                  :size="16"
                  :bg-color="row.customStyle.bgColor"
                  :text-color="row.customStyle.textColor"
                  :font-size="row.customStyle.fontSize"
                  :bold="row.customStyle.bold"
                />
                <span class="custom-mini-name" :style="previewStyle(row.customStyle)">
                  {{ row.customStyle.name }}
                </span>
                <el-tag v-if="row.status !== 'CANCELLED'" size="small" :type="grantTagType(row.grantStatus)" effect="plain">
                  {{ grantStatusText(row.grantStatus) }}
                </el-tag>
              </div>
              <el-button
                v-if="row.status === 'PENDING'"
                size="small"
                text
                type="primary"
                @click="openCustomDialog(row)"
              >
                {{ row.customStyle ? '修改定制内容' : '填写定制内容' }}
              </el-button>
              <div v-if="row.rejectReason" class="reject-hint">驳回理由：{{ row.rejectReason }}</div>
            </template>
            <el-tag v-else-if="row.grantType === 'badge_auto'" size="small" type="success" effect="plain">
              已自动发放
            </el-tag>
            <span v-else class="muted-text">—</span>
          </template>
        </el-table-column>
        <el-table-column label="数量" width="90" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.quantity }}</span>
          </template>
        </el-table-column>
        <el-table-column label="实付" width="110" align="right">
          <template #default="{ row }">
            <span class="oj-num amount-out">{{ row.priceCost }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)" effect="plain">
              {{ statusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <!-- @vue-generic {OrderVO} -->
        <el-table-column label="操作" width="110" align="center">
          <template #default="{ row }">
            <el-button
              v-if="row.status === 'PENDING'"
              size="small"
              type="danger"
              plain
              @click="handleCancel(row)"
            >
              取消订单
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="orders.length === 0" class="empty">
        <p class="empty-title">暂无兑换记录</p>
      </div>

      <ListPager v-model:page="orderQuery.page" v-model:size="orderQuery.size" :sizes="pageSizes" :total="totalOrders" />
    </el-card>

    <!-- 专属定制徽章：填写 / 修改自定义内容 -->
    <!-- AI 次数兑换 -->
    <el-dialog v-model="aiExVisible" title="兑换 AI 答疑次数" width="400px" append-to-body>
      <div class="ai-ex-body">
        <p class="ai-ex-tip">1 哇点 = 1 次，兑换后<b>长期有效</b>，与每日免费额度叠加。</p>
        <div class="ai-ex-row">
          <span class="ai-ex-label">兑换次数</span>
          <el-input-number v-model="aiExCount" :min="1" :max="1000" />
        </div>
        <div class="ai-ex-row">
          <span class="ai-ex-label">消耗哇点</span>
          <span class="ai-ex-cost oj-num">{{ aiExCount }} 哇点</span>
        </div>
        <div class="ai-ex-row">
          <span class="ai-ex-label">当前余额</span>
          <span class="oj-num">{{ balance }} 哇点</span>
        </div>
      </div>
      <template #footer>
        <el-button @click="aiExVisible = false">取消</el-button>
        <el-button type="primary" :loading="aiExchanging" @click="doAiExchange">确认兑换</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="customDialogVisible" title="定制你的专属徽章" width="560px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="名称" required>
          <el-input v-model="customForm.name" placeholder="如「代码之神」" maxlength="32" show-word-limit />
        </el-form-item>
        <el-form-item label="图标">
          <el-select v-model="customForm.icon" filterable class="w-full">
            <el-option v-for="ic in BADGE_ICON_OPTIONS" :key="ic" :label="ic" :value="ic">
              <span class="icon-option">
                <BadgeIcon :name="ic" :size="16" />
                <span>{{ ic }}</span>
              </span>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="字号">
          <el-slider v-model="customForm.fontSize" :min="10" :max="48" :step="1" show-input />
        </el-form-item>
        <el-form-item label="加粗">
          <el-switch v-model="customForm.bold" />
        </el-form-item>
        <el-form-item label="背景色">
          <el-color-picker v-model="customForm.bgColor" />
        </el-form-item>
        <el-form-item label="文字颜色">
          <el-color-picker v-model="customForm.textColor" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="customForm.description" type="textarea" :rows="2" placeholder="可选" maxlength="255" />
        </el-form-item>
        <el-form-item label="实时预览">
          <div class="custom-preview-box">
            <span class="custom-preview-chip" :style="previewStyle(customForm)">
              <BadgeIcon
                :name="customForm.icon"
                :size="18"
                :text-color="customForm.textColor"
                :bold="customForm.bold"
              />
              <span class="custom-preview-name" :style="{ fontSize: (customForm.fontSize || 24) + 'px' }">
                {{ customForm.name || '徽章名称' }}
              </span>
            </span>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="customDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="customSaving" @click="handleSubmitCustom">提交审核</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  margin-bottom: 20px;
}

.head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.nav-btn {
  display: inline-flex;
  text-decoration: none;
}
.nav-btn :deep(.el-button) {
  margin: 0;
}

.page-title {
  margin: 10px 0 0;
  font-size: 30px;
  font-weight: 700;
  color: var(--oj-text);
}

.balance-badge {
  margin-top: 10px;
  font-size: 14px;
  color: var(--oj-text-secondary);
}

.balance-num {
  font-size: 18px;
  font-weight: 700;
  color: var(--oj-accent);
}

.goods-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 16px;
  margin-bottom: 20px;
  min-height: 60px;
}

.goods-card {
  display: flex;
  flex-direction: column;
  background-color: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  overflow: hidden;
  transition: box-shadow 0.15s;
}

.goods-card:hover {
  box-shadow: var(--el-box-shadow-light);
}

.goods-pic {
  height: 140px;
  background-color: var(--oj-fill-color-light, var(--el-fill-color-light));
  overflow: hidden;
}

.goods-pic img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.goods-pic-placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 44px;
  color: var(--oj-text-muted);
}

/* AI 次数兑换（特殊商品卡） */
.goods-pic-ai {
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 48px;
  color: #fff;
  background: linear-gradient(135deg, #c0392b, #e0603c);
}

.ai-credit-card {
  border-color: rgba(192, 57, 43, 0.4);
}

/* 兑换弹窗 */
.ai-ex-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.ai-ex-tip {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--oj-text-muted);
}
.ai-ex-row {
  display: flex;
  align-items: center;
  gap: 12px;
}
.ai-ex-label {
  flex-shrink: 0;
  width: 72px;
  font-size: 14px;
  color: var(--oj-text-muted);
}
.ai-ex-cost {
  font-size: 15px;
  font-weight: 700;
  color: var(--oj-accent);
}

.goods-body {
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex: 1;
}

.goods-name {
  font-size: 16px;
  font-weight: 600;
  color: var(--oj-text);
}

.goods-desc {
  font-size: 13px;
  color: var(--oj-text-secondary);
  min-height: 36px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.goods-meta {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.goods-price {
  font-size: 16px;
  font-weight: 700;
  color: var(--oj-accent);
}

/* 持券免费：价格改为绿色「免费」 */
.goods-price.price-free {
  color: #16a34a;
}

/* 券提示条 */
.coupon-tip {
  margin: 6px 0 2px;
  padding: 4px 8px;
  border-radius: 6px;
  background: rgba(22, 163, 74, 0.1);
  color: #15803d;
  font-size: 12px;
  line-height: 1.5;
}

.goods-stock {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.stock-empty {
  color: var(--oj-danger);
}

.goods-btn {
  width: 100%;
  margin-top: 4px;
}

.orders-card {
  margin-top: 4px;
}

.card-title {
  font-weight: 600;
  color: var(--oj-text);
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


/* ---- 定制徽章相关（阶段60） ---- */
.custom-mini {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 4px;
}

.custom-mini-name {
  display: inline-block;
  padding: 0 6px;
  border-radius: 4px;
  border: 1px solid var(--oj-border);
  font-size: 12px;
  line-height: 1.6;
}

.reject-hint {
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-danger);
}

.muted-text {
  color: var(--oj-text-muted);
}

.icon-option {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.custom-preview-box {
  display: flex;
  align-items: center;
  min-height: 48px;
  padding: 8px 12px;
  border: 1px dashed var(--oj-border);
  border-radius: 4px;
  background-color: var(--el-fill-color-light);
}

.custom-preview-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 12px;
  border-radius: 6px;
  line-height: 1.4;
}

.custom-preview-name {
  line-height: 1.2;
}

.w-full {
  width: 100%;
}
</style>
