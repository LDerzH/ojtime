<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { recomputeLadder } from '@/api/ladder'

/**
 * 系统设置 —— 天梯（Elo 积分）分区（ladder.*）。
 *
 * 纯展示子组件：参数由父组件通过 v-model 持有并随「保存设置」统一提交；
 * 「重算天梯」为独立的管理动作，直接调用 /api/admin/ladder/recompute。
 */
interface TierRow {
  name: string
  min: number
  color: string
}

const enabled = defineModel<boolean>('enabled', { required: true })
const initialRating = defineModel<number>('initialRating', { required: true })
const k = defineModel<number>('k', { required: true })
const minRating = defineModel<number>('minRating', { required: true })
const maxRating = defineModel<number>('maxRating', { required: true })
const minParticipants = defineModel<number>('minParticipants', { required: true })
const includeKinds = defineModel<string[]>('includeKinds', { required: true })
const rules = defineModel<string[]>('rules', { required: true })
const tiers = defineModel<TierRow[]>('tiers', { required: true })
const note = defineModel<string>('note', { required: true })

const KIND_OPTIONS = [
  { value: 'contest', label: '比赛（contest）' },
  { value: 'homework', label: '作业（homework）' },
]
const RULE_OPTIONS = ['ACM', 'OI', 'IOI', 'LEDO']

function addTier() {
  tiers.value.push({ name: '新段位', min: 0, color: '#8a8a8a' })
}

function removeTier(idx: number) {
  tiers.value.splice(idx, 1)
}

// ---- 重算 ----
const recomputing = ref(false)

async function doRecompute() {
  try {
    await ElMessageBox.confirm(
      '将清空并按结束时间顺序从头重算全站天梯（会覆盖现有积分与明细），确定继续？',
      '重算天梯',
      { confirmButtonText: '重算', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  recomputing.value = true
  try {
    const r = await recomputeLadder()
    ElMessage.success(
      `重算完成：结算 ${r.appliedContests} 场，跳过 ${r.skippedContests} 场，明细 ${r.changeRows} 条，上榜 ${r.ratedUsers} 人`,
    )
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    recomputing.value = false
  }
}
</script>

<template>
  <el-divider id="sec-ladder" content-position="left">天梯（Elo 积分）</el-divider>

  <el-form-item label="启用天梯">
    <el-switch v-model="enabled" />
    <span class="switch-hint">关闭后不再结算新比赛；已有积分与明细保留</span>
  </el-form-item>

  <el-form-item label="初始分">
    <el-input-number v-model="initialRating" :min="0" :max="4000" :step="50" controls-position="right" />
    <span class="switch-hint">新用户第一次结算时的起始分</span>
  </el-form-item>

  <el-form-item label="K 值">
    <el-input-number v-model="k" :min="1" :max="400" :step="10" controls-position="right" />
    <span class="switch-hint">每场最大加减幅度系数，越大越「激烈」</span>
  </el-form-item>

  <el-form-item label="分数上下限">
    <el-input-number v-model="minRating" :min="0" :max="2000" :step="50" controls-position="right" />
    <span class="range-sep">~</span>
    <el-input-number v-model="maxRating" :min="1000" :max="6000" :step="100" controls-position="right" />
    <span class="switch-hint">防止分数无限膨胀/归零</span>
  </el-form-item>

  <el-form-item label="有效人数下限">
    <el-input-number v-model="minParticipants" :min="1" :max="200" controls-position="right" />
    <span class="switch-hint">本场有效提交者少于该数则不结算（不改变任何人的分）</span>
  </el-form-item>

  <el-form-item label="计入的比赛类型">
    <el-checkbox-group v-model="includeKinds">
      <el-checkbox v-for="k in KIND_OPTIONS" :key="k.value" :value="k.value">{{ k.label }}</el-checkbox>
    </el-checkbox-group>
    <div class="form-hint">默认只计入「比赛」；作业一般不作为正式比赛计分</div>
  </el-form-item>

  <el-form-item label="计入的赛制">
    <el-select v-model="rules" multiple clearable class="rules-select" placeholder="不选 = 全部赛制">
      <el-option v-for="r in RULE_OPTIONS" :key="r" :label="r" :value="r" />
    </el-select>
    <span class="switch-hint">留空 = 所有赛制都计入</span>
  </el-form-item>

  <el-form-item label="段位线">
    <div class="tiers-editor">
      <div v-for="(t, idx) in tiers" :key="idx" class="tier-row">
        <el-input v-model="t.name" class="tier-name" placeholder="名称" />
        <span class="tier-ge">≥</span>
        <el-input-number v-model="t.min" :min="0" :max="6000" :step="50" controls-position="right" class="tier-min" />
        <el-color-picker v-model="t.color" />
        <el-button text type="danger" @click="removeTier(idx)">删除</el-button>
      </div>
      <el-button size="small" @click="addTier">添加段位</el-button>
      <div class="form-hint">按分数从下到上；取「不超过当前分的最高一档」为该段位</div>
    </div>
  </el-form-item>

  <el-form-item label="说明文案">
    <el-input
      v-model="note"
      type="textarea"
      :rows="3"
      maxlength="500"
      show-word-limit
      placeholder="展示在天梯页「这分怎么算的」区域，写给学生的白话说明"
    />
  </el-form-item>

  <el-form-item label="重算天梯">
    <el-button type="warning" plain :icon="Refresh" :loading="recomputing" @click="doRecompute">
      全量重算
    </el-button>
    <span class="switch-hint">改过初始分 / K 值 / 段位 / 计入范围后，可重算让全站积分与配置一致</span>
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

.range-sep {
  margin: 0 8px;
  color: var(--oj-text-muted);
}

.rules-select {
  width: 260px;
}

.tiers-editor {
  width: 100%;
}

.tier-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}

.tier-name {
  width: 120px;
}

.tier-ge {
  color: var(--oj-text-muted);
}

.tier-min {
  width: 140px;
}
</style>
