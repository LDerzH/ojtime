<script setup lang="ts">
/**
 * 标签导入知识点向导（KpManage 内打开）。
 *
 * 两步走，严格对齐后端 dryRun 设计：
 * 1. 打开即 dryRun（空 tagIds = 后端默认建议集合），展示全部 knowledge 叶子标签、
 *    建议排除项与原因、将生成的知识点与题目归属预览；
 * 2. 教练调整勾选 / 合并组 / 重命名 / 阈值后可重新预览，确认后 dryRun=false 落库。
 * 不落库前不产生任何写操作。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  importFromTags,
  type KpImportPayload,
  type KpImportVO,
} from '@/api/adminPlan'

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'success'): void
}>()

const loading = ref(false)
const applying = ref(false)
const preview = ref<KpImportVO | null>(null)

const selectedTagIds = ref<number[]>([])
const nameOverrides = ref<Record<number, string>>({})
const threshold = ref<number | null>(null)
const overwrite = ref(true)

/** 合并组：{ ids: 标签 id 列表，name: 合并后知识点名 } */
const mergeGroups = ref<{ ids: number[]; name: string }[]>([])
const mergeTagIds = ref<number[]>([])
const mergeName = ref('')

const visible = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v),
})

watch(
  () => props.modelValue,
  (v) => {
    if (v) {
      preview.value = null
      selectedTagIds.value = []
      nameOverrides.value = {}
      mergeGroups.value = []
      mergeTagIds.value = []
      mergeName.value = ''
      threshold.value = null
      void runPreview(true)
    }
  },
)

function buildPayload(dryRun: boolean): KpImportPayload {
  return {
    tagIds: selectedTagIds.value,
    mergeGroups: mergeGroups.value.map((g) => g.ids),
    names: { ...nameOverrides.value },
    dryRun,
    threshold: threshold.value,
    overwriteExistingLabel: overwrite.value,
  }
}

async function runPreview(resetSelection: boolean) {
  loading.value = true
  try {
    const vo = await importFromTags(buildPayload(true))
    preview.value = vo
    if (resetSelection) {
      selectedTagIds.value = vo.tags.filter((t) => t.selected).map((t) => t.tagId)
      if (!threshold.value) threshold.value = vo.threshold
    }
  } catch {
    // 拦截器统一提示
  } finally {
    loading.value = false
  }
}

function addMergeGroup() {
  const ids = [...mergeTagIds.value].sort((a, b) => a - b)
  if (ids.length < 2) {
    ElMessage.warning('合并组至少选择 2 个标签')
    return
  }
  if (mergeGroups.value.some((g) => g.ids.join(',') === ids.join(','))) {
    ElMessage.warning('该合并组已存在')
    return
  }
  mergeGroups.value.push({ ids, name: mergeName.value.trim() || '' })
  // 合并组成员自动纳入勾选
  for (const id of ids) {
    if (!selectedTagIds.value.includes(id)) selectedTagIds.value.push(id)
  }
  mergeTagIds.value = []
  mergeName.value = ''
}

function removeMergeGroup(index: number) {
  mergeGroups.value.splice(index, 1)
}

/** 表格行勾选：el-checkbox 不包 group 时手动维护 id 数组 */
function isTagSelected(tagId: number): boolean {
  return selectedTagIds.value.includes(tagId)
}

function toggleTag(tagId: number, checked: boolean | string | number) {
  if (checked) {
    if (!selectedTagIds.value.includes(tagId)) selectedTagIds.value.push(tagId)
  } else {
    selectedTagIds.value = selectedTagIds.value.filter((id) => id !== tagId)
  }
}

/** 落库 payload 里的 names：重命名 + 合并组名都通过 tagId → 名称传递 */
function effectiveNames(): Record<number, string> {
  const names: Record<number, string> = { ...nameOverrides.value }
  for (const g of mergeGroups.value) {
    if (g.name && g.ids.length) names[g.ids[0]] = g.name
  }
  return names
}

async function handleApply() {
  applying.value = true
  try {
    const payload = buildPayload(false)
    payload.names = effectiveNames()
    const vo = await importFromTags(payload)
    ElMessage.success(
      `导入完成：知识点 ${vo.kps.length} 个，题目归属 ${vo.problems.filter((p) => !p.skipReason).length} 题`,
    )
    visible.value = false
    emit('success')
  } catch {
    // 拦截器统一提示（含名称冲突等 400）
  } finally {
    applying.value = false
  }
}

/** 表格里改名字实时写回 */
function onNameInput(tagId: number, name: string) {
  if (name.trim()) nameOverrides.value[tagId] = name.trim()
  else delete nameOverrides.value[tagId]
}

const problemSample = computed(() => (preview.value?.problems ?? []).slice(0, 50))
const skippedCount = computed(() => (preview.value?.problems ?? []).filter((p) => p.skipReason).length)
</script>

<template>
  <el-dialog
    v-model="visible"
    title="从标签库导入知识点"
    width="960px"
    top="6vh"
    destroy-on-close
    class="kp-import-dialog"
  >
    <div v-loading="loading" class="import-body">
      <el-alert type="info" :closable="false" show-icon class="tip">
        先预览后落库：当前所有操作只生成预览，点「确认导入」才会写库。赛事/年份/大类标签默认建议排除。
      </el-alert>

      <div class="control-bar">
        <div class="control-item">
          <span class="control-label">难度阈值</span>
          <el-input-number v-model="threshold" :min="0" :max="9" size="small" controls-position="right" />
          <span class="control-hint">题目难度 ≤ 阈值标为基础，否则提高；NULL 难度跳过</span>
        </div>
        <div class="control-item">
          <el-switch v-model="overwrite" active-text="覆盖已有标注" />
        </div>
        <el-button size="small" @click="runPreview(false)">重新预览</el-button>
      </div>

      <el-tabs>
        <el-tab-pane :label="`标签清单（${preview?.tags.length ?? 0}）`">
          <el-table
            :data="preview?.tags ?? []"
            size="small"
            max-height="360"
            border
            row-key="tagId"
          >
            <el-table-column width="46" align="center">
              <template #header>
                <el-checkbox
                  :model-value="Boolean(preview && selectedTagIds.length === preview.tags.filter(t => !t.suggestedExclude).length)"
                  @change="(v: boolean | string | number) => {
                    if (!preview) return
                    selectedTagIds = v ? preview.tags.filter(t => !t.suggestedExclude).map(t => t.tagId) : []
                  }"
                />
              </template>
              <template #default="{ row }">
                <el-checkbox
                  :model-value="isTagSelected(row.tagId)"
                  :disabled="row.suggestedExclude"
                  @change="(v: boolean | string | number) => toggleTag(row.tagId, v)"
                />
              </template>
            </el-table-column>
            <el-table-column prop="name" label="标签名" min-width="140" />
            <el-table-column prop="path" label="层级路径" min-width="180" show-overflow-tooltip />
            <el-table-column prop="problemCount" label="在用题数" width="90" align="right" />
            <el-table-column label="重命名（可选）" min-width="150">
              <template #default="{ row }">
                <el-input
                  :model-value="nameOverrides[row.tagId] ?? ''"
                  size="small"
                  placeholder="留空用标签名"
                  @update:model-value="(v: string) => onNameInput(row.tagId, v)"
                />
              </template>
            </el-table-column>
            <el-table-column label="建议排除" min-width="160">
              <template #default="{ row }">
                <el-tag v-if="row.suggestedExclude" size="small" type="warning" effect="plain">
                  {{ row.excludeReason || '建议排除' }}
                </el-tag>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
          </el-table>

          <el-divider content-position="left">合并组（多个标签合并为一个知识点）</el-divider>
          <div class="merge-line">
            <el-select
              v-model="mergeTagIds"
              multiple
              filterable
              collapse-tags
              collapse-tags-tooltip
              size="small"
              placeholder="选择要合并的标签（至少 2 个）"
              class="merge-select"
            >
              <el-option
                v-for="t in preview?.tags ?? []"
                :key="t.tagId"
                :label="t.name"
                :value="t.tagId"
              />
            </el-select>
            <el-input v-model="mergeName" size="small" placeholder="合并后知识点名称（可空）" class="merge-name" />
            <el-button size="small" type="primary" plain @click="addMergeGroup">添加合并组</el-button>
          </div>
          <div v-if="mergeGroups.length" class="merge-chips">
            <el-tag
              v-for="(g, i) in mergeGroups"
              :key="i"
              closable
              type="info"
              @close="removeMergeGroup(i)"
            >
              {{ g.name || '未命名' }}：{{ g.ids.length }} 个标签
            </el-tag>
          </div>
        </el-tab-pane>

        <el-tab-pane :label="`将建知识点（${preview?.kps.length ?? 0}）`">
          <el-table :data="preview?.kps ?? []" size="small" max-height="420" border>
            <el-table-column prop="name" label="知识点名称" min-width="150" />
            <el-table-column label="来源标签" min-width="180">
              <template #default="{ row }">{{ row.tagNames.join('、') }}</template>
            </el-table-column>
            <el-table-column prop="problemCount" label="题数" width="80" align="right" />
            <el-table-column prop="basicCount" label="基础" width="70" align="right" />
            <el-table-column prop="advCount" label="提高" width="70" align="right" />
            <el-table-column prop="skippedNullDifficulty" label="NULL难度跳过" width="110" align="right" />
            <el-table-column label="状态" width="110" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.merged" size="small" type="warning" effect="plain">合并</el-tag>
                <el-tag v-else-if="row.reusedExisting" size="small" type="success" effect="plain">复用同名</el-tag>
                <el-tag v-else size="small" type="info" effect="plain">新建</el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane :label="`题目归属（${preview?.problems.length ?? 0}）`">
          <div class="problem-summary">
            <el-tag type="success" effect="plain">
              正常归属 {{ (preview?.problems.length ?? 0) - skippedCount }}
            </el-tag>
            <el-tag type="warning" effect="plain">跳过 {{ skippedCount }}</el-tag>
            <span class="muted">仅展示前 50 行，完整结果以落库为准</span>
          </div>
          <el-table :data="problemSample" size="small" max-height="380" border>
            <el-table-column prop="pid" label="题号" width="110" />
            <el-table-column prop="title" label="题名" min-width="160" show-overflow-tooltip />
            <el-table-column prop="difficulty" label="难度" width="70" align="center" />
            <el-table-column prop="kpName" label="归属知识点" min-width="130" />
            <el-table-column prop="level" label="档位" width="80" align="center" />
            <el-table-column prop="skipReason" label="跳过原因" min-width="140" show-overflow-tooltip>
              <template #default="{ row }">{{ row.skipReason || '—' }}</template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </div>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button @click="runPreview(false)">重新预览</el-button>
      <el-button type="primary" :loading="applying" :disabled="!selectedTagIds.length" @click="handleApply">
        确认导入（{{ selectedTagIds.length }} 个标签）
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.import-body {
  min-height: 200px;
}

.tip {
  margin-bottom: 12px;
}

.control-bar {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.control-item {
  display: flex;
  align-items: center;
  gap: 8px;
}

.control-label {
  font-size: 13px;
  color: var(--oj-text-secondary);
}

.control-hint {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.merge-line {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  align-items: center;
}

.merge-select {
  flex: 1;
  min-width: 260px;
}

.merge-name {
  width: 220px;
}

.merge-chips {
  margin-top: 10px;
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.problem-summary {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}

.muted {
  font-size: 12px;
  color: var(--oj-text-muted);
}
</style>
