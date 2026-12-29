<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Aim, Clock, DataAnalysis, Flag, Reading, Trophy } from '@element-plus/icons-vue'
import request from '@/api/request'
import { getLadderMe } from '@/api/ladder'
import DuelEditor from '@/components/DuelEditor.vue'
import MarkdownView from '@/components/MarkdownView.vue'
import UserName from '@/components/UserName.vue'
import { formatDuration, useDuelSession, type Match } from '@/composables/useDuelSession'

const route = useRoute()
const historyTab = computed(() => route.name === 'duel-history')
const { state, now, clockOffset, busy, failed, loading, queued, refresh, updateQueue, dismissResult } = useDuelSession()
const rating = ref<number | null>()
const placementCount = ref<number>()
interface HistoryRow {
  id: number
  pid: string
  title: string
  opponent: string
  settledAt: string
  side: string
  winner: string
  delta: number | null
  oldRating: number | null
  newRating: number | null
  hasDraft: boolean
}
const history = ref<HistoryRow[]>([])
const more = ref(false)
const historyBusy = ref(false)
const historyFailed = ref(false)
const review = ref<Match>()
const reviewBusy = ref(false)
const editing = ref(false)
const animate = ref(false)
const arena = ref<HTMLElement>()
let historyVersion = 0
const match = computed(() => historyTab.value ? review.value : state.value?.match)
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
watch(() => state.value?.match, (next, previous) => {
  if (historyTab.value) return
  if (!next || queued.value || next.id !== previous?.id) {
    editing.value = false
    animate.value = false
  }
  if (next?.outcome && previous?.id === next.id && !previous.outcome) {
    editing.value = true
    animate.value = true
    void loadRating()
  }
})

async function loadHistory(append = false) {
  const version = ++historyVersion
  historyBusy.value = true
  historyFailed.value = false
  try {
    const rows = await request.get<unknown, HistoryRow[]>('/duels/history', {
      params: { before: append ? history.value.at(-1)?.id : undefined },
    })
    if (version !== historyVersion) return
    history.value = append ? [...history.value, ...rows] : rows
    more.value = rows.length === 10
  } catch {
    if (version === historyVersion) historyFailed.value = true
  } finally {
    if (version === historyVersion) historyBusy.value = false
  }
}

async function openReview(id: number) {
  if (reviewBusy.value) return
  reviewBusy.value = true
  try {
    review.value = await request.get<unknown, Match>('/duels/history/' + id)
    editing.value = true
    animate.value = false
    window.scrollTo(0, 0)
  } catch { /* 请求层显示错误。 */ }
  finally { reviewBusy.value = false }
}

function exitReview() {
  review.value = undefined
  editing.value = false
  animate.value = false
  if (historyTab.value) void loadHistory()
  else dismissResult()
}

function verdict(row: HistoryRow) {
  if (row.winner === 'void') return '取消'
  if (row.winner === 'draw') return '平局'
  return row.side === row.winner ? '获胜' : '落败'
}

async function loadRating() {
  try {
    const player = await getLadderMe()
    rating.value = player.rating
    placementCount.value = player.ranked ? undefined : player.contestsCount
  } catch { /* 请求层显示错误。 */ }
}

onMounted(() => {
  if (historyTab.value) void loadHistory()
  else void loadRating()
})
</script>

<template>
  <main class="duels">
    <header class="duel-banner" :class="{ compact: match && (!outcome || editing) }">
      <div class="banner-copy">
        <h1>{{ historyTab ? '对战记录' : '双人对战' }}</h1>
        <p v-if="!historyTab">同题对决，率先通过即获胜。</p>
      </div>
      <div v-if="!historyTab" class="banner-rating">
        <el-icon><Trophy /></el-icon>
        <div><span>我的天梯分</span><strong>{{ rating === null ? '未定级' : rating ?? '—' }}</strong><small v-if="placementCount != null">定级赛 {{ placementCount }}/5 场</small></div>
      </div>
    </header>

    <el-alert
      v-if="!historyTab && state?.classRestricted && (!match || outcome)"
      type="info"
      :closable="false"
      title="当前班级未开启双人对战匹配"
    />
    <el-alert v-if="failed" type="warning" :closable="false" title="暂时无法同步对战状态，正在重试。" />

    <div v-if="loading" class="panel lobby"><el-skeleton :rows="3" animated /></div>

    <template v-else>
      <section v-if="outcome && match" class="panel result" :class="{ reveal: animate, victory: outcome.rating.winner === match.side }" aria-live="polite">
        <div v-if="animate && outcome.rating.winner === match.side" class="sparks" aria-hidden="true">
          <i v-for="n in 24" :key="n" :style="{ left: (n * 37 % 100) + '%', animationDelay: (n % 6) * 65 + 'ms' }" />
        </div>
        <div class="result-head">
          <div class="result-title">
            <el-icon class="medal"><Trophy v-if="outcome.rating.winner === match.side" /><Flag v-else /></el-icon>
            <div><h2>{{ resultLabel }}</h2><p>{{ outcome.rating.reason }} · {{ match.problem.title }}</p></div></div>
          <strong v-if="delta != null" class="rating-change" :class="{ loss: (delta ?? 0) < 0 }">
            {{ (delta ?? 0) > 0 ? '+' : '' }}{{ delta ?? 0 }} <small>Elo</small>
          </strong>
        </div>
        <div class="result-players">
          <div v-for="player in performances" :key="player.label" class="player">
            <span>{{ player.label === '你' ? '你' : match.opponent }}</span>
            <strong>{{ player.accepted ? '全部通过' : `通过 ${player.passed} 个测试点` }}</strong>
            <time v-if="player.accepted || player.passed > 0">{{ formatDuration(player.seconds) }}</time>
          </div>
        </div>
        <div class="result-actions">
          <el-button v-if="!editing" type="primary" @click="editing = true">再做一遍</el-button>
          <template v-else>
            <el-button type="primary" @click="arena?.scrollIntoView({ block: 'start' })">再做一遍</el-button>
            <el-button v-if="!historyTab && state?.enabled" :loading="busy" @click="updateQueue(true)">再来一场</el-button>
          </template>
          <el-button @click="exitReview">{{ historyTab ? '返回记录' : '返回大厅' }}</el-button>
        </div>
      </section>

      <div v-if="!historyTab && state?.enabled && (!match || outcome) && !editing" class="lobby-grid">
        <section class="panel lobby">
          <div class="section-icon"><el-icon><Aim /></el-icon></div>
          <h2>{{ queued ? '正在寻找对手' : '排位匹配' }}</h2>
          <p v-if="queued">浏览站内其他页面时也会继续匹配。</p>
          <p v-else>系统参考双方天梯分随机抽题，两人作答同一道题。</p>
          <div v-if="!queued" class="lobby-actions">
            <el-button type="primary" size="large" :disabled="failed" :loading="busy" @click="updateQueue(true)">
              {{ outcome ? '再来一场' : '开始匹配' }}
            </el-button>
          </div>
        </section>

        <aside class="panel rules">
          <h2>排位规则</h2>
          <dl>
            <div><el-icon><Clock /></el-icon><div><dt>按题目难度计时</dt><dd>
              <template v-if="state?.roundMinutes?.length">{{ state.roundMinutes[0] }}–{{ state.roundMinutes[state.roundMinutes.length - 1] }} 分钟。</template>
              以提交代码的时间计时，评测耗时不计入。
            </dd></div></div>
            <div><el-icon><Flag /></el-icon><div><dt>通过优先</dt><dd>双方都未通过时，比较通过的测试点数。同分比较达到该成绩的用时，双方零分则平局。</dd></div></div>
            <div><el-icon><DataAnalysis /></el-icon><div><dt>Elo 排位</dt><dd>完成 5 场有效排位后显示分数和段位。取消的对战不计入定级。</dd></div></div>
          </dl>
        </aside>
      </div>

      <section v-if="historyTab && !review" class="panel history">
        <p v-if="!history.length && !historyBusy && !historyFailed">完成第一场对战后，可以在这里查看结果、继续写代码。</p>
        <button v-for="row in history" :key="row.id" class="history-row" :disabled="reviewBusy" @click="openReview(row.id)">
          <strong :class="{ won: row.side === row.winner }">{{ verdict(row) }}</strong>
          <span class="row-info">{{ row.pid }} · {{ row.title }}
            <small>对手 {{ row.opponent }} · {{ new Date(row.settledAt).toLocaleString('zh-CN', { hour12: false }) }}</small>
          </span>
          <span v-if="row.delta != null" class="history-rating">
            <span v-if="row.oldRating != null && row.newRating != null">{{ row.oldRating }} → {{ row.newRating }}</span>
            <b>{{ row.delta > 0 ? '+' : '' }}{{ row.delta }} Elo</b>
          </span>
          <span class="resume">{{ row.hasDraft ? '继续写代码' : '查看对战' }} ›</span>
        </button>
        <el-button v-if="more || historyBusy || historyFailed" text :loading="historyBusy" @click="loadHistory(!!history.length)">
          {{ historyFailed ? '重试' : '加载更多' }}
        </el-button>
      </section>
      <template v-if="match && (!outcome || editing)">
        <section v-if="!outcome" class="panel match-bar">
          <div><span>对战 #{{ match.id }} · 难度 {{ match.difficulty }}<template v-if="match.roundSeconds"> · 限时 {{ Math.round(match.roundSeconds / 60) }} 分钟</template></span>
            <strong>你 <small>对阵</small> <UserName :user-id="match.opponentId" :name="match.opponent" /></strong>
          </div>
          <div class="round-clock" :class="{ urgent: remaining <= 60 }">
            <el-icon><Clock /></el-icon> {{ remaining ? timerLabel : '结算中' }}
          </div>
        </section>

        <div ref="arena" class="arena">
          <article class="panel problem">
            <header class="pane-header"><el-icon><Reading /></el-icon><h2>{{ match.problem.pid }} {{ match.problem.title }}</h2></header>
            <div class="statement"><MarkdownView :content="match.problem.content" :anti-ai-hint="match.problem.antiAiHint" /></div>
          </article>

          <section class="panel submission">
            <DuelEditor :key="match.id" :match-id="match.id" :problem-id="match.problem.id"
              :practice="!!outcome" :locked="!outcome && (!remaining || pending)" @submitted="refresh" />
            <div v-if="match.attempts.length" class="attempts" aria-label="本场提交">
              <div v-for="(attempt, index) in match.attempts" :key="attempt.recordId" class="attempt">
                <router-link :to="{ name: 'record-detail', params: { id: attempt.recordId } }" target="_blank">
                  第 {{ match.attempts.length - index }} 次提交
                </router-link>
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
.duels { display: grid; gap: 18px; }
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
.lobby-actions { margin-top: 20px; }
.rules dl { display: grid; gap: 18px; margin: 24px 0 0; }
.rules dl > div { display: flex; gap: 12px; align-items: baseline; }
.rules .el-icon { color: var(--el-color-primary); }
.rules dt { font-weight: 650; }
.rules dd { margin: 4px 0 0; font-size: 14px; }
.result-head, .match-bar, .pane-header { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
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

.statement { padding: 16px 20px; overflow: auto; max-height: 640px; }

.attempts { padding: 0 16px 12px; max-height: 206px; overflow: auto; }
.attempt { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 8px 12px; padding: 10px 0; border-top: 1px solid var(--el-border-color-lighter); font-size: 13px; }
.attempt .accepted { color: var(--el-color-success); }
@media (max-width: 850px) {
  .lobby-grid, .arena { grid-template-columns: minmax(0, 1fr); }
  .statement { max-height: none; }
  .compact .banner-rating { border: 0; background: none; padding: 0; }
}
.arena { scroll-margin-top: 88px; }
.history { padding: 22px; }
.history h2 { margin-bottom: 12px; }
.history-rating { display: grid; gap: 3px; text-align: right; }
.history-row {
  width: 100%; display: grid; grid-template-columns: 52px 1fr auto 108px; gap: 14px;
  padding: 16px 8px; border: 0; border-top: 1px solid var(--el-border-color-lighter);
  align-items: center; background: transparent; color: inherit; text-align: left; font: inherit; cursor: pointer;
}
.history-row:hover, .history-row:focus-visible { background: var(--el-fill-color-light); }
.history-row strong { color: var(--el-text-color-secondary); }
.history-row .won { color: var(--el-color-success); }
.row-info, .player span { overflow-wrap: anywhere; }
.row-info small { display: block; margin-top: 6px; color: var(--el-text-color-secondary); }
.resume { text-align: right; color: var(--el-color-primary); }
.result { position: relative; overflow: hidden; }
.result-title, .result-actions { display: flex; align-items: center; gap: 14px; }
.result-actions { flex-wrap: wrap; margin-top: 18px; gap: 8px; }
.result-actions .el-button { margin: 0; }
.medal { padding: 12px; border-radius: 50%; font-size: 27px; color: var(--el-color-primary); background: var(--el-color-primary-light-9); }
.victory .medal { color: #a96007; background: linear-gradient(145deg,#fff2bc,#f7c86d); box-shadow: 0 0 0 5px #efb93f21; }
.victory { background: radial-gradient(ellipse at top left, #fbc7501a, transparent 60%), var(--el-bg-color); }
.sparks { position: absolute; inset: 0; pointer-events: none; overflow: hidden; }
.sparks i { position: absolute; top: -12px; width: 6px; height: 10px; background: #edb339; }
.sparks i:nth-child(3n) { background: #7598ff; }
.sparks i:nth-child(3n+1) { background: #49c7ae; }
@media (prefers-reduced-motion: no-preference) {
  .reveal .medal { animation: award .65s cubic-bezier(.22,1.45,.5,1) both; }
  .reveal .rating-change { animation: arrive .48s .28s both; }
  .reveal .player { animation: arrive .45s .12s both; }
  .reveal .player + .player { animation-delay: .22s; }
  .sparks i { animation: fall 1.6s ease-in both; }
}
@keyframes award { from { opacity: 0; transform: scale(.35) rotate(-36deg); } }
@keyframes arrive { from { opacity: 0; transform: translateY(12px); } }
@keyframes fall { to { opacity: 0; transform: translate(32px, 320px) rotate(440deg); } }
@media (max-width: 600px) {
  .history-row { grid-template-columns: 1fr auto; gap: 8px; }
  .row-info { grid-row: 2; }
  .result-head { flex-wrap: wrap; }
  .result-title { min-width: 0; overflow-wrap: anywhere; }
}
</style>
