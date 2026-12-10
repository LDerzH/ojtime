import { defineStore } from 'pinia'

/**
 * AI 悬浮气泡 / 面板的全局状态。
 *
 * 由 Layout 挂载的 <AiWidget> 读写；题目页（ProblemDetail）在挂载/卸载时登记/清除
 * 「当前题目」，从而让用户「直接点气泡」也能自动识别当前题。
 *
 * 状态分层：
 * - open / loaded / available：面板开合与气泡可见性；
 * - currentProblemId / currentPid：**当前所在页面**自动识别到的题目（题目页挂载时写入，
 *   离开时清空）。`currentProblemId` 使用题目**内部 id**，`currentPid` 为展示编号；
 * - useCurrentProblem：面板内开关「就当前题目提问」，默认勾选；
 * - problemId / pid：**实际带入问答**的题目上下文（= 开关开启且有当前题时取 current*，
 *   否则为空）。最终由 AiWidget 透传给 <AiChatCore>，也是发给 /api/ai/chat 的 problemId。
 */
export const useAiWidgetStore = defineStore('aiWidget', {
  state: () => ({
    /** 面板是否展开 */
    open: false,
    /** 是否已加载过 AI 状态（用于决定气泡是否渲染） */
    loaded: false,
    /** AI 是否可用（enabled && configured）——气泡显示条件之一 */
    available: false,

    /** 当前页面自动识别到的题目内部 id（题目页外为 null） */
    currentProblemId: null as number | null,
    /** 当前页面自动识别到的题面编号（显示用，题目页外为 ''） */
    currentPid: '',
    /** 当前页面自动识别到的题目标题（显示用） */
    currentTitle: '',
    /** 是否就当前题目提问（面板内开关，默认勾选） */
    useCurrentProblem: true,

    /** 实际带入问答的题目内部 id */
    problemId: null as number | null,
    /** 实际带入问答的题面编号（显示用） */
    pid: '',
    /** 实际带入问答的题目标题（显示用） */
    title: '',

    /**
     * 比赛锁定：OI 赛制比赛进行中，禁用 AI 提问。
     *
     * 由题目页（ProblemDetail）在识别到「OI 比赛 + 未结束」时置位，离开时清除。
     * 锁定时气泡不可用、面板不可开，并提示「等待比赛结束」。
     */
    contestLocked: false,
    /** 锁定原因文案（用于面板/气泡提示） */
    contestLockMsg: '',
  }),

  actions: {
    /**
     * 设置/清除比赛锁定。
     *
     * 锁定时强制关闭已展开的面板，避免残留已打开的对话。
     */
    setContestLock(locked: boolean, msg = '') {
      this.contestLocked = locked
      this.contestLockMsg = locked ? msg : ''
      if (locked) {
        this.open = false
        // 锁定期间不携带题目上下文，避免锁仅在前端视觉层
        this.useCurrentProblem = false
        this.syncContext()
      } else {
        this.useCurrentProblem = true
        this.syncContext()
      }
    },
    /** 依据「当前题目 + 开关」重算实际上下文（唯一的计算入口） */
    syncContext() {
      if (this.useCurrentProblem && this.currentProblemId != null) {
        this.problemId = this.currentProblemId
        this.pid = this.currentPid
        this.title = this.currentTitle
      } else {
        this.problemId = null
        this.pid = ''
        this.title = ''
      }
    },

    /** 点气泡：开合面板（打开时按当前开关同步一次上下文） */
    toggle() {
      if (this.open) {
        this.open = false
      } else {
        this.openPanel()
      }
    },

    /** 打开面板（气泡路径）：按当前「当前题目 + 开关」决定是否带题 */
    openPanel() {
      this.syncContext()
      this.open = true
    },

    /**
     * 打开面板并可显式带入题目上下文（题目页「问 AI」按钮路径）。
     * 带入题目时把其登记为「当前题目」并**默认勾选**「就当前题目提问」。
     */
    openWith(problemId: number | null = null, pid = '', title = '') {
      if (problemId != null) {
        this.currentProblemId = problemId
        this.currentPid = pid
        this.currentTitle = title
        this.useCurrentProblem = true
      }
      this.syncContext()
      this.open = true
    },

    /** 题目页挂载 / 题目变化：登记当前题目并同步上下文 */
    setCurrentProblem(problemId: number, pid: string, title = '') {
      this.currentProblemId = problemId
      this.currentPid = pid
      this.currentTitle = title
      this.syncContext()
    },

    /** 题目页离开：清除当前题目（回到通用答疑） */
    clearCurrentProblem() {
      this.currentProblemId = null
      this.currentPid = ''
      this.currentTitle = ''
      this.syncContext()
    },

    /** 设置面板内开关「就当前题目提问」 */
    setUseCurrentProblem(v: boolean) {
      this.useCurrentProblem = v
      this.syncContext()
    },

    close() {
      this.open = false
    },

    /** 清除题目上下文（回到通用答疑） */
    clearContext() {
      this.problemId = null
      this.pid = ''
    },
  },
})
