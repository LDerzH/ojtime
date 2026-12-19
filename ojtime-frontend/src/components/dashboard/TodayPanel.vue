<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ArrowRight, Calendar, EditPen, Notebook, Reading, Refresh, Tickets, Trophy } from '@element-plus/icons-vue'
import { getOverview, type DashboardOverview, type Deadline } from '@/api/dashboard'
import RLink from '@/components/RLink.vue'
import { useSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'
import { formatDateTime } from '@/utils/format'

defineProps<{ picking: boolean }>()
defineEmits<{ practice: [] }>()
const user = useUserStore()
const settings = useSettingsStore()
const teacher = computed(() => user.isTeacherIdentity)
const overview = ref<DashboardOverview>()
const loading = ref(false)
const failed = ref(false)
const showAll = ref(false)
const now = ref(new Date())
const date = computed(() => [
  now.value.toLocaleDateString('zh-CN', { month: 'long', day: 'numeric' }),
  now.value.toLocaleDateString('zh-CN', { weekday: 'short' }),
].join(' · '))
const reviews = computed(() => overview.value?.reviews ?? [])
const tasks = computed(() => overview.value?.deadlines ?? [])
const practice = computed(() => overview.value?.practice)
const specialty = computed(() => settings.moduleEnabled('specialtyTraining.enabled') && user.can('training.view'))
const training = computed(() => specialty.value ? overview.value?.training : undefined)
const empty = computed(() => !reviews.value.length && !tasks.value.length && !practice.value && !training.value)
const shortcuts = computed(() => {
  const links: { title: string; to: string }[] = []
  if (user.can('problem.view')) links.push({ title: '题库', to: '/problems' })
  if (user.can('contest.view')) links.push({ title: '比赛与作业', to: '/contests' })
  if (user.can('training.view')) links.push({ title: '题单', to: '/training' })
  if (specialty.value) {
    const manage = teacher.value && user.can('training.create')
    links.push({ title: '专项训练', to: manage ? '/admin/specialty-training' : '/specialty-training' })
  }
  if (teacher.value && user.hasAnyManagement) links.push({ title: '管理中心', to: '/admin' })
  else if (user.can('record.view.self')) links.push({ title: '我的提交', to: '/records' })
  return links
})

function timing(task: Deadline) {
  const upcoming = task.state === 'upcoming'
  const when = upcoming ? task.beginAt : task.endAt
  if (!when) return '进行中'
  const text = formatDateTime(when)
  const stamp = text.startsWith(`${now.value.getFullYear()}-`) ? text.slice(5) : text
  return `${stamp} ${upcoming ? '开始' : task.state === 'ended' ? '已截止' : '截止'}`
}

function detail(task: Deadline) {
  const feedback = overview.value?.feedback
  if (feedback && task.id === feedback.homeworkId) {
    return `${feedback.students} 人已提交`
  }
  if (task.submitted != null) return `已提交 ${task.submitted} / ${task.problemCount} 题`
  return task.problemCount ? `共 ${task.problemCount} 题` : ''
}

function goTo(task: Deadline) {
  return overview.value?.feedback?.homeworkId === task.id ? `/contests/${task.id}/ranking` : `/contests/${task.id}`
}

async function load() {
  if (loading.value) return
  loading.value = true
  failed.value = false
  now.value = new Date()
  try {
    overview.value = await getOverview()
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

function onReturn() {
  if (!document.hidden && Date.now() - now.value.getTime() > 300_000) void load()
}

onMounted(() => {
  void load()
  document.addEventListener('visibilitychange', onReturn)
})
onBeforeUnmount(() => document.removeEventListener('visibilitychange', onReturn))
</script>

<template>
  <section class="today" aria-labelledby="today-title">
    <header>
      <div class="heading">
        <div class="date"><Calendar aria-hidden="true" />{{ date }}</div>
        <h1 id="today-title">{{ teacher ? '教学安排' : '我的学习' }}</h1>
      </div>
      <div class="actions">
        <button class="reload" title="刷新安排" aria-label="刷新安排" :disabled="loading" @click="load">
          <Refresh aria-hidden="true" />
        </button>
        <RLink v-if="teacher && user.can('clazz.member')" class="primary" to="/attendance">班级签到</RLink>
        <el-button v-else-if="!teacher && user.can('problem.view')" type="primary" :loading="picking" @click="$emit('practice')">随机一题</el-button>
      </div>
    </header>
    <div class="agenda" :aria-busy="loading">
      <p v-if="failed" role="status" class="message">
        暂时无法读取安排。<button class="more" @click="load">重新加载</button>
      </p>
      <p v-else-if="!overview && loading" role="status" class="message">正在读取安排…</p>
      <p v-else-if="empty" class="message">
        <template v-if="teacher">暂无待处理的教学安排。</template>
        <template v-else-if="user.can('problem.view')">暂无新的学习安排。可以从题库选一道题练习。</template>
        <template v-else>暂无学习安排。</template>
      </p>
      <template v-else>
        <RLink
          v-for="review in (showAll ? reviews : reviews.slice(0, 1))"
          :key="review.clazzId" class="item review"
          :to="{ path: '/attendance', query: { clazz: review.clazzId, review: 'pending' } }"
        >
          <span class="kind"><Tickets aria-hidden="true" />请假</span>
          <span class="name">{{ review.name }}</span>
          <span class="meta">{{ review.pending }} 条待审核</span>
          <ArrowRight class="arrow" aria-hidden="true" />
        </RLink>
        <button v-if="reviews.length > 1" class="more classes" :aria-expanded="showAll" @click="showAll = !showAll">
          {{ showAll ? '收起其他班级' : `还有 ${reviews.length - 1} 个班待审核，展开查看` }}
        </button>
        <RLink v-for="task in tasks" :key="task.id" :to="goTo(task)" class="item">
          <span v-if="task.kind === 'homework'" class="kind"><Notebook aria-hidden="true" />作业</span>
          <span v-else class="kind"><Trophy aria-hidden="true" />比赛</span>
          <span class="main">
            <span class="name">{{ task.title }}</span>
            <span v-if="detail(task)" class="note">
              {{ detail(task) }}
              <span v-if="overview?.feedback?.homeworkId === task.id && overview.feedback.pid" class="difficulty">
                {{ overview.feedback.pid }} 有 {{ overview.feedback.struggling }} 人尝试后未通过
              </span>
            </span>
          </span>
          <span class="meta" :class="{ deadline: task.endAt && task.state === 'running' }">{{ timing(task) }}</span>
          <ArrowRight class="arrow" aria-hidden="true" />
        </RLink>
        <RLink v-if="training" :to="`/specialty-training/${training.id}`" class="item">
          <span class="kind"><Reading aria-hidden="true" />专项</span>
          <span class="main">
            <span class="name">{{ training.title }}</span>
            <span class="note">{{ training.stageTitle }}</span>
          </span>
          <span class="meta">第 {{ training.stage }} / {{ training.stages }} 关</span>
          <ArrowRight class="arrow" aria-hidden="true" />
        </RLink>
        <RLink v-if="practice" :to="`/problems/${encodeURIComponent(practice.pid)}`" class="item">
          <span class="kind"><EditPen aria-hidden="true" />练习</span>
          <span class="name">{{ practice.pid }} · {{ practice.title }}</span>
          <span class="meta">继续练习</span>
          <ArrowRight class="arrow" aria-hidden="true" />
        </RLink>
      </template>
    </div>
    <nav v-if="shortcuts.length" aria-label="常用入口">
      <RLink v-for="link in shortcuts" :key="link.to" :to="link.to">{{ link.title }}</RLink>
    </nav>
  </section>
</template>

<style scoped>
.today {
  display: flex;
  flex-direction: column;
  min-width: 0;
  align-self: stretch;
  color: var(--oj-text);
  background: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  --inset: clamp(18px, 2.5vw, 32px);
}
header, .actions, .date, .kind, .reload, .primary, nav { display: flex; align-items: center; }
header { padding: 22px var(--inset) 16px; justify-content: space-between; gap: 8px; }
h1 { font: bold clamp(24px, 2.5vw, 32px)/1.25 var(--oj-font-serif); margin: 6px 0 0; }
.date { font-size: 13px; gap: 6px; color: var(--oj-text-secondary); }
svg { width: 1.15em; height: 1.15em; flex-shrink: 0; }
.actions { gap: 8px; }
.reload, .more { cursor: pointer; background: transparent; border: none; font: inherit; }
.reload { color: var(--oj-text-secondary); width: 34px; height: 34px; justify-content: center; }
.reload:disabled { opacity: .55; cursor: wait; }
a.primary {
  font-size: 14px;
  background: var(--el-color-primary);
  color: var(--oj-card-bg);
  padding: 0 16px;
  height: 34px;
  border-radius: 4px;
}
a.primary:hover { background: var(--el-color-primary-dark-2); }
.agenda { flex: 1; margin: 0 var(--inset); padding-bottom: 8px; }
.item {
  min-width: 0;
  display: grid;
  grid-template-columns: 68px minmax(0, 1fr) auto 16px;
  align-items: center;
  gap: 12px;
  border-top: 1px solid var(--oj-border);
  padding: 13px 0;
  font-size: 15px;
  line-height: 1.5;
}
.kind { color: var(--oj-text-secondary); font-size: 14px; gap: 9px; }
.kind svg { color: var(--oj-text-secondary); }
.main { min-width: 0; display: grid; gap: 3px; }
.name { font-weight: 600; overflow-wrap: anywhere; }
.difficulty { display: inline-block; }
.difficulty::before { content: ' · '; white-space: pre; }
.note, .meta, .message { color: var(--oj-text-secondary); font-size: 13px; overflow-wrap: anywhere; }
.meta { font-variant-numeric: tabular-nums; }
.arrow { font-size: 13px; color: var(--oj-text-secondary); justify-self: end; }
.message { border-top: 1px solid var(--oj-border); margin: 0; padding: 24px 0; line-height: 1.8; font-size: 15px; }
.review .meta, .deadline, .more, .reload:hover, nav a:hover, .item:hover :is(.name,.arrow) { color: var(--oj-accent); }
.review .meta { font-weight: bold; }
.more { font-size: 14px; padding: 4px; }
.classes { margin: -5px 0 8px 76px; }
nav { padding: 4px var(--inset); gap: 0 24px; flex-wrap: wrap; background: var(--oj-bg); border-top: 1px solid var(--oj-border); }
nav a { font-size: 14px; padding: 12px 0; color: var(--oj-text-secondary); }
@media (max-width: 640px) {
  .today { --inset: 15px; }
  header { padding-block: 16px 14px; }
  .actions { gap: 2px; }
  .item { grid-template-columns: 44px minmax(0, 1fr) 14px; gap: 3px 8px; padding-block: 12px; }
  .kind { align-self: start; font-size: 13px; margin-top: 2px; color: var(--oj-text-secondary); }
  .kind svg { display: none; }
  .difficulty { display: block; }
  .difficulty::before { content: none; }
  .meta { grid-column: 2; }
  .arrow { grid-column: 3; grid-row: 1 / span 2; }
  .classes { margin-left: 48px; }
  nav { gap: 0 5px; justify-content: space-between; }
  nav a { font-size: clamp(13px, 3.8vw, 14px); padding-block: 12px; }
}
</style>
