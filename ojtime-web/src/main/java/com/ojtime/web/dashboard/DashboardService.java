package com.ojtime.web.dashboard;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.ClazzAttendanceService;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/** 首页只读摘要。按身份与权限选取可直接进入的内容，不拉取整页题面、榜单或请假理由。 */
@Service
public class DashboardService {
    private final JdbcTemplate jdbc;
    private final SystemSettingService settings;

    public DashboardService(JdbcTemplate jdbc, SystemSettingService settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    public record Overview(List<Deadline> deadlines, Practice practice, Training training,
                           List<LeaveQueue> reviews, Feedback feedback) {}
    public record Deadline(long id, String kind, String title, OffsetDateTime beginAt, OffsetDateTime endAt,
                           String state, int problemCount, Integer submitted) {}
    public record Practice(String pid, String title) {}
    public record Training(long id, String title, int stage, int stages, String stageTitle) {}
    public record LeaveQueue(long clazzId, String name, int pending) {}
    public record Feedback(long homeworkId, int students, String pid, int struggling) {}

    @Transactional(readOnly = true)
    public Overview overview(CurrentUser user) {
        boolean teacher = PermissionService.hasAny(user, PermKeys.IDENTITY_ADMIN, PermKeys.IDENTITY_TEACHER);
        boolean seeTasks = user.hasPermission(PermKeys.CONTEST_VIEW) && (teacher
                ? user.hasPermission(PermKeys.CONTEST_VIEW_STAFF)
                : user.hasPermission(PermKeys.CONTEST_PARTICIPATE_STUDENT));
        List<Deadline> tasks = seeTasks ? deadlines(user, teacher) : List.of();
        if (teacher) {
            Feedback feedback = null;
            if (user.hasPermission(PermKeys.CONTEST_RANKING_STAFF)
                    && user.hasPermission(PermKeys.RECORD_VIEW_STAFF)
                    && user.hasPermission(PermKeys.PROBLEM_VIEW)) {
                feedback = tasks.stream().filter(t -> "homework".equals(t.kind()) && !"upcoming".equals(t.state()))
                        .findFirst().map(t -> feedback(t.id())).orElse(null);
            }
            List<LeaveQueue> reviews = user.hasPermission(PermKeys.CLAZZ_MEMBER) ? reviews(user) : List.of();
            return new Overview(tasks, null, null, reviews, feedback);
        }
        Practice practice = user.hasPermission(PermKeys.PROBLEM_VIEW) && user.hasPermission(PermKeys.RECORD_VIEW_SELF)
                ? practice(user.id()) : null;
        Training training = user.hasPermission(PermKeys.TRAINING_VIEW) && settings.isSpecialtyTrainingEnabled()
                ? training(user.id()) : null;
        return new Overview(tasks, practice, training, List.of(), null);
    }

    // 每类取一项。优先当前任务，然后是七天内即将开始的任务；教师还可回看刚结束的作业。
    // 参与资格与 ContestValidator 一致，覆盖显式报名、旧单班和多班分配。公开未报名比赛留在横幅。
    private List<Deadline> deadlines(CurrentUser user, boolean teacher) {
        return jdbc.query("""
                WITH viewer AS (SELECT ?::bigint AS uid, ?::boolean AS teacher, ?::boolean AS show_submitted),
                my_classes AS (
                    SELECT m.clazz_id FROM clazz_member m JOIN clazz k ON k.id=m.clazz_id, viewer v
                    WHERE m.user_id=v.uid AND NOT k.deleted
                ), candidates AS (
                    SELECT c.id,c.kind,c.title,c.begin_at,c.end_at,
                        CASE WHEN c.begin_at>now() THEN 'upcoming'
                             WHEN c.end_at<=now() THEN 'ended' ELSE 'running' END AS state
                    FROM contest c, viewer v
                    WHERE NOT c.deleted AND c.kind IN ('homework','contest') AND c.journey_student_id IS NULL
                      AND (c.begin_at IS NULL OR c.begin_at<=now()+interval '7 days')
                      AND (c.end_at>now() OR (c.end_at IS NULL AND coalesce(c.begin_at,c.created_at)>now()-interval '14 days')
                           OR (v.teacher AND c.kind='homework' AND c.end_at>now()-interval '7 days'))
                      AND CASE WHEN v.teacher THEN c.owner_id=v.uid ELSE
                            (EXISTS (SELECT 1 FROM contest_participant p WHERE p.contest_id=c.id AND p.user_id=v.uid)
                             OR c.clazz_id IN (SELECT clazz_id FROM my_classes)
                             OR EXISTS (SELECT 1 FROM contest_clazz cc JOIN my_classes m USING(clazz_id) WHERE cc.contest_id=c.id))
                            AND NOT EXISTS (SELECT 1 FROM contest_excluded_user e WHERE e.contest_id=c.id AND e.user_id=v.uid)
                          END
                ), next_tasks AS (
                    SELECT DISTINCT ON (kind) * FROM candidates
                    ORDER BY kind, state='ended', state='upcoming',
                        CASE WHEN state='running' THEN end_at WHEN state='upcoming' THEN begin_at END,
                        end_at DESC, id DESC
                )
                SELECT t.*, (SELECT count(*) FROM contest_problem cp WHERE cp.contest_id=t.id) AS problems,
                    CASE WHEN v.show_submitted AND t.kind='homework' AND t.state='running' THEN
                        (SELECT count(DISTINCT r.problem_id)::int FROM record r JOIN contest_problem cp
                                ON cp.contest_id=r.contest_id AND cp.problem_id=r.problem_id
                         WHERE r.contest_id=t.id AND r.user_id=v.uid AND NOT r.canceled)
                    END AS submitted
                FROM next_tasks t, viewer v
                ORDER BY state='ended',state='upcoming',CASE WHEN state='upcoming' THEN begin_at ELSE end_at END,id
                """, (rs, i) -> new Deadline(rs.getLong("id"), rs.getString("kind"), rs.getString("title"),
                rs.getObject("begin_at", OffsetDateTime.class), rs.getObject("end_at", OffsetDateTime.class),
                rs.getString("state"), rs.getInt("problems"), rs.getObject("submitted", Integer.class)),
                user.id(), teacher, !teacher && user.hasPermission(PermKeys.RECORD_VIEW_SELF));
    }

    // 每位学生每题只计一次。排除教师、未计榜、被移除、作废、截止后和仍在评测的提交。
    private Feedback feedback(long homeworkId) {
        return jdbc.queryForObject("""
                WITH attempts AS (
                    SELECT r.problem_id,r.user_id,bool_or(r.status='AC') AS solved
                    FROM record r JOIN contest c ON c.id=r.contest_id
                    JOIN contest_problem cp ON cp.contest_id=c.id AND cp.problem_id=r.problem_id
                    WHERE c.id=? AND NOT r.canceled AND r.status NOT IN ('WAITING','JUDGING','SE','CANCELED')
                      AND (c.begin_at IS NULL OR r.created_at>=c.begin_at)
                      AND (c.end_at IS NULL OR r.created_at<=c.end_at)
                      AND NOT EXISTS (SELECT 1 FROM contest_excluded_user e WHERE e.contest_id=c.id AND e.user_id=r.user_id)
                      AND NOT EXISTS (SELECT 1 FROM contest_participant p WHERE p.contest_id=c.id AND p.user_id=r.user_id AND NOT p.ranked)
                      AND NOT EXISTS (SELECT 1 FROM user_role ur JOIN role s ON s.id=ur.role_id WHERE ur.user_id=r.user_id
                          AND jsonb_exists_any(s.permissions::jsonb,ARRAY['identity.teacher','identity.admin']))
                    GROUP BY r.problem_id,r.user_id
                ), difficult AS (
                    SELECT p.pid,count(*) AS struggling FROM attempts a JOIN problem p ON p.id=a.problem_id
                    WHERE NOT a.solved AND NOT p.deleted GROUP BY p.pid ORDER BY struggling DESC,p.pid LIMIT 1
                )
                SELECT n.students,d.pid,d.struggling FROM (SELECT count(DISTINCT user_id) AS students FROM attempts) n
                LEFT JOIN difficult d ON true
                """, (rs,i) -> new Feedback(homeworkId, rs.getInt(1), rs.getString(2), rs.getInt(3)), homeworkId);
    }

    // 只推荐个人练习。隐藏赛题和 OI 盲测题都不能通过首页得知结果或推断通过情况。
    private Practice practice(long userId) {
        return jdbc.query("""
                WITH recent AS (
                    SELECT problem_id,user_id,created_at,id FROM record
                    WHERE user_id=? AND contest_id IS NULL AND NOT canceled
                      AND status IN ('WA','TLE','MLE','RE','CE','PE','PARTIAL')
                    ORDER BY created_at DESC,id DESC LIMIT 100
                )
                SELECT p.pid,p.title FROM recent r JOIN problem p ON p.id=r.problem_id
                WHERE p.is_public AND NOT p.deleted
                  AND NOT EXISTS (SELECT 1 FROM record a WHERE a.user_id=r.user_id AND a.problem_id=p.id
                      AND a.contest_id IS NULL AND NOT a.canceled AND a.status IN ('AC','JUDGING','WAITING'))
                  AND NOT EXISTS (SELECT 1 FROM contest_problem cp JOIN contest c ON c.id=cp.contest_id
                      WHERE cp.problem_id=p.id AND NOT c.deleted AND (c.hide_problems OR upper(c.rule)='OI')
                        AND (c.begin_at IS NULL OR c.begin_at<=now()) AND (c.end_at IS NULL OR c.end_at>=now()))
                ORDER BY r.created_at DESC,r.id DESC LIMIT 1
                """, (rs,i) -> new Practice(rs.getString(1),rs.getString(2)), userId).stream().findFirst().orElse(null);
    }

    private Training training(long userId) {
        return jdbc.query("""
                SELECT t.id,t.title,s.position+1,(SELECT count(*) FROM specialty_stage WHERE training_id=t.id),s.title
                FROM specialty_participant p JOIN specialty_training t ON t.id=p.training_id
                JOIN specialty_progress g ON g.training_id=p.training_id AND g.user_id=p.user_id
                JOIN specialty_stage s ON s.id=g.stage_id AND s.training_id=t.id
                WHERE p.user_id=? AND g.passed_at IS NULL ORDER BY g.opened_at DESC,t.id DESC,s.position LIMIT 1
                """, (rs,i) -> new Training(rs.getLong(1),rs.getString(2),rs.getInt(3),rs.getInt(4),
                rs.getString(5)), userId).stream().findFirst().orElse(null);
    }

    private List<LeaveQueue> reviews(CurrentUser user) {
        boolean all = user.hasPermission(PermKeys.CLAZZ_EDIT_ANY);
        boolean own = user.hasPermission(PermKeys.CLAZZ_VIEW_STAFF);
        return jdbc.query("""
                SELECT c.id,c.name,c.owner_id,m.user_id AS member,count(*) AS pending
                FROM clazz_attendance_leave l JOIN clazz c ON c.id=l.clazz_id
                LEFT JOIN clazz_member m ON m.clazz_id=c.id AND m.user_id=?
                WHERE l.status='PENDING' AND NOT c.deleted AND (? OR (? AND c.owner_id=?) OR m.user_id IS NOT NULL)
                GROUP BY c.id,c.name,c.owner_id,m.user_id ORDER BY min(l.id),c.id
                """, (rs,i) -> ClazzAttendanceService.canManage(user, rs.getLong("owner_id")==user.id(),
                rs.getObject("member")!=null) ? new LeaveQueue(rs.getLong("id"),rs.getString("name"),
                rs.getInt("pending")) : null, user.id(), all, own, user.id())
                .stream().filter(java.util.Objects::nonNull).toList();
    }
}
