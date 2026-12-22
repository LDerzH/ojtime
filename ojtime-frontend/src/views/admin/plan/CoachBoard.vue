<script setup lang="ts">
import UserName from '@/components/UserName.vue'
/**
 * 教练端 · 掌握看板（/admin/plan/board，权限 plan.board.view）。
 *
 * 单页三块：
 * 1. 需要关注（attention）—— 第一步后端恒空，占位卡片，后续版本上线
 * 2. 缺题清单（gaps）—— 同上，占位卡片
 * 3. 掌握表：行为学生（分页 20/页）、列为知识点（一次拉全量列），
 *    四色 StateCell，底部列统计掌握占比；点格子懒拉 StudentKpDrawer 明细，
 *    抽屉内改状态控件自行按 plan.state.manage 显隐。
 *
 * 各数据块独立 try/catch，单块失败不白屏；CSV 为 blob 直链下载。
 */
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Download, Refresh, Search } from '@element-plus/icons-vue'
import {
  exportClassBoardCsv,
  getClassBoard,
  type BoardCell,
  type BoardVO,
} from '@/api/adminPlan'
import { listClazz } from '@/api/clazz'
import type { ClazzListItemVO } from '@/types/api'
import { downloadBlob, todayStamp } from '@/utils/download'
import StateCell from './components/StateCell.vue'
import StudentKpDrawer from './components/StudentKpDrawer.vue'

const PAGE_SIZE = 20

const clazzLoading = ref(false)
const clazzes = ref<ClazzListItemVO[]>([])
const classId = ref<number | null>(null)

const loading = ref(false)
const board = ref<BoardVO | null>(null)
const page = ref(1)
const keyword = ref('')

const exporting = ref(false)
const drawerRef = ref<InstanceType<typeof StudentKpDrawer>>()

onMounted(loadClazzes)

async function loadClazzes() {
  clazzLoading.value = true
  try {
    const data = await listClazz({ page: 1, size: 100 })
    clazzes.value = data.items
    if (data.items.length) {
      classId.value = data.items[0].id
      await loadBoard()
    }
  } catch {
    // 拦截器统一提示
  } finally {
    clazzLoading.value = false
  }
}

async function loadBoard() {
  if (classId.value == null) return
  loading.value = true
  try {
    board.value = await getClassBoard(classId.value, {
      studentKeyword: keyword.value.trim() || undefined,
      page: page.value,
      size: PAGE_SIZE,
    })
  } catch {
    board.value = null
  } finally {
    loading.value = false
  }
}

function handleClassChange() {
  page.value = 1
  keyword.value = ''
  loadBoard()
}

function handleSearch() {
  page.value = 1
  loadBoard()
}

function handlePageChange(p: number) {
  page.value = p
  loadBoard()
}

async function handleExportCsv() {
  if (classId.value == null) return
  exporting.value = true
  try {
    const blob = await exportClassBoardCsv(classId.value)
    const clazz = clazzes.value.find((c) => c.id === classId.value)
    // 复用全站下载封装；CSV 为全量导出，不受前端分页限制
    downloadBlob(blob, `掌握表-${clazz?.name ?? classId.value}-${todayStamp()}.csv`)
  } catch {
    ElMessage.error('CSV 导出失败')
  } finally {
    exporting.value = false
  }
}

/** 学生行 × 知识点列 → 格子（后端已合成未学零值，找不到时再兜一层未学） */
function cellOf(row: BoardVO['students'][number], kpId: number): BoardCell {
  const hit = row.cells.find((c) => c.kpId === kpId)
  return hit ?? { kpId, state: 'unlearned', solved: 0, solvedAdv: 0, failStreak: 0 }
}

const statMap = computed(() => {
  const m = new Map<number, BoardVO['columnStats'][number]>()
  board.value?.columnStats.forEach((s) => m.set(s.kpId, s))
  return m
})

function ratioPercent(kpId: number): string {
  const s = statMap.value.get(kpId)
  if (!s || !s.total) return '0%'
  return `${Math.round((s.masteredRatio ?? 0) * 100)}%`
}

/** el-table 底部汇总行：每个知识点列显示全班掌握占比（不受学生分页影响） */
// eslint-disable-next-line @typescript-eslint/no-explicit-any
function summaryMethod({ columns }: { columns: any[] }) {
  return columns.map((col, idx) => {
    if (idx === 0) return '掌握占比（全班）'
    const m = /^kp-(\d+)$/.exec(col.property ?? '')
    if (!m) return ''
    return ratioPercent(Number(m[1]))
  })
}

function openDrawer(student: BoardVO['students'][number], kpId: number) {
  const name = student.realname || student.username
  drawerRef.value?.open(student.userId, kpId, name)
}

const studentName = (s: BoardVO['students'][number]) => s.realname || s.username
</script>

<template>
  <div class="coach-board vpage">
    <div class="page-head">
      <div>
        <div class="oj-eyebrow">coach.board</div>
        <h1 class="page-title">掌握看板</h1>
        <p class="page-sub">班级学生 × 知识点掌握四态表；点格子查看单点明细与状态日志。</p>
      </div>
    </div>

    <!-- 第一块：需要关注（后续版本） -->
    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="block-head">
          <span>需要关注</span>
          <el-tag size="small" type="info" effect="plain">后续版本上线</el-tag>
        </div>
      </template>
      <el-empty description="待复测积压、连续失败、停滞预警等关注名单将在后续版本提供" :image-size="70" />
    </el-card>

    <!-- 第二块：缺题清单（后续版本） -->
    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="block-head">
          <span>缺题清单</span>
          <el-tag size="small" type="info" effect="plain">后续版本上线</el-tag>
        </div>
      </template>
      <el-empty description="知识点题量不足（基础/提高档缺题）的自动盘点将在后续版本提供" :image-size="70" />
    </el-card>

    <!-- 第三块：掌握表 -->
    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="block-head">
          <span>掌握表</span>
          <div class="board-tools">
            <el-select
              v-model="classId"
              placeholder="选择班级"
              :loading="clazzLoading"
              style="width: 200px"
              @change="handleClassChange"
            >
              <el-option
                v-for="c in clazzes"
                :key="c.id"
                :label="c.name"
                :value="c.id"
              />
            </el-select>
            <el-input
              v-model="keyword"
              placeholder="搜索学生用户名/姓名"
              clearable
              style="width: 210px"
              @keyup.enter="handleSearch"
              @clear="handleSearch"
            />
            <el-button :icon="Search" @click="handleSearch">搜索</el-button>
            <el-button :icon="Refresh" :loading="loading" @click="loadBoard">刷新</el-button>
            <el-button
              type="primary"
              plain
              :icon="Download"
              :disabled="classId == null"
              :loading="exporting"
              @click="handleExportCsv"
            >
              导出 CSV
            </el-button>
          </div>
        </div>
      </template>

      <el-empty v-if="classId == null" description="暂无可查看的班级" />
      <template v-else>
        <el-table
          v-loading="loading"
          :data="board?.students ?? []"
          stripe
          border
          show-summary
          :summary-method="summaryMethod"
          class="board-table"
        >
          <el-table-column label="学生" fixed="left" width="150" :resizable="false">
            <template #default="{ row }">
              <div class="student-cell">
                <span class="student-name"><UserName :user-id="row.userId" :name="studentName(row as BoardVO['students'][number])" plain /></span>
                <span class="student-username muted">@<UserName :user-id="row.userId" :name="row.username" plain /></span>
              </div>
            </template>
          </el-table-column>
          <el-table-column
            v-for="k in board?.kps ?? []"
            :key="k.kpId"
            :prop="`kp-${k.kpId}`"
            :label="k.name"
            min-width="104"
            align="center"
          >
            <template #header>
              <div class="kp-head">
                <span class="kp-head-name">{{ k.name }}</span>
                <span class="kp-head-ratio muted">{{ ratioPercent(k.kpId) }}</span>
              </div>
            </template>
            <template #default="{ row }">
              <StateCell
                :cell="cellOf(row as BoardVO['students'][number], k.kpId)"
                :state="cellOf(row as BoardVO['students'][number], k.kpId).state"
                clickable
                @click="openDrawer(row as BoardVO['students'][number], k.kpId)"
              />
            </template>
          </el-table-column>
          <template #empty>
            <el-empty description="该班级暂无学生或没有匹配的搜索结果" :image-size="80" />
          </template>
        </el-table>

        <div class="pager">
          <el-pagination
            :current-page="page"
            :page-size="PAGE_SIZE"
            :total="board?.total ?? 0"
            layout="total, prev, pager, next, jumper"
            background
            @current-change="handlePageChange"
          />
        </div>
      </template>
    </el-card>

    <!-- 单点明细抽屉：open 后才拉数；改状态控件按 plan.state.manage 在抽屉内自行显隐 -->
    <StudentKpDrawer ref="drawerRef" />
  </div>
</template>

<style scoped>
.page-head {
  margin-bottom: 18px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 14px;
  color: var(--oj-text-muted);
}

.block-card {
  margin-bottom: 16px;
}

.block-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  font-weight: 600;
}

.board-tools {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-weight: 400;
}

.board-table {
  width: 100%;
}

.board-table :deep(.el-table__cell) {
  padding: 6px 4px;
}

.kp-head {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  line-height: 1.3;
}

.kp-head-name {
  font-weight: 600;
}

.kp-head-ratio {
  font-size: 11px;
}

.student-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.35;
}

.student-name {
  font-weight: 600;
}

.student-username {
  font-size: 12px;
}

.muted {
  color: var(--oj-text-muted);
}

.pager {
  margin-top: 14px;
  display: flex;
  justify-content: flex-end;
}
</style>
