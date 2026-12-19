import request from './request'
import type {
  ProblemAttachmentVO,
  ProblemCheckerVO,
  ProblemCreateRequest,
  ProblemDataFileVO,
  ProblemDataVO,
  ProblemPageVO,
  ProblemTag,
  ProblemUpdateRequest,
  ProblemVO,
  RunCodeRequest,
  RunCodeResult,
  SubtaskVO,
} from '@/types/api'

/**
 * 题目模块接口（/api/problems、/api/tags）。
 *
 * 注意：request 响应拦截器已统一解包 {code,message,data}，
 * 这里返回值类型即 data 载荷本身。
 */

/** 题目列表查询参数 */
export interface ProblemListParams {
  page?: number
  size?: number
  /** 标题/pid 模糊搜索 */
  keyword?: string
  /** 难度 1-10（兼容旧调用：单个） */
  difficulty?: number
  /** 多难度筛选（OR：任一命中） */
  difficulties?: number[]
  /** 兼容旧调用：单个标签 */
  tagId?: number
  /** 多标签筛选（与 tagMatch 配合） */
  tagIds?: number[]
  /** OR=任一命中（默认）/ AND=全部命中，仅 tagIds 多选时生效 */
  tagMatch?: 'OR' | 'AND'
  /** 排序：不传/空=默认（按题号升序）；latest=最新题目 */
  sort?: '' | 'latest'
  isPublic?: boolean
  dataIssues?: boolean
}

/** 分页查询题目列表 */
export function listProblems(params: ProblemListParams = {}) {
  return request.get<unknown, ProblemPageVO>('/problems', { params })
}

/** 按展示编号 pid 查询题面 */
/**
 * 题面详情。
 *
 * @param contestId 可选比赛 id：从比赛进入时传入。
 *                  若该比赛为 OI 赛制且仍在进行中，后端不返回 myStatus（盲测保护）。
 */
export function getProblemByPid(pid: string, contestId?: number) {
  return request.get<unknown, ProblemVO>(`/problems/${encodeURIComponent(pid)}`, {
    params: contestId != null ? { contestId } : undefined,
  })
}

/** 查询全部题目标签（登录即可，公开接口） */
export function listTags() {
  return request.get<unknown, ProblemTag[]>('/tags')
}

/** 创建题目（教师/管理员） */
export function createProblem(data: ProblemCreateRequest) {
  return request.post<unknown, ProblemVO>('/problems', data)
}

/** 更新题目（教师仅自己创建的题，管理员任意） */
export function updateProblem(id: number, data: ProblemUpdateRequest) {
  return request.put<unknown, ProblemVO>(`/problems/${id}`, data)
}

/** 软删除题目 */
export function deleteProblem(id: number) {
  return request.delete<unknown, null>(`/problems/${id}`)
}

/** 上传测试数据 zip（multipart，file 字段） */
export function uploadProblemData(id: number, file: File, onProgress?: (percent: number) => void) {
  const fd = new FormData()
  fd.append('file', file)
  return request.post<unknown, ProblemDataVO>(`/problems/${id}/data`, fd, {
    onUploadProgress: (e) => {
      if (onProgress && e.total) onProgress(Math.round((e.loaded / e.total) * 100))
    },
  })
}

/** 查看测试数据当前版本信息（不含文件内容） */
export function getProblemData(id: number) {
  return request.get<unknown, ProblemDataVO>(`/problems/${id}/data`)
}

/** 读取单个测试数据文件内容（在线预览；>512KB 会截断，truncated=true） */
export function getProblemDataFile(id: number, name: string) {
  return request.get<unknown, ProblemDataFileVO>(`/problems/${id}/data/file`, {
    params: { name },
  })
}

/** 下载整套测试数据 zip（流式返回 Blob） */
export function downloadProblemData(id: number) {
  return request.get<unknown, Blob>(`/problems/${id}/data/download`, {
    responseType: 'blob',
  })
}

/** 下载单个测试数据文件（完整内容，不截断；流式返回 Blob） */
export function downloadProblemDataFile(id: number, name: string) {
  return request.get<unknown, Blob>(`/problems/${id}/data/file/download`, {
    params: { name },
    responseType: 'blob',
  })
}

/** 修改单个已存在的测试数据文件内容（教师/管理员，owner 规则） */
export function saveProblemDataFile(id: number, name: string, content: string) {
  return request.put<unknown, ProblemDataFileVO>(`/problems/${id}/data/file`, { name, content })
}

/**
 * 新增测试点文件（成对约束）。
 * 非交互题若配对文件缺失，必须同时给出 counterpartContent。
 */
export function createProblemDataFile(
  id: number,
  name: string,
  content: string,
  counterpartContent?: string,
) {
  return request.post<unknown, ProblemDataVO>(`/problems/${id}/data/file`, {
    name,
    content,
    counterpartContent,
  })
}

/** 删除测试点文件（成对删除，返回更新后的测试数据信息） */
export function deleteProblemDataFile(id: number, name: string) {
  return request.delete<unknown, ProblemDataVO>(`/problems/${id}/data/file`, {
    params: { name },
  })
}

/**
 * 设置各测试点分数（阶段62）。
 *
 * scores 个数须等于测试点数；传空数组清空显式设置，回退「按总分默认规则分配」。
 */
export function saveProblemCaseScores(id: number, scores: number[]) {
  return request.put<unknown, ProblemDataVO>(`/problems/${id}/data/case-scores`, { scores })
}

/**
 * 设置子任务分组（阶段66）。
 *
 * subtasks 传空数组清空配置，回退阶段62 默认规则；配置非法（id 重复 / 依赖成环 /
 * 测试点重复分组等）后端返回 400。
 */
export function saveProblemSubtasks(id: number, subtasks: SubtaskVO[]) {
  return request.put<unknown, ProblemDataVO>(`/problems/${id}/data/subtasks`, { subtasks })
}

/** 上传 SPJ checker 源码（multipart，file 字段） */
export function uploadProblemChecker(
  id: number,
  file: File,
  onProgress?: (percent: number) => void,
) {
  const fd = new FormData()
  fd.append('file', file)
  return request.post<unknown, ProblemCheckerVO>(`/problems/${id}/checker`, fd, {
    onUploadProgress: (e) => {
      if (onProgress && e.total) onProgress(Math.round((e.loaded / e.total) * 100))
    },
  })
}

/** 查看 SPJ checker 配置状态 */
export function getProblemChecker(id: number) {
  return request.get<unknown, ProblemCheckerVO>(`/problems/${id}/checker`)
}

/** 上传交互题交互器源码（multipart，file 字段） */
export function uploadProblemInteractor(
  id: number,
  file: File,
  onProgress?: (percent: number) => void,
) {
  const fd = new FormData()
  fd.append('file', file)
  return request.post<unknown, ProblemCheckerVO>(`/problems/${id}/interactor`, fd, {
    onUploadProgress: (e) => {
      if (onProgress && e.total) onProgress(Math.round((e.loaded / e.total) * 100))
    },
  })
}

/** 查看交互器配置状态 */
export function getProblemInteractor(id: number) {
  return request.get<unknown, ProblemCheckerVO>(`/problems/${id}/interactor`)
}

/** 上传函数式交互题 grader 包（zip，含 *_grader.cpp + *.h 头文件） */
export function uploadProblemGrader(
  id: number,
  file: File,
  onProgress?: (percent: number) => void,
) {
  const fd = new FormData()
  fd.append('file', file)
  return request.post<unknown, ProblemCheckerVO>(`/problems/${id}/grader`, fd, {
    onUploadProgress: (e) => {
      if (onProgress && e.total) onProgress(Math.round((e.loaded / e.total) * 100))
    },
  })
}

/** 查看 grader（函数式交互题）配置状态 */
export function getProblemGrader(id: number) {
  return request.get<unknown, ProblemCheckerVO>(`/problems/${id}/grader`)
}

/** 上传外部评分器 scorer 源码（multipart，file 字段） */
export function uploadProblemScorer(
  id: number,
  file: File,
  onProgress?: (percent: number) => void,
) {
  const fd = new FormData()
  fd.append('file', file)
  return request.post<unknown, ProblemCheckerVO>(`/problems/${id}/scorer`, fd, {
    onUploadProgress: (e) => {
      if (onProgress && e.total) onProgress(Math.round((e.loaded / e.total) * 100))
    },
  })
}

/** 查看 scorer（外部评分器）配置状态 */
export function getProblemScorer(id: number) {
  return request.get<unknown, ProblemCheckerVO>(`/problems/${id}/scorer`)
}

/** 设置题目标签（按 tag id 全量覆盖） */
export function setProblemTags(id: number, tagIds: number[]) {
  return request.post<unknown, null>(`/problems/${id}/tags`, { tagIds })
}

/**
 * 在线自测（运行）：用自定义输入编译并运行当前代码，返回 stdout/stderr/耗时等。
 *
 * - 走展示编号 pid（与 getProblemByPid 同一套路径参数）。
 * - 后端对自测通常有「并发 1」限制：并发超限时返回 429 或带提示的 message，
 *   由调用方（IDE 面板）捕获后友好提示。
 */
export function runCode(pid: string, data: RunCodeRequest) {
  return request.post<unknown, RunCodeResult>(`/problems/${encodeURIComponent(pid)}/run`, data)
}

// ------------------------------------------------------------------
// 题目附件（每题可挂多个任意类型附件，供下载）
// ------------------------------------------------------------------

/** 附件列表（公开；非公开题仅员工可读） */
export function listProblemAttachments(id: number) {
  return request.get<unknown, ProblemAttachmentVO[]>(`/problems/${id}/attachments`)
}

/** 上传附件（multipart，file 字段；需 problem.edit 权限 + owner 规则） */
export function uploadProblemAttachment(
  id: number,
  file: File,
  onProgress?: (percent: number) => void,
) {
  const fd = new FormData()
  fd.append('file', file)
  return request.post<unknown, ProblemAttachmentVO>(`/problems/${id}/attachments`, fd, {
    onUploadProgress: (e) => {
      if (onProgress && e.total) onProgress(Math.round((e.loaded / e.total) * 100))
    },
  })
}

/** 删除附件（需 problem.edit 权限 + owner 规则） */
export function deleteProblemAttachment(id: number, attachmentId: number) {
  return request.delete<unknown, null>(`/problems/${id}/attachments/${attachmentId}`)
}

/** 下载附件（返回 Blob，由调用方另存为文件） */
export function downloadProblemAttachment(id: number, attachmentId: number) {
  return request.get<unknown, Blob>(`/problems/${id}/attachments/${attachmentId}/download`, {
    responseType: 'blob',
  })
}
