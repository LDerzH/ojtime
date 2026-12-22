<script lang="ts">
interface RankPerson {
  userId: number
  username: string
  realname?: string | null
  rank: number
  teacher?: boolean
  clazzName?: string | null
}
</script>

<script setup lang="ts" generic="T extends RankPerson">
import UserName from '@/components/UserName.vue'
import { rankDisplayName } from '@/utils/format'

defineProps<{ rows: T[]; rankLabel: string; showAccount?: boolean }>()
defineSlots<{ result(props: { row: T }): unknown; detail?(props: { row: T }): unknown }>()
</script>

<template>
  <ol class="compact-ranking" :aria-label="rankLabel">
    <li v-for="row in rows" :key="row.userId">
      <div class="identity">
        <span class="rank oj-num" :class="{ podium: row.rank <= 3 }" :aria-label="rankLabel + row.rank">#{{ row.rank }}</span>
        <div class="name">
          <UserName :user-id="row.userId" :name="rankDisplayName(row)" hide-badges />
          <el-tag v-if="row.teacher" size="small" type="info" effect="plain">教师</el-tag>
          <small v-if="row.clazzName">{{ row.clazzName }}</small>
          <small v-else-if="showAccount && row.realname">@<UserName :user-id="row.userId" :name="row.username" plain /></small>
        </div>
        <div class="result"><slot name="result" :row="row" /></div>
      </div>
      <slot name="detail" :row="row" />
    </li>
  </ol>
</template>

<style scoped>
.compact-ranking { list-style: none; margin: 0; padding: 0; font-size: 14px; }
li { padding: 14px 0; border-top: 1px solid var(--oj-border); }
li:first-child { border: none; padding-top: 3px; }
li:last-child { padding-bottom: 3px; }
.identity { display: grid; align-items: center; grid-template-columns: auto minmax(0,1fr) auto; gap: 10px; }
.rank { min-width: 2.2em; color: var(--oj-text-secondary); }
.podium { color: var(--oj-accent); font-weight: 700; }
.name { line-height: 1.45; overflow-wrap: anywhere; min-width: 0; }
.name :deep(a), .name :deep(.user-name) { max-width: 100%; white-space: normal; overflow-wrap: anywhere; }
.name .el-tag { margin-left: 5px; }
.name small, .result :deep(small) { display: block; color: var(--oj-text-secondary); font-size: 12px; margin-top: 3px; }
.result { text-align: right; color: var(--oj-text); font-variant-numeric: tabular-nums; }
.result :deep(strong) { font-size: 17px; }
</style>
