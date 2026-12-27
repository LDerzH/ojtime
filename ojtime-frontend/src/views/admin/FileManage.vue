<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Link, Refresh, Search } from '@element-plus/icons-vue'
import { adminDeleteFile, adminListFileRefs, adminListFiles } from '@/api/file'
import { formatDateTime } from '@/utils/format'
import type { FileObjectAdminVO, FileRefVO } from '@/types/api'
import RLink from '@/components/RLink.vue'
import { useListQuery } from '@/composables/useListQuery'

/**
 * 管理端「图床文件」列表（135 + 137，权限点 file.manage）。
 *
 * - 列表：`GET /api/admin/files?page&size&scope&unreferenced`（排除已软删）。
 * - 引用次数：137 由后端**实时反查**内容表算出（不再依赖 file_object.ref_count 旧列）。
 * - 「查看出处」：`GET /api/admin/files/{id}/refs`（实时反查，点击可直达内容）。
 * - 「未被引用」筛选：只看孤儿图，方便清理。
 * - 软删：`DELETE /api/admin/files/{id}`（不物理删，旧 URL 仍可访问，防线上裂图）。
 */
const route = useRoute()
const loading = ref(false)
const items = ref<FileObjectAdminVO[]>([])
const total = ref(0)

const { state, reset: resetQuery } = useListQuery({
  defaults: {
    page: 1,
    size: 20,
    scope: '' as string,
    /** '' 全部 / 'orphan' 仅未被引用 / 'referenced' 仅被引用 */
    ref: '' as '' | 'orphan' | 'referenced',
  },
})

/** 常见用途候选（也允许手输自定义 scope 过滤） */
const SCOPE_OPTIONS = [
  { label: '通用 common（讨论/公告/题面贴图）', value: 'common' },
  { label: '头像 avatar', value: 'avatar' },
  { label: '横幅 banner', value: 'banner' },
  { label: '站点 Logo logo', value: 'logo' },
]

/** 引用类型 → 中文标签 */
const REF_TYPE_LABEL: Record<string, string> = {
  DISCUSSION: '讨论',
  ANNOUNCEMENT: '公告',
  SOLUTION: '题解',
  PROBLEM: '题目',
  AVATAR: '头像',
  BANNER: '横幅',
  PM: '私信',
  SETTING: '系统设置',
}

const refThreshold = () => {
  if (state.ref === 'orphan') return true
  if (state.ref === 'referenced') return false
  return undefined
}

async function load() {
  loading.value = true
  try {
    const data = await adminListFiles({
      page: state.page,
      size: state.size,
      scope: state.scope || undefined,
      unreferenced: refThreshold(),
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

// ---------------- 查看出处 ----------------

const refDialogVisible = ref(false)
const refLoading = ref(false)
const refTarget = ref<FileObjectAdminVO | null>(null)
const refs = ref<FileRefVO[]>([])

async function openRefs(row: FileObjectAdminVO) {
  refTarget.value = row
  refs.value = []
  refDialogVisible.value = true
  refLoading.value = true
  try {
    refs.value = await adminListFileRefs(row.id)
  } catch {
    refs.value = []
  } finally {
    refLoading.value = false
  }
}

async function handleDelete(row: FileObjectAdminVO) {
  try {
    await ElMessageBox.confirm(
      `确定软删文件 #${row.id} 吗？（不会物理删除，已引用的图片仍可访问）`,
      '提示',
      { confirmButtonText: '软删', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await adminDeleteFile(row.id)
    ElMessage.success('已软删')
    load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

/** 字节 → 人类可读 */
function formatSize(bytes: number | null | undefined): string {
  if (bytes == null) return '—'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

function dimText(row: FileObjectAdminVO): string {
  return row.width && row.height ? `${row.width} × ${row.height}` : '—'
}

watch(() => route.query, load, { deep: true })

onMounted(load)
</script>

<template>
  <div class="file-manage">
    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span class="card-title">图床文件</span>
          <span class="card-desc">
            讨论区 / 公告 / 题面里贴的图片（135）。软删不会物理删除，已引用的图片仍可访问；
            点「查看出处」可看到这张图被哪些内容引用。
          </span>
        </div>
      </template>

      <div class="toolbar">
        <el-select
          v-model="state.scope"
          placeholder="全部用途"
          clearable
          filterable
          allow-create
          class="scope-select"
          @change="handleSearch"
        >
          <el-option
            v-for="o in SCOPE_OPTIONS"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
        <el-select
          v-model="state.ref"
          placeholder="引用情况（全部）"
          clearable
          class="ref-select"
          @change="handleSearch"
        >
          <el-option label="未被引用（孤儿图）" value="orphan" />
          <el-option label="已被引用" value="referenced" />
        </el-select>
        <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
        <el-button :icon="Refresh" @click="handleReset">重置</el-button>
      </div>

      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column label="ID" width="80">
          <template #default="{ row }">
            <span class="oj-num">{{ row.id }}</span>
          </template>
        </el-table-column>
        <el-table-column label="预览" width="120">
          <template #default="{ row }">
            <el-image
              v-if="row.mime && row.mime.startsWith('image/')"
              :src="row.url"
              :preview-src-list="[row.url]"
              preview-teleported
              fit="cover"
              class="thumb"
            />
            <span v-else class="cell-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="大小" width="110" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ formatSize(row.sizeBytes) }}</span>
          </template>
        </el-table-column>
        <!-- @vue-generic {FileObjectAdminVO} -->
        <el-table-column label="尺寸" width="120">
          <template #default="{ row }">
            <span class="oj-num">{{ dimText(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="上传者" width="100">
          <template #default="{ row }">
            <span v-if="row.ownerId != null" class="oj-num">#{{ row.ownerId }}</span>
            <span v-else class="cell-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="用途" width="110" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.scope" size="small" effect="plain">{{ row.scope }}</el-tag>
            <span v-else class="cell-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="引用次数" width="100" align="center">
          <template #default="{ row }">
            <el-tag
              v-if="(row.refCount ?? 0) > 0"
              size="small"
              type="success"
              effect="plain"
            >{{ row.refCount }}</el-tag>
            <el-tag v-else size="small" type="info" effect="plain">未被引用</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="上传时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <!-- @vue-generic {FileObjectAdminVO} -->
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }">
            <el-button size="small" :icon="Link" @click="openRefs(row)">查看出处</el-button>
            <el-button size="small" type="danger" :icon="Delete" @click="handleDelete(row)">
              软删
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="state.page"
          v-model:page-size="state.size"
          :total="total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="load"
          @size-change="handleSearch"
        />
      </div>
    </el-card>

    <!-- 查看出处弹窗 -->
    <el-dialog v-model="refDialogVisible" title="被引用于" width="680px">
      <div v-if="refTarget" class="ref-head">
        文件 <span class="oj-num">#{{ refTarget.id }}</span>
        <span class="ref-head-sep">·</span>
        <span class="ref-url">{{ refTarget.url }}</span>
      </div>
      <el-table v-loading="refLoading" :data="refs" size="small" max-height="420">
        <el-table-column label="类型" width="90">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ REF_TYPE_LABEL[row.type] || row.type }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="标题 / 名称" min-width="220">
          <template #default="{ row }">
            <UserName v-if="row.type === 'AVATAR'" :user-id="row.id" :name="row.title" plain />
            <span v-else>{{ row.title || '（无标题）' }}</span>
            <el-tag v-if="row.via" size="small" type="warning" effect="plain" class="via-tag">
              {{ row.via }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="作者" width="120">
          <template #default="{ row }">
            <span v-if="row.authorName"><UserName :user-id="row.authorId" :name="row.authorName" plain /></span>
            <span v-else class="cell-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="" width="90" fixed="right">
          <template #default="{ row }">
            <RLink v-if="row.url" :to="row.url" class="ref-link">前往</RLink>
          </template>
        </el-table-column>
        <template #empty>
          <div class="ref-empty">这张图还没有被任何内容引用（孤儿图，可安全清理）。</div>
        </template>
      </el-table>
      <template #footer>
        <el-button @click="refDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.ref-link {
  color: var(--el-color-primary);
  font-size: 13px;
}
.ref-link:hover {
  text-decoration: underline;
}

.card-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
  flex-wrap: wrap;
}

.card-title {
  font-family: var(--oj-font-serif);
  font-size: 20px;
  font-weight: 700;
  color: var(--oj-text);
}

.card-desc {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.scope-select {
  width: 240px;
}

.ref-select {
  width: 190px;
}

.thumb {
  display: block;
  width: 72px;
  height: 48px;
  border: 1px solid var(--oj-border);
  border-radius: 2px;
  background-color: var(--oj-card-bg);
}

.cell-muted {
  color: var(--oj-text-muted);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

.ref-head {
  margin-bottom: 10px;
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.ref-head-sep {
  margin: 0 6px;
  color: var(--oj-text-muted);
}

.ref-url {
  font-family: var(--oj-font-mono);
  color: var(--oj-text-muted);
}

.via-tag {
  margin-left: 6px;
}

.ref-empty {
  padding: 18px 0;
  color: var(--oj-text-muted);
}
</style>
