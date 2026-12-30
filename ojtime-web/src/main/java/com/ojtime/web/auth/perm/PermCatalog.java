package com.ojtime.web.auth.perm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 权限点「目录」元数据（阶段31）：给每个权限点补上中文名与所属分组，
 * 供前端「角色管理」页按分组勾选渲染，以及 {@code GET /api/admin/permissions} 返回。
 *
 * <p>这里只做「展示元数据」，与 {@link PermKeys} / {@link RolePermissions} 是两回事：
 * 前者决定「长什么样」，后者决定「谁有什么」。新增权限点时两处都要动。</p>
 */
public final class PermCatalog {

    private PermCatalog() {
    }

    /** 单个权限点：key + 中文名。 */
    public record PermItem(String key, String label) {
    }

    /** 一个分组：分组名 + 组内权限点（有序）。 */
    public record PermGroup(String group, List<PermItem> permissions) {
    }

    private static final List<PermGroup> GROUPS = buildGroups();

    /** 全部权限点 key（按分组顺序）。 */
    private static final Set<String> ALL_KEYS = buildAllKeys();

    /** key → 中文名。 */
    private static final Map<String, String> LABEL_BY_KEY = buildLabelMap();

    private static List<PermGroup> buildGroups() {
        List<PermGroup> groups = new ArrayList<>();

        groups.add(new PermGroup("浏览（学生 / 游客）", List.of(
                new PermItem(PermKeys.PROBLEM_VIEW, "浏览题目"),
                new PermItem(PermKeys.ANNOUNCEMENT_VIEW, "查看公告 / 横幅"),
                new PermItem(PermKeys.DISCUSS_VIEW, "查看讨论"),
                new PermItem(PermKeys.SOLUTION_VIEW, "查看题解"),
                new PermItem(PermKeys.RANKING_VIEW, "查看排行榜 / 天梯"),
                new PermItem(PermKeys.CONTEST_VIEW, "查看比赛"),
                new PermItem(PermKeys.TRAINING_VIEW, "查看训练题单"),
                new PermItem(PermKeys.SHOP_VIEW, "查看商城商品"),
                new PermItem(PermKeys.SETTINGS_VIEW, "读取站点公开配置"),
                new PermItem(PermKeys.SHARE_VIEW, "访问分享链接")
        )));

        groups.add(new PermGroup("做题", List.of(
                new PermItem(PermKeys.PROBLEM_SUBMIT, "提交代码评测"),
                new PermItem(PermKeys.RECORD_VIEW_SELF, "查看自己的提交记录")
        )));

        groups.add(new PermGroup("个人", List.of(
                new PermItem(PermKeys.ME_PROFILE, "个人信息（头像 / 签名等）"),
                new PermItem(PermKeys.ME_FILES, "我的文件"),
                new PermItem(PermKeys.COIN_VIEW, "查看我的哇点 / 流水"),
                new PermItem(PermKeys.COIN_EXCHANGE, "哇点兑换"),
                new PermItem(PermKeys.CHECKIN_USE, "每日签到"),
                new PermItem(PermKeys.REALNAME_SUBMIT, "提交实名认证"),
                new PermItem(PermKeys.PASSWORD_CHANGE, "修改密码"),
                new PermItem(PermKeys.CONTENT_REPORT, "举报内容")
        )));

        groups.add(new PermGroup("比赛 / 训练 / 班级", List.of(
                new PermItem(PermKeys.CONTEST_PARTICIPATE_STUDENT, "参加比赛 / 报名"),
                new PermItem(PermKeys.TRAINING_LEARN, "学习训练题单"),
                new PermItem(PermKeys.CLAZZ_SELF, "我的班级")
        )));

        groups.add(new PermGroup("题目", List.of(
                new PermItem(PermKeys.PROBLEM_CREATE, "新建题目"),
                new PermItem(PermKeys.PROBLEM_EDIT_OWN, "编辑自己的题目"),
                new PermItem(PermKeys.PROBLEM_EDIT_ANY, "编辑任意题目"),
                new PermItem(PermKeys.PROBLEM_CONTRIBUTE_CAMPUS, "学生协作：新建草稿及编辑本校区题目"),
                new PermItem(PermKeys.PROBLEM_DATA_CAMPUS, "学生协作：上传及编辑本校区题目测试数据"),
                new PermItem(PermKeys.PROBLEM_DELETE, "删除题目"),
                new PermItem(PermKeys.PROBLEM_DELETE_OWN, "删除自己的题目"),
                new PermItem(PermKeys.PROBLEM_DATA, "测试数据管理"),
                new PermItem(PermKeys.PROBLEM_CHECKER, "SPJ Checker 管理"),
                new PermItem(PermKeys.PROBLEM_TAG, "给题目打标签"),
                new PermItem(PermKeys.PROBLEM_TAG_MANAGE, "标签定义管理"),
                new PermItem(PermKeys.PROBLEM_VIEW_STAFF, "查看非公开题目")
        )));

        groups.add(new PermGroup("比赛 / 作业", List.of(
                new PermItem(PermKeys.CONTEST_CREATE, "创建比赛 / 作业"),
                new PermItem(PermKeys.CONTEST_EDIT_OWN, "编辑自己的比赛"),
                new PermItem(PermKeys.CONTEST_EDIT_ANY, "编辑任意比赛"),
                new PermItem(PermKeys.CONTEST_DELETE, "删除比赛"),
                new PermItem(PermKeys.CONTEST_PARTICIPANT, "管理参赛者"),
                new PermItem(PermKeys.CONTEST_VIEW_STAFF, "查看非公开比赛"),
                new PermItem(PermKeys.CONTEST_RANKING_STAFF, "赛时查看实时榜单（无视封榜 / OI 隐藏）")
        )));

        groups.add(new PermGroup("训练题单", List.of(
                new PermItem(PermKeys.TRAINING_CREATE, "创建训练题单"),
                new PermItem(PermKeys.TRAINING_EDIT_OWN, "编辑自己的题单"),
                new PermItem(PermKeys.TRAINING_EDIT_ANY, "编辑任意题单"),
                new PermItem(PermKeys.TRAINING_DELETE, "删除题单"),
                new PermItem(PermKeys.TRAINING_VIEW_STAFF, "查看非公开题单")
        )));

        groups.add(new PermGroup("训练", List.of(
                new PermItem(PermKeys.TRAIN_MANAGE, "训练计划管理"),
                new PermItem(PermKeys.TRAIN_VIEW_STAFF, "查看训练计划（员工）"),
                new PermItem(PermKeys.TRAIN_AI_GRANT, "授权教师使用站点 AI")
        )));

        groups.add(new PermGroup("学习规划", List.of(
                new PermItem(PermKeys.PLAN_USE, "查看个人学习规划"),
                new PermItem(PermKeys.PLAN_KP_MANAGE, "维护知识点与导入标签"),
                new PermItem(PermKeys.PLAN_LABEL_MANAGE, "标注题目知识点和难度"),
                new PermItem(PermKeys.PLAN_TEACH_MANAGE, "管理课堂教学进度"),
                new PermItem(PermKeys.PLAN_BOARD_VIEW, "查看学习看板和学生明细"),
                new PermItem(PermKeys.PLAN_STATE_MANAGE, "修改学习状态和批量设置起点")
        )));

        groups.add(new PermGroup("班级", List.of(
                new PermItem(PermKeys.CLAZZ_CREATE, "创建班级"),
                new PermItem(PermKeys.CLAZZ_EDIT_OWN, "编辑自己的班级"),
                new PermItem(PermKeys.CLAZZ_EDIT_ANY, "编辑任意班级"),
                new PermItem(PermKeys.CLAZZ_DELETE, "删除班级"),
                new PermItem(PermKeys.CLAZZ_MEMBER, "管理班级成员"),
                new PermItem(PermKeys.CLAZZ_VIEW_STAFF, "查看班级非公开信息")
        )));

        groups.add(new PermGroup("文件", List.of(
                new PermItem(PermKeys.FILE_UPLOAD, "上传文件"),
                new PermItem(PermKeys.FILE_MANAGE, "文件管理")
        )));

        groups.add(new PermGroup("社区内容", List.of(
                new PermItem(PermKeys.ANNOUNCEMENT_MANAGE, "公告管理"),
                new PermItem(PermKeys.BANNER_MANAGE, "横幅管理"),
                new PermItem(PermKeys.LINK_MANAGE, "友链管理"),
                new PermItem(PermKeys.CONTENT_MODERATE, "内容审核（举报处理）"),
                new PermItem(PermKeys.DISCUSS_POST, "发帖 / 回复"),
                new PermItem(PermKeys.DISCUSS_MODERATE, "讨论版主操作"),
                new PermItem(PermKeys.SOLUTION_POST, "发布题解"),
                new PermItem(PermKeys.SOLUTION_MODERATE, "题解管理（审核）"),
                new PermItem(PermKeys.SOLUTION_REVIEW_CAMPUS, "学生协作：审核本校区待审题解"),
                new PermItem(PermKeys.DISCUSS_REVIEW_CAMPUS, "学生协作：审核本校区待审讨论回复"),
                new PermItem(PermKeys.CONTENT_REVIEW_CAMPUS, "学生协作：处理本校区内容举报")
        )));

        groups.add(new PermGroup("提交 / 看板", List.of(
                new PermItem(PermKeys.RECORD_VIEW_STAFF, "查看他人 / 全量提交"),
                new PermItem(PermKeys.RECORD_SCORE_MANAGE, "作废或恢复成绩"),
                new PermItem(PermKeys.RECORD_SCORE_MANAGE_CAMPUS, "本校区作废或恢复成绩"),
                new PermItem(PermKeys.ANTI_AI_VIEW, "查看 AI 作弊记录"),
                new PermItem(PermKeys.ANTI_AI_MARK, "手动标记 AI 作弊"),
                new PermItem(PermKeys.ANTI_AI_REVOKE, "撤销 AI 作弊标记和处罚"),
                new PermItem(PermKeys.ANTI_AI_BROADCAST, "确认 AI 作弊全班通报（是否通报/是否点名）"),
                new PermItem(PermKeys.FORCE_NOTICE_SEND, "发送班级强制通知"),
                new PermItem(PermKeys.FORCE_NOTICE_ALL, "全站强制通知及历史"),
                new PermItem(PermKeys.STATS_VIEW, "学生进度看板")
        )));

        groups.add(new PermGroup("哇点 / 商城", List.of(
                new PermItem(PermKeys.COIN_OVERVIEW, "查看全员哇点总览"),
                new PermItem(PermKeys.COIN_ADJUST, "手动增减哇点"),
                new PermItem(PermKeys.COIN_BATCH, "批量发币"),
                new PermItem(PermKeys.COIN_MANAGE, "商品 / 订单管理")
        )));

        groups.add(new PermGroup("徽章", List.of(
                new PermItem(PermKeys.BADGE_MANAGE, "徽章管理")
        )));

        groups.add(new PermGroup("消息 / AI", List.of(
                new PermItem(PermKeys.MESSAGE_SEND, "发送私信"),
                new PermItem(PermKeys.AI_USE, "使用 AI 答疑"),
                new PermItem(PermKeys.AI_MANAGE, "AI 对话管理（查看/删除他人会话）")
        )));

        groups.add(new PermGroup("私信 / 禁言", List.of(
                new PermItem(PermKeys.PM_VIEW, "查看全部私信"),
                new PermItem(PermKeys.PM_DELETE, "删除私信"),
                new PermItem(PermKeys.PM_RESTORE, "恢复私信"),
                new PermItem(PermKeys.MUTE_APPLY, "禁言用户"),
                new PermItem(PermKeys.MUTE_LIFT, "解除禁言"),
                new PermItem(PermKeys.MUTE_VIEW, "查看禁言记录")
        )));

        groups.add(new PermGroup("云剪贴板", List.of(
                new PermItem(PermKeys.PASTE_MANAGE, "云剪贴板管理")
        )));

        groups.add(new PermGroup("用户 / 系统", List.of(
                new PermItem(PermKeys.USER_VIEW, "查看用户/名册（只读）"),
                new PermItem(PermKeys.USER_MANAGE, "用户管理"),
                new PermItem(PermKeys.USER_ROLE_ASSIGN, "分配学生角色"),
                new PermItem(PermKeys.STUDENT_COMMUNITY_ASSIGN, "分配学生社区协作权限"),
                new PermItem(PermKeys.USER_GROUP, "年级分组"),
                new PermItem(PermKeys.SYSTEM_SETTING, "系统设置"),
                new PermItem(PermKeys.LADDER_MANAGE, "查看全站对战及天梯积分"),
                new PermItem(PermKeys.SYSTEM_AUDIT, "审计日志"),
                new PermItem(PermKeys.SYSTEM_CHANGELOG, "更新日志管理"),
                new PermItem(PermKeys.SYSTEM_BACKUP, "数据库备份 / 恢复"),
                new PermItem(PermKeys.TOOL_MANAGE, "管理首页工具"),
                new PermItem(PermKeys.SYSTEM_MONITOR, "运行监控面板"),
                new PermItem(PermKeys.SENSITIVE_MANAGE, "敏感词管理"),
                new PermItem(PermKeys.JUDGE_REJUDGE, "重判"),
                new PermItem(PermKeys.RECORD_REJUDGE_CAMPUS, "学生协作：重测本校区学生提交"),
                new PermItem(PermKeys.CONTEST_REJUDGE_CAMPUS, "本校区比赛 / 作业整场重测"),
                new PermItem(PermKeys.ROLE_MANAGE, "角色管理")
        )));

        groups.add(new PermGroup("实名认证", List.of(
                new PermItem(PermKeys.REALNAME_REVIEW, "实名认证审核"),
                new PermItem(PermKeys.AWARD_REVIEW, "竞赛奖项审核（本校区）"),
                new PermItem(PermKeys.AWARD_REVIEW_SCHOOL, "竞赛奖项审核（跨校区）"),
                new PermItem(PermKeys.GRADE_MANAGE, "年级字典管理")
        )));

        groups.add(new PermGroup("身份标识", List.of(
                new PermItem(PermKeys.IDENTITY_TEACHER, "教师身份"),
                new PermItem(PermKeys.IDENTITY_ADMIN, "管理员身份")
        )));

        // 校区（多校区改造 P1）
        groups.add(new PermGroup("校区（校级能力）", List.of(
                new PermItem(PermKeys.CAMPUS_MANAGE, "校区设置（新建 / 编辑 / 停用校区）"),
                new PermItem(PermKeys.PROBLEM_VIEW_SCHOOL, "校级：跨校区查看题目（含数据 / 答案）"),
                new PermItem(PermKeys.PROBLEM_EDIT_CAMPUS, "校区级：编辑本校区任意题目"),
                new PermItem(PermKeys.CONTEST_VIEW_SCHOOL, "校级：跨校区查看比赛 / 作业"),
                new PermItem(PermKeys.TRAINING_VIEW_SCHOOL, "校级：跨校区查看训练题单"),
                new PermItem(PermKeys.RECORD_VIEW_SCHOOL, "校级：跨校区查看提交记录与源码"),
                new PermItem(PermKeys.CONTEST_EDIT_SCHOOL, "校级：编辑任意校区的比赛 / 作业"),
                new PermItem(PermKeys.CLAZZ_EDIT_SCHOOL, "校级：编辑任意校区的教学班"),
                new PermItem(PermKeys.TRAINING_EDIT_SCHOOL, "校级：编辑任意校区的训练题单"),
                new PermItem(PermKeys.REALNAME_REVIEW_SCHOOL, "校级：审核任意校区的实名申请"),
                new PermItem(PermKeys.GRADE_MANAGE_SCHOOL, "校级：维护任意校区的年级字典"),
                new PermItem(PermKeys.STATS_VIEW_SCHOOL, "校级：查看任意校区的学情看板"),
                new PermItem(PermKeys.USER_VIEW_SCHOOL, "校级：查看任意校区的用户"),
                new PermItem(PermKeys.USER_MANAGE_SCHOOL, "校级：管理任意校区的用户"),
                new PermItem(PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL, "校级：发布全校公告 / 横幅"),
                new PermItem(PermKeys.CONTENT_MODERATE_SCHOOL, "校级：处理任意校区的举报"),
                new PermItem(PermKeys.DISCUSS_MODERATE_SCHOOL, "校级：管理任意校区的讨论"),
                new PermItem(PermKeys.SOLUTION_MODERATE_SCHOOL, "校级：管理任意校区的题解"),
                new PermItem(PermKeys.COIN_ADJUST_SCHOOL, "校级：调整任意校区学生的哇点"),
                new PermItem(PermKeys.COIN_BATCH_SCHOOL, "校级：批量发哇点（任意校区）")
        )));

        return Collections.unmodifiableList(groups);
    }

    private static Set<String> buildAllKeys() {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (PermGroup g : GROUPS) {
            for (PermItem it : g.permissions()) {
                set.add(it.key());
            }
        }
        return Collections.unmodifiableSet(set);
    }

    private static Map<String, String> buildLabelMap() {
        Map<String, String> map = new LinkedHashMap<>();
        for (PermGroup g : GROUPS) {
            for (PermItem it : g.permissions()) {
                map.put(it.key(), it.label());
            }
        }
        return Collections.unmodifiableMap(map);
    }

    /** 全部权限点分组（有序，用于前端渲染）。 */
    public static List<PermGroup> groups() {
        return GROUPS;
    }

    /** 全部权限点 key 集合（用于校验写入的权限点合法性）。 */
    public static Set<String> allKeys() {
        return ALL_KEYS;
    }

    /** 某权限点的中文名；未知返回 key 本身。 */
    public static String labelOf(String key) {
        return LABEL_BY_KEY.getOrDefault(key, key);
    }
}
