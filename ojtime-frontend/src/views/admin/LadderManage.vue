<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { ref, watch } from 'vue'
import {
  getLadderAdminMatches, getLadderAdminPlayers,
  type LadderAdminBattle, type LadderAdminPage, type LadderAdminParticipant,
  type LadderAdminPlayer, type LadderPlacement,
} from '@/api/ladder'
import { formatDateTime } from '@/utils/format'

const tab = ref('players')
const draftSearch = ref('')
const search = ref('')
const placement = ref<LadderPlacement>('all')
const playerPage = ref(1)
const matchPage = ref(1)
const players = ref<LadderAdminPage<LadderAdminPlayer>>()
const matches = ref<LadderAdminPage<LadderAdminBattle>>()
const loading = ref(false)
const placementMatches = ref(5)
const initialRating = ref(1000)
const selected = ref<{ id: number; username: string }>()

watch([tab, playerPage, matchPage, search, placement, selected], async (_, __, onCleanup) => {
  let current = true
  onCleanup(() => { current = false })
  loading.value = true
  try {
    if (tab.value === 'players') {
      const result = await getLadderAdminPlayers({
        page: playerPage.value, search: search.value, placement: placement.value,
      })
      if (current) {
        players.value = result.page
        placementMatches.value = result.placementMatches
        initialRating.value = result.initialRating
      }
    } else {
      const result = await getLadderAdminMatches({ page: matchPage.value, userId: selected.value?.id })
      if (current) matches.value = result
    }
  } catch {
    // Errors are shown by the API interceptor.
  } finally {
    if (current) loading.value = false
  }
}, { immediate: true })

function submitSearch() {
  playerPage.value = 1
  search.value = draftSearch.value
}

function showMatches(player?: { id: number; username: string }) {
  selected.value = player
  matchPage.value = 1
  tab.value = 'matches'
}

function scoreChange(p: LadderAdminParticipant) {
  const change = p.delta == null ? '—' : p.delta > 0 ? `+${p.delta}` : String(p.delta)
  return p.oldRating == null || p.newRating == null
    ? change : `${p.oldRating} → ${p.newRating}（${change}）`
}
</script>

<template>
  <div class="ladder-manage">
    <h1>天梯管理</h1>
    <el-tabs v-model="tab">
      <el-tab-pane label="玩家积分" name="players">
        <form class="filters" @submit.prevent="submitSearch">
          <el-input v-model="draftSearch" placeholder="搜索用户名或用户 ID" clearable @clear="submitSearch" />
          <el-select v-model="placement" aria-label="定级状态" @change="playerPage = 1">
            <el-option label="全部玩家" value="all" />
            <el-option label="已定级" value="ranked" />
            <el-option label="未定级" value="placement" />
            <el-option label="未对战" value="unplayed" />
          </el-select>
          <el-button native-type="submit">搜索</el-button>
        </form>
        <el-table v-loading="loading" :data="players?.items ?? []" empty-text="没有符合条件的玩家">
          <el-table-column label="用户" min-width="160">
            <template #default="{ row }"><UserName :user-id="row.id" :name="row.username" plain /> <span class="muted">#{{ row.id }}</span></template>
          </el-table-column>
          <el-table-column label="天梯分" min-width="100">
            <template #default="{ row }">{{ row.rating ?? initialRating }}</template>
          </el-table-column>
          <el-table-column label="定级进度" min-width="150">
            <template #default="{ row }">
              <el-tag v-if="row.matches >= placementMatches" type="success" effect="plain">已定级</el-tag>
              <el-tag v-else-if="row.matches > 0" type="warning" effect="plain">未定级 · {{ row.matches }}/{{ placementMatches }}</el-tag>
              <el-tag v-else type="info" effect="plain">未对战 · 初始分</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="matches" label="结算场次" min-width="100" />
          <el-table-column label="最近结算" min-width="170">
            <template #default="{ row }">{{ row.updatedAt ? formatDateTime(row.updatedAt) : '—' }}</template>
          </el-table-column>
          <el-table-column label="操作" min-width="105">
            <template #default="{ row }">
              <el-button link type="primary" @click="showMatches({ id: row.id, username: row.username })">对战记录</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination v-model:current-page="playerPage" :page-size="players?.size ?? 30"
          :total="players?.total ?? 0" layout="total, prev, pager, next" />
      </el-tab-pane>
      <el-tab-pane label="对战记录" name="matches">
        <div v-if="selected" class="filters">
          <span><UserName :user-id="selected.id" :name="selected.username" plain /> 的对战记录</span>
          <el-button text type="primary" @click="showMatches()">查看全部</el-button>
        </div>
        <el-table v-loading="loading" :data="matches?.items ?? []" empty-text="暂无对战记录">
          <el-table-column prop="id" label="场次" width="85" />
          <el-table-column label="题目" min-width="170">
            <template #default="{ row }">{{ row.pid }} · {{ row.title }}</template>
          </el-table-column>
          <el-table-column label="双方与积分变化" min-width="245">
            <template #default="{ row }">
              <div v-for="p in [row.a, row.b]" :key="p.id" class="participant">
                <UserName :user-id="p.id" :name="p.username" plain />
                <span>{{ scoreChange(p) }}</span>
                <el-button link type="primary" @click="showMatches(p)">对战记录</el-button>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="结果" min-width="145">
            <template #default="{ row }">
              <div><template v-if="row.winner === 'A' || row.winner === 'B'">
                <UserName :user-id="row.winner === 'A' ? row.a.id : row.b.id" :name="row.winner === 'A' ? row.a.username : row.b.username" plain /> 胜
              </template>
              <template v-else>{{ row.winner === 'draw' ? '平局' : row.settledAt ? '已结束' : '进行中' }}</template></div>
              <span v-if="row.reason" class="muted">{{ row.reason }}</span>
            </template>
          </el-table-column>
          <el-table-column label="开始时间" min-width="170">
            <template #default="{ row }">{{ formatDateTime(row.startedAt) }}</template>
          </el-table-column>
        </el-table>
        <el-pagination v-model:current-page="matchPage" :page-size="matches?.size ?? 30"
          :total="matches?.total ?? 0" layout="total, prev, pager, next" />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.ladder-manage h1 { margin: 0 0 12px; }
.filters { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; margin-bottom: 12px; }
.filters .el-input { width: min(100%, 260px); }
.filters .el-select { width: 132px; }
.participant { display: flex; gap: 8px; align-items: baseline; }
.muted { color: var(--oj-text-muted); font-size: 12px; }
.el-pagination { margin-top: 14px; }
</style>
