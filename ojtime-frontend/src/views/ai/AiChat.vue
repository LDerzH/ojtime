<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Delete, MagicStick } from '@element-plus/icons-vue'
import type { AiStatusVO } from '@/types/api'
import AiChatCore from '@/components/AiChatCore.vue'

/**
 * `/ai` 深链页：保留为「独立整页答疑」入口（顶栏导航已移除，仅深链/兜底可达）。
 * 聊天逻辑全部复用 <AiChatCore>。
 */
const route = useRoute()

/** 提问关联的题目（从 ?problemId= 进入） */
const problemId = computed(() => {
  const raw = route.query.problemId
  const id = raw != null ? Number(raw) : NaN
  return Number.isInteger(id) && id > 0 ? id : null
})
const problemPid = computed(() => (typeof route.query.pid === 'string' ? route.query.pid : ''))

// 由核心组件上抛的状态（用于顶部标题栏）
const provider = ref('')
const chatCount = ref(0)
const aiStatus = ref<AiStatusVO | null>(null)

const coreRef = ref<InstanceType<typeof AiChatCore> | null>(null)
</script>

<template>
  <div class="ai-page">
    <el-card shadow="never" class="ai-card">
      <!-- 顶部：标题 + 剩余次数 -->
      <template #header>
        <div class="ai-head">
          <div class="ai-head-left">
            <span class="ai-title">
              <el-icon><MagicStick /></el-icon>
              AI 答疑
            </span>
            <span class="ai-sub">讲思路、看代码、解释概念，但不直接给完整题解</span>
          </div>
          <div class="ai-head-right">
            <span v-if="aiStatus" class="ai-remain">今日剩余 {{ aiStatus.remainToday }} 次</span>
            <el-tag
              v-if="provider"
              size="small"
              effect="plain"
              type="success"
              class="provider-tag"
            >
              当前应答模型：{{ provider }}
            </el-tag>
            <el-button text size="small" @click="coreRef?.openHistory()">历史记录</el-button>
            <el-button
              v-if="chatCount > 0"
              text
              size="small"
              :icon="Delete"
              @click="coreRef?.clearChat()"
            >
              清空
            </el-button>
          </div>
        </div>
      </template>

      <AiChatCore
        ref="coreRef"
        :problem-id="problemId"
        :pid="problemPid"
        show-sidebar
        @provider="(p) => (provider = p)"
        @chat-count="(n) => (chatCount = n)"
        @status="(s) => (aiStatus = s)"
      />
    </el-card>
  </div>
</template>

<style scoped>
.ai-page {
  max-width: 1180px;
  margin: 0 auto;
}

.ai-card :deep(.el-card__body) {
  display: flex;
  flex-direction: column;
  padding: 0;
}

.ai-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.ai-remain {
  font-size: 12px;
  color: var(--oj-text-muted);
  white-space: nowrap;
  margin-right: 4px;
}

.ai-head-left {
  display: flex;
  align-items: baseline;
  gap: 10px;
  min-width: 0;
}

.ai-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-family: var(--oj-font-serif);
  font-size: 18px;
  font-weight: 700;
  color: var(--oj-text);
}

.ai-sub {
  font-size: 12.5px;
  color: var(--oj-text-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-head-right {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 8px;
}

.provider-tag {
  font-size: 12px;
}

@media (max-width: 768px) {
  .ai-sub {
    display: none;
  }
}
</style>
