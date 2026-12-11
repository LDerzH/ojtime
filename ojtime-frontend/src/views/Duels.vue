<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Aim, Clock, DataAnalysis, Flag, Reading, Trophy } from '@element-plus/icons-vue'
import request from '@/api/request'
import { getLadderMe } from '@/api/ladder'
import CodeEditor from '@/components/CodeEditor.vue'
import MarkdownView from '@/components/MarkdownView.vue'
import RLink from '@/components/RLink.vue'
import UserName from '@/components/UserName.vue'
import { useSettingsStore } from '@/stores/settings'

interface Attempt {
  status: string
  passed: number
  cases: number
  submittedAt: string
}
interface Performance {
  accepted: boolean
  passed: number
  cases: number
  seconds: number
}
interface Match {
  id: number
  side: 'A' | 'B'
  difficulty: number
  opponentId: number
  opponent: string
  endsAt: string
  serverTime: string
  problem: { pid: string; title: string; content: string }
  attempts: Attempt[]
  outcome: null | {
    rating: { winner: 'A' | 'B' | 'draw' | 'void'; reason: string; deltaA: number; deltaB: number }
    a: Performance
    b: Performance
  }
}
interface State {
  enabled: boolean
  queuedDifficulty: number | null
  match: Match | null
}

const router = useRouter()
const settingsStore = useSettingsStore()
const difficulty = ref(2)
const state = ref<State>()
const rating = ref<number>()
const busy = ref(false)
const submitting = ref(false)
const loading = ref(true)
const failed = ref(false)
const code = ref('')
const language = ref('cpp')
const now = ref(Date.now())
const clockOffset = ref(0)
const lastError = ref('')
const match = computed(() => state.value?.match)
const queued = computed(() => state.value?.queuedDifficulty)
const outcome = computed(() => match.value?.outcome)
const latest = computed(() => match.value?.attempts[0])
const pending = computed(() => ['WAITING', 'JUDGING', 'COMPILING'].includes(latest.value?.status || ''))
const remaining = computed(() => Math.max(0, Math.ceil(
  (Date.parse(match.value?.endsAt || '') - now.value - clockOffset.value) / 1000,
) || 0))
const timerLabel = computed(() => formatDuration(remaining.value))
const delta = computed(() => match.value?.side === 'A' ? outcome.value?.rating.deltaA : outcome.value?.rating.deltaB)
const resultLabel = computed(() => {
  const winner = outcome.value?.rating.winner
  if (winner === 'void') return '本场取消'
  if (winner === 'draw') return '本场平局'
  return winner === match.value?.side ? '本场获胜' : '本场落败'
})
const performances = computed(() => {
  if (!outcome.value || !match.value) return []
  const mine = match.value.side === 'A' ? outcome.value.a : outcome.value.b
  const other = match.value.side === 'A' ? outcome.value.b : outcome.value.a
  return [{ label: '你', ...mine }, { label: '对手', ...other }]
})
const statusLabels: Record<string, string> = {
  WAITING: '排队中', COMPILING: '编译中', JUDGING: '评测中', AC: '全部通过', WA: '答案错误',
  TLE: '运行超时', MLE: '内存超限', RE: '运行错误', CE: '编译失败', SE: '评测异常',
}
let poll = 0
let clock = 0
let updating = false
let revision = 0

function formatDuration(seconds: number) {
  const total = Math.floor(seconds)
  return [Math.floor(total / 60), total % 60].map(value => String(value).padStart(2, '0')).join(':')
}

function apply(next: State) {
  if (next.match) {
    now.value = Date.now()
    clockOffset.value = Date.parse(next.match.serverTime) - now.value
  }
  if (next.queuedDifficulty) difficulty.value = next.queuedDifficulty
  state.value = next
  settingsStore.setDuelAvailability(next.enabled)
  if (!next.enabled && !next.match) void router.replace('/ladder')
}

async function refresh() {
  if (updating || busy.value) return
  updating = true
  const startedRevision = revision
  try {
    const next = await request.get<unknown, State>('/duels', {
      params: { matchId: match.value?.id },
    })
    if (revision === startedRevision) {
      apply(next)
      failed.value = false
    }
  } catch {
    if (revision === startedRevision) failed.value = true
  } finally {
    loading.value = false
    updating = false
  }
}

async function updateQueue(join: boolean) {
  busy.value = true
  revision++
  try {
    const next = join
      ? await request.post<unknown, State>('/duels/queue', null, { params: { difficulty: difficulty.value } })
      : await request.delete<unknown, State>('/duels/queue')
    apply(next)
    failed.value = false
  } catch {
    // 请求层显示错误，轮询会同步实际状态。
  } finally {
    busy.value = false
  }
}

async function submit() {
  if (!match.value || submitting.value || pending.value || !remaining.value || !code.value.trim()) return
  submitting.value = true
  lastError.value = ''
  try {
    await request.post('/duels/' + match.value.id + '/submissions', { language: language.value, code: code.value })
    await refresh()
  } catch (e) {
    lastError.value = e instanceof Error ? e.message : '提交失败'
  } finally {
    submitting.value = false
  }
}

async function loadRating() {
  try {
    rating.value = (await getLadderMe()).rating
  } catch { /* 请求层显示错误。 */ }
}

watch(() => match.value?.id, () => {
  code.value = ''
  lastError.value = ''
})
watch(() => outcome.value?.rating.winner, winner => {
  if (winner) void loadRating()
})

onMounted(() => {
  void refresh()
  void loadRating()
  poll = window.setInterval(refresh, 3000)
  clock = window.setInterval(() => { now.value = Date.now() }, 200)
})
onBeforeUnmount(() => {
  window.clearInterval(poll)
  window.clearInterval(clock)
})
</script>

<template>
  <main class="duels">
    <header class="duel-banner" :class="{ compact: match && !outcome }">
      <div class="banner-copy">
        <h1>双人对战</h1>
        <p>同题对决，率先通过即获胜。</p>
      </div>
      <div class="banner-rating">
        <el-icon><Trophy /></el-icon>
        <div><span>我的天梯分</span><strong>{{ rating ?? '—' }}</strong></div>
        <RLink to="/ladder">查看天梯 →</RLink>
      </div>
    </header>

    <el-alert v-if="failed" type="warning" :closable="false" title="暂时无法同步对战状态，正在重试。" />

    <div v-if="loading" class="panel lobby"><el-skeleton :rows="3" animated /></div>

    <template v-else>
      <section v-if="outcome && match" class="panel result" aria-live="polite">
        <div class="result-head">
          <div><h2>{{ resultLabel }}</h2><p>{{ outcome.rating.reason }} · {{ match.problem.title }}</p></div>
          <strong class="rating-change" :class="{ loss: (delta ?? 0) < 0 }">
            {{ (delta ?? 0) > 0 ? '+' : '' }}{{ delta ?? 0 }} <small>Elo</small>
          </strong>
        </div>
        <div class="result-players">
          <div v-for="player in performances" :key="player.label" class="player">
            <span>{{ player.label }}</span>
            <strong>{{ player.accepted ? '全部通过' : `通过 ${player.passed} 个测试点` }}</strong>
            <time v-if="player.accepted || player.passed > 0">{{ formatDuration(player.seconds) }}</time>
          </div>
        </div>
      </section>

      <div v-if="state?.enabled && (!match || outcome)" class="lobby-grid">
        <section class="panel lobby">
          <div class="section-icon"><el-icon><Aim /></el-icon></div>
          <h2>{{ queued ? '正在寻找对手' : '排位匹配' }}</h2>
          <p v-if="queued">正在匹配同样选择难度 {{ queued }} 的选手。请保持页面打开。</p>
          <p v-else>选择难度，匹配成功后双方会收到同一道随机题。</p>
          <div v-if="queued" class="search-status" role="status"><i /> 等待对手加入</div>
          <div v-else class="difficulty">
            <label for="duel-difficulty">题目难度</label>
            <el-input-number id="duel-difficulty" v-model="difficulty" :min="1" :max="10" />
          </div>
          <div class="lobby-actions">
            <el-button v-if="queued" size="large" :loading="busy" @click="updateQueue(false)">取消匹配</el-button>
            <el-button v-else type="primary" size="large" :disabled="failed" :loading="busy" @click="updateQueue(true)">
              {{ outcome ? '再来一场' : '开始匹配' }}
            </el-button>
          </div>
        </section>

        <aside class="panel rules">
          <h2>排位规则</h2>
          <dl>
            <div><el-icon><Clock /></el-icon><div><dt>15 分钟作答</dt><dd>以提交代码的时间计时，评测耗时不计入。</dd></div></div>
            <div><el-icon><Flag /></el-icon><div><dt>通过优先</dt><dd>双方都未通过时，比较通过的测试点数。同分比较达到该成绩的用时，双方零分则平局。</dd></div></div>
            <div><el-icon><DataAnalysis /></el-icon><div><dt>Elo 排位</dt><dd>根据胜负和双方赛前天梯分结算，初始分为 1000。</dd></div></div>
          </dl>
        </aside>
      </div>

      <template v-else-if="match && !outcome">
        <section class="panel match-bar">
          <div><span>对战 #{{ match.id }} · 难度 {{ match.difficulty }}</span>
            <strong>你 <small>对阵</small> <UserName :user-id="match.opponentId" :name="match.opponent" /></strong>
          </div>
          <div class="round-clock" :class="{ urgent: remaining <= 60 }">
            <el-icon><Clock /></el-icon> {{ remaining ? timerLabel : '结算中' }}
          </div>
        </section>

        <div class="arena">
          <article class="panel problem">
            <header class="pane-header"><el-icon><Reading /></el-icon><h2>{{ match.problem.pid }} {{ match.problem.title }}</h2></header>
            <div class="statement"><MarkdownView :content="match.problem.content" /></div>
          </article>

          <section class="panel submission">
            <header class="pane-header">
              <h2>提交代码</h2>
              <el-select v-model="language" aria-label="提交语言" class="language">
                <el-option label="C++" value="cpp" /><el-option label="Python" value="python" /><el-option label="Java" value="java" />
              </el-select>
            </header>
            <CodeEditor v-model="code" :language="language" :readonly="!remaining" height="380px" aria-label="对战代码" placeholder="在这里编写你的代码" />
            <div class="submit-bar">
              <small role="status">{{ lastError || (pending ? '代码正在评测' : '') }}</small>
              <el-button type="primary" :disabled="!remaining || pending || !code.trim()" :loading="submitting" @click="submit">
                提交评测
              </el-button>
            </div>
            <div v-if="match.attempts.length" class="attempts" aria-label="本场提交">
              <div v-for="(attempt, index) in match.attempts" :key="attempt.submittedAt" class="attempt">
                <span>第 {{ match.attempts.length - index }} 次提交</span>
                <strong :class="{ accepted: attempt.status === 'AC' }">{{ statusLabels[attempt.status] || attempt.status }}</strong>
                <span>{{ attempt.cases ? `${attempt.passed} / ${attempt.cases} 个测试点` : '—' }}</span>
              </div>
            </div>
          </section>
        </div>
      </template>
    </template>
  </main>
</template>

<style scoped>
.duels { max-width: 1400px; margin: 0 auto; padding: clamp(16px, 3vw, 40px); display: grid; gap: 18px; }
.duel-banner {
  position: relative; overflow: hidden; isolation: isolate;
  display: flex; justify-content: space-between; align-items: center; gap: 20px; flex-wrap: wrap;
  border-radius: 18px; padding: clamp(24px, 5vw, 58px);
  color: #eef5ff; background: radial-gradient(ellipse at 80% 10%, #30478a, transparent 58%), #101d3b;
}
.duel-banner::after {
  content: ''; position: absolute; inset: 0; z-index: -1;
  background: repeating-linear-gradient(122deg, transparent 0 32px, #bbcfff18 33px 34px, transparent 35px 59px);
  mask-image: linear-gradient(90deg, transparent 26%, #000);
}
.banner-copy h1 { font-size: clamp(32px, 5.3vw, 62px); letter-spacing: -.045em; margin: 0 0 10px; line-height: 1.06; }
.banner-copy p { margin: 0; color: #c4d3ef; }
.duel-banner.compact { padding: 14px 20px; gap: 12px; }
.compact .banner-copy h1 { font-size: 26px; margin: 0; }
.compact .banner-copy p { display: none; }
.compact .banner-rating { padding: 7px 12px; }
.compact .banner-rating strong { font-size: 19px; }
.banner-rating {
  display: flex; align-items: center; gap: 14px; border: 1px solid #a9c2ff55;
  border-radius: 12px; background: #101c3dc9; padding: 14px 18px;
}
.banner-rating .el-icon { font-size: 25px; color: #b4c6ff; }
.banner-rating span, .banner-rating strong { display: block; }
.banner-rating span { color: #c4d3ef; font-size: 12px; }
.banner-rating strong { font-size: 25px; font-variant-numeric: tabular-nums; }
.banner-rating a { color: #dce6ff; margin-left: 8px; white-space: nowrap; }
.panel { min-width: 0; border: 1px solid var(--el-border-color); border-radius: 14px; background: var(--el-bg-color); }
.lobby-grid, .arena { display: grid; grid-template-columns: minmax(0, 1.3fr) minmax(0, 1fr); gap: 18px; }
.lobby, .rules, .result { padding: clamp(20px, 3vw, 36px); }
h2 { margin: 0; font-size: 21px; line-height: 1.32; }
.lobby p, .rules dd, .result p { color: var(--el-text-color-secondary); line-height: 1.65; }
.section-icon {
  display: grid; place-items: center; width: 42px; height: 42px; margin-bottom: 16px;
  border-radius: 10px; font-size: 22px; color: var(--el-color-primary); background: var(--el-color-primary-light-9);
}
.difficulty, .search-status { display: flex; align-items: center; gap: 12px; margin-top: 24px; }
.lobby-actions { margin-top: 20px; }
.search-status { color: var(--el-color-primary); }
.search-status i { width: 8px; height: 8px; border-radius: 50%; background: currentColor; animation: pulse 1.4s infinite alternate; }
@keyframes pulse { to { opacity: .32; } }
@media (prefers-reduced-motion: reduce) { .search-status i { animation: none; } }
.rules dl { display: grid; gap: 18px; margin: 24px 0 0; }
.rules dl > div { display: flex; gap: 12px; align-items: baseline; }
.rules .el-icon { color: var(--el-color-primary); }
.rules dt { font-weight: 650; }
.rules dd { margin: 4px 0 0; font-size: 14px; }
.result-head, .match-bar, .pane-header, .submit-bar { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.result-head p { margin: 5px 0 0; }
.rating-change { font-size: 32px; color: var(--el-color-success); white-space: nowrap; }
.rating-change.loss, .round-clock.urgent { color: var(--el-color-danger); }
.rating-change small { font-size: 13px; }
.result-players { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; margin-top: 18px; }
.player { padding: 14px; border-radius: 10px; background: var(--el-fill-color-light); display: grid; gap: 6px; }
.player span, .player time, .match-bar span { color: var(--el-text-color-secondary); font-size: 13px; }
.match-bar { padding: 14px 20px; }
.match-bar strong { display: block; margin-top: 5px; font-size: 18px; }
.match-bar small { margin: 0 6px; font-weight: 400; }
.round-clock { display: flex; align-items: center; gap: 7px; white-space: nowrap; font-size: 24px; font-variant-numeric: tabular-nums; }
.arena { grid-template-columns: repeat(2, minmax(0, 1fr)); align-items: start; }
.problem, .submission { overflow: hidden; }
.pane-header { padding: 14px 18px; border-bottom: 1px solid var(--el-border-color); }
.problem .pane-header { justify-content: flex-start; }
.pane-header h2 { font-size: 18px; min-width: 0; overflow-wrap: anywhere; }
.language { width: 115px; }
.statement { padding: 16px 20px; overflow: auto; max-height: 640px; }
.submit-bar { padding: 12px 16px; }
.submit-bar small { color: var(--el-text-color-secondary); }
.attempts { padding: 0 16px 12px; max-height: 206px; overflow: auto; }
.attempt { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 8px 12px; padding: 10px 0; border-top: 1px solid var(--el-border-color-lighter); font-size: 13px; }
.attempt .accepted { color: var(--el-color-success); }
@media (max-width: 850px) {
  .lobby-grid, .arena { grid-template-columns: minmax(0, 1fr); }
  .statement { max-height: none; }
  .compact .banner-rating { border: 0; background: none; padding: 0; }
}
</style>
