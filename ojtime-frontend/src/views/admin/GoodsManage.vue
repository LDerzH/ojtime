<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Star, Delete, Edit, List, Plus } from '@element-plus/icons-vue'
import {
  adminListGoods,
  createGoods,
  deleteGoods,
  updateGoods,
} from '@/api/shop'
import { listBadges } from '@/api/badge'
import type { BadgeVO, GoodsVO } from '@/types/api'
import BadgeIcon from '@/components/BadgeIcon.vue'
import CoinGrantDialog from '@/components/admin/CoinGrantDialog.vue'
import OrderManageDialog from '@/components/admin/OrderManageDialog.vue'
import ShopClassCatalogDialog from '@/components/admin/ShopClassCatalogDialog.vue'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import { useDialogDraft } from '@/composables/useDialogDraft'

const userStore = useUserStore()

const loading = ref(false)
const goodsLoaded = ref(false)
const items = ref<GoodsVO[]>([])
const classCatalog = ref<InstanceType<typeof ShopClassCatalogDialog>>()
/** 全部徽章定义（供「指定徽章」商品选择） */
const badgeOptions = ref<BadgeVO[]>([])

/** 发放类型选项（阶段60） */
const GRANT_TYPE_OPTIONS = [
  { value: 'none', label: '普通（人工发放）' },
  { value: 'badge_auto', label: '指定徽章（兑换即发）' },
  { value: 'badge_custom', label: '专属定制（需审核）' },
]

function grantTypeLabel(t: string): string {
  return GRANT_TYPE_OPTIONS.find((o) => o.value === t)?.label ?? t
}

function badgeName(key: string | null): string {
  if (!key) return ''
  return badgeOptions.value.find((b) => b.key === key)?.name ?? key
}

async function load() {
  loading.value = true
  try {
    items.value = await adminListGoods()
    goodsLoaded.value = true
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

async function loadBadges() {
  try {
    badgeOptions.value = await listBadges()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

// ---------------------------------------------------------------------------
// 新建 / 编辑 dialog
// ---------------------------------------------------------------------------

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  name: '',
  description: '',
  price: 10,
  stock: -1,
  picUrl: '',
  isPublished: true,
  grantType: 'none',
  badgeKey: '' as string,
})

const rules: FormRules = {
  name: [{ required: true, message: '请填写商品名称', trigger: 'blur' }],
  price: [{ required: true, message: '请填写价格', trigger: 'blur' }],
}

// 草稿：区分创建/编辑模式
const draftKey = computed(() =>
  dialogMode.value === 'create' ? 'goods-create' : `goods-edit-${editingId.value ?? 'new'}`,
)
const { clearDraft } = useDialogDraft({
  visible: dialogVisible,
  form,
  key: draftKey,
  debounceMs: 600,
})

function resetForm() {
  form.name = ''
  form.description = ''
  form.price = 10
  form.stock = -1
  form.picUrl = ''
  form.isPublished = true
  form.grantType = 'none'
  form.badgeKey = ''
  formRef.value?.clearValidate()
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  resetForm()
  dialogVisible.value = true
}

function openEdit(row: GoodsVO) {
  dialogMode.value = 'edit'
  editingId.value = row.id
  resetForm()
  form.name = row.name
  form.description = row.description ?? ''
  form.price = row.price ?? 1
  form.stock = row.stock ?? -1
  form.picUrl = row.picUrl ?? ''
  form.isPublished = row.isPublished
  form.grantType = row.grantType || 'none'
  form.badgeKey = row.badgeKey ?? ''
  dialogVisible.value = true
}

function handleCancel() {
  clearDraft()
  dialogVisible.value = false
}

async function handleSave() {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  saving.value = true
  try {
    const payload = {
      name: form.name,
      description: form.description,
      price: form.price,
      stock: form.stock,
      picUrl: form.picUrl,
      isPublished: form.isPublished,
      grantType: form.grantType,
      badgeKey: form.grantType === 'badge_auto' ? form.badgeKey : null,
    }
    if (dialogMode.value === 'create') {
      await createGoods(payload)
      ElMessage.success('商品已创建')
    } else if (editingId.value != null) {
      await updateGoods(editingId.value, payload)
      ElMessage.success('商品已保存')
    }
    dialogVisible.value = false
    clearDraft()
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

async function handleDelete(row: GoodsVO) {
  try {
    await ElMessageBox.confirm(`确定删除商品「${row.name}」吗？`, '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteGoods(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

function stockText(stock: number): string {
  return stock < 0 ? '无限' : String(stock)
}

// ---------------------------------------------------------------------------
// 哇点发放弹窗（独立权限点：coin.batch 或 coin.adjust）
// ---------------------------------------------------------------------------

const coinGrantRef = ref<InstanceType<typeof CoinGrantDialog>>()

function openCoinGrant() {
  coinGrantRef.value?.open()
}

// ---------------------------------------------------------------------------
// 订单管理弹窗（权限点：coin.manage）
// ---------------------------------------------------------------------------

const route = useRoute()
const orderManageRef = ref<InstanceType<typeof OrderManageDialog>>()

function openOrderManage() {
  orderManageRef.value?.open()
}

watch(() => [route.query.orders, orderManageRef.value], () => {
  if (route.query.orders === '1' && userStore.can('coin.manage')) openOrderManage()
}, { flush: 'post' })

onMounted(() => {
  load()
  loadBadges()
})
</script>

<template>
  <div class="goods-manage">
    <el-card shadow="never">
      <div class="toolbar">
        <span class="toolbar-hint">库存填 -1 表示无限；价格单位为哇点。</span>
        <div class="toolbar-actions">
          <el-button
            v-if="userStore.can('coin.batch') || userStore.can('coin.adjust')"
            :icon="Star"
            @click="openCoinGrant"
          >
            哇点发放
          </el-button>
          <el-button :disabled="loading || !goodsLoaded" @click="classCatalog?.open()">班级商品范围</el-button>
          <el-button v-if="userStore.can('coin.manage')" :icon="List" @click="openOrderManage">
            订单管理
          </el-button>
          <el-button v-if="userStore.can('coin.manage')" type="primary" :icon="Plus" @click="openCreate">新建商品</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="名称" min-width="200">
          <template #default="{ row }">{{ row.name }}</template>
        </el-table-column>
        <el-table-column label="价格" width="100" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.price }}</span>
          </template>
        </el-table-column>
        <el-table-column label="库存" width="100" align="right">
          <template #default="{ row }">
            <span class="oj-num" :class="{ 'stock-empty': row.stock === 0 }">
              {{ stockText(row.stock) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.isPublished ? 'success' : 'info'" effect="plain">
              {{ row.isPublished ? '已上架' : '已下架' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="发放" min-width="150" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ grantTypeLabel(row.grantType) }}</el-tag>
            <span v-if="row.grantType === 'badge_auto' && row.badgeKey" class="grant-badge">
              {{ badgeName(row.badgeKey) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
        </el-table-column>
        <!-- @vue-generic {GoodsVO} -->
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button v-if="userStore.can('coin.manage')" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="userStore.can('coin.manage')"
              size="small"
              type="danger"
              :icon="Delete"
              @click="handleDelete(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 哇点发放 / 扣除 dialog -->
    <CoinGrantDialog ref="coinGrantRef" />

    <!-- 订单管理 dialog（发放 / 撤销发放） -->
    <OrderManageDialog ref="orderManageRef" />
    <ShopClassCatalogDialog ref="classCatalog" :goods="items" />

    <!-- 新建 / 编辑 dialog -->
    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新建商品' : '编辑商品'"
      width="560px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="商品名称" maxlength="100" show-word-limit />
        </el-form-item>
        <el-form-item label="描述">
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="3"
            placeholder="商品描述（可选）"
          />
        </el-form-item>
        <el-form-item label="价格" prop="price">
          <el-input-number v-model="form.price" :min="1" :step="1" class="w-full" />
        </el-form-item>
        <el-form-item label="库存">
          <el-input-number v-model="form.stock" :min="-1" :step="1" class="w-full" />
          <div class="field-hint">-1 表示无限库存</div>
        </el-form-item>
        <el-form-item label="图片 URL">
          <el-input v-model="form.picUrl" placeholder="https://...（可选）" />
        </el-form-item>
        <el-form-item label="上架">
          <el-switch v-model="form.isPublished" active-text="上架" inactive-text="下架" />
        </el-form-item>
        <el-form-item label="发放类型">
          <el-select v-model="form.grantType" class="w-full">
            <el-option v-for="o in GRANT_TYPE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="form.grantType === 'badge_auto'" label="关联徽章">
          <el-select v-model="form.badgeKey" filterable placeholder="选择兑换后自动发放的徽章" class="w-full">
            <el-option v-for="b in badgeOptions" :key="b.key" :label="b.name" :value="b.key">
              <span class="icon-option">
                <BadgeIcon :name="b.icon" :size="16" :bg-color="b.bgColor" :text-color="b.textColor" :font-size="b.fontSize" :bold="b.bold" />
                <span>{{ b.name }}</span>
              </span>
            </el-option>
          </el-select>
          <div class="field-hint">学生兑换后立即发放该徽章（无需人工审核）</div>
        </el-form-item>
        <el-form-item v-else-if="form.grantType === 'badge_custom'" label="说明">
          <div class="field-hint">学生兑换后需填写自定义内容，由教师 / 管理员审核后生成专属徽章。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handleCancel">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  flex-wrap: wrap;
  gap: 8px;
}

.toolbar-hint {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.toolbar-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.stock-empty {
  color: var(--oj-danger);
}

.grant-badge {
  margin-left: 6px;
  font-size: 12px;
  color: var(--oj-text-secondary);
}

.icon-option {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.field-hint {
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.5;
}

.w-full {
  width: 100%;
}
</style>
