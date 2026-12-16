<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  getShopClassCatalog, listShopClassCatalogs, saveShopClassCatalog,
  type ShopClassCatalogOption, type ShopClassCatalogSelection,
} from '@/api/shop'
import type { GoodsVO } from '@/types/api'

const props = defineProps<{ goods: GoodsVO[] }>()
const visible = ref(false)
const classes = ref<ShopClassCatalogOption[]>([])
const clazzId = ref<number>()
const selection = ref<ShopClassCatalogSelection>()
const loading = ref(false)
const saving = ref(false)
const failed = ref(false)

async function select(id: number) {
  selection.value = undefined
  failed.value = false
  loading.value = true
  try {
    const result = await getShopClassCatalog(id)
    const ids = new Set(props.goods.map(good => good.id))
    selection.value = {
      restricted: result.restricted,
      goodsIds: result.restricted ? result.goodsIds.filter(goodId => ids.has(goodId)) : [...ids],
    }
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

async function open() {
  classes.value = []
  clazzId.value = undefined
  selection.value = undefined
  visible.value = true
  failed.value = false
  loading.value = true
  try {
    classes.value = await listShopClassCatalogs()
    if (classes.value.length === 1) {
      const id = classes.value[0]!.id
      clazzId.value = id
      await select(id)
    }
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

async function save() {
  const id = clazzId.value
  if (!selection.value || id == null || saving.value) return
  saving.value = true
  try {
    await saveShopClassCatalog(id, selection.value)
    visible.value = false
    ElMessage.success('班级商品范围已保存')
  } catch {
    // 请求拦截器显示错误。
  } finally {
    saving.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="班级商品范围" width="min(540px, calc(100vw - 24px))"
    :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving">
    <div v-loading="loading" class="catalog-body">
      <el-alert v-if="failed" title="无法加载商品范围" type="warning" :closable="false">
        <el-button text @click="clazzId == null ? open() : select(clazzId)">重试</el-button>
      </el-alert>
      <p v-else-if="!loading && !classes.length" class="hint">没有可配置的教学班。</p>
      <el-form v-if="classes.length" label-position="top">
        <el-form-item label="教学班">
          <el-select v-model="clazzId" aria-label="教学班" placeholder="选择教学班" filterable
            :disabled="loading || saving" @change="select">
            <el-option v-for="item in classes" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
        <template v-if="selection">
          <el-form-item label="学生可兑换的商品">
            <el-radio-group v-model="selection.restricted" :disabled="saving">
              <el-radio :value="false">全部上架商品</el-radio>
              <el-radio :value="true">仅限所选商品</el-radio>
            </el-radio-group>
          </el-form-item>
          <template v-if="selection.restricted">
            <el-checkbox-group v-model="selection.goodsIds" class="catalog-list" :disabled="saving">
              <el-checkbox v-for="item in goods" :key="item.id" :value="item.id">
                {{ item.name }}<span v-if="!item.isPublished" class="hint">（未上架）</span>
              </el-checkbox>
            </el-checkbox-group>
            <p v-if="!selection.goodsIds.length" class="hint">当前未选商品，保存后本班学生无法兑换任何商品。</p>
          </template>
          <p class="hint">学生同时在多个设置了商品范围的班级时，只能兑换这些班级都允许的商品。</p>
        </template>
      </el-form>
    </div>
    <template #footer>
      <el-button :disabled="saving" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="!selection || loading" @click="save">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.catalog-body { min-height: 48px; }
.catalog-list { display: grid; gap: 2px; max-height: 260px; overflow: auto; }
.catalog-list :deep(.el-checkbox) { min-width: 0; height: auto; margin: 0; padding: 4px 2px; white-space: normal; }
.hint { color: var(--el-text-color-secondary); font-size: 13px; }
</style>
