<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import RLink from '@/components/RLink.vue'
import { onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Delete,
  Edit,
  Plus,
  Refresh,
  Search,
} from '@element-plus/icons-vue'
import {
  deleteTraining,
  listTraining,
} from '@/api/training'
import type { TrainingListItemVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import { TRAINING_VISIBILITY_META, trainingVisibilityOf } from '@/utils/trainingVisibility'
import { canWriteScoped } from '@/utils/perm'
import TrainingEditDialog from '@/components/admin/TrainingEditDialog.vue'
import { useListQuery } from '@/composables/useListQuery'

const route = useRoute()
const userStore = useUserStore()

// 行操作按钮显隐（复刻后端 assertCanWrite：任意 / 自己的）
const canCreateRow = () => userStore.can('training.create')
const TRAINING_WRITE = { own: 'training.edit.own', any: 'training.edit.any', school: 'training.edit.school' }
const canEditRow = (row: TrainingListItemVO) =>
  canWriteScoped(
    userStore.permissions,
    row.ownerId,
    userStore.userInfo?.id,
    userStore.userInfo?.campusId,
    row.campusId,
    TRAINING_WRITE,
  )
const canDeleteRow = (row: TrainingListItemVO) =>
  canEditRow(row) &&
  (userStore.can('training.delete') || row.ownerId === userStore.userInfo?.id)

const loading = ref(false)
const items = ref<TrainingListItemVO[]>([])
const total = ref(0)

const { state, reset: resetQuery } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
    kw: '',
  },
  debounceKeys: ['kw'],
})

async function load() {
  loading.value = true
  try {
    const data = await listTraining({
      page: state.page,
      size: state.size,
      keyword: state.kw || undefined,
    })
    items.value = data.items
    total.value = data.total
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  state.page = 1
  load()
}

function handleReset() {
  resetQuery()
}

// ---------------------------------------------------------------------------
// 新建 / 编辑 dialog（提取到 TrainingEditDialog，供本页与题单详情页复用）
// ---------------------------------------------------------------------------

const editDialogRef = ref<InstanceType<typeof TrainingEditDialog> | null>(null)

function openCreate() {
  editDialogRef.value?.openCreate()
}

function openEdit(row: TrainingListItemVO) {
  editDialogRef.value?.openEdit(row.id)
}

async function handleDelete(row: TrainingListItemVO) {
  try {
    await ElMessageBox.confirm(`确定删除题单「${row.title}」吗？`, '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteTraining(row.id)
    ElMessage.success('已删除')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

watch(() => route.query, load, { deep: true })

onMounted(() => {
  load()
  // 兼容入口：?edit=<id> 直接打开该题单编辑弹窗
  const q = route.query.edit
  if (q != null && q !== '') {
    editDialogRef.value?.openEdit(Number(q))
  }
})
</script>

<template>
  <div class="training-manage">
    <el-card shadow="never">
      <div class="toolbar">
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
        <el-button v-if="canCreateRow()" type="primary" :icon="Plus" @click="openCreate">新建题单</el-button>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="标题" min-width="200">
          <template #default="{ row }"><RLink :to="`/training/${row.id}`" class="admin-object-link" target="_blank">{{ row.title }}</RLink></template>
        </el-table-column>
        <el-table-column label="描述" min-width="220">
          <template #default="{ row }">
            <span class="desc">{{ row.description || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="范围" width="110" align="center">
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
        <el-table-column label="班级" width="130">
          <template #default="{ row }">{{ row.clazzName || '-' }}</template>
        </el-table-column>
        <el-table-column prop="problemCount" label="题数" width="80" align="right" />
        <el-table-column prop="ownerUsername" label="创建者" width="120">
          <template #default="{ row }"><UserName :user-id="row.ownerId" :name="row.ownerUsername" fallback="—" plain /></template>
        </el-table-column>
        <el-table-column label="创建时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <!-- @vue-generic {TrainingListItemVO} -->
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button v-if="canEditRow(row)" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="canDeleteRow(row)"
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

      <div class="pager">
        <el-pagination
          v-model:current-page="state.page"
          v-model:page-size="state.size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="load"
          @size-change="handleSearch"
        />
      </div>
    </el-card>

    <!-- 新建 / 编辑 dialog -->
    <TrainingEditDialog ref="editDialogRef" @saved="load" />
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 16px;
  flex-wrap: wrap;
  gap: 8px;
}

.filter-bar {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.filter-keyword {
  width: 240px;
}

.desc {
  color: #606266;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
</style>
