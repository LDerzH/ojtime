/**
 * 全站功能总览数据（结构化）。
 * 管理后台「功能总览」页渲染此数据；与《功能总览.md》文档同步维护。
 *
 * 结构：modules[] → features[] → 每个功能有名称、用途、面向角色、前端入口、后端接口、相关表/设置。
 */

export interface FeatureItem {
  name: string
  desc: string
  roles: string
  frontend?: string
  backend?: string
  related?: string
}

export interface FeatureModule {
  id: string
  name: string
  features: FeatureItem[]
}

export const featureModules: FeatureModule[] = [
  {
    id: 'auth',
    name: '用户与认证',
    features: [
      { name: '用户注册', desc: '邮箱+密码注册账号', roles: '游客', frontend: '/login', backend: 'POST /api/auth/register', related: 'users' },
      { name: '用户登录', desc: '邮箱/用户名+密码登录', roles: '游客', frontend: '/login', backend: 'POST /api/auth/login', related: 'users' },
      { name: '退出登录', desc: '清除登录态', roles: '已登录用户', backend: 'POST /api/auth/logout' },
      { name: '切换身份（伪装登录）', desc: '管理员切换到任意用户视角', roles: '管理员', backend: 'POST /api/auth/impersonate' },
      { name: '当前用户信息', desc: '前端拉取登录态与权限', roles: '已登录用户', backend: 'GET /api/auth/me', related: 'users, user_role' },
      { name: '修改密码', desc: '登录态下改密码', roles: '已登录用户', frontend: '设置页', backend: 'POST /api/auth/change-password', related: 'users' },
      { name: '忘记密码/重置密码', desc: '邮件链接重置密码', roles: '游客', frontend: '/reset-password', backend: 'POST /api/auth/forgot-password, POST /api/auth/reset-password', related: 'password_reset_token' },
      { name: '修改邮箱', desc: '邮件验证改邮箱', roles: '已登录用户', frontend: '设置页', backend: 'POST /api/auth/email/change-request', related: 'email_change_token' },
      { name: '改用户名', desc: '花费哇点改名', roles: '已登录用户', frontend: '设置页', backend: 'POST /api/auth/rename', related: 'users, user.renameCoinCost' },
      { name: '修改个性签名', desc: '修改个人简介', roles: '已登录用户', frontend: '设置页', backend: 'PUT /api/auth/signature', related: 'users' },
      { name: '提交公开开关', desc: '设置提交记录是否公开', roles: '已登录用户', frontend: '设置页', backend: 'PUT /api/auth/records-public', related: 'users' },
      { name: '头像上传/删除', desc: '管理个人头像', roles: '已登录用户', frontend: '设置页', backend: 'PUT/DELETE /api/auth/me/avatar', related: 'file_object' },
      { name: '头像审核（被动制）', desc: '上传即展示不拦截；管理员事后主动检查，不合格下架即不再显示，误判可恢复；用户重新上传自动清除下架标记', roles: '管理员', frontend: '管理后台 → 头像审核', backend: 'GET /api/admin/avatars、POST /api/admin/avatars/:userId/reject、/restore', related: 'users.avatar_rejected_at' },
      { name: '刷屏限流', desc: '同人+同接收对象+时间窗口内条数超阀值+重复占比超阀值才判刷屏（不看内容语义）；首次仅拒发，累计多次才禁言；阈值/窗口/禁言时长/豁免全部后台可配', roles: '全站', frontend: '管理后台 → 敏感词管理 → 策略', backend: 'SpamGuardFacade（私信/讨论回复/题解回复）', related: 'spam.* 配置项' },
      { name: '云端文本审核（预留）', desc: '阿里云内容安全 2.0 TextModeration，第二层兜底；只对指定场景调用（默认公开讨论），命中只记日志不删除；每日调用上限护栏', roles: '管理员', frontend: '管理后台 → 敏感词管理 → 策略', backend: 'AliyunTextAuditClient / CloudAuditGuard', related: 'cloud.audit.* 配置项' },
      { name: '个人主页', desc: '查看用户资料与提交记录', roles: '已登录用户', frontend: '/user/:id', backend: 'GET /api/users/:id/profile, GET /api/users/:id/records', related: 'users, record' },
      { name: '用户搜索', desc: '搜索用户（用于私信等）', roles: '已登录用户', backend: 'GET /api/users/search', related: 'users' },
      { name: '教职工列表', desc: '查看教师/管理员列表', roles: '已登录用户', backend: 'GET /api/users/staff', related: 'users' },
    ],
  },
  {
    id: 'problem',
    name: '题库与题目',
    features: [
      { name: '题库列表', desc: '按标签/难度筛选浏览题目（游客可见）；筛选/分页状态进入 URL，返回详情自动恢复；支持浏览器前进后退', roles: '游客/学生', frontend: '/problems', backend: 'GET /api/problems', related: 'problem, problem_tag, tag' },
      { name: '题目详情', desc: '查看题面、样例、标签（游客可见）；返回按钮优先回退到列表保留筛选状态', roles: '游客/学生', frontend: '/problems/:pid', backend: 'GET /api/problems/:pid', related: 'problem' },
      { name: '题面 Markdown 渲染', desc: '支持 LaTeX 公式（KaTeX）、代码高亮、图片尺寸/旋转、样例输入输出并排、代码块按需行号（```cpp ln 或 ln=10）；表格支持单元格纵向合并（数据单元格写 ^ 与同列上一行合并，洛谷同款）', roles: '游客/学生/教师', frontend: '题面/讨论/题解/公告', backend: '', related: '' },
      { name: '防AI作弊（蜜罐变量检测）', desc: '题面末尾埋入几乎不可见的「平台要求使用变量 X」提示（人眼几乎看不到，AI 抓取可读），提交代码时检测是否出现该变量名，命中即自动处罚：取消成绩（比赛则整场作废）→ 扣行为分 → 全站名字变灰 → 角色降为「作弊者」；每题可单独设置变量名，留空用全局默认', roles: '教师/管理员（配置）、全站自动生效', frontend: '题目编辑弹窗（防AI变量名）、管理后台→AI作弊记录', backend: 'problem.anti_ai_var；POST /api/records 内检测；GET /api/admin/anti-ai/violations', related: 'problem, anti_ai_violation, users.flagged_cheater, oj_rating.behavior_score, role' },
      { name: '在线提交代码', desc: '在题目页提交代码评测', roles: '学生', frontend: '/problems/:pid/submit', backend: 'POST /api/records', related: 'record' },
      { name: '在线运行（自测）', desc: '自定义输入样例运行代码', roles: '学生', frontend: '题目页', backend: 'POST /api/problems/:pid/run' },
      { name: '创建/编辑/删除题目', desc: '题目增删改（含题面、数据、标签）', roles: '教师/管理员', frontend: '/admin/problems', backend: 'POST/PUT/DELETE /api/problems/:id', related: 'problem' },
      { name: '题目测试数据管理', desc: 'zip 上传/在线编辑/删除测试数据文件；整包 zip 下载、单文件下载；大文件（>256KB）默认不加载内容，提示下载，避免浏览器卡死', roles: '教师/管理员', frontend: '题目编辑页·测试数据', backend: 'POST/GET /api/problems/:id/data、GET /api/problems/:id/data/download、GET /api/problems/:id/data/file、GET /api/problems/:id/data/file/download、PUT/POST/DELETE /api/problems/:id/data/file', related: 'problem_data' },
      { name: '测试点分数配置', desc: '配置各测试点分数', roles: '教师/管理员', frontend: '题目编辑页', backend: 'PUT /api/problems/:id/data/case-scores' },
      { name: '子任务配置', desc: '配置 subtask 依赖关系', roles: '教师/管理员', frontend: '题目编辑页', backend: 'PUT /api/problems/:id/data/subtasks' },
      { name: '特判程序管理', desc: '上传/获取 checker 特判程序', roles: '教师/管理员', frontend: '题目编辑页', backend: 'POST/GET /api/problems/:id/checker' },
      { name: '交互题程序', desc: '上传/获取 interactor 交互程序（进程交互题）', roles: '教师/管理员', frontend: '题目编辑页', backend: 'POST/GET /api/problems/:id/interactor' },
      { name: '函数式交互题（grader）', desc: '上传 grader 包（*_grader.cpp + 头文件），选手实现函数、与 grader 链接评测', roles: '教师/管理员', frontend: '题目编辑页', backend: 'POST/GET /api/problems/:id/grader', related: 'problem_data.spj_path' },
      { name: '评分器（scorer）', desc: '上传 scorer.cpp，对 grader 型题按外部评分器打分（支持部分分）', roles: '教师/管理员', frontend: '题目编辑页', backend: 'POST/GET /api/problems/:id/scorer', related: 'problem_data.scorer_path' },
      { name: '题目标签管理', desc: '给题目挂/卸标签', roles: '教师/管理员', frontend: '题目编辑页', backend: 'POST /api/problems/:id/tags', related: 'problem_tag' },
      { name: '题目重判', desc: '对某题目所有提交重新评测', roles: '管理员', frontend: '管理后台', backend: 'POST /api/problems/:id/rejudge', related: 'rejudge_log' },
      { name: '题目附件', desc: '上传/下载/删除题目附件', roles: '教师/管理员', frontend: '题目编辑页', backend: 'POST/GET/DELETE /api/problems/:id/attachments', related: 'problem_attachment' },
      { name: '附件在线预览', desc: 'Markdown 附件在浏览器中直接渲染（支持 LaTeX 公式 KaTeX、代码高亮），图片附件直接显示；其它类型引导下载', roles: '所有人（随题面可见性）', frontend: '/problems/:pid/attachment/:aid（题目详情页附件列表「预览」按钮）', backend: 'GET /api/problems/:id/attachments/:aid/download', related: 'problem_attachment' },
      { name: 'NOI 2025 大纲补题（批1–批10）', desc: '按 NOI 2025 大纲逐知识点补题（已入库 189 道 T0070–T0269）：批1 进制/计数原理/文件读写/位运算；批2 取整/图基础/唯一分解定理/结构体/联合体/计数排序/贪心/链表；批3 STL/二维数组/三大简单排序/质数因数/模运算/辗转相除/队列与单调队列/单链表/完全二叉树；批4 二叉搜索树/二叉树存储与遍历/哈夫曼树/邻接矩阵/邻接表；批5 差分/BFS/DFS/排列/杨辉三角/Lucas/一维线性 DP/组合数；批6 组合数精确值与组合恒等式/递归（汉诺塔、线性递推、表达式求值）/高精度加减乘与除单精度/STL 栈队列模拟/二分答案；批7 二分查找/倍增（ST表、k级祖先）/筛法（半素数、无平方因子）/Flood Fill/01背包（最大值、方案数、二维费用）/BFS（路径重建、双状态）/DFS（N皇后、树直径）/区间DP/bitset/优先队列调度。每题 20 个评测点每点 5 分，样例与测试点分离、答案互异，双标程交叉验证 + 暴力对拍 300 组，错解实测得分全部落在 15–80 区间，附题解与错解说明；批8 STL 容器与迭代器（稀疏内存模拟、动态中位数、最近邻查询）/STL map 与算法（词频榜、矩形计数、滑动窗口）/同余式（中国剩余定理、斐波那契循环节、循环小数循环节）；批9 排序（归并逆序对、有序表合并、稳定多关键字排序、快选、三路划分、基准划分、计数排序、高位分桶、二维双键排序）/单调队列（滑动窗口最小值、push-pop-查最大）/Floyd（全源最短路、传递闭包、最小环）/ST 表（区间最大、区间最值差、二维子矩阵最大）/二分图判定（唯一染色、含奇环片区点数、红蓝乘积和）；批10 二分图判定（同色点对计数、两色差绝对值之和、最大二分块）/分治（最大子段和、平面最近点对、四千位大整数乘法）/单源最短路（负权 SPFA、Dijkstra 瓶颈边、多源最短路）/矩阵与向量（矩阵乘法、矩阵乘向量、矩阵快速幂、分块矩阵乘）/基数排序（32 位 LSD、双关键字、字符串 LSD）/Trie（前缀计数、前缀关系、01-Trie 异或最大）/并查集（连通性、集合大小）。难度按题目实际难度逐题校准（非知识点名义难度）', roles: '学生/PID 编号 T 系列', frontend: '/problems?difficulty=3', backend: '', related: 'problem, problem_data, problem_attachment' },
    { name: 'CCF 官方赛题（NOIP 2026）', desc: 'NOIP 2026（2026-11-28）四道真题，官方题面 + 官方测试数据，题库编号 CCF0317–CCF0320：A 和弦(chord) 数论最小公倍数 20 点×5 分 1s/1024MB；B 勇者(brave) 模拟+数据结构 25 点×4 分 1s/1024MB；C 青鸟(bird) 计数 DP 25 点×4 分 5s/1024MB；D 拆弹(bomb) 树形 DP 25 点×4 分 4s/2048MB。题面保留官方多组数据格式（首行 c t），输出比较方式为全文比较；大样例以附件形式提供', roles: '学生/PID 编号 CCF 系列', frontend: '/problems?keyword=NOIP2026', backend: '', related: 'problem, problem_data, problem_attachment' },
      { name: '题目360档案', desc: '以人为中心的反向视角：一页聚合单题的题面身份、测试数据/判题套件配置、附件、题解审核、提交总量与最近提交、讨论；各卡片并行加载、独立容错，提交状态分布按需展开避免多余请求；反向引用（被哪些题单/比赛/训练引用）待后端接口后补齐，当前占位', roles: '教师/管理员', frontend: '/admin/problem-360/:id?pid=（题目管理「档案」按钮）', backend: '复用 GET /api/problems/:pid、/api/problems/:id/{data,checker,interactor,grader,scorer,attachments}、/api/solutions?problemId、/api/records?problemId、/api/discussions?problemId（纯前端聚合，无新接口）', related: 'problem, problem_data, problem_attachment, solution, record, discussion' },
    ],
  },
  {
    id: 'record',
    name: '提交与评测',
    features: [
      { name: '我的提交', desc: '查看自己的提交列表', roles: '学生', frontend: '/records', backend: 'GET /api/records', related: 'record' },
      { name: '提交详情', desc: '查看评测结果、测试点详情、代码', roles: '学生', frontend: '/records/:id', backend: 'GET /api/records/:id', related: 'record, record_case' },
      { name: '提交重判', desc: '单条提交重新评测', roles: '管理员', frontend: '提交详情页', backend: 'POST /api/records/:id/rejudge', related: 'rejudge_log' },
      { name: '取消/恢复评测', desc: '取消或恢复评测中的提交', roles: '教师/管理员', frontend: '提交详情页', backend: 'POST /api/records/:id/cancel, POST /api/records/:id/uncancel' },
      { name: '评测历史', desc: '查看提交的多次评测记录', roles: '教师/管理员', frontend: '提交详情页', backend: 'GET /api/records/:id/judge-history', related: 'record_judge_history' },
      { name: '重判日志', desc: '查看所有重判操作记录', roles: '管理员', frontend: '管理后台', backend: 'GET /api/admin/rejudge-logs', related: 'rejudge_log' },
      { name: '代码草稿', desc: '自动保存做题时的代码草稿', roles: '学生', frontend: '题目页（自动）', backend: 'GET/PUT /api/code-drafts/:problemId', related: 'code_draft' },
      { name: '客观题草稿', desc: '保存客观题答题草稿', roles: '学生', backend: 'GET/PUT/DELETE /api/objective-drafts/:problemId', related: 'objective_draft' },
    ],
  },
  {
    id: 'homework',
    name: '作业',
    features: [
      { name: '作业列表/详情', desc: '查看作业题目与截止时间', roles: '已登录用户', frontend: '/homework', backend: 'GET /api/homework', related: 'homework' },
      { name: '作业榜单', desc: '按得分排名（OI 口径，部分分计入）', roles: '已登录用户', frontend: '作业详情页→榜单', backend: 'GET /api/homework/:id/ranking', related: 'homework_participant' },
      { name: '作业管理', desc: '创建/编辑/删除作业，添加参与者', roles: '教师/管理员', frontend: '/admin/homework', backend: 'CRUD /api/admin/homework', related: 'homework' },
    ],
  },
  {
    id: 'contest',
    name: '比赛',
    features: [
      { name: '比赛列表', desc: '浏览所有比赛', roles: '已登录用户', frontend: '/contests', backend: 'GET /api/contests', related: 'contest' },
      { name: '比赛详情', desc: '查看比赛信息、题目列表', roles: '已登录用户', frontend: '/contests/:id', backend: 'GET /api/contests/:id', related: 'contest, contest_problem' },
      { name: '比赛报名', desc: '报名参加比赛', roles: '学生', frontend: '比赛详情页', backend: 'POST /api/contests/:id/register', related: 'contest_participant' },
      { name: '比赛榜单', desc: '实时排名（支持封榜），作业和比赛榜单可按班级及小组筛选', roles: '已登录用户', frontend: '/contests/:id/ranking', backend: 'GET /api/contests/:id/ranking', related: 'contest_participant' },
      { name: '榜单一血标识', desc: '每题首个 AC 的格子显示浅绿高亮，一目了然谁是第一个做出来的', roles: '已登录用户', frontend: '/contests/:id/ranking', backend: 'GET /api/contests/:id/ranking（RankingProblemVO.firstAcUserId）', related: 'record' },
      { name: '榜单 AI 分析', desc: '教师在比赛/作业榜单页点「AI分析」，根据学生提交代码和判题结果生成个性化分析报告（整体评价、逐题代码风格/算法思路/错误分析/改进建议、知识点掌握、教学建议）；支持按班级筛选、按学生筛选、缓存读取、强制重新生成；按榜单排名顺序展示，点行展开详情', roles: '教师/管理员', frontend: '榜单页→AI分析弹窗', backend: 'GET/POST /api/contest/:id/ai-analysis、GET /api/contest/:id/ai-analysis/:userId', related: 'contest_ai_analysis、teacher_ai_config' },
      { name: '比赛内提交', desc: '查看比赛中的提交', roles: '参赛学生', frontend: '比赛详情页', backend: 'GET /api/contests/:id/my-submissions', related: 'record' },
      { name: 'OI 盲测保护', desc: 'OI 赛制比赛进行中，从比赛进入题目详情页时标题旁不显示个人提交状态（AC/分数），避免通过状态标签推断判题结果；普通入口与已结束比赛不受影响', roles: '参赛学生', frontend: '/problems/:pid?contestId=', backend: 'GET /api/problems/:pid?contestId=', related: 'contest, record' },
      { name: '提交记录盲测屏蔽', desc: 'OI 赛制比赛进行中，提交记录列表（/records）中参赛记录的「状态」与「得分」统一显示为「未知」，任意入口（全部/按题目/按比赛）口径一致；非比赛提交与已结束比赛正常显示', roles: '参赛学生', frontend: '/records', backend: 'GET /api/records（RecordListItemVO.blind）', related: 'contest, record' },
      { name: '赛时公告', desc: '比赛中发布公告（标题/内容/是否重要）；标记为重要时向全部参赛者下发不可关闭的强制弹窗，用于规则修正等必须立即知晓的场景', roles: '教师/管理员发布，参赛者查看', frontend: '比赛详情页', backend: 'GET/POST/DELETE /api/contests/:id/announcements', related: 'contest_announcement, force_notice' },
      { name: '强制弹窗仅在比赛详情页弹出', desc: '绑定比赛 ID 的赛时公告只在对应比赛详情页弹出，不在比赛列表页、首页、榜单页或其它页面打扰；不绑定比赛的强制消息仍全局弹出', roles: '参赛学生', frontend: '/contests/:id', backend: 'GET /api/force-notices/pending（ForceNoticeVO.contestId）', related: 'force_notice, force_notice_read, contest' },
      { name: '重测记录盲测屏蔽', desc: 'OI 赛制比赛进行中，查看重测记录（历次评测存档）时状态、得分、逐点明细全部显示为「未知」；教师/管理员与已结束比赛正常可见', roles: '参赛学生', frontend: '提交结果页→重测记录', backend: 'GET /api/records/:id/judge-history（RecordJudgeHistoryVO.blind）', related: 'record_judge_history, contest' },
      { name: '题目标签盲测屏蔽', desc: 'OI 赛制比赛进行中，题目详情页不显示题目标签（标签会暴露算法考点，如「动态规划」「线段树」）；后端不下发、前端不渲染，普通入口与已结束比赛正常显示', roles: '参赛学生', frontend: '/problems/:pid?contestId=', backend: 'GET /api/problems/:pid?contestId=（tags 置空）', related: 'contest, tag' },
      { name: '赛中禁用 AI 提问', desc: 'OI 赛制比赛进行中，AI 悬浮助手气泡置灰不可开面板，点击提示「比赛进行中，AI 提问已禁用，请等待比赛结束」；防止赛中借助 AI 解题', roles: '参赛学生', frontend: '全站悬浮气泡（题目页识别比赛）', backend: '前端锁 + 后端 POST /api/ai/chat 校验（OiContestGuard）', related: 'contest, ai_conversation' },
      { name: '赛中禁止使用 AI 接口', desc: '题目属于进行中的比赛时，直接调用 POST /api/ai/chat 也返回 403，不依赖前端气泡锁定', roles: '参赛学生', frontend: '-', backend: 'POST /api/ai/chat（AiService.chat 校验）', related: 'ai_conversation, contest' },
      { name: '隐藏题严格访问控制', desc: 'is_public=false 的题目仅教师/管理员、题目创建者本人、已开赛比赛的合格参赛者可打开题面，其余用户（含游客与其他学生）一律返回 404；未开赛的比赛题目即使已报名也不可访问', roles: '教师/管理员/创建者/参赛者', frontend: '/problems/:pid', backend: 'GET /api/problems/:pid（ProblemService.canView）', related: 'problem, contest' },
      { name: '仅参赛者可在比赛中提交', desc: '题目处于进行中的比赛时，非参赛者提交返回 403「该题目正在比赛中，仅参赛选手可以提交」；参赛资格包含显式报名与比赛关联班级', roles: '参赛学生', frontend: '题目页提交', backend: 'POST /api/records（RecordService 自主识别）', related: 'record, contest, contest_participant' },
      { name: '比赛题解讨论封存', desc: '比赛未结束期间，学生与游客看不到该题的解与讨论（题目页、/solutions、/discussions 均拦截，全局列表 SQL 层排除）；教师/管理员放行', roles: '学生封存 / 教师管理员放行', frontend: '/problems/:pid、/solutions、/discussions', backend: 'GET /api/solutions、GET /api/discussions（OiContestGuard）', related: 'solution, discussion, contest' },
      { name: '比赛内哇点赛后发放', desc: '比赛内首次 AC 不实时加哇点，只在 coin_pending_award 登记；比赛结束后由定时任务统一结算发放，避免通过余额变化推断是否 AC', roles: '参赛学生', frontend: '哇点余额（赛中不变）', backend: 'CoinService.awardFirstAc + CoinSettleJob（每 5 分钟）', related: 'coin_pending_award, coin_transaction, contest' },
      { name: '创建/编辑/删除比赛', desc: '比赛增删改', roles: '教师/管理员', frontend: '/admin/contests', backend: 'POST/PUT/DELETE /api/contests/:id', related: 'contest' },
      { name: '参与者管理', desc: '添加/移除参与者、设为正式排名；报名列表合并比赛圈定班级的成员（按来源区分 报名/班级）', roles: '教师/管理员', frontend: '管理后台', backend: 'POST/GET/DELETE /api/contests/:id/participants', related: 'contest_participant, contest_clazz' },
      { name: '批量导入支持实名', desc: '按用户ID/用户名/实名三种方式匹配，重名自动跳过并返回重复列表', roles: '教师/管理员', frontend: '比赛详情页→批量添加' },
      { name: '排除用户列表', desc: '查看不计入排名的用户', roles: '教师/管理员', frontend: '管理后台', backend: 'GET /api/contests/:id/excluded-users', related: 'contest_excluded_user' },
      { name: '比赛重判', desc: '对整场比赛重新评测', roles: '管理员', frontend: '管理后台', backend: 'POST /api/contests/:id/rejudge' },
      { name: '比赛横幅轮播', desc: '比赛列表页顶部与首页轮播展示未开始/进行中的比赛横幅，支持自定义图片，无图自动生成默认样式（深色渐变+大标题+状态标签）', roles: '所有人', frontend: '/contests、首页', backend: 'GET /api/contests/banner-list；编辑比赛 PUT /api/contests/:id（bannerUrl）', related: 'contest' },
      { name: '结束后允许补交', desc: '比赛结束后仍可提交（仅已报名/参赛班成员），补交成绩不计入比赛成绩，榜单显示为「赛内分/赛后分」；可在编辑比赛里关闭该开关恢复「结束后拒绝提交」', roles: '教师/管理员', frontend: '比赛详情页 + 榜单', backend: 'contest.allow_late_submit（PUT /api/contests/:id）', related: 'contest, record' },
    ],
  },
  {
    id: 'train',
    name: '训练计划（AI 个性化）· 已下线',
    // 2026-11-11 软下线：旧训练系统被「个性化学习规划」替代。前端入口/路由已摘除，
    // 后端 /api/train/**、/api/teacher-ai-config/**、/api/admin/teacher-ai/** 由
    // LegacyTrainInterceptor 统一返回 HTTP 410；代码与数据表均保留，
    // 配置 ojtime.legacy-train.enabled=true 可一键恢复。下列条目仅作历史归档。
    features: [
      { name: '【已下线】旧训练系统全部功能', desc: '含训练计划 CRUD、AI 生成、我的训练、阶段考试、训练待办/总结、教师 AI 配置与授权等；2026-11-11 起入口摘除、接口返回 410，由「个性化学习规划」承接', roles: '—', frontend: '入口已摘除（视图文件保留）', backend: '/api/train/**、/api/teacher-ai-config/**、/api/admin/teacher-ai/** → 410', related: 'train_*、teacher_ai_config、teacher_ai_grant（表保留）' },
    ],
  },
  {
    id: 'teachplan',
    name: '教学计划 · 已下线',
    // 2026-11-11 软下线：与旧训练系统同期停用，班级管理页入口已摘除；
    // 后端 /api/teach-plans/**、/api/clazz/*/teach-plan/** 由 LegacyTrainInterceptor 统一返回 410。
    features: [
      { name: '【已下线】教学计划全部功能', desc: '含教学计划模板、阶段编排、班级教学计划与进度看板等；2026-11-11 起入口摘除、接口返回 410', roles: '—', frontend: '入口已摘除（视图文件保留）', backend: '/api/teach-plans/**、/api/clazz/*/teach-plan/** → 410', related: 'teach_plan、teach_plan_stage、clazz_teach_plan（表保留）' },
    ],
  },
  {
    id: 'journey',
    name: '个人训练 · 内测中（入口已隐藏）',
    // 2026-11-19 上线当天按站主要求隐藏：前端导航与 /journey 路由已注释，
    // 后端 /api/journey/** 由 ojtime.journey.enabled 开关控制（默认 false → 410）。
    // 开放步骤：①application.yml 里 OJTIME_JOURNEY_ENABLED=true（或改默认值）
    //          ②恢复 AppHeader 导航项与 router 里的 journey 路由 ③重新构建前后端。
    features: [
      { name: '安排摸底', desc: '教师选班级与一名学生，规定摸底范围与限时时长；先由 AI 拟公共题，也可手动从题库选题、单独换题，发布成功即起算时长', roles: '教师/管理员（比赛创建与参与者管理权限）', frontend: '/journey（安排摸底）', backend: 'POST /api/journey/assignments', related: 'contest, contest_problem, journey_assignment' },
      { name: '学生摸底作业', desc: '每位学生拿到作业单中独立的限时私有作业，用原比赛页面提交；可提前交卷或等截止。同一批摸底共用题单，服务端按学生分别建作业，便于单人换题与单独交卷，不计入天梯', roles: '学生', frontend: '/journey → 进入作业', backend: 'GET /api/journey/assignments/mine', related: 'contest.journey_student_id, journey_assignment' },
      { name: '摸底结果与 AI 草案', desc: '教师查看交卷时的尝试与通过情况、交卷后通过及查看题解记录；生成 AI 学习路线草案后可改目标、依据、阶段顺序、配套题与讲解材料，确认并发布后学生才可见', roles: '教师/管理员', frontend: '/journey（已结束的摸底 → 生成草案）', backend: 'GET /api/journey/assignments/:id, POST /api/journey/assignments/:id/draft, POST /api/journey/assignments/:id/publish', related: 'journey_assignment, journey_stage, journey_item' },
      { name: '阶段推进与解锁', desc: '学生按当前阶段做题，建议顺序可跳过，普通题库中提交同一道题也计入；阶段内所有必做练习通过后下一阶段自动开放。阶段开始时间取首次发布时间或前一阶段最后一道必做题的有效通过时间', roles: '学生', frontend: '/journey（作业详情）', backend: 'GET /api/journey/assignments/:id/progress', related: 'journey_windows() 函数, journey_stage, journey_item' },
      { name: '题解查看与求助留痕', desc: '查看站内题解详情自动记录，学生也可主动登记其他帮助；教师在同一记录详情中查看各题状态', roles: '学生/教师', frontend: '/journey（题目状态）', backend: 'POST /api/journey/items/:id/help', related: 'journey_review_view, journey_item.help_seen_at' },
    ],
  },
  {
    id: 'training',
    name: '题单',
    features: [
      { name: '题单列表/详情', desc: '浏览题单与题目完成情况', roles: '已登录用户', frontend: '/training', backend: 'GET /api/training, GET /api/training/:id', related: 'training, training_problem' },
      { name: '创建/编辑/删除题单', desc: '题单增删改', roles: '教师/管理员', frontend: '/admin/training', backend: 'POST/PUT/DELETE /api/training/:id', related: 'training, training_problem' },
    ],
  },
  {
    id: 'tag',
    name: '标签与标签库',
    features: [
      { name: '标签库浏览', desc: '按分类浏览所有标签', roles: '已登录用户', frontend: '题库页侧边', backend: 'GET /api/tag-library', related: 'tag, tag_alias' },
      { name: '标签管理（增删改）', desc: '管理标签与分类', roles: '管理员', frontend: '/admin/tags', backend: 'CRUD /api/admin/tags', related: 'tag' },
      { name: '标签别名', desc: '管理标签别名', roles: '管理员', frontend: '标签管理页', backend: 'POST/DELETE /api/admin/tags/:id/aliases', related: 'tag_alias' },
      { name: '标签导入导出', desc: '批量导入导出标签', roles: '管理员', frontend: '标签管理页', backend: 'GET/POST /api/admin/tags/{export,import}', related: 'tag' },
      { name: '标签挂题', desc: '给题目挂/卸标签', roles: '管理员', frontend: '标签管理页', backend: 'POST/DELETE /api/admin/tags/problems/:pid/tags', related: 'problem_tag' },
    ],
  },
  {
    id: 'knowledge',
    name: '知识点图谱与数据健康',
    features: [
      { name: '知识点树（公开）', desc: '浏览知识点树状结构', roles: '已登录用户', backend: 'GET /api/knowledge-tree', related: 'tag' },
      { name: '知识点管理', desc: '管理知识点树与前置依赖', roles: '管理员', backend: 'CRUD /api/admin/knowledge', related: 'tag, knowledge_prerequisite' },
      { name: '数据健康总览', desc: '题库数据质量总览', roles: '管理员', frontend: '/admin/data-health', backend: 'GET /api/admin/data-quality/overview' },
      { name: '难度分布/重定级', desc: '难度统计与批量调整', roles: '管理员', frontend: '数据健康页', backend: 'GET/POST /api/admin/data-quality/{difficulty-distribution,relevel}', related: 'problem' },
    ],
  },
  {
    id: 'discussion',
    name: '讨论区',
    features: [
      { name: '讨论列表/详情', desc: '浏览讨论帖与回复', roles: '已登录用户', frontend: '/discussions', backend: 'GET /api/discussions', related: 'discussion, discussion_reply' },
      { name: '首页讨论区时间序展示', desc: '首页讨论区严格按发帖时间倒序，置顶帖不额外插队（pinnedFirst=false）；完整讨论区列表页仍保持置顶帖固定在前（默认 pinnedFirst=true），同一接口参数控制两种口径', roles: '已登录用户', frontend: '首页 Dashboard 讨论区卡片、/discussions', backend: 'GET /api/discussions?pinnedFirst=', related: 'discussion.pinned, discussion.created_at' },
      { name: '正文附件弹窗预览', desc: '帖子/回复正文里的站内附件链接（/api/files/xxx，如截图）点击后在弹窗内预览（图片、pdf、office、代码等），不再整页跳走', roles: '所有人', frontend: 'MarkdownView（讨论/题解/公告等全部正文）', backend: 'GET /api/files/:id', related: 'file_object' },
      { name: 'Markdown 与 LaTeX 渲染', desc: '全站正文统一渲染：Markdown 排版、LaTeX 公式（KaTeX，支持紧贴中文的 $ 公式）、代码高亮（按需注册 11 种语言）、样例输入输出块自动加标题并左右并排、图片尺寸与旋转扩展', roles: '所有人', frontend: 'MarkdownView.vue（题面/讨论/题解/公告/私信等）', backend: '', related: '' },
      { name: '代码块按需显示行号（2026-11-11）', desc: '围栏语言后加 showLineNumbers 或简写 ln 即显示行号，ln=10 可指定起始行号；行号不可选中，复制代码不带行号；编辑器预览与发布页表现一致；不写参数则保持原样', roles: '所有人', frontend: 'MarkdownView.vue + MarkdownEditor.vue（共用 utils/codeLineNumbers.ts）', backend: '', related: '' },
      { name: '发布/编辑/删除讨论', desc: '帖子增删改', roles: '作者/管理员', frontend: '讨论列表页', backend: 'POST/PUT/DELETE /api/discussions/:id', related: 'discussion' },
      { name: '回复管理', desc: '回复的增删改', roles: '作者/管理员', frontend: '讨论详情页', backend: 'POST/PUT/DELETE /api/discussions/:id/replies', related: 'discussion_reply' },
      { name: '回复分页', desc: '讨论帖回复按根回复分页（默认每页 20 条，楼中楼跟随父回复不拆分），前端底部分页控件', roles: '已登录用户', frontend: '讨论详情页', backend: 'GET /api/discussions/:id?page=&size=', related: 'discussion_reply' },
      { name: '帖子审核/下沉', desc: '版主审核操作', roles: '教师/管理员', frontend: '讨论详情页', backend: 'POST /api/discussions/:id/moderate' },
      { name: '历史版本/回滚', desc: '帖子与回复的编辑历史', roles: '已登录用户', frontend: '讨论详情页', backend: 'GET/POST /api/discussions/:id/versions', related: 'content_version' },
    ],
  },
  {
    id: 'solution',
    name: '题解',
    features: [
      { name: '题解列表/详情', desc: '浏览题解', roles: '已登录用户', frontend: '/solutions', backend: 'GET /api/solutions', related: 'solution' },
      { name: '发布/编辑/删除题解', desc: '题解增删改', roles: '作者/管理员', frontend: '题解列表页', backend: 'POST/PUT/DELETE /api/solutions/:id', related: 'solution' },
      { name: '题解回复', desc: '评论题解', roles: '已登录用户', frontend: '题解详情页', backend: 'POST/PUT/DELETE /api/solutions/:id/replies', related: 'solution_reply' },
      { name: '题解审核', desc: '审核通过/拒绝题解；学生投稿先进入待审核，教师发布免审直接公开；退回写明原因，修改后可重新提交，历史版本不丢', roles: '教师/管理员', frontend: '题解详情页', backend: 'POST /api/solutions/:id/review', related: 'solution' },
      { name: '发布题解需先 AC（2026-11-11）', desc: '学生必须先在该题上有 AC 记录才能发布题解，未 AC 时提示「请先独立通过（AC）本题后再发布题解」；教师身份豁免，官方题解不受影响；仅拦新建，编辑与回复不受影响', roles: '学生（受限）/ 教师（豁免）', frontend: '题目详情页 → 发布题解', backend: 'POST /api/solutions（SolutionService#create 内校验 record AC）', related: 'record（复用 idx_record_user_problem_status 索引）' },
      { name: '题解历史版本', desc: '编辑历史与回滚', roles: '已登录用户', frontend: '题解详情页', backend: 'GET/POST /api/solutions/:id/versions', related: 'content_version' },
    ],
  },
  {
    id: 'ai-chat',
    name: 'AI 答疑',
    features: [
      { name: 'AI 对话', desc: '与 AI 助手讨论题目/算法', roles: '学生（有额度）', frontend: '/ai', backend: 'POST /api/ai/chat', related: 'ai_conversation, ai_message' },
      { name: '兑换 AI 额度', desc: '用哇点兑换 AI 对话额度', roles: '已登录用户', frontend: 'AI 页面', backend: 'POST /api/ai/credit/exchange', related: 'ai_credit_balance' },
      { name: '对话历史', desc: '历史对话列表与详情', roles: '已登录用户', frontend: 'AI 页面', backend: 'GET /api/ai/conversations', related: 'ai_conversation' },
      { name: 'AI 管理', desc: '管理员查看/删除用户对话', roles: '管理员', frontend: '/admin/user-risk (AI Tab)', backend: 'GET/DELETE /api/admin/ai', related: 'ai_conversation' },
    ],
  },
  {
    id: 'ai-maker',
    name: 'AI 造题',
    features: [
      { name: 'AI 造题会话', desc: '与 AI 对话生成题目', roles: '教师/管理员', frontend: '/admin/ai-maker', backend: 'POST/GET /api/ai-maker/session', related: 'ai_maker_session, ai_maker_message' },
      { name: '会话定稿', desc: '将 AI 生成的题目定稿入库', roles: '教师/管理员', frontend: 'AI 造题页', backend: 'POST /api/ai-maker/session/:id/finalize', related: 'problem' },
      { name: 'AI 造题任务', desc: '创建/查询造题任务', roles: '教师/管理员', backend: 'POST/GET /api/ai-task', related: 'ai_task' },
      { name: 'AI 造题自动重试（watchdog 兜底）', desc: '造题 agent 漏接消息或忘记回包时，后端定时任务自动重试派发一次；超过 10 分钟仍无回复则标记为 stuck，避免前端一直卡在「AI 处理中」', roles: '系统（后台自动）', backend: 'AiMakerWatchdogJob（每 5 分钟）', related: 'ai_maker_session.retry_count, ai_maker_session.status=stuck' },
    ],
  },
  {
    id: 'coin',
    name: '哇点与商城',
    features: [
      { name: '哇点中心', desc: '查看余额、交易记录、转账', roles: '学生（班级开启商城）', frontend: '/coin', backend: 'GET /api/coin/{me,transactions,overview}', related: 'coin_transaction' },
      { name: '哇点转账', desc: '给其他用户转哇点', roles: '已登录用户', frontend: '哇点中心', backend: 'POST /api/coin/gift', related: 'coin_transaction' },
      { name: '发币计入累计开关', desc: '单人调整与批量发币均可选「是否计入累计获得」。关闭时余额照加但不抬高累计，用于补发 / 补偿 / 退款（这类不是新获得的哇点）', roles: '教师/管理员', frontend: '哇点发放弹窗', backend: 'POST /api/admin/coin/{adjust,batch}（countTotal 参数）', related: 'users.coin_total, coin_transaction' },
      { name: '商城', desc: '浏览商品、兑换', roles: '学生（班级开启商城）', frontend: '/shop', backend: 'GET/POST /api/shop/{goods,exchange}', related: 'shop_goods, shop_order' },
      { name: '我的订单', desc: '查看兑换订单状态', roles: '学生', frontend: '商城页', backend: 'GET /api/shop/orders', related: 'shop_order' },
      { name: '商品兑换券（福利券）', desc: '持券兑换绑定商品不扣哇点（订单实扣 0），一次用一张；订单取消时券自动归还。可设过期时间，不设则永久有效。用于活动奖励、补偿、教练特批等免费兑换场景', roles: '学生（使用）/ 教师与管理员（发放）', frontend: '商城页显示「免费兑换」与券提示条', backend: 'GET /api/shop/coupons/mine、POST /api/admin/shop/coupons', related: 'goods_coupon' },
      { name: '商品发放类型', desc: '商品可配置三种发放方式：普通（人工发放）、指定徽章（兑换即发）、专属定制（学生填写徽章名称/图标/颜色/字号，老师审核通过后生成专属徽章）', roles: '管理员', frontend: '/admin/goods → 新建/编辑商品 → 发放类型', backend: 'shop_goods.grant_type（none / badge_auto / badge_custom）、POST /api/shop/orders/:id/custom-badge', related: 'shop_goods, shop_order.grant_status' },
      { name: '商品管理', desc: '增删改查商品', roles: '管理员', frontend: '/admin/goods', backend: 'CRUD /api/admin/goods', related: 'shop_goods' },
      { name: '哇点调整', desc: '手动调整用户哇点', roles: '管理员', frontend: '商品管理页', backend: 'POST /api/admin/coin/{adjust,batch}', related: 'coin_transaction' },
      { name: '订单管理', desc: '处理订单（发货、审批徽章）', roles: '管理员', frontend: '商品管理页', backend: 'GET/POST /api/admin/shop/orders', related: 'shop_order' },
      { name: '每日签到', desc: '签到领哇点', roles: '已登录用户', frontend: '首页/哇点中心', backend: 'POST/GET /api/checkin', related: 'checkin_record' },
      { name: '签到抽奖', desc: '签到抽奖特权与绑定管理', roles: '管理员', backend: 'GET/POST /api/checkin/privilege', related: 'checkin_user_luck' },
    ],
  },
  {
    id: 'badge',
    name: '徽章成就',
    features: [
      { name: '徽章列表/展示', desc: '查看所有徽章与主页展示徽章', roles: '已登录用户', frontend: '排行榜/个人页', backend: 'GET /api/badges, GET /api/badges/displayed', related: 'badge, user_badge' },
      { name: '设置展示徽章', desc: '选择展示在主页的徽章', roles: '已登录用户', frontend: '设置页', backend: 'PUT /api/badges/displayed', related: 'user_badge' },
      { name: '用户徽章', desc: '查看某用户获得的所有徽章', roles: '已登录用户', frontend: '个人主页', backend: 'GET /api/users/:id/badges', related: 'user_badge' },
      { name: '徽章管理', desc: '增删改查徽章、授予/收回', roles: '管理员', frontend: '/admin/badges', backend: 'CRUD /api/admin/badges, POST /api/admin/badges/:key/{grant,revoke}', related: 'badge, user_badge' },
    ],
  },
  {
    id: 'ladder',
    name: '天梯评分（Elo）',
    features: [
      { name: '天梯榜单', desc: 'Elo 积分排行榜', roles: '已登录用户', frontend: '/ladder', backend: 'GET /api/ladder', related: 'user_rating' },
      { name: '我的天梯', desc: '查看自己的积分和段位', roles: '已登录用户', frontend: '天梯页', backend: 'GET /api/ladder/me', related: 'user_rating' },
      { name: '天梯重算', desc: '重新计算所有积分', roles: '管理员', backend: 'POST /api/admin/ladder/recompute', related: 'user_rating' },
      { name: 'OJ 积分', desc: 'OJ 积分总榜与用户详情', roles: '已登录用户', backend: 'GET /api/rating, GET /api/rating/users/:userId', related: 'oj_rating, rating_change' },
      { name: '积分重算与设置', desc: 'OJ 积分参数配置与全量重算', roles: '管理员', frontend: '/admin/oj-rating', backend: 'GET/PUT/POST /api/admin/rating', related: 'oj_rating' },
    ],
  },
  {
    id: 'ranking',
    name: '排行榜',
    features: [
      { name: 'AC 排行榜', desc: '按通过题目数排名；老师/管理员默认不显示，可在个人资料手动开启', roles: '已登录用户', frontend: '/ranking', backend: 'GET /api/ranking', related: 'users, record' },
      { name: '按班级筛选榜单', desc: '仅统计班级学生成员（排除老师）；下拉隐藏无学生的班级', roles: '已登录用户', frontend: '/ranking', backend: 'GET /api/ranking?clazzId=', related: 'clazz_member' },
      { name: '排行榜显示开关', desc: '老师/管理员设置是否在排行榜中显示自己（默认不显示）', roles: '教师/管理员', frontend: '个人设置页', backend: 'PUT /api/auth/show-in-ranking', related: 'users.show_in_ranking' },
    ],
  },
  {
    id: 'clazz',
    name: '班级管理',
    features: [
      { name: '班级列表/详情', desc: '查看班级信息', roles: '教师/管理员', frontend: '/admin/grade-clazz', backend: 'GET /api/clazz', related: 'clazz' },
      { name: '创建/编辑/删除班级', desc: '班级增删改', roles: '教师/管理员', frontend: '年级班级页', backend: 'POST/PUT/DELETE /api/clazz/:id', related: 'clazz' },
      { name: '班级成员/教师管理', desc: '添加/移除学生和教师', roles: '教师/管理员', frontend: '班级管理页', backend: 'POST/DELETE /api/clazz/:id/{members,teachers}', related: 'clazz_member' },
      { name: '教学班固定小组', desc: '批量分组、任命组长，组长可添加本班未分组学生或移出本组普通成员', roles: '教师/管理员/组长', frontend: '教学班成员管理、首页「我的小组」', backend: '/api/clazz/:id/groups', related: 'clazz_group, clazz_group_member' },
      { name: '班级功能开关', desc: '按班级开启/关闭功能模块（商城等）', roles: '教师/管理员', frontend: '班级管理页', backend: 'GET/PUT /api/clazz/:id/features', related: 'clazz_feature' },
      { name: '退出班级', desc: '学生主动退出', roles: '学生', backend: 'POST /api/clazz/:id/leave', related: 'clazz_member' },
      { name: '我的功能', desc: '查询当前用户可用的班级功能', roles: '已登录用户', backend: 'GET /api/my-features', related: 'clazz_feature' },
    ],
  },
  {
    id: 'grade',
    name: '年级管理',
    features: [
      { name: '年级列表', desc: '查看所有年级', roles: '已登录用户', backend: 'GET /api/grades', related: 'grade' },
      { name: '年级管理（增删改）', desc: '管理年级字典', roles: '管理员', frontend: '/admin/grade-clazz', backend: 'CRUD /api/admin/grades', related: 'grade' },
      { name: '用户年级批量设置', desc: '批量设置用户年级', roles: '管理员', frontend: '用户管理页', backend: 'POST /api/admin/users/batch-grade', related: 'users' },
      { name: '年级升级', desc: '预览并执行年级升级', roles: '管理员', backend: 'GET/POST /api/admin/grade-promotion', related: 'grade' },
    ],
  },
  {
    id: 'realname',
    name: '实名认证',
    features: [
      { name: '实名申请', desc: '提交实名信息', roles: '已登录用户', frontend: '/realname', backend: 'GET/POST /api/realname/{me,submit}', related: 'users' },
      { name: '实名审核', desc: '待审核列表与通过/拒绝/代填', roles: '管理员', frontend: '/admin/realname', backend: 'GET/POST /api/realname/{pending,approve,reject,fill}', related: 'users' },
      { name: '实名设置', desc: '配置实名相关角色与策略', roles: '管理员', backend: 'GET/PUT /api/realname/settings' },
    ],
  },
  {
    id: 'message',
    name: '站内信 / 私信',
    features: [
      { name: '私信会话/对话', desc: '查看并发送私信', roles: '已登录用户', frontend: '/messages', backend: 'GET/POST /api/messages', related: 'pm_message' },
      { name: '轮询静默刷新（防闪烁）', desc: '私信页每 5 秒轮询新消息时，会话列表与消息区静默合并数据：轮询不触发加载遮罩、无新消息不替换消息数组，页面不再周期性闪烁；首屏加载与手动切换会话仍正常显示加载态', roles: '已登录用户', frontend: '/messages（Messages.vue 轮询逻辑）', backend: '纯前端', related: '' },
      { name: '私信表情面板', desc: '分类选表情（表情 / 手势 / 爱心 / 动物 / 美食 / 日常，共 246 个，同类近似表情只留一个），支持按中文名搜索（如「笑哭」「点赞」「代码」）；自动记忆最近使用的 24 个并置顶「常用」分类', roles: '已登录用户', frontend: '/messages 输入框表情按钮', backend: '纯前端（src/constants/emojis.ts）', related: 'localStorage: oj.pm.recentEmoji' },
      { name: '未读数', desc: '未读消息数', roles: '已登录用户', frontend: '顶部导航', backend: 'GET /api/messages/unread-count', related: 'pm_message' },
      { name: '私信管理', desc: '管理员查看/删除/恢复私信', roles: '管理员', frontend: '/admin/user-risk (私信 Tab)', backend: 'GET/DELETE/POST /api/admin/pm', related: 'pm_message' },
      { name: '内部回复接口', desc: '系统内部（OpenClaw）自动回私信', roles: '系统', backend: 'POST /api/internal/pm-reply', related: 'pm_message' },
      { name: '群聊会话（混排）', desc: '单聊与群聊统一进会话模型，会话列表一条 SQL 聚合混排，按最后消息时间倒序，含未读数/最后摘要/成员数，无 N+1；历史一对一私信无损迁移', roles: '已登录用户', frontend: '/messages（左侧会话列表）', backend: 'GET /api/messages/conversations、GET /api/messages/conversations/{id}', related: 'pm_conversation, pm_conversation_member, pm_message.conversation_id' },
      { name: '建群 / 拉人 / 移出 / 退群', desc: '仅站长本人（id=2 且 isOwner=true 硬身份双条件，不读角色权限点，admin 全权限点也被 403）可建群、拉人、移出成员；群主不可退群不可被踢；普通成员可主动退群，退群/被踢后会话对其 404 不泄露存在性；群名 ≤50 字、成员上限 200', roles: '站长（管理）/ 成员（退群）', frontend: '/messages 发起群聊、成员管理弹窗', backend: 'POST /api/messages/groups、POST /api/messages/groups/{id}/members、DELETE /api/messages/groups/{id}/members/{userId}、POST /api/messages/groups/{id}/leave', related: 'pm_conversation, pm_conversation_member' },
      { name: '群消息与未读', desc: '群消息落同一张 pm_message 并走完整审核链路（禁言/限流/敏感词/AI 复审/刷屏，对象标识按会话隔离）；历史消息 keyset 游标分页（无 offset 深分页），拉取即自动已读；未读总数合并单聊+群聊，站长群消息转发 QQ 并标注群名（fail-open）', roles: '已登录用户', frontend: '/messages 群聊详情、导航红点', backend: 'GET /api/messages/conversations/{id}/messages?beforeId=&size=、POST /api/messages/conversations/{id}/messages、GET /api/messages/unread-count', related: 'pm_message, pm_conversation_member.last_read_at' },
    ],
  },
  {
    id: 'risk',
    name: '用户风控（禁言）',
    features: [
      { name: '禁言/解禁', desc: '禁止/恢复用户发言', roles: '管理员', frontend: '/admin/user-risk (禁言 Tab)', backend: 'POST /api/admin/mute, POST /api/admin/mute/:uid/lift', related: 'user_mute' },
      { name: '禁言列表/历史', desc: '查看禁言记录与用户历史', roles: '管理员', frontend: '用户风控页', backend: 'GET /api/admin/mute/{list,users,history}', related: 'user_mute' },
      { name: '批量禁言/解禁', desc: '批量操作', roles: '管理员', frontend: '用户风控页', backend: 'POST /api/admin/mute/{batch,batch-lift}', related: 'user_mute' },
      { name: '用户360档案', desc: '以人为中心一页聚合单个学生的身份/实名/角色、OJ评分构成（题目/比赛/行为/违规扣分/档位）、哇点流水、违规时间线（敏感词命中+禁言+举报按时间合并）、反AI作弊独立分区、近期做题记录；各模块按权限独立显隐，反AI与OJ违规扣分并列不混算', roles: '教师/管理员', frontend: '/admin/user-360/:id（用户名册「档案」按钮、待办/违规记录中的用户名进入）', backend: '复用 GET /api/admin/users/{id}/detail、/api/rating/users/{id}、/api/coin/transactions、/api/admin/sensitive/hits、/api/admin/mute/{uid}/history、/api/admin/reports、/api/admin/anti-ai/violations、/api/records（纯前端聚合，无新接口）', related: 'users, oj_rating, coin_transaction, sensitive_hit_log, user_mute, report, anti_ai_violation, record' },
      { name: '统一待办工作台', desc: '把内容复审、私信复审、头像审核、举报四类分散审核合并为一个待处理队列，顶部实时计数（只统计待处理，不受筛选影响），处置复用原接口、结果与各原页面一致；各 Tab 自带状态筛选（内容/私信：待处理/已通过/已拒绝/全部，头像：待检查/已下架/全部，举报：待处理/已处理/全部），非待处理行只显示处理结果与处理时间、不再给处置按钮；当事人可点进用户360档案。管理控制台已移除原三张独立审核卡片，入口统一为本卡（三个老路由保留，书签不 404）', roles: '管理员（按各审核权限点显隐 Tab）', frontend: '/admin/review-todo（管理控制台「用户与风控」区卡片）', backend: 'GET/POST /api/admin/reply-reviews（status: pending/approved/rejected/aiApproved/all）、/api/admin/pm-reviews（同）、/api/admin/avatars（status: all/visible/rejected）、/api/admin/reports（status: pending/resolved/ignored，不传=全部；「已处理」= resolved+ignored 前端合并）（纯前端聚合，无新接口、无新状态表）', related: 'discussion_reply, pm_message, users, report' },
      { name: '规则↔事件双向跳转', desc: '用户360违规时间线每条敏感词事件可跳敏感词管理对应词条（?tab=words&keyword=），禁言事件可跳用户风控禁言 Tab 并按用户名定位（?tab=mute&kw=）；敏感词管理词库每行加「命中记录」反查该词全部命中（命中日志新增命中词精确过滤），命中日志用户名可进用户360时间线；参数失效有友好提示不白屏', roles: '管理员（按 system.sensitive / mute.* 权限点显隐）', frontend: '/admin/user-360/:id 违规时间线、/admin/sensitive（词库/命中日志 Tab）、/admin/user-risk?tab=mute', backend: 'GET /api/admin/sensitive/hits 新增 word 精确匹配参数（其余复用现有接口）', related: 'sensitive_hit_log, sensitive_word, user_mute' },
    ],
  },
  {
    id: 'paste',
    name: '云剪贴板',
    features: [
      { name: '剪贴板列表', desc: '查看我的剪贴板', roles: '已登录用户', frontend: '/paste', backend: 'GET /api/pastes', related: 'paste' },
      { name: '新建/编辑/删除剪贴板', desc: '剪贴板增删改', roles: '已登录用户', frontend: '/paste/new', backend: 'POST/PUT/DELETE /api/pastes/:shortId', related: 'paste' },
      { name: '查看剪贴板', desc: '通过短链查看（公开的匿名可读）', roles: '游客/已登录', frontend: '/paste/:shortId', backend: 'GET /api/pastes/:shortId', related: 'paste' },
      { name: '一键复制内容', desc: '详情页一键复制原始 Markdown（HTTP 环境下 execCommand 兜底）', roles: '已登录用户', frontend: '剪贴板详情页' },
      { name: '云剪贴板后台管理', desc: '审核中心查看/编辑/删除所有剪贴板、统计总量', roles: '管理员', frontend: '审核中心→云剪贴板', backend: 'GET/PUT/DELETE /api/admin/pastes', related: 'paste.manage 权限' },
    ],
  },
  {
    id: 'myfiles',
    name: '我的文件 / 文件分享',
    features: [
      { name: '我的文件', desc: '上传/查看/重命名/删除个人文件', roles: '已登录用户', frontend: '/my-files', backend: 'CRUD /api/my-files', related: 'user_file' },
      { name: '配额查询', desc: '查看已用空间/配额', roles: '已登录用户', frontend: '我的文件页', backend: 'GET /api/my-files/quota', related: 'user_file' },
      { name: '文件分享', desc: '生成/取消分享链接', roles: '已登录用户', frontend: '我的文件页', backend: 'POST/GET/DELETE /api/my-files/:id/share', related: 'user_file_share' },
      { name: '复制文件链接', desc: '一键复制站内直链 /api/files/{id}，可直接贴到讨论/题解/公告正文引用（图片写 ![](链接)、文件写 [文字](链接)，点击即弹窗预览）', roles: '已登录用户', frontend: '我的文件页「链接」按钮、文件预览弹窗「复制链接」', backend: 'GET /api/files/:id', related: 'file_object' },
      { name: '公开分享页', desc: '通过 token 下载/预览分享文件', roles: '游客', frontend: '/s/:token', backend: 'GET /api/s/:token', related: 'user_file_share' },
      { name: '用户文件管理（管理员）', desc: '管理员查看所有用户文件', roles: '管理员', frontend: '/admin/files', backend: 'GET/DELETE /api/admin/my-files', related: 'user_file' },
    ],
  },
  {
    id: 'file',
    name: '图床 / 文件管理',
    features: [
      { name: '文件上传（图床）', desc: '上传图片/附件（编辑器用）', roles: '已登录用户', frontend: '编辑器', backend: 'POST /api/files', related: 'file_object' },
      { name: '文件直链复制', desc: '图床文件一键复制 /api/files/{id} 直链，用于正文引用（MarkdownView 点击已支持弹窗预览）', roles: '已登录用户', frontend: '/my-files、文件预览弹窗', backend: 'GET /api/files/:id', related: 'file_object' },
      { name: '文件管理（管理员）', desc: '管理所有图床文件', roles: '管理员', frontend: '/admin/files', backend: 'GET/DELETE /api/admin/files', related: 'file_object' },
    ],
  },
  {
    id: 'announcement',
    name: '公告',
    features: [
      { name: '公告列表/详情', desc: '浏览公告（游客可见）', roles: '游客/已登录', frontend: '/announcements', backend: 'GET /api/announcements', related: 'announcement' },
      { name: '弹窗公告', desc: '未读弹窗公告提示', roles: '已登录用户', frontend: '首页弹窗', backend: 'GET/POST /api/announcements/popup-*', related: 'announcement_popup_read' },
      { name: '公告管理', desc: '增删改公告', roles: '管理员', frontend: '/admin/announcements', backend: 'CRUD /api/admin/announcements', related: 'announcement' },
      { name: '公告历史版本', desc: '编辑历史与回滚', roles: '管理员', frontend: '公告管理页', backend: 'GET/POST /api/announcements/:id/versions', related: 'content_version' },
    ],
  },
  {
    id: 'banner',
    name: '横幅（Banner）',
    features: [
      { name: '横幅展示', desc: '首页顶部横幅轮播', roles: '游客/已登录', frontend: '首页', backend: 'GET /api/banners', related: 'banner' },
      { name: '横幅管理', desc: '增删改横幅', roles: '管理员', frontend: '/admin/banners', backend: 'CRUD /api/admin/banners', related: 'banner' },
    ],
  },
  {
    id: 'link',
    name: '友情链接',
    features: [
      { name: '友链展示', desc: '页脚友情链接列表', roles: '游客', frontend: '/links', backend: 'GET /api/links', related: 'friend_link' },
      { name: '友链管理', desc: '增删改友链', roles: '管理员', frontend: '/admin/links', backend: 'CRUD /api/admin/links', related: 'friend_link' },
    ],
  },
  {
    id: 'changelog',
    name: '更新日志',
    features: [
      { name: '更新日志列表', desc: '浏览版本更新记录', roles: '已登录用户', frontend: '页脚/首页', backend: 'GET /api/changelogs' },
      { name: '更新日志管理', desc: '增删改更新日志', roles: '站长', frontend: '/admin/owner-settings', backend: 'CRUD /api/admin/changelogs' },
    ],
  },
  {
    id: 'admin-workbench',
    name: '管理后台信息架构',
    features: [
      { name: '管理后台四区重组（2026-11-11）', desc: '首页卡片从平铺改为「教学 / 用户与风控 / 运营 / 系统」四区展示，右侧分区标题与说明；卡片权限显隐与跳转不变，无权限卡片照样隐藏、空分区不渲染；拖拽排序保留但限定同分区内重排', roles: '教师/管理员', frontend: '/admin（AdminHome.vue）', backend: '沿用原 ui-prefs 接口保存顺序', related: 'user_ui_pref' },
      { name: '统一待办工作台', desc: '内容复审 / 私信复审 / 头像审核 / 举报处理四类审核聚合为一页，按权限显隐 Tab；顶部四类待处理计数徽标；各 Tab 支持待处理/已通过/已拒绝/全部筛选（非待处理行不显示处置按钮）', roles: '教师/管理员（按权限点显隐）', frontend: '/admin/review-todo', backend: 'GET /api/admin/reply-reviews、/api/admin/pm-reviews、/api/admin/avatars、/api/admin/reports（均为既有接口）', related: 'discussion_reply, pm_message, users, report' },
      { name: '用户 360 档案', desc: '单页聚合用户详情、OJ 评分与 tier、哇点流水、违规时间线（敏感词/禁言/举报）、反 AI 独立分区（不与违规扣分并账）、做题记录；各模块按权限点独立显隐，单模块失败不阻塞整页', roles: '管理员（按权限点拆分）', frontend: '/admin/user-360/:id', backend: '聚合既有接口（用户/评分/哇点/违规/举报/记录）', related: 'users, oj_rating, coin_transaction, sensitive_hit_log, user_mute, report, record' },
      { name: '题目 360 档案', desc: '单页聚合题面、标签、测试数据、附件、题解、提交统计与状态分布（点击才加载）、被哪些比赛/题单引用（反向引用）；支持从题目管理直接跳转，带 pid 时首屏直取题面', roles: '教师/管理员（problem.create）', frontend: '/admin/problem-360/:id?pid=', backend: 'GET /api/admin/problems/:id/references 等既有接口', related: 'problem, problem_tag, problem_data, solution, record, contest_problem, training_problem' },
      { name: '规则 ↔ 事件双向跳转', desc: '违规时间线的敏感词事件可定位到词库对应词条（词已删除时友好提示），禁言事件定位到用户风控页；词库每行可反查命中记录，命中日志里的用户名可跳用户 360 并自动滚动到时间线', roles: '管理员', frontend: '用户360 / 敏感词管理', backend: 'GET /api/admin/sensitive/hits（支持 word 参数过滤）', related: 'sensitive_word, sensitive_hit_log, user_mute' },
    ],
  },
  {
    id: 'report',
    name: '举报与内容审核',
    features: [
      { name: '提交举报', desc: '举报违规内容：讨论帖、回复、私信（私信气泡右下角「举报」按钮）', roles: '已登录用户', frontend: '各内容页 / 消息中心', backend: 'POST /api/reports', related: 'report' },
      { name: '举报管理', desc: '查看/处理举报', roles: '管理员', frontend: '/admin/reports', backend: 'GET/POST /api/admin/reports', related: 'report' },
    ],
  },
  {
    id: 'sensitive',
    name: '敏感词与内容审核',
    features: [
      { name: '敏感词库管理', desc: '增删改查敏感词', roles: '管理员', frontend: '/admin/sensitive', backend: 'CRUD /api/admin/sensitive/words', related: 'sensitive_word' },
      { name: '敏感词导入导出', desc: '批量导入导出词库', roles: '管理员', frontend: '敏感词管理页', backend: 'GET/POST /api/admin/sensitive/words/{import,export}', related: 'sensitive_word' },
      { name: '命中日志/统计', desc: '敏感词命中记录与统计，支持按用户/动作/级别/来源/命中词精确过滤（word 参数为二期新增，支撑规则页反查命中记录）', roles: '管理员', frontend: '敏感词管理页 → 命中日志 Tab', backend: 'GET /api/admin/sensitive/{word-logs,hits,stats}', related: 'sensitive_word_log, sensitive_hit_log' },
      { name: '豁免词管理', desc: '管理白名单豁免词', roles: '管理员', frontend: '敏感词管理页', backend: 'CRUD /api/admin/sensitive/allow-words', related: 'sensitive_allow_word' },
      { name: '敏感词策略设置', desc: '配置过滤方式、自动禁言阈值等', roles: '管理员', frontend: '敏感词管理页', backend: 'GET/PUT /api/admin/sensitive/settings' },
      { name: '图片 OCR 审核', desc: '配置与测试图片 OCR 敏感词审核', roles: '管理员', frontend: '敏感词管理页', backend: 'GET/PUT/POST /api/admin/sensitive/ocr' },
      { name: '回复内容审核队列', desc: '讨论回复命中审核后默认隐藏（仅作者与管理员可见），AI 语义复审通过自动放出，无论结果都进人工复审队列', roles: '管理员', frontend: '管理后台 → 内容复审（/admin/reply-reviews）', backend: 'GET /api/admin/reply-reviews、POST /api/admin/reply-reviews/:id/{approve,reject}', related: 'discussion_reply.review_status' },
      { name: '私信按年级送审', desc: '后台可选「收件人在这些年级」和「发件人在这些年级」送审，任一命中即送审；未选年级则私信不审。失败一律放行', roles: '管理员', frontend: 'AI 管理 → 内容审核 AI', backend: 'audit.pm.toGrades / audit.pm.fromGrades', related: 'system_setting' },
      { name: '私信内容审核队列', desc: '命中审核的私信默认拦截，收件人看不到（仅发件人与管理员可见），AI 复审通过自动投递；驳回则收件人永不收到并通知发件人', roles: '管理员', frontend: '管理后台 → 私信复审（/admin/pm-reviews）；私信页显示「审核中·对方暂不可见」', backend: 'GET /api/admin/pm-reviews、POST /api/admin/pm-reviews/:id/{approve,reject}', related: 'pm_message.review_status' },
      { name: '删除回复保留楼层', desc: '回复被删除/驳回后原位置显示「该回复已删除」，其下子回复继续展示，不再随父回复一起消失；正文作废，原文留档在版本历史', roles: '所有用户', frontend: '讨论详情页', backend: 'DiscussionSupport.fillParent / DiscussionReplyService.deleteReply', related: 'discussion_reply.deleted' },
      { name: '变体识别与拼音匹配', desc: '同音、全角、大小写、简繁、拆字、零宽插入、emoji 隔断、重复字符等变体均可识别；拼音匹配按字加分隔符并校验词边界，避免「题号种类太多了」被误判为「台独」这类跨字误伤', roles: '所有用户', frontend: '发帖/私信/提交/上传', backend: 'SensitiveNormalizer + PinyinSupport + SensitiveMatcher', related: 'sensitive_word, sensitive_hit_log' },
    ],
  },
  {
    id: 'anti-ai',
    name: '防AI作弊（蜜罐变量检测）',
    features: [
      { name: '题面蜜罐变量', desc: '每题可配置蜜罐变量名，题面追加极浅色提示文本引诱AI使用该变量', roles: '管理员', frontend: '题目编辑弹窗', backend: 'ProblemVO.antiAiHint / problem.anti_ai_var', related: 'problem.anti_ai_var' },
      { name: '全局默认变量', desc: '未单独配置的题目使用全局默认变量名 answer_buffer', roles: '管理员', frontend: '系统设置', backend: 'antiai.defaultVar', related: 'system_setting' },
      { name: '提交代码扫描', desc: '提交时按标识符边界检测代码中的蜜罐变量，命中即拦截判题', roles: '系统自动', backend: 'AntiAiService.detectAndPunish', related: 'anti_ai_violation' },
      { name: '自动取消成绩', desc: '比赛中命中取消该场全部成绩，日常刷题取消本条提交', roles: '系统自动', backend: 'AntiAiService.cancelSingleRecord / cancelAllContestRecords', related: 'record.canceled' },
      { name: '扣行为分', desc: '每次命中扣除 20 行为分（最低 0），同时增加违规分、降低总分', roles: '系统自动', backend: 'AntiAiService.deductBehaviorScore', related: 'oj_rating.behavior_score, oj_rating.violation_score' },
      { name: '作弊者灰名标记', desc: '命中用户全站用户名显示为灰色+删除线', roles: '系统自动', backend: 'users.flagged_cheater', related: 'UserName.vue' },
      { name: '自动降级角色', desc: '命中用户角色替换为「作弊者」，仅保留查看权限，禁发帖、禁提交、禁互动', roles: '系统自动', backend: 'AntiAiService.assignCheaterRole', related: 'role.作弊者, user_role' },
      { name: '违规记录查询', desc: '管理后台查看所有 AI 作弊违规记录', roles: '管理员', frontend: '/admin/anti-ai', backend: 'GET /api/admin/anti-ai/violations', related: 'anti_ai_violation' },
      { name: '防AI参数配置', desc: '系统设置页「防AI作弊」分区：总开关、全局默认变量名（默认 answer_buffer）、命中扣分、命中是否自动处罚', roles: '管理员', frontend: '/admin/setting（防AI作弊分区）', backend: 'antiai.enabled / antiai.defaultVar / antiai.behaviorPenalty / antiai.punishEnabled', related: 'system_setting' },
      { name: '总开关 & 处罚开关', desc: '可全局关闭检测或仅检测不处罚', roles: '管理员', frontend: '系统设置', backend: 'antiai.enabled, antiai.punishEnabled', related: 'system_setting' },
    ],
  },
  {
    id: 'role',
    name: '角色与权限',
    features: [
      { name: '角色管理', desc: '增删改角色与权限点组合；「题解管理员」预设角色仅含题解相关权限（solution.moderate），不含讨论/内容审核，2026-11-11 已收回冗余的 discuss.moderate、content.moderate', roles: '管理员', frontend: '/admin/roles', backend: 'CRUD /api/admin/roles', related: 'role' },
      { name: '权限列表', desc: '查看所有权限点', roles: '管理员', frontend: '角色管理页', backend: 'GET /api/admin/permissions' },
      { name: '用户角色管理', desc: '查看/修改用户角色', roles: '管理员', frontend: '用户管理页', backend: 'GET/PUT /api/admin/users/:id/roles', related: 'user_role' },
      { name: '用户信息弹窗跳主页', desc: '用户管理页点用户名弹出用户信息，底部可直接跳转到该用户的个人主页（新标签页打开）', roles: '管理员', frontend: '/admin/users → 点用户名 → 「查看个人主页」', backend: '纯前端路由 /user/:id', related: 'users' },
      { name: '批量角色设置', desc: '批量设置用户角色', roles: '管理员', frontend: '用户管理页', backend: 'PUT /api/admin/users/batch-roles', related: 'user_role' },
      { name: '教师分配角色', desc: '教师可分配不含提权点的角色给普通用户（user.role.assign 权限）', roles: '教师', frontend: '用户名册→设置角色', backend: 'GET/PUT /api/admin/users/:id/roles', related: 'user.role.assign 权限' },
    ],
  },
  {
    id: 'setting',
    name: '系统设置',
    features: [
      { name: '公开设置', desc: '前端获取站点公开配置', roles: '游客', backend: 'GET /api/settings', related: 'system_setting' },
      { name: '系统设置管理', desc: '修改所有系统配置', roles: '管理员', frontend: '/admin/settings', backend: 'GET/PUT /api/admin/settings', related: 'system_setting' },
      { name: '站长设置', desc: '站点所有者专属设置', roles: 'Owner', frontend: '/admin/owner-settings' },
    ],
  },
  {
    id: 'judge-config',
    name: '测评配置',
    features: [
      { name: '测评配置页', desc: '判题器运行参数集中管理（全部热生效，无需重启）', roles: 'Owner', frontend: '/admin/judge-config', backend: 'GET/PUT /api/admin/settings', related: 'judge.*' },
      { name: '安全保护配置', desc: '输出文件硬上限 / 读输出截断 / 子进程输出上限', roles: 'Owner', frontend: '测评配置 → 安全保护', backend: 'GET/PUT /api/admin/settings', related: 'judge.output.*' },
      { name: '动态输出上限', desc: '按答案文件大小动态算读取截断与 fsize（防无限输出 + 不误伤大输出题）', roles: 'Owner', frontend: '测评配置 → 安全保护', related: 'judge.output.dynamicFactor / minReadLimitBytes / fsizeFloorKb' },
      { name: '默认限制配置', desc: '题目未设时限/内存时的兜底值', roles: 'Owner', frontend: '测评配置 → 默认限制', related: 'judge.default.*' },
      { name: 'Checker 参数配置', desc: 'SPJ / testlib / scorer 的运行时限 / 墙钟 / 内存 / 进程数 / 消息长度', roles: 'Owner', frontend: '测评配置 → Checker', related: 'judge.checker.*' },
      { name: '交互题参数配置', desc: '交互题内存余量与额外进程数', roles: 'Owner', frontend: '测评配置 → 交互题', related: 'judge.interactive.*' },
      { name: '判题并发', desc: '调度器 N 个 worker 并行判题，每 worker 绑定独立 boxId', roles: 'Owner', frontend: '测评配置 → 调度', related: 'judge.scheduler.concurrency' },
      { name: '调度轮询间隔', desc: '调度器扫待判队列的间隔（热生效）', roles: 'Owner', frontend: '测评配置 → 调度', related: 'judge.scheduler.pollIntervalMs' },
    ],
  },
  {
    id: 'monitor',
    name: '运行监控',
    features: [
      { name: '系统监控快照', desc: 'JVM / CPU / 内存 / 磁盘 / 连接池 / 在线人数', roles: '管理员', frontend: '/admin/monitor', backend: 'GET /api/admin/monitor/snapshot' },
      { name: '在线用户名单', desc: '按「最近活跃」（默认 5 分钟内）统计在线用户并列出是谁', roles: '管理员', frontend: '/admin/monitor', backend: 'GET /api/admin/monitor/online-users', related: 'users.last_active_at' },
    ],
  },
  {
    id: 'backup',
    name: '备份与恢复',
    features: [
      { name: '数据库备份', desc: '全量数据库备份（pg_dump）的创建/下载/删除', roles: '管理员', frontend: '/admin/backup', backend: 'POST/GET/DELETE /api/admin/backup', related: '' },
      { name: '数据库恢复', desc: '从备份恢复数据库（危险操作，仅站点所有者）', roles: '管理员', frontend: '备份管理页', backend: 'POST /api/admin/backup/restore/:name' },
      { name: '文件数据备份', desc: '打包存储目录下的题目数据、上传文件、私有文件、附件，可选含提交源码', roles: '管理员', frontend: '/admin/backup', backend: 'POST/GET/DELETE /api/admin/backup/files' },
      { name: '文件数据恢复', desc: '从 tar.gz 备份恢复文件数据（危险操作，仅站点所有者，恢复前自动重命名现有目录做应急备份）', roles: '管理员', frontend: '备份管理页', backend: 'POST /api/admin/backup/files/restore/:name' },
    ],
  },
  {
    id: 'audit',
    name: '审计',
    features: [
      { name: '审计日志', desc: '操作审计日志查询', roles: '管理员', frontend: '/admin/audit', backend: 'GET /api/admin/audit-logs', related: 'audit_log' },
      { name: '审计告警', desc: '安全事件告警列表与确认', roles: '管理员', frontend: '/admin/audit', backend: 'GET/POST /api/admin/audit-alerts', related: 'audit_alert' },
    ],
  },
  {
    id: 'stats',
    name: '统计报表',
    features: [
      { name: '班级进度看板', desc: '班级整体学习进度统计', roles: '教师/管理员', frontend: '/admin/stats', backend: 'GET /api/stats/clazz/:clazzId/overview' },
      { name: '班级题单进度', desc: '班级某题单完成情况', roles: '教师/管理员', frontend: '进度看板页', backend: 'GET /api/stats/clazz/:clazzId/training/:trainingId' },
      { name: '学生统计', desc: '单个学生学习数据统计', roles: '教师/管理员', frontend: '进度看板页', backend: 'GET /api/stats/student/:userId' },
    ],
  },
  {
    id: 'reaction',
    name: '反应 / 点赞',
    features: [
      { name: '反应切换', desc: '对讨论/题解/公告等点赞/踩等', roles: '已登录用户', frontend: '各内容页', backend: 'POST /api/reactions/:type/:id/toggle', related: 'reaction' },
    ],
  },
  {
    id: 'uipref',
    name: 'UI 偏好',
    features: [
      { name: 'UI 偏好设置', desc: '保存用户界面偏好（主题等）', roles: '已登录用户', frontend: '自动保存', backend: 'GET/PUT /api/me/ui-prefs', related: 'user_ui_pref' },
    ],
  },
  {
    id: 'limit',
    name: '访问限制与频率控制',
    features: [
      { name: '限制设置', desc: '提交/发帖/私信/上传等频率限制配置', roles: '管理员', backend: 'GET/PUT /api/admin/limit/settings' },
      { name: '我的限制', desc: '查看自己的剩余额度', roles: '已登录用户', backend: 'GET /api/limits' },
      { name: '频率限制统计/设置', desc: '全局限流参数与统计', roles: '管理员', backend: 'GET/PUT /api/admin/rate' },
    ],
  },
  {
    id: 'batch',
    name: '管理员批量操作',
    features: [
      { name: '批量禁言/解禁', desc: '批量操作用户禁言', roles: '管理员', frontend: '用户风控页', backend: 'POST /api/admin/batch/{mute,unmute}', related: 'user_mute' },
      { name: '批量删私信/删题', desc: '批量删除内容', roles: '管理员', backend: 'POST /api/admin/batch/{pm/delete,problem/delete}' },
      { name: '导出用户/提交', desc: '导出数据', roles: '管理员', frontend: '用户管理页', backend: 'GET /api/admin/batch/export/{users,records}' },
    ],
  },
  {
    id: 'userimport',
    name: '用户导入',
    features: [
      { name: '用户导入预览/执行', desc: '批量导入用户', roles: '管理员', frontend: '用户管理页', backend: 'POST /api/admin/users/import', related: 'users' },
      { name: '导入模板下载', desc: '下载用户导入模板', roles: '管理员', frontend: '用户管理页', backend: 'GET /api/admin/users/import/template' },
    ],
  },
  {
    id: 'mail',
    name: '邮件服务',
    features: [
      { name: '邮件测试', desc: '测试邮件发送配置', roles: '管理员', frontend: '系统设置页', backend: 'POST /api/admin/mail/test' },
    ],
  },
  {
    id: 'system',
    name: '系统管理',
    features: [
      { name: '管理后台心跳', desc: '管理后台连通性检查', roles: '管理员', backend: 'GET /api/admin/ping' },
      { name: '管理控制台四区重组', desc: '管理首页卡片按「教学 / 用户与风控 / 运营 / 系统」四大分区展示，分区标题+卡片网格；每张卡片权限判定与跳转完全不变，无权限卡照样隐藏、空分区不渲染；拖拽排序限制在同分区内，自定义顺序仍按账号跨设备保存', roles: '教师/管理员（按各卡片原权限点显隐）', frontend: '/admin（AdminHome 纯前端分组）', backend: '无新接口；顺序仍存 /api/me/ui-prefs', related: 'ui_pref' },
      { name: '系统重启', desc: '重启后端服务', roles: '管理员', backend: 'POST /api/admin/system/restart' },
    ],
  },
  {
    id: 'site',
    name: '站点外观',
    features: [
      { name: '首页配置', desc: '首页标题/副标题/眉题', roles: '管理员', frontend: '系统设置', related: 'dashboard.*' },
      { name: '站点名称', desc: '站点名称', roles: '管理员', frontend: '系统设置', related: 'site.name' },
      { name: '页脚配置', desc: '页脚文案/ICP/公安备案', roles: '管理员', frontend: '系统设置', related: 'footer.*' },
      { name: '首页倒计时', desc: '首页倒计时事件', roles: '管理员', frontend: '系统设置', related: 'home.countdown' },
      { name: '状态页', desc: '服务状态展示', roles: '已登录用户', frontend: '/status', backend: 'GET /api/status' },
    ],
  },
  // 2026-11-18 plan 模块未整体上线，功能总览条目摘除（后端部署齐后恢复）
  //   {
  //     // 个性化学习规划（B1~B6，2026-11）：四态状态机 + 每日任务组 + 教练掌握表
  //     id: 'plan',
  //     name: '个性化学习规划',
  //     features: [
  //       { name: '今日任务（学生端）', desc: '按知识点掌握情况自动生成每日任务组，题卡展示题号/档位/复测标记/状态/提交情况；支持放弃（需先提交过）与「再来一组」', roles: '学生（plan.use）', frontend: '/plan/today（顶部导航「我的训练」）', backend: 'GET /api/plan/today、POST /api/plan/items/{itemId}/give-up', related: 'plan_task_group, plan_task_item' },
  //       { name: '我的知识点地图（学生端）', desc: '知识点四态网格（未学/学习中/待复测/已掌握），展示服务端生成的差额提示与复测到期时间', roles: '学生（plan.use）', frontend: '/plan/my-map', backend: 'GET /api/plan/my-map', related: 'student_kp_state' },
  //       { name: '知识点维护（教练端）', desc: '知识点 CRUD、前置关系维护（后端环检测并返回环路径）、从标签库 dryRun 预览两步导入', roles: '教师/管理员（plan.kp.manage；plan.board.view 可只读）', frontend: '/admin/plan/kps', backend: '/api/admin/kps、/api/admin/kps/import-from-tags', related: 'kp, kp_prereq' },
  //       { name: '题目标注（教练端）', desc: '题目与知识点/基础提高档位标注，服务端分页与过滤，支持单题/批量标注、清除、按难度批量换算档位', roles: '教师/管理员（plan.label.manage）', frontend: '/admin/plan/label', backend: '/api/admin/problems/kp、/batch、/convert-difficulty', related: 'problem_kp' },
  //       { name: '上课勾选讲授', desc: '班级管理行内勾选本次课讲授知识点，支持增量与全量替换；勾选后自动检查前置并开放学生知识点', roles: '教师/管理员（plan.teach.manage）', frontend: '管理后台 → 年级班级 → 行操作「勾选讲授」', backend: 'GET/POST /api/admin/classes/{classId}/taught', related: 'class_taught_kp, student_kp_log' },
  //       { name: '班级掌握看板（教练端）', desc: '学生 × 知识点四态掌握表、列掌握占比统计、单点明细抽屉（状态日志分页+手动改状态/登记复测失败）、CSV 全量导出', roles: '教师/管理员（plan.board.view；改状态需 plan.state.manage）', frontend: '/admin/plan/board', backend: 'GET /api/admin/classes/{classId}/board、/board.csv、/api/admin/students/*', related: 'student_kp_state, student_kp_log' },
  //     ],
  //   },
]

/** 统计数字（从扫描数据聚合） */
export const featureStats = {
  moduleCount: featureModules.length,
  featureCount: featureModules.reduce((sum, m) => sum + m.features.length, 0),
  backendControllers: 99,
  backendEndpoints: 437,
  backendJavaFiles: 884,
  backendLines: '~78,829',
  frontendPages: '70+',
  frontendVueFiles: 164,
  frontendLines: '~72,262',
  databaseTables: 101,
  systemSettings: 88,
}
