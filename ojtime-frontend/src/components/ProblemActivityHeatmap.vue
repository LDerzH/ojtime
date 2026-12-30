<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { ProblemActivityVO } from '@/types/api'

const props = defineProps<{ activity: ProblemActivityVO }>()
const scroll = ref<HTMLElement | null>(null)
const selectedDate = ref('')
const weekdayLabels = ['周一', '', '周三', '', '周五', '', '']
const dayMs = 86_400_000
const dayCount = computed(() => (
  (Date.parse(props.activity.endDate) - Date.parse(props.activity.startDate)) / dayMs + 1
))

function level(count: number) {
  if (count >= 9) return 4
  if (count >= 5) return 3
  if (count >= 3) return 2
  return count > 0 ? 1 : 0
}

const weeks = computed(() => {
  const { startDate, endDate, days } = props.activity
  const counts = new Map(days.map(day => [day.date, day.problemCount]))
  const start = new Date(startDate)
  const end = new Date(endDate).getTime()
  const monday = start.getTime() - ((start.getUTCDay() + 6) % 7) * dayMs
  const columns = []
  let lastMonth = -1
  for (let week = monday; week <= end; week += 7 * dayMs) {
    const date = new Date(Math.max(week, start.getTime()))
    const month = date.getUTCMonth()
    const cells = Array.from({ length: 7 }, (_, index) => {
      const time = week + index * dayMs
      if (time < start.getTime() || time > end) return null
      const key = new Date(time).toISOString().slice(0, 10)
      return { date: key, count: counts.get(key) ?? 0 }
    })
    columns.push({ week, month: month === lastMonth ? '' : `${month + 1}月`, cells })
    lastMonth = month
  }
  return columns
})

const selectedCount = computed(() => (
  props.activity.days.find(day => day.date === selectedDate.value)?.problemCount ?? 0
))

watch(() => props.activity, () => {
  selectedDate.value = ''
})

watch(scroll, element => {
  if (element) element.scrollLeft = element.scrollWidth
}, { flush: 'post' })
</script>

<template>
  <div class="activity-summary">
    <span>最近 {{ dayCount }} 天做题 {{ activity.days.length }} 天</span>
    <span>同一天同一道题只计一次</span>
  </div>
  <div ref="scroll" class="activity-scroll" tabindex="0" role="region" aria-label="做题日历，可横向滚动">
    <div class="activity-calendar">
      <div class="activity-week">
        <span></span>
        <span v-for="(label, index) in weekdayLabels" :key="index">{{ label }}</span>
      </div>
      <div v-for="column in weeks" :key="column.week" class="activity-week">
        <span class="activity-month">{{ column.month }}</span>
        <template v-for="(cell, index) in column.cells" :key="index">
          <el-tooltip
            v-if="cell"
            :content="`${cell.date} · ${cell.count} 题`"
            :trigger="['hover', 'focus']"
            :show-after="0"
            :hide-after="0"
            placement="top"
          >
            <button
              type="button"
              class="activity-day"
              :data-level="level(cell.count)"
              :aria-label="`${cell.date} · ${cell.count} 题`"
              :aria-pressed="selectedDate === cell.date"
              @click="selectedDate = cell.date"
            ></button>
          </el-tooltip>
          <span v-else></span>
        </template>
      </div>
    </div>
  </div>
  <div class="activity-footer">
    <span aria-live="polite">{{ selectedDate ? `${selectedDate} · ${selectedCount} 题` : '北京时间' }}</span>
    <div class="activity-legend" aria-label="颜色依次代表 0、1 至 2、3 至 4、5 至 8、9 题及以上">
      <span>少</span>
      <span v-for="index in 5" :key="index" class="activity-day" :data-level="index - 1"></span>
      <span>多</span>
    </div>
  </div>
</template>

<style scoped>
.activity-summary,
.activity-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 4px 12px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.activity-scroll {
  container-type: inline-size;
  overflow-x: auto;
  margin: 10px 0;
  padding: 2px 2px 5px;
}

.activity-calendar {
  display: grid;
  grid-auto-flow: column;
  grid-template-columns: 26px;
  grid-auto-columns: minmax(12px, 1fr);
  gap: 3px;
}

.activity-week {
  display: grid;
  grid-template-rows: 16px repeat(7, 24px);
  gap: 3px;
  align-items: center;
  color: var(--el-text-color-secondary);
  font-size: 11px;
}

@supports (width: 1cqw) {
  .activity-week {
    grid-template-rows: 16px repeat(7, clamp(13px, 4.5cqw, 32px));
  }
}

.activity-month {
  white-space: nowrap;
}

.activity-day {
  display: block;
  width: 100%;
  height: 100%;
  min-width: 11px;
  padding: 0;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 2px;
  background: var(--el-fill-color);
}

button.activity-day {
  cursor: pointer;
}

.activity-day[data-level='1'] { background: var(--el-color-success-light-7); }
.activity-day[data-level='2'] { background: var(--el-color-success-light-5); }
.activity-day[data-level='3'] { background: var(--el-color-success-light-3); }
.activity-day[data-level='4'] { background: var(--el-color-success); }

.activity-day[aria-pressed='true'],
.activity-day:focus-visible {
  outline: 2px solid var(--el-text-color-primary);
  outline-offset: 1px;
}

.activity-legend {
  display: flex;
  align-items: center;
  gap: 3px;
}

.activity-legend .activity-day {
  width: 13px;
  height: 13px;
}
</style>
