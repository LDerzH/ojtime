import { computed, ref, watch, type Ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { submitCode } from '@/api/record'
import {
  clearObjectiveDraft,
  getObjectiveDraft,
  saveObjectiveDraft,
} from '@/api/objectiveDraft'
import {
  isAnswerEmpty,
  parseObjective,
  serializeAnswers,
  unansweredKeys,
  type ObjectiveAnswers,
} from '@/utils/objective'
import type { ProblemVO } from '@/types/api'

/** 本地草稿存储键：按用户 + 题目隔离 */
function draftKey(pid: string, userId?: number | string | null): string {
  const u = userId ?? 'anon'
  return `oj-objective-draft:${u}:${pid}`
}

/** 服务端保存节流间隔（毫秒） */
const REMOTE_SAVE_DEBOUNCE_MS = 800

/**
 * 客观题作答逻辑（题面页 / 独立提交页共用）。
 *
 * 负责：
 * - 解析题面控件、维护作答映射
 * - **服务端草稿（阶段67，跨设备同步）优先 + localStorage 离线兜底**：
 *     进入题目页优先读服务端草稿；服务端不可用 / 未登录时回退 localStorage；
 *     作答变化节流保存到服务端（同时写 localStorage 兜底）；
 *     提交成功后清除服务端 + 本地草稿。
 * - 题号导航的「已作答 / 未作答」状态
 * - 提交（YAML）与未作答提醒
 *
 * 注意：本 composable 不负责路由跳转，提交结果由调用方决定如何展示。
 */
export function useObjectiveAnswer(
  problem: Ref<ProblemVO | null>,
  opts: {
    pid?: Ref<string | undefined>
    userId?: Ref<number | string | null | undefined>
    /** 是否启用服务端草稿同步（已登录时为 true）；缺省 / false = 仅 localStorage */
    sync?: Ref<boolean>
  } = {},
) {
  /** 题号 → 答案（string 或 string[]） */
  const answers = ref<ObjectiveAnswers>({})
  const submitting = ref(false)

  /** 题面里的全部控件（按出现顺序） */
  const controls = computed(() => parseObjective(problem.value?.content ?? '').controls)

  /** 当前草稿键（用户 + 题目） */
  const storageKey = computed(() => {
    const pid = opts.pid?.value ?? problem.value?.pid
    if (!pid) return ''
    return draftKey(pid, opts.userId?.value)
  })

  /** 服务端同步开关（已登录 + 有题目 id 才启用） */
  const syncEnabled = computed(() => !!opts.sync?.value && !!problem.value?.id)

  /** 当前题目 id（服务端草稿按 id 定位） */
  const problemId = computed<number | null>(() => problem.value?.id ?? null)

  /** 是否存在草稿（用于提示） */
  const hasDraft = ref(false)

  /** 已完成首次草稿载入（之后用户改动才回写；避免初始默认值把服务端草稿清掉） */
  let hydrated = false
  /** 正在载入草稿（期间不触发保存） */
  let loading = false
  /** 服务端保存节流定时器 */
  let remoteTimer: number | null = null
  /** 已请求过清除、避免重复 DELETE */
  let remoteClearRequested = false

  /** 只保留「真正作答」的条目（空串/空数组不算），用于草稿存/清判定 */
  function effectiveAnswers(): ObjectiveAnswers {
    const out: ObjectiveAnswers = {}
    for (const [k, v] of Object.entries(answers.value)) {
      if (!isAnswerEmpty(v)) out[k] = v as string | string[]
    }
    return out
  }

  // ---- localStorage（离线兜底） ----

  function readLocal(): ObjectiveAnswers | null {
    const key = storageKey.value
    if (!key) return null
    try {
      const raw = localStorage.getItem(key)
      if (!raw) return null
      const obj = JSON.parse(raw)
      const saved = obj?.answers
      if (saved && typeof saved === 'object') return saved as ObjectiveAnswers
    } catch {
      // 解析失败忽略，不影响使用
    }
    return null
  }

  function writeLocal() {
    const key = storageKey.value
    if (!key) return
    try {
      localStorage.setItem(key, JSON.stringify({ answers: answers.value, savedAt: Date.now() }))
    } catch {
      // 存储满/隐私模式等，静默忽略
    }
  }

  function removeLocal() {
    const key = storageKey.value
    if (!key) return
    try {
      localStorage.removeItem(key)
    } catch {
      // ignore
    }
  }

  // ---- 服务端（跨设备同步） ----

  function cancelRemoteTimer() {
    if (remoteTimer !== null) {
      window.clearTimeout(remoteTimer)
      remoteTimer = null
    }
  }

  /** 节流保存到服务端（静默失败：服务端不可用时保留 localStorage 兜底） */
  function scheduleRemoteSave(payload: ObjectiveAnswers) {
    if (!syncEnabled.value) return
    const pid = problemId.value
    if (!pid) return
    cancelRemoteTimer()
    remoteClearRequested = false
    remoteTimer = window.setTimeout(() => {
      remoteTimer = null
      if (!syncEnabled.value) return
      saveObjectiveDraft(pid, payload).catch(() => {
        // 静默：依赖 localStorage 兜底，不打扰学生
      })
    }, REMOTE_SAVE_DEBOUNCE_MS)
  }

  /** 清除服务端草稿（幂等；节流窗口内合并为一次） */
  function scheduleRemoteClear() {
    if (!syncEnabled.value) return
    const pid = problemId.value
    if (!pid) return
    cancelRemoteTimer()
    if (remoteClearRequested) return
    remoteClearRequested = true
    clearObjectiveDraft(pid).catch(() => {
      // 静默失败；下次作答保存会重新建立草稿
    })
  }

  /** 载入草稿：服务端优先，本地兜底 */
  async function loadDraft() {
    const key = storageKey.value
    if (!key) return
    // 已请求服务端同步但题目尚未就绪：先不 hydrite（等 syncEnabled 就绪再载入），
    // 否则「空答案」可能被当成用户清空而误删服务端草稿
    if (opts.sync?.value && !problemId.value) {
      return
    }
    loading = true
    try {
      const local = readLocal()
      if (syncEnabled.value && problemId.value) {
        try {
          const remote = await getObjectiveDraft(problemId.value)
          const ra = remote?.answers as ObjectiveAnswers | undefined
          if (ra && Object.keys(ra).length > 0) {
            answers.value = ra
            hasDraft.value = true
            writeLocal() // 顺带刷新本地缓存
            return
          }
        } catch {
          // 服务端不可用 → 回退本地
        }
      }
      if (local && Object.keys(local).length > 0) {
        answers.value = local
        hasDraft.value = true
      }
    } finally {
      loading = false
      hydrated = true
    }
  }

  /** 保存草稿：有真正作答 → 写本地 + 节流写服务端；全空 → 清本地 + 清服务端 */
  function persistAnswers() {
    if (!hydrated || loading) {
      return
    }
    const eff = effectiveAnswers()
    if (Object.keys(eff).length === 0) {
      hasDraft.value = false
      removeLocal()
      scheduleRemoteClear()
      return
    }
    hasDraft.value = true
    writeLocal()
    scheduleRemoteSave(eff)
  }

  // 答案变化 → 保存（深比较，避免重复写；hydrated 前的默认值不算改动）
  watch(
    answers,
    () => persistAnswers(),
    { deep: true },
  )

  // 题目 / 用户变化（含首次加载）→ 恢复对应草稿
  watch(
    storageKey,
    (newKey, oldKey) => {
      cancelRemoteTimer()
      remoteClearRequested = false
      hydrated = false
      answers.value = {}
      hasDraft.value = false
      // 兼容：userInfo 异步到达前可能先以 anon 存过草稿，迁移到真实用户键
      if (newKey && oldKey && newKey !== oldKey) {
        try {
          const legacy = localStorage.getItem(oldKey)
          if (legacy && !localStorage.getItem(newKey)) {
            localStorage.setItem(newKey, legacy)
            localStorage.removeItem(oldKey)
          }
        } catch {
          // ignore
        }
      }
      void loadDraft()
    },
    { immediate: true },
  )

  // 同步条件就绪（题目加载完成 / 登录态就绪）→
  //   · 尚无真正作答：从服务端拉取草稿（修复「初始渲染时题目 id 尚未就绪导致漏拉」）
  //   · 已有本地作答：把本地草稿补传到服务端
  watch(syncEnabled, (on) => {
    if (!on) return
    const eff = effectiveAnswers()
    if (Object.keys(eff).length === 0) {
      void loadDraft()
    } else {
      hasDraft.value = true
      scheduleRemoteSave(eff)
    }
  })

  /** 某个题号是否已作答（非空） */
  function isAnswered(key: string): boolean {
    return !isAnswerEmpty(answers.value[key])
  }

  /** 已作答数量 */
  const answeredCount = computed(() => controls.value.filter((c) => isAnswered(c.key)).length)

  /** 未作答题号列表 */
  const unanswered = computed(() => unansweredKeys(controls.value, answers.value))

  /** 作答进度百分比（0~100） */
  const progress = computed(() => {
    const total = controls.value.length
    if (!total) return 0
    return Math.round((answeredCount.value / total) * 100)
  })

  /** 清除草稿（本地 + 服务端） */
  function clearDraft() {
    cancelRemoteTimer()
    removeLocal()
    scheduleRemoteClear()
    hasDraft.value = false
  }

  /**
   * 提交客观题答案。
   *
   * @param opts.problemId 题目 id
   * @param opts.contestId 比赛 id（可选）
   * @param opts.confirmUnanswered 未作答时是否弹确认（默认 true）
   * @returns 提交成功返回 record；用户取消或校验失败返回 null
   */
  async function submit(opts: {
    problemId: number
    contestId?: number
    confirmUnanswered?: boolean
  }): Promise<{ id: number } | null> {
    const { confirmUnanswered = true } = opts
    const miss = unanswered.value
    if (confirmUnanswered && miss.length > 0) {
      try {
        await ElMessageBox.confirm(
          `还有 ${miss.length} 题未作答（题号 ${miss.join('、')}），确定提交吗？`,
          '未作答提醒',
          { confirmButtonText: '仍要提交', cancelButtonText: '返回作答', type: 'warning' },
        )
      } catch {
        return null
      }
    }

    const yaml = serializeAnswers(answers.value)
    if (!yaml.trim()) {
      ElMessage.warning('请先作答')
      return null
    }

    submitting.value = true
    try {
      const record = await submitCode({
        problemId: opts.problemId,
        contestId: opts.contestId,
        language: '_',
        code: yaml,
      })
      // 提交成功 → 清除草稿（本地 + 服务端），跨设备也不再残留
      clearDraft()
      ElMessage.success('提交成功，正在判题…')
      return record
    } catch {
      // 错误提示由 request 拦截器统一弹出
      return null
    } finally {
      submitting.value = false
    }
  }

  /** 重置全部作答（清空；同时清掉本地与服务端草稿） */
  function reset() {
    cancelRemoteTimer()
    loading = true
    answers.value = {}
    loading = false
    clearDraft()
  }

  return {
    answers,
    submitting,
    controls,
    isAnswered,
    answeredCount,
    unanswered,
    progress,
    hasDraft,
    syncEnabled,
    submit,
    reset,
  }
}
