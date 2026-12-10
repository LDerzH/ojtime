<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  adminGetOjRatingSettings,
  adminRecomputeOjRating,
  adminUpdateOjRatingSettings,
  getOjRating,
} from '@/api/rating'
import type { OjRatingEntryVO } from '@/types/api'
import UserName from '@/components/UserName.vue'
import { RATING_TIERS, RATING_TIER_RANGES, ratingTierColor } from '@/utils/ratingTier'

/**
 * OJ 积分管理（144）：参数设置 + 立即重算 + 榜单预览。仅管理员（system.setting）。
 */
const loading = ref(false)
const saving = ref(false)
const recomputing = ref(false)

/** 全部参数（字符串 map，与后端一一对应） */
const form = reactive<Record<string, string>>({})

/** 榜单预览 top10 */
const top = ref<OjRatingEntryVO[]>([])

function isOn(key: string): boolean {
  return form[key] === 'true'
}
function setOn(key: string, v: boolean) {
  form[key] = String(v)
}

async function load() {
  loading.value = true
  try {
    const data = await adminGetOjRatingSettings()
    Object.assign(form, data)
    await loadTop()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

async function loadTop() {
  try {
    top.value = await getOjRating({ limit: 10 })
  } catch {
    top.value = []
  }
}

async function save() {
  saving.value = true
  try {
    const data = await adminUpdateOjRatingSettings({ ...form })
    Object.assign(form, data)
    ElMessage.success('已保存（下次重算后全站生效）')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

async function recompute() {
  try {
    await ElMessageBox.confirm(
      '将按当前参数全量重算全站 OJ 积分（覆盖现有积分快照），确定继续？',
      '全量重算 OJ 积分',
      { confirmButtonText: '重算', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  recomputing.value = true
  try {
    const r = await adminRecomputeOjRating()
    ElMessage.success(`重算完成：${r.users} 人，窗口 ${r.windowDays} 天，用时 ${r.elapsedMs}ms`)
    await loadTop()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    recomputing.value = false
  }
}

// ---- 曲线/对数预览（与后端同构，改参数即时估算） ----
const previewTotals = [0, 50, 100, 200, 550, 1500, 3000, 8000, 20000, 100000]

function displayCurve(total: number, max: number, tRef: number, refRatio: number, gamma: number): number {
  if (total <= 0 || max <= 0) return 0
  const g = gamma > 0 ? gamma : 1
  const rr = Math.min(0.9999, Math.max(0.0001, refRatio))
  const t = tRef > 0 ? tRef : 1
  let s = t / (Math.pow(1 - rr, -1 / g) - 1)
  if (!isFinite(s) || s <= 0) s = t
  let v = max * (1 - Math.pow(1 + total / s, -g))
  if (v < 0) v = 0
  if (v > max) v = max
  return v
}

function displayLog(total: number, base: number, k: number, max: number): number {
  if (total <= 0) return 0
  const b = base > 0 ? base : 50
  const kk = k > 0 ? k : 100
  let v = kk * Math.log(1 + total / b)
  if (v < 0) v = 0
  if (max > 0 && v > max) v = max
  return v
}

function tierKeyOfFixed(d: number): string {
  try {
    const arr = JSON.parse(form['rating.tier.thresholds'] || '[]') as { key: string; max: number }[]
    for (const t of arr) {
      if (d <= t.max) return t.key
    }
    return arr.length ? arr[arr.length - 1].key : ''
  } catch {
    return ''
  }
}

function tierKeyOfPercentile(percentile: number): string {
  try {
    const arr = JSON.parse(form['rating.tier.percentiles'] || '[]') as { key: string; topPercent: number }[]
    const p = Math.max(0, Math.min(100, percentile))
    for (const t of arr) {
      if (p <= t.topPercent) return t.key
    }
    return arr.length ? arr[arr.length - 1].key : ''
  } catch {
    return ''
  }
}

const preview = computed(() => {
  const mode = (form['rating.display.mode'] || 'log').toLowerCase()
  const tierMode = (form['rating.tier.mode'] || 'percentile').toLowerCase()
  const scale = Number(form['rating.display.scale']) || 1

  // 曲线模式参数
  const max = Number(form['rating.display.max']) || 1000
  const tRef = Number(form['rating.display.tRef']) || 3000
  const refRatio = Number(form['rating.display.refRatio']) || 0.95
  const gamma = Number(form['rating.display.gamma']) || 2

  // 对数模式参数
  const logBase = Number(form['rating.display.logBase']) || 65
  const logK = Number(form['rating.display.logK']) || 230
  const logMax = Number(form['rating.display.logMax']) || 9999

  return previewTotals.map((t) => {
    let d: number
    if (mode === 'linear') {
      d = Math.round(t * scale)
    } else if (mode === 'curve') {
      d = Math.round(Math.min(max, displayCurve(t, max, tRef, refRatio, gamma)))
    } else {
      // log
      d = Math.round(displayLog(t, logBase, logK, logMax))
    }
    // 预览的段位：fixed 模式按展示值算；percentile 模式下预览没有百分位，用 tierKeyOfFixed 兜底示意
    const tier = tierMode === 'fixed' ? tierKeyOfFixed(d) : ''
    return { total: t, display: d, tier }
  })
})

// 百分位档位预览（假设有 1000 个用户，展示各段位大概人数）
const percentilePreview = computed(() => {
  try {
    const arr = JSON.parse(form['rating.tier.percentiles'] || '[]') as { key: string; topPercent: number }[]
    const total = 1000
    let prev = 0
    return arr.map((t) => {
      const count = Math.round((t.topPercent - prev) / 100 * total)
      const result = {
        key: t.key,
        topPercent: t.topPercent,
        count,
        color: RATING_TIERS.find((x) => x.key === t.key)?.color || '#999',
        label: RATING_TIERS.find((x) => x.key === t.key)?.label || t.key,
      }
      prev = t.topPercent
      return result
    })
  } catch {
    return []
  }
})

onMounted(load)
</script>

<template>
  <div class="oj-rating-page" v-loading="loading">
    <div class="page-head">
      <div class="oj-eyebrow">admin.oj-rating</div>
      <h1 class="page-title">OJ 积分</h1>
      <p class="page-sub">
        综合排行单值 = 题目分 + 比赛分 + 行为分 − 违规扣分。展示值按对数映射（永不封顶、上限保护），
        段位按全站百分位动态划分，永远保持稀缺性。参数改完保存后，点「立即重算」全站生效。
      </p>
    </div>

    <el-card shadow="never" class="section-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">参数设置</span>
          <div class="head-actions">
            <el-button type="primary" :loading="saving" @click="save">保存设置</el-button>
            <el-button
              type="warning"
              plain
              :icon="Refresh"
              :loading="recomputing"
              @click="recompute"
            >
              立即重算
            </el-button>
          </div>
        </div>
      </template>

      <el-form label-width="220px" class="oj-form">
        <el-divider content-position="left">总开关 / 窗口</el-divider>
        <el-form-item label="启用 OJ 积分">
          <el-switch :model-value="isOn('rating.enabled')" @update:model-value="(v: string | number | boolean) => setOn('rating.enabled', !!v)" />
          <span class="hint">关闭后榜单为空、明细标记未启用</span>
        </el-form-item>
        <el-form-item label="硬窗口（天）">
          <el-input v-model="form['rating.windowDays']" class="num-input" />
          <span class="hint">只统计近 windowDays 天内「首次 AC」的题目</span>
        </el-form-item>

        <el-divider content-position="left">题目分</el-divider>
        <el-form-item label="权重基数 W0 / 倍率 r">
          <el-input v-model="form['rating.weight.base']" class="num-input" />
          <span class="sep">×</span>
          <el-input v-model="form['rating.weight.ratio']" class="num-input" />
          <span class="hint">未在覆盖表中配置的难度按 W0 × r^d 生成</span>
        </el-form-item>
        <el-form-item label="逐难度权重覆盖（JSON）">
          <el-input v-model="form['rating.weight.overrides']" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="默认阈值 N">
          <el-input v-model="form['rating.threshold.default']" class="num-input" />
          <span class="hint">未单独配置难度的线性阈值</span>
        </el-form-item>
        <el-form-item label="逐难度阈值（JSON）">
          <el-input v-model="form['rating.threshold.perDifficulty']" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="未评定阈值 N">
          <el-input v-model="form['rating.threshold.null']" class="num-input" />
        </el-form-item>
        <el-form-item label="未评定权重">
          <el-input v-model="form['rating.nullDifficultyWeight']" class="num-input" />
        </el-form-item>
        <el-form-item label="对数压缩系数 α">
          <el-input v-model="form['rating.alpha']" class="num-input" />
          <span class="hint">越大压缩越强；N 内线性，超过 N 后 N×(1+α·ln(n/N))</span>
        </el-form-item>

        <el-divider content-position="left">比赛分（天梯折算）</el-divider>
        <el-form-item label="纳入比赛分">
          <el-switch
            :model-value="isOn('rating.contest.enabled')"
            @update:model-value="(v: string | number | boolean) => setOn('rating.contest.enabled', !!v)"
          />
        </el-form-item>
        <el-form-item label="系数 K_c / 基准 R_base">
          <el-input v-model="form['rating.contest.k']" class="num-input" />
          <span class="sep">×</span>
          <el-input v-model="form['rating.contest.base']" class="num-input" />
          <span class="hint">C = K_c × max(0, rating − R_base)</span>
        </el-form-item>

        <el-divider content-position="left">行为分</el-divider>
        <el-form-item label="纳入行为分">
          <el-switch
            :model-value="isOn('rating.behavior.enabled')"
            @update:model-value="(v: string | number | boolean) => setOn('rating.behavior.enabled', !!v)"
          />
        </el-form-item>
        <el-form-item label="系数 K_b / 封顶天数">
          <el-input v-model="form['rating.behavior.k']" class="num-input" />
          <span class="sep">×</span>
          <el-input v-model="form['rating.behavior.capDays']" class="num-input" />
          <span class="hint">B = K_b × min(近窗口有 AC 的天数, capDays)</span>
        </el-form-item>

        <el-divider content-position="left">违规扣分</el-divider>
        <el-form-item label="启用违规扣分">
          <el-switch
            :model-value="isOn('rating.violation.enabled')"
            @update:model-value="(v: string | number | boolean) => setOn('rating.violation.enabled', !!v)"
          />
        </el-form-item>
        <el-form-item label="各项罚分（JSON）">
          <el-input v-model="form['rating.violation.penalties']" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="按月衰减系数">
          <el-input v-model="form['rating.violation.decayPerMonth']" class="num-input" />
          <span class="hint">V = Σ 罚分 × 衰减^距今月数；总分下限 0</span>
        </el-form-item>

        <el-divider content-position="left">展示值映射</el-divider>
        <el-form-item label="展示模式">
          <el-select v-model="form['rating.display.mode']" class="num-input-wide">
            <el-option label="对数（默认，永不封顶）" value="log" />
            <el-option label="曲线饱和（旧默认，有上限）" value="curve" />
            <el-option label="线性（兼容旧）" value="linear" />
          </el-select>
          <span class="hint">对数：k×ln(1+total/base)，低分区涨得快、高分区缓慢拉开</span>
        </el-form-item>
        <!-- 对数模式参数 -->
        <template v-if="form['rating.display.mode'] === 'log'">
          <el-form-item label="对数基数 base">
            <el-input v-model="form['rating.display.logBase']" class="num-input" />
            <span class="hint">越大越晚进入压缩区（默认 65）</span>
          </el-form-item>
          <el-form-item label="增益系数 k">
            <el-input v-model="form['rating.display.logK']" class="num-input" />
            <span class="hint">整体缩放倍数（默认 230）</span>
          </el-form-item>
          <el-form-item label="上限保护 logMax">
            <el-input v-model="form['rating.display.logMax']" class="num-input" />
            <span class="hint">截断上限，正常做题达不到（默认 9999）</span>
          </el-form-item>
        </template>
        <!-- 曲线模式参数 -->
        <template v-if="form['rating.display.mode'] === 'curve'">
          <el-form-item label="展示上限 max">
            <el-input v-model="form['rating.display.max']" class="num-input" />
            <span class="hint">渐近上限（默认 1000）</span>
          </el-form-item>
          <el-form-item label="参考总分 tRef / 占比 refRatio">
            <el-input v-model="form['rating.display.tRef']" class="num-input" />
            <span class="sep">/</span>
            <el-input v-model="form['rating.display.refRatio']" class="num-input" />
            <span class="hint">总分≈tRef 时展示值≈refRatio×max（默认 3000 / 0.95）</span>
          </el-form-item>
          <el-form-item label="曲线陡度 γ">
            <el-input v-model="form['rating.display.gamma']" class="num-input" />
            <span class="hint">越大越早进入压缩区（默认 2）</span>
          </el-form-item>
        </template>
        <template v-if="form['rating.display.mode'] === 'linear'">
          <el-form-item label="线性缩放 scale">
            <el-input v-model="form['rating.display.scale']" class="num-input" />
            <span class="hint">仅「展示模式 = 线性」时生效</span>
          </el-form-item>
        </template>
        <el-form-item label="展示小数位">
          <el-input v-model="form['rating.display.decimals']" class="num-input" />
        </el-form-item>

        <el-divider content-position="left">段位划分</el-divider>
        <el-form-item label="段位模式">
          <el-select v-model="form['rating.tier.mode']" class="num-input-wide">
            <el-option label="百分位动态划分（默认）" value="percentile" />
            <el-option label="固定分数线（旧模式）" value="fixed" />
          </el-select>
          <span class="hint">百分位：按全站排名百分比划分，永远保持稀缺性</span>
        </el-form-item>
        <!-- 百分位档位 -->
        <template v-if="form['rating.tier.mode'] === 'percentile'">
          <el-form-item label="百分位档位（JSON）">
            <el-input v-model="form['rating.tier.percentiles']" type="textarea" :rows="4" />
            <span class="hint">topPercent=3 表示前 3%，最后一档必须兜底到 100%</span>
          </el-form-item>
          <el-form-item label="档位人数预览（按 1000 人）">
            <div class="tier-legend">
              <span
                v-for="t in percentilePreview"
                :key="t.key"
                class="tier-legend-item"
              >
                <span class="tier-dot" :style="{ backgroundColor: t.color }" />
                <b :style="{ color: t.color }">{{ t.label }}</b>
                <span class="tier-range">前{{ t.topPercent }}% · 约{{ t.count }}人</span>
              </span>
            </div>
          </el-form-item>
        </template>
        <!-- 固定分档 -->
        <template v-if="form['rating.tier.mode'] === 'fixed'">
          <el-form-item label="分档阈值（JSON）">
            <el-input v-model="form['rating.tier.thresholds']" type="textarea" :rows="4" />
            <span class="hint">按展示值分档上色，max 必须严格递增</span>
          </el-form-item>
          <el-form-item label="图例">
            <div class="tier-legend">
              <span v-for="t in RATING_TIERS" :key="t.key" class="tier-legend-item">
                <span class="tier-dot" :style="{ backgroundColor: t.color }" />
                <b :style="{ color: t.color }">{{ t.label }}</b>
                <span class="tier-range">{{ RATING_TIER_RANGES[t.key] }}</span>
              </span>
            </div>
          </el-form-item>
        </template>

        <el-divider content-position="left">调度 / 说明</el-divider>
        <el-form-item label="重算时间（cron，预留）">
          <el-input v-model="form['rating.recalc.cron']" class="num-input-wide" />
          <span class="hint">定时任务当前固定每日 03:00；此项仅展示/预留</span>
        </el-form-item>
        <el-form-item label="说明文案">
          <el-input v-model="form['rating.note']" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="section-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">展示值预览（改参数即时估算）</span>
        </div>
      </template>
      <el-table :data="preview" stripe>
        <el-table-column label="总分" width="140" align="right">
          <template #default="{ row }">
            <span class="oj-num">{{ row.total }}</span>
          </template>
        </el-table-column>
        <el-table-column label="展示值" width="140" align="right">
          <template #default="{ row }">
            <span class="oj-num strong" :style="{ color: row.tier ? ratingTierColor(row.tier) : '' }">{{ row.display }}</span>
          </template>
        </el-table-column>
        <el-table-column label="档位（固定模式）" min-width="140">
          <template #default="{ row }">
            <template v-if="row.tier">
              <span class="tier-dot" :style="{ backgroundColor: ratingTierColor(row.tier) }" />
              <span :style="{ color: ratingTierColor(row.tier), fontWeight: 600 }">{{ row.tier }}</span>
            </template>
            <span v-else class="muted">百分位模式下以实际排名为准</span>
          </template>
        </el-table-column>
      </el-table>
      <p class="preview-note">预览为前端按当前表单参数的估算值，实际以后端「立即重算」结果为准。</p>
    </el-card>

    <el-card shadow="never" class="section-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">榜单预览（Top 10）</span>
          <el-button size="small" @click="loadTop">刷新</el-button>
        </div>
      </template>
      <el-table :data="top" stripe>
        <el-table-column label="排名" width="80" align="center">
          <template #default="{ row }">
            <span class="oj-num" :class="{ 'rank-top': row.rank <= 3 }">{{ row.rank }}</span>
          </template>
        </el-table-column>
        <el-table-column label="用户" min-width="180">
          <template #default="{ row }">
            <UserName :user-id="row.userId" :name="row.realname || row.username" />
          </template>
        </el-table-column>
        <el-table-column label="百分位" width="100" align="right">
          <template #default="{ row }">
            <span v-if="row.percentile != null" class="oj-num">{{ row.percentile }}%</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="窗口题数" width="120" align="right">
          <template #default="{ row }">{{ row.windowProblemCount }}</template>
        </el-table-column>
        <el-table-column label="OJ 积分" width="150" align="right">
          <template #default="{ row }">
            <span class="tier-dot" :style="{ backgroundColor: ratingTierColor(row.tier) }" />
            <span class="oj-num strong" :style="{ color: ratingTierColor(row.tier) }">{{ row.value }}</span>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="top.length === 0" class="empty">暂无上榜数据（可点「立即重算」）</div>
    </el-card>
  </div>
</template>

<style scoped>
.page-head {
  margin-bottom: 20px;
}

.page-title {
  margin: 10px 0 0;
  font-size: 30px;
  font-weight: 700;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 14px;
  color: var(--oj-text-secondary);
}

.section-card {
  margin-top: 16px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.card-title {
  font-weight: 600;
  color: var(--oj-text);
}

.head-actions {
  display: flex;
  gap: 8px;
}

.hint {
  margin-left: 12px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.sep {
  margin: 0 8px;
  color: var(--oj-text-muted);
}

.num-input {
  width: 120px;
}

.num-input-wide {
  width: 220px;
}

.oj-form :deep(.el-divider) {
  margin: 8px 0 18px;
}

.oj-num {
  font-variant-numeric: tabular-nums;
}

.strong {
  font-weight: 700;
  color: var(--oj-text);
}

.rank-top {
  color: var(--oj-accent);
  font-weight: 700;
}

.tier-dot {
  display: inline-block;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  margin-right: 6px;
  vertical-align: middle;
}

.tier-legend {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
}

.tier-legend-item {
  display: inline-flex;
  align-items: center;
  font-size: 13px;
}

.tier-range {
  margin-left: 4px;
  color: var(--oj-text-muted);
  font-size: 12px;
}

.preview-note {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.empty {
  padding: 24px 0;
  text-align: center;
  color: var(--oj-text-secondary);
  font-size: 14px;
}

.muted {
  color: var(--oj-text-muted);
  font-size: 12px;
}
</style>
