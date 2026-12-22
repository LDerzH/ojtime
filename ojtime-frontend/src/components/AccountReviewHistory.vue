<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { ref } from 'vue'
import { listAccountReviewHistory, type AccountReviewEntry, type AccountReviewKind } from '@/api/moderationHistory'
import { formatDateTime } from '@/utils/format'

const props = defineProps<{ kind: AccountReviewKind; admin?: boolean }>()
const visible = ref(false)
const loading = ref(false)
const failed = ref(false)
const more = ref(false)
const userId = ref<number>()
const subjectId = ref<number>()
const entries = ref<AccountReviewEntry[]>([])
let request = 0

const titles = { realname: '实名审核记录', avatar: '头像审核记录', reply: '回复审核记录', pm: '私信审核记录' }
const actionLabels = { approve: '审核通过', reject: '审核驳回', fill: '代填并通过', restore: '恢复头像', auto: 'AI 复审通过' }

async function load() {
  const current = ++request
  loading.value = true
  failed.value = false
  try {
    const data = await listAccountReviewHistory(props.kind, entries.value.at(-1)?.id ?? 0, !!props.admin, userId.value, subjectId.value)
    if (current !== request) return
    more.value = data.length > 20
    entries.value.push(...data.slice(0, 20))
  } catch {
    if (current === request) failed.value = true
  } finally {
    if (current === request) loading.value = false
  }
}

function open(id?: number, subject?: number) {
  userId.value = id
  subjectId.value = subject
  entries.value = []
  more.value = false
  visible.value = true
  void load()
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" :title="titles[kind]"
    width="min(720px, 95vw)" destroy-on-close>
    <div v-loading="loading">
      <el-table :data="entries" :empty-text="failed ? '审核记录加载失败' : '暂无审核记录'" max-height="440">
        <el-table-column v-if="admin" label="用户" min-width="110">
          <template #default="{ row }"><UserName :user-id="row.userId" :name="row.username ?? '用户'" plain /> #{{ row.userId }}</template>
        </el-table-column>
        <el-table-column v-if="kind === 'reply' || kind === 'pm'" label="编号" min-width="85">
          <template #default="{ row }">#{{ row.subjectId }}</template>
        </el-table-column>
        <el-table-column label="处理结果" min-width="110">
          <template #default="{ row }">{{ kind === 'avatar' && row.action === 'reject' ? '头像下架' : actionLabels[row.action as AccountReviewEntry['action']] }}</template>
        </el-table-column>
        <el-table-column label="原因" min-width="180">
          <template #default="{ row }">
            {{ row.reason || (row.action === 'reject' ? '未记录具体原因' : '—') }}
          </template>
        </el-table-column>
        <el-table-column label="时间" min-width="165">
          <template #default="{ row }">{{ formatDateTime(row.occurredAt) }}</template>
        </el-table-column>
      </el-table>
      <el-button v-if="failed || more" :loading="loading" @click="load">
        {{ failed ? '重试' : '查看更多' }}
      </el-button>
    </div>
  </el-dialog>
</template>
