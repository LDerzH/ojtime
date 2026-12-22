<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import MyStatusTag from '@/components/MyStatusTag.vue'
import RLink from '@/components/RLink.vue'
import type { ProblemListItemVO } from '@/types/api'
import { difficultyTagStyle } from '@/utils/format'

defineProps<{ items: ProblemListItemVO[]; staff: boolean; loading: boolean; total: number }>()
const kinds: Record<string, string> = {
  spj: 'SPJ', interactive: '交互题', objective: '客观题', answer: '提交答案', grader: '函数式交互',
}
</script>

<template>
  <section v-loading="loading" class="compact-bank" aria-label="题目列表">
    <div class="result-count">共 {{ total }} 道题</div>
    <p v-if="!loading && !items.length" class="no-results">未找到题目，试试其他关键词或重置筛选。</p>
    <article v-for="item in items" :key="item.id">
      <div class="meta">
        <span class="pid oj-num">{{ item.pid }}</span>
        <el-tag v-if="item.difficulty != null" size="small" effect="dark" :style="difficultyTagStyle(item.difficulty)">
          难度 {{ item.difficulty }}
        </el-tag>
        <span v-if="kinds[item.type]">{{ kinds[item.type] }}</span>
        <span v-if="staff && !item.isPublic">已隐藏</span>
        <MyStatusTag v-if="item.myStatus" class="mine" :status="item.myStatus" :problem-id="item.id"
          :ppid="item.pid" :ptitle="item.title" />
      </div>
      <RLink :to="`/problems/${encodeURIComponent(item.pid)}`" class="problem-title">{{ item.title }}</RLink>
      <div v-if="item.tags?.length" class="meta tags">
        <span v-for="tag in item.tags" :key="tag">{{ tag }}</span>
      </div>
      <div class="meta stats">
        <span>AC {{ item.acCount ?? 0 }} / 尝试 {{ item.submitCount ?? 0 }}</span>
        <UserName v-if="item.ownerName" :user-id="item.ownerId" :name="item.ownerRealname || item.ownerName" class="owner" plain />
      </div>
    </article>
  </section>
</template>

<style scoped>
.compact-bank { min-height: 88px; font-size: 13px; color: var(--oj-text-secondary); }
.result-count { font-size: 12px; color: var(--oj-text-muted); margin-bottom: 8px; }
article { padding: 15px 0; border-top: 1px solid var(--oj-border); overflow-wrap: anywhere; }
article:last-child { padding-bottom: 4px; }
.meta { display: flex; align-items: center; flex-wrap: wrap; gap: 6px 10px; }
.pid { font-weight: 600; color: var(--oj-accent); letter-spacing: .035em; }
.mine, .owner { margin-left: auto; }
.problem-title { display: block; color: var(--oj-text); font-size: 17px; line-height: 1.5; font-weight: 650; padding: 7px 0; }
.problem-title:active, .problem-title:focus-visible { color: var(--oj-accent); }
.tags { margin: 1px 0 9px; gap: 5px; }
.tags span { padding: 2px 7px; background: var(--el-fill-color); border-radius: 4px; font-size: 12px; }
.stats, .owner { font-size: 12px; color: var(--oj-text-secondary); }
.no-results { text-align: center; padding: 22px 0; }
</style>
