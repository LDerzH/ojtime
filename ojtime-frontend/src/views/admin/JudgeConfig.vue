<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { adminGetSettings, adminGetStudioStatus, adminUpdateSettings, type StudioWorkerStatus } from '@/api/setting'

/**
 * 测评配置管理页（仅站点所有者）：安全保护 / 默认限制 / checker / 交互题 / 调度。
 *
 * 全部参数热生效：后端每次判题前从 system_setting 读取最新值，保存后下次判题即生效，无需重启。
 */
const loading = ref(false)
const saving = ref(false)

function num(raw: string | undefined, def: number): number {
  if (raw == null || raw.trim() === '') return def
  const n = Number(raw)
  return Number.isFinite(n) ? n : def
}

function clamp(v: number, lo: number, hi: number): number {
  return Math.max(lo, Math.min(hi, v))
}

// ---- 安全保护 ----
const outputExecLimitBytes = ref(8388608)

// ---- 动态输出上限 ----
const dynamicFactor = ref(2)
const minReadLimitBytes = ref(1048576)
const fsizeFloorKb = ref(131072)

// ---- 默认限制 ----
const defaultTimeMs = ref(1000)
const defaultMemoryKb = ref(262144)

// ---- checker 参数 ----
const checkerTimeS = ref(5)
const checkerWallS = ref(11)
const checkerMemKb = ref(262144)
const checkerProcesses = ref(10)
const checkerMsgMax = ref(500)

// ---- 交互题参数 ----
const interactiveMemMarginKb = ref(65536)
const interactiveProcessesExtra = ref(8)

// ---- 调度参数 ----
const schedulerPollIntervalMs = ref(2000)
const schedulerConcurrency = ref(2)
const parallelCaseProblems = ref('')

// ---- 评测机参数（judge.* 运行参数）----
const judgingTimeoutMs = ref(600000)
const timeoutCheckIntervalMs = ref(60000)
const selfrunMaxConcurrent = ref(1)

// ---- 抗抖动（时间与稳定性）----
const toleranceFactor = ref(1.0)
const gracePercent = ref(0)
const retryCount = ref(2)

// ---- Studio 在线调试（studio.*，仅站长可改）----
const studioPracticeEnabled = ref(true)
const studioContestEnabled = ref(true)
const studioAllowContestMode = ref(true)
const studioRateLimitPerMin = ref(150)
const studioMaxRelayConcurrent = ref(8)
const studioStatus = ref<StudioWorkerStatus | null>(null)

// ---- C++ 评测参数（judge.cpp.*）----
const CPP_STD_OPTIONS = ['c++11', 'c++14', 'c++17', 'c++20', 'c++23']
const cppAllowedStds = ref<string[]>(['c++11', 'c++14', 'c++17', 'c++20', 'c++23'])
const cppDefaultStd = ref('c++17')
const cppDefaultOptimize = ref(true)

// 允许集合变化时，保证默认标准仍在集合内（原 JudgeCppSection 的联动逻辑）
function ensureDefaultStdInList() {
  if (cppAllowedStds.value.length && !cppAllowedStds.value.includes(cppDefaultStd.value)) {
    cppDefaultStd.value = cppAllowedStds.value[0]
  }
}

async function load() {
  loading.value = true
  try {
    const data = await adminGetSettings()
    outputExecLimitBytes.value = clamp(num(data['judge.output.execLimitBytes'], 8388608), 65536, 67_108_864)
    dynamicFactor.value = clamp(num(data['judge.output.dynamicFactor'], 2), 1, 100)
    minReadLimitBytes.value = clamp(num(data['judge.output.minReadLimitBytes'], 1048576), 1024, 134_217_728)
    fsizeFloorKb.value = clamp(num(data['judge.output.fsizeFloorKb'], 131072), 1024, 10_485_760)
    defaultTimeMs.value = clamp(num(data['judge.default.timeMs'], 1000), 100, 600_000)
    defaultMemoryKb.value = clamp(num(data['judge.default.memoryKb'], 262144), 16_384, 4_194_304)
    checkerTimeS.value = clamp(num(data['judge.checker.timeS'], 5), 1, 300)
    checkerWallS.value = clamp(num(data['judge.checker.wallS'], 11), 2, 600)
    checkerMemKb.value = clamp(num(data['judge.checker.memKb'], 262144), 16_384, 4_194_304)
    checkerProcesses.value = clamp(num(data['judge.checker.processes'], 10), 1, 256)
    checkerMsgMax.value = clamp(num(data['judge.checker.msgMax'], 500), 50, 10_000)
    interactiveMemMarginKb.value = clamp(num(data['judge.interactive.memMarginKb'], 65536), 0, 2_097_152)
    interactiveProcessesExtra.value = clamp(num(data['judge.interactive.processesExtra'], 8), 0, 128)
    schedulerPollIntervalMs.value = clamp(num(data['judge.scheduler.pollIntervalMs'], 2000), 100, 60_000)
    parallelCaseProblems.value = data['judge.scheduler.parallelCaseProblems'] || ''
    schedulerConcurrency.value = clamp(num(data['judge.scheduler.concurrency'], 1), 1, 16)
    // 评测机参数
    judgingTimeoutMs.value = clamp(num(data['judge.judgingTimeoutMs'], 600000), 1_000, 86_400_000)
    timeoutCheckIntervalMs.value = clamp(num(data['judge.timeoutCheckIntervalMs'], 60000), 1_000, 3_600_000)
    selfrunMaxConcurrent.value = clamp(num(data['judge.selfrunMaxConcurrent'], 1), 1, 8)
    // 抗抖动
    toleranceFactor.value = clamp(num(data['judge.time.toleranceFactor'], 1.0), 1.0, 10.0)
    gracePercent.value = clamp(num(data['judge.time.gracePercent'], 0), 0, 10)
    retryCount.value = clamp(num(data['judge.time.retryCount'], 2), 0, 10)
    // C++ 评测参数
    const allowedRaw = (data['judge.cpp.allowedStds'] ?? '').trim()
    const allowedList = allowedRaw.split(',').map((s) => s.trim()).filter(Boolean)
    cppAllowedStds.value = allowedList.length ? allowedList : [...CPP_STD_OPTIONS]
    cppDefaultStd.value = data['judge.cpp.defaultStd'] ?? 'c++17'
    ensureDefaultStdInList()
    cppDefaultOptimize.value = (data['judge.cpp.defaultOptimize'] ?? 'true') !== 'false'
    // Studio 在线调试参数
    studioPracticeEnabled.value = (data['studio.practiceEnabled'] ?? 'true') !== 'false'
    studioContestEnabled.value = (data['studio.contestEnabled'] ?? 'true') !== 'false'
    studioAllowContestMode.value = (data['studio.allowContestMode'] ?? 'true') !== 'false'
    studioRateLimitPerMin.value = clamp(num(data['studio.rateLimitPerMin'], 150), 30, 600)
    studioMaxRelayConcurrent.value = clamp(num(data['studio.maxRelayConcurrent'], 8), 1, 32)
    adminGetStudioStatus().then((s) => { studioStatus.value = s }).catch(() => { studioStatus.value = null })
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!cppAllowedStds.value.length) {
    ElMessage.warning('请至少保留一个允许的 C++ 标准')
    return
  }
  ensureDefaultStdInList()
  saving.value = true
  try {
    await adminUpdateSettings({
      'judge.output.execLimitBytes': String(Math.round(outputExecLimitBytes.value)),
      'judge.output.dynamicFactor': String(Math.round(dynamicFactor.value)),
      'judge.output.minReadLimitBytes': String(Math.round(minReadLimitBytes.value)),
      'judge.output.fsizeFloorKb': String(Math.round(fsizeFloorKb.value)),
      'judge.default.timeMs': String(Math.round(defaultTimeMs.value)),
      'judge.default.memoryKb': String(Math.round(defaultMemoryKb.value)),
      'judge.checker.timeS': String(Math.round(checkerTimeS.value)),
      'judge.checker.wallS': String(Math.round(checkerWallS.value)),
      'judge.checker.memKb': String(Math.round(checkerMemKb.value)),
      'judge.checker.processes': String(Math.round(checkerProcesses.value)),
      'judge.checker.msgMax': String(Math.round(checkerMsgMax.value)),
      'judge.interactive.memMarginKb': String(Math.round(interactiveMemMarginKb.value)),
      'judge.interactive.processesExtra': String(Math.round(interactiveProcessesExtra.value)),
      'judge.scheduler.pollIntervalMs': String(Math.round(schedulerPollIntervalMs.value)),
      'judge.scheduler.parallelCaseProblems': parallelCaseProblems.value.trim(),
      'judge.scheduler.concurrency': String(Math.round(schedulerConcurrency.value)),
      'judge.judgingTimeoutMs': String(Math.round(judgingTimeoutMs.value)),
      'judge.timeoutCheckIntervalMs': String(Math.round(timeoutCheckIntervalMs.value)),
      'judge.selfrunMaxConcurrent': String(clamp(Math.round(selfrunMaxConcurrent.value), 1, 8)),
      'judge.time.toleranceFactor': String(toleranceFactor.value),
      'judge.time.gracePercent': String(Math.round(gracePercent.value)),
      'judge.time.retryCount': String(Math.round(retryCount.value)),
      'judge.cpp.allowedStds': cppAllowedStds.value.join(','),
      'judge.cpp.defaultStd': cppDefaultStd.value,
      'judge.cpp.defaultOptimize': cppDefaultOptimize.value ? 'true' : 'false',
      'studio.practiceEnabled': studioPracticeEnabled.value ? 'true' : 'false',
      'studio.contestEnabled': studioContestEnabled.value ? 'true' : 'false',
      'studio.allowContestMode': studioAllowContestMode.value ? 'true' : 'false',
      'studio.rateLimitPerMin': String(clamp(Math.round(studioRateLimitPerMin.value), 30, 600)),
      'studio.maxRelayConcurrent': String(clamp(Math.round(studioMaxRelayConcurrent.value), 1, 32)),
    })
    ElMessage.success('测评配置已保存，下次判题即生效（无需重启）')
  } finally {
    saving.value = false
  }
}

onMounted(() => load())
</script>

<template>
  <div class="judge-config" v-loading="loading">
    <div class="page-head">
      <div class="oj-eyebrow">judge.config</div>
      <h1 class="page-title">测评配置</h1>
      <p class="page-sub">
        判题器运行参数集中管理，全部热生效（保存后下次判题即按新值运行，无需重启服务）。
      </p>
    </div>

    <el-alert
      type="warning"
      :closable="false"
      show-icon
      title="修改请谨慎"
      description="这些参数直接控制判题沙箱的资源限制。过小的限制可能导致正常提交被判超时/超内存，过大则可能影响服务器稳定性。建议保持默认值，确需调整时小幅试验。"
      class="top-alert"
    />

    <!-- 安全保护 -->
    <el-card shadow="never" class="config-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">安全保护</span>
          <span class="card-desc">输出防护，防止死循环刷爆磁盘或内存（输出上限按答案动态计算，见下方「动态输出上限」）</span>
        </div>
      </template>

      <el-form label-width="180px" label-position="left" class="config-form">
        <el-form-item label="子进程输出上限">
          <el-input-number v-model="outputExecLimitBytes" :min="65536" :max="67108864" :step="65536" />
          <span class="unit-hint">字节</span>
          <div class="form-hint">
            isolate 等子进程的 stdout/stderr 读取上限（防止异常输出撑爆判题堆）。默认 8388608 字节（8 MB）。
            范围 65536 ~ 67108864。
          </div>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 动态输出上限 -->
    <el-card shadow="never" class="config-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">动态输出上限</span>
          <span class="card-desc">按答案文件大小动态计算输出限制，防无限输出又不误伤大输出题</span>
        </div>
      </template>

      <el-form label-width="180px" label-position="left" class="config-form">
        <el-form-item label="答案放大因子">
          <el-input-number v-model="dynamicFactor" :min="1" :max="100" :step="1" />
          <span class="unit-hint">×</span>
          <div class="form-hint">
            每测试点输出上限 = 该点答案文件大小 × 此因子。默认 2 倍。范围 1 ~ 100。
          </div>
        </el-form-item>

        <el-form-item label="读截断下限">
          <el-input-number v-model="minReadLimitBytes" :min="1024" :max="134217728" :step="1024" />
          <span class="unit-hint">字节</span>
          <div class="form-hint">
            读取学生输出的截断下限：答案很小时也至少读这么多（避免小答案题误伤）。默认 1048576 字节（1 MB）。范围 1024 ~ 134217728。
          </div>
        </el-form-item>

        <el-form-item label="fsize 下限">
          <el-input-number v-model="fsizeFloorKb" :min="1024" :max="10485760" :step="1024" />
          <span class="unit-hint">KB</span>
          <div class="form-hint">
            输出文件硬保护（SIGXFSZ）的下限：答案很小时也至少给这么多磁盘写入空间。默认 131072 KB（128 MB）。范围 1024 ~ 10485760。
          </div>
        </el-form-item>

        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="工作原理"
          description="每个测试点判题时，先读取该点答案文件的字节数，按「答案大小 × 因子」计算该点的输出上限（读截断和 fsize 都各有一个下限）。这样既不会因固定上限太小误伤大输出题，也不会因固定上限太大让死循环程序写爆磁盘。"
          class="dynamic-alert"
        />
      </el-form>
    </el-card>

    <!-- 默认限制 -->
    <el-card shadow="never" class="config-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">默认限制</span>
          <span class="card-desc">题目未单独设置时限/内存时的兜底值</span>
        </div>
      </template>

      <el-form label-width="180px" label-position="left" class="config-form">
        <el-form-item label="默认时限">
          <el-input-number v-model="defaultTimeMs" :min="100" :max="600000" :step="100" />
          <span class="unit-hint">毫秒</span>
          <div class="form-hint">
            题目未配置 timeMs 时的默认时间限制。默认 1000 ms（1 秒）。范围 100 ~ 600000。
          </div>
        </el-form-item>

        <el-form-item label="默认内存">
          <el-input-number v-model="defaultMemoryKb" :min="16384" :max="4194304" :step="16384" />
          <span class="unit-hint">KB</span>
          <div class="form-hint">
            题目未配置 memoryKb 时的默认内存限制。默认 262144 KB（256 MB）。范围 16384 ~ 4194304。
          </div>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- checker 参数 -->
    <el-card shadow="never" class="config-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">Checker / 评分器</span>
          <span class="card-desc">SPJ / testlib / scorer 等 checker 程序的运行限制</span>
        </div>
      </template>

      <el-form label-width="180px" label-position="left" class="config-form">
        <el-form-item label="运行时限">
          <el-input-number v-model="checkerTimeS" :min="1" :max="300" :step="1" />
          <span class="unit-hint">秒</span>
          <div class="form-hint">
            checker 程序的 CPU 时间上限。默认 5 秒。范围 1 ~ 300。
          </div>
        </el-form-item>

        <el-form-item label="墙钟时限">
          <el-input-number v-model="checkerWallS" :min="2" :max="600" :step="1" />
          <span class="unit-hint">秒</span>
          <div class="form-hint">
            checker 程序的墙钟时间上限（含 IO 等待）。默认 11 秒。范围 2 ~ 600。
          </div>
        </el-form-item>

        <el-form-item label="内存上限">
          <el-input-number v-model="checkerMemKb" :min="16384" :max="4194304" :step="16384" />
          <span class="unit-hint">KB</span>
          <div class="form-hint">
            checker 程序的物理内存上限（cgroup）。默认 262144 KB（256 MB）。范围 16384 ~ 4194304。
          </div>
        </el-form-item>

        <el-form-item label="进程数上限">
          <el-input-number v-model="checkerProcesses" :min="1" :max="256" :step="1" />
          <span class="unit-hint">个</span>
          <div class="form-hint">
            checker 程序允许创建的最大进程/线程数。默认 10。范围 1 ~ 256。
          </div>
        </el-form-item>

        <el-form-item label="消息最大长度">
          <el-input-number v-model="checkerMsgMax" :min="50" :max="10000" :step="50" />
          <span class="unit-hint">字符</span>
          <div class="form-hint">
            checker 输出（stdout+stderr）存入判题消息的最大长度，超出截断。默认 500 字符。范围 50 ~ 10000。
          </div>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 交互题参数 -->
    <el-card shadow="never" class="config-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">交互题</span>
          <span class="card-desc">交互题运行器 / 交互器的额外资源开销</span>
        </div>
      </template>

      <el-form label-width="180px" label-position="left" class="config-form">
        <el-form-item label="内存余量">
          <el-input-number v-model="interactiveMemMarginKb" :min="0" :max="2097152" :step="8192" />
          <span class="unit-hint">KB</span>
          <div class="form-hint">
            交互题中叠加到题面内存限制上的余量（运行器 + 交互器的内存开销）。
            默认 65536 KB（64 MB）。范围 0 ~ 2097152。
          </div>
        </el-form-item>

        <el-form-item label="额外进程数">
          <el-input-number v-model="interactiveProcessesExtra" :min="0" :max="128" :step="1" />
          <span class="unit-hint">个</span>
          <div class="form-hint">
            在语言默认进程数基础上额外放开的进程数（运行器 + 交互器）。默认 8。范围 0 ~ 128。
          </div>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- C++ 评测参数 -->
    <el-card shadow="never" class="config-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">C++ 评测参数</span>
          <span class="card-desc">学生提交 C++ 时的编译标准与优化选项</span>
        </div>
      </template>

      <el-form label-width="180px" label-position="left" class="config-form">
        <el-form-item label="允许的编译标准">
          <el-checkbox-group v-model="cppAllowedStds" @change="ensureDefaultStdInList">
            <el-checkbox v-for="s in CPP_STD_OPTIONS" :key="s" :value="s">{{ s }}</el-checkbox>
          </el-checkbox-group>
          <div class="form-hint">学生提交 C++ 时可选的标准；未勾选的标准提交会被拒绝（400）</div>
        </el-form-item>

        <el-form-item label="默认编译标准">
          <el-select v-model="cppDefaultStd" class="std-default-select">
            <el-option v-for="s in cppAllowedStds" :key="s" :label="s" :value="s" />
          </el-select>
          <span class="unit-hint">提交页 C++ 标准下拉的默认选项</span>
        </el-form-item>

        <el-form-item label="默认开启 -O2">
          <el-switch v-model="cppDefaultOptimize" />
          <span class="unit-hint">提交页「开启 -O2」勾选项的默认状态</span>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 评测机运行参数 -->
    <el-card shadow="never" class="config-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">评测机运行参数</span>
          <span class="card-desc">超时回收 / 自测并发，全部热生效</span>
        </div>
      </template>

      <el-form label-width="180px" label-position="left" class="config-form">
        <el-form-item label="判题超时阈值">
          <el-input-number v-model="judgingTimeoutMs" :min="1000" :max="86400000" :step="10000" />
          <span class="unit-hint">毫秒（热生效）</span>
          <div class="form-hint">
            推荐 600000ms（10 分钟）：一条记录持续「判题中」超过该时长即视为卡死，回收后重判。
            必须远大于最长正常判题时间，否则会误伤正在判的记录。范围 1000 ~ 86400000。
          </div>
        </el-form-item>

        <el-form-item label="超时回收周期">
          <el-input-number v-model="timeoutCheckIntervalMs" :min="1000" :max="3600000" :step="1000" />
          <span class="unit-hint">毫秒（热生效）</span>
          <div class="form-hint">
            推荐 60000ms（1 分钟）：多久扫描一次卡死记录。扫描开销很小。范围 1000 ~ 3600000。
          </div>
        </el-form-item>

        <el-form-item label="自测并发数">
          <el-input-number v-model="selfrunMaxConcurrent" :min="1" :max="8" :step="1" />
          <span class="unit-hint">个（热生效）</span>
          <div class="form-hint">
            推荐 1：同时最多几个「自测运行」在跑（同一用户始终只允许 1 个，不受此值影响）。
            2 核小机器建议保持 1，过大可能与正式判题抢资源。范围 1 ~ 8，越界自动截取。
          </div>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 调度参数 -->
    <el-card shadow="never" class="config-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">调度</span>
          <span class="card-desc">判题调度器的轮询与并发控制</span>
        </div>
      </template>

      <el-form label-width="180px" label-position="left" class="config-form">
        <el-form-item label="轮询间隔">
          <el-input-number v-model="schedulerPollIntervalMs" :min="100" :max="60000" :step="100" />
          <span class="unit-hint">毫秒（热生效）</span>
          <div class="form-hint">
            调度器多久扫一次待判队列。太小费 CPU，太大判题延迟。默认 2000 ms（2 秒）。范围 100 ~ 60000。
          </div>
        </el-form-item>

        <el-form-item label="并发数">
          <el-input-number v-model="schedulerConcurrency" :min="1" :max="16" :step="1" />
          <span class="unit-hint">道（热生效）</span>
          <div class="form-hint">
            同时判题的最大并发数。每个并发占用独立的 isolate 沙箱（编译箱 + 运行箱各一个）。
            2 核机器建议 2~4，核数多可适当提高。默认 2。范围 1 ~ 16。
            <br /><b>注意：</b>并发数变更后，新的调度周期会重建线程池，正在判的任务不受影响。
          </div>
        </el-form-item>

        <el-form-item label="逐点并行试点题号">
          <el-input v-model="parallelCaseProblems" placeholder="CCF0320" />
          <div class="form-hint">
            题号用逗号或空格分隔。普通题可借用空闲判题槽，同时执行最多两个测试点。
            有提交等待时优先处理新提交。留空时所有题逐点串行。
          </div>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 时间与稳定性（抗抖动） -->
    <el-card shadow="never" class="config-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">时间与稳定性</span>
          <span class="card-desc">抗机器抖动：时限宽容 + TLE/MLE 智能重试，全部热生效</span>
        </div>
      </template>

      <el-form label-width="180px" label-position="left" class="config-form">
        <el-form-item label="时限宽容系数">
          <el-input-number v-model="toleranceFactor" :min="1.0" :max="10.0" :step="0.1" :precision="2" />
          <span class="unit-hint">×（支持小数）</span>
          <div class="form-hint">
            题面时限先乘以此系数，再加上下方的额外宽限。默认 1.0，只影响运行时间。
          </div>
        </el-form-item>

        <el-form-item label="额外时限宽限">
          <el-input-number v-model="gracePercent" :min="0" :max="10" :step="1" />
          <span class="unit-hint">%</span>
          <div class="form-hint">
            按原题面时限计算，最少加 10 毫秒，最多加 100 毫秒。设为 0 即关闭。
            例如题面 1 秒，倍率 1.5、额外宽限 5%，实际时限为 1.55 秒。
          </div>
        </el-form-item>

        <el-form-item label="单点重试上限">
          <el-input-number v-model="retryCount" :min="0" :max="10" :step="1" />
          <span class="unit-hint">次（整数）</span>
          <div class="form-hint">
            CPU 时间达到上限的测试点直接采用超时结果。CPU 时间低于上限的墙钟超时最多重试一次。
            内存超限按此上限重试。默认 2，范围 0 ~ 10，设为 0 即关闭重试。
          </div>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card class="config-card" shadow="never">
      <template #header>
        <div class="card-head">
          <span class="card-title">Studio 在线调试配置</span>
          <span class="card-desc">全站热生效，仅站长可修改；单场比赛/作业需在编辑弹窗内单独开启</span>
        </div>
      </template>
      <el-form label-width="180px" class="config-form">
        <el-form-item label="基础设施状态">
          <el-tag v-if="!studioStatus" type="info" effect="plain">未获取</el-tag>
          <el-tag v-else-if="!studioStatus.infraEnabled" type="info" effect="plain">环境变量未开启</el-tag>
          <el-tag v-else-if="studioStatus.workerReachable" type="success" effect="plain">Worker 正常</el-tag>
          <el-tag v-else type="danger" effect="plain">Worker 不可达</el-tag>
          <span v-if="studioStatus" class="unit-hint">当前活跃中继：{{ studioStatus.activeRelays }}</span>
        </el-form-item>
        <el-form-item label="全站练习调试总开关">
          <el-switch v-model="studioPracticeEnabled" active-text="开启" inactive-text="关闭" />
          <div class="form-hint">关闭后，普通题库练习页不再显示 Studio 调试入口。</div>
        </el-form-item>
        <el-form-item label="比赛/作业调试总开关">
          <el-switch v-model="studioContestEnabled" active-text="开启" inactive-text="关闭" />
          <div class="form-hint">总开关关闭后，即使单场比赛/作业勾选开启也统一拦截。</div>
        </el-form-item>
        <el-form-item label="允许备赛账号使用">
          <el-switch v-model="studioAllowContestMode" active-text="允许" inactive-text="禁止" />
          <div class="form-hint">仅在「已开启 Studio 调试的比赛/作业」页面内对备赛账号生效。</div>
        </el-form-item>
        <el-form-item label="每用户每分钟请求上限">
          <el-input-number v-model="studioRateLimitPerMin" :min="30" :max="600" :step="10" />
          <span class="unit-hint">次/分钟（默认 150，范围 30 ~ 600）</span>
        </el-form-item>
        <el-form-item label="全局最大中继并发">
          <el-input-number v-model="studioMaxRelayConcurrent" :min="1" :max="32" :step="1" />
          <span class="unit-hint">个并发（默认 8，范围 1 ~ 32）</span>
        </el-form-item>
      </el-form>
    </el-card>

    <div class="save-bar">
      <el-button type="primary" :loading="saving" size="large" @click="save">
        保存全部配置
      </el-button>
      <span class="save-hint">保存后下次判题即生效，无需重启</span>
    </div>
  </div>
</template>

<style scoped>
.judge-config {
  min-height: 100%;
  padding-bottom: 80px;
}

.page-head {
  margin-bottom: 16px;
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

.top-alert {
  margin-bottom: 16px;
}

.config-card {
  margin-bottom: 16px;
}

.card-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
}

.card-title {
  font-family: var(--oj-font-serif);
  font-size: 18px;
  font-weight: 700;
  color: var(--oj-text);
}

.card-desc {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.config-form {
  max-width: 720px;
}

.form-hint {
  margin-top: 6px;
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
}

.unit-hint {
  margin-left: 12px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.std-default-select {
  width: 160px;
}

.save-bar {
  position: sticky;
  bottom: 0;
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 12px 16px;
  margin: 0 -16px;
  background: var(--oj-bg);
  border-top: 1px solid var(--oj-border-light);
  backdrop-filter: blur(8px);
}

.save-hint {
  font-size: 13px;
  color: var(--oj-text-muted);
}

@media (max-width: 640px) {
  .config-form :deep(.el-form-item__label) {
    width: 140px !important;
  }
}
</style>
