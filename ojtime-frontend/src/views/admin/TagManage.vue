<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Delete, Download, Edit, Plus, Refresh, Search, Upload, UploadFilled } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { useDialogDraft } from '@/composables/useDialogDraft'
import {
  addTagAlias,
  attachProblemTags,
  createTag,
  deleteTag,
  detachProblemTag,
  exportTags,
  importTags,
  listTagProblems,
  listTags,
  removeTagAlias,
  searchTags,
  updateTag,
  type AdminTagHit,
  type AdminTagNode,
  type TagDimension,
  type TaggedProblem,
} from '@/api/tagAdmin'

/**
 * 标签管理（老师 / 管理员）。
 *
 * 树形浏览四维度标签 + 增删改 + 别名 + 挂题 + 搜索 + 导入导出。
 * 写操作需 `problem.tag.manage`（管理员）；教师只读。
 * 规则：同维度 name 唯一；别名全局唯一且不与任何 name 重复；题目只挂叶子；删除仅限叶子且无引用。
 */

const userStore = useUserStore()
const canManage = computed(() => userStore.can('problem.tag.manage'))

const DIMS: { key: TagDimension; label: string }[] = [
  { key: 'knowledge', label: '知识点' },
  { key: 'source', label: '来源' },
  { key: 'type', label: '题型' },
  { key: 'year', label: '年份' },
]
const activeDim = ref<TagDimension>('knowledge')

const treeLoading = ref(false)
const treeData = ref<AdminTagNode[]>([])
const flatData = ref<AdminTagNode[]>([])
const selected = ref<AdminTagNode | null>(null)

const keyword = ref('')
const searching = ref(false)
const hits = ref<AdminTagHit[]>([])

function treeFilter(value: unknown, data: Record<string, unknown>) {
  if (typeof value !== 'string' || !value) return true
  return (typeof data.name === 'string' && data.name.includes(value))
    || (Array.isArray(data.aliases) && data.aliases.some(a => typeof a === 'string' && a.includes(value)))
}

async function loadTree(keepSelected = false) {
  treeLoading.value = true
  try {
    const [tree, flat] = await Promise.all([
      listTags({ dimension: activeDim.value, tree: true }),
      listTags({ dimension: activeDim.value, tree: false }),
    ])
    treeData.value = tree
    flatData.value = flat
    if (keepSelected && selected.value) {
      selected.value = flat.find((t) => t.id === selected.value!.id) ?? null
    }
  } catch {
    /* 拦截器已提示 */
  } finally {
    treeLoading.value = false
  }
}

function switchDim() {
  selected.value = null
  hits.value = []
  keyword.value = ''
  loadTree()
}

// --------------------------------------------------------------------------
// 选中标签详情
// --------------------------------------------------------------------------

const problems = ref<TaggedProblem[]>([])
const problemsLoading = ref(false)

async function pick(node: AdminTagNode) {
  selected.value = node
  await loadProblems()
}

async function loadProblems() {
  if (!selected.value) {
    problems.value = []
    return
  }
  problemsLoading.value = true
  try {
    problems.value = await listTagProblems(selected.value.id)
  } catch {
    problems.value = []
  } finally {
    problemsLoading.value = false
  }
}

function levelText(level: number | null): string {
  if (level === 1) return '入门级·CSP-J'
  if (level === 2) return '提高级·CSP-S'
  if (level === 3) return 'NOI级'
  return ''
}

function dimText(d?: string): string {
  return DIMS.find((x) => x.key === d)?.label ?? (d ?? '')
}

// --------------------------------------------------------------------------
// 新增 / 编辑
// --------------------------------------------------------------------------

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const dialogSubmitting = ref(false)
const formRef = ref<FormInstance>()
const form = reactive({
  id: 0,
  name: '',
  dimension: 'knowledge' as string,
  parentId: null as number | null,
  sortOrder: null as number | null,
  level: null as number | null,
  aliases: [] as string[],
})
const aliasInput = ref('')

const rules: FormRules = {
  name: [{ required: true, message: '请输入标签名', trigger: 'blur' }],
}

// 草稿：区分创建/编辑模式（编辑按标签 id）
const draftKey = computed(() =>
  dialogMode.value === 'create' ? 'tag-create' : `tag-edit-${form.id || 'new'}`,
)
const { clearDraft: clearTagDraft } = useDialogDraft({
  visible: dialogVisible,
  form,
  key: draftKey,
  debounceMs: 600,
})

/** 编辑时父节点选择树（排除自身及其后代，避免环）。 */
const parentTree = computed(() => {
  const exclude = dialogMode.value === 'edit' ? form.id : -1
  const strip = (nodes: AdminTagNode[]): AdminTagNode[] =>
    nodes
      .filter((n) => n.id !== exclude)
      .map((n) => ({ ...n, children: strip(n.children) }))
  return strip(treeData.value)
})

function handleDialogCancel() {
  clearTagDraft()
  dialogVisible.value = false
}

function openCreate(parent: AdminTagNode | null) {
  dialogMode.value = 'create'
  Object.assign(form, {
    id: 0,
    name: '',
    dimension: activeDim.value,
    parentId: parent ? parent.id : null,
    sortOrder: null,
    level: null,
    aliases: [],
  })
  aliasInput.value = ''
  dialogVisible.value = true
}

function openEdit(node: AdminTagNode) {
  dialogMode.value = 'edit'
  Object.assign(form, {
    id: node.id,
    name: node.name,
    dimension: node.dimension,
    parentId: node.parentId,
    sortOrder: node.sortOrder,
    level: node.level,
    aliases: [...node.aliases],
  })
  aliasInput.value = ''
  dialogVisible.value = true
}

function addFormAlias() {
  const a = aliasInput.value.trim()
  if (!a) return
  if (form.aliases.includes(a)) {
    ElMessage.warning('该别名已在列表中')
    return
  }
  form.aliases.push(a)
  aliasInput.value = ''
}

function removeFormAlias(a: string) {
  form.aliases = form.aliases.filter((x) => x !== a)
}

async function submitDialog() {
  if (!formRef.value) return
  const ok = await formRef.value.validate().catch(() => false)
  if (!ok) return
  dialogSubmitting.value = true
  try {
    if (dialogMode.value === 'create') {
      const vo = await createTag({
        name: form.name.trim(),
        dimension: form.dimension,
        parentId: form.parentId,
        sortOrder: form.sortOrder,
        level: form.level,
        aliases: form.aliases,
      })
      ElMessage.success(`已新建标签「${vo.name}」`)
    } else {
      const vo = await updateTag(form.id, {
        name: form.name.trim(),
        parentId: form.parentId,
        sortOrder: form.sortOrder,
        level: form.level,
        aliases: form.aliases,
      })
      ElMessage.success(`已更新标签「${vo.name}」`)
    }
    dialogVisible.value = false
    clearTagDraft()
    await loadTree(true)
  } catch (e) {
    ElMessage.error(errMsg(e))
  } finally {
    dialogSubmitting.value = false
  }
}

async function doDelete(node: AdminTagNode) {
  try {
    await ElMessageBox.confirm(
      `确认删除标签「${node.name}」？仅叶子且无题目/训练引用时允许删除。`,
      '删除标签',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteTag(node.id)
    ElMessage.success('已删除')
    if (selected.value?.id === node.id) selected.value = null
    await loadTree()
  } catch (e) {
    ElMessage.error(errMsg(e))
  }
}

// --------------------------------------------------------------------------
// 别名（详情面板）
// --------------------------------------------------------------------------

const newAlias = ref('')

async function doAddAlias() {
  if (!selected.value) return
  const a = newAlias.value.trim()
  if (!a) {
    ElMessage.warning('请输入别名')
    return
  }
  try {
    await addTagAlias(selected.value.id, a)
    ElMessage.success(`已新增别名「${a}」`)
    newAlias.value = ''
    await loadTree(true)
  } catch (e) {
    ElMessage.error(errMsg(e))
  }
}

async function doRemoveAlias(a: string) {
  if (!selected.value) return
  try {
    await removeTagAlias(selected.value.id, a)
    ElMessage.success('已删除别名')
    await loadTree(true)
  } catch (e) {
    ElMessage.error(errMsg(e))
  }
}

// --------------------------------------------------------------------------
// 挂题（详情面板）
// --------------------------------------------------------------------------

const attachPid = ref<number | null>(null)
const attachTagIds = ref<number[]>([])
const attachOpts = ref<AdminTagHit[]>([])

async function searchAttach(q: string) {
  if (!q) {
    attachOpts.value = []
    return
  }
  try {
    attachOpts.value = (await searchTags(q)).filter((h) => h.isLeaf)
  } catch {
    attachOpts.value = []
  }
}

async function doAttach() {
  if (!attachPid.value) {
    ElMessage.warning('先填题目 ID')
    return
  }
  if (!attachTagIds.value.length) {
    ElMessage.warning('先选要挂的叶子标签')
    return
  }
  try {
    const n = await attachProblemTags(attachPid.value, attachTagIds.value)
    ElMessage.success(`已挂载 ${n} 个标签`)
    attachTagIds.value = []
    if (selected.value) await loadProblems()
  } catch (e) {
    ElMessage.error(errMsg(e))
  }
}

async function doDetach(row: TaggedProblem) {
  if (!selected.value) return
  try {
    await detachProblemTag(row.id, selected.value.id)
    ElMessage.success('已摘除')
    await loadProblems()
  } catch (e) {
    ElMessage.error(errMsg(e))
  }
}

// --------------------------------------------------------------------------
// 搜索
// --------------------------------------------------------------------------

async function doSearch() {
  const q = keyword.value.trim()
  if (!q) {
    hits.value = []
    return
  }
  searching.value = true
  try {
    hits.value = await searchTags(q)
  } catch {
    hits.value = []
  } finally {
    searching.value = false
  }
}

async function pickHit(h: AdminTagHit) {
  if (h.dimension !== activeDim.value) {
    activeDim.value = h.dimension
    await loadTree()
  }
  const node = flatData.value.find((t) => t.id === h.id)
  if (node) {
    await pick(node)
  } else {
    ElMessage.info(`${h.name}（${dimText(h.dimension)}）：${h.path ?? ''}`)
  }
}

// --------------------------------------------------------------------------
// 导入 / 导出
// --------------------------------------------------------------------------

const importVisible = ref(false)
const importText = ref('')
const importSubmitting = ref(false)
const importResult = ref<{ ok: boolean; total: number; aliasTotal: number; inserted: number; updated: number; errors: string[] } | null>(null)

async function doExport() {
  try {
    const data = await exportTags()
    const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `tag-library-${new Date().toISOString().slice(0, 10)}.json`
    a.click()
    URL.revokeObjectURL(url)
    ElMessage.success(`已导出 ${(data.tags ?? []).length} 个标签`)
  } catch (e) {
    ElMessage.error(errMsg(e))
  }
}

function onImportFile(ev: Event) {
  const f = (ev.target as HTMLInputElement).files?.[0]
  if (!f) return
  const reader = new FileReader()
  reader.onload = () => {
    importText.value = String(reader.result ?? '')
    ElMessage.success('已读入文件，点击「校验并导入」执行')
  }
  reader.readAsText(f)
  ;(ev.target as HTMLInputElement).value = ''
}

function openImport() {
  importText.value = ''
  importResult.value = null
  importVisible.value = true
}

async function doImport() {
  let payload: unknown
  try {
    payload = JSON.parse(importText.value)
  } catch {
    ElMessage.error('JSON 解析失败，请检查内容')
    return
  }
  importSubmitting.value = true
  try {
    importResult.value = await importTags(payload)
    if (importResult.value.ok) {
      ElMessage.success(
        `导入成功：新增 ${importResult.value.inserted}，更新 ${importResult.value.updated}，别名 ${importResult.value.aliasTotal}`,
      )
      await loadTree(true)
    } else {
      ElMessage.error('校验未通过，未写入数据库')
    }
  } catch (e) {
    ElMessage.error(errMsg(e))
  } finally {
    importSubmitting.value = false
  }
}

function errMsg(e: unknown): string {
  const anyE = e as { response?: { data?: { message?: string } }; message?: string }
  return anyE?.response?.data?.message || anyE?.message || '操作失败'
}

onMounted(loadTree)
</script>

<template>
  <div class="tag-manage">
    <div class="page-head">
      <div>
        <h1 class="page-title">标签管理</h1>
        <p class="page-sub">
          规范标签（知识点 / 来源 / 题型 / 年份）维护：增删改标签、别名、题目挂标。难度沿用题目难度 1–10。
          <template v-if="!canManage">当前为<strong>只读</strong>视图（写操作需管理员）。</template>
        </p>
      </div>
      <div class="head-actions">
        <el-button :icon="Refresh" @click="loadTree(true)">刷新</el-button>
        <el-button v-if="canManage" :icon="Plus" type="primary" @click="openCreate(null)">新建标签</el-button>
        <el-button :icon="Download" @click="doExport">导出</el-button>
        <el-button v-if="canManage" :icon="Upload" @click="openImport">导入</el-button>
      </div>
    </div>

    <el-row :gutter="16">
      <!-- 左：维度树 -->
      <el-col :xs="24" :md="10">
        <el-card shadow="never" class="panel">
          <template #header>
            <div class="panel-head">
              <el-radio-group v-model="activeDim" size="small" @change="switchDim">
                <el-radio-button v-for="d in DIMS" :key="d.key" :value="d.key">{{ d.label }}</el-radio-button>
              </el-radio-group>
            </div>
          </template>
          <el-input v-model="keyword" placeholder="搜索规范名 / 别名（如 LCA / 动规）" clearable
                    :prefix-icon="Search" class="search-input"
                    @keyup.enter="doSearch" @clear="hits = []">
            <template #append>
              <el-button :loading="searching" @click="doSearch">搜索</el-button>
            </template>
          </el-input>

          <ul v-if="hits.length" class="hits">
            <li v-for="h in hits" :key="h.id" @click="pickHit(h)">
              <span class="hit-name">{{ h.name }}</span>
              <el-tag size="small" effect="plain">{{ dimText(h.dimension) }}</el-tag>
              <el-tag size="small" type="warning" effect="plain" v-if="!h.isLeaf">非叶子</el-tag>
              <span class="hit-meta">{{ h.matchedOn === 'alias' ? '别名' : '名称' }}：{{ h.matchedText }}</span>
              <span class="hit-path">{{ h.path }}</span>
            </li>
          </ul>

          <el-tree
            v-loading="treeLoading"
            :data="treeData"
            node-key="id"
            highlight-current
            :filter-node-method="treeFilter"
            :props="{ label: 'name', children: 'children' }"
            default-expand-all
            :expand-on-click-node="false"
            @node-click="pick"
          >
            <template #default="{ data }">
              <span class="node" :class="{ active: selected?.id === data.id }">
                <span class="node-name">{{ data.name }}</span>
                <el-tag v-if="levelText(data.level)" size="small" type="info" effect="plain">
                  {{ levelText(data.level) }}
                </el-tag>
                <el-tag v-if="!data.isLeaf" size="small" type="warning" effect="plain">分支</el-tag>
                <span v-if="data.aliases.length" class="node-alias">别名{{ data.aliases.length }}</span>
                <span v-if="data.problemCount" class="node-count">({{ data.problemCount }})</span>
                <span v-if="canManage" class="node-ops" @click.stop>
                  <el-button link size="small" :icon="Plus" title="新增子标签"
                             @click="openCreate(data)" />
                  <el-button link size="small" :icon="Edit" title="编辑" @click="openEdit(data)" />
                  <el-button link size="small" type="danger" :icon="Delete" title="删除"
                             @click="doDelete(data)" />
                </span>
              </span>
            </template>
          </el-tree>
        </el-card>
      </el-col>

      <!-- 右：详情 -->
      <el-col :xs="24" :md="14" class="detail-col">
        <el-card shadow="never" class="panel panel-detail">
          <template #header>
            <div class="panel-head">
              <span>标签详情</span>
              <span v-if="selected" class="head-sub">{{ dimText(selected.dimension) }} · {{ selected.path }}</span>
            </div>
          </template>
          <template v-if="selected">
            <el-descriptions :column="2" border size="small">
              <el-descriptions-item label="名称">{{ selected.name }}</el-descriptions-item>
              <el-descriptions-item label="ID">{{ selected.id }}</el-descriptions-item>
              <el-descriptions-item label="维度">{{ dimText(selected.dimension) }}</el-descriptions-item>
              <el-descriptions-item label="层级">
                <span v-if="levelText(selected.level)">{{ levelText(selected.level) }}</span>
                <span v-else class="muted">—</span>
              </el-descriptions-item>
              <el-descriptions-item label="类型">
                <el-tag size="small" :type="selected.isLeaf ? 'success' : 'warning'" effect="plain">
                  {{ selected.isLeaf ? '叶子（可挂题）' : '非叶子（不可挂题）' }}
                </el-tag>
              </el-descriptions-item>
              <el-descriptions-item label="挂题数">{{ selected.problemCount }}</el-descriptions-item>
              <el-descriptions-item label="排序">{{ selected.sortOrder }}</el-descriptions-item>
              <el-descriptions-item label="路径">{{ selected.path }}</el-descriptions-item>
            </el-descriptions>
            <div v-if="canManage" class="detail-ops">
              <el-button size="small" :icon="Plus" @click="openCreate(selected)">新增子标签</el-button>
              <el-button size="small" :icon="Edit" @click="openEdit(selected)">编辑</el-button>
              <el-button size="small" type="danger" :icon="Delete" @click="doDelete(selected)">删除</el-button>
            </div>

            <!-- 别名 -->
            <div class="sub-head">别名（{{ selected.aliases.length }}）</div>
            <div class="aliases">
              <el-tag v-for="a in selected.aliases" :key="a" class="alias-tag"
                      :closable="canManage" :disable-transitions="true"
                      @close="canManage && doRemoveAlias(a)">
                {{ a }}
              </el-tag>
              <span v-if="!selected.aliases.length" class="muted">暂无别名</span>
            </div>
            <div v-if="canManage" class="alias-add">
              <el-input v-model="newAlias" size="small" placeholder="新增别名（全局唯一，不与标签名重复）"
                        @keyup.enter="doAddAlias" />
              <el-button size="small" type="primary" @click="doAddAlias">添加</el-button>
            </div>
          </template>
          <p v-else class="muted">在左侧选择一个标签查看详情。</p>
        </el-card>

        <el-card v-if="selected" shadow="never" class="panel">
          <template #header>
            <div class="panel-head">
              <span>挂题（{{ problems.length }}）</span>
              <span class="head-sub">仅叶子标签可挂题</span>
            </div>
          </template>
          <el-table v-loading="problemsLoading" :data="problems" size="small" empty-text="该标签下暂无题目">
            <el-table-column prop="pid" label="题号" width="110" />
            <el-table-column prop="title" label="标题" show-overflow-tooltip />
            <el-table-column prop="difficulty" label="难度" width="70" />
            <!-- @vue-generic {TaggedProblem} -->
            <el-table-column label="操作" width="90">
              <template #default="{ row }">
                <el-button v-if="canManage" link type="danger" size="small" @click="doDetach(row)">摘除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="canManage" class="attach-row">
            <el-input-number v-model="attachPid" :min="1" controls-position="right" placeholder="题目 ID"
                             class="pid-input" />
            <el-select v-model="attachTagIds" multiple filterable remote reserve-keyword
                       placeholder="搜叶子标签名 / 别名" :remote-method="searchAttach" class="attach-select">
              <el-option v-for="o in attachOpts" :key="o.id"
                         :label="`${o.name}（${dimText(o.dimension)}）`" :value="o.id" />
            </el-select>
            <el-button type="primary" @click="doAttach">挂载</el-button>
          </div>
          <p v-if="!selected.isLeaf" class="muted warn">
            「{{ selected.name }}」是非叶子，不能直接挂题；请选择其子节点。
          </p>
        </el-card>
      </el-col>
    </el-row>

    <!-- 新增 / 编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="dialogMode === 'create' ? '新建标签' : '编辑标签'" width="560px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="88px">
        <el-form-item label="维度">
          <el-select v-model="form.dimension" :disabled="dialogMode === 'edit'" style="width: 100%">
            <el-option v-for="d in DIMS" :key="d.key" :label="d.label" :value="d.key" />
          </el-select>
        </el-form-item>
        <el-form-item label="父节点">
          <el-tree-select v-model="form.parentId" :data="parentTree" check-strictly clearable
                          :render-after-expand="false" node-key="id"
                          :props="{ label: 'name', children: 'children' }"
                          placeholder="不选 = 该维度顶层节点" style="width: 100%" />
        </el-form-item>
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" maxlength="64" show-word-limit placeholder="同维度内唯一" />
        </el-form-item>
        <el-form-item v-if="form.dimension === 'knowledge' && !form.parentId" label="层级">
          <el-radio-group :model-value="form.level ?? undefined" @update:model-value="value => form.level = Number(value)">
            <el-radio-button :value="1">入门级·CSP-J</el-radio-button>
            <el-radio-button :value="2">提高级·CSP-S</el-radio-button>
            <el-radio-button :value="3">NOI级</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortOrder" :min="0" controls-position="right"
                           placeholder="留空 = 追加末尾" />
        </el-form-item>
        <el-form-item label="别名">
          <div class="form-aliases">
            <el-tag v-for="a in form.aliases" :key="a" closable :disable-transitions="true"
                    @close="removeFormAlias(a)">{{ a }}</el-tag>
            <div class="alias-add">
              <el-input v-model="aliasInput" size="small" placeholder="输入别名后回车"
                        @keyup.enter="addFormAlias" />
              <el-button size="small" @click="addFormAlias">加入</el-button>
            </div>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handleDialogCancel">取消</el-button>
        <el-button type="primary" :loading="dialogSubmitting" @click="submitDialog">保存</el-button>
      </template>
    </el-dialog>

    <!-- 导入弹窗 -->
    <el-dialog v-model="importVisible" title="导入标签库" width="680px">
      <el-alert type="info" :closable="false" class="import-tip"
                title="粘贴标签库 JSON（meta + tags），或选择文件。导入前会校验：标签总数/别名数、同维度 name 唯一、别名全局唯一且不与 name 重复；校验不通过不会写入数据库。" />
      <div class="import-actions">
        <label class="file-btn">
          <input type="file" accept=".json,application/json" @change="onImportFile" />
          <el-icon><UploadFilled /></el-icon> 选择 JSON 文件
        </label>
      </div>
      <el-input v-model="importText" type="textarea" :rows="12" placeholder='{"meta":{...},"tags":[...]}' />
      <div v-if="importResult" class="import-result">
        <el-alert v-if="importResult.ok" type="success" :closable="false"
                  :title="`导入成功：标签 ${importResult.total} / 别名 ${importResult.aliasTotal}（新增 ${importResult.inserted}，更新 ${importResult.updated}）`" />
        <el-alert v-else type="error" :closable="false"
                  :title="`校验未通过（${importResult.errors.length} 项），未写入数据库`" />
        <ul v-if="importResult.errors.length" class="err-list">
          <li v-for="(e, i) in importResult.errors" :key="i">{{ e }}</li>
        </ul>
      </div>
      <template #footer>
        <el-button @click="importVisible = false">关闭</el-button>
        <el-button type="primary" :loading="importSubmitting" @click="doImport">校验并导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}
.page-title {
  margin: 0;
  font-size: 22px;
}
.page-sub {
  margin: 6px 0 0;
  color: var(--oj-text-secondary);
  font-size: 13px;
  max-width: 720px;
}
.head-actions {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
}
.panel {
  margin-bottom: 16px;
}

/* #4：桌面端右栏（标签详情 + 挂题）整体悬浮，下滑时始终可见；内容过高时右栏内部滚动 */
@media (min-width: 992px) {
  .tag-manage .el-row {
    align-items: flex-start;
  }
  .tag-manage .detail-col {
    position: sticky;
    top: 16px;
    max-height: calc(100vh - 32px);
    overflow-y: auto;
  }
}
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.head-sub {
  color: var(--oj-text-secondary);
  font-size: 12px;
  font-weight: 400;
}
.search-input {
  margin-bottom: 10px;
}
.node {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  width: 100%;
}
.node.active .node-name {
  font-weight: 700;
}
.node-alias,
.node-count {
  color: var(--oj-text-secondary);
  font-size: 12px;
}
.node-ops {
  margin-left: auto;
  opacity: 0;
  transition: opacity 0.15s;
}
.node:hover .node-ops {
  opacity: 1;
}
.hits {
  list-style: none;
  margin: 0 0 10px;
  padding: 0;
  max-height: 220px;
  overflow: auto;
}
.hits li {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 4px;
  border-bottom: 1px dashed var(--oj-border);
  cursor: pointer;
}
.hits li:hover {
  background: var(--el-fill-color-light);
}
.hit-name {
  font-weight: 600;
}
.hit-meta {
  color: var(--oj-text-secondary);
  font-size: 12px;
}
.hit-path {
  margin-left: auto;
  color: var(--oj-text-secondary);
  font-size: 12px;
}
.detail-ops {
  margin: 12px 0 4px;
  display: flex;
  gap: 8px;
}
.sub-head {
  margin: 16px 0 8px;
  font-weight: 600;
  font-size: 14px;
}
.aliases {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
}
.alias-tag {
  margin: 0;
}
.alias-add {
  display: flex;
  gap: 8px;
  margin-top: 6px;
}
.alias-add .el-input {
  max-width: 320px;
}
.form-aliases {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.form-aliases .alias-add .el-input {
  max-width: 260px;
}
.attach-row {
  display: flex;
  gap: 8px;
  margin-top: 12px;
  flex-wrap: wrap;
}
.pid-input {
  width: 130px;
}
.attach-select {
  min-width: 260px;
  flex: 1;
}
.muted {
  color: var(--oj-text-secondary);
  font-size: 13px;
}
.warn {
  color: var(--el-color-warning);
}
.import-tip {
  margin-bottom: 10px;
}
.import-actions {
  margin-bottom: 8px;
}
.file-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  color: var(--el-color-primary);
  font-size: 13px;
}
.file-btn input {
  display: none;
}
.import-result {
  margin-top: 12px;
}
.err-list {
  margin: 8px 0 0;
  padding-left: 20px;
  color: var(--el-color-danger);
  font-size: 13px;
  max-height: 200px;
  overflow: auto;
}
</style>
