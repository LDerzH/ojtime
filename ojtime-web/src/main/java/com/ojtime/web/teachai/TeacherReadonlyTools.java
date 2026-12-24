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
    private static final int MAX_TOOL_RESULT_CHARS = 14000;
    /** 提交源码最多返回的字符数。 */
    private static final int MAX_CODE_CHARS = 6000;
    /** 预取快照最多列出的学生数。 */
    private static final int OVERVIEW_MAX_STUDENTS = 60;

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
        sb.append("提示：如需某学生详细档案、提交列表或班级统计，请让老师把问题缩小到具体班级/学生/时间范围。");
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

        List<Map<String, Object>> cases = new ArrayList<>();
        for (Map<String, Object> c : jdbc.queryForList(
                "SELECT case_idx, status, score, time_ms, memory_kb, message, max_score, subtask_id "
                        + "FROM record_case WHERE record_id = ? ORDER BY case_idx LIMIT 30", recordId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("caseIdx", c.get("case_idx"));
            m.put("status", c.get("status"));
            m.put("score", c.get("score"));
            m.put("maxScore", c.get("max_score"));
            m.put("timeMs", c.get("time_ms"));
            m.put("memoryKb", c.get("memory_kb"));
            m.put("message", trimTo(c.get("message") == null ? null : String.valueOf(c.get("message")), 200));
            m.put("subtaskId", c.get("subtask_id"));
            cases.add(m);
        }

        String code = readCode(r.get("code_path"));
        boolean codeTruncated = false;
        if (code != null && code.length() > MAX_CODE_CHARS) {
            code = code.substring(0, MAX_CODE_CHARS);
            codeTruncated = true;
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
        out.put("cases", cases);
        out.put("code", code);
        out.put("codeTruncated", codeTruncated);
        if (code == null) {
            out.put("codeNote", "源码文件不可读（可能已被清理或尚未落盘）");
        }
        String st = String.valueOf(r.get("status"));
        return new ToolResult(true, json(out),
                displayName(r.get("realname"), r.get("username")) + " · 提交 #" + recordId + " · " + st);
    }

    // ------------------------------------------------------------------
    // 工具 6：班级学情统计
    // ------------------------------------------------------------------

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

        // 2) 题目通过率（按提交人数降序、平均分升序 = 越靠前越需要讲）
        List<Map<String, Object>> problemStats = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT r.problem_id, p.pid AS problem_pid, p.title AS problem_title, "
                        + "COALESCE(NULLIF(p.difficulty::text, ''), '') AS difficulty, "
                        + "COUNT(DISTINCT r.user_id) AS submitted_students, "
                        + "COUNT(DISTINCT r.user_id) FILTER (WHERE r.status = 'AC') AS ac_students, "
                        + "COUNT(*) AS submissions, ROUND(AVG(r.score), 1) AS avg_score "
                        + "FROM record r JOIN problem p ON p.id = r.problem_id "
                        + "WHERE r.canceled = false AND r.user_id IN (" + ph + ")" + win
                        + "GROUP BY r.problem_id, p.pid, p.title, p.difficulty "
                        + "ORDER BY submitted_students DESC, avg_score ASC LIMIT 30", p1.toArray())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("problemId", num(r.get("problem_id")));
            m.put("pid", r.get("problem_pid"));
            m.put("title", r.get("problem_title"));
            m.put("difficulty", r.get("difficulty"));
            m.put("submittedStudents", num(r.get("submitted_students")));
            m.put("acStudents", num(r.get("ac_students")));
            m.put("submissions", num(r.get("submissions")));
            m.put("avgScore", r.get("avg_score"));
            problemStats.add(m);
        }
        out.put("problemStats", problemStats);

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

        return new ToolResult(true, json(out),
                String.valueOf(cls.get("name")) + " · " + students.size() + " 名学生 · " + w.from() + " ~ " + w.to());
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
                "查看某个学生（必须在我名下班级）的学情档案：时间范围内的提交次数、AC 次数、AC 题数、状态分布、按难度分布、AI 辅助使用次数、最近参加的作业/比赛、最近提交记录。",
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
                "查看某一条提交的完整详情：判题状态、得分、编译信息、逐测试点结果和提交的源代码（超过 6000 字会截断）。只能查看我名下学生的提交。",
                props("recordId", prop("integer", "提交记录 id（来自 list_submissions / get_student_profile）")),
                List.of("recordId")));
        defs.add(fn("get_class_stats",
                "统计某个班级（必须是我名下班级）在时间范围内的学情：判题状态分布、每题提交人数/AC 人数/平均分（找共性薄弱题）、每个学生的提交与 AC 题数、时间范围内零提交的学生名单。",
                props(
                        "classId", prop("integer", "班级 id（来自 list_my_classes）"),
                        "from", prop("string", "起始日期 YYYY-MM-DD（含）"),
                        "to", prop("string", "结束日期 YYYY-MM-DD（含）"),
                        "days", prop("integer", "最近多少天（与 from/to 二选一，1~180，默认 30）")),
                List.of("classId")));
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
