<script setup lang="ts">
import type { AiProvider } from '@/types/api'

/**
 * 系统设置 —— AI 答疑分区（ai.*）。
 *
 * 纯展示子组件：数据由父组件通过 v-model 持有并统一保存（含保存前「名称必填」校验）；
 * 大模型列表的增删/上移下移等编辑操作在此维护，请求/结构/文案/样式均不变。
 */
const aiEnabled = defineModel<boolean>('aiEnabled', { required: true })
const aiContestAnalysisEnabled = defineModel<boolean>('aiContestAnalysisEnabled', { required: true })
const aiProviders = defineModel<AiProvider[]>('aiProviders', { required: true })
const aiSystemPrompt = defineModel<string>('aiSystemPrompt', { required: true })
const aiDailyLimit = defineModel<number>('aiDailyLimit', { required: true })

function addProvider() {
  aiProviders.value.push({ name: '', baseUrl: '', apiKey: '', model: '', enabled: true })
}

function removeProvider(i: number) {
  aiProviders.value.splice(i, 1)
}

function moveProvider(i: number, delta: number) {
  const j = i + delta
  if (j < 0 || j >= aiProviders.value.length) return
  const arr = aiProviders.value
  ;[arr[i], arr[j]] = [arr[j], arr[i]]
}
</script>

<template>
  <el-divider id="sec-ai" content-position="left">AI 答疑</el-divider>

  <el-form-item label="开启 AI 答疑">
    <el-switch v-model="aiEnabled" />
    <span class="switch-hint">班级需在班级管理开启 AI 答疑，并指定使用哪位教师的个人模型配置。</span>
  </el-form-item>

  <el-form-item label="榜单 AI 分析">
    <el-switch v-model="aiContestAnalysisEnabled" />
    <span class="switch-hint">开启后，教师可在比赛/作业榜单页使用 AI 分析功能</span>
  </el-form-item>

  <el-form-item label="站点共享模型">
    <div class="provider-list">
      <div v-for="(p, i) in aiProviders" :key="i" class="provider-row">
        <span class="pv-idx">{{ i + 1 }}</span>
        <el-input v-model="p.name" placeholder="名称，如 deepseek" class="pv-name" maxlength="60" />
        <el-input v-model="p.baseUrl" placeholder="Base URL，如 https://api.deepseek.com/v1" class="pv-base" maxlength="200" />
        <el-input v-model="p.model" placeholder="模型，如 deepseek-chat" class="pv-model" maxlength="80" />
        <el-input
          v-model="p.apiKey"
          type="password"
          show-password
          placeholder="API Key（留空/仅掩码=不改）"
          class="pv-key"
          maxlength="300"
        />
        <el-switch v-model="p.enabled" class="pv-enabled" />
        <div class="pv-actions">
          <el-button text size="small" :disabled="i === 0" @click="moveProvider(i, -1)">↑</el-button>
          <el-button
            text
            size="small"
            :disabled="i === aiProviders.length - 1"
            @click="moveProvider(i, 1)"
          >↓</el-button>
          <el-button text size="small" type="danger" @click="removeProvider(i)">删除</el-button>
        </div>
      </div>
      <div v-if="!aiProviders.length" class="pv-empty">暂无模型，点击下方按钮添加</div>
      <el-button class="pv-add" @click="addProvider">+ 添加大模型</el-button>
    </div>
    <div class="form-hint">
      按从上到下的顺序依次尝试（failover）：某项失败/超时/报错会自动切换到下一个。
      apiKey 仅回显掩码，留空或仅掩码=保留原值。
    </div>
  </el-form-item>

  <el-form-item label="每日上限">
    <el-input-number v-model="aiDailyLimit" :min="0" :max="1000" />
    <span class="switch-hint">每用户每日提问次数（role=user 计费）</span>
  </el-form-item>

  <el-form-item label="系统提示">
    <el-input
      v-model="aiSystemPrompt"
      type="textarea"
      :rows="5"
      maxlength="2000"
      show-word-limit
      placeholder="引导思路、不直接给完整可提交代码/题解"
    />
    <div class="form-hint">提示模型：讲思路与方法，不直接给可照抄提交的代码或完整题解</div>
  </el-form-item>
</template>

<style scoped>
.form-hint {
  margin-top: 6px;
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
}

.switch-hint {
  margin-left: 12px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

/* AI 大模型编辑器 */
.provider-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 100%;
}

.provider-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.pv-idx {
  width: 18px;
  flex-shrink: 0;
  font-size: 13px;
  color: var(--oj-text-muted);
  text-align: center;
}

.pv-name {
  width: 120px;
}

.pv-base {
  width: 220px;
}

.pv-model {
  width: 150px;
}

.pv-key {
  width: 200px;
}

.pv-enabled {
  flex-shrink: 0;
}

.pv-actions {
  display: inline-flex;
  align-items: center;
  gap: 2px;
}

.pv-empty {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.pv-add {
  align-self: flex-start;
}
</style>
