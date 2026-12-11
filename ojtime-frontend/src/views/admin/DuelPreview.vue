<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import request from '@/api/request'
import MarkdownView from '@/components/MarkdownView.vue'
import RLink from '@/components/RLink.vue'

interface Problem {
  pid: string
  title: string
  difficulty: number
  content: string
}

interface Player {
  accepted: boolean
  partialScore: number
  seconds: number
  rating: number
}

interface Result {
  winner: 'A' | 'B' | 'draw'
  reason: string
  deltaA: number
  deltaB: number
}

const difficulty = ref(2)
const problem = ref<Problem>()
const drawing = ref(false)
const settling = ref(false)
const players = reactive<Player[]>([
  { accepted: false, partialScore: 70, seconds: 420, rating: 1000 },
  { accepted: false, partialScore: 50, seconds: 360, rating: 1200 },
])
const result = ref<Result>()
const outcome = computed(() => result.value?.winner === 'draw'
  ? '平局'
  : result.value?.winner === 'A' ? '你获胜' : '模拟对手获胜')

async function draw() {
  drawing.value = true
  try {
    problem.value = await request.get<unknown, Problem>('/admin/duel-preview/problem', {
      params: { difficulty: difficulty.value },
    })
    result.value = undefined
  } catch {
    // 请求层会显示错误。
  } finally {
    drawing.value = false
  }
}

async function settle() {
  settling.value = true
  try {
    result.value = await request.post<unknown, Result>('/admin/duel-preview/result', {
      a: players[0], b: players[1],
    })
  } catch {
    // 请求层会显示错误。
  } finally {
    settling.value = false
  }
}
</script>

<template>
  <main class="duel-preview">
    <RLink to="/admin">返回管理控制台</RLink>
    <h1>双人对战预览</h1>
    <p>从真实题库抽一题，填入两人的模拟判题结果，预览胜负和 Elo 涨跌。模拟结果不会写入天梯。</p>
    <el-card shadow="never">
      <div class="draw-controls">
        <label for="duel-difficulty">题目难度</label>
        <el-input-number id="duel-difficulty" v-model="difficulty" :min="1" :max="10" />
        <el-button type="primary" :loading="drawing" @click="draw">{{ problem ? '重新抽题' : '抽取题目' }}</el-button>
      </div>
      <template v-if="problem">
        <h2>{{ problem.pid }} · {{ problem.title }}</h2>
        <MarkdownView :content="problem.content" />
      </template>
    </el-card>
    <template v-if="problem">
      <div class="players">
        <el-card v-for="(player, index) in players" :key="index" shadow="never">
          <template #header><strong>{{ index === 0 ? '你' : '模拟对手' }}</strong></template>
          <el-form label-position="top" @change="result = undefined">
            <el-form-item label="赛前天梯分">
              <el-input-number v-model="player.rating" :min="0" :max="10000" />
            </el-form-item>
            <el-form-item label="是否通过">
              <el-switch v-model="player.accepted" active-text="AC" />
            </el-form-item>
            <el-form-item v-if="!player.accepted" label="最高部分分">
              <el-input-number v-model="player.partialScore" :min="0" :max="100" :step="1" />
            </el-form-item>
            <el-form-item :label="player.accepted ? '首次 AC 提交用时（秒）' : '达到最高分用时（秒）'">
              <el-input-number v-model="player.seconds" :min="0" :max="900" />
            </el-form-item>
          </el-form>
        </el-card>
      </div>
      <el-button type="primary" :loading="settling" @click="settle">模拟结算</el-button>
      <el-card v-if="result" class="result" shadow="never" role="status">
        <h2>{{ outcome }} · {{ result.reason }}</h2>
        <p>你的 Elo {{ result.deltaA >= 0 ? '+' : '' }}{{ result.deltaA }}，模拟对手 {{ result.deltaB >= 0 ? '+' : '' }}{{ result.deltaB }}</p>
      </el-card>
    </template>
  </main>
</template>

<style scoped>
.duel-preview { max-width: 960px; margin: auto; padding: 20px 16px; }
.draw-controls { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; }
.players { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 280px), 1fr)); gap: 16px; margin: 16px 0; }
.result { margin-top: 16px; }
.result h2 { margin-top: 0; }
</style>
