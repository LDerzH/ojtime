<script setup lang="ts">
import type { AttendanceStudent } from '@/api/attendance'
import { labels } from '@/utils/attendance'

defineProps<{ numbers: number[][]; seats?: Map<number, AttendanceStudent[]> }>()
</script>

<template>
  <div class="seat-grid-scroll">
    <table v-if="numbers.length" class="seat-grid">
      <caption>讲台 · 从讲台向学生看</caption>
      <tbody>
        <tr v-for="(row, index) in numbers" :key="index">
          <td v-for="number in row" :key="number" :data-seat="number"
            :class="{ 'seat-conflict': (seats?.get(number)?.length ?? 0) > 1 }">
            <strong>{{ number }} 号</strong>
            <template v-if="seats">
              <span v-if="!seats.has(number)" class="seat-empty">无人签到</span>
              <template v-else>
                <span v-for="student in seats.get(number)" :key="student.userId">
                  {{ student.realname || student.username }}
                  <small v-if="student.cultureClass" class="seat-culture">{{ student.cultureClass }}</small>
                  <small v-if="student.status === 'VERIFY'">{{ labels.VERIFY }}</small>
                </span>
                <small v-if="(seats.get(number)?.length ?? 0) > 1" class="seat-conflict-label">座位冲突</small>
              </template>
            </template>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<style scoped>
.seat-grid-scroll { overflow-x: auto; }
.seat-grid { width: 100%; table-layout: auto; border-spacing: 4px; }
.seat-grid caption { text-align: center; padding: 8px; color: var(--el-text-color-regular); font-weight: 600; }
.seat-grid td {
  min-width: 64px; padding: 6px; vertical-align: top; border-radius: 6px;
  border: 1px solid var(--el-border-color); text-align: center; overflow-wrap: anywhere;
}
.seat-grid td strong, .seat-grid td span { display: block; }
.seat-grid td small, .seat-empty { color: var(--el-text-color-secondary); font-size: 11px; }
.seat-grid td small.seat-culture { display: block; }
.seat-grid td.seat-conflict { border-color: var(--el-color-danger); }
.seat-grid .seat-conflict-label { color: var(--el-color-danger); }
@media print {
  .seat-grid-scroll { overflow: visible; }
  .seat-grid { table-layout: fixed; border-collapse: collapse; }
  .seat-grid caption, .seat-grid td, .seat-grid td small, .seat-empty { color: #111; }
  .seat-grid td { min-width: 0; border: 1px solid #777; padding: 3px; font-size: 9pt; }
  .seat-grid td small { font-size: 8pt; }
  .seat-grid tr { break-inside: avoid; }
}
</style>
