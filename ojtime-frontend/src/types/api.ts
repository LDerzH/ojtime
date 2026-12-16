/**
 * 全局 API 类型定义。
 *
 * 与后端统一响应体 {code, message, data} 及各 DTO 字段保持一致。
 * 后端字段为 Java 驼峰命名，JSON 序列化后与原字段名一致（无下划线转换）。
 */

/** 统一响应封装 */
export interface ApiResult<T = unknown> {
  /** 0 表示成功，非 0 为业务错误码 */
  code: number
  message: string
  data: T
}

/** 用户信息（UserInfoVO） */
export interface UserInfo {
  id: number
  username: string
  /** 0=学生 10=教师 100=管理员 */
  permission: number
  /** 站点所有者（阶段32；阶段194 仅 LDerzH）：权限恒为全量，不可被降权/删角色 */
  isOwner?: boolean
  /** 系统账号（阶段194；admin）：权限仍恒为全量，但身份是「系统账号」而非「所有者」 */
  isSystem?: boolean
  /** 0=正常 1=禁用 */
  status: number
  email?: string | null
  realname?: string | null
  /** 实名认证状态（阶段49）：0=未提交 1=待审核 2=已通过 3=已拒绝 */
  realnameStatus?: number | null
  /** 用户年级 id（阶段49，引用 grade；可空） */
  gradeId?: number | null
  school?: string | null
  /** 个性签名（151，≤140 字；可空） */
  signature?: string | null
  /** 提交记录公开（172）：true=任何人可看（默认），false=仅本人+教师/管理员 */
  recordsPublic?: boolean | null
  /** 比赛模式（备赛状态）：true 时提交必须走文件夹上传 + freopen 校验 */
  contestMode?: boolean
  /** 备赛编号：仅备赛状态时有值，格式 YHXXXX（如 YH0002） */
  contestNo?: string | null
  /** 头像访问地址（135）：如 /api/files/12；未设置为 null */
  avatarUrl?: string | null
  /** 权限点集合（后端按角色预设算好） */
  permissions?: string[]
  /** 哇点余额（145；改名弹窗展示用） */
  coinBalance?: number | null
  /** 修改用户名次数（145）：0 = 从未改过名（终身首次免费） */
  renameCount?: number | null
  /** 本次改名是否免费（145；renameCount==0） */
  renameFree?: boolean | null
  /** 当前「修改用户名」每次所需哇点（145；系统设置 user.renameCoinCost，0 = 免费） */
  renameCost?: number | null
  /** 改名冷却天数（145；固定 7） */
  renameCooldownDays?: number | null
  /** 下次可改名时间（145；null = 立即可改） */
  nextRenameAt?: string | null
  /** 排行榜显示开关（阶段206）：仅教师/管理员有意义；默认 false（不上榜），设为 true 时显示在排行榜 */
  showInRanking?: boolean
}

/** 文件上传返回（FileUploadVO，135） */
export interface FileUploadVO {
  id: number
  /** 访问地址：/api/files/{id} */
  url: string
  mime: string
  size: number
  width: number | null
  height: number | null
  /** 是否命中已有文件（true = 未重新落盘，复用既有记录） */
  deduped: boolean
}

/** 头像上传返回（AvatarUploadVO，135 · PUT /api/auth/me/avatar） */
export interface AvatarUploadVO {
  /** 头像访问地址：/api/files/{id}；清除后为 null */
  avatarUrl: string | null
  fileId: number | null
}

/** 管理端文件列表项（FileObjectAdminVO，135 · GET /api/admin/files） */
export interface FileObjectAdminVO {
  id: number
  ownerId: number | null
  /** 内容 sha256（ETag 同源） */
  hash: string
  mime: string
  ext: string | null
  sizeBytes: number
  width: number | null
  height: number | null
  /** 用途标签：common / avatar / banner … */
  scope: string | null
  /** 引用次数（软统计） */
  refCount: number | null
  /** 是否已软删 */
  deleted: boolean | null
  createdAt: string
  /** 访问地址（/api/files/{id}） */
  url: string
}

/** 管理端文件分页（FileObjectPageVO，135） */
export interface FileObjectPageVO {
  total: number
  page: number
  size: number
  items: FileObjectAdminVO[]
}

/** 图床文件「被引用」出处（FileRefVO，137 · GET /api/admin/files/{id}/refs） */
export interface FileRefVO {
  /** 引用类型：DISCUSSION / ANNOUNCEMENT / SOLUTION / PROBLEM / AVATAR / BANNER */
  type: 'DISCUSSION' | 'ANNOUNCEMENT' | 'SOLUTION' | 'PROBLEM' | 'AVATAR' | 'BANNER'
  id: number
  title: string | null
  /** 前端路由（可直接 router.push） */
  url: string
  authorName: string | null
  /** 补充说明（仅回复来源时 = 「回复」） */
  via: string | null
}

/** 管理端用户文件列表行（AdminUserFileVO，137 · GET /api/admin/my-files） */
export interface AdminUserFileVO {
  id: number
  fileName: string
  ext: string
  mime: string
  sizeBytes: number
  createdAt: string
  downloadUrl: string
  ownerId: number | null
  ownerName: string | null
  ownerRealname: string | null
  /** 该文件的分享条数（含已撤销/已过期） */
  shareCount: number
}

/** 管理端用户文件分页（AdminUserFilePageVO，137） */
export interface AdminUserFilePageVO {
  total: number
  page: number
  size: number
  /** 当前筛选条件下所有文件占用字节合计 */
  totalBytes: number
  items: AdminUserFileVO[]
}

/** 登录请求体 */
export interface LoginRequest {
  username: string
  password: string
}

/** 登录响应体（LoginResponse） */
export interface LoginResponse {
  /** JWT，后续请求放在 Authorization: Bearer <accessToken> */
  accessToken: string
  id: number
  username: string
  permission: number
}

/** 自助修改密码请求体 */
export interface ChangePasswordRequest {
  /** 原密码 */
  oldPassword: string
  /** 新密码（至少 6 位） */
  newPassword: string
}

/** 修改个性签名请求体（151 · PUT /api/auth/signature） */
export interface SignatureUpdateRequest {
  /** 个性签名（≤140 字；空串 = 清空） */
  signature: string | null
}

/** 修改「提交记录公开」请求体（172 · PUT /api/auth/records-public） */
export interface RecordsPublicUpdateRequest {
  /** true=任何人可看（默认），false=仅本人+教师/管理员 */
  recordsPublic: boolean
}

/** 修改「排行榜显示我」开关请求体（阶段206 · PUT /api/auth/show-in-ranking） */
export interface ShowInRankingUpdateRequest {
  /** true=在排行榜中显示我；false=不在排行榜中显示（默认，仅教师/管理员有意义） */
  showInRanking: boolean
}

/** 申请换绑邮箱请求体（151 · POST /api/auth/email/change-request） */
export interface EmailChangeRequest {
  /** 目标新邮箱 */
  newEmail: string
  /** 当前登录密码（二次确认） */
  password: string
}

/** 邮箱换绑申请/验证结果（151） */
export interface EmailChangeResult {
  ok: boolean
  message: string
  /** 验证成功时回带新邮箱 */
  email?: string
}

/** 注册请求体 */
export interface RegisterRequest {
  username: string
  password: string
  email?: string
  realname?: string
  school?: string
}

// ---------------------------------------------------------------------------
// 题目 /api/problems
// ---------------------------------------------------------------------------

/** 题目列表项（ProblemListItemVO） */
export interface ProblemListItemVO {
  id: number
  pid: string
  title: string
  difficulty: number
  timeMs: number
  memoryKb: number
  /** normal | spj | interactive | objective | answer */
  type: string
  /** 题目总分（默认 100） */
  totalScore?: number
  isPublic: boolean
  tags: string[]
  updatedAt: string
  /** 通过人数（去重用户 AC） */
  acCount?: number
  /** 总尝试次数 */
  submitCount?: number
  /** 上传者用户名 */
  ownerName?: string | null
  /** 当前用户在该题的提交状态：AC / 最高分数字 / null（未登录或未提交） */
  myStatus?: string | null
  /** 上传者真实姓名（教师/管理员可见，或上传者是老师时；否则 null） */
  ownerRealname?: string | null
  /** 题目 owner 用户 id（用于跳个人页） */
  ownerId?: number | null
}

/** 题面详情（ProblemVO） */
export interface ProblemVO {
  id: number
  pid: string
  title: string
  difficulty: number
  timeMs: number
  memoryKb: number
  /** normal | spj | interactive | objective | answer */
  type: string
  /** 题目总分（默认 100） */
  totalScore?: number
  /** markdown 题面 */
  content: string
  /** 是否已配置测试数据（false = 暂无评测数据） */
  hasData?: boolean
  /** 客观题标准答案 JSON（仅教师/管理员下发） */
  objectiveAnswers?: string | null
  isPublic: boolean
  ownerId: number
  tags: string[]
  createdAt: string
  updatedAt: string
  /** 当前登录用户在该题的提交状态："AC" / 最高分数字符串 / null（未登录或无提交） */
  myStatus?: string | null
  /**
   * 是否处于 OI 赛制赛中盲测（服务端自主判定，不依赖 URL 参数）。
   * true 时：隐藏状态标签、锁题解/讨论、提交后不提示判题结果。
   */
  blind?: boolean
  /** 防AI蜜罐提示文本（追加在题面末尾；null/空 = 不显示） */
  antiAiHint?: string | null
  /** 防AI蜜罐变量名（仅教师/管理员可见） */
  antiAiVar?: string | null
}

/** 题目附件（ProblemAttachmentVO） */
export interface ProblemAttachmentVO {
  id: number
  /** 归属题目内部 id（非展示编号 pid） */
  problemId: number
  /** 展示 / 下载文件名 */
  filename: string
  /** 小写扩展名（不含点） */
  ext: string
  /** 展示用 MIME */
  mime: string
  /** 字节数 */
  sizeBytes: number
  /** 同题内排序 */
  sort: number
  /** 下载地址（形如 /api/problems/{id}/attachments/{aid}/download） */
  downloadUrl: string
  createdAt: string
}

/** 题目分页（ProblemPageVO） */
export interface ProblemPageVO {
  total: number
  page: number
  size: number
  items: ProblemListItemVO[]
}

/** 题目标签（来自规范标签库 /api/tags；「整体替换」后维度 knowledge/source/type/year） */
export interface ProblemTag {
  id: number
  name: string
  /** 维度：knowledge / source / type / year */
  dimension: string
  /** = dimension（兼容旧分组字段） */
  category?: string | null
  color?: string | null
  parentId?: number | null
  /** 仅 knowledge 维度有值：1=入门 2=提高 3=NOI */
  level?: number | null
  /** 是否叶子（题目只挂叶子） */
  isLeaf?: boolean
  path?: string | null
}

// ---------------------------------------------------------------------------
// 提交记录 /api/records
// ---------------------------------------------------------------------------

/** 判题状态枚举 */
export type RecordStatus =
  | 'WAITING'
  | 'COMPILING'
  | 'JUDGING'
  | 'AC'
  | 'WA'
  | 'TLE'
  | 'MLE'
  | 'RE'
  | 'CE'
  | 'SE'

/** 单测试点结果（RecordCaseVO） */
export interface RecordCaseVO {
  caseIdx: number
  status: string
  score: number
  /** 该测试点满分（按题目总分分配或显式设置）；0 表示未提供（如客观题） */
  maxScore?: number
  timeMs: number
  memoryKb: number
  message: string
  /** 该测试点所属子任务 id（阶段66，未分组为 null） */
  subtaskId?: string | null
}

/** 子任务得分汇总（阶段66，结果页展示） */
export interface SubtaskResultVO {
  id: string
  score: number
  maxScore: number
  /** 前置依赖是否满足（false = 因依赖未满分而得 0） */
  eligible: boolean
}

/** 「我的提交状态」单题代表提交（阶段180，GET /contests/{id}/my-submissions 的 items 元素） */
export interface ContestMySubmissionVO {
  /** 题目 id（前端按 problemId 与题目列表对齐） */
  problemId: number
  /** 我在该题的终态提交数；无提交为 0 */
  attempts: number
  /** 代表提交 id（取详情/代码用）；无提交为 null */
  recordId: number | null
  /** 代表提交状态；OI 进行中（盲测）为 null */
  status: RecordStatus | null
  /** 代表提交得分；OI 进行中（盲测）为 null */
  score: number | null
  /** ACM 首次 AC 用时（分钟）；非 ACM 或未 AC 为 null */
  solvedMinutes: number | null
  /** 渲染模式：ac（ACM已AC）/ attempts（ACM未AC）/ blind（OI进行中）/ score（分数）；无提交为 null */
  displayMode: 'ac' | 'attempts' | 'blind' | 'score' | null
}

/** 「我的提交状态」聚合（阶段180） */
export interface ContestMySubmissionsVO {
  /** 赛制：ACM / OI / IOI / LEDO */
  rule: string
  /** 比赛是否已结束（now >= endAt，后端判定） */
  ended: boolean
  items: ContestMySubmissionVO[]
}

/** 提交记录详情（RecordDetailVO） */
export interface RecordDetailVO {
  id: number
  problemId: number
  contestId: number | null
  userId: number
  /** 提交人用户名（阶段182） */
  username?: string | null
  /** 提交人真实姓名（阶段182；按隐私规则可能为 null，前端回退 username） */
  realname?: string | null
  problemPid: string
  /** 题目标题（题目不存在/已删时为空） */
  problemTitle?: string | null
  language: string
  /** C++ 编译标准（如 c++17）；非 C++ 或未指定为 null（阶段161） */
  std?: string | null
  /** C++ 是否开启 -O2；非 C++ 或未指定为 null（阶段161） */
  optimize?: boolean | null
  /** 题目难度（1-10）；题目不存在或已删时为 null（阶段168） */
  difficulty?: number | null
  /** 判题状态；OI 进行中学生查看自己提交时为 null（阶段180 盲测保护） */
  status: RecordStatus | null
  score: number
  timeMs: number
  memoryKb: number
  compilerMsg: string
  /** 提交的源码 / 答案文本；无权限查看或文件缺失时为 null */
  code?: string | null
  /** 源码是否从「代码草稿」恢复（true 时页面上提示可能与当时提交版本不一致） */
  codeRestored?: boolean
  createdAt: string
  judgedAt: string
  /** 累计重测次数（单条/整题重测都会 +1）；>0 时展示「已重测 N 次」 */
  rejudgeCount?: number
  /** 是否已取消成绩（作废） */
  canManageScore?: boolean
  canceled?: boolean
  canceledAt?: string | null
  /** 最近一次重测时间（无重测时为 null） */
  lastRejudgeAt?: string | null
  cases: RecordCaseVO[]
  /** 子任务得分汇总（阶段66）；为空 = 未配置子任务 */
  subtaskResults?: SubtaskResultVO[]
  /** 是否为比赛模式提交（备赛状态） */
  contestMode?: boolean
  /**
   * 是否盲测屏蔽中（OI 赛制比赛未结束）。
   * true 时 status/score/cases/compilerMsg 均已置空，
   * 页面应显示「比赛进行中，评测结果暂不可见」。
   */
  blind?: boolean
}

/** 重测历史条目（RecordJudgeHistoryVO，阶段161） */
export interface RecordJudgeHistoryVO {
  id: number
  recordId: number
  /** 第几次重测「之前」的结果（= 存档时的 rejudge_count） */
  round: number
  status: RecordStatus | null
  score: number | null
  timeMs: number | null
  memoryKb: number | null
  /** 存档时的判题完成时间 */
  judgedAt: string | null
  /** 存档写入时间 */
  archivedAt: string
  operatorId: number | null
  operatorName: string | null
  /** 存档时的逐点明细（来自 cases_json） */
  cases: RecordCaseVO[]
  /**
   * 是否盲测屏蔽中（OI 赛制比赛未结束，且查看者非管理员）。
   * true 时 status/score/memoryKb/cases 已置空，应展示为「未知」。
   */
  blind?: boolean
}

/** 重测执行结果（RejudgeResultVO） */
export interface RejudgeResultVO {
  /** record=单条 / problem=整题 */
  scope: string
  /** 单条时为 record_id；整题时为 problem_id */
  targetId: number
  problemId: number
  /** 本次实际重置的记录数 */
  affected: number
  /** 本次跳过的记录数（如判题中 JUDGING） */
  skipped: number
}

/** 重测日志条目（RejudgeLogVO） */
export interface RejudgeLogVO {
  id: number
  /** record=单条 / problem=整题 */
  scope: string
  /** 单条时为 record_id；整题时为 problem_id */
  targetId: number
  problemId: number
  /** 本次影响的记录数 */
  recordCount: number
  /** 跳过的记录数 */
  skippedCount: number
  operatorId: number | null
  operatorName: string | null
  createdAt: string
}

/** 重测日志分页（RejudgeLogPageVO） */
export interface RejudgeLogPageVO {
  total: number
  page: number
  size: number
  items: RejudgeLogVO[]
}

/** 提交答案题（answer）的单个答案文件（阶段64） */
export interface AnswerFile {
  /** 文件名（可选，仅展示标识） */
  name?: string
  /** 答案正文 */
  content: string
}

/** 提交请求体（SubmitRequest） */
export interface SubmitRequest {
  /** 题目内部 id */
  problemId?: number
  /** 比赛/作业 id，可选 */
  contestId?: number
  /** cpp | python | java，默认 cpp */
  language: string
  /** 提交的源代码全文（answer 题多文件提交时可省略，改用 files） */
  code?: string
  /** 提交答案题（answer）的多文件答案（可选，非空时以多文件方式提交） */
  files?: AnswerFile[]
  /** C++ 编译标准（仅 language=cpp 生效），如 c++17；为空用后台默认 */
  std?: string
  /** C++ 是否开 -O2（仅 language=cpp 生效）；缺省用后台默认 */
  optimize?: boolean
}

/**
 * 在线自测（运行）请求体（POST /api/problems/{pid}/run）。
 *
 * 契约由后端「自测接口」任务定义；若后端最终字段有差异，以后端为准。
 */
export interface RunCodeRequest {
  /** cpp | python | java 等 */
  language: string
  /** 源码 */
  code: string
  /** 标准输入（自测自定义输入） */
  input: string
  /** C++ 编译标准（仅 cpp 生效），如 c++17 */
  cppStd?: string
  /** C++ 是否开 -O2（仅 cpp 生效） */
  optimize?: boolean
}

/** 在线自测（运行）返回体（POST /api/problems/{pid}/run） */
export interface RunCodeResult {
  /** 运行状态：OK（正常结束）/ CE（编译失败）/ RE / TLE / MLE / SE（判题机内部错误） */
  status: 'OK' | 'CE' | 'RE' | 'TLE' | 'MLE' | 'SE' | string
  /** 程序标准输出（超出 64KB 上限时截断） */
  stdout: string
  /** 程序标准错误 */
  stderr: string
  /** 运行耗时（CPU 时间），单位毫秒 */
  timeMs: number
  /** 运行内存峰值，单位 KB */
  memoryKb: number
  /** 编译错误信息（status=CE 时非空，其余为 null/空） */
  compileMessage?: string | null
  /** stdout/stderr 是否因超过输出上限（64KB）被截断 */
  truncated?: boolean
}

/** 提交记录分页（标准分页结构，供「我的提交」列表使用） */
export interface RecordPageVO {
  total: number
  page: number
  size: number
  items: RecordDetailVO[]
}

// ---------------------------------------------------------------------------
// 比赛/作业 /api/contests
// ---------------------------------------------------------------------------

/** 比赛列表项（ContestListItemVO） */
export interface ContestListItemVO {
  id: number
  title: string
  /** contest | homework */
  kind: string
  /** ACM | OI */
  rule: string
  beginAt: string
  endAt: string
  isPublic: boolean
  allowRegister: boolean
  clazzId: number | null
  /** 多班：关联班级 id 列表 */
  clazzIds?: number[]
  /** upcoming | running | ended */
  status: string
  problemCount: number
  participantCount: number
  /** 横幅图片 URL（可空） */
  bannerUrl?: string | null
}

/** 比赛横幅轮播项（ContestBannerVO）：比赛列表页顶部 / 首页轮播 */
export interface ContestBannerVO {
  id: number
  title: string
  beginAt: string
  endAt: string
  /** upcoming | running */
  status: string
  /** 自定义横幅图片（可空 → 前端生成默认样式） */
  bannerUrl: string | null
  /** ACM | OI | IOI | LEDO */
  rule: string
  problemCount: number
}

/** 比赛分页（ContestPageVO） */
export interface ContestPageVO {
  total: number
  page: number
  size: number
  items: ContestListItemVO[]
}

/** 比赛内题目（ContestProblemVO） */
export interface ContestProblemVO {
  problemId: number
  pid: string
  title: string
  score: number
  displayOrder: number
  /** 题面 markdown（仅有权者非空） */
  content: string | null
  contentVisible: boolean
}

/** 比赛详情（ContestDetailVO） */
export interface ContestDetailVO {
  id: number
  title: string
  /** 比赛说明 / 详情正文（Markdown，阶段177） */
  content?: string | null
  kind: string
  rule: string
  beginAt: string
  endAt: string
  lockAt: string
  isPublic: boolean
  allowRegister: boolean
  problemPublic: boolean
  /** 比赛期间隐藏题目（学生），阶段181 */
  hideProblems?: boolean
  /** 比赛结束后允许补交（阶段191，默认 true；补交不计入比赛成绩） */
  allowLateSubmit?: boolean
  ownerId: number
  ownerUsername: string
  clazzId: number | null
  clazzName: string
  /** 多班：关联班级 id / 名称列表 */
  clazzIds?: number[]
  clazzNames?: string[]
  /** 是否计入天梯（Elo），阶段186 用于编辑提示 */
  ladderEnabled?: boolean
  status: string
  participantCount: number
  /** 当前用户是否已参与 */
  canViewRanking?: boolean
  participated: boolean
  problems: ContestProblemVO[]
}

/** 参与者（ParticipantVO） */
export interface ParticipantVO {
  userId: number
  username: string
  realname: string
  submitCount: number
  /** 是否计入榜单（阶段183）：false=不计入榜单（仍可提交） */
  ranked?: boolean
  /** 是否被踢出（阶段183，排除名单）：正常参与者恒为 false */
  excluded?: boolean
  /** 所属班级名（阶段185；无班级为 null） */
  clazzName?: string | null
  /** 是否来自班级圈定（未单独报名，班级成员自动参赛） */
  fromClazz?: boolean
}

/** 榜单题目表头（RankingProblemVO） */
export interface RankingProblemVO {
  problemId: number
  pid: string
  title: string
  score: number
  displayOrder: number
  /** 该题第一个 AC（满分）的 userId；无人 AC 为 null（前端用于浅绿一血格子） */
  firstAcUserId?: number | null
  studentFirstAcUserId?: number | null
}

/** 榜单某用户在单题上的表现（RankingCellVO） */
export interface RankingCellVO {
  problemId: number
  score: number
  solved: boolean | null
  attempts: number
  solvedMinutes: number | null
  wrongCount: number | null
  earnedScore: number | null
  status: string | null
  /** 最后一次提交的记录 id（点开看代码） */
  lastSubmitId?: number | null
  /** 最后一次提交时间 */
  lastSubmitAt?: string | null
  /** 最后一次 AC 的记录 id（已 AC 时点开看这份） */
  lastAcId?: number | null
  /** 最后一次提交距开赛分钟（非 AC 格小字） */
  lastSubmitMinutes?: number | null
  /** 最后一次 AC 距开赛分钟（AC 格小字） */
  lastAcMinutes?: number | null
  /** 赛后补交最终得分（按比赛分值折算后）。null 表示赛后无提交或赛后分不高于赛内。仅 OI/IOI/LEDO 赛制生效。 */
  afterContestScore?: number | null
  /** 赛后补交中最优那条记录 id（赛内无提交时也能点开看代码） */
  afterContestRecordId?: number | null
}

/** 榜单行（RankingRowVO） */
export interface RankingRowVO {
  rank: number
  teacher?: boolean
  userId: number
  username: string
  realname: string
  /** 所属班级名（阶段178；无班级为 null） */
  clazzName?: string | null
  clazzId?: number | null
  groupId?: number | null
  solvedCount: number
  penalty: number
  totalScore: number
  cells: RankingCellVO[]
}

/** 榜单（RankingVO） */
export interface RankingVO {
  contestId: number
  /** contest | homework（作业榜单不展示赛制/罚时/封榜） */
  kind?: string | null
  rule: string
  /**
   * 是否封榜中：
   * - freezeAt 非空：榜单为「封榜时刻的快照」，rows/problems 正常返回，结束后自动解封
   * - freezeAt 为空：兼容阶段56 的 OI 整榜隐藏（rows/problems 为空，比赛结束后揭晓）
   */
  frozen: boolean
  /** 封榜时刻（快照口径）；非快照式封榜时为 null */
  freezeAt?: string | null
  /** 解封时刻（= 比赛结束时间） */
  unfreezeAt?: string | null
  generatedAt: string
  problems: RankingProblemVO[]
  clazzOptions?: { id: number; name: string }[]
  clazzGroups?: Record<number, { id: number; name: string }[]>
  rows: RankingRowVO[]
}

// ---------------------------------------------------------------------------
// 比赛 AI 分析 /api/contests/{id}/ai-analysis
// ---------------------------------------------------------------------------

/** 单题分析详情（ProblemAnalysisDetailVO） */
export interface ProblemAnalysisDetailVO {
  /** 题号（如 T1001） */
  pid: string
  /** 题目标题 */
  title: string
  /** 该题得分 */
  score: number
  /** 该题满分 */
  fullScore: number
  /** 代码风格评价 */
  codeStyle: string
  /** 使用的算法/思路 */
  algorithmUsed: string
  /** 错误分析 */
  errorAnalysis: string
  /** 改进建议 */
  improvement: string
}

/** AI 分析列表项（ContestAiAnalysisListItemVO） */
export interface ContestAiAnalysisListItemVO {
  userId: number
  username: string
  realname: string
  clazzName?: string | null
  /** 榜单排名 */
  rank: number
  /** 总得分（分数制）/ 解题数（ACM 制） */
  totalScore: number
  /** 得分率（0-100） */
  scoreRate: number
  /** 是否已有分析结果 */
  analyzed: boolean
  /** 整体评分 0-100（有分析结果时填充） */
  overallScore?: number | null
  /** 整体评价摘要 */
  overallComment?: string | null
  /** 用的模型名 */
  model?: string | null
  /** 分析生成时间 */
  createdAt?: string | null
}

/** 单个学生的完整 AI 分析报告（ContestAiAnalysisDetailVO） */
export interface ContestAiAnalysisDetailVO {
  contestId: number
  userId: number
  username: string
  realname: string
  clazzName?: string | null
  /** 榜单排名 */
  rank?: number | null
  /** 整体评分 0-100 */
  overallScore: number
  /** 整体评价 */
  overallComment: string
  /** 逐题分析 */
  problemDetails: ProblemAnalysisDetailVO[]
  /** 知识点掌握总结 */
  knowledgeSummary: string
  /** 教学建议 */
  teachingAdvice: string
  /** 消耗 token 数 */
  tokensUsed?: number | null
  /** 使用的模型名 */
  model?: string | null
  /** 分析生成时间 */
  createdAt?: string | null
  /** 更新时间 */
  updatedAt?: string | null
}

/** 批量生成 AI 分析请求 */
export interface ContestAiAnalysisGenerateRequest {
  /** 要分析的学生用户 ID 列表；为空表示分析榜单全部学生 */
  userIds?: number[] | null
  /** 是否强制重新生成（忽略已有缓存） */
  forceRegenerate?: boolean | null
}

/** 后台生成 AI 学情分析任务进度 */
export interface ContestAiAnalysisTaskVO {
  taskId: string
  status: 'running' | 'completed'
  total: number
  completed: number
  succeeded: number
  failed: number
  message: string
}

// ---------------------------------------------------------------------------
// 题单 /api/training
// ---------------------------------------------------------------------------

/** 题单列表项（TrainingListItemVO） */
export type TrainingVisibility = 'public' | 'clazz' | 'private'

export interface TrainingListItemVO {
  id: number
  title: string
  description: string
  isPublic: boolean
  /** 可见范围：public=全体 / clazz=下发班级 / private=仅自己 */
  visibility?: TrainingVisibility
  clazzId: number | null
  clazzName: string
  ownerId: number
  ownerUsername: string
  problemCount: number
  createdAt: string
}

/** 题单分页（TrainingPageVO） */
export interface TrainingPageVO {
  total: number
  page: number
  size: number
  items: TrainingListItemVO[]
}

/** 题单内题目（TrainingProblemVO） */
export interface TrainingProblemVO {
  problemId: number
  pid: string
  title: string
  difficulty: number
  sortOrder: number
  /** 当前用户是否已 AC（学生视角；教师/管理员为 null） */
  solved: boolean | null
  /** 当前登录用户在该题的提交状态："AC" / 最高分数字符串 / null */
  myStatus?: string | null
}

/** 题单详情（TrainingDetailVO） */
export interface TrainingDetailVO {
  id: number
  title: string
  description: string
  isPublic: boolean
  /** 可见范围：public=全体 / clazz=下发班级 / private=仅自己 */
  visibility?: TrainingVisibility
  clazzId: number | null
  clazzName: string
  ownerId: number
  ownerUsername: string
  problemCount: number
  /** 当前用户已 AC 题目数 */
  completedCount: number
  createdAt: string
  problems: TrainingProblemVO[]
}

// ---------------------------------------------------------------------------
// 题目管理（教师/管理员写操作）
// ---------------------------------------------------------------------------

/** 创建题目请求体（ProblemCreateRequest） */
export interface ProblemCreateRequest {
  pid: string
  title: string
  /** 难度 1-10 */
  difficulty?: number
  /** 时限毫秒（>0） */
  timeMs: number
  /** 内存限制 KB（>0） */
  memoryKb: number
  /** normal | spj | interactive | objective | answer */
  type?: string
  /** 题面 markdown */
  content?: string
  /** 客观题标准答案 JSON */
  objectiveAnswers?: string
  isPublic?: boolean
  /** 防AI蜜罐变量名（空/undefined = 使用全局默认） */
  antiAiVar?: string
}

/** 更新题目请求体（ProblemUpdateRequest，字段全可选） */
export interface ProblemUpdateRequest {
  pid?: string
  title?: string
  difficulty?: number
  timeMs?: number
  memoryKb?: number
  type?: string
  content?: string
  /** 客观题标准答案 JSON */
  objectiveAnswers?: string
  isPublic?: boolean
  /** 防AI蜜罐变量名（空字符串 = 清除，使用全局默认；undefined = 不修改） */
  antiAiVar?: string
}

/** 测试数据文件元信息（文件列表项） */
export interface ProblemDataFileInfo {
  name: string
  size: number
  /** 行数（文件 > 512KB 时为 null） */
  lines: number | null
}

/** 子任务分组配置（阶段66，对标 HydroOJ subtasks） */
export interface SubtaskVO {
  /** 子任务标识（同题内唯一） */
  id: string
  /** 子任务满分 */
  score: number
  /** 组内计分方式：sum=各点得分之和 / min=最低点得分 / max=最高点得分 */
  type: 'sum' | 'min' | 'max'
  /** 前置子任务 id 列表（JSON 键名固定为 if）：全部满分才计分 */
  if: string[]
  /** 本组测试点序号（1 起） */
  cases: number[]
}

/** 题目测试数据当前版本信息（ProblemDataVO） */
export interface ProblemDataVO {
  problemId: number
  version: number
  caseCount: number
  checkerType: string
  spjPath: string | null
  storagePath: string
  files: string[]
  /** 文件元信息（文件名 + 大小 + 行数） */
  fileInfos: ProblemDataFileInfo[]
  /** 显式设置的各测试点分数（长度 = 测试点数）；空 = 未设置（按总分默认规则） */
  caseScores: number[]
  /** 子任务分组配置（阶段66）；空 = 未配置（按阶段62 默认规则「按测试点给分」） */
  subtasks: SubtaskVO[]
  createdAt: string
}

/** 单个测试数据文件内容（在线预览/编辑） */
export interface ProblemDataFileVO {
  name: string
  content: string
  /** 原始字节数 */
  size: number
  /** 是否被截断（>512KB） */
  truncated: boolean
  /** 行数（未截断时给出） */
  lines: number | null
}

/** SPJ checker / 交互器 配置状态（ProblemCheckerVO） */
export interface ProblemCheckerVO {
  problemId: number
  /** 是否已配置 checker / 交互器 */
  configured: boolean
  /** diff | spj | interactive */
  checkerType: string
  spjPath: string | null
  fileName: string | null
  sizeBytes: number
  updatedAt: string | null
}

// ---------------------------------------------------------------------------
// 比赛/作业管理（教师/管理员写操作）
// ---------------------------------------------------------------------------

/** 比赛挂载题目（ContestCreateRequest.ProblemItem） */
export interface ContestProblemItem {
  problemId?: number
  score?: number
  displayOrder?: number
}

/** 创建比赛请求体（ContestCreateRequest） */
export interface ContestCreateRequest {
  title: string
  /** 比赛说明 / 详情正文（Markdown，阶段177） */
  content?: string
  kind?: string
  rule?: string
  beginAt?: string
  endAt?: string
  lockAt?: string
  /** 封榜开关（false=不封榜） */
  freezeEnabled?: boolean
  /** 相对封榜：比赛结束前 N 分钟 */
  lockMinutesBeforeEnd?: number
  isPublic?: boolean
  allowRegister?: boolean
  problemPublic?: boolean
  /** 比赛期间隐藏题目（学生），阶段181；默认 true */
  hideProblems?: boolean
  /** 比赛结束后允许补交（阶段191）；默认 true */
  allowLateSubmit?: boolean
  clazzId?: number | null
  /** 多班：关联班级 id 列表（与 clazzId 合并去重） */
  clazzIds?: number[]
  /** 横幅图片 URL（可空，空则默认样式） */
  bannerUrl?: string | null
  problems?: ContestProblemItem[]
}

/** 更新比赛请求体（ContestUpdateRequest，字段全可选） */
export interface ContestUpdateRequest {
  title?: string
  /** 多班：关联班级 id 列表（传入则全量覆盖） */
  clazzIds?: number[]
  /** 比赛说明 / 详情正文（Markdown，阶段177） */
  content?: string
  kind?: string
  rule?: string
  beginAt?: string
  endAt?: string
  lockAt?: string
  /** 封榜开关（false=关闭并清空）；不传则不修改 */
  freezeEnabled?: boolean
  /** 相对封榜：比赛结束前 N 分钟 */
  lockMinutesBeforeEnd?: number
  isPublic?: boolean
  allowRegister?: boolean
  problemPublic?: boolean
  /** 比赛期间隐藏题目（学生），阶段181 */
  hideProblems?: boolean
  /** 比赛结束后允许补交（阶段191）；不传则不修改 */
  allowLateSubmit?: boolean
  clazzId?: number | null
  /** 横幅图片 URL（传空串清除，回到默认样式） */
  bannerUrl?: string | null
  problems?: ContestProblemItem[]
}

// ---------------------------------------------------------------------------
// 班级 /api/clazz
// ---------------------------------------------------------------------------

/** 班级列表项（ClazzListItemVO） */
export interface ClazzListItemVO {
  id: number
  name: string
  description: string
  ownerId: number
  ownerUsername: string
  /** 所属年级 id / 名（阶段49；可空） */
  gradeId?: number | null
  gradeName?: string | null
  memberCount: number
  /** 学生成员数（排除教师/管理员，阶段206）：供下拉过滤「只有老师的班级」 */
  studentCount?: number
  /** 任课教师（创建者 + 班内教师/管理员）用户名列表（阶段68） */
  teacherUsernames?: string[]
  /** owner | teacher | student */
  myRole: string
  createdAt: string
}

/** 班级分页（ClazzPageVO） */
export interface ClazzPageVO {
  total: number
  page: number
  size: number
  items: ClazzListItemVO[]
}

/** 班级成员（ClazzMemberVO） */
export interface ClazzMemberVO {
  userId: number
  username: string
  realname: string
  /** 是否为教师/管理员（持身份标识点）；阶段68 起不再用 clazz_member.role */
  teacher: boolean
  joinedAt: string
}

/** 班级详情（ClazzDetailVO） */
export interface ClazzDetailVO {
  id: number
  name: string
  description: string
  ownerId: number
  ownerUsername: string
  /** 所属年级 id / 名（阶段49；可空） */
  gradeId?: number | null
  gradeName?: string | null
  memberCount: number
  isOwner: boolean
  /** 当前用户在班内角色：owner / teacher / student；非成员为 null */
  myRole: string | null
  /** 班级功能开关（feature → 是否开启）；仅教师/管理员可见 */
  features?: Record<string, boolean> | null
  createdAt: string
  members: ClazzMemberVO[]
}

/** 创建班级请求体（ClazzCreateRequest） */
export interface ClazzCreateRequest {
  name: string
  description?: string
  /** 所属年级 id（阶段49；可选） */
  gradeId?: number | null
}

/** 更新班级请求体（ClazzUpdateRequest） */
export interface ClazzUpdateRequest {
  name?: string
  description?: string
  /** 所属年级 id（阶段49；可选，传 0 表示清空年级） */
  gradeId?: number | null
}

// ---------------------------------------------------------------------------
// 题单管理（教师/管理员写操作）
// ---------------------------------------------------------------------------

/** 题单内题目（TrainingCreateRequest.ProblemItem） */
export interface TrainingProblemItem {
  problemId?: number
  sortOrder?: number
}

/** 创建题单请求体（TrainingCreateRequest） */
export interface TrainingCreateRequest {
  title: string
  description?: string
  /** 可见范围：public=全体 / clazz=下发班级 / private=仅自己 */
  visibility?: TrainingVisibility
  isPublic?: boolean
  clazzId?: number | null
  problems?: TrainingProblemItem[]
}

/** 更新题单请求体（TrainingUpdateRequest） */
export interface TrainingUpdateRequest {
  title?: string
  description?: string
  /** 可见范围：public=全体 / clazz=下发班级 / private=仅自己 */
  visibility?: TrainingVisibility
  isPublic?: boolean
  clazzId?: number | null
  problems?: TrainingProblemItem[]
}

// ---------------------------------------------------------------------------
// 公告 /api/announcements
// ---------------------------------------------------------------------------

/** 公告（AnnouncementVO，公开列表 content 为 null） */
export interface AnnouncementVO {
  id: number
  title: string
  /** 正文 markdown；公开列表为 null */
  content: string | null
  /** 高亮（醒目/红字） */
  highlight: boolean
  /** 置顶权重（越大越靠前，0=不置顶） */
  pin: number
  /** 是否发布 */
  published: boolean
  views: number
  ownerId: number | null
  /** 是否进站弹窗提醒（阶段176） */
  popup?: boolean
  /** 弹窗截止时间（阶段176） */
  popupDeadline?: string | null
  createdAt: string
  updatedAt: string
}

/** 公告分页（AnnouncementPageVO） */
export interface AnnouncementPageVO {
  total: number
  page: number
  size: number
  items: AnnouncementVO[]
}

/** 创建公告请求体（AnnouncementCreateRequest） */
export interface AnnouncementCreateRequest {
  title: string
  content?: string
  highlight?: boolean
  pin?: number
  published?: boolean
  /** 是否进站弹窗提醒（阶段176）；为 true 时 popupDeadline 必填 */
  popup?: boolean
  /** 弹窗截止时间（阶段176，ISO 字符串） */
  popupDeadline?: string | null
}

/** 更新公告请求体（AnnouncementUpdateRequest，字段全可选） */
export interface AnnouncementUpdateRequest {
  title?: string
  content?: string
  highlight?: boolean
  pin?: number
  published?: boolean
  popup?: boolean
  popupDeadline?: string | null
}

// ---------------------------------------------------------------------------
// 哇点 / 签到 / 商城（阶段13）
// ---------------------------------------------------------------------------

/** 哇点中心概览（CoinMeVO） */
export interface CoinMeVO {
  balance: number
  total: number
  todayCheckedIn: boolean
  continuous: number
  /** 哇点互赠功能是否开启 */
  giftEnabled: boolean
}

/** 哇点流水项（CoinTransactionVO） */
export interface CoinTransactionVO {
  id: number
  /** 正=入账 负=扣减 */
  amount: number
  balanceAfter: number
  reason: string
  relatedType: string
  relatedId: number | null
  createdAt: string
}

/** 哇点流水分页（CoinTransactionPageVO） */
export interface CoinTransactionPageVO {
  total: number
  page: number
  size: number
  items: CoinTransactionVO[]
}

/** 全员哇点总览行 */
export interface CoinOverviewRow {
  id: number
  username: string
  realname: string | null
  balance: number
  total: number
}

/** 全员哇点总览（CoinOverviewVO） */
export interface CoinOverviewVO {
  total: number
  page: number
  size: number
  balanceSum: number
  items: CoinOverviewRow[]
}

/** 运势项（checkin.lucks 配置的一项） */
export interface LuckItem {
  text: string
  color: string
  /** 解签文案（可选，缺失时前端兜底） */
  desc?: string
}

/** 首页倒计时项（home.countdown 配置的一项） */
export interface CountdownItem {
  /** 是否启用 */
  enabled: boolean
  /** 标题文案 */
  title: string
  /** 目标时间（ISO 8601，含时区偏移） */
  target: string
  /** 备注（可选） */
  note?: string
}

/** 签到结果（CheckinResultVO，不发币） */
export interface CheckinResultVO {
  continuous: number
  checkedIn: boolean
  /** 本次签到运势（0-6 内置；>=100 为站长设置的自定义档位值） */
  luck: number
  /** 累计签到天数 */
  totalDays: number
  /** 运势名称（自定义绑定时返回；内置档位为 null） */
  luckName?: string | null
  /** 运势颜色（自定义绑定时返回） */
  luckColor?: string | null
  /** 运势文案（自定义绑定时返回） */
  luckDesc?: string | null
}

/** 签到状态（CheckinStatusVO） */
export interface CheckinStatusVO {
  todayCheckedIn: boolean
  continuous: number
  /** 今日运势（0-6 内置；>=100 自定义；今日未签到为 -1） */
  luck: number
  /** 累计签到天数 */
  totalDays: number
  /** 运势名称（自定义绑定时返回；内置档位为 null） */
  luckName?: string | null
  /** 运势颜色（自定义绑定时返回） */
  luckColor?: string | null
  /** 运势文案（自定义绑定时返回） */
  luckDesc?: string | null
}

/** 商城商品（GoodsVO） */
export interface GoodsVO {
  id: number
  name: string
  description: string | null
  price: number
  /** 库存，-1 表示无限 */
  stock: number
  picUrl: string | null
  isPublished: boolean
  /** 发放类型：none（普通）/ badge_auto（指定徽章，兑换即发）/ badge_custom（专属定制，需审核） */
  grantType: string
  /** grantType=badge_auto 时关联的徽章 key */
  badgeKey: string | null
  createdAt: string
  updatedAt: string
}

/** 我的兑换券（福利券）：持券兑换绑定商品不扣哇点 */
export interface MyCouponVO {
  id: number
  goodsId: number
  goodsName: string
  /** 来源说明（如「2026秋 ID4-13 免费定制徽章活动」） */
  source: string
  note: string | null
  /** 过期时间；null = 永久有效 */
  expiresAt: string | null
  expired: boolean
}

/** 商城订单（OrderVO） */
export interface OrderVO {
  id: number
  goodsId: number
  goodsName: string
  priceCost: number
  quantity: number
  status: string
  /** 发放类型：none / badge_auto / badge_custom */
  grantType: string
  /** 定制徽章审核状态：PENDING_REVIEW / APPROVED / REJECTED；普通商品为 null */
  grantStatus: string | null
  /** 学生提交的定制内容（仅 badge_custom） */
  customStyle: CustomBadgeStyle | null
  /** 驳回理由（仅定制被驳回时） */
  rejectReason: string | null
  createdAt: string
}

/** 定制徽章自定义内容（CustomBadgeStyle） */
export interface CustomBadgeStyle {
  name: string
  icon?: string | null
  fontSize?: number | null
  bold?: boolean | null
  bgColor?: string | null
  textColor?: string | null
  description?: string | null
}

/** 商城订单分页（OrderPageVO） */
export interface OrderPageVO {
  total: number
  page: number
  size: number
  items: OrderVO[]
}

/** 管理端商城订单（AdminOrderVO） */
export interface AdminOrderVO {
  id: number
  userId: number
  username: string | null
  goodsId: number
  goodsName: string
  quantity: number
  priceCost: number
  /** PENDING=待发放 / DONE=已发放 / CANCELLED=已取消 */
  status: string
  /** 发放类型：none / badge_auto / badge_custom */
  grantType: string
  /** 定制徽章审核状态：PENDING_REVIEW / APPROVED / REJECTED；普通商品为 null */
  grantStatus: string | null
  /** 学生提交的定制内容（仅 badge_custom） */
  customStyle: CustomBadgeStyle | null
  /** 驳回理由（仅定制被驳回时） */
  rejectReason: string | null
  /** 审核人 user id */
  reviewedBy: number | null
  /** 审核时间 */
  reviewedAt: string | null
  createdAt: string
}

/** 管理端商城订单分页（AdminOrderPageVO） */
export interface AdminOrderPageVO {
  total: number
  page: number
  size: number
  items: AdminOrderVO[]
}

/** 兑换请求体 */
export interface ExchangeRequest {
  goodsId: number
  quantity?: number
}

/** 互赠哇点请求体 */
export interface GiftRequest {
  toUsername: string
  amount: number
  message?: string
}

/** 互赠哇点结果 */
export interface GiftResultVO {
  fromBalance: number
  toBalance: number
}

/** 批量发币单条结果（BatchAdjustRecordVO，对应后端 /api/admin/coin/batch） */
export interface BatchAdjustRecordVO {
  username: string
  userId: number
  /** 调整金额：正=加币，负=扣币 */
  amount: number
  reason: string
  /** 是否执行成功（后端非 draft 模式下未回填，兼容字段，可能为 null） */
  ok: boolean | null
}

/** 批量发币结果（BatchAdjustResultVO） */
export interface BatchAdjustResultVO {
  /** 解析并成功记录的行（draft=false 时为实际已执行的行） */
  records: BatchAdjustRecordVO[]
  /** 逐行错误提示（格式错误 / 用户不存在 / 调整失败等） */
  messages: string[]
}

/** 创建商品请求体（GoodsCreateRequest） */
export interface GoodsCreateRequest {
  name: string
  description?: string
  price: number
  stock?: number
  picUrl?: string
  isPublished?: boolean
  /** 发放类型：none（缺省）/ badge_auto / badge_custom */
  grantType?: string
  /** grantType=badge_auto 时必填 */
  badgeKey?: string | null
}

/** 更新商品请求体（GoodsUpdateRequest） */
export interface GoodsUpdateRequest {
  name?: string
  description?: string
  price?: number
  stock?: number
  picUrl?: string
  isPublished?: boolean
  grantType?: string
  badgeKey?: string | null
}

// ---------------------------------------------------------------------------
// 讨论区 /api/discussions（阶段19：2 字分类 + 3 分组）
// ---------------------------------------------------------------------------

/** 帖子分类：反馈(bug) / 学习交流(help/algo/review/share) / 闲聊(chat) */
export type DiscussionCategory =
  | 'bug'
  | 'help'
  | 'algo'
  | 'review'
  | 'share'
  | 'chat'

/** 帖子列表项（DiscussionListItemVO，列表不返回正文） */
export interface DiscussionListItemVO {
  id: number
  title: string
  category: DiscussionCategory
  /** 关联题目内部 id，可空 */
  problemId: number | null
  /** 关联题目展示编号（problem.pid），未关联/已删为空 */
  problemPid: string | null
  /** 关联题目标题 */
  problemTitle: string | null
  /** 关联比赛内部 id，可空 */
  contestId: number | null
  /** 关联比赛标题 */
  contestTitle: string | null
  authorId: number
  authorName: string
  /** 回复数 */
  replyCount: number
  pinned: boolean
  featured: boolean
  locked: boolean
  views: number
  createdAt: string
  /** 点赞数 */
  likeCount?: number
  /** 当前用户是否已赞 */
  likedByMe?: boolean
}

/** 回复（DiscussionReplyVO） */
export interface DiscussionReplyVO {
  id: number
  /** markdown 正文 */
  content: string
  authorId: number
  authorName: string
  /** 被回复的回复 id（平铺回复为 null） */
  parentId?: number | null
  /** 被回复者展示名；父回复已删/不存在时为 null */
  parentAuthorName?: string | null
  /** 被回复内容摘要；父回复已删/不存在时为 null */
  parentExcerpt?: string | null
  /** 直接父回复已被删除（引用处显示「原回复已删除」） */
  parentDeleted?: boolean | null
  /** 父链上被删除的层数（楼内保留「此楼已删除」占位） */
  parentChainHidden?: number | null
  /** 父链异常（父不在本帖/记录缺失），按顶级展示 */
  parentBroken?: boolean | null
  createdAt: string
  /** 审核状态：approved / pending / rejected */
  reviewStatus?: string | null
  /** 刚发布即进入审核（仅创建接口返回） */
  pendingReview?: boolean | null
}

/** 帖子详情（DiscussionDetailVO，含回复楼层） */
export interface DiscussionDetailVO {
  id: number
  title: string
  /** markdown 正文 */
  content: string
  category: DiscussionCategory
  problemId: number | null
  /** 关联题目展示编号 */
  problemPid: string | null
  /** 关联题目标题 */
  problemTitle: string | null
  /** 关联比赛内部 id，可空 */
  contestId: number | null
  /** 关联比赛标题 */
  contestTitle: string | null
  authorId: number
  authorName: string
  pinned: boolean
  featured: boolean
  locked: boolean
  views: number
  createdAt: string
  updatedAt: string
  replies: DiscussionReplyVO[]
  /** 回复分页：总根回复数 */
  total?: number
  /** 当前页（1-based） */
  page?: number
  /** 每页条数（根回复数） */
  size?: number
  /** 点赞数 */
  likeCount?: number
  /** 当前用户是否已赞 */
  likedByMe?: boolean
}

/** 帖子分页（DiscussionPageVO） */
export interface DiscussionPageVO {
  total: number
  page: number
  size: number
  items: DiscussionListItemVO[]
}

/** 列表查询参数 */
export interface DiscussionListParams {
  page?: number
  size?: number
  category?: DiscussionCategory
  problemId?: number
  contestId?: number
  keyword?: string
  /** 置顶帖是否排在最前，默认 true；首页讨论区传 false 严格按发帖时间排序 */
  pinnedFirst?: boolean
}

/** 发帖请求体（DiscussionCreateRequest） */
export interface DiscussionCreateRequest {
  title: string
  content: string
  category?: DiscussionCategory
  problemId?: number
  contestId?: number
}

/** 编辑请求体（DiscussionUpdateRequest，字段可选） */
export interface DiscussionUpdateRequest {
  title?: string
  content?: string
  category?: DiscussionCategory
  /** 传 0 解除题目关联 */
  problemId?: number
  /** 传 0 解除比赛关联 */
  contestId?: number
}

/** 回复请求体（DiscussionReplyRequest） */
export interface DiscussionReplyRequest {
  content: string
  /** 被回复的回复 id，可空（传则表示「回复某条回复」） */
  parentId?: number | null
}

/** 版主操作请求体（DiscussionModerateRequest） */
export interface DiscussionModerateRequest {
  pinned?: boolean
  featured?: boolean
  locked?: boolean
}

// ---------------------------------------------------------------------------
// 题解（独立模块）/api/solutions（阶段19）
// ---------------------------------------------------------------------------

/** 题解列表项（SolutionListItemVO，列表不返回正文） */
export interface SolutionListItemVO {
  id: number
  title: string
  /** 关联题目内部 id */
  problemId: number
  /** 关联题目展示编号（problem.pid） */
  problemPid: string | null
  /** 关联题目标题 */
  problemTitle: string | null
  /** 关联题目难度 */
  problemDifficulty: number | null
  authorId: number
  authorName: string | null
  views: number
  createdAt: string
  /** 审核状态：pending / approved / rejected（作者/审核者可见） */
  status?: SolutionStatus
  reviewReason?: string | null
  reviewedAt?: string | null
  reviewRound?: number
  /** 点赞数 */
  likeCount?: number
  /** 当前用户是否已赞 */
  likedByMe?: boolean
}

/** 题解详情（SolutionDetailVO，含正文） */
export interface SolutionDetailVO {
  id: number
  title: string
  /** markdown 正文 */
  content: string
  problemId: number
  problemPid: string | null
  problemTitle: string | null
  problemDifficulty: number | null
  authorId: number
  authorName: string | null
  views: number
  createdAt: string
  updatedAt: string
  /** 审核状态：pending / approved / rejected */
  status?: SolutionStatus
  /** 驳回理由（作者/审核者可见） */
  reviewReason?: string | null
  /** 审核时间 */
  reviewedAt?: string | null
  reviewRound?: number
  /** 审核人 id */
  reviewedBy?: number | null
  /** 点赞数 */
  likeCount?: number
  /** 当前用户是否已赞 */
  likedByMe?: boolean
  /** 回复列表（含楼中楼，按创建时间升序） */
  replies?: SolutionReplyVO[]
}

/** 题解回复（SolutionReplyVO） */
export interface SolutionReplyVO {
  id: number
  /** markdown 正文 */
  content: string
  authorId: number
  authorName: string
  /** 被回复的回复 id（平铺回复为 null） */
  parentId?: number | null
  /** 被回复者展示名；父回复已删/不存在时为 null */
  parentAuthorName?: string | null
  /** 被回复内容摘要；父回复已删/不存在时为 null */
  parentExcerpt?: string | null
  createdAt: string
}

/** 题解回复请求体（SolutionReplyRequest） */
export interface SolutionReplyRequest {
  content: string
  /** 被回复的回复 id，可空（传则表示「回复某条回复」） */
  parentId?: number | null
}

/** 题解分页（SolutionPageVO） */
export interface SolutionPageVO {
  total: number
  page: number
  size: number
  items: SolutionListItemVO[]
}

/** 题解列表查询参数 */
export interface SolutionListParams {
  page?: number
  size?: number
  /** 关联题目内部 id（优先） */
  problemId?: number
  /** 关联题目难度 1-10 */
  difficulty?: number
  keyword?: string
  /** 作者 users.id（147，用于「某人的题解」筛选） */
  authorId?: number
  mine?: boolean
  /** 审核员或作者筛选审核状态 */
  status?: SolutionStatus
}

/** 发布题解请求体（SolutionCreateRequest） */
export interface SolutionCreateRequest {
  /** 关联题目内部 id，必填 */
  problemId: number
  title: string
  content: string
}

/** 编辑题解请求体（SolutionUpdateRequest，字段可选） */
export interface SolutionUpdateRequest {
  title?: string
  content?: string
  problemId?: number
}

/** 题解审核状态（三态） */
export type SolutionStatus = 'pending' | 'approved' | 'rejected'

/** 题解审核请求体（SolutionReviewRequest）；reject 时 reason 必填 */
export interface SolutionReviewRequest {
  action: 'approve' | 'reject'
  reason?: string
}

/** 待审题解数量（SolutionPendingCountVO） */
export interface SolutionPendingCountVO {
  count: number
}

// ---------------------------------------------------------------------------
// 进度看板 /api/stats（教师端学生进度）
// ---------------------------------------------------------------------------

/** 班级概览行（ClazzOverviewVO）：rate=acCount/submitCount，两位小数 */
export interface StatsOverviewRow {
  userId: number
  username: string
  realname: string | null
  /** 去重 AC 题目数 */
  acCount: number
  /** 全部提交次数（含所有状态） */
  submitCount: number
  /** acCount / submitCount */
  rate: number
  /** 近 7 天首次 AC 题数 */
  weekAc: number
  lastSubmitAt: string | null
}

/** 学生简表 */
export interface StatsStudentBrief {
  id: number
  username: string
  realname: string | null
}

/** 题目简表 */
export interface StatsProblemBrief {
  id: number
  pid: string
  title: string
}

/** 题单矩阵单元格 */
export interface StatsMatrixCell {
  solved: boolean
  attempts: number
}

/** 题单完成矩阵（TrainingMatrixVO） */
export interface StatsTrainingMatrix {
  students: StatsStudentBrief[]
  problems: StatsProblemBrief[]
  /** cells[studentId][problemId]；缺键=未做 */
  cells: Record<string, Record<string, StatsMatrixCell>>
}

/** 卡点项 */
export interface StatsStuckItem {
  problemId: number
  pid: string
  title: string
  waCount: number
}

/** 近期提交项（精简列表） */
export interface StatsRecentRecord {
  id: number
  recordId: number
  problemId: number
  problemPid: string | null
  problemTitle: string | null
  language: string
  status: string
  score: number
  timeMs: number | null
  memoryKb: number | null
  createdAt: string
}

/** 学生详情（StudentStatsVO） */
export interface StatsStudentDetail {
  userId: number
  username: string
  realname: string | null
  recent: StatsRecentRecord[]
  solvedProblems: StatsProblemBrief[]
  stuck: StatsStuckItem[]
}

// ---------------------------------------------------------------------------
// 排行榜 / 徽章（阶段20）
// ---------------------------------------------------------------------------

/** 榜单行（RankingEntryVO） */
export interface RankingEntryVO {
  /** 名次（1 起） */
  rank: number
  userId: number
  username: string
  realname: string | null
  /** 榜单数值：AC 题数 / 近 7 天 AC 题数 / 累计哇点 / OJ 积分 */
  value: number
  /** 窗口内去重题目数（仅 OJ 积分榜返回） */
  windowProblemCount?: number
  /** 分档颜色键（仅 OJ 积分榜返回：red/orange/yellow/green/cyan/blue/purple/black） */
  tier?: string | null
}

/** 榜单类型 */
export type RankingType = 'ac' | 'active' | 'coin' | 'oj'

/** 徽章（BadgeVO） */
export interface BadgeVO {
  key: string
  name: string
  description: string | null
  /** 图标（Element Plus 图标名，见 BadgeIcon.vue） */
  icon: string | null
  /** 挂在用户名后的展示文本；为空时前端回退显示 name */
  display: string | null
  sort: number
  /** 是否已获得（未登录查询 /api/badges 时恒为 false） */
  obtained: boolean
  /** 是否佩戴中（名字旁展示） */
  displayed: boolean
  /** 获得时间（未获得为 null） */
  awardedAt: string | null
  /** 自定义样式（阶段60；普通内置徽章为 null） */
  bgColor: string | null
  textColor: string | null
  fontSize: number | null
  bold: boolean | null
}

/** 精简徽章（名字旁展示用，BadgeLiteVO） */
export interface BadgeLiteVO {
  key: string
  name: string
  description: string | null
  icon: string | null
  /** 挂在用户名后的展示文本；为空时前端回退显示 name */
  display: string | null
  bgColor: string | null
  textColor: string | null
  fontSize: number | null
  bold: boolean | null
}

/** 某用户佩戴中的徽章（UserDisplayedBadgesVO） */
export interface UserDisplayedBadgesVO {
  userId: number
  cheaterUntil?: string | null
  badges: BadgeLiteVO[]
}

/** 管理页徽章（AdminBadgeVO） */
export interface AdminBadgeVO {
  key: string
  name: string
  description: string | null
  icon: string | null
  display: string | null
  sort: number
  /** 是否内置（内置不可删除） */
  builtin: boolean
  /** 获得人数 */
  awardedCount: number
  /** 自定义样式（阶段60） */
  bgColor: string | null
  textColor: string | null
  fontSize: number | null
  bold: boolean | null
}

/** 新建 / 编辑徽章请求体（BadgeUpsertRequest） */
export interface BadgeUpsertRequest {
  /** 仅新建时生效；字母数字下划线，唯一 */
  key?: string
  name?: string
  description?: string
  icon?: string
  display?: string
  sort?: number
  /** 自定义样式（阶段60，可选） */
  bgColor?: string | null
  textColor?: string | null
  fontSize?: number | null
  bold?: boolean | null
}

/** 逐人授予/收回结果项（BadgeGrantItemVO） */
export interface BadgeGrantItemVO {
  username: string
  ok: boolean
  message: string
}

/** 批量授予/收回结果（BadgeGrantResultVO） */
export interface BadgeGrantResultVO {
  total: number
  ok: number
  failed: number
  items: BadgeGrantItemVO[]
}

// ---------------------------------------------------------------------------
// 私信 / 答疑（阶段23）
// ---------------------------------------------------------------------------

/** 会话行（ThreadVO） */
export interface ThreadVO {
  otherUserId: number
  otherUsername: string
  otherRealname: string | null
  /** 该会话最后一条消息正文 */
  lastContent: string
  /** 该会话最后一条消息时间 */
  lastAt: string
  /** 对端发给我且未读的条数 */
  unread: number
  /**
   * 该会话最后一条消息是不是我自己发的。
   *
   * 用于区分新私信弹窗的方向：只有对端发来消息才弹窗，
   * 否则自己发出去的消息也会被当成「对方给我发消息」而误弹窗。
   */
  lastFromMe?: boolean
}

/** 单条消息（MessageVO） */
export interface MessageVO {
  id: number
  fromId: number
  toId: number
  /** 所属会话 id（群聊消息必带；历史单聊迁移后也带） */
  conversationId?: number | null
  content: string
  /** 可空：关联题目内部 id */
  problemId: number | null
  /** 可空：引用题目的展示编号（P1001） */
  problemPid: string | null
  /** 可空：关联的用户文件 ID（附件消息） */
  fileId: number | null
  /** 可空：文件名快照 */
  fileName: string | null
  /** 可空：文件大小（字节） */
  fileSize: number | null
  readAt: string | null
  createdAt: string
  /** 审核状态：approved / pending / rejected（仅发件人看得到待审消息） */
  reviewStatus?: string | null
  /** 刚发送的消息是否进入审核（发送接口返回时置位） */
  pendingReview?: boolean | null
}

/** 与某人的消息分页（MessagePageVO）；items 按时间升序 */
export interface MessagePageVO {
  total: number
  page: number
  size: number
  items: MessageVO[]
}

/** 未读数（UnreadCountVO） */
export interface UnreadCountVO {
  count: number
}

/** 用户搜索结果项（UserSearchVO） */
export interface UserSearchVO {
  id: number
  username: string
  realname: string | null
}

/** 发私信请求体（SendMessageRequest）；toUserId 与 conversationId 二选一 */
export interface SendMessageRequest {
  /** 单聊目标用户 id（与 conversationId 二选一） */
  toUserId?: number | null
  /** 目标会话 id（群聊 / 统一发信入口；传了忽略 toUserId） */
  conversationId?: number | null
  content: string
  /** 可空：关联题目内部 id（题目答疑引用） */
  problemId?: number | null
  /** 可空：关联的用户文件 ID（附件消息） */
  fileId?: number | null
}

/** 会话列表行（ConversationVO；单聊/群聊混排，按 lastAt 倒序） */
export interface ConversationVO {
  id: number
  /** direct / group */
  type: string
  /** 群名（单聊为 null） */
  title: string | null
  /** 群主 users.id（单聊为 null） */
  ownerId: number | null
  /** 成员数（单聊恒为 2） */
  memberCount: number
  lastContent: string | null
  lastAt: string | null
  lastFromId: number | null
  lastFromMe: boolean | null
  /** 我的未读数 */
  unread: number
  // ---- 单聊对端信息（群聊为 null） ----
  otherUserId: number | null
  otherUsername: string | null
  otherRealname: string | null
}

/** 会话成员行（ConversationMemberVO） */
export interface ConversationMemberVO {
  userId: number
  username: string
  realname: string | null
  /** owner=群主 member=普通成员 */
  role: string
  joinedAt: string | null
  lastReadAt: string | null
  muted: boolean | null
}

/** 会话详情（ConversationDetailVO） */
export interface ConversationDetailVO {
  id: number
  type: string
  title: string | null
  ownerId: number | null
  createdAt: string | null
  lastMessageAt: string | null
  /** 我在该会话的角色：owner / member */
  myRole: string
  members: ConversationMemberVO[]
}

/** 会话历史消息分页（keyset 游标；items 倒序，最新在前） */
export interface ConversationMessagePageVO {
  items: MessageVO[]
  /** 下一页游标（本页最早消息 id），无更多时为 null */
  nextCursor: number | null
  hasMore: boolean
}

/** 建群请求体（CreateGroupRequest；仅站长） */
export interface CreateGroupRequest {
  title: string
  /** 初始成员 users.id（站长自动入群，无需重复传） */
  memberIds: number[]
}

/** 群成员操作请求体（GroupMemberRequest；仅站长） */
export interface GroupMemberRequest {
  userIds: number[]
}

// ---------------------------------------------------------------------------
// AI 答疑（阶段24）/api/ai
// ---------------------------------------------------------------------------

/** 对话中的一条消息 */
export interface ChatMessage {
  /** user | assistant | system */
  role: string
  content: string
  /** 模型思考过程（阶段214，可空） */
  reasoning?: string | null
}

/** AI 答疑状态（AiStatusVO） */
export interface AiStatusVO {
  /** 管理员是否开启 */
  enabled: boolean
  /** 是否至少有一个启用的完整 provider */
  configured: boolean
  /** 剩余可提问总次数（= 今日免费剩余 + 额度池剩余） */
  remainToday: number
  /** 每日上限 */
  dailyLimit: number
  /** 今日免费额度剩余（不含额度池） */
  dayRemain?: number
  /** 额度池剩余（哇点兑换，跨天有效） */
  creditRemain?: number
  /** 可用（启用且完整）的服务商名，按优先级排序 */
  providerNames?: string[]
}

/** 大模型服务商配置项（AiProvider） */
export interface AiProvider {
  /** 展示名 */
  name: string
  /** OpenAI 兼容 base URL */
  baseUrl: string
  /** API Key（管理端回显为掩码） */
  apiKey: string
  /** 模型名 */
  model: string
  /** 是否启用 */
  enabled: boolean
}

/** 提问响应（AiChatReplyVO） */
export interface AiChatReplyVO {
  reply: string
  /** 实际应答的服务商名（failover 后） */
  provider?: string
  /** 实际应答的模型名 */
  model?: string
  /** 本次问答所属会话 id（阶段163；用于维护「当前会话」） */
  conversationId?: number | null
  /** 模型思考过程（阶段214，可空）：推理模型返回的思考内容，前端折叠展示 */
  reasoning?: string | null
}

/** 历史消息（AiMessageVO） */
export interface AiMessageVO {
  id: number
  /** user | assistant */
  role: string
  content: string
  /** 可空：关联题目内部 id（记在 user 侧） */
  problemId: number | null
  /** 可空：所属会话 id（阶段163） */
  conversationId?: number | null
  createdAt: string
}

/** 历史消息分页（AiHistoryPageVO） */
export interface AiHistoryPageVO {
  total: number
  page: number
  size: number
  items: AiMessageVO[]
}

/** 会话列表项（AiConversationVO，阶段163） */
export interface AiConversationVO {
  id: number
  /** 会话标题 */
  title: string
  /** 可空：会话关联题目内部 id */
  problemId: number | null
  createdAt: string
  updatedAt: string
  /** 最后一条消息预览（已截断） */
  lastMessage?: string | null
  /** 最后一条消息角色：user | assistant */
  lastRole?: string | null
}

/** 会话列表分页（AiConversationListVO，阶段163） */
export interface AiConversationListVO {
  total: number
  page: number
  size: number
  items: AiConversationVO[]
}

/** 会话详情（AiConversationDetailVO，阶段163） */
export interface AiConversationDetailVO {
  id: number
  title: string
  problemId: number | null
  createdAt: string
  updatedAt: string
  messages: AiMessageVO[]
}

// ---------------------------------------------------------------------------
// 管理端 · AI 对话管理（阶段163）/api/admin/ai
// ---------------------------------------------------------------------------

/** 管理端 · AI 使用用户行（AdminAiUserVO） */
export interface AdminAiUserVO {
  userId: number
  username: string
  /** 实名（未实名时为空） */
  realname: string | null
  /** 会话数 */
  conversationCount: number
  /** 消息数 */
  messageCount: number
  /** 今日提问数 */
  todayCount: number
  /** 最后使用时间 */
  lastUsedAt: string | null
}

/** 管理端 · AI 使用用户分页（AdminAiUserPageVO） */
export interface AdminAiUserPageVO {
  total: number
  page: number
  size: number
  items: AdminAiUserVO[]
}

/** 管理端 · 用户会话行（AdminAiConversationVO） */
export interface AdminAiConversationVO {
  id: number
  title: string
  problemId: number | null
  /** 消息数 */
  messageCount: number
  createdAt: string
  updatedAt: string
}

/** 管理端 · 用户会话分页（AdminAiConversationPageVO） */
export interface AdminAiConversationPageVO {
  total: number
  page: number
  size: number
  items: AdminAiConversationVO[]
}

/** 管理端 · AI 使用汇总（AdminAiSummaryVO） */
export interface AdminAiSummaryVO {
  totalUsers: number
  totalConversations: number
  todayCount: number
}

// ---------------------------------------------------------------------------
// 学生名册 /api/admin/users （阶段25：年级分组 + 实名）
// ---------------------------------------------------------------------------

/** 学生名册列表项（AdminUserVO） */
export interface AdminUserVO {
  id: number
  username: string
  /** 实名（可空） */
  realname: string | null
  /** 年级（可空，如「高一」「2026级」） */
  grade: string | null
  /** 年级 id（阶段49，引用 grade；可空） */
  gradeId?: number | null
  /** 0=学生 10=教师 100=管理员 */
  permission: number
  /** 站点所有者（阶段32；阶段194 仅 LDerzH）：前端展示「站点所有者」标记，角色分配入口对其禁用 */
  isOwner: boolean
  /** 系统账号（阶段194；admin）：前端展示「系统账号」标记，权限与保护同 owner */
  isSystem?: boolean
  /** 是否教师/管理员身份（阶段96）：名册内该用户班级不可编辑 */
  isStaff?: boolean
  /** 是否教师/管理员身份（identity.teacher / identity.admin）：用于「无年级」判定 */
  isTeacher?: boolean
  /** 0=正常 1=禁用 */
  status: number
  createdAt: string
  /** 所属班级 id 列表 */
  clazzIds: number[]
  /** 所属班级名称列表（与 clazzIds 对应） */
  clazzNames: string[]
  /** 角色列表（阶段31） */
  roles: RoleBriefVO[]
}

/** 用户完整详情（GET /admin/users/{id}/detail） */
export interface AdminUserDetailVO {
  id: number
  username: string
  email: string | null
  status: number
  createdAt: string | null
  lastLoginAt: string | null
  realname: string | null
  realnameStatus: number
  realnameStatusLabel: string
  grade: string | null
  gradeId: number | null
  clazzNames: string[]
  roles: string[]
  isOwner: boolean
  isSystem: boolean
  isTeacher: boolean
  isStaff: boolean
  coinBalance: number | null
  coinTotal: number | null
  submitCount: number
  acceptedCount: number
  solvedCount: number
  checkinDays: number
  checkinContinuous: number
  aiCreditRemain: number
  badgeCount: number
  signature: string | null
  renameCount: number | null
}

/** 学生名册分页（AdminUserPageVO） */
export interface AdminUserPageVO {  total: number
  page: number
  size: number
  items: AdminUserVO[]
}

/** 管理员重置他人密码请求体 */
export interface ResetPasswordRequest {
  /** 新密码（至少 6 位） */
  newPassword: string
}

/** 修改用户名请求体（145；自助改名 / 管理员改名共用） */
export interface RenameUsernameRequest {
  /** 新用户名（3~32 位字母 / 数字 / 下划线） */
  newUsername: string
}

/** 更新用户请求体（实名 / 年级 / 状态；阶段96 增加班级 clazzId；阶段97 增加年级 gradeId。不改密码与权限） */
export interface AdminUserUpdateRequest {
  realname?: string
  /** @deprecated 旧年级名文本（阶段97 起降级为兜底，推荐改用 gradeId） */
  grade?: string
  /**
   * 年级 id（阶段97；引用 grade 字典）。三态：
   * - 不传 = 不改年级；
   * - 0 = 清空年级；
   * - >0 = 设为该年级（须存在且启用）。
   * 与 grade 同时传入时以本字段为准；后端会同步回写年级名文本。
   */
  gradeId?: number | null
  /** 0=正常 1=禁用 */
  status?: number
  /**
   * 班级 id（阶段96；仅对学生生效）：
   * - 不传 = 不改班级；
   * - 0 = 清空班级（移出所有班）；
   * - >0 = 改到该班（自动移出旧班）。
   * 目标为教师/管理员身份时后端拒绝（400）。
   */
  clazzId?: number
}

/** 管理员单个添加用户请求体（阶段38）：字段规则与注册一致 */
export interface AdminUserCreateRequest {
  /** 用户名（必填，3-32 位字母/数字/下划线，不能为纯数字） */
  username: string
  /** 邮箱（必填，全站唯一，大小写不敏感） */
  email: string
  /** 密码（选填；留空 → 默认密码 123456） */
  password?: string
  /** 真实姓名（选填） */
  realname?: string
  /** 年级（选填；需匹配年级字典，匹配不上被忽略） */
  grade?: string
  /** 班级（选填；需匹配已有教学班，匹配不上被忽略） */
  clazz?: string
}

/** 年级字典项（GradeVO，阶段49） */
export interface GradeVO {
  id: number
  name: string
  sort: number
  enabled: boolean
  createdAt?: string
  updatedAt?: string
}

/** 教学班简要信息（ClazzBriefVO，阶段49）：实名表单「选班级」下拉用 */
export interface ClazzBriefVO {
  id: number
  name: string
  gradeId: number | null
}

/** 批量设置年级请求体 */
export interface BatchGradeRequest {
  usernames: string[]
  grade: string
}

/** 批量设置年级的单人结果 */
export interface BatchGradeItemVO {
  username: string
  ok: boolean
  message: string
}

/** 批量设置年级结果 */
export interface BatchGradeResultVO {
  grade: string
  updated: number
  notFound: number
  results: BatchGradeItemVO[]
}

/** 批量设置角色请求体（阶段42）：append=追加 / replace=覆盖 */
export interface BatchRolesRequest {
  userIds: number[]
  /** append 模式不可为空；replace 模式空数组 = 清空所选用户角色 */
  roleIds: number[]
  mode: 'append' | 'replace'
}

/** 批量设置角色：单个用户结果明细 */
export interface BatchRolesItemVO {
  userId: number
  username: string
  /** 处理后最终角色 */
  roles: RoleBriefVO[]
  /** 本次新增的角色 */
  added: RoleBriefVO[]
  /** 本次移除的角色（覆盖模式） */
  removed: RoleBriefVO[]
}

/** 批量设置角色：被跳过的用户（站点所有者 / 用户不存在） */
export interface BatchRolesSkipVO {
  userId: number
  username: string | null
  reason: string
}

/** 批量设置角色结果 */
export interface BatchRolesResultVO {
  mode: string
  requested: number
  affected: number
  unchanged: number
  details: BatchRolesItemVO[]
  skipped: BatchRolesSkipVO[]
}

/** 批量导入的单行（阶段37）：预览回显 / 确认导入提交复用 */
export interface UserImportRowVO {
  /** 物理行号（1 起，含表头） */
  row: number
  username: string
  realname: string | null
  /** 邮箱（可选，阶段36） */
  email?: string | null
  grade: string | null
  /** 班级名（阶段50，可选） */
  clazz?: string | null
  school: string | null
  /** 明文密码（留空表示将用默认密码） */
  password: string
  /** ok | invalid | duplicate */
  status: string
  reason: string | null
}

/** 校验不通过的行摘要 */
export interface UserImportRowErrorVO {
  row: number
  username: string
  reason: string
}

/** 批量导入预览结果（不写库） */
export interface UserImportPreviewVO {
  total: number
  valid: UserImportRowVO[]
  invalid: UserImportRowErrorVO[]
  duplicates: UserImportRowErrorVO[]
  willGeneratePassword: number
  defaultPassword: string
  error: string | null
}

/** 批量导入结果 */
export interface UserImportResultVO {
  inserted: number
  skipped: number
  failed: UserImportRowErrorVO[]
  defaultPasswordUsed: number
  warnings: string[]
  defaultPassword: string
}

// ---------------------------------------------------------------------------
// 横幅 /api/banners （阶段26：首页横幅）
// ---------------------------------------------------------------------------

/** 横幅视图对象 */
export interface BannerVO {
  id: number
  title: string
  imageUrl: string
  /** 点击跳转地址（可空） */
  linkUrl: string | null
  /** 排序权重（越小越靠前） */
  sort: number
  /** 是否启用 */
  enabled: boolean
  /** 上线时间（可空） */
  startAt: string | null
  /** 下线时间（可空） */
  endAt: string | null
  createdAt: string
}

/** 新建 / 更新横幅请求体（更新时字段全可选） */
export interface BannerUpsertRequest {
  title?: string
  imageUrl?: string
  linkUrl?: string | null
  sort?: number
  enabled?: boolean
  /** 上线时间（ISO-8601，可空=不限开始） */
  startAt?: string | null
  /** 下线时间（ISO-8601，可空=不限结束） */
  endAt?: string | null
}

// ---------------------------------------------------------------------------
// 内容审核 / 举报 /api/reports （阶段26）
// ---------------------------------------------------------------------------

/** 举报目标类型（pm = 私信，targetId 为 pm_message.id） */
export type ReportTargetType = 'discussion' | 'reply' | 'pm'

/** 举报处理状态 */
export type ReportStatus = 'pending' | 'resolved' | 'warned' | 'ignored'

/** 举报请求体 */
export interface ReportCreateRequest {
  targetType: ReportTargetType
  targetId: number
  reason: string
}

/** 处理举报请求体 */
export interface ReportHandleRequest {
  action: 'delete' | 'warn' | 'ignore'
  reason: string
}

/** 举报视图对象（含目标摘要） */
export interface ReportVO {
  id: number
  targetType: ReportTargetType
  targetId: number
  targetAuthorId: number | null
  targetAuthorName: string | null
  /** 目标摘要：讨论标题 / 回复所属讨论标题 */
  targetTitle: string | null
  /** 目标摘要：正文 / 回复内容片段 */
  targetSnippet: string | null
  /** 目标是否已被软删 */
  targetDeleted: boolean | null
  /** 回复举报时所指讨论帖 id */
  parentDiscussionId: number | null
  reporterId: number
  reporterName: string | null
  reason: string
  status: ReportStatus
  resolutionReason?: string | null
  handledAt?: string | null
  handledBy?: number | null
  createdAt: string
  /** 是否命中重复举报（举报接口返回时有意义） */
  duplicated?: boolean
}

// ---------------------------------------------------------------------------
// 个人主页 /api/users/{id}/profile（阶段47）
// ---------------------------------------------------------------------------

/** 个人页统计卡（UserProfileStatsVO） */
export interface UserProfileStatsVO {
  /** 去重 AC 题目数 */
  acCount: number
  /** 全部提交次数（所有状态） */
  submitCount: number
  /** acCount / submitCount，两位小数 */
  rate: number
  /** AC 榜名次（1 起）；未上榜为 null */
  acRank: number | null
}

/** 个人页徽章项（ProfileBadgeVO） */
export interface ProfileBadgeVO {
  key: string
  name: string
  description: string | null
  icon: string | null
  /** 挂在用户名后的展示文本；为空时回退显示 name */
  display: string | null
  /** 是否佩戴中 */
  displayed: boolean
  /** 自定义样式（阶段60；普通内置徽章为 null） */
  bgColor: string | null
  textColor: string | null
  fontSize: number | null
  bold: boolean | null
}

/** 提交记录列表项（RecordListItemVO）—— 「我的提交」/ 个人页共用的精简字段 */
export interface RecordListItemVO {
  id: number
  recordId: number
  problemId: number
  /** 提交人 user id（阶段182） */
  userId?: number
  /** 提交人用户名（阶段182） */
  username?: string | null
  /** 提交人真实姓名（阶段182；按隐私规则可能为 null，前端回退 username） */
  realname?: string | null
  /** 题目展示编号，如 1000 */
  problemPid: string
  /** 题目标题 */
  problemTitle: string
  /** 语言标识：cpp / python / java / answer / _ */
  language: string
  status: RecordStatus | null
  score: number | null
  timeMs: number | null
  memoryKb: number | null
  createdAt: string
  /** 是否被标记为 AI 作弊者（用户名显示灰色） */
  flaggedCheater?: boolean
  /** 所属比赛 id（非比赛提交为 null） */
  contestId?: number | null
  /**
   * 是否盲测屏蔽中（OI 赛制比赛未结束）。
   * true 时 status/score 已置空，应渲染为「未知」而非「未提交」。
   */
  blind?: boolean
}

/** 提交记录分页（items 为列表项） */
export interface RecordListPageVO {
  total: number
  page: number
  size: number
  items: RecordListItemVO[]
}

/** 个人主页（UserProfileVO）—— 仅公开资料，不含邮箱等隐私字段 */
export interface ProblemActivityVO {
  startDate: string
  endDate: string
  days: { date: string; problemCount: number }[]
}

export interface UserProfileVO {
  id: number
  username: string
  realname: string | null
  grade: string | null
  /** 个性签名（151，≤140 字；可空，公开展示） */
  signature?: string | null
  /** 提交记录是否公开（172）：true=任何人可看（默认），false=仅本人+教师/管理员 */
  recordsPublic?: boolean | null
  problemActivity?: ProblemActivityVO | null
  /** 角色提示：学生 / 教师 / 管理员 */
  permissionLevelHint: string | null
  /** 头像访问地址（135）：如 /api/files/12；未设置为 null */
  avatarUrl?: string | null
  createdAt: string
  stats: UserProfileStatsVO
  /** 该用户获得的全部徽章（佩戴中的排前面） */
  badges: ProfileBadgeVO[]
  /** 其中佩戴中的（供名字旁 / 顶部展示） */
  displayedBadges: ProfileBadgeVO[]
  /** 该用户发布的题解总数（147；软删排除，与题解列表口径一致） */
  solutionCount: number
  /** 最近 5 条题解摘要（147，「TA 的题解」区块） */
  recentSolutions: SolutionSummaryVO[]
}

/** 个人主页「TA 的题解」摘要（147）——只含列表展示所需最小字段，不含正文 */
export interface SolutionSummaryVO {
  id: number
  title: string
  /** 关联题目展示编号（problem.pid）；题目软删或缺失时为 null */
  problemPid: string | null
  /** 关联题目标题；题目软删或缺失时为 null */
  problemTitle: string | null
  /** 浏览量（solution.views） */
  viewCount: number | null
  createdAt: string
}

// ---------------------------------------------------------------------------
// 站点状态（阶段28 · GET /api/status）
// ---------------------------------------------------------------------------

/** 评测机状态：online=空闲可用 / busy=正在判题 / offline=离线 */
export interface StatusJoVO {
  status: 'online' | 'busy' | 'offline'
}

/** 评测队列 */
export interface StatusQueueVO {
  /** 等待中条数 */
  waiting: number
  /** 判题中条数 */
  judging: number
}

/** 编译器条目（version 探测失败为 null） */
export interface CompilerVO {
  name: string
  version: string | null
}

/** 今日统计 */
export interface StatusTodayVO {
  /** 今日提交数 */
  submit: number
  /** 今日 AC 数 */
  ac: number
}

/** 站点实时状态聚合（StatusVO） */
export interface SiteStatusVO {
  jo: StatusJoVO
  queue: StatusQueueVO
  compilers: CompilerVO[]
  today: StatusTodayVO
  /** 当前判题并发数 */
  concurrency?: number
  /** 生成时间（ISO-8601） */
  generatedAt: string
}

// ---------------------------------------------------------------------------
// 友情链接（阶段28）
// ---------------------------------------------------------------------------

/** 友链视图对象（FriendLinkVO） */
export interface FriendLinkVO {
  id: number
  name: string
  url: string
  description: string | null
  sort: number
  enabled: boolean
  createdAt: string
}

/** 新建 / 更新友链请求体（LinkUpsertRequest） */
export interface LinkUpsertRequest {
  name?: string
  url?: string
  description?: string | null
  sort?: number
  enabled?: boolean
}

// ===========================================================================
// 阶段31：自定义角色 + 权限点自由组合
// ===========================================================================

/** 角色简介（id + 名称） */
export interface RoleBriefVO {
  id: number
  name: string
}

/** 角色（RoleVO）：列表项即含权限点 / 权限点数 / 绑定用户数 / 内置标记 */
export interface RoleVO {
  id: number
  name: string
  description: string | null
  /** 权限点集合 */
  permissions: string[]
  /** 权限点数量 */
  permissionCount: number
  /** 绑定用户数 */
  userCount: number
  /** 内置角色标记（阶段34：仅作信息展示，仍可自由编辑/删除） */
  builtin: boolean
  sort: number
  createdAt: string
  updatedAt: string
}

/** 单个权限点（key + 中文名） */
export interface PermItem {
  key: string
  label: string
}

/** 权限点分组 */
export interface PermGroup {
  group: string
  permissions: PermItem[]
}

/** 新建 / 编辑角色请求体 */
export interface RoleUpsertRequest {
  name?: string
  description?: string | null
  /** 权限点集合（自由组合） */
  permissions?: string[]
  sort?: number
}

/** 某用户的角色（UserRolesVO） */
export interface UserRolesVO {
  userId: number
  roles: RoleBriefVO[]
  roleIds: number[]
  /** 是否站点所有者（阶段32）：前端据此禁用角色分配入口 */
  isOwner: boolean
  /** 是否系统账号（阶段194）：前端据此显示「系统账号」标签并禁用相关入口 */
  isSystem?: boolean
}

// ===========================================================================
// 阶段49：实名认证 + 年级字典
// ===========================================================================

/** 年级字典项新建 / 编辑请求体（GradeUpsertRequest） */
export interface GradeUpsertRequest {
  /** 年级名（必填，唯一） */
  name?: string
  /** 展示排序（可选，默认 0） */
  sort?: number
  /** 是否启用（可选，默认 true） */
  enabled?: boolean
}

// ===========================================================================
// 阶段99：学年末「新的学年」升年级（仅管理员）
// 口径修订（2026-09-24）：升级范围 = 所有持启用年级的用户（含教师/管理员）；
// 无年级的教师/管理员不参与；毕业仅学生清班，教师/管理员班级保留。
// ===========================================================================

/** 单档升年级 / 毕业项（PromotionPlanVO.GradeStepVO） */
export interface PromotionGradeStepVO {
  fromGradeId: number | null
  fromName: string | null
  /** 毕业项为 null */
  toGradeId: number | null
  /** 毕业项为 null */
  toName: string | null
  /** PROMOTE=升档；GRADUATE=毕业 */
  kind: 'PROMOTE' | 'GRADUATE' | string
  /** 该档将处理的用户数（含教师/管理员） */
  studentCount: number
}

/** 教学班变化项（PromotionPlanVO.ClazzChangeVO） */
export interface PromotionClazzChangeVO {
  clazzId: number
  oldName: string | null
  /** 软删项为 null */
  newName: string | null
  oldGradeId: number | null
  /** 软删项为 null */
  newGradeId: number | null
  renamed: boolean
  memberCount: number
}

/** 跳过项（PromotionPlanVO.SkipVO）；教师/管理员现随其年级参与升级，不再按身份跳过 */
export interface PromotionSkipVO {
  /** STUDENT | CLAZZ */
  type: 'STUDENT' | 'CLAZZ' | string
  refId: number | null
  name: string | null
  reason: string
}

/** 升年级预览 / 执行结果（PromotionPlanVO，阶段99） */
export interface PromotionPlanVO {
  /** 是否可执行（blockers 为空即可执行） */
  executable: boolean
  blockers: string[]
  warnings: string[]
  /** 非最高启用年级：X 人 → 升到 Y 年级 */
  gradeSteps: PromotionGradeStepVO[]
  /** 最高启用年级：毕业 */
  graduation: PromotionGradeStepVO | null
  /** 教学班改名 + 升档 */
  clazzChanges: PromotionClazzChangeVO[]
  /** 最高年级教学班软删 */
  clazzSoftDeletes: PromotionClazzChangeVO[]
  skipped: PromotionSkipVO[]
  /** 计划升级用户数（含教师/管理员，含毕业） */
  promotedStudents: number
  /** 计划毕业用户数（含教师/管理员） */
  graduatedStudents: number
  renamedClazzes: number
  softDeletedClazzes: number
  applied: boolean
  generatedAt?: string
}

/** 实名状态：0=未提交 1=待审核 2=已通过 3=已拒绝 */
export type RealnameStatusCode = 0 | 1 | 2 | 3

/** 「我的实名认证」VO（RealnameMeVO） */
export interface RealnameMeVO {
  userId: number
  username: string
  realname: string | null
  /** 0=未提交 1=待审核 2=已通过 3=已拒绝 */
  status: RealnameStatusCode
  /** 状态中文名 */
  statusLabel: string
  gradeId: number | null
  gradeName: string | null
  clazzId: number | null
  clazzName: string | null
  submitAt: string | null
  reviewAt: string | null
  reviewBy: number | null
  reviewerName: string | null
  /** 拒绝理由（status=3 时非空） */
  rejectReason: string | null
  /** 是否已通过实名 */
  passed: boolean
  /** 是否豁免实名门禁（站点所有者 / user.manage / realname.review） */
  exempt: boolean
}

/** 提交实名认证请求体（RealnameSubmitRequest） */
export interface RealnameSubmitRequest {
  /** 真实姓名（必填） */
  realname: string
  /** 年级 id（必填，须为启用中的年级字典项） */
  gradeId: number
  /** 班级 id（可选；填写后会加入该教学班） */
  clazzId?: number | null
}

/** 待审实名列表项 VO（RealnamePendingItemVO） */
export interface RealnamePendingItemVO {
  userId: number
  username: string
  realname: string | null
  gradeId: number | null
  gradeName: string | null
  clazzId: number | null
  clazzName: string | null
  submitAt: string | null
}

/** 待审实名分页 VO（RealnamePendingPageVO） */
export interface RealnamePendingPageVO {
  total: number
  page: number
  size: number
  items: RealnamePendingItemVO[]
}

/** 审核（通过 / 拒绝）请求体（RealnameReviewRequest） */
export interface RealnameReviewRequest {
  /** 纠正后的真实姓名（可选，通过时生效） */
  realname?: string
  /** 纠正后的年级 id（可选，通过时生效） */
  gradeId?: number
  /** 纠正后的班级 id（可选，通过时生效；会加入该教学班） */
  clazzId?: number
  /** 拒绝理由（拒绝时建议填写） */
  reason?: string
}

/** 实名三态角色绑定设置 VO（RealnameSettingsVO） */
export interface RealnameSettingsVO {
  /** 未提交 / 已拒绝 时挂的角色 id */
  unverifiedRoleId: number | null
  unverifiedRoleName: string | null
  /** 待审核 时挂的角色 id */
  pendingRoleId: number | null
  pendingRoleName: string | null
  /** 已通过 时挂的角色 id（默认内置「学生」） */
  approvedRoleId: number | null
  approvedRoleName: string | null
}

/** ==========================================================================
 * 审计日志（阶段57）
 * ========================================================================== */

/** 审计日志条目 VO（AuditLogVO） */
export interface AuditLogVO {
  id: number
  /** 操作人 user id；null = 系统 / 匿名 */
  actorId: number | null
  actorName: string | null
  actorDisplayName?: string | null
  targetUserId?: number | null
  reason?: string | null
  failure?: string | null
  relatedUsers?: { id: number; displayName: string | null; relation: string }[]
  /** 动作标识，如 problem.create */
  action: string
  /** 动作中文名 */
  actionLabel: string
  targetType: string | null
  targetId: string | null
  targetName: string | null
  /** 目标显示名：仅用户目标可解析时非空，形如「用户名（实名）」 */
  targetDisplayName: string | null
  /** 一句话中文摘要（列表「摘要」列展示） */
  summary: string | null
  /** 目标详情页站内路由（如 /user/11、/problems/1001）；无详情页时为 null */
  targetRoute: string | null
  /** 成功 / 失败 */
  success: boolean
  /** 详情（JSON 文本） */
  detail: string | null
  ip: string | null
  createdAt: string
}

/** 审计日志分页 VO（AuditLogPageVO） */
export interface AuditLogPageVO {
  total: number
  page: number
  size: number
  items: AuditLogVO[]
}

/** 可选动作项（AuditActionVO） */
export interface AuditActionVO {
  value: string
  label: string
}

// ---------------------------------------------------------------------------
// 知识点树 / 数据健康（P1 数据地基 · /api/knowledge-tree、/api/admin/knowledge、/api/admin/data-quality）
// ---------------------------------------------------------------------------

/** 知识点树节点（KnowledgeTagVO，children 递归） */
export interface KnowledgeTagNode {
  id: number
  name: string
  /** 根节点稳定标识（category 代码），非根为 null */
  code?: string | null
  color?: string | null
  parentId?: number | null
  sort: number
  /** category（迁移根）/ tag（迁移子）/ manual（人工） */
  source: string
  sourceTagId?: number | null
  problemCount: number
  children: KnowledgeTagNode[]
}

/** 知识点前置关系（KnowledgePrerequisite） */
export interface KnowledgePrerequisite {
  tagId: number
  prerequisiteTagId: number
}

/** 知识点树迁移影响快照（KnowledgeImpactVO） */
export interface KnowledgeImpact {
  tagTotal: number
  knowledgeTagTotal: number
  knowledgeRoots: number
  knowledgeChildren: number
  knowledgeManual: number
  refTotal: number
  activeProblems: number
  coveredProblems: number
  coverage: number
  orphanProblems: number
}

/** 难度分布行（DifficultyCountRow） */
export interface DifficultyCountRow {
  difficulty: number | null
  cnt: number
}

/** 待重标候选（RelevelCandidateVO） */
export interface RelevelCandidate {
  problemId: number
  pid: string
  title: string
  currentDifficulty: number | null
  suggestedDifficulty: number | null
  changeRequired: boolean
  reason: string
}

/** 数据质量门禁项（QualityGateVO） */
export interface QualityGate {
  key: string
  label: string
  metric: string
  actual: number
  threshold: number
  pass: boolean
  blocking: boolean
  note: string
}

/** 数据健康总览（DataQualityOverviewVO） */
export interface DataQualityOverview {
  totalActiveProblems: number
  knowledgeTagTotal: number
  knowledgeTagRoots: number
  knowledgePrerequisiteTotal: number
  knowledgeCovered: number
  knowledgeCoverage: number
  knowledgeOrphan: number
  tagCovered: number
  tagCoverage: number
  difficultyMissing: number
  difficultyMissingRate: number
  difficultyDistribution: DifficultyCountRow[]
  solutionCovered: number
  solutionCoverage: number
  hintTableExists: boolean
  hintCovered: number | null
  hintCoverage: number | null
  autoSelectAvailable: boolean
  gates: QualityGate[]
}

// ---------------------------------------------------------------------------
// 136 「我的文件」+ 分享链接
// ---------------------------------------------------------------------------

/** 我的文件列表行（UserFileVO） */
export interface MyFileVO {
  publicReference: boolean
  id: number
  fileName: string
  ext: string
  mime: string
  sizeBytes: number
  createdAt: string
  /** 下载地址：/api/my-files/{id}/download */
  downloadUrl: string
}

/** 我的文件分页 + 配额（UserFilePageVO） */
export interface MyFilePageVO {
  total: number
  page: number
  size: number
  usedBytes: number
  quotaBytes: number
  items: MyFileVO[]
}

/** 配额（UserFileQuotaVO） */
export interface MyFileQuotaVO {
  usedBytes: number
  quotaBytes: number
}

/** 上传返回（UserFileUploadVO） */
export interface MyFileUploadVO {
  id: number
  fileName: string
  ext: string
  sizeBytes: number
  deduped: boolean
  quotaUsedBytes: number
  quotaBytes: number
}

/** 分享链接（UserFileShareVO） */
export interface MyFileShareVO {
  id: number
  token: string
  /** 相对站点根：/s/{token} */
  url: string
  expireAt: string | null
  downloadCount: number
  lastDownloadAt: string | null
  revoked: boolean
  createdAt: string
  /** 仍在有效期且未撤销 */
  active: boolean
}

/** 公开分享信息（SharePublicInfoVO；不含 file_id / storage_path） */
export interface SharePublicInfoVO {
  fileName: string
  sizeBytes: number
  ext: string
  uploaderName: string | null
  uploadedAt: string | null
  expireAt: string | null
}

// ---------------------------------------------------------------------------
// 禁言管理（阶段99，/api/admin/mute）
// ---------------------------------------------------------------------------

/**
 * 禁言范围（与后端 MuteScope 一致）：
 * post=发帖/回复、solution=发布题解、record=提交评测、pm=发送私信。
 */
export type MuteScopeKey = 'post' | 'solution' | 'record' | 'pm'

/** 禁言请求体（MuteApplyRequest，POST /api/admin/mute） */
export interface MuteApplyRequest {
  /** 被禁言用户 users.id */
  uid: number
  /** 禁言范围 */
  scope: MuteScopeKey[]
  /** 时长（秒）；null 或 <=0 视为永久 */
  durationSeconds: number | null
  /** 原因（可空，<=500 字） */
  reason?: string
}

/** 禁言记录行（MuteRowVO） */
export interface MuteRowVO {
  id: number
  userId: number
  username: string
  /** 后端已解析为数组 */
  scope: string[]
  reason: string | null
  /** 操作人 users.id */
  mutedBy: number | null
  mutedByName: string | null
  mutedAt: string
  /** 到期时间；null=永久 */
  expiresAt: string | null
  active: boolean
  liftedAt: string | null
  liftedBy: number | null
  liftedByName: string | null
  /** 来源：system=系统自动（敏感词触发） manual=人工 */
  source?: 'system' | 'manual' | string
}

/** 禁言记录分页（MutePageVO，GET /api/admin/mute/list） */
export interface MutePageVO {
  total: number
  page: number
  size: number
  items: MuteRowVO[]
}

/**
 * 全用户列表行（MuteUserRowVO，GET /api/admin/mute/users）。
 * 每行 = 一个用户 + 其当前生效禁言汇总。
 */
export interface MuteUserRowVO {
  userId: number
  username: string
  realname: string | null
  /** 账号状态：0 正常 1 禁用（可空） */
  status: number | null
  /** 是否处于禁言中 */
  muted: boolean
  /** 是否永久禁言 */
  permanent: boolean
  /** 汇总到期时间；永久 / 未禁言为 null */
  expiresAt: string | null
  /** 当前生效禁言范围并集 */
  scope: string[]
}

/** 全用户分页（MuteUserPageVO，GET /api/admin/mute/users） */
export interface MuteUserPageVO {
  total: number
  page: number
  size: number
  items: MuteUserRowVO[]
}

/** 批量禁言 / 解封请求（MuteBatchRequest） */
export interface MuteBatchRequest {
  uids: number[]
  scope?: MuteScopeKey[]
  durationSeconds?: number | null
  reason?: string
}

/** 批量中被跳过的目标（MuteSkipVO） */
export interface MuteSkipVO {
  uid: number | null
  reason: string
}

/** 批量禁言 / 解封结果（MuteBatchResultVO） */
export interface MuteBatchResultVO {
  requested: number
  applied: number[]
  skipped: MuteSkipVO[]
}

// ---------------------------------------------------------------------------
// 私信管理（阶段99，/api/admin/pm）
// ---------------------------------------------------------------------------

/**
 * 管理端「全部会话」一行（AdminThreadVO）。
 *
 * ⚠️ 命名坑：后端 Java 字段为 aUsername / aRealname / bUsername / bRealname，
 * 但 Jackson 默认的 legacy bean 命名（getAUsername → ausername）会输出**全小写首字母**，
 * 实际 JSON key 为 ausername / arealname / busername / brealname（已在 VPS 实测确认）。
 * 两种拼写都保留为可选，读取时用 threadAUsername 等辅助函数兜底。
 */
export interface AdminThreadVO {
  /** 对端 A（较小的 user id） */
  pairA: number
  /** 对端 B（较大的 user id） */
  pairB: number
  aUsername?: string
  ausername?: string
  aRealname?: string | null
  arealname?: string | null
  bUsername?: string
  busername?: string
  bRealname?: string | null
  brealname?: string | null
  /** 该会话最后一条（未软删）消息正文 */
  lastContent: string | null
  lastAt: string | null
}

/** 取会话 A 端用户名（兼容 Jackson legacy 命名的两种拼写） */
export function threadAUsername(t: AdminThreadVO): string {
  return t.aUsername ?? t.ausername ?? ''
}

/** 取会话 A 端实名 */
export function threadARealname(t: AdminThreadVO): string | null {
  return t.aRealname ?? t.arealname ?? null
}

/** 取会话 B 端用户名 */
export function threadBUsername(t: AdminThreadVO): string {
  return t.bUsername ?? t.busername ?? ''
}

/** 取会话 B 端实名 */
export function threadBRealname(t: AdminThreadVO): string | null {
  return t.bRealname ?? t.brealname ?? null
}

/** 管理端「全部会话」分页（AdminThreadPageVO，GET /api/admin/pm/threads） */
export interface AdminThreadPageVO {
  total: number
  page: number
  size: number
  items: AdminThreadVO[]
}

/** 管理端单条私信（AdminPmMessageVO，GET /api/admin/pm/with、/recycle） */
export interface AdminPmMessageVO {
  id: number
  fromId: number
  fromUsername: string
  toId: number
  toUsername: string
  content: string
  /** 可空：关联题目内部 id */
  problemId: number | null
  readAt: string | null
  createdAt: string
  /** 软删时间；null=未删 */
  deletedAt: string | null
  /** 软删操作人 users.id */
  deletedBy: number | null
}

/** 管理端私信分页（AdminPmPageVO） */
export interface AdminPmPageVO {
  total: number
  page: number
  size: number
  items: AdminPmMessageVO[]
}

// ---------------------------------------------------------------------------
// 备份 / 恢复（阶段100，/api/admin/backup）
// ---------------------------------------------------------------------------

/** 备份文件元信息（BackupFileVO） */
export interface BackupFileVO {
  /** 文件名，如 ojtime-20260930-031500.dump */
  name: string
  /** 字节大小 */
  size: number
  /** 人类可读大小，如 1.2 MB */
  sizeText: string
  /** 文件修改时间（= 备份完成时间，ISO-8601） */
  modifiedAt: string
}

/** 一键备份 / 恢复结果（BackupResultVO） */
export interface BackupResultVO {
  name: string
  size: number
  sizeText: string
  createdAt: string
}

// ---------------------------------------------------------------------------
// 运行监控（阶段100，/api/admin/monitor）
// ---------------------------------------------------------------------------

/** 运行监控快照（MonitorSnapshotVO） */
export interface MonitorSnapshotVO {
  /** 生成时间（ISO-8601） */
  generatedAt: string
  jvm: MonitorJvmInfo
  cpu: MonitorCpuInfo
  systemMemory: MonitorMemoryInfo
  disk: MonitorDiskInfo
  dbPool: MonitorDbPoolInfo
  online: MonitorOnlineInfo
  /** 请求量说明（无请求埋点时的提示） */
  requestMetricsNote?: string | null
}

export interface MonitorJvmInfo {
  heapUsedBytes: number
  heapCommittedBytes: number
  /** 堆上限（字节，-1 = 未限制） */
  heapMaxBytes: number
  nonHeapUsedBytes: number
  gcCount: number
  gcTimeMs: number
  threadCount: number
  peakThreadCount: number
  uptimeMs: number
  availableProcessors: number
  javaVersion: string
  vmName: string
}

/** CPU 负载（取不到时为 -1） */
export interface MonitorCpuInfo {
  /** 进程 CPU 负载（0.0–1.0；-1 = 不可用） */
  processCpuLoad: number
  /** 系统整体 CPU 负载（0.0–1.0；-1 = 不可用） */
  systemCpuLoad: number
  /** 系统 1 分钟平均负载（-1 = 不可用） */
  systemLoadAverage: number
  availableProcessors: number
}

export interface MonitorMemoryInfo {
  totalBytes: number
  freeBytes: number
  usedBytes: number
}

export interface MonitorDiskInfo {
  path: string
  totalBytes: number
  usableBytes: number
  usedBytes: number
}

/** 数据库连接池（HikariCP） */
export interface MonitorDbPoolInfo {
  available: boolean
  poolName: string | null
  activeConnections: number
  idleConnections: number
  waitingThreads: number
  totalConnections: number
  maxConnections: number
}

/** 在线用户（近似） */
export interface MonitorOnlineInfo {
  onlineUsers: number
  windowMinutes: number
  approximate: boolean
  note: string
}

/** 在线用户条目（管理员在线名单，GET /admin/monitor/online-users） */
export interface MonitorOnlineUserVO {
  id: number
  username: string
  /** 真实姓名（管理员可见；未设置时为 null） */
  realname: string | null
  /** 最近活跃时间（ISO-8601） */
  lastActiveAt: string | null
}

// ---------------------------------------------------------------------------
// 审计告警（阶段100，/api/admin/audit-alerts）
// ---------------------------------------------------------------------------

/** 审计告警行（AuditAlertVO） */
export interface AuditAlertVO {
  id: number
  /** 规则标识 */
  rule: string
  /** 规则中文名 */
  ruleLabel: string
  actorId: number | null
  actorName: string | null
  /** 命中次数 */
  alarmCount: number | null
  /** 阈值 */
  threshold: number | null
  windowStart: string | null
  windowEnd: string | null
  /** 详情（JSON 文本） */
  detail: string | null
  acknowledged: boolean
  ackBy: number | null
  ackAt: string | null
  createdAt: string
}

/** 审计告警分页（AuditAlertPageVO） */
export interface AuditAlertPageVO {
  total: number
  page: number
  size: number
  items: AuditAlertVO[]
}

// ---------------------------------------------------------------------------
// 批量操作（阶段100，/api/admin/batch）
// ---------------------------------------------------------------------------

/** 批量操作统一结果（BatchResultVO） */
export interface BatchResultVO {
  /** 请求（去重后）的目标数 */
  requested: number
  success: number
  failed: number
  /** 成功的目标 id 列表 */
  succeededIds: number[]
  /** 失败明细 */
  failures: BatchFailureItem[]
}

/** 批量操作失败明细项（BatchItemVO） */
export interface BatchFailureItem {
  id: number
  reason: string
}

// ---------------------------------------------------------------------------
// 天梯（Elo 积分，/api/ladder）
// ---------------------------------------------------------------------------

/** 段位档（LadderTierVO） */
export interface LadderTierVO {
  name: string
  min: number
  color: string
}

/** 天梯榜行（LadderRowVO） */
export interface LadderRowVO {
  rank: number
  userId: number
  username: string
  realname: string
  rating: number
  tier: string
  tierColor: string
  contestsCount: number
  lastContestId: number | null
  lastDelta: number | null
  lastChangeAt: string | null
}

/** 天梯榜（LadderVO，分页） */
export interface LadderVO {
  total: number
  page: number
  size: number
  generatedAt: string
  tiers: LadderTierVO[]
  note: string
  rows: LadderRowVO[]
}

/** 单场涨跌明细（RatingChangeVO） */
export interface RatingChangeVO {
  contestId: number
  contestTitle: string | null
  oldRating: number
  newRating: number
  delta: number
  rank: number
  participants: number
  computedAt: string
}

/** 我的天梯（LadderMeVO） */
export interface LadderMeVO {
  userId: number
  username: string
  realname: string
  rating: number
  initialRating: number
  tier: string
  tierColor: string
  contestsCount: number
  rank: number | null
  ranked: boolean
  totalRated: number
  note: string
  changes: RatingChangeVO[]
}

/** 天梯重算结果（RecomputeResultVO） */
export interface RecomputeResultVO {
  candidateContests: number
  appliedContests: number
  skippedContests: number
  changeRows: number
  ratedUsers: number
  generatedAt: string
}

// ===========================================================================
// 训练模块（train，P1 重建）
// ===========================================================================

/** 教师个人 AI 配置（TeacherAiConfigVO） */
export interface TeacherAiConfigVO {
  name?: string | null
  baseUrl?: string | null
  model?: string | null
  enabled?: boolean
  /** 掩码后的 apiKey（如 sk-****abcd） */
  apiKeyMasked?: string
  hasApiKey?: boolean
  /** own=自己的配置 | site=被授权用站点配置 | none=未配置（rule 模式） */
  mode?: 'own' | 'site' | 'none' | 'rule'
}

/** 教师 AI 配置状态（TeacherAiStatusVO） */
export interface TeacherAiStatusVO {
  configured: boolean
  /** own | site | rule */
  mode: 'own' | 'site' | 'rule'
  siteGranted: boolean
  siteAiAvailable: boolean
}

/** 站点 AI 授权条目 / 候选（TeacherAiGrantVO） */
export interface TeacherAiGrantVO {
  userId: number
  username?: string | null
  realname?: string | null
  granted?: boolean
  grantedAt?: string | null
  grantedBy?: number | null
}

/** 管理端授权页数据（TeacherAiAdminVO） */
export interface TeacherAiAdminVO {
  grants: TeacherAiGrantVO[]
  candidates: TeacherAiGrantVO[]
}

/** 训练方向（TrainDirectionDTO） */
export interface TrainIntentAnalysisVO {
  knowledgePoints: string[]
  tagIds?: number[]
  difficultyMin?: number | null
  difficultyMax?: number | null
  summary?: string | null
}

export interface TrainDirectionDTO {
  tagIds: number[]
  difficultyMin?: number | null
  difficultyMax?: number | null
  description?: string | null
  /** P4：教师自然语言意向（意向驱动选题） */
  intent?: string | null
  /** P4：AI 对意向的解析结果（回显确认） */
  analysis?: TrainIntentAnalysisVO | null
}

/** 节点内一道题（TrainNodeProblemVO） */
export interface TrainNodeProblemVO {
  id?: number
  problemId: number
  pid?: string | null
  title?: string | null
  difficulty?: number | null
  tags?: string[]
  required?: boolean
  target?: string | null
  sortOrder?: number
  /** 学生视角：该生是否已 AC */
  solved?: boolean | null
}

/** 训练节点（TrainNodeVO） */
export interface TrainNodeVO {
  id: number
  seq: number
  title?: string | null
  target?: string | null
  unlock?: string | null
  status?: string | null
  /** 截止日期（第二期：截止日期+进度提醒） */
  deadline?: string | null
  insufficient?: boolean
  problems: TrainNodeProblemVO[]
}

/** 计划列表项（TrainPlanListItemVO） */
export interface TrainPlanListItemVO {
  id: number
  title: string
  scope: 'class' | 'student'
  clazzId?: number | null
  clazzName?: string | null
  studentId?: number | null
  studentName?: string | null
  status: 'draft' | 'active' | 'archived'
  version?: number | null
  nodeCount: number
  problemCount: number
  mode?: string | null
  /** 155：训练来源 free | teach_plan */
  source?: string | null
  /** 是否为模板 */
  isTemplate?: boolean | null
  createdAt?: string | null
  updatedAt?: string | null
  /** 最近 AI 生成任务状态（异步）：running | done | failed */
  genStatus?: string | null
  /** 最近生成任务 id（“查看生成结果”按钮） */
  genTaskId?: number | null
}

/** AI 生成任务状态（TrainGenTaskVO） */
export interface TrainGenTaskVO {
  taskId: number
  planId: number
  status: 'running' | 'done' | 'failed'
  resultMode?: string | null
  suggestions?: string[] | null
  error?: string | null
  planTitle?: string | null
  createdAt?: string | null
  updatedAt?: string | null
}

/** 计划详情（TrainPlanDetailVO） */
export interface TrainPlanDetailVO {
  id: number
  title: string
  scope: 'class' | 'student'
  clazzId?: number | null
  clazzName?: string | null
  studentId?: number | null
  studentName?: string | null
  status: 'draft' | 'active' | 'archived'
  version?: number | null
  mode?: string | null
  direction?: TrainDirectionDTO
  nodes: TrainNodeVO[]
  suggestions?: string[]
  versions?: TrainPlanVersionVO[]
  /** P4 班级面板：全班学生列表（scope=class） */
  students?: TrainStudentSummaryVO[]
  /** P4 班级面板：已单独调整人数 */
  overriddenCount?: number | null
  /** 155：训练来源 free | teach_plan */
  source?: string | null
  /** 155：来源教学阶段 id（自由模式为 null） */
  teachStageId?: number | null
  /** 155：来源教学阶段序号 */
  teachStageSeq?: number | null
  /** 是否为模板 */
  isTemplate?: boolean | null
  createdAt?: string | null
  updatedAt?: string | null
}

/** 班级面板：一行一个学生（TrainStudentSummaryVO） */
export interface TrainStudentSummaryVO {
  studentId: number
  username?: string | null
  realname?: string | null
  overridden?: boolean
  overrideNodeCount?: number
  /** 来源：class / manual / direct */
  source?: string | null
}

/** 班级进度看板（TrainClassProgressVO） */
export interface TrainClassProgressVO {
  planId: number
  planTitle: string
  clazzId?: number | null
  clazzName?: string | null
  totalLessons: number
  totalProblems: number
  avgProgress: number
  completionRate: number
  activeCount: number
  totalStudents: number
  /** 逾期学生数（第二期） */
  overdueCount?: number | null
  students: TrainClassProgressStudentRow[]
}

export interface TrainClassProgressStudentRow {
  studentId: number
  username?: string | null
  realname?: string | null
  currentSeq: number
  currentLessonTitle?: string | null
  completedLessons: number
  totalLessons: number
  acProblems: number
  totalProblems: number
  progress: number
  lastActiveAt?: string | null
  stuckDays: number
  /** normal | ahead | behind | stagnant | overdue */
  status: string
  /** 当前课次是否逾期 */
  overdue?: boolean | null
  /** 当前课次截止日期 */
  currentDeadline?: string | null
  /** 学号 */
  studentNo?: string | null
}

/** 学生详细进度统计（TrainStudentDetailProgressVO） */
export interface TrainStudentDetailProgressVO {
  planId: number
  planTitle: string
  studentId: number
  username?: string | null
  realname?: string | null
  totalSubmissions: number
  acRate: number
  totalTimeMinutes: number
  avgTimePerProblem: number
  correctRate: number
  masteredTags: number
  totalTags: number
  lessons: TrainStudentDetailLesson[]
}

export interface TrainStudentDetailLesson {
  nodeId: number
  seq: number
  title?: string | null
  status?: string | null
  problems: TrainStudentDetailProblem[]
}

export interface TrainStudentDetailProblem {
  problemId: number
  pid?: string | null
  title?: string | null
  difficulty?: number | null
  required?: boolean
  submissionCount: number
  solved: boolean
  firstAcTimeMinutes?: number | null
  wrongCount: number
  tags: string[]
  firstSubmitAt?: string | null
  lastSubmitAt?: string | null
}

/** 班级面板：某学生有效方案（TrainStudentOverrideVO） */
export interface TrainStudentOverrideVO {
  planId: number
  studentId: number
  username?: string | null
  realname?: string | null
  overridden?: boolean
  mode?: string | null
  direction?: TrainDirectionDTO
  nodes: TrainNodeVO[]
  suggestions?: string[]
}

/** 学生端节点（StudentTrainNodeVO） */
export interface StudentTrainNodeVO {
  id: number
  seq: number
  title?: string | null
  target?: string | null
  unlock?: string | null
  /** completed | in_progress | not_started | skipped */
  status?: string | null
  completed?: boolean | null
  locked?: boolean | null
  lockReason?: string | null
  problems: TrainNodeProblemVO[]
}

/** 学生端生效计划（StudentTrainPlanVO） */
export interface StudentTrainPlanVO {
  id: number
  title: string
  scope: 'class' | 'student'
  clazzId?: number | null
  clazzName?: string | null
  version?: number | null
  totalLessons?: number
  completedLessons?: number
  currentSeq?: number
  nodes: StudentTrainNodeVO[]
}

// ===========================================================================
// 训练模块 第三批（9-12）：推荐 / 知识点掌握 / 打卡 / 排行榜
// ===========================================================================

/** 9. 学习路径推荐（TrainRecommendationVO） */
export interface TrainRecommendationVO {
  /** continue_next | review_current */
  suggestion?: string | null
  suggestionText?: string | null
  weakTags: WeakKnowledgeTagVO[]
  reviewProblems: RecommendProblemVO[]
  nextLessonSeq?: number | null
  nextLessonTitle?: string | null
  currentAccuracy?: number | null
}

export interface WeakKnowledgeTagVO {
  tagId: number
  tagName: string
  masteryRate: number
  problemCount: number
  solvedCount: number
}

export interface RecommendProblemVO {
  problemId: number
  pid: string
  title: string
  difficulty?: number | null
  required?: boolean | null
  wrongCount?: number | null
}

/** 10. 课次知识点掌握（TrainNodeKnowledgeVO） */
export interface TrainNodeKnowledgeVO {
  nodeId: number
  seq?: number | null
  knowledge: KnowledgeMasteryVO[]
}

export interface KnowledgeMasteryVO {
  tagId: number
  tagName: string
  parentName?: string | null
  masteryRate: number
  problemCount: number
  solvedCount: number
  level?: number | null
}

/** 11. 打卡日历（TrainCheckinCalendarVO） */
export interface TrainCheckinCalendarVO {
  streakDays: number
  totalCheckinDays: number
  checkinDates: string[]
  last30Days: CheckinDayVO[]
}

export interface CheckinDayVO {
  date: string
  studied: boolean
  acCount: number
  submissionCount: number
}

/** 12. 排行榜（TrainLeaderboardVO） */
export interface TrainLeaderboardVO {
  items: LeaderboardItemVO[]
  myRank?: number | null
  myScore?: number | null
  totalStudents: number
}

export interface LeaderboardItemVO {
  rank: number
  studentId: number
  username?: string | null
  realname?: string | null
  avatar?: string | null
  score: number
  acCount: number
  completedLessons: number
}

// ===========================================================================
// 训练模块 P2（分析 / 待办 / 总结 / 设置 / 解锁）
// ===========================================================================

/** 训练规则参数（TrainSettingsVO） */
export interface TrainSettingsVO {
  analysisPeriodDays: number
  analysisAutoEnabled: boolean
  ruleTryThreshold: number
  ruleAttemptsAnomaly: number
  ruleProgressGap: number
  ruleDaysPerLesson: number
  // P3：阶段考试默认参数（可空以兼容旧后端）
  examAutoEnabled?: boolean
  examPeriodDays?: number
  examQuestionCount?: number
  examTotalScore?: number
  examDurationMinutes?: number
  examEasyPct?: number
  examMediumPct?: number
  examHardPct?: number
  examPickOrder?: string
}

/** 教师待办（TrainTodoVO） */
export interface TrainTodoVO {
  id: number
  planId?: number | null
  planTitle?: string | null
  studentId?: number | null
  studentName?: string | null
  type: 'swap_problem' | 'add_node' | 'skip_node' | 'exam_time' | 'watch' | string
  typeLabel?: string | null
  title?: string | null
  content?: string | null
  basis?: Record<string, unknown>
  source?: 'rule' | 'ai' | string
  status: 'pending' | 'accepted' | 'dismissed' | string
  createdAt?: string | null
  resolvedAt?: string | null
}

/** 教师总结（TrainSummaryVO） */
export interface TrainSummaryVO {
  id: number
  planId?: number | null
  planTitle?: string | null
  scope?: string | null
  clazzId?: number | null
  clazzName?: string | null
  studentId?: number | null
  studentName?: string | null
  periodDays?: number | null
  source?: 'rule' | 'ai' | string
  content?: string | null
  data?: Record<string, unknown>
  createdAt?: string | null
}

/** 分析结果（TrainAnalyzeResultVO） */
export interface TrainAnalyzeResultVO {
  runId?: number
  /** ok | ai_failed */
  status: string
  mode?: string
  periodDays?: number
  message?: string | null
  todoCount: number
  summaryCount: number
  todos: TrainTodoVO[]
  summaries: TrainSummaryVO[]
}

/** 采纳待办结果（TrainTodoAcceptResultVO） */
export interface TrainTodoAcceptResultVO {
  todoId: number
  status: string
  planId?: number | null
  version?: number | null
  effectiveFromSeq?: number | null
  message?: string | null
  applied: string[]
  skipped: string[]
}

/** 节点解锁状态（TrainNodeAccessVO） */
export interface TrainNodeAccessVO {
  nodeId: number
  planId: number
  seq?: number | null
  locked: boolean
  reason?: string | null
  status?: string | null
  completed?: boolean | null
}

/** 开始做题（TrainNodeStartVO） */
export interface TrainNodeStartVO {
  nodeId: number
  planId: number
  seq?: number | null
  title?: string | null
  unlocked: boolean
  problems: TrainNodeProblemVO[]
  message?: string | null
}

/** 放行记录（TrainNodeReleaseVO） */
export interface TrainNodeReleaseVO {
  id: number
  planId: number
  studentId: number | null
  studentUsername?: string | null
  studentRealname?: string | null
  seq: number
  releasedBy: number
  releasedByName?: string | null
  note?: string | null
  createdAt: string
  updatedAt: string
}

// ===========================================================================
// 训练模块 P3（阶段考试 / 版本回滚）
// ===========================================================================

/** 计划版本快照（TrainPlanVersionVO） */
export interface TrainPlanVersionVO {
  id: number
  version: number
  reason?: string | null
  todoId?: number | null
  createdBy?: number | null
  createdByName?: string | null
  createdAt?: string | null
  nodeCount?: number
  seqs?: number[]
}

/** 版本管理（TrainVersionManagementVO，第二期功能8） */
export interface TrainVersionManagementVO {
  planId: number
  planTitle?: string | null
  currentVersion: number
  versions: TrainPlanVersionVO[]
  boundStudentCount: number
  followingStudentCount: number
  students: TrainVersionStudentRow[]
}

export interface TrainVersionStudentRow {
  studentId: number
  username?: string | null
  realname?: string | null
  version?: number | null
  versionId?: number | null
  boundAt?: string | null
  latest?: boolean | null
}

/** 考试中的一道题（TrainExamProblemVO） */
export interface TrainExamProblemVO {
  problemId: number
  pid?: string | null
  title?: string | null
  difficulty?: number | null
  score: number
  displayOrder?: number
  tags?: string[]
  reason?: string | null
  /** 当前登录用户在该题的提交状态："AC" / 最高分数字符串 / null */
  myStatus?: string | null
}

/** 阶段考试（TrainExamVO） */
export interface TrainExamVO {
  id: number
  planId?: number | null
  planTitle?: string | null
  title?: string | null
  scope?: 'class' | 'student' | null
  clazzId?: number | null
  clazzName?: string | null
  studentId?: number | null
  studentName?: string | null
  mode?: string | null
  status?: 'draft' | 'created' | 'reviewed' | 'archived' | string
  totalScore?: number | null
  durationMinutes?: number | null
  questionCount?: number | null
  difficultyRatio?: Record<string, unknown>
  lessonSeq?: number | null
  problems?: TrainExamProblemVO[]
  weakPoints?: Record<string, unknown>
  suggestions?: string[]
  /** 题量不足时自动生成的建题 AI 提示词 */
  makerPrompt?: string | null
  contestId?: number | null
  contestKind?: string | null
  contestTitle?: string | null
  examRule?: string | null
  contestStatus?: string | null
  beginAt?: string | null
  endAt?: string | null
  review?: Record<string, unknown>
  nextPlan?: Record<string, unknown>
  nextPlanApplied?: boolean | null
  createdAt?: string | null
  updatedAt?: string | null
}

/** 生成考试草稿请求（TrainExamGenerateRequest） */
export interface TrainExamGenerateBody {
  planId?: number | null
  title?: string
  scope?: 'class' | 'student'
  clazzId?: number | null
  studentId?: number | null
  mode?: 'ai' | 'rule' | 'auto'
  questionCount?: number
  totalScore?: number
  durationMinutes?: number
  easyPct?: number
  mediumPct?: number
  hardPct?: number
  pickOrder?: 'ordered' | 'random'
  lessonSeq?: number
  autoCreate?: boolean
}

/** 考后复盘（TrainExamReviewVO） */
export interface TrainExamReviewVO {
  examId: number
  status: string
  mode?: string | null
  message?: string | null
  review?: Record<string, unknown>
  nextPlan?: Record<string, unknown>
  nextPlanApplied?: boolean | null
}

/**
 * 内容历史版本（ContentVersionVO，公告/讨论/讨论回复/题解统一）。
 *
 * 每条记录是「某次操作（edit/delete/rollback）发生**之前**」的内容快照。
 */
export interface ContentVersionVO {
  id: number
  /** announcement | discussion | discussion_reply | solution */
  contentType: string
  contentId: number
  /** 版本号（同一内容内自增，从 1 起） */
  versionNo: number
  /** 标题（回复无标题，为 null） */
  title: string | null
  /** 正文 markdown */
  content: string | null
  /** edit | delete | rollback */
  action: 'edit' | 'delete' | 'rollback' | string
  operatorId: number | null
  operatorName: string | null
  createdAt: string
}

// ---------------------------------------------------------------------------
// 敏感词过滤 + 自动禁言（/api/admin/sensitive）
// ---------------------------------------------------------------------------

/** 敏感词级别：1=提示 2=拦截 3=硬拦 */
export type SensitiveLevel = 1 | 2 | 3

/** 词条（SensitiveWordVO） */
export interface SensitiveWordVO {
  id: number
  word: string
  level: SensitiveLevel
  enabled: boolean
  category?: string | null
  remark: string | null
  createdBy: number | null
  createdAt: string
  updatedAt: string
}

/** 词库分页（SensitiveWordPageVO） */
export interface SensitiveWordPageVO {
  total: number
  page: number
  size: number
  items: SensitiveWordVO[]
}

/** 词条新增 / 编辑请求（SensitiveWordRequest） */
export interface SensitiveWordRequest {
  word: string
  level?: SensitiveLevel
  enabled?: boolean
  category?: string
  remark?: string
}

/** 批量导入请求（SensitiveImportRequest） */
export interface SensitiveImportRequest {
  words?: string[]
  rawText?: string
  level?: SensitiveLevel
  enabled?: boolean
  remark?: string
}

/** 词库规模统计（SensitiveWordStatsVO）：概览，不含词条内容 */
export interface SensitiveWordStatsVO {
  total: number
  enabled: number
  disabled: number
  level1: number
  level2: number
  level3: number
}

/** 导入结果（SensitiveImportResultVO） */
export interface SensitiveImportResultVO {
  /** merge=合并 / replace=覆盖（CSV 文件导入时返回） */
  mode?: string
  inserted: number
  /** 更新条数（merge 模式：同词同级别更新 enabled/remark） */
  updated?: number
  /** 覆盖模式清除的旧词条数 */
  removed?: number
  skipped: number
  total: number
  skippedWords: string[]
  /** 解析 / 校验错误（行号 + 原因） */
  errors?: string[]
}

/** 命中日志行（SensitiveHitLogVO） */
export interface SensitiveHitLogVO {
  id: number
  userId: number | null
  username: string | null
  word: string | null
  level: number | null
  scope: string | null
  contentExcerpt: string | null
  action: 'block' | 'replace' | 'hint' | string
  /** 命中来源：text=正文 / image=图片 OCR */
  source?: string | null
  muteId: number | null
  createdAt: string
}

/** 命中日志分页（SensitiveHitPageVO） */
export interface SensitiveHitPageVO {
  total: number
  page: number
  size: number
  items: SensitiveHitLogVO[]
}

/** 豁免词行（SensitiveAllowWordVO） */
export interface SensitiveAllowWordVO {
  id: number
  word: string
  remark: string | null
  createdBy: number | null
  createdAt: string
}

/** 豁免词分页（SensitiveAllowWordPageVO） */
export interface SensitiveAllowWordPageVO {
  total: number
  page: number
  size: number
  items: SensitiveAllowWordVO[]
}

/** 策略配置（GET /api/admin/sensitive/settings） */
export interface SensitiveSettingsVO {
  'sensitive.enabled': string
  'sensitive.action': string
  'sensitive.muteDuration': string
  'sensitive.muteThreshold': string
  'sensitive.muteScope': string
  'sensitive.normalize': string
  'sensitive.muteWindowMinutes': string
  'sensitive.autoMute': string
  'sensitive.exemptStaff': string
}

/** 限流配置（GET /api/admin/rate/settings）。键为 rate.* 点分字符串，值统一为字符串。 */
export interface RateLimitSettingsVO {
  'rate.enabled': string
  'rate.exemptStaff': string
  'rate.onSensitive.enabled': string
  'rate.onSensitive.durationMinutes': string
  'rate.onSensitive.scopes': string
  'rate.post.enabled': string
  'rate.post.windowSeconds': string
  'rate.post.max': string
  'rate.pm.enabled': string
  'rate.pm.windowSeconds': string
  'rate.pm.max': string
  'rate.record.enabled': string
  'rate.record.windowSeconds': string
  'rate.record.max': string
  'rate.upload.enabled': string
  'rate.upload.windowSeconds': string
  'rate.upload.max': string
}

/** 限流运行态统计（GET /api/admin/rate/stats） */
export interface RateLimitStatsVO {
  sensitiveLimitedUsers: number
  windowKeys: number
  running: boolean
}

/** 图片审核配置（GET /api/admin/sensitive/ocr/settings）；apiKey 为打码值 */
export interface OcrSettingsVO {
  'sensitive.ocr.enabled': string
  'sensitive.ocr.provider': string
  'sensitive.ocr.baseUrl': string
  'sensitive.ocr.model': string
  'sensitive.ocr.apiKey': string
  'sensitive.ocr.timeoutMs': string
  'sensitive.ocr.prompt': string
}

/** 图片审核「测试连接」结果（POST /api/admin/sensitive/ocr/test） */
export interface OcrTestResultVO {
  ok: boolean
  elapsedMs: number
  model: string
  message: string
}

/** 统计（SensitiveStatsVO） */
export interface SensitiveStatsVO {
  days: number
  totalHits: number
  topWords: { word: string; count: number }[]
  topUsers: { userId: number | null; username: string | null; count: number }[]
  daily: { day: string; count: number }[]
  levels: { level: number | null; count: number }[]
}

/** 敏感词改动留档行（SensitiveWordLogVO） */
export interface SensitiveWordLogVO {
  id: number
  action: 'create' | 'update' | 'delete' | 'import' | string
  word: string | null
  level: number | null
  beforeValue: string | null
  afterValue: string | null
  remark: string | null
  operatorId: number | null
  operatorName: string | null
  createdAt: string
}

/** 敏感词改动留档分页（SensitiveWordLogPageVO） */
export interface SensitiveWordLogPageVO {
  total: number
  page: number
  size: number
  items: SensitiveWordLogVO[]
}

// ---------------------------------------------------------------------------
// OJ 积分（综合排行，144）
// ---------------------------------------------------------------------------

/** 积分榜行（OjRatingEntryVO） */
export interface OjRatingEntryVO {
  rank: number
  userId: number
  username: string
  realname: string | null
  /** OJ 积分展示值（= 曲线映射到 0~1000） */
  value: number
  /** 窗口内去重题目数 */
  windowProblemCount: number
  /** 分档颜色键（red/orange/yellow/green/cyan/blue/purple/black） */
  tier?: string | null
  /** 百分位排名（0~100，越小越靠前） */
  percentile?: number | null
  /** 是否被标记为 AI 作弊者（用户名显示灰色） */
  flaggedCheater?: boolean
}

/** 单难度构成明细（DifficultyDetailVO） */
export interface OjRatingDifficultyVO {
  /** 难度（0~10；null = 未评定） */
  difficulty: number | null
  count: number
  weight: number
  threshold: number
  score: number
}

/** 单用户 OJ 积分构成明细（OjRatingDetailVO） */
export interface OjRatingDetailVO {
  userId: number
  username: string | null
  realname: string | null
  enabled: boolean
  totalScore: number
  displayValue: number
  /** 分档颜色键（red/orange/yellow/green/cyan/blue/purple/black） */
  tier?: string | null
  /** 百分位排名（0~100，越小越靠前） */
  percentile?: number | null
  problemScore: number
  contestScore: number
  behaviorScore: number
  violationScore: number
  windowProblemCount: number
  activeDays: number
  contestRating: number | null
  windowDays: number
  computedAt: string | null
  difficulties: OjRatingDifficultyVO[]
  note: string
}

/** 全量重算结果（OjRatingRecomputeVO） */
export interface OjRatingRecomputeVO {
  users: number
  windowDays: number
  computedAt: string
  elapsedMs: number
}

// ===========================================================================
// 教学计划（155 Slice1）
// ===========================================================================

/** 教学计划阶段（TeachPlanStageVO） */
export interface TeachPlanStageVO {
  id: number
  seq: number
  title: string
  objective?: string | null
  tagIds: number[]
  tagNames: string[]
  difficultyMin?: number | null
  difficultyMax?: number | null
  lessonCount?: number | null
  problemsPerLesson?: number | null
  passRule?: string | null
}

/** 教学计划（列表 / 详情，TeachPlanVO） */
export interface TeachPlanVO {
  id: number
  title: string
  gradeId?: number | null
  gradeName?: string | null
  term?: string | null
  description?: string | null
  ownerId: number
  ownerName?: string | null
  scope: 'site' | 'teacher'
  editable?: boolean
  stageCount: number
  stages: TeachPlanStageVO[]
  createdAt?: string | null
  updatedAt?: string | null
}

/** 阶段（整表提交单条，TeachPlanStageItemDTO） */
export interface TeachPlanStageItemDTO {
  id?: number | null
  seq?: number | null
  title: string
  objective?: string | null
  tagIds?: number[]
  difficultyMin?: number | null
  difficultyMax?: number | null
  lessonCount?: number | null
  problemsPerLesson?: number | null
  passRule?: string | null
}

/** 导入解析单行（TeachPlanImportRowVO） */
export interface TeachPlanImportRowVO {
  line: number
  seq?: number | null
  title?: string | null
  objective?: string | null
  tagNames: string[]
  tagIds: number[]
  tagUnmatched: string[]
  difficultyMin?: number | null
  difficultyMax?: number | null
  lessonCount?: number | null
  problemsPerLesson?: number | null
  error?: string | null
  warning?: string | null
}

/** 导入结果（TeachPlanImportResultVO） */
export interface TeachPlanImportResultVO {
  dryRun: boolean
  created: boolean
  planId?: number | null
  planTitle?: string | null
  totalRows: number
  validRows: number
  errorRows: number
  stages: TeachPlanImportRowVO[]
  errors: string[]
  warnings: string[]
}

/** 班级某阶段状态（ClazzTeachPlanStageVO） */
export interface ClazzTeachPlanStageVO {
  seq: number
  title: string
  objective?: string | null
  status: string
  trainPlanId?: number | null
  current?: boolean
}

/** 班级挂载的教学计划（ClazzTeachPlanVO） */
export interface ClazzTeachPlanVO {
  clazzId: number
  clazzName?: string | null
  teachPlanId?: number | null
  teachPlanTitle?: string | null
  teachPlanTerm?: string | null
  currentStageSeq?: number | null
  stageCount?: number | null
  stages: ClazzTeachPlanStageVO[]
}

// ---------------------------------------------------------------------------
// 教学计划 Slice2：阶段达标判定 + 推进（156）
// ---------------------------------------------------------------------------

/** 阶段达标判定中「还差的题」（StageMissingProblemVO） */
export interface StageMissingProblemVO {
  problemId: number
  pid?: string | null
  title?: string | null
}

/** 阶段达标判定 · 单个学生（StageProgressStudentVO） */
export interface StageProgressStudentVO {
  userId: number
  username: string
  requiredCount: number
  solvedCount: number
  ratio: number
  passed: boolean
  /** 是否明显掉队（未达标且通过率低于掉队阈值，157 Slice3）。 */
  lagging?: boolean | null
  missing: StageMissingProblemVO[]
}

/** 阶段达标判定 · 班级汇总（StagePassSummaryVO） */
export interface StagePassSummaryVO {
  type: string
  threshold?: number | null
  minStudents?: number | null
  totalStudents?: number | null
  passedCount?: number | null
  /** 未达标人数（157 Slice3）。 */
  notPassedCount?: number | null
  /** 明显掉队人数（157 Slice3）。 */
  laggingCount?: number | null
  /** 掉队判定阈值 = 达标阈值 × 0.5（157 Slice3）。 */
  lagThreshold?: number | null
  canAdvance?: boolean | null
  judged?: boolean | null
  message?: string | null
}

/** 阶段进度总览 · 单个阶段（StageProgressVO） */
export interface StageProgressVO {
  seq: number
  title: string
  objective?: string | null
  status: string
  current?: boolean | null
  trainPlanId?: number | null
  trainPlanTitle?: string | null
  passRule?: string | null
  summary?: StagePassSummaryVO | null
  students: StageProgressStudentVO[]
}

/** 班级教学计划进度总览（ClazzTeachPlanProgressVO） */
export interface ClazzTeachPlanProgressVO {
  clazzId: number
  clazzName?: string | null
  bound?: boolean | null
  teachPlanId?: number | null
  teachPlanTitle?: string | null
  teachPlanTerm?: string | null
  currentStageSeq?: number | null
  stageCount?: number | null
  totalStudents?: number | null
  stages: StageProgressVO[]
}

/** 阶段推进 / 生成下一阶段训练 请求体（StageAdvanceRequest） */
export interface StageAdvanceRequest {
  generateNext?: boolean
  mode?: string
  title?: string
  lessonCount?: number
  problemsPerLesson?: number
}

/** 阶段推进 / 生成下一阶段训练 结果（StageAdvanceResultVO） */
export interface StageAdvanceResultVO {
  clazzId: number
  advancedSeq?: number | null
  currentStageSeq?: number | null
  passedAt?: string | null
  nextTrainPlanId?: number | null
  nextTrainPlanTitle?: string | null
  nextGenerated?: boolean | null
  generatedStageSeq?: number | null
  message?: string | null
}

// ---------------------------------------------------------------------------
// 教学计划 Slice3：掉队预警 + 多班对比 + 复制/导出（157）
// ---------------------------------------------------------------------------

/** 多班对比 · 某班级某阶段状态（ClazzPlanComparisonStageVO） */
export interface ClazzPlanComparisonStageVO {
  seq: number
  title: string
  status: string
  trainPlanId?: number | null
  trainPlanTitle?: string | null
}

/** 多班对比 · 单个班级（ClazzComparisonRowVO） */
export interface ClazzComparisonRowVO {
  clazzId: number
  clazzName: string
  ownerName?: string | null
  totalStudents?: number | null
  currentStageSeq?: number | null
  passedStageCount?: number | null
  progressPercent?: number | null
  boundAt?: string | null
  statuses: ClazzPlanComparisonStageVO[]
}

/** 多班对比 · 结果（ClazzPlanComparisonVO） */
export interface ClazzPlanComparisonVO {
  teachPlanId: number
  teachPlanTitle?: string | null
  teachPlanTerm?: string | null
  stageCount: number
  clazzCount: number
  stages: { seq: number; title: string }[]
  classes: ClazzComparisonRowVO[]
}

// ---------------------------------------------------------------------------
// 云剪贴板（157，仿洛谷 Luogu Paste）
// ---------------------------------------------------------------------------

/** 云剪贴板列表行（PasteListItemVO） */
export interface PasteListItemVO {
  shortId: string
  title: string | null
  visibility: 'private' | 'public'
  createdAt: string
  updatedAt: string
  /** 相对站点根：/paste/{shortId} */
  url: string
}

/** 云剪贴板分页（PastePageVO） */
export interface PastePageVO {
  total: number
  page: number
  size: number
  items: PasteListItemVO[]
}

/** 云剪贴板单条（PasteVO） */
export interface PasteVO {
  shortId: string
  title: string | null
  content: string
  visibility: 'private' | 'public'
  createdAt: string
  updatedAt: string
  /** 当前查看者是否为作者本人 */
  owner: boolean
  ownerName: string | null
}

/** 新建返回（PasteCreatedVO） */
export interface PasteCreatedVO {
  shortId: string
  url: string
}

/** 云剪贴板后台列表行（AdminPasteListItemVO，157） */
export interface AdminPasteListItemVO {
  id: number
  shortId: string
  title: string | null
  authorId: number | null
  authorName: string | null
  visibility: 'private' | 'public'
  /** 内容字节数（UTF-8） */
  contentBytes: number
  createdAt: string
  updatedAt: string
  /** 相对站点根：/paste/{shortId} */
  url: string
}

/** 云剪贴板后台分页（AdminPastePageVO，157） */
export interface AdminPastePageVO {
  total: number
  page: number
  size: number
  items: AdminPasteListItemVO[]
}

/** 云剪贴板后台统计概览（AdminPasteStatsVO，157） */
export interface AdminPasteStatsVO {
  total: number
  publicCount: number
  privateCount: number
  /** 今日新增 */
  todayCount: number
  /** 总占用字节数 */
  totalBytes: number
}

/** 云剪贴板后台详情（AdminPasteDetailVO，157） */
export interface AdminPasteDetailVO {
  id: number
  shortId: string
  title: string | null
  content: string
  ownerId: number | null
  ownerName: string | null
  visibility: 'private' | 'public'
  contentBytes: number
  createdAt: string
  updatedAt: string
  url: string
}

/** 云剪贴板后台编辑请求（AdminPasteUpdateRequest，157） */
export interface AdminPasteUpdateRequest {
  title?: string | null
  content: string
  visibility: 'private' | 'public'
}

/** 云剪贴板后台批量删除请求（AdminPasteBatchDeleteRequest，157） */
export interface AdminPasteBatchDeleteRequest {
  ids: number[]
}

// ---------------------------------------------------------------------------
// AI 造题卡片（172）
// ---------------------------------------------------------------------------

/** AI 造题任务（AiMakerTaskVO） */
export interface AiMakerTaskVO {
  id: number
  userId: number
  username: string | null
  prompt: string
  /** queued（排队中）| running（进行中）| done（完成）| failed（失败） */
  status: 'queued' | 'running' | 'done' | 'failed'
  result: string | null
  problemId: number | null
  problemPid: string | null
  error: string | null
  createdAt: string
  updatedAt: string
}

/** AI 造题任务分页（AiMakerTaskPageVO）；items 倒序 */
export interface AiMakerTaskPageVO {
  total: number
  page: number
  size: number
  items: AiMakerTaskVO[]
}

// ---------------------------------------------------------------------------
// AI 造题 · 对话式（173）
// ---------------------------------------------------------------------------

/** AI 造题会话消息（AiMakerMessageVO） */
export interface AiMakerMessageVO {
  id: number
  /** user（老师）| assistant（造题 AI）| system（系统事件） */
  role: 'user' | 'assistant' | 'system'
  content: string
  /** 附件文件 id 列表（仅对话参考，不入题库） */
  attachmentIds: number[]
  createdAt: string
}

/** AI 造题会话（AiMakerSessionVO） */
export interface AiMakerSessionVO {
  id: number
  userId: number
  username: string | null
  title: string | null
  /** active（进行中）| closed（已结束） */
  status: 'active' | 'closed'
  problemId: number | null
  problemPid: string | null
  /** AI 是否正在处理中（最后一条是用户发的、会话未关闭） */
  pendingReply?: boolean
  createdAt: string
  updatedAt: string
}

/** AI 造题会话分页（AiMakerSessionPageVO）；items 倒序 */
export interface AiMakerSessionPageVO {
  total: number
  page: number
  size: number
  items: AiMakerSessionVO[]
}

/** AI 造题会话详情（AiMakerSessionDetailVO）；messages 正序 */
export interface AiMakerSessionDetailVO {
  session: AiMakerSessionVO
  messages: AiMakerMessageVO[]
}

// ---------------------------------------------------------------------------
// 防AI作弊（蜜罐变量检测）
// ---------------------------------------------------------------------------

/** AI 作弊违规记录（AntiAiViolationVO） */
export interface AntiAiViolationVO {
  id: number
  userId: number
  username?: string | null
  realname?: string | null
  recordId?: number | null
  problemId?: number | null
  problemPid?: string | null
  problemTitle?: string | null
  contestId?: number | null
  contestTitle?: string | null
  matchedVar: string
  codeSnippet?: string | null
  actionTaken?: string | null
  createdAt: string
  /** 来源：auto（自动检测）/ manual（手动标记） */
  source?: string | null
  /** 手动标记原因 */
  manualReason?: string | null
  /** 是否已撤销 */
  revoked?: boolean
  /** 撤销时间 */
  revokedAt?: string | null
  /** 撤销人 user_id */
  revokedBy?: number | null
  /** 撤销人用户名 */
  revokedByUsername?: string | null
  /** 撤销原因 */
  revokeReason?: string | null
}

/** AI 作弊违规记录分页（AntiAiViolationPageVO） */
export interface AntiAiViolationPageVO {
  total: number
  page: number
  size: number
  items: AntiAiViolationVO[]
}

// ---------------------------------------------------------------------------
// 题目反向引用 GET /api/admin/problems/{id}/references（信息架构重构 B 批，只读）
// ---------------------------------------------------------------------------

/** 题目反向引用：比赛 / 作业项 */
export interface ProblemContestRefVO {
  id: number
  title: string
}

/** 题目反向引用：训练题单项 */
export interface ProblemTrainingRefVO {
  id: number
  title: string
}

/** 题目反向引用：训练计划节点项 */
export interface ProblemTrainNodeRefVO {
  nodeId: number
  nodeTitle: string
  planId: number | null
  planTitle: string | null
}

/** 题目反向引用聚合 VO */
export interface ProblemReferenceVO {
  contests: ProblemContestRefVO[]
  trainings: ProblemTrainingRefVO[]
  trainNodes: ProblemTrainNodeRefVO[]
}

// ---------------------------------------------------------------------------
// 单用户违规当前扣分 GET /api/admin/rating/users/{userId}/violations（B 批，只读）
// ---------------------------------------------------------------------------

/** 单条违规事件的当前扣分（system.setting 可见） */
export interface UserViolationItemVO {
  /** sensitiveText / sensitiveImage / mute / report */
  type: 'sensitiveText' | 'sensitiveImage' | 'mute' | 'report'
  reason: string
  triggerLocation?: string
  eventTime: string
  originalPenalty: number
  currentPenalty: number
}

/** 单用户违规当前扣分聚合 VO */
export interface UserViolationVO {
  userId: number
  items: UserViolationItemVO[]
  totalCurrentPenalty: number
}
