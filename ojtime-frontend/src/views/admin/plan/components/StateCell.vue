<script setup lang="ts">
/**
 * 四态状态格（掌握表 / 地图共用的最小展示单元）。
 * 四态四色，配色集中在 constants/plan.ts（KP_STATE_STYLE），走 element-plus 变量。
 * clickable 时呈现 hover 反馈并向父级抛 click（看板点格子开抽屉）。
 */
import { computed } from 'vue'
import { KP_STATE_LABEL, KP_STATE_STYLE, type KpState } from '@/constants/plan'
import type { BoardCell } from '@/api/adminPlan'

const props = withDefaults(
  defineProps<{
    state: string
    /** 自己做出累计（可选，格子内小字展示） */
    solved?: number | null
    solvedAdv?: number | null
    cell?: BoardCell | null
    clickable?: boolean
    size?: 'small' | 'default'
  }>(),
  {
    solved: null,
    solvedAdv: null,
    cell: null,
    clickable: false,
    size: 'small',
  },
)

const emit = defineEmits<{ (e: 'click'): void }>()

const stateKey = computed<KpState>(() => {
  const s = props.cell?.state ?? props.state
  return (['unlearned', 'learning', 'retest', 'mastered'].includes(s) ? s : 'unlearned') as KpState
})

const styleObj = computed(() => KP_STATE_STYLE[stateKey.value])
const label = computed(() => KP_STATE_LABEL[stateKey.value])
const solvedText = computed(() => {
  const solved = props.cell?.solved ?? props.solved
  if (solved === null || solved === undefined) return ''
  const adv = props.cell?.solvedAdv ?? props.solvedAdv
  return adv === null || adv === undefined ? String(solved) : `${solved}/${adv}`
})
</script>

<template>
  <div
    class="state-cell"
    :class="[`is-${size}`, { 'is-clickable': clickable }]"
    :style="{
      backgroundColor: styleObj.bg,
      color: styleObj.color,
      borderColor: styleObj.border,
    }"
    @click="clickable && emit('click')"
  >
    <span class="state-label">{{ label }}</span>
    <span v-if="solvedText" class="state-solved">{{ solvedText }}</span>
  </div>
</template>

<style scoped>
.state-cell {
  display: inline-flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  border: 1px solid;
  border-radius: 4px;
  line-height: 1.3;
  box-sizing: border-box;
  user-select: none;
}

.state-cell.is-small {
  min-width: 64px;
  padding: 4px 6px;
  font-size: 12px;
}

.state-cell.is-default {
  min-width: 96px;
  padding: 8px 10px;
  font-size: 13px;
}

.state-cell.is-clickable {
  cursor: pointer;
  transition: transform 0.12s, box-shadow 0.12s;
}

.state-cell.is-clickable:hover {
  transform: translateY(-1px);
  box-shadow: 0 3px 10px rgba(0, 0, 0, 0.1);
}

.state-solved {
  font-size: 11px;
  opacity: 0.75;
  font-variant-numeric: tabular-nums;
}
</style>
