package com.ojtime.web.specialty;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.problem.ProblemDataStorageService;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.TeachingScope;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

@Service
public class SpecialtyTrainingService {
    private final JdbcTemplate jdbc;
    private final ProblemDataStorageService problemData;
    private final TeachingScope teachingScope;
    private final SystemSettingService settings;
    private final com.ojtime.web.role.UserRoleService roles;

    public SpecialtyTrainingService(JdbcTemplate jdbc, TeachingScope teachingScope, com.ojtime.web.role.UserRoleService roles,
                                    SystemSettingService settings, ProblemDataStorageService problemData) {
        this.problemData = problemData;
        this.jdbc = jdbc;
        this.teachingScope = teachingScope;
        this.roles = roles;
        this.settings = settings;
    }

    public void requireEnabled() {
        if (!settings.isSpecialtyTrainingEnabled()) throw new AccessDeniedException("专项训练暂未开放");
    }

    public record StageDraft(String title, String description, int requiredAc, List<String> problemPids) {}
    public record Draft(String title, String description, List<StageDraft> stages) {}
    public record Training(long id, String title, String description) {}
    public record Stage(long id, String title, String description, int requiredAc) {}
    public record Problem(String pid, String title, String state) {}
    public record StageView(Stage stage, String state, List<Problem> problems) {}
    public record Submission(long id, String pid, String status, OffsetDateTime createdAt) {}
    public record Candidate(long id, String name, String username) {}
    public record Student(long id, String name, String clazz, long passed, long total) {}
    private record SizedStage(Stage stage, List<Long> problemIds) {}
    private record Progress(OffsetDateTime opened, OffsetDateTime passed) {}

    public List<Training> list(CurrentUser user, boolean manage) {
        if (manage) requireTeacher(user);
        String filter = manage
                ? "WHERE t.owner_id = ?"
                : "WHERE EXISTS (SELECT 1 FROM specialty_participant p WHERE p.training_id=t.id AND p.user_id=?)";
        return jdbc.query("SELECT t.id,t.title,t.description FROM specialty_training t " + filter + " ORDER BY t.id DESC",
                (rs, n) -> new Training(rs.getLong(1), rs.getString(2), rs.getString(3)), user.id());
    }

    public List<Map<String, Object>> classes(CurrentUser user) {
        requireTeacher(user);
        var allowed = teachingScope.classes(user);
        return jdbc.queryForList("SELECT id, name FROM clazz WHERE NOT deleted ORDER BY name").stream()
                .filter(row -> user.hasPermission(PermKeys.IDENTITY_ADMIN)
                        || allowed.contains(((Number) row.get("id")).longValue()))
                .toList();
    }

    @Transactional
    public long save(CurrentUser user, Long id, Draft draft) {
        requireTeacher(user);
        if (draft == null || draft.stages() == null || draft.stages().isEmpty() || draft.stages().size() > 50) {
            throw new IllegalArgumentException("请设置 1 至 50 个关卡");
        }
        String title = title(draft.title());
        List<SizedStage> stages = new ArrayList<>();
        for (StageDraft stage : draft.stages()) {
            if (stage == null || stage.problemPids() == null || stage.problemPids().isEmpty()
                    || stage.problemPids().size() > 100 || stage.requiredAc() < 1
                    || stage.requiredAc() > stage.problemPids().size()
                    || new HashSet<>(stage.problemPids()).size() != stage.problemPids().size()) {
                throw new IllegalArgumentException("每关须有 1 至 100 道不同题目，且通关数不能超过题数");
            }
            List<Long> problems = new ArrayList<>();
            for (String pid : stage.problemPids()) {
                if (pid == null || pid.isBlank()) throw new IllegalArgumentException("题号不能为空");
                List<Long> ids = jdbc.queryForList(
                        "SELECT id FROM problem WHERE pid=? AND NOT deleted AND is_public", Long.class, pid.trim());
                if (ids.isEmpty()) throw new IllegalArgumentException("题目不存在或未公开：" + pid);
                if (problems.contains(ids.getFirst())) throw new IllegalArgumentException("同一关不能重复选题");
                problems.add(ids.getFirst());
            }
            stages.add(new SizedStage(new Stage(0, title(stage.title()), description(stage.description()),
                    stage.requiredAc()), problems));
        }
        if (id == null) {
            id = jdbc.queryForObject("INSERT INTO specialty_training(owner_id,title,description) VALUES (?,?,?) RETURNING id",
                    Long.class, user.id(), title, description(draft.description()));
        } else {
            lockOwned(id, user);
            if (Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM specialty_assignment WHERE training_id=?)", Boolean.class, id))) {
                throw new IllegalArgumentException("已分配的专项不可修改关卡");
            }
            jdbc.update("UPDATE specialty_training SET title=?,description=? WHERE id=?",
                    title, description(draft.description()), id);
            jdbc.update("DELETE FROM specialty_stage WHERE training_id=?", id);
        }
        for (int i = 0; i < stages.size(); i++) {
            SizedStage item = stages.get(i);
            Stage stage = item.stage();
            Long stageId = jdbc.queryForObject("""
                    INSERT INTO specialty_stage(training_id,position,title,description,required_ac)
                    VALUES (?,?,?,?,?) RETURNING id
                    """, Long.class, id, i, stage.title(), stage.description(), stage.requiredAc());
            for (int j = 0; j < item.problemIds().size(); j++) {
                jdbc.update("INSERT INTO specialty_stage_problem(stage_id,problem_id,position) VALUES (?,?,?)",
                        stageId, item.problemIds().get(j), j);
            }
        }
        validateProblems(id);
        return id;
    }

    private void validateProblems(long id) {
        Map<Long, String> pids = new java.util.LinkedHashMap<>();
        jdbc.query("""
                SELECT DISTINCT p.id, p.pid, p.is_public AND NOT p.deleted AS visible
                FROM specialty_stage s JOIN specialty_stage_problem q ON q.stage_id=s.id
                JOIN problem p ON p.id=q.problem_id WHERE s.training_id=?
                """, rs -> {
            if (!rs.getBoolean("visible")) throw new IllegalArgumentException("题目不存在或未公开：" + rs.getString("pid"));
            pids.put(rs.getLong("id"), rs.getString("pid"));
        }, id);
        problemData.requireReady(pids);
    }

    public List<Candidate> candidates(long clazz, CurrentUser teacher) {
        requireAssignableClass(clazz, assignableClasses(teacher));
        return candidates(clazz, roles.staffUserIds());
    }

    @Transactional
    public void assign(long id, CurrentUser teacher, List<Long> classes) {
        lockOwned(id, teacher);
        validateProblems(id);
        if (classes == null || classes.isEmpty() || classes.size() > 100) {
            throw new IllegalArgumentException("请选择班级");
        }
        var allowed = assignableClasses(teacher);
        var staff = roles.staffUserIds();
        for (Long clazz : new java.util.LinkedHashSet<>(classes)) {
            requireAssignableClass(clazz, allowed);
            assignMembers(id, clazz, candidates(clazz, staff).stream().map(Candidate::id).toList());
        }
        openFirstStage(id);
    }

    @Transactional
    public void assignStudents(long id, CurrentUser teacher, Long clazz, List<Long> students) {
        lockOwned(id, teacher);
        validateProblems(id);
        requireAssignableClass(clazz, assignableClasses(teacher));
        if (students == null || students.isEmpty() || students.size() > 500) {
            throw new IllegalArgumentException("请选择 1 至 500 名学生");
        }
        var eligible = candidates(clazz, roles.staffUserIds()).stream().map(Candidate::id)
                .collect(java.util.stream.Collectors.toSet());
        var selected = new java.util.LinkedHashSet<>(students);
        if (!eligible.containsAll(selected)) {
            throw new IllegalArgumentException("所选学生中有不属于该班级或不可分配的账号，请刷新名单");
        }
        assignMembers(id, clazz, List.copyOf(selected));
        openFirstStage(id);
    }

    private java.util.Set<Long> assignableClasses(CurrentUser teacher) {
        return classes(teacher).stream().map(row -> ((Number) row.get("id")).longValue())
                .collect(java.util.stream.Collectors.toSet());
    }

    private static void requireAssignableClass(Long clazz, java.util.Set<Long> allowed) {
        if (clazz == null || !allowed.contains(clazz)) throw new AccessDeniedException("无权管理该班级");
    }

    private List<Candidate> candidates(long clazz, java.util.Set<Long> staff) {
        return jdbc.query("""
                SELECT u.id, COALESCE(NULLIF(u.realname,''),u.username),u.username
                FROM clazz_member m JOIN users u ON u.id=m.user_id
                WHERE m.clazz_id=? AND u.status=0 ORDER BY u.username,u.id
                """, (rs,n) -> new Candidate(rs.getLong(1),rs.getString(2),rs.getString(3)), clazz)
                .stream().filter(student -> !staff.contains(student.id())).toList();
    }

    private void assignMembers(long id, long clazz, List<Long> students) {
        jdbc.update("INSERT INTO specialty_assignment VALUES (?,?) ON CONFLICT DO NOTHING", id, clazz);
        for (Long student : students) {
            jdbc.update("""
                    INSERT INTO specialty_participant(training_id,user_id,clazz_id)
                    VALUES (?,?,?) ON CONFLICT DO NOTHING
                    """, id, student, clazz);
        }
    }

    private void openFirstStage(long id) {
        jdbc.update("""
                INSERT INTO specialty_progress(training_id,user_id,stage_id,opened_at)
                SELECT p.training_id,p.user_id,s.id,p.joined_at FROM specialty_participant p
                JOIN specialty_stage s ON s.training_id=p.training_id AND s.position=0
                WHERE p.training_id=? ON CONFLICT DO NOTHING
                """, id);
    }

    @Transactional
    public List<StageView> stages(long id, CurrentUser user, boolean manage) {
        if (manage) {
            lockOwned(id, user);
        } else {
            lockParticipant(id, user.id());
            advance(id, user.id());
        }
        List<StageView> views = new ArrayList<>();
        for (Stage stage : stagesOf(id)) {
            Progress progress = manage ? null : progress(stage.id(), user.id());
            if (!manage && progress == null) {
                views.add(new StageView(new Stage(stage.id(), stage.title(), "", 0), "locked", List.of()));
                continue;
            }
            List<Problem> problems = manage ? configuredProblems(stage.id()) : problems(stage.id(), user.id(), progress.opened());
            views.add(new StageView(stage, manage ? "draft" : progress.passed() == null ? "open" : "passed", problems));
        }
        return views;
    }

    public List<StageView> studentStages(long id, long student, CurrentUser teacher) {
        requireStudentScope(id, student, teacher);
        return stagesOf(id).stream().map(stage -> {
            Progress progress = progress(stage.id(), student);
            return progress == null
                    ? new StageView(stage, "locked", List.of())
                    : new StageView(stage, progress.passed() == null ? "open" : "passed",
                            problems(stage.id(), student, progress.opened()));
        }).toList();
    }

    public List<Submission> submissions(long id, long stage, Long student, CurrentUser user) {
        long participant = student == null ? user.id() : student;
        if (student != null) requireStudentScope(id, participant, user);
        requireRow("""
                SELECT stage_id FROM specialty_progress WHERE training_id=? AND stage_id=? AND user_id=?
                """, id, stage, participant);
        return jdbc.query("""
                SELECT r.id, p.pid, r.status, r.created_at FROM specialty_progress g
                JOIN specialty_stage_problem q ON q.stage_id=g.stage_id
                JOIN record r ON r.problem_id=q.problem_id AND r.user_id=g.user_id
                JOIN problem p ON r.problem_id=p.id
                WHERE g.training_id=? AND g.stage_id=? AND g.user_id=? AND r.contest_id IS NULL
                    AND r.created_at>=g.opened_at
                ORDER BY r.created_at DESC,r.id DESC LIMIT 100
                """, (rs,n) -> new Submission(rs.getLong(1),rs.getString(2),rs.getString(3),
                    rs.getObject(4, OffsetDateTime.class)), id, stage, participant);
    }

    private void requireStudentScope(long id, long student, CurrentUser teacher) {
        requireOwner(id, teacher);
        var classes = jdbc.queryForList("""
                SELECT c.id FROM specialty_participant p JOIN clazz c ON c.id=p.clazz_id
                WHERE p.training_id=? AND p.user_id=? AND NOT c.deleted
                """, Long.class, id, student);
        if (classes.isEmpty() || (!teacher.hasPermission(PermKeys.IDENTITY_ADMIN)
                && !teachingScope.classes(teacher).contains(classes.getFirst()))) {
            throw new ResourceNotFoundException("专项学员不存在");
        }
    }

    public boolean assigned(long id, CurrentUser teacher) {
        requireOwner(id, teacher);
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM specialty_assignment WHERE training_id=?)", Boolean.class, id));
    }

    public List<Student> students(long id, CurrentUser teacher) {
        requireOwner(id, teacher);
        var allowed = teachingScope.classes(teacher);
        return jdbc.query("""
                SELECT p.user_id,COALESCE(NULLIF(u.realname,''),u.username),c.name,c.id,
                    (SELECT count(*) FROM specialty_progress g WHERE g.training_id=p.training_id
                         AND g.user_id=p.user_id AND g.passed_at IS NOT NULL),
                    (SELECT count(*) FROM specialty_stage s WHERE s.training_id=p.training_id)
                FROM specialty_participant p JOIN users u ON p.user_id=u.id JOIN clazz c ON c.id=p.clazz_id
                WHERE p.training_id=? AND NOT c.deleted ORDER BY c.name,u.username
                """, (rs,n) -> teacher.hasPermission(PermKeys.IDENTITY_ADMIN) || allowed.contains(rs.getLong(4))
                ? new Student(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(5),rs.getLong(6))
                : null, id).stream().filter(java.util.Objects::nonNull).toList();
    }

    @Transactional
    public void onJudgeFinished(long recordId) {
        if (!settings.isSpecialtyTrainingEnabled()) return;
        for (Map<String,Object> row : jdbc.queryForList("""
                SELECT DISTINCT p.training_id,p.user_id
                FROM record r JOIN specialty_participant p ON p.user_id=r.user_id
                JOIN specialty_stage s ON s.training_id=p.training_id
                JOIN specialty_stage_problem q ON q.stage_id=s.id AND q.problem_id=r.problem_id
                WHERE r.id=? AND r.status='AC' AND r.contest_id IS NULL AND r.created_at>=p.joined_at
                ORDER BY p.training_id,p.user_id
                """, recordId)) {
            long id = ((Number) row.get("training_id")).longValue();
            long user = ((Number) row.get("user_id")).longValue();
            lockParticipant(id, user);
            advance(id, user);
        }
    }

    private void advance(long id, long user) {
        List<Stage> stages = stagesOf(id);
        for (int i = 0; i < stages.size(); i++) {
            Stage stage = stages.get(i);
            Progress progress = progress(stage.id(), user);
            if (progress == null) return;
            if (progress.passed() != null) continue;
            long accepted = problems(stage.id(), user, progress.opened()).stream()
                    .filter(problem -> problem.state().equals("accepted")).count();
            if (accepted < stage.requiredAc()) return;
            jdbc.update("UPDATE specialty_progress SET passed_at=clock_timestamp() WHERE stage_id=? AND user_id=?",
                    stage.id(), user);
            if (i + 1 < stages.size()) {
                jdbc.update("""
                        INSERT INTO specialty_progress(training_id,user_id,stage_id)
                        VALUES (?,?,?) ON CONFLICT DO NOTHING
                        """, id, user, stages.get(i + 1).id());
            }
        }
    }

    private List<Stage> stagesOf(long id) {
        return jdbc.query("SELECT id,title,description,required_ac FROM specialty_stage WHERE training_id=? ORDER BY position",
                (rs,n) -> new Stage(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getInt(4)), id);
    }

    private List<Problem> configuredProblems(long stage) {
        return jdbc.query("""
                SELECT p.pid,p.title FROM specialty_stage_problem q JOIN problem p ON p.id=q.problem_id
                WHERE q.stage_id=? ORDER BY q.position
                """, (rs,n) -> new Problem(rs.getString(1),rs.getString(2),"new"), stage);
    }

    private List<Problem> problems(long stage, long user, OffsetDateTime opened) {
        return jdbc.query("""
                SELECT CASE WHEN p.deleted OR NOT p.is_public THEN NULL ELSE p.pid END,
                       CASE WHEN p.deleted OR NOT p.is_public THEN '题目已下架' ELSE p.title END,
                       CASE WHEN EXISTS (SELECT 1 FROM record r WHERE r.problem_id=p.id AND r.user_id=?
                                     AND r.status='AC' AND r.contest_id IS NULL AND r.created_at>=?) THEN 'accepted'
                            WHEN EXISTS (SELECT 1 FROM record r WHERE r.problem_id=p.id AND r.user_id=?
                                     AND r.status='AC' AND r.contest_id IS NULL AND r.created_at<?) THEN 'history'
                            ELSE 'new' END
                FROM specialty_stage_problem q JOIN problem p ON p.id=q.problem_id
                WHERE q.stage_id=? ORDER BY q.position
                """, (rs,n) -> new Problem(rs.getString(1),rs.getString(2),rs.getString(3)), user,opened,user,opened,stage);
    }

    private Progress progress(long stage, long user) {
        return jdbc.query("SELECT opened_at,passed_at FROM specialty_progress WHERE stage_id=? AND user_id=?",
                (rs,n) -> new Progress(rs.getObject(1,OffsetDateTime.class),rs.getObject(2,OffsetDateTime.class)),
                stage,user).stream().findFirst().orElse(null);
    }

    private void lockParticipant(long id, long user) {
        requireRow("SELECT user_id FROM specialty_participant WHERE training_id=? AND user_id=? FOR UPDATE", id, user);
    }

    private void requireOwner(long id, CurrentUser user) {
        requireTeacher(user);
        requireRow("SELECT id FROM specialty_training WHERE id=? AND owner_id=?", id, user.id());
    }

    private void lockOwned(long id, CurrentUser user) {
        requireTeacher(user);
        requireRow("SELECT id FROM specialty_training WHERE id=? AND owner_id=? FOR UPDATE", id, user.id());
    }

    private void requireRow(String sql, Object... params) {
        if (jdbc.queryForList(sql,Long.class,params).isEmpty()) throw new ResourceNotFoundException("专项训练不存在");
    }

    private static void requireTeacher(CurrentUser teacher) {
        if (!teacher.hasPermission(PermKeys.TRAINING_CREATE)
                || !(teacher.hasPermission(PermKeys.IDENTITY_TEACHER) || teacher.hasPermission(PermKeys.IDENTITY_ADMIN))) {
            throw new AccessDeniedException("无权管理专项训练");
        }
    }

    private static String title(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 255) {
            throw new IllegalArgumentException("标题须为 1 至 255 字");
        }
        return value.trim();
    }

    private static String description(String value) {
        if (value != null && value.length() > 20000) throw new IllegalArgumentException("讲解或简介过长");
        return value == null ? "" : value;
    }
}
