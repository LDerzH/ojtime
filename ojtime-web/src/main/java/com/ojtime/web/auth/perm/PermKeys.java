package com.ojtime.web.auth.perm;

/**
 * 权限点常量（唯一命名出处）。
 *
 * <p>命名规范：{@code 模块.动作}，小写点分；动作用 create/edit/delete/manage/<br>
 * moderate/adjust/view 等。{@code .own} / {@code .any} 区分「仅自己的」与「任意」。
 * 权限点一旦发布即为「对外契约」，改名需谨慎（可在 {@link RolePermissions} 做别名平滑迁移）。</p>
 *
 * <p>说明：本类只放常量；角色 → 权限点的映射见 {@link RolePermissions}，
 * 校验入口见 {@link PermissionService}。</p>
 */
public final class PermKeys {

    private PermKeys() {
    }

    // ================= 统一 RBAC：浏览 / 做题 / 个人（学生侧与游客侧） =================

    // ---------------- 浏览（游客默认可见） ----------------
    /** 浏览题目（题面 / 列表 / 标签）。游客默认可见。 */
    public static final String PROBLEM_VIEW = "problem.view";
    /** 查看公告（列表 / 详情）与首页横幅。游客默认可见。 */
    public static final String ANNOUNCEMENT_VIEW = "announcement.view";
    /** 查看讨论区（列表 / 详情）。游客默认可见。 */
    public static final String DISCUSS_VIEW = "discuss.view";
    /** 查看题解。游客默认可见。 */
    public static final String SOLUTION_VIEW = "solution.view";
    /** 查看排行榜 / OJ 积分 / 天梯。游客默认可见。 */
    public static final String RANKING_VIEW = "ranking.view";
    /** 查看比赛列表 / 详情（公开部分）。游客默认可见。 */
    public static final String CONTEST_VIEW = "contest.view";
    /** 查看训练题单（公开题单）。游客默认可见。 */
    public static final String TRAINING_VIEW = "training.view";
    /** 查看商城商品列表。游客默认可见。 */
    public static final String SHOP_VIEW = "shop.view";
    /** 读取站点公开配置（站点名 / 文案 / 状态 / 友链）。游客默认可见。 */
    public static final String SETTINGS_VIEW = "settings.view";
    /** 访问分享链接下载（/api/s/{token}）。游客默认可见。 */
    public static final String SHARE_VIEW = "share.view";

    // ---------------- 做题（登录 + 实名） ----------------
    /** 提交代码评测 / 自测运行。 */
    public static final String PROBLEM_SUBMIT = "problem.submit";
    /** 查看自己的提交记录 / 详情。 */
    public static final String RECORD_VIEW_SELF = "record.view.self";

    // ---------------- 社区（登录） ----------------
    /** 举报内容（帖子 / 题解 / 用户等）。 */
    public static final String CONTENT_REPORT = "content.report";

    // ---------------- 个人（登录） ----------------
    /** 查看 / 修改个人信息（头像、签名、提交记录公开开关）。 */
    public static final String ME_PROFILE = "me.profile";
    /** 管理我的文件 / 个人界面偏好。 */
    public static final String ME_FILES = "me.files";
    /** 查看我的哇点余额 / 流水。 */
    public static final String COIN_VIEW = "coin.view";
    /** 哇点兑换（兑换 AI 次数 / 商品等）。 */
    public static final String COIN_EXCHANGE = "coin.exchange";
    /** 每日签到（求签）。 */
    public static final String CHECKIN_USE = "checkin.use";
    /** 提交实名认证。游客也需可提交（注册后即用）。 */
    public static final String REALNAME_SUBMIT = "realname.submit";
    /** 修改自己的密码。 */
    public static final String PASSWORD_CHANGE = "password.change";

    // ---------------- 比赛 / 训练 / 班级（登录） ----------------
    /** 参加比赛 / 报名。 */
    public static final String CONTEST_PARTICIPATE_STUDENT = "contest.participate.student";
    /** 学习训练题单（学生视角，含私有题单）。 */
    public static final String TRAINING_LEARN = "training.learn";
    /** 我的班级（学生视角）。 */
    public static final String CLAZZ_SELF = "clazz.self";

    // ---------------- 题目 ----------------
    /** 出题（新建题目）。 */
    public static final String PROBLEM_CREATE = "problem.create";
    /** 编辑自己创建的题目。 */
    public static final String PROBLEM_EDIT_OWN = "problem.edit.own";
    /** 编辑任意题目（管理员专属）。 */
    public static final String PROBLEM_EDIT_ANY = "problem.edit.any";
    /** 删除题目（教师/管理员；结合 owner 判定，实际只能删自己的题，除非另有 {@link #PROBLEM_EDIT_ANY}）。 */
    public static final String PROBLEM_DELETE = "problem.delete";
    /** 删除<strong>自己创建</strong>的题目（阶段33 新增：不授予全量删除能力，仅可删自己的题）。 */
    public static final String PROBLEM_DELETE_OWN = "problem.delete.own";
    /** 测试数据上传/管理。 */
    public static final String PROBLEM_DATA = "problem.data";
    /** SPJ checker 上传/配置。 */
    public static final String PROBLEM_CHECKER = "problem.checker";
    /** 给题目标打标签（题目侧）。 */
    public static final String PROBLEM_TAG = "problem.tag";
    /** 标签定义增删改（全局标签管理，管理员专属）。 */
    public static final String PROBLEM_TAG_MANAGE = "problem.tag.manage";
    /** 查看非公开题目 / 员工可见信息（privileged 标志）。 */
    public static final String PROBLEM_VIEW_STAFF = "problem.view.staff";

    // ---------------- 比赛 / 作业 ----------------
    /** 创建比赛/作业。 */
    public static final String CONTEST_CREATE = "contest.create";
    /** 编辑自己创建的比赛。 */
    public static final String CONTEST_EDIT_OWN = "contest.edit.own";
    /** 编辑任意比赛（管理员专属）。 */
    public static final String CONTEST_EDIT_ANY = "contest.edit.any";
    /** 删除比赛。 */
    public static final String CONTEST_DELETE = "contest.delete";
    /** 管理参与者（报名名单/批量加人）。 */
    public static final String CONTEST_PARTICIPANT = "contest.participant";
    /** 查看非公开比赛 / 比赛内提交放宽（privileged 标志）。 */
    public static final String CONTEST_VIEW_STAFF = "contest.view.staff";
    /**
     * 比赛进行中查看实时榜单（不适用于封榜 / OI 整榜隐藏）。
     *
     * <p>从 {@link #CONTEST_VIEW_STAFF} 拆出的专用权限：
     * 拥有此权限的人无视封榜与 OI 整榜隐藏，随时可看实时榜单。
     * 默认只授予教师与管理层，「比赛管理员」等预设**不包含**此权限，
     * 避免普通管理角色在赛时看到榜单。</p>
     */
    public static final String CONTEST_RANKING_STAFF = "contest.ranking.staff";

    // ---------------- 训练题单 ----------------
    /** 创建训练题单。 */
    public static final String TRAINING_CREATE = "training.create";
    /** 编辑自己创建的题单。 */
    public static final String TRAINING_EDIT_OWN = "training.edit.own";
    /** 编辑任意题单（管理员专属）。 */
    public static final String TRAINING_EDIT_ANY = "training.edit.any";
    /** 删除题单。 */
    public static final String TRAINING_DELETE = "training.delete";
    /** 查看非公开题单 / 员工视角（privileged 标志）。 */
    public static final String TRAINING_VIEW_STAFF = "training.view.staff";

    // ---------------- 训练计划（train，P1 重建） ----------------
    /** 训练计划管理：建/改/生效自己的训练计划（教师起）。 */
    public static final String TRAIN_MANAGE = "train.manage";
    /** 查看训练计划（员工视角，可看他人计划；教师起）。 */
    public static final String TRAIN_VIEW_STAFF = "train.view.staff";
    /** 授权教师使用站点共享 AI 配置（管理员专属）。 */
    public static final String TRAIN_AI_GRANT = "train.ai.grant";

    // ---------------- 班级 ----------------
    /** 创建班级。 */
    public static final String CLAZZ_CREATE = "clazz.create";
    /** 编辑自己创建的班级。 */
    public static final String CLAZZ_EDIT_OWN = "clazz.edit.own";
    /** 编辑任意班级（管理员专属）。 */
    public static final String CLAZZ_EDIT_ANY = "clazz.edit.any";
    /** 删除班级。 */
    public static final String CLAZZ_DELETE = "clazz.delete";
    /** 管理班级成员（批量加人/移除他人）。 */
    public static final String CLAZZ_MEMBER = "clazz.member";
    /** 查看班级非公开信息 / 员工视角（privileged 标志）。 */
    public static final String CLAZZ_VIEW_STAFF = "clazz.view.staff";

    // ---------------- 文件 / 图床（135） ----------------
    /** 上传文件（图片）；所有登录用户（学生仅需登录即可贴图）。 */
    public static final String FILE_UPLOAD = "file.upload";
    /** 文件管理（列表 / 软删）；管理员专属。 */
    public static final String FILE_MANAGE = "file.manage";

    // ---------------- 公告 ----------------
    /** 公告增删改/发布/置顶。 */
    public static final String ANNOUNCEMENT_MANAGE = "announcement.manage";

    // ---------------- 横幅 ----------------
    /** 首页横幅增删改（teacher 起）。 */
    public static final String BANNER_MANAGE = "banner.manage";

    // ---------------- 友链 ----------------
    /** 友情链接增删改（管理员起）。 */
    public static final String LINK_MANAGE = "link.manage";

    // ---------------- 站点工具 ----------------
    /** 站点工具（首页右侧栏）增删改（管理员）。 */
    public static final String TOOL_MANAGE = "tool.manage";

    // ---------------- 内容审核 / 举报 ----------------
    /** 查看并处理举报、软删被举报内容（teacher 起）。 */
    public static final String CONTENT_MODERATE = "content.moderate";

    // ---------------- 讨论 ----------------
    /** 发帖 / 回复（所有登录用户）。 */
    public static final String DISCUSS_POST = "discuss.post";
    /** 讨论版主操作：删帖 / 置顶 / 精华 / 锁定（teacher 起）。 */
    public static final String DISCUSS_MODERATE = "discuss.moderate";

    // ---------------- 题解 ----------------
    /** 发布题解（所有登录用户）。 */
    public static final String SOLUTION_POST = "solution.post";
    /** 题解管理：删除 / 编辑任意题解（teacher 起）。 */
    public static final String SOLUTION_MODERATE = "solution.moderate";
    public static final String SOLUTION_REVIEW_CAMPUS = "solution.review.campus";
    public static final String PROBLEM_CONTRIBUTE_CAMPUS = "problem.contribute.campus";
    public static final String PROBLEM_DATA_CAMPUS = "problem.data.campus";
    public static final String RECORD_REJUDGE_CAMPUS = "record.rejudge.campus";
    public static final String DISCUSS_REVIEW_CAMPUS = "discuss.review.campus";
    public static final String CONTENT_REVIEW_CAMPUS = "content.review.campus";
    public static final String STUDENT_COMMUNITY_ASSIGN = "student.community.assign";

    // ---------------- 提交记录 ----------------
    /** 查看他人提交 / 全量提交（privileged 标志）。 */
    public static final String RECORD_VIEW_STAFF = "record.view.staff";

    // ---------------- 进度看板 ----------------
    /** 学生进度看板（班级概览 / 训练矩阵 / 学生详情）。teacher 起，admin 继承。 */
    public static final String STATS_VIEW = "stats.view";

    // ---------------- 哇点 / 商城 ----------------
    /** 手动增减哇点（管理员专属）。 */
    public static final String COIN_ADJUST = "coin.adjust";
    /** 批量发币。 */
    public static final String COIN_BATCH = "coin.batch";
    /** 商品/订单管理。 */
    public static final String COIN_MANAGE = "coin.manage";
    /** 查看全员哇点总览（当前/累计 + 各人流水）。教师与管理员可用。 */
    public static final String COIN_OVERVIEW = "coin.overview";

    // ---------------- 徽章 ----------------
    /** 自定义徽章管理：新建/编辑/删除徽章、手动授予/收回（管理员专属）。 */
    public static final String BADGE_MANAGE = "badge.manage";

    // ---------------- 私信 / 答疑 ----------------
    /** 发送私信（所有登录用户）。 */
    public static final String MESSAGE_SEND = "message.send";

    // ---------------- 私信管理 / 禁言（阶段99，管理员专属） ----------------
    /** 查看全部私信（管理员专属）。 */
    public static final String PM_VIEW = "pm.view";
    /** 删除（软删）私信（管理员专属）。 */
    public static final String PM_DELETE = "pm.delete";
    /** 恢复（撤销软删）私信（管理员专属）。 */
    public static final String PM_RESTORE = "pm.restore";
    /** 禁言用户（管理员专属）。 */
    public static final String MUTE_APPLY = "mute.apply";
    /** 解除用户禁言（管理员专属）。 */
    public static final String MUTE_LIFT = "mute.lift";
    /** 查看禁言记录（管理员专属）。 */
    public static final String MUTE_VIEW = "mute.view";

    // ---------------- 敏感词 / 内容过滤（阶段「敏感词过滤 + 自动禁言」，管理员专属） ----------------
    /** 敏感词库 / 策略 / 命中日志管理（管理员专属）。 */
    public static final String SENSITIVE_MANAGE = "system.sensitive";

    // ---------------- AI 答疑 ----------------
    /** 使用 AI 答疑助手（所有登录用户）。 */
    public static final String AI_USE = "ai.use";

    /** AI 对话管理：查看全部用户的 AI 会话 / 消息，软删会话（阶段163，管理员专属）。 */
    public static final String AI_MANAGE = "ai.manage";

    // ---------------- 云剪贴板（157 后台管理，管理员专属） ----------------
    /** 云剪贴板后台管理：查看任意条目（含私有）/ 编辑 / 删除（管理员专属）。 */
    public static final String PASTE_MANAGE = "paste.manage";

    // ---------------- 用户 / 系统（预留，当前无对应接口） ----------------
    /** 查看用户 / 名册（只读；阶段33 新增，管理接口拆成 view/manage 两级）。 */
    public static final String USER_VIEW = "user.view";
    /** 用户管理（禁用/改密/改角色，管理员专属）。 */
    public static final String USER_MANAGE = "user.manage";
    /** 分配学生角色（教师级：只能给学生分配学生级角色，不能升权）。 */
    public static final String USER_ROLE_ASSIGN = "user.role.assign";
    /** 年级分组（管理员专属）。 */
    public static final String USER_GROUP = "user.group";
    /** 系统设置（管理员专属）。 */
    public static final String SYSTEM_SETTING = "system.setting";
    public static final String LADDER_MANAGE = "ladder.manage";
    /** 审计日志（管理员专属）。 */
    public static final String SYSTEM_AUDIT = "system.audit";
    /** 数据库备份 / 下载 / 删除 / 恢复（管理员专属；阶段100「便于网站管理」）。 */
    public static final String SYSTEM_BACKUP = "system.backup";
    /** 运行监控面板（JVM / CPU / 内存 / 磁盘 / 连接池；管理员专属；阶段100）。 */
    public static final String SYSTEM_MONITOR = "system.monitor";
    /** 更新日志管理（管理员专属）。 */
    public static final String SYSTEM_CHANGELOG = "system.changelog";
    /** 重判（管理员专属）。 */
    public static final String JUDGE_REJUDGE = "judge.rejudge";
    public static final String CONTEST_REJUDGE_CAMPUS = "contest.rejudge.campus";

    // ---------------- 角色 / 权限管理（阶段31） ----------------
    /** 角色管理：新建/编辑/删除角色、给用户分配角色（管理员专属）。 */
    public static final String ROLE_MANAGE = "role.manage";

    // ---------------- 实名认证 / 年级字典（阶段49） ----------------
    /** 实名认证审核：查看待审列表、通过 / 拒绝实名申请（管理员专属）。 */
    public static final String REALNAME_REVIEW = "realname.review";
    public static final String AWARD_REVIEW = "award.review";
    public static final String AWARD_REVIEW_SCHOOL = "award.review.school";
    /** 年级字典管理：新建 / 编辑 / 删除年级（管理员专属）。 */
    public static final String GRADE_MANAGE = "grade.manage";

    // ---------------- 身份标识（阶段55） ----------------
    /**
     * 教师身份标识：持有者可查看<b>他人</b>真实姓名（{@code identity.teacher}）。
     *
     * <p>仅控制「能否看到别人的真实姓名」（自己的真名始终可见，不受限）。
     * 判定统一走 {@link RolePermissions#canSeeRealname(java.util.Set)}，不要各处散写。</p>
     */
    public static final String IDENTITY_TEACHER = "identity.teacher";
    /**
     * 管理员身份标识：持有者可查看<b>他人</b>真实姓名（{@code identity.admin}）。
     *
     * <p>与 {@link #IDENTITY_TEACHER} 同样用于「能否看到别人的真实姓名」；
     * 管理员天然持有本点（见 {@link RolePermissions}）。判定统一走
     * {@link RolePermissions#canSeeRealname(java.util.Set)}。</p>
     */
    public static final String IDENTITY_ADMIN = "identity.admin";

    // ---------------- 个性化学习规划（plan，B1 地基） ----------------
    /** 学生端学习规划（今日任务 / 我的知识点地图）；登录实名用户默认持有，PathPerms 注册 /api/plan/**。 */
    public static final String PLAN_USE = "plan.use";
    /** 知识点维护 / 标签导入（教师起）。 */
    public static final String PLAN_KP_MANAGE = "plan.kp.manage";
    /** 题目标注（知识点 + 难度；教师起）。 */
    public static final String PLAN_LABEL_MANAGE = "plan.label.manage";
    /** 上课勾选（教师起；fcm 普通教师持有）。 */
    public static final String PLAN_TEACH_MANAGE = "plan.teach.manage";
    /** 看板 / 掌握表 / 学生明细（教师起；fcm 普通教师持有）。 */
    public static final String PLAN_BOARD_VIEW = "plan.board.view";
    /** 手动改状态 / 批量设起点（管理员专属；fcm 不授予，仅 Owner/admin）。 */
    public static final String PLAN_STATE_MANAGE = "plan.state.manage";
    public static final String RECORD_SCORE_MANAGE = "record.score.manage";
    public static final String RECORD_SCORE_MANAGE_CAMPUS = "record.score.manage.campus";
    public static final String ANTI_AI_VIEW = "antiai.view";
    public static final String ANTI_AI_MARK = "antiai.mark";
    public static final String ANTI_AI_REVOKE = "antiai.revoke";
    /** 处理「AI 作弊全班通报待确认」（班主任确认是否通报 / 是否点名） */
    public static final String ANTI_AI_BROADCAST = "antiai.broadcast";
    public static final String FORCE_NOTICE_SEND = "force.notice.send";
    public static final String FORCE_NOTICE_ALL = "force.notice.all";

    // ================= 校区（多校区改造 P1，2026-12-25） =================
    //
    // 口径：现有 staff 级权限点默认解释为「本校区」；跨校区（校级）能力由下列 *.school 点授予。
    // owner / 系统号恒可跨校区（见 clazz/CampusScope）。

    /** 校区设置：新建 / 编辑 / 删除 / 停用校区（admin 专属）。 */
    public static final String CAMPUS_MANAGE = "campus.manage";

    /** 校级：跨校区查看题目（题面 / 测试数据 / 标准答案）。 */
    public static final String PROBLEM_VIEW_SCHOOL = "problem.view.school";
    /** 校区级：编辑 / 删除<b>本校区</b>任意题目（非自己出的题）。 */
    public static final String PROBLEM_EDIT_CAMPUS = "problem.edit.campus";

    /** 校级：跨校区查看比赛 / 作业（含非公开）。 */
    public static final String CONTEST_VIEW_SCHOOL = "contest.view.school";
    /** 校级：跨校区查看训练题单（含非公开）。 */
    public static final String TRAINING_VIEW_SCHOOL = "training.view.school";

    /** 校级：跨校区查看学生提交记录与源码。 */
    public static final String RECORD_VIEW_SCHOOL = "record.view.school";

    /** 校级：编辑 / 删除任意校区的比赛与作业（联考）。 */
    public static final String CONTEST_EDIT_SCHOOL = "contest.edit.school";
    /** 校级：编辑 / 删除任意校区的教学班。 */
    public static final String CLAZZ_EDIT_SCHOOL = "clazz.edit.school";
    /** 校级：编辑 / 删除任意校区的训练题单。 */
    public static final String TRAINING_EDIT_SCHOOL = "training.edit.school";

    /** 校级：审核任意校区的实名申请。 */
    public static final String REALNAME_REVIEW_SCHOOL = "realname.review.school";
    /** 校级：维护任意校区的年级字典。 */
    public static final String GRADE_MANAGE_SCHOOL = "grade.manage.school";

    /** 校级：查看任意校区的学情进度看板。 */
    public static final String STATS_VIEW_SCHOOL = "stats.view.school";
    /** 校级：查看 / 管理任意校区的用户。 */
    public static final String USER_VIEW_SCHOOL = "user.view.school";
    public static final String USER_MANAGE_SCHOOL = "user.manage.school";

    /** 校级：发布全校公告 / 横幅。 */
    public static final String ANNOUNCEMENT_MANAGE_SCHOOL = "announcement.manage.school";
    /** 校级：处理任意校区的举报 / 讨论 / 题解 / 哇点。 */
    public static final String CONTENT_MODERATE_SCHOOL = "content.moderate.school";
    public static final String DISCUSS_MODERATE_SCHOOL = "discuss.moderate.school";
    public static final String SOLUTION_MODERATE_SCHOOL = "solution.moderate.school";
    public static final String COIN_ADJUST_SCHOOL = "coin.adjust.school";
    public static final String COIN_BATCH_SCHOOL = "coin.batch.school";
}
