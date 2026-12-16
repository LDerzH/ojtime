<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Refresh } from '@element-plus/icons-vue'
import { getLadder, getLadderMe } from '@/api/ladder'
import { useUserStore } from '@/stores/user'
import UserName from '@/components/UserName.vue'
import { rankDisplayName, formatDateTime } from '@/utils/format'
import type { LadderMeVO, LadderVO } from '@/types/api'
import { useListQuery } from '@/composables/useListQuery'

/**
 * 天梯页（Elo 积分）：天梯榜 + 段位徽章 + 我的分数 + 涨跌明细 + 「这分怎么算的」说明。
 *
 * 数据来自 /api/ladder（公开榜）与 /api/ladder/me（我的，需登录）；段位线/配色/说明文案全部由后端配置下发。
 */
const userStore = useUserStore()

const route = useRoute()
const loading = ref(false)
const ladder = ref<LadderVO | null>(null)

const { state } = useListQuery({
  defaults: { page: 1, size: 50 },
})

const me = ref<LadderMeVO | null>(null)
const meLoading = ref(false)

async function load() {
  loading.value = true
  try {
    ladder.value = await getLadder({ page: state.page, size: state.size })
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

async function loadMe() {
  if (!userStore.isLoggedIn) return
  meLoading.value = true
  try {
    me.value = await getLadderMe()
  } catch {
    me.value = null
  } finally {
    meLoading.value = false
  }
}

function onPageChange(p: number) {
  state.page = p
  load()
}

const progress = computed(() => {
  const player = me.value
  if (!player) return null
  if (!player.ranked || player.rating == null) {
    return { label: `定级赛 ${player.contestsCount}/5 · 还需 ${5 - player.contestsCount} 场`, percent: player.contestsCount * 20 }
  }
  const rating = player.rating
  const tiers = ladder.value?.tiers
  if (!tiers?.length) return null
  const index = tiers.findIndex(t => t.min > rating)
  const next = tiers[index]
  if (!next) return { label: '已达到最高段位', percent: 100 }
  const start = tiers[index - 1]?.min ?? 0
  return {
    label: `距离${next.name}段还差 ${next.min - player.rating} 分 · 目标 ${next.min} 分`,
    percent: Math.floor(100 * (player.rating - start) / (next.min - start)),
  }
})

const myTierColor = computed(() => me.value?.tierColor || '#8a8a8a')

/** delta 文案（带正负号） */
function deltaText(delta: number | null | undefined): string {
  if (delta == null) return '—'
  return delta > 0 ? `+${delta}` : String(delta)
}

function deltaClass(delta: number | null | undefined): string {
  if (delta == null || delta === 0) return 'delta-flat'
  return delta > 0 ? 'delta-up' : 'delta-down'
}

watch(() => route.query, load, { deep: true })

onMounted(() => {
  load()
  loadMe()
})
</script>

<template>
  <div class="ladder-page">
    <div class="page-head">
      <div class="oj-eyebrow">ladder</div>
      <h1 class="page-title">天梯</h1>
      <p class="page-sub">根据排位胜负和对手的天梯分计算 Elo。</p>
    </div>

    <!-- 我的天梯 -->
    <el-card v-if="userStore.isLoggedIn" v-loading="meLoading" shadow="never" class="my-card">
      <div v-if="me?.ranked" class="my-grid">
        <div class="my-rating">
          <div class="my-rating-num oj-num" :style="{ color: myTierColor }">
            {{ me.rating }}
          </div>
          <div class="my-rating-label">我的天梯分</div>
        </div>
        <div class="my-stat">
          <div class="my-stat-num">
            <span class="tier-badge" :style="{ backgroundColor: myTierColor }">{{ me.tier }}</span>
          </div>
          <div class="my-stat-label">段位</div>
        </div>
        <div class="my-stat">
          <div class="my-stat-num oj-num">
            #{{ me.rank }}
          </div>
          <div class="my-stat-label">名次（共 {{ me.totalRated }} 人）</div>
        </div>
        <div class="my-stat">
          <div class="my-stat-num oj-num">{{ me.contestsCount }}</div>
          <div class="my-stat-label">排位场次</div>
        </div>
        <div class="my-stat">
          <div
            class="my-stat-num oj-num"
            :class="deltaClass(me.changes[0]?.delta)"
          >
            {{ deltaText(me.changes[0]?.delta) }}
          </div>
          <div class="my-stat-label">最近一场</div>
        </div>
      </div>

      <div v-if="progress" class="tier-progress">
        <strong v-if="!me?.ranked">未定级</strong>
        <span>{{ progress.label }}</span>
        <el-progress :percentage="progress.percent" :color="myTierColor" :show-text="false" :stroke-width="8" :aria-label="progress.label" />
      </div>

      <div v-if="me?.ranked && me.changes.length" class="my-detail">
        <div class="my-detail-title">涨跌明细</div>
        <el-table :data="me.changes" size="small" stripe max-height="320">
          <el-table-column label="对战" min-width="200">
            <template #default="{ row }">
              {{ row.contestTitle || `对战 #${row.contestId}` }}
            </template>
          </el-table-column>
          <el-table-column label="名次" width="90" align="center">
            <template #default="{ row }">
              <span class="oj-num">{{ row.rank }}</span><span class="muted">/{{ row.participants }}</span>
            </template>
          </el-table-column>
          <el-table-column label="分数变化" width="150" align="center">
            <template #default="{ row }">
              <span class="muted oj-num">{{ row.oldRating }}</span>
              <span class="arrow">→</span>
              <span class="oj-num">{{ row.newRating }}</span>
            </template>
          </el-table-column>
          <el-table-column label="涨跌" width="90" align="center">
            <template #default="{ row }">
              <span class="oj-num" :class="deltaClass(row.delta)">{{ deltaText(row.delta) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="结算时间" width="170" align="center">
            <template #default="{ row }">
              <span class="muted">{{ formatDateTime(row.computedAt) }}</span>
            </template>
          </el-table-column>
        </el-table>
      </div>
      <div v-else-if="me" class="my-empty">还没有正式排位对战的计分记录。</div>
    </el-card>

    <!-- 天梯榜 -->
    <el-card shadow="never" class="table-card">
      <div class="table-actions">
        <span class="table-title">天梯榜</span>
        <span class="tier-legend">
          <span
            v-for="t in ladder?.tiers || []"
            :key="t.name"
            class="tier-chip"
            :style="{ color: t.color, borderColor: t.color }"
          >{{ t.name }} ≥{{ t.min }}</span>
        </span>
        <el-button :icon="Refresh" size="small" @click="load">刷新</el-button>
      </div>

      <el-table v-loading="loading" :data="ladder?.rows || []" stripe border size="small">
        <el-table-column label="名次" width="80" align="center">
          <template #default="{ row }">
            <span class="rank-num oj-num" :class="{ 'rank-top': row.rank <= 3 }">{{ row.rank }}</span>
          </template>
        </el-table-column>
        <el-table-column label="用户" min-width="180">
          <template #default="{ row }">
            <UserName :user-id="row.userId" :name="rankDisplayName(row)" :flagged-cheater="row.flaggedCheater" />
          </template>
        </el-table-column>
        <el-table-column label="天梯分" width="110" align="center">
          <template #default="{ row }">
            <span class="rating-num oj-num">{{ row.rating }}</span>
          </template>
        </el-table-column>
        <el-table-column label="段位" width="90" align="center">
          <template #default="{ row }">
            <span class="tier-badge" :style="{ backgroundColor: row.tierColor }">{{ row.tier }}</span>
          </template>
        </el-table-column>
        <el-table-column label="场次" width="80" align="center">
          <template #default="{ row }">
            <span class="oj-num">{{ row.contestsCount }}</span>
          </template>
        </el-table-column>
        <el-table-column label="最近一场" width="110" align="center">
          <template #default="{ row }">
            <span class="oj-num" :class="deltaClass(row.lastDelta)">{{ deltaText(row.lastDelta) }}</span>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        v-if="ladder && ladder.total > state.size"
        class="pager"
        layout="prev, pager, next, total"
        :total="ladder.total"
        :page-size="state.size"
        :current-page="state.page"
        @current-change="onPageChange"
      />
    </el-card>

    <!-- 说明 -->
    <el-card shadow="never" class="note-card">
      <template #header>
        <span class="note-title">这分怎么算的？</span>
      </template>
      <p class="note-text">{{ ladder?.note || '天梯分按正式排位对战的胜负及赛前分差结算。' }}</p>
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

.my-card {
  margin-bottom: 16px;
}

.my-grid {
  display: flex;
  align-items: center;
  gap: 40px;
  flex-wrap: wrap;
}

.tier-progress {
  display: grid;
  gap: 8px;
  margin-top: 18px;
  font-size: 13px;
  color: var(--oj-text-secondary);
}
.my-rating {
  text-align: center;
  min-width: 120px;
}

.my-rating-num {
  font-size: 42px;
  font-weight: 800;
  line-height: 1.1;
}

.my-rating-label {
  font-size: 13px;
  color: var(--oj-text-muted);
  margin-top: 4px;
}

.my-stat {
  text-align: center;
  min-width: 90px;
}

.my-stat-num {
  font-size: 20px;
  font-weight: 700;
  color: var(--oj-text);
}

.my-stat-label {
  font-size: 12px;
  color: var(--oj-text-muted);
  margin-top: 4px;
}

.tier-badge {
  display: inline-block;
  padding: 1px 10px;
  border-radius: 999px;
  color: #fff;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.7;
}

.my-detail {
  margin-top: 18px;
  border-top: 1px solid var(--oj-border);
  padding-top: 14px;
}

.my-detail-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--oj-text);
  margin-bottom: 8px;
}

.my-empty {
  margin-top: 14px;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.table-card {
  margin-bottom: 16px;
}

.table-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.table-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--oj-text);
}

.tier-legend {
  margin-right: auto;
  display: inline-flex;
  gap: 8px;
  flex-wrap: wrap;
}

.tier-chip {
  display: inline-block;
  padding: 0 6px;
  border: 1px solid currentColor;
  border-radius: 999px;
  font-size: 11px;
  line-height: 1.7;
}

.rank-num {
  font-weight: 700;
  color: var(--oj-text-secondary);
}

.rank-top {
  color: var(--oj-accent);
  font-size: 16px;
}

.rating-num {
  font-weight: 700;
  font-size: 15px;
  color: var(--oj-text);
}

.oj-num {
  font-variant-numeric: tabular-nums;
}

.delta-up {
  color: var(--oj-success, #4a9e4b);
  font-weight: 600;
}

.delta-down {
  color: var(--oj-danger, #d9534f);
  font-weight: 600;
}

.delta-flat {
  color: var(--oj-text-muted);
  font-weight: 600;
}

.contest-link {
  color: var(--oj-accent);
  text-decoration: none;
}

.contest-link:hover {
  text-decoration: underline;
}

.muted {
  color: var(--oj-text-muted);
}

.arrow {
  margin: 0 4px;
  color: var(--oj-text-muted);
}

.pager {
  margin-top: 14px;
  justify-content: flex-end;
}

.note-card {
  margin-bottom: 8px;
}

.note-title {
  font-weight: 600;
  color: var(--oj-text);
}

.note-text {
  margin: 0;
  font-size: 14px;
  line-height: 1.9;
  color: var(--oj-text-secondary);
}
</style>
