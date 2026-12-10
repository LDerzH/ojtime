<script setup lang="ts">
/**
 * 学生端 · 我的知识点地图（/plan/my-map，权限 plan.use）。
 *
 * 四态四色网格；每点展示服务端生成的 hintText 原文（不在前端重算差额），
 * retest 态额外展示到期时间。一次拉全量（知识点 40~60 个，后端一次返回）。
 */
import { computed, onMounted, ref } from 'vue'
import { Right, Refresh } from '@element-plus/icons-vue'
import { getMyMap, type MyMapKp } from '@/api/plan'
import {
  KP_STATE_LABEL,
  KP_STATE_STYLE,
  type KpState,
} from '@/constants/plan'
import { formatDateTime } from '@/utils/format'

const loading = ref(false)
const rows = ref<MyMapKp[]>([])

const sorted = computed(() =>
  [...rows.value].sort((a, b) => a.sortOrder - b.sortOrder || a.kpId - b.kpId),
)

/** 四态计数（顶部概览） */
const counts = computed(() => {
  const c: Record<string, number> = { unlearned: 0, learning: 0, retest: 0, mastered: 0 }
  for (const r of rows.value) c[r.state] = (c[r.state] ?? 0) + 1
  return c
})

async function load() {
  loading.value = true
  try {
    rows.value = await getMyMap()
  } catch {
    // 拦截器统一提示
  } finally {
    loading.value = false
  }
}

onMounted(load)

function stateOf(s: string): KpState {
  return (['unlearned', 'learning', 'retest', 'mastered'].includes(s) ? s : 'unlearned') as KpState
}

function styleOf(s: string) {
  return KP_STATE_STYLE[stateOf(s)]
}
</script>

<template>
  <div class="my-map vpage">
    <div class="page-head">
      <div>
        <div class="oj-eyebrow">knowledge.map</div>
        <h1 class="page-title">我的知识点地图</h1>
        <p class="page-sub">
          已掌握 <b class="oj-num">{{ counts.mastered }}</b> · 学习中
          <b class="oj-num">{{ counts.learning }}</b> · 待复测
          <b class="oj-num">{{ counts.retest }}</b> · 未学
          <b class="oj-num">{{ counts.unlearned }}</b>
        </p>
      </div>
      <div class="head-actions">
        <router-link class="el-button el-button--default" to="/plan/today">
          返回今日任务
          <el-icon class="el-icon--right"><Right /></el-icon>
        </router-link>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <!-- 图例 -->
    <div class="legend">
      <span
        v-for="(label, key) in KP_STATE_LABEL"
        :key="key"
        class="legend-item"
        :style="{
          backgroundColor: KP_STATE_STYLE[key as KpState].bg,
          color: KP_STATE_STYLE[key as KpState].color,
          borderColor: KP_STATE_STYLE[key as KpState].border,
        }"
      >
        {{ label }}
      </span>
    </div>

    <el-card v-loading="loading" shadow="never">
      <div v-if="sorted.length" class="kp-grid">
        <div
          v-for="kp in sorted"
          :key="kp.kpId"
          class="kp-card"
          :style="{
            backgroundColor: styleOf(kp.state).bg,
            borderColor: styleOf(kp.state).border,
          }"
        >
          <div class="kp-card-head">
            <span class="kp-name" :style="{ color: styleOf(kp.state).color }">{{ kp.name }}</span>
            <span class="kp-state" :style="{ color: styleOf(kp.state).color }">
              {{ KP_STATE_LABEL[stateOf(kp.state)] }}
            </span>
          </div>

          <p class="kp-hint">{{ kp.hintText || '—' }}</p>

          <div class="kp-meta">
            <span>自己做出 <b class="oj-num">{{ kp.solved }}</b> 题</span>
            <span>提高 <b class="oj-num">{{ kp.solvedAdv }}</b> 题</span>
          </div>
          <div v-if="kp.state === 'retest' && kp.retestDueAt" class="kp-due">
            复测到期：{{ formatDateTime(kp.retestDueAt) }}
          </div>
        </div>
      </div>
      <el-empty v-else-if="!loading" description="暂无知识点，请等待老师维护学习规划" />
    </el-card>
  </div>
</template>

<style scoped>
.my-map {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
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

.head-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.legend {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.legend-item {
  padding: 4px 14px;
  border: 1px solid;
  border-radius: 999px;
  font-size: 13px;
}

.kp-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(280px, 100%), 1fr));
  gap: 14px;
}

.kp-card {
  border: 1px solid;
  border-radius: 8px;
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.kp-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.kp-name {
  font-weight: 700;
  font-size: 15px;
}

.kp-state {
  font-size: 12px;
  font-weight: 600;
  flex-shrink: 0;
}

.kp-hint {
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
  color: var(--oj-text-secondary);
  min-height: 40px;
}

.kp-meta {
  display: flex;
  gap: 14px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.kp-due {
  font-size: 12px;
  color: var(--el-color-warning-dark-2);
}
</style>
