package com.ojtime.web.teachai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.audit.AuditService;
import com.ojtime.web.audit.entity.AuditLog;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.clazz.TeachingScope;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.role.UserRoleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 教师 AI 学情助手的「只读工具层」。
 *
 * <p>这是本功能的安全边界：模型不能执行任意 SQL，只能调用这里登记的白名单工具；
 * 每个工具都会用 {@link TeachingScope} 重新计算「当前教师名下班级」，再校验目标学生 /
 * 班级 / 提交是否归属该教师，越权直接拒绝并写审计日志。全部工具只读，没有任何写接口。</p>
 *
 * <p>工具以 OpenAI function calling 的 JSON Schema 形式暴露给上游模型；
 * 工具执行结果以 JSON 字符串返回给模型。</p>
 */
@Component
public class TeacherReadonlyTools {

    private static final Logger log = LoggerFactory.getLogger(TeacherReadonlyTools.class);

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 工具单次返回给模型的字符上限（超过截断，避免撑爆上下文）。 */
    private static final int MAX_TOOL_RESULT_CHARS = 28000;
    /** 提交源码最多返回的字符数。 */
    private static final int MAX_CODE_CHARS = 6000;
    /** 预取快照最多列出的学生数。 */
    private static final int OVERVIEW_MAX_STUDENTS = 60;
    /** get_class_stats 返回的题目明细上限（按提交人数降序）。 */
    private static final int PROBLEM_STATS_LIMIT = 25;
    /** get_class_stats 直接挑出的薄弱题数量。 */
    private static final int WEAKEST_LIMIT = 5;

    private final JdbcTemplate jdbc;
    private final TeachingScope teachingScope;
    private final UserRoleService userRoleService;
    private final ObjectMapper objectMapper;
    private final StorageProperties storage;
    private final AuditService auditService;

    private final List<Map<String, Object>> definitions;

    public TeacherReadonlyTools(JdbcTemplate jdbc,
                                TeachingScope teachingScope,
                                UserRoleService userRoleService,
                                ObjectMapper objectMapper,
                                StorageProperties storage,
                                AuditService auditService) {
        this.jdbc = jdbc;
        this.teachingScope = teachingScope;
        this.userRoleService = userRoleService;
        this.objectMapper = objectMapper;
        this.storage = storage;
        this.auditService = auditService;
        this.definitions = buildDefinitions();
    }

    /** 工具执行结果：ok=是否成功；content=给模型的 JSON；summary=给前端展示的一句话。 */
    public record ToolResult(boolean ok, String content, String summary) {
    }

    /** 越权 / 目标不存在等「可预期」的拒绝。 */
    static class ToolAccessException extends RuntimeException {
        ToolAccessException(String message) {
            super(message);
        }
    }

    // ------------------------------------------------------------------
    // 对外：定义、执行、提示词辅助
    // ------------------------------------------------------------------

    public List<Map<String, Object>> definitions() {
        return definitions;
    }

    public static String labelOf(String name) {
        return switch (name) {
            case "list_my_classes" -> "查看我的班级";
            case "list_students" -> "查看学生名单";
            case "get_student_profile" -> "查看学生学情档案";
            case "list_submissions" -> "查询提交记录";
            case "get_submission" -> "查看提交详情";
            case "get_class_stats" -> "统计班级学情";
            case "get_attendance" -> "查看考勤与请假";
            case "list_messages" -> "查询学生私聊记录";
            case "get_checkin_stats" -> "统计每日签到打卡";
            case "list_student_posts" -> "查看学生发帖与题解";
            default -> "调用工具";
        };
    }

    /**
     * 执行一个只读工具。任何异常都收敛成 {@code {"error": "..."}} 交还给模型，不会中断对话。
     */
    public ToolResult execute(CurrentUser cu, String name, JsonNode args) {
        if (args == null || args.isNull() || !args.isObject()) {
            args = objectMapper.createObjectNode();
        }
        try {
            ToolResult r = dispatch(cu, name, args);
            audit(cu, name, args, true, null);
            return r;
        } catch (ToolAccessException e) {
            audit(cu, name, args, false, e.getMessage());
            return new ToolResult(false, errorJson(e.getMessage()), e.getMessage());
        } catch (IllegalArgumentException e) {
            return new ToolResult(false, errorJson("参数错误：" + e.getMessage()), "参数错误");
        } catch (Exception e) {
            log.warn("教师助手工具执行失败 tool={}: {}", name, e.getMessage());
            return new ToolResult(false, errorJson("查询失败，请稍后重试"), "查询失败");
        }
    }

    /** 系统提示词里的「可管理班级」描述。 */
    public String describeScope(CurrentUser cu) {
        List<Map<String, Object>> classes = listClasses(cu);
        if (classes.isEmpty()) {
            return "（您名下暂无班级，无法查看任何学生数据）";
        }
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> c : classes) {
            if (sb.length() > 0) {
                sb.append("、");
            }
            sb.append(c.get("name")).append("（id=").append(c.get("id"))
                    .append("，").append(c.get("studentCount")).append(" 人）");
        }
        return sb.toString();
    }

    /**
     * 预取快照：给「不支持工具调用」的模型降级用——把当前教师名下班级与学生近 30 天概况
     * 压成一段纯文本，直接塞进 system 提示里，模型不需要工具也能回答常见学情问题。
     */
    public String overview(CurrentUser cu) {
        StringBuilder sb = new StringBuilder();
        LocalDate today = LocalDate.now(ZONE);
        LocalDate from = today.minusDays(29);
        sb.append("【服务端预取的数据快照 · 截止 ").append(today).append("】\n");
        sb.append("我的班级：").append(describeScope(cu)).append("\n");

        Set<Long> classIds = classIds(cu);
        if (classIds.isEmpty()) {
            sb.append("（没有可查看的学生数据）");
            return sb.toString();
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT cm.clazz_id AS class_id, c.name AS class_name, u.id AS user_id, u.username, u.realname "
                        + "FROM clazz_member cm JOIN clazz c ON c.id = cm.clazz_id AND c.deleted = false "
                        + "JOIN users u ON u.id = cm.user_id "
                        + "WHERE cm.clazz_id IN (" + marks(classIds.size()) + ") "
                        + "ORDER BY c.id, u.username " + "LIMIT 400",
                classIds.toArray());
        Set<Long> staff = userRoleService.staffUserIds();
        List<Map<String, Object>> students = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            long uid = num(r.get("user_id"));
            if (staff.contains(uid)) {
                continue;
            }
            students.add(r);
            if (students.size() >= OVERVIEW_MAX_STUDENTS) {
                break;
            }
        }
        if (students.isEmpty()) {
            sb.append("（班级里还没有学生）");
            return sb.toString();
        }
        Set<Long> uids = new LinkedHashSet<>();
        for (Map<String, Object> s : students) {
            uids.add(num(s.get("user_id")));
        }
        Map<Long, Map<String, Object>> stats = allTimeStats(uids);
        sb.append("\n学生概况（最多列 ").append(OVERVIEW_MAX_STUDENTS).append(" 人，按班级/用户名排序；")
                .append("提交/AC 为全部时间累计，最近提交为最后一次提交时间）：\n");
        for (Map<String, Object> s : students) {
            long uid = num(s.get("user_id"));
            Map<String, Object> st = stats.get(uid);
            sb.append("- ").append(displayName(s.get("realname"), s.get("username")))
                    .append("（").append(s.get("username")).append("，userId=").append(uid).append("）｜")
                    .append(s.get("class_name")).append("（classId=").append(s.get("class_id")).append("）｜累计提交 ")
                    .append(st == null ? 0 : st.get("total")).append(" 次 / AC ")
                    .append(st == null ? 0 : st.get("ac_submissions")).append(" 次 / AC 题 ")
                    .append(st == null ? 0 : st.get("ac_problems")).append(" 道｜最近提交 ")
                    .append(st == null ? "无" : ts(st.get("last_submit_at"))).append("\n");
        }
        if (rows.size() > OVERVIEW_MAX_STUDENTS) {
            sb.append("（学生较多，仅列出前 ").append(OVERVIEW_MAX_STUDENTS).append(" 人）\n");
        }
        sb.append("提示：当前为「预取数据快照」模式，仅包含上述学生提交概况；考勤、每日打卡、私聊记录、讨论区发帖等明细需要模型支持工具调用，请向老师说明这一点。");
        // 再兜一层长度上限，防止极端情况下撑爆上下文
        if (sb.length() > 9000) {
            return sb.substring(0, 9000) + "\n…（快照过长已截断）";
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // 分发
    // ------------------------------------------------------------------

    private ToolResult dispatch(CurrentUser cu, String name, JsonNode args) {
        return switch (name) {
            case "list_my_classes" -> toolListMyClasses(cu);
            case "list_students" -> toolListStudents(cu, args);
            case "get_student_profile" -> toolGetStudentProfile(cu, args);
            case "list_submissions" -> toolListSubmissions(cu, args);
            case "get_submission" -> toolGetSubmission(cu, args);
            case "get_class_stats" -> toolGetClassStats(cu, args);
            case "get_attendance" -> toolGetAttendance(cu, args);
            case "list_messages" -> toolListMessages(cu, args);
            case "get_checkin_stats" -> toolGetCheckinStats(cu, args);
            case "list_student_posts" -> toolListStudentPosts(cu, args);
            default -> throw new ToolAccessException("未知工具：" + name);
        };
    }

    // ------------------------------------------------------------------
    // 工具 1：我的班级
    // ------------------------------------------------------------------

    private ToolResult toolListMyClasses(CurrentUser cu) {
        List<Map<String, Object>> classes = listClasses(cu);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("classes", classes);
        if (classes.isEmpty()) {
            out.put("note", "你名下暂无班级。只有班主任或任课教师才能查看自己班级的学生数据。");
        }
        return new ToolResult(true, json(out), classes.isEmpty() ? "名下暂无班级" : "共 " + classes.size() + " 个班级");
    }

    // ------------------------------------------------------------------
    // 工具 2：学生名单
    // ------------------------------------------------------------------

    private ToolResult toolListStudents(CurrentUser cu, JsonNode args) {
        Set<Long> myClasses = classIds(cu);
        Long classId = longArg(args, "classId");
        String keyword = strArg(args, "keyword");
        List<Long> scopeClasses;
        if (classId != null) {
            requireMyClass(myClasses, classId);
            scopeClasses = List.of(classId);
        } else {
            scopeClasses = new ArrayList<>(myClasses);
        }
        if (scopeClasses.isEmpty()) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("students", List.of());
            out.put("note", "你名下暂无班级，无法查看学生名单。");
            return new ToolResult(true, json(out), "名下暂无班级");
        }

        List<Object> params = new ArrayList<>(scopeClasses);
        StringBuilder sql = new StringBuilder(
                "SELECT cm.clazz_id AS class_id, c.name AS class_name, u.id AS user_id, u.username, u.realname "
                        + "FROM clazz_member cm JOIN clazz c ON c.id = cm.clazz_id AND c.deleted = false "
                        + "JOIN users u ON u.id = cm.user_id "
                        + "WHERE cm.clazz_id IN (" + marks(scopeClasses.size()) + ") ");
        if (keyword != null) {
            String pat = "%" + escapeLike(keyword) + "%";
            sql.append("AND (u.username ILIKE ? ESCAPE '\\' OR u.realname ILIKE ? ESCAPE '\\') ");
            params.add(pat);
            params.add(pat);
        }
        sql.append("ORDER BY c.id, u.username LIMIT 90");

        Set<Long> staff = userRoleService.staffUserIds();
        List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), params.toArray());
        List<Map<String, Object>> students = new ArrayList<>();
        boolean truncated = false;
        Set<Long> uids = new LinkedHashSet<>();
        for (Map<String, Object> r : rows) {
            long uid = num(r.get("user_id"));
            if (staff.contains(uid)) {
                continue;
            }
            if (students.size() >= 60) {
                truncated = true;
                break;
            }
            students.add(r);
            uids.add(uid);
        }
        Map<Long, Map<String, Object>> stats = allTimeStats(uids);

        List<Map<String, Object>> outList = new ArrayList<>();
        for (Map<String, Object> s : students) {
            long uid = num(s.get("user_id"));
            Map<String, Object> st = stats.get(uid);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", uid);
            m.put("username", s.get("username"));
            m.put("realname", s.get("realname"));
            m.put("classId", num(s.get("class_id")));
            m.put("className", s.get("class_name"));
            m.put("totalSubmissions", st == null ? 0 : num(st.get("total")));
            m.put("acSubmissions", st == null ? 0 : num(st.get("ac_submissions")));
            m.put("acProblems", st == null ? 0 : num(st.get("ac_problems")));
            m.put("lastSubmitAt", st == null ? null : ts(st.get("last_submit_at")));
            outList.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", outList.size());
        out.put("truncated", truncated);
        out.put("students", outList);
        if (outList.isEmpty()) {
            out.put("note", keyword == null ? "这些班级里还没有学生" : "没有匹配该关键字的学生");
        }
        return new ToolResult(true, json(out), "返回 " + outList.size() + " 名学生" + (truncated ? "（已截断）" : ""));
    }

    // ------------------------------------------------------------------
    // 工具 3：学生学情档案
    // ------------------------------------------------------------------

    private ToolResult toolGetStudentProfile(CurrentUser cu, JsonNode args) {
        Long userId = longArg(args, "userId");
        if (userId == null) {
            throw new IllegalArgumentException("缺少 userId");
        }
        requireMyStudent(cu, userId);
        int days = clamp(intArg(args, "days", 30), 1, 180);
        LocalDate to = LocalDate.now(ZONE);
        LocalDate from = to.minusDays(days - 1L);

        Map<String, Object> user = queryOne("SELECT id, username, realname FROM users WHERE id = ?", userId);
        if (user == null) {
            throw new ToolAccessException("学生不存在：userId=" + userId);
        }
        List<Map<String, Object>> classes = jdbc.queryForList(
                "SELECT c.id, c.name FROM clazz_member cm JOIN clazz c ON c.id = cm.clazz_id AND c.deleted = false "
                        + "WHERE cm.user_id = ? ORDER BY c.id", userId);

        String win = " AND r.created_at >= ?::date AND r.created_at < (?::date + INTERVAL '1 day') ";
        Object[] winParams = {userId, from.toString(), to.toString()};

        Map<String, Object> st = queryOne(
                "SELECT COUNT(*) AS total, COUNT(*) FILTER (WHERE r.status = 'AC') AS ac_submissions, "
                        + "COUNT(DISTINCT r.problem_id) AS attempted_problems, "
                        + "COUNT(DISTINCT r.problem_id) FILTER (WHERE r.status = 'AC') AS ac_problems, "
                        + "MIN(r.created_at) AS first_submit_at, MAX(r.created_at) AS last_submit_at "
                        + "FROM record r WHERE r.canceled = false AND r.user_id = ?" + win, winParams);

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalSubmissions", st == null ? 0 : num(st.get("total")));
        stats.put("acSubmissions", st == null ? 0 : num(st.get("ac_submissions")));
        stats.put("attemptedProblems", st == null ? 0 : num(st.get("attempted_problems")));
        stats.put("acProblems", st == null ? 0 : num(st.get("ac_problems")));
        stats.put("firstSubmitAt", st == null ? null : ts(st.get("first_submit_at")));
        stats.put("lastSubmitAt", st == null ? null : ts(st.get("last_submit_at")));

        Map<String, Object> statusCounts = new LinkedHashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT r.status, COUNT(*) AS cnt FROM record r WHERE r.canceled = false AND r.user_id = ?" + win
                        + "GROUP BY r.status ORDER BY cnt DESC", winParams)) {
            statusCounts.put(String.valueOf(r.get("status")), num(r.get("cnt")));
        }
        Map<String, Object> aidCounts = new LinkedHashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT r.aid_level_at_submit AS lv, COUNT(*) AS cnt FROM record r WHERE r.canceled = false AND r.user_id = ?"
                        + win + "GROUP BY r.aid_level_at_submit ORDER BY cnt DESC", winParams)) {
            String lv = r.get("lv") == null ? "none" : String.valueOf(r.get("lv"));
            if (!"none".equals(lv)) {
                aidCounts.put(lv, num(r.get("cnt")));
            }
        }

        List<Map<String, Object>> byDifficulty = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT COALESCE(NULLIF(p.difficulty::text, ''), '未分级') AS difficulty, "
                        + "COUNT(DISTINCT r.problem_id) AS attempted, "
                        + "COUNT(DISTINCT r.problem_id) FILTER (WHERE r.status = 'AC') AS accepted "
                        + "FROM record r JOIN problem p ON p.id = r.problem_id "
                        + "WHERE r.canceled = false AND r.user_id = ?" + win + "GROUP BY 1 ORDER BY 1", winParams)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("difficulty", r.get("difficulty"));
            m.put("attemptedProblems", num(r.get("attempted")));
            m.put("acProblems", num(r.get("accepted")));
            byDifficulty.add(m);
        }

        List<Map<String, Object>> recentContests = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT c.id, c.title, c.kind, c.begin_at, c.end_at, "
                        + "(SELECT COUNT(*) FROM record r WHERE r.contest_id = c.id AND r.user_id = ? AND r.canceled = false) AS submissions, "
                        + "(SELECT COUNT(*) FROM record r WHERE r.contest_id = c.id AND r.user_id = ? AND r.canceled = false AND r.status = 'AC') AS ac_submissions "
                        + "FROM contest_participant cp JOIN contest c ON c.id = cp.contest_id AND c.deleted = false "
                        + "WHERE cp.user_id = ? ORDER BY c.id DESC LIMIT 6", userId, userId, userId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("contestId", num(r.get("id")));
            m.put("title", r.get("title"));
            m.put("kind", r.get("kind"));
            m.put("beginAt", ts(r.get("begin_at")));
            m.put("endAt", ts(r.get("end_at")));
            m.put("submissions", num(r.get("submissions")));
            m.put("acSubmissions", num(r.get("ac_submissions")));
            recentContests.add(m);
        }

        List<Map<String, Object>> recentSubmissions = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT r.id AS record_id, r.problem_id, p.pid AS problem_pid, p.title AS problem_title, "
                        + "r.contest_id, c.title AS contest_title, r.status, r.score, r.language, "
                        + "r.aid_level_at_submit, r.created_at "
                        + "FROM record r LEFT JOIN problem p ON p.id = r.problem_id "
                        + "LEFT JOIN contest c ON c.id = r.contest_id "
                        + "WHERE r.user_id = ? AND r.canceled = false ORDER BY r.created_at DESC LIMIT 10", userId)) {
            recentSubmissions.add(submissionBrief(r));
        }

        // 考勤 / 每日打卡 / 私聊活跃度（仅统计当前老师名下班级的考勤，避免越界）
        Map<String, Object> activity = new LinkedHashMap<>();
        Set<Long> myClasses = classIds(cu);
        if (!myClasses.isEmpty()) {
            String presentExpr = "(s.correction = 'ABSENT') IS NOT TRUE AND (s.correction = 'PRESENT' OR s.signed_at IS NOT NULL)";
            List<Object> ap = new ArrayList<>();
            ap.add(userId);
            ap.addAll(myClasses);
            ap.add(from.toString());
            ap.add(to.toString());
            Map<String, Object> att = queryOne(
                    "SELECT COUNT(*) AS sessions, COUNT(*) FILTER (WHERE " + presentExpr + ") AS present, "
                            + "COUNT(*) FILTER (WHERE (" + presentExpr + ") IS NOT TRUE) AS absent, "
                            + "COUNT(*) FILTER (WHERE s.signed_at IS NOT NULL AND s.signed_at > a.deadline) AS late "
                            + "FROM clazz_attendance_student s JOIN clazz_attendance a ON a.id = s.session_id "
                            + "WHERE s.user_id = ? AND a.clazz_id IN (" + marks(myClasses.size()) + ") "
                            + "AND a.started_at >= ?::date AND a.started_at < (?::date + INTERVAL '1 day')",
                    ap.toArray());
            Map<String, Object> attOut = new LinkedHashMap<>();
            attOut.put("sessions", att == null ? 0 : num(att.get("sessions")));
            attOut.put("present", att == null ? 0 : num(att.get("present")));
            attOut.put("absent", att == null ? 0 : num(att.get("absent")));
            attOut.put("late", att == null ? 0 : num(att.get("late")));
            activity.put("attendance", attOut);
        }
        Map<String, Object> ck = queryOne(
                "SELECT COUNT(*) AS checkins, MAX(checkin_date) AS last_checkin_date FROM checkin_record "
                        + "WHERE user_id = ? AND checkin_date >= ?::date AND checkin_date <= ?::date",
                userId, from.toString(), to.toString());
        Map<String, Object> latestCk = queryOne(
                "SELECT continuous_days FROM checkin_record WHERE user_id = ? ORDER BY checkin_date DESC LIMIT 1", userId);
        Map<String, Object> ckOut = new LinkedHashMap<>();
        ckOut.put("checkins", ck == null ? 0 : num(ck.get("checkins")));
        ckOut.put("lastCheckinDate", ck == null ? null : String.valueOf(ck.get("last_checkin_date")));
        ckOut.put("continuousDays", latestCk == null ? 0 : num(latestCk.get("continuous_days")));
        activity.put("checkin", ckOut);
        Map<String, Object> pm = queryOne(
                "SELECT COUNT(*) FILTER (WHERE from_id = ?) AS sent, COUNT(*) FILTER (WHERE to_id = ?) AS received "
                        + "FROM pm_message WHERE deleted_at IS NULL AND (from_id = ? OR to_id = ?) "
                        + "AND created_at >= ?::date AND created_at < (?::date + INTERVAL '1 day')",
                userId, userId, userId, userId, from.toString(), to.toString());
        activity.put("privateMessages", Map.of(
                "sent", pm == null ? 0 : num(pm.get("sent")),
                "received", pm == null ? 0 : num(pm.get("received"))));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("student", Map.of(
                "userId", num(user.get("id")),
                "username", user.get("username"),
                "realname", user.get("realname") == null ? "" : user.get("realname")));
        List<Map<String, Object>> cls = new ArrayList<>();
        for (Map<String, Object> c : classes) {
            cls.add(Map.of("classId", num(c.get("id")), "className", String.valueOf(c.get("name"))));
        }
        out.put("classes", cls);
        out.put("range", Map.of("from", from.toString(), "to", to.toString(), "days", days));
        out.put("stats", stats);
        out.put("statusCounts", statusCounts);
        out.put("aiAssistedCounts", aidCounts);
        out.put("byDifficulty", byDifficulty);
        out.put("activity", activity);
        out.put("recentContests", recentContests);
        out.put("recentSubmissions", recentSubmissions);
        String name = displayName(user.get("realname"), user.get("username"));
        return new ToolResult(true, json(out),
                name + " · 近 " + days + " 天 " + stats.get("totalSubmissions") + " 次提交");
    }

    // ------------------------------------------------------------------
    // 工具 4：提交列表
    // ------------------------------------------------------------------

    private ToolResult toolListSubmissions(CurrentUser cu, JsonNode args) {
        Set<Long> myClasses = classIds(cu);
        Long userId = longArg(args, "userId");
        Long classId = longArg(args, "classId");
        Long problemId = longArg(args, "problemId");
        Long contestId = longArg(args, "contestId");
        String status = strArg(args, "status");
        int limit = clamp(intArg(args, "limit", 20), 1, 50);

        Set<Long> effective = new LinkedHashSet<>();
        if (userId != null) {
            requireMyStudent(cu, userId);
            effective.add(userId);
        } else if (classId != null) {
            requireMyClass(myClasses, classId);
            effective.addAll(studentsOfClass(cu, classId));
        } else {
            effective.addAll(studentsOfClasses(cu, myClasses));
        }
        if (effective.isEmpty()) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("count", 0);
            out.put("submissions", List.of());
            out.put("note", "你名下没有可查看的学生，或该班级暂无学生。");
            return new ToolResult(true, json(out), "没有可查看的学生");
        }

        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder(
                "SELECT r.id AS record_id, r.user_id, u.username, u.realname, r.problem_id, p.pid AS problem_pid, "
                        + "p.title AS problem_title, r.contest_id, c.title AS contest_title, r.status, r.score, "
                        + "r.time_ms, r.memory_kb, r.language, r.aid_level_at_submit, r.created_at "
                        + "FROM record r JOIN users u ON u.id = r.user_id "
                        + "LEFT JOIN problem p ON p.id = r.problem_id LEFT JOIN contest c ON c.id = r.contest_id "
                        + "WHERE r.canceled = false AND r.user_id IN (" + marks(effective.size()) + ") ");
        params.addAll(effective);
        if (problemId != null) {
            sql.append("AND r.problem_id = ? ");
            params.add(problemId);
        }
        if (contestId != null) {
            sql.append("AND r.contest_id = ? ");
            params.add(contestId);
        }
        if (status != null) {
            String st = status.toUpperCase();
            if (!st.matches("[A-Z_]{2,10}")) {
                throw new IllegalArgumentException("status 取值非法");
            }
            sql.append("AND r.status = ? ");
            params.add(st);
        }
        Window w = optionalWindow(args);
        if (w != null) {
            sql.append("AND r.created_at >= ?::date AND r.created_at < (?::date + INTERVAL '1 day') ");
            params.add(w.from().toString());
            params.add(w.to().toString());
        }
        sql.append("ORDER BY r.created_at DESC, r.id DESC LIMIT ?");
        params.add(limit + 1);

        List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), params.toArray());
        boolean truncated = rows.size() > limit;
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 0; i < rows.size() && i < limit; i++) {
            list.add(submissionBrief(rows.get(i)));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", list.size());
        out.put("truncated", truncated);
        if (w != null) {
            out.put("range", Map.of("from", w.from().toString(), "to", w.to().toString()));
        }
        out.put("submissions", list);
        if (list.isEmpty()) {
            out.put("note", "没有符合条件的提交记录");
        }
        return new ToolResult(true, json(out), "返回 " + list.size() + " 条提交" + (truncated ? "（仅显示最近部分）" : ""));
    }

    // ------------------------------------------------------------------
    // 工具 5：提交详情（含源码）
    // ------------------------------------------------------------------

    private ToolResult toolGetSubmission(CurrentUser cu, JsonNode args) {
        Long recordId = longArg(args, "recordId");
        if (recordId == null) {
            throw new IllegalArgumentException("缺少 recordId");
        }
        boolean includeCode = boolArg(args, "includeCode");
        Map<String, Object> r = queryOne(
                "SELECT r.id, r.user_id, r.problem_id, r.contest_id, r.language, r.code_path, r.status, r.score, "
                        + "r.time_ms, r.memory_kb, r.compiler_msg, r.created_at, r.aid_level_at_submit, "
                        + "u.username, u.realname, p.pid AS problem_pid, p.title AS problem_title, "
                        + "p.difficulty AS problem_difficulty, c.title AS contest_title, c.kind AS contest_kind "
                        + "FROM record r JOIN users u ON u.id = r.user_id "
                        + "LEFT JOIN problem p ON p.id = r.problem_id LEFT JOIN contest c ON c.id = r.contest_id "
                        + "WHERE r.id = ?", recordId);
        if (r == null) {
            throw new ToolAccessException("提交不存在：recordId=" + recordId);
        }
        long owner = num(r.get("user_id"));
        requireMyStudent(cu, owner);

        // 测试点：默认只给汇总 + 少量失败样例；明确要看代码/细节时才给完整测试点与源码
        List<Map<String, Object>> allCases = jdbc.queryForList(
                "SELECT case_idx, status, score, time_ms, memory_kb, message, max_score, subtask_id "
                        + "FROM record_case WHERE record_id = ? ORDER BY case_idx LIMIT 100", recordId);
        int acCases = 0;
        List<Map<String, Object>> caseDetails = new ArrayList<>();
        List<Map<String, Object>> failedSamples = new ArrayList<>();
        for (Map<String, Object> c : allCases) {
            String cst = String.valueOf(c.get("status"));
            boolean ac = "AC".equalsIgnoreCase(cst) || "ACCEPTED".equalsIgnoreCase(cst);
            if (ac) {
                acCases++;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("caseIdx", c.get("case_idx"));
            m.put("status", c.get("status"));
            m.put("score", c.get("score"));
            m.put("maxScore", c.get("max_score"));
            m.put("timeMs", c.get("time_ms"));
            m.put("memoryKb", c.get("memory_kb"));
            m.put("message", trimTo(c.get("message") == null ? null : String.valueOf(c.get("message")),
                    includeCode ? 200 : 120));
            m.put("subtaskId", c.get("subtask_id"));
            if (includeCode) {
                if (caseDetails.size() < 30) {
                    caseDetails.add(m);
                }
            } else if (!ac && failedSamples.size() < 3) {
                failedSamples.add(m);
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("recordId", num(r.get("id")));
        out.put("userId", owner);
        out.put("username", r.get("username"));
        out.put("studentName", displayName(r.get("realname"), r.get("username")));
        out.put("problem", Map.of(
                "problemId", r.get("problem_id") == null ? 0 : num(r.get("problem_id")),
                "pid", r.get("problem_pid") == null ? "" : r.get("problem_pid"),
                "title", r.get("problem_title") == null ? "" : r.get("problem_title"),
                "difficulty", r.get("problem_difficulty") == null ? "" : String.valueOf(r.get("problem_difficulty"))));
        if (r.get("contest_id") != null) {
            Map<String, Object> contest = new LinkedHashMap<>();
            contest.put("contestId", num(r.get("contest_id")));
            contest.put("title", r.get("contest_title"));
            contest.put("kind", r.get("contest_kind"));
            out.put("contest", contest);
        } else {
            out.put("contest", null);
        }
        out.put("status", r.get("status"));
        out.put("score", r.get("score"));
        out.put("timeMs", r.get("time_ms"));
        out.put("memoryKb", r.get("memory_kb"));
        out.put("language", r.get("language"));
        out.put("aidLevel", r.get("aid_level_at_submit"));
        out.put("createdAt", ts(r.get("created_at")));
        out.put("compilerMsg", trimTo(r.get("compiler_msg") == null ? null : String.valueOf(r.get("compiler_msg")), 1500));
        Map<String, Object> caseSummary = new LinkedHashMap<>();
        caseSummary.put("totalCases", allCases.size());
        caseSummary.put("acCases", acCases);
        caseSummary.put("failedCases", allCases.size() - acCases);
        out.put("caseSummary", caseSummary);
        if (includeCode) {
            out.put("cases", caseDetails);
            String code = readCode(r.get("code_path"));
            boolean codeTruncated = false;
            if (code != null && code.length() > MAX_CODE_CHARS) {
                code = code.substring(0, MAX_CODE_CHARS);
                codeTruncated = true;
            }
            out.put("code", code);
            out.put("codeTruncated", codeTruncated);
            if (code == null) {
                out.put("codeNote", "源码文件不可读（可能已被清理或尚未落盘）");
            }
        } else {
            out.put("failedCaseSamples", failedSamples);
            out.put("codeNote", "默认不返回源码与完整测试点；仅在老师明确要求分析这份代码时才传 includeCode=true");
        }
        String st = String.valueOf(r.get("status"));
        return new ToolResult(true, json(out),
                displayName(r.get("realname"), r.get("username")) + " · 提交 #" + recordId + " · " + st
                        + (includeCode ? "（含源码）" : ""));
    }

    private ToolResult toolGetClassStats(CurrentUser cu, JsonNode args) {
        Long classId = longArg(args, "classId");
        if (classId == null) {
            throw new IllegalArgumentException("缺少 classId（可先调用 list_my_classes 查询班级 id）");
        }
        Set<Long> myClasses = classIds(cu);
        requireMyClass(myClasses, classId);
        Map<String, Object> cls = queryOne("SELECT id, name FROM clazz WHERE id = ? AND deleted = false", classId);
        if (cls == null) {
            throw new ToolAccessException("班级不存在：classId=" + classId);
        }
        Set<Long> students = studentsOfClass(cu, classId);
        Window w = window(args, 30);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("classId", classId);
        out.put("className", cls.get("name"));
        out.put("studentCount", students.size());
        out.put("range", Map.of("from", w.from().toString(), "to", w.to().toString()));
        if (students.isEmpty()) {
            out.put("note", "该班级暂无学生");
            return new ToolResult(true, json(out), "班级暂无学生");
        }

        String ph = marks(students.size());
        Object[] base = students.toArray();
        String win = " AND r.created_at >= ?::date AND r.created_at < (?::date + INTERVAL '1 day') ";

        // 1) 状态分布
        List<Object> p1 = new ArrayList<>(students);
        p1.add(w.from().toString());
        p1.add(w.to().toString());
        Map<String, Object> statusCounts = new LinkedHashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT r.status, COUNT(*) AS cnt FROM record r WHERE r.canceled = false AND r.user_id IN (" + ph + ")"
                        + win + "GROUP BY r.status ORDER BY cnt DESC", p1.toArray())) {
            statusCounts.put(String.valueOf(r.get("status")), num(r.get("cnt")));
        }
        out.put("statusCounts", statusCounts);

        // 2) 题目通过率（按提交人数降序）：通过率口径固定为 AC 人数 / 提交人数；另挑出通过率最低的薄弱题
        int problemLimit = PROBLEM_STATS_LIMIT;
        List<Map<String, Object>> problemStats = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT r.problem_id, p.pid AS problem_pid, p.title AS problem_title, "
                        + "COALESCE(NULLIF(p.difficulty::text, ''), '') AS difficulty, "
                        + "COUNT(DISTINCT r.user_id) AS submitted_students, "
                        + "COUNT(DISTINCT r.user_id) FILTER (WHERE r.status = 'AC') AS ac_students, "
                        + "COUNT(*) AS submissions, "
                        + "COUNT(*) FILTER (WHERE r.status = 'AC') AS ac_submissions, "
                        + "ROUND(AVG(r.score), 1) AS avg_score "
                        + "FROM record r JOIN problem p ON p.id = r.problem_id "
                        + "WHERE r.canceled = false AND r.user_id IN (" + ph + ")" + win
                        + "GROUP BY r.problem_id, p.pid, p.title, p.difficulty "
                        + "ORDER BY submitted_students DESC, avg_score ASC, r.problem_id ASC LIMIT " + (problemLimit + 1),
                p1.toArray())) {
            Map<String, Object> m = new LinkedHashMap<>();
            long submitted = num(r.get("submitted_students"));
            long acStu = num(r.get("ac_students"));
            long subs = num(r.get("submissions"));
            long acSubs = num(r.get("ac_submissions"));
            m.put("problemId", num(r.get("problem_id")));
            m.put("pid", r.get("problem_pid"));
            m.put("title", r.get("problem_title"));
            m.put("difficulty", r.get("difficulty"));
            m.put("submittedStudents", submitted);
            m.put("acStudents", acStu);
            m.put("passRate", ratioPercent(acStu, submitted));
            m.put("submissions", subs);
            m.put("acSubmissions", acSubs);
            m.put("submitAcRate", ratioPercent(acSubs, subs));
            m.put("avgScore", r.get("avg_score"));
            problemStats.add(m);
        }
        boolean problemHasMore = problemStats.size() > problemLimit;
        if (problemHasMore) {
            problemStats = new ArrayList<>(problemStats.subList(0, problemLimit));
        }
        out.put("problemStats", problemStats);
        out.put("problemStatsHasMore", problemHasMore);

        // 直接挑出通过率最低的薄弱题（提交人数达到阈值才参与排名，避免 1 人提交造成的噪声）
        int minSubmitted = Math.max(2, (int) Math.ceil(students.size() * 0.15));
        List<Map<String, Object>> weak = new ArrayList<>();
        for (Map<String, Object> m : problemStats) {
            if (num(m.get("submittedStudents")) >= minSubmitted) {
                weak.add(m);
            }
        }
        weak.sort((a, b) -> {
            int c = Double.compare(((Number) a.get("passRate")).doubleValue(), ((Number) b.get("passRate")).doubleValue());
            if (c != 0) {
                return c;
            }
            double aa = a.get("avgScore") == null ? 0 : ((Number) a.get("avgScore")).doubleValue();
            double bb = b.get("avgScore") == null ? 0 : ((Number) b.get("avgScore")).doubleValue();
            return Double.compare(aa, bb);
        });
        List<Map<String, Object>> weakest = new ArrayList<>();
        for (Map<String, Object> m : weak) {
            if (weakest.size() >= WEAKEST_LIMIT) {
                break;
            }
            Map<String, Object> wm = new LinkedHashMap<>();
            wm.put("problemId", m.get("problemId"));
            wm.put("pid", m.get("pid"));
            wm.put("title", m.get("title"));
            wm.put("passRate", m.get("passRate"));
            wm.put("submittedStudents", m.get("submittedStudents"));
            wm.put("acStudents", m.get("acStudents"));
            wm.put("avgScore", m.get("avgScore"));
            wm.put("submissions", m.get("submissions"));
            weakest.add(wm);
        }
        out.put("weakestProblems", weakest);
        out.put("weakestRule", "从 problemStats 中取提交人数 ≥ " + minSubmitted + " 的题，按 passRate 升序、avgScore 升序取前 " + WEAKEST_LIMIT + " 题");

        // 3) 学生个人汇总（AC 题数少的在前，便于找需重点关注的学生）
        List<Map<String, Object>> studentStats = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT r.user_id, u.username, u.realname, COUNT(*) AS submissions, "
                        + "COUNT(*) FILTER (WHERE r.status = 'AC') AS ac_submissions, "
                        + "COUNT(DISTINCT r.problem_id) AS attempted_problems, "
                        + "COUNT(DISTINCT r.problem_id) FILTER (WHERE r.status = 'AC') AS ac_problems, "
                        + "MAX(r.created_at) AS last_submit_at "
                        + "FROM record r JOIN users u ON u.id = r.user_id "
                        + "WHERE r.canceled = false AND r.user_id IN (" + ph + ")" + win
                        + "GROUP BY r.user_id, u.username, u.realname "
                        + "ORDER BY ac_problems ASC, submissions DESC LIMIT 80", p1.toArray())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", num(r.get("user_id")));
            m.put("username", r.get("username"));
            m.put("realname", r.get("realname"));
            m.put("submissions", num(r.get("submissions")));
            m.put("acSubmissions", num(r.get("ac_submissions")));
            m.put("attemptedProblems", num(r.get("attempted_problems")));
            m.put("acProblems", num(r.get("ac_problems")));
            m.put("lastSubmitAt", ts(r.get("last_submit_at")));
            studentStats.add(m);
        }
        out.put("studentStats", studentStats);

        // 4) 时间范围内零提交的学生（需要跟进）
        List<Map<String, Object>> inactive = new ArrayList<>();
        List<Object> p4 = new ArrayList<>();
        p4.add(classId);
        p4.add(w.from().toString());
        p4.add(w.to().toString());
        Set<Long> staff = userRoleService.staffUserIds();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT u.id, u.username, u.realname FROM clazz_member cm JOIN users u ON u.id = cm.user_id "
                        + "WHERE cm.clazz_id = ? AND NOT EXISTS (SELECT 1 FROM record r WHERE r.user_id = cm.user_id "
                        + "AND r.canceled = false" + win + ") ORDER BY u.username LIMIT 100", p4.toArray())) {
            long uid = num(r.get("id"));
            if (staff.contains(uid)) {
                continue;
            }
            if (inactive.size() >= 50) {
                break;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", uid);
            m.put("username", r.get("username"));
            m.put("realname", r.get("realname"));
            inactive.add(m);
        }
        out.put("inactiveStudents", inactive);
        out.put("inactiveCount", inactive.size());

        Map<String, Object> metricDefs = new LinkedHashMap<>();
        metricDefs.put("passRate", "题目通过率（百分比，0~100）= acStudents ÷ submittedStudents，即提交过该题的学生中有 AC 记录的人数占比；与提交次数无关");
        metricDefs.put("submitAcRate", "提交通过率（百分比，0~100）= acSubmissions ÷ submissions");
        metricDefs.put("avgScore", "该题所有未取消提交的平均得分");
        metricDefs.put("inactiveStudents", "统计时间范围内没有任何未取消提交的班级学生");
        metricDefs.put("problemStats", "按提交人数降序排列，最多 " + problemLimit + " 题；problemStatsHasMore=true 表示还有更多题未列出");
        metricDefs.put("weakestProblems", out.get("weakestRule"));
        out.put("metricDefs", metricDefs);

        return new ToolResult(true, json(out),
                String.valueOf(cls.get("name")) + " · " + students.size() + " 名学生 · " + w.from() + " ~ " + w.to());
    }

    // ------------------------------------------------------------------
    // 工具 7：班级考勤与请假
    // ------------------------------------------------------------------

    private ToolResult toolGetAttendance(CurrentUser cu, JsonNode args) {
        Set<Long> myClasses = classIds(cu);
        Long classId = longArg(args, "classId");
        Long userId = longArg(args, "userId");
        List<Long> scopeClasses;
        if (classId != null) {
            requireMyClass(myClasses, classId);
            scopeClasses = List.of(classId);
        } else {
            scopeClasses = new ArrayList<>(myClasses);
        }
        if (userId != null) {
            requireMyStudent(cu, userId);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        if (scopeClasses.isEmpty()) {
            out.put("attendanceSessions", List.of());
            out.put("studentAttendance", List.of());
            out.put("leaves", List.of());
            out.put("note", "你名下暂无班级，无法查看考勤数据。");
            return new ToolResult(true, json(out), "名下暂无班级");
        }
        Window w = window(args, 30);
        String ph = marks(scopeClasses.size());
        String presentExpr = "(s.correction = 'ABSENT') IS NOT TRUE AND (s.correction = 'PRESENT' OR s.signed_at IS NOT NULL)";

        // 指定学生时，先取该学生每次考勤的个人状态（避免影响每场考勤的班级汇总）
        Map<Long, Map<String, Object>> ownBySession = new HashMap<>();
        if (userId != null) {
            List<Object> op = new ArrayList<>();
            op.add(userId);
            op.addAll(scopeClasses);
            op.add(w.from().toString());
            op.add(w.to().toString());
            for (Map<String, Object> r : jdbc.queryForList(
                    "SELECT s.session_id, s.signed_at, s.correction, s.seat, s.reported_name, s.login_at "
                            + "FROM clazz_attendance_student s JOIN clazz_attendance a ON a.id = s.session_id "
                            + "WHERE s.user_id = ? AND a.clazz_id IN (" + ph + ") "
                            + "AND a.started_at >= ?::date AND a.started_at < (?::date + INTERVAL '1 day')",
                    op.toArray())) {
                ownBySession.put(num(r.get("session_id")), r);
            }
        }

        List<Object> sp = new ArrayList<>(scopeClasses);
        sp.add(w.from().toString());
        sp.add(w.to().toString());
        List<Map<String, Object>> sessions = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT a.id, a.clazz_id, c.name AS class_name, a.started_at, a.deadline, "
                        + "COUNT(s.user_id) AS total_students, "
                        + "COUNT(s.user_id) FILTER (WHERE " + presentExpr + ") AS present_count, "
                        + "COUNT(s.user_id) FILTER (WHERE (" + presentExpr + ") IS NOT TRUE) AS absent_count, "
                        + "COUNT(s.user_id) FILTER (WHERE s.signed_at IS NOT NULL AND s.signed_at > a.deadline) AS late_count "
                        + "FROM clazz_attendance a JOIN clazz c ON c.id = a.clazz_id AND c.deleted = false "
                        + "LEFT JOIN clazz_attendance_student s ON s.session_id = a.id "
                        + "WHERE a.clazz_id IN (" + ph + ") "
                        + "AND a.started_at >= ?::date AND a.started_at < (?::date + INTERVAL '1 day') "
                        + "GROUP BY a.id, a.clazz_id, c.name, a.started_at, a.deadline "
                        + "ORDER BY a.started_at DESC LIMIT 30", sp.toArray())) {
            Map<String, Object> m = new LinkedHashMap<>();
            long sid = num(r.get("id"));
            m.put("sessionId", sid);
            m.put("classId", num(r.get("clazz_id")));
            m.put("className", r.get("class_name"));
            m.put("startedAt", ts(r.get("started_at")));
            m.put("deadline", ts(r.get("deadline")));
            m.put("totalStudents", num(r.get("total_students")));
            m.put("present", num(r.get("present_count")));
            m.put("absent", num(r.get("absent_count")));
            m.put("late", num(r.get("late_count")));
            if (userId != null) {
                Map<String, Object> own = ownBySession.get(sid);
                if (own == null) {
                    m.put("studentStatus", "未参与本次考勤");
                } else {
                    String corr = own.get("correction") == null ? null : String.valueOf(own.get("correction"));
                    boolean signed = own.get("signed_at") != null;
                    boolean present = !"ABSENT".equals(corr) && ("PRESENT".equals(corr) || signed);
                    Map<String, Object> sm = new LinkedHashMap<>();
                    sm.put("status", present ? "PRESENT" : "ABSENT");
                    sm.put("signedAt", ts(own.get("signed_at")));
                    sm.put("correction", corr);
                    sm.put("seat", own.get("seat"));
                    m.put("studentStatus", sm);
                }
            }
            sessions.add(m);
        }
        out.put("range", Map.of("from", w.from().toString(), "to", w.to().toString()));
        out.put("attendanceSessions", sessions);

        List<Object> up = new ArrayList<>(scopeClasses);
        up.add(w.from().toString());
        up.add(w.to().toString());
        StringBuilder usql = new StringBuilder(
                "SELECT s.user_id, u.username, u.realname, COUNT(*) AS sessions, "
                        + "COUNT(*) FILTER (WHERE " + presentExpr + ") AS present_count, "
                        + "COUNT(*) FILTER (WHERE (" + presentExpr + ") IS NOT TRUE) AS absent_count, "
                        + "COUNT(*) FILTER (WHERE s.signed_at IS NOT NULL AND s.signed_at > a.deadline) AS late_count, "
                        + "COUNT(*) FILTER (WHERE s.correction IS NOT NULL) AS corrected_count "
                        + "FROM clazz_attendance_student s JOIN clazz_attendance a ON a.id = s.session_id "
                        + "JOIN users u ON u.id = s.user_id "
                        + "WHERE a.clazz_id IN (" + ph + ") "
                        + "AND a.started_at >= ?::date AND a.started_at < (?::date + INTERVAL '1 day') ");
        if (userId != null) {
            usql.append("AND s.user_id = ? ");
            up.add(userId);
        }
        usql.append("GROUP BY s.user_id, u.username, u.realname ORDER BY absent_count DESC, s.user_id LIMIT 80");
        List<Map<String, Object>> studentAttendance = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(usql.toString(), up.toArray())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", num(r.get("user_id")));
            m.put("username", r.get("username"));
            m.put("realname", r.get("realname"));
            m.put("sessions", num(r.get("sessions")));
            m.put("present", num(r.get("present_count")));
            m.put("absent", num(r.get("absent_count")));
            m.put("late", num(r.get("late_count")));
            m.put("corrected", num(r.get("corrected_count")));
            studentAttendance.add(m);
        }
        out.put("studentAttendance", studentAttendance);

        List<Object> lp = new ArrayList<>(scopeClasses);
        lp.add(w.from().toString());
        lp.add(w.to().toString());
        StringBuilder lsql = new StringBuilder(
                "SELECT l.id, l.clazz_id, c.name AS class_name, l.user_id, u.username, u.realname, l.reason, l.status, "
                        + "l.session_id, l.begins_at, l.ends_at, l.created_at "
                        + "FROM clazz_attendance_leave l JOIN users u ON u.id = l.user_id JOIN clazz c ON c.id = l.clazz_id "
                        + "WHERE l.clazz_id IN (" + ph + ") "
                        + "AND COALESCE(l.begins_at, l.created_at) >= ?::date "
                        + "AND COALESCE(l.begins_at, l.created_at) < (?::date + INTERVAL '1 day') ");
        if (userId != null) {
            lsql.append("AND l.user_id = ? ");
            lp.add(userId);
        }
        lsql.append("ORDER BY l.created_at DESC LIMIT 30");
        List<Map<String, Object>> leaves = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(lsql.toString(), lp.toArray())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("leaveId", num(r.get("id")));
            m.put("classId", num(r.get("clazz_id")));
            m.put("className", r.get("class_name"));
            m.put("userId", num(r.get("user_id")));
            m.put("username", r.get("username"));
            m.put("realname", r.get("realname"));
            m.put("reason", r.get("reason"));
            m.put("status", r.get("status"));
            m.put("sessionId", r.get("session_id") == null ? null : num(r.get("session_id")));
            m.put("beginsAt", ts(r.get("begins_at")));
            m.put("endsAt", ts(r.get("ends_at")));
            m.put("createdAt", ts(r.get("created_at")));
            leaves.add(m);
        }
        out.put("leaves", leaves);
        out.put("note", "present = 已签到或老师标记出席；absent = 未签到且未被标记出席；late = 签到时间晚于截止时间；corrected = 被老师人工修正过。");
        String summary = classId == null
                ? "全部班级 · " + sessions.size() + " 次考勤 · " + w.from() + " ~ " + w.to()
                : sessions.size() + " 次考勤 · " + w.from() + " ~ " + w.to();
        return new ToolResult(true, json(out), summary);
    }

    // ------------------------------------------------------------------
    // 工具 8：学生私聊记录
    // ------------------------------------------------------------------

    private ToolResult toolListMessages(CurrentUser cu, JsonNode args) {
        Set<Long> myClasses = classIds(cu);
        Long userId = longArg(args, "userId");
        Long classId = longArg(args, "classId");
        Long peerId = longArg(args, "peerId");
        String keyword = strArg(args, "keyword");
        int limit = clamp(intArg(args, "limit", 30), 1, 100);

        Set<Long> effective = new LinkedHashSet<>();
        if (userId != null) {
            requireMyStudent(cu, userId);
            effective.add(userId);
        } else if (classId != null) {
            requireMyClass(myClasses, classId);
            effective.addAll(studentsOfClass(cu, classId));
        } else {
            effective.addAll(studentsOfClasses(cu, myClasses));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        if (effective.isEmpty()) {
            out.put("count", 0);
            out.put("totalMatched", 0);
            out.put("messages", List.of());
            out.put("note", "你名下没有可查看的学生。");
            return new ToolResult(true, json(out), "没有可查看的学生");
        }
        Window w = window(args, 14);
        List<Object> params = new ArrayList<>();
        StringBuilder cond = new StringBuilder(" WHERE m.deleted_at IS NULL ");
        if (peerId != null) {
            cond.append("AND ((m.from_id = ? AND m.to_id IN (").append(marks(effective.size()))
                    .append(")) OR (m.to_id = ? AND m.from_id IN (").append(marks(effective.size())).append("))) ");
            params.add(peerId);
            params.addAll(effective);
            params.add(peerId);
            params.addAll(effective);
        } else {
            cond.append("AND (m.from_id IN (").append(marks(effective.size()))
                    .append(") OR m.to_id IN (").append(marks(effective.size())).append(")) ");
            params.addAll(effective);
            params.addAll(effective);
        }
        cond.append("AND m.created_at >= ?::date AND m.created_at < (?::date + INTERVAL '1 day') ");
        params.add(w.from().toString());
        params.add(w.to().toString());
        if (keyword != null) {
            cond.append("AND m.content ILIKE ? ESCAPE '\\' ");
            params.add("%" + escapeLike(keyword) + "%");
        }

        Map<String, Object> cntRow = queryOne("SELECT COUNT(*) AS cnt FROM pm_message m" + cond, params.toArray());
        long total = cntRow == null ? 0 : num(cntRow.get("cnt"));

        List<Object> qp = new ArrayList<>(params);
        qp.add(limit + 1);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT m.id, m.from_id, u1.username AS from_username, u1.realname AS from_realname, "
                        + "m.to_id, u2.username AS to_username, u2.realname AS to_realname, "
                        + "LEFT(m.content, 300) AS content, LENGTH(m.content) AS content_length, "
                        + "m.problem_id, m.conversation_id, m.read_at, m.created_at, "
                        + "(m.file_id IS NOT NULL) AS has_file, m.file_name "
                        + "FROM pm_message m JOIN users u1 ON u1.id = m.from_id JOIN users u2 ON u2.id = m.to_id"
                        + cond + "ORDER BY m.created_at DESC, m.id DESC LIMIT ?", qp.toArray());
        boolean truncated = rows.size() > limit;
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 0; i < rows.size() && i < limit; i++) {
            Map<String, Object> r = rows.get(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("messageId", num(r.get("id")));
            m.put("fromUserId", num(r.get("from_id")));
            m.put("fromName", displayName(r.get("from_realname"), r.get("from_username")));
            m.put("fromUsername", r.get("from_username"));
            m.put("toUserId", num(r.get("to_id")));
            m.put("toName", displayName(r.get("to_realname"), r.get("to_username")));
            m.put("toUsername", r.get("to_username"));
            long clen = r.get("content_length") == null ? 0 : num(r.get("content_length"));
            m.put("content", r.get("content") == null ? "" : r.get("content"));
            m.put("contentLength", clen);
            m.put("contentTruncated", clen > 300);
            m.put("hasFile", Boolean.TRUE.equals(r.get("has_file")));
            m.put("fileName", r.get("file_name"));
            m.put("problemId", r.get("problem_id") == null ? null : num(r.get("problem_id")));
            m.put("read", r.get("read_at") != null);
            m.put("createdAt", ts(r.get("created_at")));
            list.add(m);
        }
        out.put("count", list.size());
        out.put("totalMatched", total);
        out.put("truncated", truncated);
        out.put("range", Map.of("from", w.from().toString(), "to", w.to().toString()));
        out.put("messages", list);
        out.put("note", "仅包含与当前老师名下学生相关的站内私聊（已删除的不返回）；单条正文最多显示 300 字，contentTruncated=true 表示原文更长。");
        if (list.isEmpty()) {
            out.put("hint", "该时间范围/筛选条件下没有私聊记录，可放宽 days 或去掉 keyword。");
        }
        return new ToolResult(true, json(out), "返回 " + list.size() + " 条私聊（匹配 " + total + " 条）");
    }

    // ------------------------------------------------------------------
    // 工具 9：每日签到打卡统计
    // ------------------------------------------------------------------

    private ToolResult toolGetCheckinStats(CurrentUser cu, JsonNode args) {
        Set<Long> myClasses = classIds(cu);
        Long userId = longArg(args, "userId");
        Long classId = longArg(args, "classId");
        Set<Long> effective = new LinkedHashSet<>();
        if (userId != null) {
            requireMyStudent(cu, userId);
            effective.add(userId);
        } else if (classId != null) {
            requireMyClass(myClasses, classId);
            effective.addAll(studentsOfClass(cu, classId));
        } else {
            effective.addAll(studentsOfClasses(cu, myClasses));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        if (effective.isEmpty()) {
            out.put("students", List.of());
            out.put("note", "你名下没有可查看的学生。");
            return new ToolResult(true, json(out), "没有可查看的学生");
        }
        Window w = window(args, 30);
        long days = java.time.temporal.ChronoUnit.DAYS.between(w.from(), w.to()) + 1;

        List<Object> p = new ArrayList<>();
        p.add(w.from().toString());
        p.add(w.to().toString());
        p.addAll(effective);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT u.id AS user_id, u.username, u.realname, COUNT(cr.id) AS checkins, "
                        + "MAX(cr.checkin_date) AS last_checkin_date "
                        + "FROM users u LEFT JOIN checkin_record cr ON cr.user_id = u.id "
                        + "AND cr.checkin_date >= ?::date AND cr.checkin_date <= ?::date "
                        + "WHERE u.id IN (" + marks(effective.size()) + ") "
                        + "GROUP BY u.id, u.username, u.realname ORDER BY checkins ASC, u.username LIMIT 100",
                p.toArray());

        Map<Long, Map<String, Object>> latest = new HashMap<>();
        List<Object> lp = new ArrayList<>();
        lp.add(w.to().toString());
        lp.addAll(effective);
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT DISTINCT ON (user_id) user_id, continuous_days FROM checkin_record "
                        + "WHERE checkin_date <= ?::date AND user_id IN (" + marks(effective.size()) + ") "
                        + "ORDER BY user_id, checkin_date DESC", lp.toArray())) {
            latest.put(num(r.get("user_id")), r);
        }

        List<Map<String, Object>> students = new ArrayList<>();
        long totalCheckins = 0;
        int checkedIn = 0;
        for (Map<String, Object> r : rows) {
            long uid = num(r.get("user_id"));
            long cnt = r.get("checkins") == null ? 0 : num(r.get("checkins"));
            totalCheckins += cnt;
            if (cnt > 0) {
                checkedIn++;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", uid);
            m.put("username", r.get("username"));
            m.put("realname", r.get("realname"));
            m.put("checkins", cnt);
            Map<String, Object> lt = latest.get(uid);
            m.put("continuousDays", lt == null ? 0 : num(lt.get("continuous_days")));
            m.put("lastCheckinDate", r.get("last_checkin_date") == null ? null : String.valueOf(r.get("last_checkin_date")));
            students.add(m);
        }
        out.put("range", Map.of("from", w.from().toString(), "to", w.to().toString(), "days", days));
        out.put("studentCount", effective.size());
        out.put("checkedInStudents", checkedIn);
        out.put("totalCheckins", totalCheckins);
        out.put("students", students);
        if (userId != null) {
            List<Map<String, Object>> records = new ArrayList<>();
            for (Map<String, Object> r : jdbc.queryForList(
                    "SELECT checkin_date, continuous_days, luck_name, created_at FROM checkin_record "
                            + "WHERE user_id = ? AND checkin_date >= ?::date AND checkin_date <= ?::date "
                            + "ORDER BY checkin_date DESC LIMIT 60",
                    userId, w.from().toString(), w.to().toString())) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("date", String.valueOf(r.get("checkin_date")));
                m.put("continuousDays", num(r.get("continuous_days")));
                m.put("luckName", r.get("luck_name"));
                m.put("createdAt", ts(r.get("created_at")));
                records.add(m);
            }
            out.put("recentCheckins", records);
        }
        out.put("note", "checkins = 时间范围内签到天数；continuousDays = 最近一次连续签到天数；students 按 checkins 升序，靠前的是打卡最少的学生。");
        return new ToolResult(true, json(out),
                checkedIn + "/" + effective.size() + " 人有签到 · " + w.from() + " ~ " + w.to());
    }

    // ------------------------------------------------------------------
    // 工具 10：学生讨论区发帖与题解
    // ------------------------------------------------------------------

    private ToolResult toolListStudentPosts(CurrentUser cu, JsonNode args) {
        Set<Long> myClasses = classIds(cu);
        Long userId = longArg(args, "userId");
        Long classId = longArg(args, "classId");
        String keyword = strArg(args, "keyword");
        String type = strArg(args, "type");
        int limit = clamp(intArg(args, "limit", 30), 1, 60);

        Set<Long> effective = new LinkedHashSet<>();
        if (userId != null) {
            requireMyStudent(cu, userId);
            effective.add(userId);
        } else if (classId != null) {
            requireMyClass(myClasses, classId);
            effective.addAll(studentsOfClass(cu, classId));
        } else {
            effective.addAll(studentsOfClasses(cu, myClasses));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        if (effective.isEmpty()) {
            out.put("count", 0);
            out.put("posts", List.of());
            out.put("note", "你名下没有可查看的学生。");
            return new ToolResult(true, json(out), "没有可查看的学生");
        }
        boolean wantDiscussion = type == null || !"solution".equalsIgnoreCase(type);
        boolean wantSolution = type == null || !"discussion".equalsIgnoreCase(type);
        if (!wantDiscussion && !wantSolution) {
            throw new IllegalArgumentException("type 只能是 discussion / solution");
        }
        Window w = window(args, 30);
        List<Map<String, Object>> merged = new ArrayList<>();

        if (wantDiscussion) {
            List<Object> dp = new ArrayList<>(effective);
            dp.add(w.from().toString());
            dp.add(w.to().toString());
            StringBuilder dsql = new StringBuilder(
                    "SELECT 'discussion' AS kind, d.id AS post_id, d.title, LEFT(COALESCE(d.content, ''), 240) AS snippet, "
                            + "d.category, NULL::varchar AS status, d.problem_id, p.pid AS problem_pid, "
                            + "p.title AS problem_title, d.author_id AS user_id, u.username, u.realname, "
                            + "d.created_at, d.views, "
                            + "(SELECT COUNT(*) FROM discussion_reply r WHERE r.discussion_id = d.id AND r.deleted = false) AS replies "
                            + "FROM discussion d JOIN users u ON u.id = d.author_id LEFT JOIN problem p ON p.id = d.problem_id "
                            + "WHERE d.deleted = false AND d.author_id IN (" + marks(effective.size()) + ") "
                            + "AND d.created_at >= ?::date AND d.created_at < (?::date + INTERVAL '1 day') ");
            if (keyword != null) {
                dsql.append("AND (d.title ILIKE ? ESCAPE '\\' OR COALESCE(d.content, '') ILIKE ? ESCAPE '\\') ");
                String pat = "%" + escapeLike(keyword) + "%";
                dp.add(pat);
                dp.add(pat);
            }
            dsql.append("ORDER BY d.created_at DESC LIMIT ?");
            dp.add(limit + 1);
            for (Map<String, Object> r : jdbc.queryForList(dsql.toString(), dp.toArray())) {
                merged.add(postBrief(r));
            }
        }
        if (wantSolution) {
            List<Object> sp = new ArrayList<>(effective);
            sp.add(w.from().toString());
            sp.add(w.to().toString());
            StringBuilder ssql = new StringBuilder(
                    "SELECT 'solution' AS kind, s.id AS post_id, s.title, LEFT(COALESCE(s.content, ''), 240) AS snippet, "
                            + "''::varchar AS category, s.status, s.problem_id, p.pid AS problem_pid, "
                            + "p.title AS problem_title, s.author_id AS user_id, u.username, u.realname, "
                            + "s.created_at, s.views, "
                            + "(SELECT COUNT(*) FROM solution_reply r WHERE r.solution_id = s.id AND r.deleted = false) AS replies "
                            + "FROM solution s JOIN users u ON u.id = s.author_id LEFT JOIN problem p ON p.id = s.problem_id "
                            + "WHERE s.deleted = false AND s.author_id IN (" + marks(effective.size()) + ") "
                            + "AND s.created_at >= ?::date AND s.created_at < (?::date + INTERVAL '1 day') ");
            if (keyword != null) {
                ssql.append("AND (s.title ILIKE ? ESCAPE '\\' OR COALESCE(s.content, '') ILIKE ? ESCAPE '\\') ");
                String pat = "%" + escapeLike(keyword) + "%";
                sp.add(pat);
                sp.add(pat);
            }
            ssql.append("ORDER BY s.created_at DESC LIMIT ?");
            sp.add(limit + 1);
            for (Map<String, Object> r : jdbc.queryForList(ssql.toString(), sp.toArray())) {
                merged.add(postBrief(r));
            }
        }
        merged.sort((a, b) -> String.valueOf(b.get("createdAt")).compareTo(String.valueOf(a.get("createdAt"))));
        boolean truncated = merged.size() > limit;
        List<Map<String, Object>> posts = new ArrayList<>(merged.subList(0, Math.min(limit, merged.size())));

        out.put("count", posts.size());
        out.put("truncated", truncated);
        out.put("range", Map.of("from", w.from().toString(), "to", w.to().toString()));
        out.put("posts", posts);
        out.put("note", "kind=discussion 为讨论区帖子，kind=solution 为题解；仅统计当前老师名下学生发布的内容。");
        return new ToolResult(true, json(out), "返回 " + posts.size() + " 条发帖/题解" + (truncated ? "（已截断）" : ""));
    }

    private Map<String, Object> postBrief(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", r.get("kind"));
        m.put("postId", num(r.get("post_id")));
        m.put("title", r.get("title"));
        m.put("snippet", r.get("snippet"));
        m.put("category", r.get("category"));
        m.put("status", r.get("status"));
        m.put("problemId", r.get("problem_id") == null ? null : num(r.get("problem_id")));
        m.put("problemPid", r.get("problem_pid"));
        m.put("problemTitle", r.get("problem_title"));
        m.put("userId", num(r.get("user_id")));
        m.put("username", r.get("username"));
        m.put("studentName", displayName(r.get("realname"), r.get("username")));
        m.put("createdAt", ts(r.get("created_at")));
        m.put("views", r.get("views") == null ? 0 : num(r.get("views")));
        m.put("replies", r.get("replies") == null ? 0 : num(r.get("replies")));
        return m;
    }

    // ------------------------------------------------------------------
    // 权限 / 范围
    // ------------------------------------------------------------------

    private Set<Long> classIds(CurrentUser cu) {
        Set<Long> ids = teachingScope.classes(cu);
        return ids == null ? Set.of() : ids;
    }

    private void requireMyClass(Set<Long> myClasses, long classId) {
        if (!myClasses.contains(classId)) {
            throw new ToolAccessException("无权查看 classId=" + classId + "：该班级不在你名下");
        }
    }

    private void requireMyStudent(CurrentUser cu, long userId) {
        if (!studentsOfClasses(cu, classIds(cu)).contains(userId)) {
            throw new ToolAccessException("无权查看 userId=" + userId + "：该学生不在你负责的班级中");
        }
    }

    private List<Map<String, Object>> listClasses(CurrentUser cu) {
        Set<Long> ids = classIds(cu);
        if (ids.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, name FROM clazz WHERE deleted = false AND id IN (" + marks(ids.size()) + ") ORDER BY id",
                ids.toArray());
        Map<Long, Integer> counts = new HashMap<>();
        Set<Long> staff = userRoleService.staffUserIds();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT clazz_id, user_id FROM clazz_member WHERE clazz_id IN (" + marks(ids.size()) + ")",
                ids.toArray())) {
            long uid = num(r.get("user_id"));
            if (!staff.contains(uid)) {
                counts.merge(num(r.get("clazz_id")), 1, Integer::sum);
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            long id = num(r.get("id"));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("name", r.get("name"));
            m.put("studentCount", counts.getOrDefault(id, 0));
            out.add(m);
        }
        return out;
    }

    private Set<Long> studentsOfClass(CurrentUser cu, long classId) {
        Set<Long> staff = userRoleService.staffUserIds();
        Set<Long> out = new LinkedHashSet<>();
        for (Object uid : jdbc.queryForList(
                "SELECT user_id FROM clazz_member WHERE clazz_id = ?", Long.class, classId)) {
            long id = ((Number) uid).longValue();
            if (!staff.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    private Set<Long> studentsOfClasses(CurrentUser cu, Collection<Long> classIds) {
        if (classIds == null || classIds.isEmpty()) {
            return Set.of();
        }
        Set<Long> staff = userRoleService.staffUserIds();
        Set<Long> out = new LinkedHashSet<>();
        for (Object uid : jdbc.queryForList(
                "SELECT DISTINCT user_id FROM clazz_member WHERE clazz_id IN (" + marks(classIds.size()) + ")",
                Long.class, classIds.toArray())) {
            long id = ((Number) uid).longValue();
            if (!staff.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 查询辅助
    // ------------------------------------------------------------------

    /** 全部时间：每个学生的提交数 / AC 次数 / AC 题数 / 最近提交时间。 */
    private Map<Long, Map<String, Object>> allTimeStats(Set<Long> userIds) {
        Map<Long, Map<String, Object>> out = new HashMap<>();
        if (userIds.isEmpty()) {
            return out;
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT r.user_id AS user_id, COUNT(*) AS total, "
                        + "COUNT(*) FILTER (WHERE r.status = 'AC') AS ac_submissions, "
                        + "COUNT(DISTINCT r.problem_id) FILTER (WHERE r.status = 'AC') AS ac_problems, "
                        + "MAX(r.created_at) AS last_submit_at "
                        + "FROM record r WHERE r.canceled = false AND r.user_id IN (" + marks(userIds.size()) + ") "
                        + "GROUP BY r.user_id", userIds.toArray());
        for (Map<String, Object> r : rows) {
            out.put(num(r.get("user_id")), r);
        }
        return out;
    }

    private Map<String, Object> submissionBrief(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("recordId", num(r.get("record_id")));
        m.put("userId", num(r.get("user_id")));
        m.put("username", r.get("username"));
        m.put("studentName", displayName(r.get("realname"), r.get("username")));
        m.put("problemId", r.get("problem_id") == null ? null : num(r.get("problem_id")));
        m.put("problemPid", r.get("problem_pid"));
        m.put("problemTitle", r.get("problem_title"));
        m.put("contestId", r.get("contest_id") == null ? null : num(r.get("contest_id")));
        m.put("contestTitle", r.get("contest_title"));
        m.put("status", r.get("status"));
        m.put("score", r.get("score"));
        m.put("timeMs", r.get("time_ms"));
        m.put("memoryKb", r.get("memory_kb"));
        m.put("language", r.get("language"));
        m.put("aidLevel", r.get("aid_level_at_submit"));
        m.put("createdAt", ts(r.get("created_at")));
        return m;
    }

    /** 读取提交源码文件（只读，防路径越界：仅接受存储根目录下的相对路径）。 */
    private String readCode(Object codePathObj) {
        if (codePathObj == null) {
            return null;
        }
        String codePath = String.valueOf(codePathObj);
        if (codePath.isBlank() || "pending".equals(codePath)) {
            return null;
        }
        try {
            Path root = storage.rootPath().toAbsolutePath().normalize();
            Path path = root.resolve(codePath).normalize();
            if (!path.startsWith(root) || !Files.isRegularFile(path)) {
                return null;
            }
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("读取提交源码失败: {}", e.getMessage());
            return null;
        }
    }

    private Map<String, Object> queryOne(String sql, Object... args) {
        List<Map<String, Object>> rows = jdbc.queryForList(sql, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    // ------------------------------------------------------------------
    // 审计
    // ------------------------------------------------------------------

    private void audit(CurrentUser cu, String tool, JsonNode args, boolean ok, String err) {
        try {
            AuditLog e = new AuditLog();
            e.setActorId(cu == null ? null : cu.id());
            e.setActorName(cu == null ? null : cu.username());
            e.setAction(ok ? "teacher.ai.tool" : "teacher.ai.tool.denied");
            e.setTargetType("teacher_ai_tool");
            e.setTargetId(tool);
            e.setTargetName(labelOf(tool));
            e.setSuccess(ok);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("tool", tool);
            detail.put("args", trimTo(args == null ? "{}" : args.toString(), 400));
            if (err != null) {
                detail.put("error", trimTo(err, 200));
            }
            e.setDetail(json(detail));
            auditService.record(e);
        } catch (Exception ex) {
            log.warn("写工具调用审计失败: {}", ex.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // 参数解析
    // ------------------------------------------------------------------

    private record Window(LocalDate from, LocalDate to) {
    }

    /** 带默认值的时间窗：不传 from/to/days → 最近 defaultDays 天（含今天）。 */
    private Window window(JsonNode args, int defaultDays) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate from = dateArg(args, "from");
        LocalDate to = dateArg(args, "to");
        Integer days = intArgObj(args, "days");
        if (from == null && to == null) {
            int d = clamp(days != null ? days : defaultDays, 1, 180);
            return new Window(today.minusDays(d - 1L), today);
        }
        if (to == null) {
            to = today;
        }
        if (from == null) {
            from = to.minusDays(defaultDays - 1L);
        }
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from 不能晚于 to");
        }
        if (from.isBefore(to.minusDays(180))) {
            from = to.minusDays(180);
        }
        return new Window(from, to);
    }

    /** 可选时间窗：不传任何时间参数 → null（不限时间）。 */
    private Window optionalWindow(JsonNode args) {
        LocalDate from = dateArg(args, "from");
        LocalDate to = dateArg(args, "to");
        Integer days = intArgObj(args, "days");
        if (from == null && to == null && days == null) {
            return null;
        }
        return window(args, 30);
    }

    private LocalDate dateArg(JsonNode args, String key) {
        String s = strArg(args, key);
        if (s == null) {
            return null;
        }
        try {
            return LocalDate.parse(s);
        } catch (Exception e) {
            throw new IllegalArgumentException(key + " 需为 YYYY-MM-DD 格式");
        }
    }

    private static String strArg(JsonNode args, String key) {
        JsonNode n = args.path(key);
        if (n.isTextual() && !n.asText().isBlank()) {
            return n.asText().trim();
        }
        if (n.isNumber()) {
            return n.asText();
        }
        return null;
    }

    private static Long longArg(JsonNode args, String key) {
        JsonNode n = args.path(key);
        if (n.isNumber()) {
            return n.asLong();
        }
        if (n.isTextual()) {
            try {
                return Long.parseLong(n.asText().trim());
            } catch (Exception ignore) {
                return null;
            }
        }
        return null;
    }

    private static Integer intArgObj(JsonNode args, String key) {
        Long v = longArg(args, key);
        return v == null ? null : v.intValue();
    }

    private static int intArg(JsonNode args, String key, int def) {
        Integer v = intArgObj(args, key);
        return v == null ? def : v;
    }

    private static boolean boolArg(JsonNode args, String key) {
        JsonNode n = args.path(key);
        if (n.isBoolean()) {
            return n.asBoolean();
        }
        if (n.isTextual()) {
            String t = n.asText().trim();
            return "true".equalsIgnoreCase(t) || "1".equals(t) || "yes".equalsIgnoreCase(t);
        }
        if (n.isNumber()) {
            return n.asInt() != 0;
        }
        return false;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------

    private static String marks(int n) {
        return String.join(",", Collections.nCopies(n, "?"));
    }

    private static long num(Object o) {
        if (o instanceof Number n) {
            return n.longValue();
        }
        return o == null ? 0 : Long.parseLong(o.toString());
    }

    private static String ts(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof OffsetDateTime odt) {
            return odt.atZoneSameInstant(ZONE).format(TS_FMT);
        }
        if (o instanceof java.sql.Timestamp t) {
            return t.toInstant().atZone(ZONE).format(TS_FMT);
        }
        if (o instanceof java.time.Instant it) {
            return it.atZone(ZONE).format(TS_FMT);
        }
        if (o instanceof java.time.LocalDateTime ldt) {
            return ldt.format(TS_FMT);
        }
        return o.toString();
    }

    private static String displayName(Object realname, Object username) {
        String r = realname == null ? "" : String.valueOf(realname).trim();
        if (!r.isEmpty()) {
            return r;
        }
        return username == null ? "未知学生" : String.valueOf(username);
    }

    private static String trimTo(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** 百分比，保留 1 位小数；分母为 0 时返回 0.0。 */
    private static double ratioPercent(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return Math.round(numerator * 1000.0 / denominator) / 10.0;
    }

    private String json(Object o) {
        try {
            String s = objectMapper.writeValueAsString(o);
            if (s.length() > MAX_TOOL_RESULT_CHARS) {
                return s.substring(0, MAX_TOOL_RESULT_CHARS) + "…(结果过长已截断)";
            }
            return s;
        } catch (Exception e) {
            return "{\"error\":\"结果序列化失败\"}";
        }
    }

    private String errorJson(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("error", message == null ? "查询失败" : message);
        return json(m);
    }

    // ------------------------------------------------------------------
    // 工具定义（OpenAI function calling JSON Schema）
    // ------------------------------------------------------------------

    private static List<Map<String, Object>> buildDefinitions() {
        List<Map<String, Object>> defs = new ArrayList<>();
        defs.add(fn("list_my_classes",
                "列出当前教师负责/任教的所有班级（班级 id、名称、学生人数）。查看任何学生或班级数据前先调用它确认班级 id。",
                Map.of(), List.of()));
        defs.add(fn("list_students",
                "列出我名下班级的学生（姓名、用户名、userId、班级、提交与 AC 统计）。不传 classId 时列出我全部班级的学生；可用 keyword 按用户名或姓名过滤。",
                props(
                        "classId", prop("integer", "班级 id（来自 list_my_classes）；不传则查全部班级"),
                        "keyword", prop("string", "按用户名或姓名模糊过滤，可空")),
                List.of()));
        defs.add(fn("get_student_profile",
                "查看某个学生（必须在我名下班级）的学情档案：时间范围内的提交次数、AC 次数、AC 题数、状态分布、按难度分布、AI 辅助使用次数、考勤出勤/缺勤/迟到、每日签到打卡、私聊收发条数、最近参加的作业/比赛、最近提交记录。",
                props(
                        "userId", prop("integer", "学生 userId（来自 list_students）"),
                        "days", prop("integer", "统计最近多少天，1~180，默认 30")),
                List.of("userId")));
        defs.add(fn("list_submissions",
                "查询我名下学生的提交记录列表（按时间倒序，最多 50 条）。可按学生、班级、题目、状态、作业/比赛、时间范围筛选。只读，不返回源码（源码用 get_submission 查）。",
                props(
                        "userId", prop("integer", "只看某个学生（必须在我名下班级）"),
                        "classId", prop("integer", "只看某个班级的学生（必须是我名下班级）"),
                        "problemId", prop("integer", "题目内部 id（problem.id）"),
                        "status", prop("string", "判题状态：AC / WA / TLE / MLE / RE / CE 等"),
                        "contestId", prop("integer", "作业/比赛 id"),
                        "from", prop("string", "起始日期 YYYY-MM-DD（含）"),
                        "to", prop("string", "结束日期 YYYY-MM-DD（含）"),
                        "days", prop("integer", "最近多少天（与 from/to 二选一，1~180）"),
                        "limit", prop("integer", "返回条数 1~50，默认 20")),
                List.of()));
        defs.add(fn("get_submission",
                "查看某一条提交的判题结果（只读）：状态、得分、耗时内存、编译信息、测试点汇总。默认只返回失败测试点样例，不含源码。只有老师明确要求分析这份代码的写法/错误原因时才传 includeCode=true 获取源码（超过 6000 字截断）与全部测试点。统计类问题不要调用本工具查看源码，最多用默认参数看判题结果。",
                props(
                        "recordId", prop("integer", "提交记录 id（来自 list_submissions / get_student_profile）"),
                        "includeCode", prop("boolean", "是否返回源代码与全部测试点，默认 false；仅在老师明确要求看代码/分析代码时传 true")),
                List.of("recordId")));
        defs.add(fn("get_class_stats",
                "统计某个班级（必须是我名下班级）在时间范围内的学情（一次调用即可拿到班级全貌，优先使用）：判题状态分布、每题提交人数 / AC 人数 / 通过率 passRate / 平均分（problemStats）、通过率最低的薄弱题（weakestProblems）、每个学生的提交与 AC 题数、时间范围内零提交的学生名单（inactiveStudents）。返回中的 metricDefs 给出各指标口径。",
                props(
                        "classId", prop("integer", "班级 id（来自 list_my_classes）"),
                        "from", prop("string", "起始日期 YYYY-MM-DD（含）"),
                        "to", prop("string", "结束日期 YYYY-MM-DD（含）"),
                        "days", prop("integer", "最近多少天（与 from/to 二选一，1~180，默认 30）")),
                List.of("classId")));
        defs.add(fn("get_attendance",
                "查询我名下班级在时间范围内的考勤（机房签到）情况：每次考勤的班级签到/缺勤/迟到人数、每个学生的出勤与缺勤统计（按缺勤多排序）、请假记录。可按班级或某个学生筛选。",
                props(
                        "classId", prop("integer", "班级 id（来自 list_my_classes）；不传则汇总我全部班级"),
                        "userId", prop("integer", "只看某个学生（必须在我名下班级），可空"),
                        "from", prop("string", "起始日期 YYYY-MM-DD（含）"),
                        "to", prop("string", "结束日期 YYYY-MM-DD（含）"),
                        "days", prop("integer", "最近多少天（与 from/to 二选一，1~180，默认 30）")),
                List.of()));
        defs.add(fn("list_messages",
                "查询站内私聊记录（只读）：仅返回与当前老师名下学生相关的消息（学生发出的或收到的），包含发送者、接收者、正文摘要（最多 300 字）、是否含附件、是否已读、时间。可按学生、班级、聊天对象、关键词、时间范围筛选。",
                props(
                        "userId", prop("integer", "只看某个学生参与的私聊（必须在我名下班级）"),
                        "classId", prop("integer", "只看某个班级学生参与的私聊（必须是我名下班级）"),
                        "peerId", prop("integer", "只看这些学生与某个指定用户的私聊（用户 id），可空"),
                        "keyword", prop("string", "按消息正文关键词模糊过滤，可空"),
                        "from", prop("string", "起始日期 YYYY-MM-DD（含）"),
                        "to", prop("string", "结束日期 YYYY-MM-DD（含）"),
                        "days", prop("integer", "最近多少天（与 from/to 二选一，1~180，默认 14）"),
                        "limit", prop("integer", "返回条数 1~100，默认 30")),
                List.of()));
        defs.add(fn("get_checkin_stats",
                "统计我名下学生的每日签到打卡情况（站点打卡）：时间范围内每人签到天数、最近连续签到天数、最后签到日期；可按班级或某个学生筛选。可识别长期不打卡/断签的学生。",
                props(
                        "classId", prop("integer", "班级 id（来自 list_my_classes）；不传则统计我全部班级"),
                        "userId", prop("integer", "只看某个学生（必须在我名下班级），可空"),
                        "from", prop("string", "起始日期 YYYY-MM-DD（含）"),
                        "to", prop("string", "结束日期 YYYY-MM-DD（含）"),
                        "days", prop("integer", "最近多少天（与 from/to 二选一，1~180，默认 30）")),
                List.of()));
        defs.add(fn("list_student_posts",
                "查询我名下学生在讨论区发布的帖子与题解（只读）：标题、内容摘要、所属题目、发布时间、浏览数与回复数。可按学生、班级、类型、关键词、时间范围筛选。",
                props(
                        "userId", prop("integer", "只看某个学生（必须在我名下班级）"),
                        "classId", prop("integer", "只看某个班级的学生（必须是我名下班级）"),
                        "type", prop("string", "discussion=只看讨论帖，solution=只看题解；不传为全部"),
                        "keyword", prop("string", "按标题或正文关键词模糊过滤，可空"),
                        "from", prop("string", "起始日期 YYYY-MM-DD（含）"),
                        "to", prop("string", "结束日期 YYYY-MM-DD（含）"),
                        "days", prop("integer", "最近多少天（与 from/to 二选一，1~180，默认 30）"),
                        "limit", prop("integer", "返回条数 1~60，默认 30")),
                List.of()));
        return defs;
    }

    private static Map<String, Object> fn(String name, String description,
                                          Map<String, Object> properties, List<String> required) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("type", "object");
        params.put("properties", properties);
        if (!required.isEmpty()) {
            params.put("required", required);
        }
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("description", description);
        function.put("parameters", params);
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    private static Map<String, Object> props(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static Map<String, Object> prop(String type, String description) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("description", description);
        return m;
    }
}
