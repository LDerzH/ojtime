<script setup lang="ts">
interface TierRow {
  name: string
  min: number
  color: string
}

const tiers = defineModel<TierRow[]>('tiers', { required: true })
function addTier() {
  tiers.value.push({ name: '新段位', min: 0, color: '#8a8a8a' })
}

function removeTier(idx: number) {
  tiers.value.splice(idx, 1)
}

</script>

<template>
  <el-divider id="sec-ladder" content-position="left">对战天梯</el-divider>
  <p class="form-hint">正式排位对战按胜负结算 Elo，初始 1000 分，K 值 32。</p>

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

</template>

<style scoped>
.form-hint {
  margin-top: 6px;
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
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
