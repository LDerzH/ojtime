<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import {
  getDataQualityOverview,
  getDifficultyDistribution,
  getRelevelCandidates,
  relevelDifficulty,
} from '@/api/dataQuality'
import { getKnowledgeImpact, getKnowledgeTree } from '@/api/knowledge'
import type {
  DataQualityOverview,
  DifficultyCountRow,
  KnowledgeImpact,
  KnowledgeTagNode,
  RelevelCandidate,
} from '@/types/api'

/**
 * 数据健康（P1 数据地基 · D11）。
 *
 * 展示：知识点覆盖率 / 难度缺失率 / 孤立题 / 题解覆盖率 / 提示覆盖率 + 门禁明细。
 * 覆盖率 < 90% 时明确提示「自动选题入口将不可用」。
 */

const userStore = useUserStore()
const canRelevel = computed(() => userStore.can('problem.edit.any'))

const loading = ref(false)
const overview = ref<DataQualityOverview | null>(null)
const distribution = ref<DifficultyCountRow[]>([])
const impact = ref<KnowledgeImpact | null>(null)
const tree = ref<KnowledgeTagNode[]>([])
const candidates = ref<RelevelCandidate[]>([])
const onlyChanged = ref(true)
const relevelLoading = ref(false)

function pct(v: number | null | undefined): string {
  if (v === null || v === undefined) return '—'
  return `${(v * 100).toFixed(1)}%`
}

function diffLabel(d: number | null): string {
  return d === null || d === undefined ? '未定级' : `难度 ${d}`
}

const distMax = computed(() => {
  return Math.max(1, ...distribution.value.map((r) => r.cnt))
})

async function loadOverview() {
  loading.value = true
  try {
    const [ov, dist, im] = await Promise.all([
      getDataQualityOverview(),
      getDifficultyDistribution(),
      getKnowledgeImpact(),
    ])
    overview.value = ov
    distribution.value = dist
    impact.value = im
  } catch {
    // 拦截器统一提示
  } finally {
    loading.value = false
  }
}

async function loadTree() {
  try {
    tree.value = await getKnowledgeTree(true)
  } catch {
    tree.value = []
  }
}

async function loadCandidates() {
  try {
    candidates.value = await getRelevelCandidates(onlyChanged.value)
  } catch {
    candidates.value = []
  }
}

async function refreshAll() {
  await Promise.all([loadOverview(), loadTree(), loadCandidates()])
}

onMounted(refreshAll)

async function onRelevelChange(only: boolean) {
  onlyChanged.value = only
  await loadCandidates()
}

async function applySuggested() {
  const items = candidates.value
    .filter((c) => c.changeRequired && c.suggestedDifficulty != null)
    .map((c) => ({ problemId: c.problemId, difficulty: c.suggestedDifficulty as number }))
  if (items.length === 0) {
    ElMessage.info('没有需要重标的题')
    return
  }
  try {
    await ElMessageBox.confirm(
      `将把 ${items.length} 道题的难度按「建议值」重标（仅这些题）。此操作会写入题目难度，是否继续？`,
      '批量重标确认',
      { type: 'warning', confirmButtonText: '确认重标', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  relevelLoading.value = true
  try {
    const updated = await relevelDifficulty(items)
    ElMessage.success(`已重标 ${updated} 道题`)
    await refreshAll()
  } catch {
    // 拦截器统一提示
  } finally {
    relevelLoading.value = false
  }
}
</script>

<template>
  <div class="data-health" v-loading="loading">
    <div class="page-head">
      <div class="oj-eyebrow">data.health</div>
      <h1 class="page-title">数据健康</h1>
      <p class="page-sub">
        知识点 / 难度 / 题解等数据地基的质量看板。自动化选题依赖这些指标，不达标时将不可用。
      </p>
    </div>

    <!-- 自动选题门禁 -->
    <el-alert
      v-if="overview"
      :type="overview.autoSelectAvailable ? 'success' : 'warning'"
      :closable="false"
      show-icon
      class="gate-banner"
    >
      <template #title>
        <template v-if="overview.autoSelectAvailable">自动选题入口可用</template>
        <template v-else>自动选题入口将不可用</template>
      </template>
      <template #default>
        <span v-if="overview.autoSelectAvailable">
          知识点覆盖率与难度缺失率均达标（当前覆盖率 {{ pct(overview.knowledgeCoverage) }}）。
        </span>
        <span v-else>
          知识点覆盖率 <b>{{ pct(overview.knowledgeCoverage) }}</b>（阈值 90%）。覆盖率 &lt; 90% 时
          <b>自动选题入口将不可用</b>，请先补齐在用题的知识点后再放量。
        </span>
      </template>
    </el-alert>

    <!-- 指标卡 -->
    <div v-if="overview" class="cards">
      <div class="metric-card">
        <div class="metric-label">在用题总数</div>
        <div class="metric-value">{{ overview.totalActiveProblems }}</div>
        <div class="metric-foot">deleted = false</div>
      </div>
      <div class="metric-card">
        <div class="metric-label">知识点覆盖率</div>
        <div
          class="metric-value"
          :class="overview.knowledgeCoverage >= 0.9 ? 'ok' : 'warn'"
        >
          {{ pct(overview.knowledgeCoverage) }}
        </div>
        <div class="metric-foot">{{ overview.knowledgeCovered }}/{{ overview.totalActiveProblems }} 题有知识点</div>
      </div>
      <div class="metric-card">
        <div class="metric-label">难度缺失率</div>
        <div
          class="metric-value"
          :class="overview.difficultyMissingRate <= 0.05 ? 'ok' : 'warn'"
        >
          {{ pct(overview.difficultyMissingRate) }}
        </div>
        <div class="metric-foot">{{ overview.difficultyMissing }} 题未定级</div>
      </div>
      <div class="metric-card">
        <div class="metric-label">知识点孤立题</div>
        <div class="metric-value" :class="overview.knowledgeOrphan <= 3 ? 'ok' : 'warn'">
          {{ overview.knowledgeOrphan }}
        </div>
        <div class="metric-foot">无任何知识点关联</div>
      </div>
      <div class="metric-card">
        <div class="metric-label">题解覆盖率</div>
        <div
          class="metric-value"
          :class="overview.solutionCoverage >= 0.3 ? 'ok' : 'warn'"
        >
          {{ pct(overview.solutionCoverage) }}
        </div>
        <div class="metric-foot">{{ overview.solutionCovered }}/{{ overview.totalActiveProblems }} 题有题解</div>
      </div>
      <div class="metric-card">
        <div class="metric-label">提示覆盖率</div>
        <div class="metric-value" :class="overview.hintTableExists ? 'ok' : 'warn'">
          {{ overview.hintTableExists ? pct(overview.hintCoverage) : 'N/A' }}
        </div>
        <div class="metric-foot">
          {{ overview.hintTableExists ? '有提示的题占比' : 'problem_hint 表尚未建立' }}
        </div>
      </div>
    </div>

    <!-- 门禁明细 -->
    <el-card v-if="overview" class="block">
      <template #header><span class="block-title">门禁明细</span></template>
      <el-table :data="overview.gates" size="small" style="width: 100%">
        <el-table-column prop="label" label="指标" width="140" />
        <el-table-column prop="metric" label="口径" min-width="220" show-overflow-tooltip />
        <el-table-column label="实际" width="110" align="center">
          <template #default="{ row }">
            {{ row.key === 'knowledge.orphan' ? row.actual : pct(row.actual) }}
          </template>
        </el-table-column>
        <el-table-column label="阈值" width="110" align="center">
          <template #default="{ row }">
            {{ row.key === 'knowledge.orphan' ? row.threshold : pct(row.threshold) }}
          </template>
        </el-table-column>
        <el-table-column label="结果" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.pass ? 'success' : 'danger'" size="small">
              {{ row.pass ? '达标' : '不达标' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="硬门禁" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.blocking" type="warning" size="small">是</el-tag>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column prop="note" label="说明" min-width="240" show-overflow-tooltip />
      </el-table>
    </el-card>

    <!-- 难度分布 -->
    <el-card class="block">
      <template #header><span class="block-title">难度分布（在用题，1–10 洛谷色阶）</span></template>
      <div class="dist">
        <div v-for="row in distribution" :key="String(row.difficulty)" class="dist-row">
          <span class="dist-label">{{ diffLabel(row.difficulty) }}</span>
          <div class="dist-bar-wrap">
            <div
              class="dist-bar"
              :class="row.difficulty === null ? 'null' : ''"
              :style="{ width: `${(row.cnt / distMax) * 100}%` }"
            />
          </div>
          <span class="dist-cnt">{{ row.cnt }}</span>
        </div>
        <el-empty v-if="distribution.length === 0" description="暂无数据" :image-size="60" />
      </div>
    </el-card>

    <!-- 知识点树概览 -->
    <el-card class="block">
      <template #header>
        <span class="block-title">知识点树概览（知识树由展示标签迁移而来）</span>
      </template>
      <div v-if="impact" class="impact-line">
        共 <b>{{ impact.knowledgeTagTotal }}</b> 个知识点（根 {{ impact.knowledgeRoots }} + 子
        {{ impact.knowledgeChildren }}，人工 {{ impact.knowledgeManual }}）；关联
        <b>{{ impact.refTotal }}</b> 条题目-知识点；覆盖
        <b>{{ impact.coveredProblems }}/{{ impact.activeProblems }}</b>（{{ pct(impact.coverage) }}）。
      </div>
      <div class="tree-roots">
        <div v-for="root in tree" :key="root.id" class="tree-root">
          <span class="tree-root-name">{{ root.name }}</span>
          <span class="tree-root-meta">
            {{ root.children.length }} 个子知识点 · {{ root.problemCount }} 题
          </span>
        </div>
        <el-empty v-if="tree.length === 0" description="暂无知识点" :image-size="60" />
      </div>
    </el-card>

    <!-- 待重标清单 -->
    <el-card class="block">
      <template #header>
        <div class="block-head-row">
          <span class="block-title">难度待重标清单（在用题）</span>
          <div class="block-head-actions">
            <el-switch
              v-model="onlyChanged"
              active-text="只看需变更"
              @change="onRelevelChange"
            />
            <el-button
              v-if="canRelevel"
              type="primary"
              size="small"
              :loading="relevelLoading"
              @click="applySuggested"
            >
              按建议批量重标
            </el-button>
          </div>
        </div>
      </template>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="tip"
      >
        存量难度不自动换算（难度是教学判断）。下表「建议难度」按方案 §5.2 单调映射生成，仅作参考；
        管理员复核后可一键按建议重标。
      </el-alert>
      <el-table :data="candidates" size="small" style="width: 100%" max-height="420">
        <el-table-column prop="pid" label="编号" width="120" />
        <el-table-column prop="title" label="题名" min-width="220" show-overflow-tooltip />
        <el-table-column label="当前" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ diffLabel(row.currentDifficulty) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="建议" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.changeRequired ? 'warning' : 'info'" effect="plain">
              {{ diffLabel(row.suggestedDifficulty) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="reason" label="说明" min-width="240" show-overflow-tooltip />
      </el-table>
    </el-card>
  </div>
</template>

<style scoped>
.data-health {
  min-height: 100%;
}

.page-head {
  margin-bottom: 20px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 14px;
  color: var(--oj-text-muted);
}

.gate-banner {
  margin-bottom: 18px;
}

.cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 14px;
  margin-bottom: 18px;
}

.metric-card {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  padding: 16px 18px;
}

.metric-label {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.metric-value {
  margin-top: 6px;
  font-size: 26px;
  font-weight: 600;
  font-family: var(--oj-font-serif);
  color: var(--oj-text);
}

.metric-value.ok {
  color: #2e9e5b;
}

.metric-value.warn {
  color: #d9822b;
}

.metric-foot {
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.block {
  margin-bottom: 18px;
}

.block-title {
  font-weight: 600;
  color: var(--oj-text);
}

.block-head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.block-head-actions {
  display: flex;
  align-items: center;
  gap: 14px;
}

.tip {
  margin-bottom: 12px;
}

.dist-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}

.dist-label {
  width: 90px;
  font-size: 13px;
  color: var(--oj-text-muted);
  text-align: right;
}

.dist-bar-wrap {
  flex: 1;
  height: 14px;
  background: var(--oj-border);
  border-radius: 7px;
  overflow: hidden;
}

.dist-bar {
  height: 100%;
  background: var(--oj-accent);
  border-radius: 7px;
  min-width: 2px;
}

.dist-bar.null {
  background: #b6b6b6;
}

.dist-cnt {
  width: 40px;
  font-size: 13px;
  color: var(--oj-text);
  text-align: right;
}

.impact-line {
  font-size: 14px;
  color: var(--oj-text);
  margin-bottom: 14px;
}

.tree-roots {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 10px;
}

.tree-root {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  padding: 10px 12px;
  background-color: var(--oj-card-bg);
}

.tree-root-name {
  display: block;
  font-weight: 600;
  color: var(--oj-text);
}

.tree-root-meta {
  display: block;
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-text-muted);
}
</style>
