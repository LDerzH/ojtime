<script setup lang="ts">
import { ref } from 'vue'
import { listSolutionReviewHistory, type SolutionReviewEvent } from '@/api/solution'
import MarkdownView from '@/components/MarkdownView.vue'
import { formatDateTime } from '@/utils/format'

const visible = ref(false)
const loading = ref(false)
const failed = ref(false)
const more = ref(false)
const solutionId = ref(0)
const events = ref<SolutionReviewEvent[]>([])
let request = 0

const statuses = { pending: '待审核', approved: '已通过', rejected: '已驳回' }
const actions = { submitted: '提交送审', revised: '更新待审内容', decision: '审核决定', legacy: '功能启用前保存的当前版本' }

async function load() {
  const current = ++request
  loading.value = true
  failed.value = false
  try {
    const data = await listSolutionReviewHistory(solutionId.value, events.value.at(-1)?.id ?? 0)
    if (current !== request) return
    more.value = data.length > 10
    events.value.push(...data.slice(0, 10))
  } catch {
    if (current === request) failed.value = true
  } finally {
    if (current === request) loading.value = false
  }
}

function open(id: number) {
  solutionId.value = id
  events.value = []
  more.value = false
  visible.value = true
  void load()
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" :title="`题解 #${solutionId} · 送审记录`" width="min(780px, 95vw)" destroy-on-close>
    <div v-loading="loading" class="history">
      <el-empty v-if="!loading && !failed && !events.length" description="暂无送审记录" />
      <el-collapse>
        <el-collapse-item v-for="event in events" :key="event.id" :name="event.id">
          <template #title>
            <span class="event-title">第 {{ event.round }} 轮 · {{ actions[event.action] }} · {{ statuses[event.status] }}</span>
          </template>
          <p>{{ formatDateTime(event.occurredAt) }}</p>
          <h4 v-if="event.title">{{ event.title }}</h4>
          <p v-if="event.problemId">关联题目 #{{ event.problemId }}</p>
          <p v-if="event.status === 'rejected'" class="reason">驳回原因：{{ event.reason || '未记录具体原因' }}</p>
          <template v-if="event.content !== null">
            <MarkdownView :content="event.content" />
            <details>
              <summary>查看 Markdown 原文</summary>
              <pre>{{ event.content }}</pre>
            </details>
          </template>
          <p v-else>这条旧审核记录没有保存当时的正文。</p>
        </el-collapse-item>
      </el-collapse>
      <el-button v-if="failed || more" :loading="loading" @click="load">
        {{ failed ? '加载失败，重试' : '查看更多' }}
      </el-button>
    </div>
  </el-dialog>
</template>

<style scoped>
.history { min-height: 64px; }
.event-title { line-height: 1.4; text-align: left; }
.reason, pre { white-space: pre-wrap; overflow-wrap: anywhere; }
.reason { color: var(--el-color-danger); }
</style>
