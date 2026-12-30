<script setup lang="ts">
import ListPager from '@/components/ListPager.vue'
import UserName from '@/components/UserName.vue'
import { onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRoute, useRouter } from 'vue-router'
import { Search, Refresh, Setting, Plus } from '@element-plus/icons-vue'
import { deleteTraining, listTraining } from '@/api/training'
import type { TrainingListItemVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { TRAINING_VISIBILITY_META, trainingVisibilityOf } from '@/utils/trainingVisibility'
import { useUserStore } from '@/stores/user'
import TrainingEditDialog from '@/components/admin/TrainingEditDialog.vue'
import RLink from '@/components/RLink.vue'
import { useListQuery } from '@/composables/useListQuery'
import { canWriteScoped } from '@/utils/perm'

defineOptions({ name: 'TrainingList' })


const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const loading = ref(false)
const items = ref<TrainingListItemVO[]>([])
const total = ref(0)

const { state, reset: resetQuery, pageSizes, fitPage } = useListQuery({
  pageSizes: [10, 20, 50],
  defaults: { page: 1, size: 20, kw: '' },
  debounceKeys: ['kw'],
})

let loadSequence = 0
async function load() {
  const request = ++loadSequence
  loading.value = true
  try {
    const data = await listTraining({
      page: state.page,
      size: state.size,
      keyword: state.kw || undefined,
    })
    if (request !== loadSequence || !fitPage(data.total)) return
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    if (request === loadSequence) loading.value = false
  }
}

function handleSearch() {
  state.page = 1
  load()
}

function handleReset() {
  resetQuery()
}

function goDetail(row: TrainingListItemVO) {
  router.push(`/training/${row.id}`)
}

// ---------------------------------------------------------------------------
// 新建题单 dialog（就地弹窗，复用题单管理页组件）
// ---------------------------------------------------------------------------

const editDialogRef = ref<InstanceType<typeof TrainingEditDialog> | null>(null)

const TRAINING_WRITE = { own: 'training.edit.own', any: 'training.edit.any', school: 'training.edit.school' }
/** 该题单是否可写（本校区任意（校级可跨校区）/ 本人是 owner）——复刻后端 assertCanWrite */
function owns(row: TrainingListItemVO) {
  if (!userStore.isLoggedIn) return false
  return canWriteScoped(
    userStore.permissions,
    row.ownerId,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    row.campusId,
    TRAINING_WRITE,
  )
}
/** 可删除：可写 且（本人是 owner 或持 training.delete）——复刻后端 delete 规则 */
function canRemoveRow(row: TrainingListItemVO) {
  return owns(row) && (userStore.can('training.delete') || row.ownerId === userStore.userInfo?.id)
}

async function removeOwn(row: TrainingListItemVO) {
  try {
    await ElMessageBox.confirm(`确定删除题单「${row.title}」？`, '删除题单', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
    await deleteTraining(row.id)
    ElMessage.success('题单已删除')
    await load()
  } catch {
    // 取消或请求失败，错误由请求层提示。
  }
}

function openCreate() {
  editDialogRef.value?.openCreate()
}

watch(() => route.query, load, { deep: true })

onMounted(load)
</script>

<template>
  <div class="training-list">
    <div class="page-head">
      <div class="oj-eyebrow">training.list</div>
      <div class="head-row">
        <h1 class="page-title">题单</h1>
        <div class="head-actions">
          <el-button
            v-if="userStore.isLoggedIn"
            type="primary"
            :icon="Plus"
            @click="openCreate"
          >
            创建题单
          </el-button>
          <RLink v-if="userStore.can('training.create')" to="/admin/training" class="nav-btn">
            <el-button plain :icon="Setting">题单管理</el-button>
          </RLink>
        </div>
      </div>
    </div>

    <el-card shadow="never">
      <div class="filter-bar">
        <el-input
          v-model="state.kw"
          placeholder="搜索题单标题"
          clearable
          class="filter-keyword"
          @keyup.enter="handleSearch"
        />
        <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
        <el-button :icon="Refresh" @click="handleReset">重置</el-button>
      </div>

      <ListPager top v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="total" />
      <el-table v-loading="loading" :data="items" stripe @row-click="goDetail">
        <el-table-column label="标题" min-width="240">
          <template #default="{ row }">
            <RLink :to="`/training/${row.id}`" stop>
              {{ row.title }}
            </RLink>
          </template>
        </el-table-column>
        <el-table-column prop="description" label="描述" min-width="220">
          <template #default="{ row }">
            <span class="desc">{{ row.description || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="可见范围" width="110" align="center">
          <template #default="{ row }">
            <el-tag
              size="small"
              :type="TRAINING_VISIBILITY_META[trainingVisibilityOf(row)].type"
              effect="plain"
            >
              {{ TRAINING_VISIBILITY_META[trainingVisibilityOf(row)].label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="problemCount" label="题数" width="90" align="right" class-name="oj-num" />
        <el-table-column prop="ownerUsername" label="创建者" width="130">
          <template #default="{ row }"><UserName :user-id="row.ownerId" :name="row.ownerUsername" fallback="—" plain /></template>
        </el-table-column>
        <el-table-column label="创建时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <!-- @vue-generic {TrainingListItemVO} -->
        <el-table-column v-if="items.some(owns)" label="操作" width="126">
          <template #default="{ row }">
            <template v-if="owns(row)">
              <el-button link type="primary" @click.stop="editDialogRef?.openEdit(row.id)">编辑</el-button>
              <el-button v-if="canRemoveRow(row)" link type="danger" @click.stop="removeOwn(row)">删除</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>

      <ListPager v-model:page="state.page" v-model:size="state.size" :sizes="pageSizes" :total="total" />
    </el-card>

    <!-- 就地创建题单（复用题单管理页弹窗） -->
    <TrainingEditDialog ref="editDialogRef" @saved="load" />
  </div>
</template>

<style scoped>
.filter-bar {
  display: flex;
  gap: 8px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}

.filter-keyword {
  width: 260px;
}

.desc {
  color: var(--oj-text-secondary);
}

.page-head {
  margin-bottom: 20px;
}

.head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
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


:deep(.el-table__row) {
  cursor: pointer;
}
</style>
