package com.ojtime.web.auth.perm;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 角色 → 权限点集合（<b>唯一改动点</b>：将来改默认包、加角色只动这里）。
 *
 * <p>历史沿革：改造前角色由 {@code users.permission} 数字硬编码映射到权限点
 * （{@code >= 100} 管理员 / {@code >= 10} 教师 / 其余学生）。<b>档位体系已废除</b>，
 * 现在的权限完全来自用户所属角色的权限点并集（见 {@code RolePermissionResolver}）。
 * 下表仅作为常量定义与「枚举集合」使用：</p>
 * <ul>
 *   <li>{@code ADMIN}：管理员全集（= 教师包 ∪ 管理员专属点）</li>
 *   <li>{@code TEACHER}：教师预设包</li>
 *   <li>{@code STUDENT}：全员可达的点（发帖/题解/私信/AI/上传文件）</li>
 * </ul>
 *
 * <p><b>阶段48（本次）</b>：档位体系已彻底废除 —— 权限完全由「角色 + 权限点」决定。
 * 本类保留常量表与 {@link #of(Integer)}（供常量定义、{@link OwnerRegistry#fullPermissions()}
 * 与单元测试使用），但 {@code effectivePermissions} 不再调用它做回退。
 * 新增 {@link #staffKeys()} / {@link #isStaff(Set)} / {@link #isAdmin(Set)} 作为
 * 「教师及以上」「管理员专属」的<b>权限点级</b>判定（替代旧 {@code permission >= 10/100}）。</p>
 *
 * <p><b>等价性说明</b>：teacher 集合精确对应改造前所有 {@code permission >= 10} 的能力；
 * admin 集合 = teacher ∪（管理员专属点），精确对应 {@code permission >= 100} 的能力。
 * 其中 {@code coin.batch} / {@code coin.manage} 归入 teacher 集合，是因为改造前
 * {@code CoinService.batchAdjust} 与 {@code ShopService} 的商品管理均为 {@code permission >= 10}
 * （教师即可批量发币、管理商城商品），必须原样保留；标签定义的增删改
 * （{@code TagService}）为 {@code permission >= 100}，故新增管理员专属点
 * {@link PermKeys#PROBLEM_TAG_MANAGE} 承载，{@link PermKeys#PROBLEM_TAG} 仍为教师级（给题打标签）。</p>
 */
public final class RolePermissions {

    private RolePermissions() {
    }

    /** 教师预设包（= 改造前 permission >= 10 的全部能力）。 */
    private static final Set<String> TEACHER = buildTeacher();

    /** 管理员专属点（= 改造前 permission >= 100 才有的额外能力）。 */
    private static final Set<String> ADMIN_ONLY = buildAdminOnly();

    /** 管理员预设包 = 教师包 ∪ 管理员专属点。 */
    private static final Set<String> ADMIN = buildAdmin();

    /** 学生：全员可达点（发帖/回复、发布题解、发私信、AI 答疑、上传文件）。 */
    private static final Set<String> STUDENT = buildStudent();

    /**
     * 游客（未登录访问者）：仅浏览类 + 实名提交。
     *
     * <p>游客不是数据库角色，而是「未登录」时后端注入的虚拟权限集；
     * 由 {@code PathPerms} / {@code SecurityConfig} 在匿名请求上使用。</p>
     */
    private static final Set<String> GUEST = buildGuest();

    private static Set<String> buildGuest() {
        Set<String> s = new LinkedHashSet<>();
        s.add(PermKeys.PROBLEM_VIEW);
        s.add(PermKeys.ANNOUNCEMENT_VIEW);
        s.add(PermKeys.DISCUSS_VIEW);
        s.add(PermKeys.SOLUTION_VIEW);
        s.add(PermKeys.RANKING_VIEW);
        s.add(PermKeys.CONTEST_VIEW);
        s.add(PermKeys.TRAINING_VIEW);
        s.add(PermKeys.SHOP_VIEW);
        s.add(PermKeys.SETTINGS_VIEW);
        s.add(PermKeys.SHARE_VIEW);
        // 注册后需能提交实名（登录/注册接口本身单独放行）
        s.add(PermKeys.REALNAME_SUBMIT);
        return Collections.unmodifiableSet(s);
    }

    /** 游客权限点集合（只读）。 */
    public static Set<String> guestKeys() {
        return GUEST;
    }

    /**
     * 员工（教师及以上）级权限点全集 = 教师包去掉「全员可达的点」。
     *
     * <p>用于替代旧的 {@code permission >= 10} 判定。注意<b>不能</b>直接用
     * {@link #TEACHER}：学生集合是教师集合的子集（{@code STUDENT ⊂ TEACHER}），
     * 用「与 TEACHER 有交集」会把纯学生误判为员工。故必须先用学生全员点做差集。</p>
     */
    private static final Set<String> STAFF = buildStaff();

    private static Set<String> buildStudent() {
        Set<String> s = new LinkedHashSet<>();
        // 全站讨论区：所有登录用户均可发帖/回复
        s.add(PermKeys.DISCUSS_POST);
        // 题解：所有登录用户均可发布
        s.add(PermKeys.SOLUTION_POST);
        // 私信：所有登录用户均可发送
        s.add(PermKeys.MESSAGE_SEND);
        // AI 答疑：所有登录用户均可使用
        s.add(PermKeys.AI_USE);
        // 135 文件/图床：所有登录用户均可传图（学生交作业/截图提问）
        s.add(PermKeys.FILE_UPLOAD);
        // === 统一 RBAC（学生侧）新增点 ===
        // 浏览类（游客也有；学生当然有）
        s.add(PermKeys.PROBLEM_VIEW);
        s.add(PermKeys.ANNOUNCEMENT_VIEW);
        s.add(PermKeys.DISCUSS_VIEW);
        s.add(PermKeys.SOLUTION_VIEW);
        s.add(PermKeys.RANKING_VIEW);
        s.add(PermKeys.CONTEST_VIEW);
        s.add(PermKeys.TRAINING_VIEW);
        s.add(PermKeys.SHOP_VIEW);
        s.add(PermKeys.SETTINGS_VIEW);
        s.add(PermKeys.SHARE_VIEW);
        // 做题
        s.add(PermKeys.PROBLEM_SUBMIT);
        s.add(PermKeys.RECORD_VIEW_SELF);
        // 社区
        s.add(PermKeys.CONTENT_REPORT);
        // 个人
        s.add(PermKeys.ME_PROFILE);
        s.add(PermKeys.ME_FILES);
        s.add(PermKeys.COIN_VIEW);
        s.add(PermKeys.COIN_EXCHANGE);
        s.add(PermKeys.CHECKIN_USE);
        s.add(PermKeys.REALNAME_SUBMIT);
        s.add(PermKeys.PASSWORD_CHANGE);
        // 比赛 / 训练 / 班级（学生视角）
        s.add(PermKeys.CONTEST_PARTICIPATE_STUDENT);
        s.add(PermKeys.TRAINING_LEARN);
        s.add(PermKeys.CLAZZ_SELF);
        // 个性化学习规划·学生端（今日任务 / 我的知识点地图），登录实名用户默认持有
        s.add(PermKeys.PLAN_USE);
        return Collections.unmodifiableSet(s);
    }

    private static Set<String> buildStaff() {
        Set<String> s = new LinkedHashSet<>(TEACHER);
        s.removeAll(STUDENT);
        s.remove(PermKeys.RECORD_SCORE_MANAGE);
        s.remove(PermKeys.FORCE_NOTICE_SEND);
        return Collections.unmodifiableSet(s);
    }

    private static Set<String> buildTeacher() {
        Set<String> s = new LinkedHashSet<>();
        // 题目
        s.add(PermKeys.PROBLEM_CREATE);
        s.add(PermKeys.PROBLEM_EDIT_OWN);
        s.add(PermKeys.PROBLEM_DELETE);
        // 阶段33：删除「自己的」题目。教师本就有 problem.delete（再经 owner 判定后实际只能删自己的题），
        // 这里显式授予删除自己的题，行为与改造前逐项一致（教师无 problem.edit.any）。
        s.add(PermKeys.PROBLEM_DELETE_OWN);
        s.add(PermKeys.PROBLEM_DATA);
        s.add(PermKeys.PROBLEM_CHECKER);
        s.add(PermKeys.PROBLEM_TAG);
        s.add(PermKeys.PROBLEM_VIEW_STAFF);
        // 比赛 / 作业
        s.add(PermKeys.CONTEST_CREATE);
        s.add(PermKeys.CONTEST_EDIT_OWN);
        s.add(PermKeys.CONTEST_DELETE);
        s.add(PermKeys.CONTEST_PARTICIPANT);
        s.add(PermKeys.CONTEST_VIEW_STAFF);
        // 赛时看实时榜单：只给教师/管理层，比赛管理员等预设不包含
        s.add(PermKeys.CONTEST_RANKING_STAFF);
        // 训练题单
        s.add(PermKeys.TRAINING_CREATE);
        s.add(PermKeys.TRAINING_EDIT_OWN);
        s.add(PermKeys.TRAINING_DELETE);
        s.add(PermKeys.TRAINING_VIEW_STAFF);
        // 训练计划（train，P1 重建；教师起）
        s.add(PermKeys.TRAIN_MANAGE);
        s.add(PermKeys.TRAIN_VIEW_STAFF);
        // 班级
        s.add(PermKeys.CLAZZ_CREATE);
        s.add(PermKeys.CLAZZ_EDIT_OWN);
        s.add(PermKeys.CLAZZ_DELETE);
        s.add(PermKeys.CLAZZ_MEMBER);
        s.add(PermKeys.CLAZZ_VIEW_STAFF);
        // 公告
        s.add(PermKeys.ANNOUNCEMENT_MANAGE);
        // 横幅（teacher 起）
        s.add(PermKeys.BANNER_MANAGE);
        // 内容审核 / 举报处理（teacher 起）
        s.add(PermKeys.CONTENT_MODERATE);
        // 分配学生角色（教师可给学生分配学生级角色）
        s.add(PermKeys.USER_ROLE_ASSIGN);
        // 讨论 / 题解（教师可发帖；并拥有版主操作）
        s.add(PermKeys.DISCUSS_POST);
        s.add(PermKeys.DISCUSS_MODERATE);
        s.add(PermKeys.SOLUTION_POST);
        s.add(PermKeys.SOLUTION_MODERATE);
        // 私信（教师同样可发）
        s.add(PermKeys.MESSAGE_SEND);
        // AI 答疑（教师同样可用）
        s.add(PermKeys.AI_USE);
        // 提交记录
        s.add(PermKeys.RECORD_VIEW_STAFF);
        s.add(PermKeys.RECORD_SCORE_MANAGE);
        s.add(PermKeys.FORCE_NOTICE_SEND);
        // 防AI作弊：班主任确认本班「是否通报 / 是否点名」（L3 升级前询问）
        s.add(PermKeys.ANTI_AI_BROADCAST);
        // 进度看板（教师可看自己所带班级的学生进度）
        s.add(PermKeys.STATS_VIEW);
        // 哇点 / 商城（改造前为 permission >= 10，教师即可）
        s.add(PermKeys.COIN_BATCH);
        s.add(PermKeys.COIN_MANAGE);
        // 哇点总览（查看全员哇点 + 各人流水；教师/管理员）
        s.add(PermKeys.COIN_OVERVIEW);
        // 阶段55：身份标识 —— 教师天然可见他人真名（identity.teacher 属于 STAFF 的一部分，可接受，教师本就在 STAFF 里）
        s.add(PermKeys.IDENTITY_TEACHER);
        // 多校区改造 R3：实名审核下放给教师（站长 2026-12-25 拍板）。
        // 校区级 = 本校区；普通教师没有 clazz.edit.any/.school，RealnameService 会再按「本人所带班级」收窄。
        s.add(PermKeys.REALNAME_REVIEW);
        // 多校区改造：校区级可改本校区任意题目（与 scripts/campus-roles-recompute.sql 一致）
        s.add(PermKeys.PROBLEM_EDIT_CAMPUS);
        // 135 文件/图床：教师同样可传图（学生包已含，此处显式保证 TEACHER ⊇ STUDENT）
        s.add(PermKeys.FILE_UPLOAD);
        // 个性化学习规划·教师端：知识点维护 / 题目标注 / 上课勾选 / 看板。
        // 注意 plan.state.manage（手动改状态/批量设起点）不入教师包，仅管理员（见 buildAdminOnly），
        // fcm 普通教师的自定义角色只授 teach.manage + board.view（数据层配置，代码不放开 state.manage）。
        s.add(PermKeys.PLAN_KP_MANAGE);
        s.add(PermKeys.PLAN_LABEL_MANAGE);
        s.add(PermKeys.PLAN_TEACH_MANAGE);
        s.add(PermKeys.PLAN_BOARD_VIEW);
        // === 统一 RBAC：教师/管理员同样需要学生侧点（浏览/做题/个人），保证 TEACHER ⊇ STUDENT ===
        s.addAll(buildStudent());
        return Collections.unmodifiableSet(s);
    }

    private static Set<String> buildAdminOnly() {
        Set<String> s = new LinkedHashSet<>();
        s.add(PermKeys.PROBLEM_EDIT_ANY);
        s.add(PermKeys.PROBLEM_TAG_MANAGE);
        s.add(PermKeys.CONTEST_EDIT_ANY);
        s.add(PermKeys.TRAINING_EDIT_ANY);
        s.add(PermKeys.CLAZZ_EDIT_ANY);
        s.add(PermKeys.COIN_ADJUST);
        s.add(PermKeys.BADGE_MANAGE);
        s.add(PermKeys.LINK_MANAGE);
        // 站点工具（首页右侧栏）管理：管理员专属
        s.add(PermKeys.TOOL_MANAGE);
        // 阶段33：名册「只读」点（管理接口拆成 view/manage 两级）。
        // 改造前名册整体为 user.manage（管理员专属），教师本就无读名册能力，
        // 故 user.view 只加给管理员档，三档对外行为不变。
        s.add(PermKeys.USER_VIEW);
        s.add(PermKeys.USER_MANAGE);
        s.add(PermKeys.USER_GROUP);
        // 157 云剪贴板后台管理（管理员专属）
        s.add(PermKeys.PASTE_MANAGE);
        s.add(PermKeys.SYSTEM_SETTING);
        s.add(PermKeys.LADDER_MANAGE);
        s.add(PermKeys.SYSTEM_AUDIT);
        // 阶段198：更新日志管理（此前遗漏未入管理员专属包，导致 owner/admin 缺该点）
        s.add(PermKeys.SYSTEM_CHANGELOG);
        s.add(PermKeys.JUDGE_REJUDGE);
        // 阶段100「便于网站管理」：备份 / 恢复可视化 + 运行监控面板（管理员专属）
        s.add(PermKeys.SYSTEM_BACKUP);
        s.add(PermKeys.SYSTEM_MONITOR);
        // 阶段31：角色管理（管理员专属）
        s.add(PermKeys.ROLE_MANAGE);
        // 阶段49：年级字典管理（管理员专属）
        // 注：realname.review 已下放给教师包（多校区改造 R3），不再算「管理员专属点」；
        // 管理员仍通过 TEACHER 包持有它。否则 isAdmin(教师) 会误判为 true。
        s.add(PermKeys.GRADE_MANAGE);
        // 阶段55：身份标识 —— 管理员天然可见他人真名（identity.admin）
        s.add(PermKeys.IDENTITY_ADMIN);
        // 训练计划（train，P1）：授权教师使用站点共享 AI（管理员专属）
        s.add(PermKeys.TRAIN_AI_GRANT);
        // 135 文件/图床：文件管理（列表 / 软删）管理员专属
        s.add(PermKeys.FILE_MANAGE);
        // 阶段99：私信管理 + 禁言（管理员专属）
        s.add(PermKeys.PM_VIEW);
        s.add(PermKeys.PM_DELETE);
        s.add(PermKeys.PM_RESTORE);
        s.add(PermKeys.MUTE_APPLY);
        s.add(PermKeys.MUTE_LIFT);
        s.add(PermKeys.MUTE_VIEW);
        // 阶段「敏感词过滤 + 自动禁言」：敏感词库 / 策略 / 命中日志（管理员专属）
        s.add(PermKeys.SENSITIVE_MANAGE);
        // 阶段163：AI 对话管理（查看全部用户会话 / 软删会话，管理员专属）
        s.add(PermKeys.AI_MANAGE);
        // 个性化学习规划：手动改状态 / 批量设起点（仅 Owner/admin；教师包不含）
        s.add(PermKeys.PLAN_STATE_MANAGE);
        // 校区（多校区改造 P1）：校级能力与校区设置仅管理员包持有；教师包不含（教师只做校区内的事）
        s.add(PermKeys.CAMPUS_MANAGE);
        s.add(PermKeys.PROBLEM_VIEW_SCHOOL);
        // 注：problem.edit.campus 已进教师包（校区级），不入管理员专属点（否则 isAdmin(教师) 误判）
        s.add(PermKeys.CONTEST_VIEW_SCHOOL);
        s.add(PermKeys.TRAINING_VIEW_SCHOOL);
        s.add(PermKeys.RECORD_VIEW_SCHOOL);
        s.add(PermKeys.CONTEST_EDIT_SCHOOL);
        s.add(PermKeys.CLAZZ_EDIT_SCHOOL);
        s.add(PermKeys.TRAINING_EDIT_SCHOOL);
        s.add(PermKeys.REALNAME_REVIEW_SCHOOL);
        s.add(PermKeys.GRADE_MANAGE_SCHOOL);
        s.add(PermKeys.STATS_VIEW_SCHOOL);
        s.add(PermKeys.USER_VIEW_SCHOOL);
        s.add(PermKeys.USER_MANAGE_SCHOOL);
        s.add(PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL);
        s.add(PermKeys.CONTENT_MODERATE_SCHOOL);
        s.add(PermKeys.DISCUSS_MODERATE_SCHOOL);
        s.add(PermKeys.SOLUTION_MODERATE_SCHOOL);
        s.add(PermKeys.COIN_ADJUST_SCHOOL);
        s.add(PermKeys.COIN_BATCH_SCHOOL);
        return Collections.unmodifiableSet(s);
    }

    private static Set<String> buildAdmin() {
        Set<String> s = new LinkedHashSet<>(TEACHER);
        s.addAll(ADMIN_ONLY);
        s.add(PermKeys.CONTEST_REJUDGE_CAMPUS);
        s.add(PermKeys.RECORD_SCORE_MANAGE_CAMPUS);
        s.add(PermKeys.SOLUTION_REVIEW_CAMPUS);
        s.add(PermKeys.PROBLEM_CONTRIBUTE_CAMPUS);
        s.add(PermKeys.PROBLEM_DATA_CAMPUS);
        s.add(PermKeys.RECORD_REJUDGE_CAMPUS);
        s.add(PermKeys.DISCUSS_REVIEW_CAMPUS);
        s.add(PermKeys.CONTENT_REVIEW_CAMPUS);
        s.add(PermKeys.STUDENT_COMMUNITY_ASSIGN);
        s.add(PermKeys.AWARD_REVIEW);
        s.add(PermKeys.AWARD_REVIEW_SCHOOL);
        s.add(PermKeys.FORCE_NOTICE_ALL);
        s.add(PermKeys.ANTI_AI_REVOKE);
        s.add(PermKeys.ANTI_AI_MARK);
        s.add(PermKeys.ANTI_AI_VIEW);
        s.add(PermKeys.ANTI_AI_BROADCAST);
        return Collections.unmodifiableSet(s);
    }

    /**
     * 是否为「全员可达（非管理类）」权限点：即学生默认包内的点
     * （{@link #STUDENT}：发帖/回复、发布题解、发私信、AI 答疑）。
     *
     * <p>用于 {@code /api/admin/**} 的 URL 级闸门判定：一个用户只要持有
     * <b>任意一个</b>非全员可达的权限点，即视为「管理类用户」，可放行到控制器；
     * 具体接口再由各自的 {@link PermissionService#require} 精确判定。这样纯学生
     * （仅这些全员点）在 URL 层即被拒，而自定义角色用户可按其所授权限点访问。</p>
     */
    public static boolean isUniversal(String key) {
        return key != null && STUDENT.contains(key);
    }

    /** 员工（教师及以上）级权限点集合（只读）= {@link #TEACHER} − {@link #STUDENT}。 */
    public static Set<String> staffKeys() {
        return STAFF;
    }

    /**
     * 权限点集合是否具备「员工（教师及以上）」能力 = 与 {@link #staffKeys()} 有交集。
     *
     * <p><b>与改造前 {@code permission >= 10} 等价</b>：改造前教师/管理员档的能力集
     * 恰好含有全部员工级权限点（{@code STAFF ⊂ TEACHER}），而学生档只有全员点
     * （与 {@code STAFF} 无交集）。自定义角色按实际授予的权限点判定。</p>
     *
     * @param permissions 有效权限点集合（可为 null）
     */
    public static boolean isStaff(Set<String> permissions) {
        if (permissions == null || permissions.isEmpty()) {
            return false;
        }
        for (String p : permissions) {
            if (STAFF.contains(p)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 站点管理员判定，用于需要站点级管理身份的旧入口。
     *
     * @param permissions 有效权限点集合（可为 null）
     */
    public static boolean isAdmin(Set<String> permissions) {
        return permissions != null && (permissions.contains(PermKeys.IDENTITY_ADMIN)
                || permissions.contains(PermKeys.ROLE_MANAGE)
                || permissions.contains(PermKeys.SYSTEM_SETTING));
    }

    /**
     * 权限点集合是否可查看<b>他人</b>真实姓名（阶段55「身份标识」）。
     *
     * <p>判定口径：持有 {@link PermKeys#IDENTITY_TEACHER}（教师身份）或
     * {@link PermKeys#IDENTITY_ADMIN}（管理员身份）任一即可。
     * <b>不包含</b>「看自己」的判断——看自己始终可见真名，由调用方
     * （{@code RealnameMasker}）在 targetId 等于查看者时短路放行。</p>
     *
     * <p>匿名 / 无权限点（含 null、空集）→ {@code false}。</p>
     *
     * @param permissions 有效权限点集合（可为 null）
     */
    public static boolean canSeeRealname(Set<String> permissions) {
        if (permissions == null || permissions.isEmpty()) {
            return false;
        }
        return permissions.contains(PermKeys.IDENTITY_TEACHER)
                || permissions.contains(PermKeys.IDENTITY_ADMIN);
    }

    /**
     * 档位（permission 数字）→ 权限点集合。
     *
     * <p><b>遗留方法（阶段48 起不再用于鉴权）</b>：废除档位后本方法仅供
     * {@link OwnerRegistry#fullPermissions()}（取管理员 100 档全集）与常量/单元测试使用。
     * 鉴权链路（{@code effectivePermissions}）不再调用它做回退。</p>
     *
     * @param permission 0=学生 10=教师 100=管理员（与旧 {@code users.permission} 一致）
     * @return 只读集合，永不为 null
     */
    public static Set<String> of(Integer permission) {
        int p = permission == null ? 0 : permission;
        if (p >= 100) {
            return ADMIN;
        }
        if (p >= 10) {
            return TEACHER;
        }
        return STUDENT;
    }
}
