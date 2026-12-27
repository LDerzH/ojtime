package com.ojtime.web.clazz;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.role.UserRoleService;
import com.ojtime.web.live.LiveUpdates;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class ClazzAttendanceService {
    static final ZoneId ATTENDANCE_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int MAX_EXPORT_DAYS = 366;

    public record Session(long id, OffsetDateTime startedAt, OffsetDateTime deadline, String network) {}
    public record Student(long userId, String username, String realname, String cultureClass, String seat, OffsetDateTime signedAt,
                          OffsetDateTime loginAt, boolean loginAfterStart,
                          String ip, String status, boolean reportedName, boolean seatConflict, boolean networkMismatch,
                          boolean sharedIp, boolean deviceShared) {}
    public record Leave(long id, long userId, String username, String realname, Long sessionId,
                        OffsetDateTime beginsAt, OffsetDateTime endsAt, String reason, String status) {}
    public record MyLeave(long id, long clazzId, String clazzName, Long sessionId, OffsetDateTime sessionStartedAt,
                          OffsetDateTime beginsAt, OffsetDateTime endsAt, String reason, String status,
                          OffsetDateTime createdAt) {}
    public record Overview(boolean manager, Long activeId, List<Session> sessions, List<Leave> leaves) {}
    public record Detail(Session session, boolean open, OffsetDateTime serverNow, List<Student> students) {}
    public record SeatLayout(String room, int rows, int columns, String axis, boolean serpentine, String corner) {}
    public record SeatLayouts(SeatLayout session, List<SeatLayout> rooms) {}
    private record CorrectionValues(String status, String seat, boolean signed) {}
    record ExportData(String clazzName, List<Detail> sessions) {}
    public record ActiveAttendance(long clazzId, String clazzName, long sessionId, OffsetDateTime startedAt,
                                   OffsetDateTime deadline, OffsetDateTime serverNow, String seat, String realname,
                                   OffsetDateTime signedAt, String status) {}
    public record Change(long actorId, String action, String previousValue, String newValue, String reason,
                         OffsetDateTime createdAt) {}
    private record Access(long userId, boolean manager, boolean member) {}

    private final JdbcTemplate jdbc;
    private final UserRoleService roles;
    private final String trustedProxy;
    private final LiveUpdates live;

    private final CampusScope campusScope;

    public ClazzAttendanceService(JdbcTemplate jdbc, UserRoleService roles, LiveUpdates live,
            @Value("${OJTIME_ATTENDANCE_TRUSTED_PROXY:}") String trustedProxy,
            CampusScope campusScope) {
        this.jdbc = jdbc;
        this.roles = roles;
        this.live = live;
        this.trustedProxy = trustedProxy;
        this.campusScope = campusScope;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<ActiveAttendance> active() {
        CurrentUser user = AuthUtils.requireUser();
        OffsetDateTime now = now();
        return jdbc.query("""
                SELECT a.id AS session_id, a.clazz_id, c.name AS clazz_name, a.started_at, a.deadline,
                    s.seat, s.realname, s.signed_at, s.correction,
                    EXISTS (SELECT 1 FROM clazz_attendance_leave l
                        WHERE l.clazz_id = a.clazz_id AND l.user_id = s.user_id AND l.status = 'APPROVED'
                        AND (l.session_id = a.id OR (a.started_at >= l.begins_at AND a.started_at < l.ends_at))) AS approved,
                    EXISTS (SELECT 1 FROM clazz_attendance_leave l
                        WHERE l.clazz_id = a.clazz_id AND l.user_id = s.user_id AND l.status = 'PENDING'
                        AND (l.session_id = a.id OR (a.started_at >= l.begins_at AND a.started_at < l.ends_at))) AS pending
                FROM clazz_attendance_student s
                JOIN clazz_attendance a ON a.id = s.session_id
                JOIN clazz c ON c.id = a.clazz_id AND NOT c.deleted
                WHERE s.user_id = ? AND a.deadline > clock_timestamp()
                ORDER BY a.id
                """, (rs, row) -> {
            OffsetDateTime signed = time(rs, "signed_at");
            String status = rs.getString("correction");
            if (status == null) {
                if (rs.getBoolean("approved")) status = "LEAVE";
                else if (signed != null) status = "PRESENT";
                else if (rs.getBoolean("pending")) status = "PENDING";
                else status = "WAITING";
            }
            return new ActiveAttendance(rs.getLong("clazz_id"), rs.getString("clazz_name"),
                    rs.getLong("session_id"), time(rs, "started_at"), time(rs, "deadline"), now,
                    rs.getString("seat"), rs.getString("realname"), signed, status);
        }, user.id());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Overview overview(long clazzId, Long before) {
        Access access = access(clazzId);
        if (!access.manager() && !access.member()) throw denied();
        Long viewer = access.manager() ? null : access.userId();
        List<Long> active = jdbc.queryForList("""
                SELECT a.id FROM clazz_attendance a WHERE a.clazz_id = ? AND a.deadline > clock_timestamp()
                AND (CAST(? AS bigint) IS NULL OR EXISTS (SELECT 1 FROM clazz_attendance_student s
                    WHERE s.session_id = a.id AND s.user_id = ?))
                ORDER BY a.id DESC LIMIT 1
                """, Long.class, clazzId, viewer, viewer);
        List<Session> sessions = jdbc.query("""
                SELECT a.* FROM clazz_attendance a WHERE a.clazz_id = ?
                AND (CAST(? AS bigint) IS NULL OR a.id < ?)
                AND (CAST(? AS bigint) IS NULL OR EXISTS (SELECT 1 FROM clazz_attendance_student s
                    WHERE s.session_id = a.id AND s.user_id = ?))
                ORDER BY a.id DESC LIMIT 30
                """, (rs, row) -> session(rs, access.manager()), clazzId, before, before, viewer, viewer);
        List<Leave> leaves = jdbc.query("""
                SELECT l.*, u.username, u.realname FROM clazz_attendance_leave l JOIN users u ON u.id = l.user_id
                WHERE l.clazz_id = ? AND (CAST(? AS bigint) IS NULL OR l.user_id = ?)
                ORDER BY (l.status = 'PENDING') DESC, l.id DESC
                """, (rs, row) -> new Leave(rs.getLong("id"), rs.getLong("user_id"), rs.getString("username"),
                rs.getString("realname"), rs.getObject("session_id", Long.class), time(rs, "begins_at"),
                time(rs, "ends_at"), rs.getString("reason"), rs.getString("status")), clazzId, viewer, viewer);
        return new Overview(access.manager(), active.isEmpty() ? null : active.getFirst(), sessions, leaves);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Detail detail(long clazzId, long sessionId) {
        Access access = access(clazzId);
        Session session = findSession(clazzId, sessionId, false, access.manager());
        OffsetDateTime now = now();
        boolean open = now.isBefore(session.deadline());
        Long viewer = access.manager() ? null : access.userId();
        List<Student> students = students(List.of(sessionId), viewer, now, access.manager())
                .getOrDefault(sessionId, List.of());
        if (!access.manager() && students.isEmpty()) throw denied();
        return new Detail(session, open, now, students);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ExportData export(long clazzId, Long sessionId, LocalDate from, LocalDate to) {
        requireManager(clazzId);
        List<Session> sessions;
        if (sessionId != null) {
            if (from != null || to != null) throw new IllegalArgumentException("请选择场次或日期范围");
            sessions = List.of(findSession(clazzId, sessionId, false, true));
        } else {
            if (from == null || to == null || to.isBefore(from)) {
                throw new IllegalArgumentException("请选择有效的导出日期范围");
            }
            if (ChronoUnit.DAYS.between(from, to) >= MAX_EXPORT_DAYS) {
                throw new IllegalArgumentException("一次最多导出 " + MAX_EXPORT_DAYS + " 天");
            }
            sessions = jdbc.query("""
                    SELECT * FROM clazz_attendance WHERE clazz_id = ? AND started_at >= ? AND started_at < ?
                    ORDER BY started_at, id
                    """, (rs, row) -> session(rs, true), clazzId,
                    from.atStartOfDay(ATTENDANCE_ZONE).toOffsetDateTime(),
                    to.plusDays(1).atStartOfDay(ATTENDANCE_ZONE).toOffsetDateTime());
        }
        String clazzName = jdbc.queryForObject("SELECT name FROM clazz WHERE id = ?", String.class, clazzId);
        OffsetDateTime now = now();
        Map<Long, List<Student>> roster = students(sessions.stream().map(Session::id).toList(), null, now, true);
        List<Detail> details = sessions.stream()
                .map(session -> new Detail(session, now.isBefore(session.deadline()), now,
                        roster.getOrDefault(session.id(), List.of())))
                .toList();
        return new ExportData(clazzName, details);
    }

    private Map<Long, List<Student>> students(List<Long> sessionIds, Long viewer, OffsetDateTime now, boolean manager) {
        if (sessionIds.isEmpty()) return Map.of();
        return jdbc.query("""
                WITH selected AS (
                    SELECT * FROM clazz_attendance_student WHERE session_id = ANY(?)
                ), ip_counts AS (
                    SELECT session_id, count(DISTINCT ip) AS distinct_ips FROM selected GROUP BY session_id
                ), signals AS (
                    SELECT s.*, u.culture_class AS culture_class, a.deadline AS session_deadline, host(s.ip) AS address,
                        COALESCE(s.login_at, u.last_login_at) AS effective_login_at,
                        s.signed_at IS NOT NULL AND s.login_at IS NOT NULL AND s.login_at > a.started_at AS login_after_start,
                        s.seat IS NOT NULL AND count(*) OVER (PARTITION BY s.session_id, s.seat) > 1 AS seat_conflict,
                        s.ip IS NOT NULL AND a.network IS NOT NULL AND NOT (s.ip <<= a.network) AS network_mismatch,
                        s.ip IS NOT NULL AND count(*) OVER (PARTITION BY s.session_id, s.ip) > 1
                            AND ips.distinct_ips > 1 AS shared_ip,
                        s.device_id IS NOT NULL AND count(*) OVER (PARTITION BY s.session_id, s.device_id) > 1 AS device_shared,
                        EXISTS (SELECT 1 FROM clazz_attendance_leave l
                            WHERE l.clazz_id = a.clazz_id AND l.user_id = s.user_id AND l.status = 'APPROVED'
                            AND (l.session_id = a.id OR (a.started_at >= l.begins_at AND a.started_at < l.ends_at))) AS approved,
                        EXISTS (SELECT 1 FROM clazz_attendance_leave l
                            WHERE l.clazz_id = a.clazz_id AND l.user_id = s.user_id AND l.status = 'PENDING'
                            AND (l.session_id = a.id OR (a.started_at >= l.begins_at AND a.started_at < l.ends_at))) AS pending
                    FROM selected s JOIN clazz_attendance a ON a.id = s.session_id
                    JOIN ip_counts ips ON ips.session_id = s.session_id
                    LEFT JOIN users u ON u.id = s.user_id
                )
                SELECT * FROM signals WHERE CAST(? AS bigint) IS NULL OR user_id = ? ORDER BY session_id, username, user_id
                """, rs -> {
            Map<Long, List<Student>> result = new HashMap<>();
            while (rs.next()) {
                long sessionId = rs.getLong("session_id");
                Student row = student(rs, now.isBefore(time(rs, "session_deadline")), manager);
                result.computeIfAbsent(sessionId, key -> new ArrayList<>()).add(row);
            }
            return result;
        }, new SqlArrayValue("bigint", sessionIds.toArray()), viewer, viewer);
    }

    @Transactional
    public long start(long clazzId, int minutes, String network) {
        requireManager(clazzId);
        jdbc.queryForObject("SELECT id FROM clazz WHERE id = ? AND NOT deleted FOR UPDATE", Long.class, clazzId);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM clazz_attendance WHERE clazz_id = ? AND deadline > clock_timestamp())
                """, Boolean.class, clazzId))) {
            throw new IllegalArgumentException("本班已有进行中的签到");
        }
        OffsetDateTime start = now();
        String cidr = network == null || network.isBlank() ? null : network.strip();
        if (cidr != null && !cidr.matches("[0-9a-fA-F:.]+/[0-9]{1,3}")) {
            throw new IllegalArgumentException("请输入 CIDR 网段，例如 192.168.1.0/24");
        }
        long id;
        try {
            id = jdbc.queryForObject("""
                    INSERT INTO clazz_attendance (clazz_id, started_at, deadline, network)
                    VALUES (?, ?, ?, CAST(? AS cidr)) RETURNING id
                    """, Long.class, clazzId, start, start.plusMinutes(duration(minutes)), cidr);
        } catch (DataIntegrityViolationException e) {
            throw new IllegalArgumentException("机房网段无效，请检查地址及掩码");
        }
        var staff = roles.staffUserIds();
        var roster = jdbc.query("""
                SELECT u.id, u.username, u.realname FROM clazz_member cm JOIN users u ON u.id = cm.user_id
                WHERE cm.clazz_id = ?
                """, (rs, row) -> new Object[]{id, rs.getLong("id"), rs.getString("username"),
                rs.getString("realname")}, clazzId).stream().filter(row -> !staff.contains(row[1])).toList();
        if (roster.isEmpty()) throw new IllegalArgumentException("本班暂无可签到的学生");
        jdbc.batchUpdate("""
                INSERT INTO clazz_attendance_student (session_id, user_id, username, realname) VALUES (?, ?, ?, ?)
                """, roster);
        live.changed(LiveUpdates.ATTENDANCE, roster.stream().map(row -> (Long) row[1]).toList());
        return id;
    }

    @Transactional
    public void deadline(long clazzId, long id, boolean close, int minutes) {
        requireManager(clazzId);
        jdbc.queryForObject("SELECT id FROM clazz WHERE id = ? AND NOT deleted FOR UPDATE", Long.class, clazzId);
        Session session = findSession(clazzId, id, true, true);
        OffsetDateTime now = now();
        if (!now.isBefore(session.deadline())) throw new IllegalArgumentException("签到已结束");
        jdbc.update("UPDATE clazz_attendance SET deadline = ? WHERE id = ?",
                close ? now : session.deadline().plusMinutes(duration(minutes)), id);
        live.changed(LiveUpdates.ATTENDANCE, jdbc.queryForList(
                "SELECT user_id FROM clazz_attendance_student WHERE session_id = ?", Long.class, id));
    }

    @Transactional
    public void sign(long clazzId, long id, String rawSeat, String rawName, String rawDeviceId, HttpServletRequest request) {
        OffsetDateTime received = now();
        Access access = access(clazzId);
        Session session = findSession(clazzId, id, true, false);
        if (!received.isBefore(session.deadline())) throw new IllegalArgumentException("签到已结束");
        String seat = Normalizer.normalize(required(rawSeat, 32, "座位号"), Normalizer.Form.NFKC)
                .strip().toUpperCase(Locale.ROOT);
        seat = required(seat, 32, "座位号");
        long userId = access.userId();
        List<StudentSign> rows = jdbc.query("""
                SELECT seat, signed_at, realname, reported_name FROM clazz_attendance_student WHERE session_id = ? AND user_id = ?
                """, (rs, row) -> new StudentSign(rs.getString("seat"), time(rs, "signed_at"),
                rs.getString("realname"), rs.getString("reported_name")), id, userId);
        if (rows.isEmpty()) throw denied();
        StudentSign previous = rows.getFirst();
        if (previous.signedAt() != null && received.isBefore(previous.signedAt())) return;
        if (previous.signedAt() != null && seat.equals(previous.seat())) return;
        String reportedName = previous.reportedName();
        if (previous.signedAt() == null && (previous.realname() == null || previous.realname().isBlank())) {
            reportedName = required(rawName, 60, "姓名");
        }
        if (previous.signedAt() == null) {
            jdbc.update("""
                    UPDATE clazz_attendance_student SET seat = ?, signed_at = ?, ip = CAST(? AS inet), reported_name = ?,
                        login_at = (SELECT last_login_at FROM users WHERE id = ?), device_id = ?
                    WHERE session_id = ? AND user_id = ?
                    """, seat, received, clientIp(request), reportedName, userId, device(rawDeviceId), id, userId);
        } else {
            jdbc.update("UPDATE clazz_attendance_student SET seat = ? WHERE session_id = ? AND user_id = ?", seat, id, userId);
        }
        if (!seat.equals(previous.seat())) change(id, userId, userId, "SEAT", previous.seat(), seat, null);
        live.changed(LiveUpdates.ATTENDANCE, List.of(userId));
    }

    private record StudentSign(String seat, OffsetDateTime signedAt, String realname, String reportedName) {}

    @Transactional
    public long leave(long clazzId, Long sessionId, OffsetDateTime beginsAt, OffsetDateTime endsAt, String rawReason) {
        Access access = access(clazzId);
        if (access.manager()) throw denied();
        if (sessionId == null) {
            if (!access.member() || roles.staffUserIds().contains(access.userId())) throw denied();
            if (beginsAt == null || endsAt == null || !beginsAt.isBefore(endsAt)) {
                throw new IllegalArgumentException("请选择有效的请假时间范围");
            }
        } else {
            findSession(clazzId, sessionId, false, false);
            if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM clazz_attendance_student WHERE session_id = ? AND user_id = ?)
                    """, Boolean.class, sessionId, access.userId()))) throw denied();
            beginsAt = null;
            endsAt = null;
        }
        String reason = required(rawReason, 500, "请假原因");
        jdbc.queryForObject("SELECT id FROM clazz WHERE id = ? AND NOT deleted FOR UPDATE", Long.class, clazzId);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM clazz_attendance_leave
                WHERE clazz_id = ? AND user_id = ? AND status <> 'REJECTED'
                AND session_id IS NOT DISTINCT FROM CAST(? AS bigint)
                AND begins_at IS NOT DISTINCT FROM CAST(? AS timestamptz)
                AND ends_at IS NOT DISTINCT FROM CAST(? AS timestamptz))
                """, Boolean.class, clazzId, access.userId(), sessionId, beginsAt, endsAt))) {
            throw new IllegalArgumentException("已有相同的请假申请");
        }
        long leaveId = jdbc.queryForObject("""
                INSERT INTO clazz_attendance_leave (clazz_id, user_id, session_id, begins_at, ends_at, reason)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, clazzId, access.userId(), sessionId, beginsAt, endsAt, reason);
        live.changed(LiveUpdates.ATTENDANCE, List.of(access.userId()));
        return leaveId;
    }

    /** 学生端「我的请假」：跨班级列出本人的全部请假申请（待审批优先，其次按提交时间倒序）。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<MyLeave> myLeaves() {
        CurrentUser user = AuthUtils.requireUser();
        return jdbc.query("""
                SELECT l.*, c.name AS clazz_name, a.started_at AS session_started_at
                FROM clazz_attendance_leave l
                JOIN clazz c ON c.id = l.clazz_id
                LEFT JOIN clazz_attendance a ON a.id = l.session_id
                WHERE l.user_id = ?
                ORDER BY (l.status = 'PENDING') DESC, l.id DESC
                """, (rs, row) -> new MyLeave(rs.getLong("id"), rs.getLong("clazz_id"), rs.getString("clazz_name"),
                rs.getObject("session_id", Long.class), time(rs, "session_started_at"),
                time(rs, "begins_at"), time(rs, "ends_at"), rs.getString("reason"), rs.getString("status"),
                time(rs, "created_at")), user.id());
    }

    /** 学生撤回自己尚未审批的请假申请（删除记录，之后可重新申请或正常签到）。 */
    @Transactional
    public void cancelLeave(long leaveId) {
        CurrentUser user = AuthUtils.requireUser();
        if (jdbc.update("""
                DELETE FROM clazz_attendance_leave WHERE id = ? AND user_id = ? AND status = 'PENDING'
                """, leaveId, user.id()) == 0) {
            throw new IllegalArgumentException("请假申请不存在或已审批，无法撤回");
        }
        live.changed(LiveUpdates.ATTENDANCE, List.of(user.id()));
    }

    public void review(long clazzId, long leaveId, boolean approved) {
        Access access = requireManager(clazzId);
        List<Long> users = jdbc.queryForList("""
                UPDATE clazz_attendance_leave SET status = ?, reviewed_by = ?, reviewed_at = clock_timestamp()
                WHERE clazz_id = ? AND id = ? AND status = 'PENDING'
                RETURNING user_id
                """, Long.class, approved ? "APPROVED" : "REJECTED", access.userId(), clazzId, leaveId);
        if (users.isEmpty()) throw new IllegalArgumentException("请假申请不存在或已处理");
        live.changed(LiveUpdates.ATTENDANCE, users);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SeatLayouts seatLayouts(long clazzId, long id) {
        requireManager(clazzId);
        findSession(clazzId, id, false, true);
        var saved = jdbc.query("""
                SELECT fields.* FROM clazz_attendance a CROSS JOIN LATERAL jsonb_to_record(a.seat_layout)
                  AS fields(room text, rows integer, columns integer, axis text, serpentine boolean, corner text)
                WHERE a.clazz_id = ? AND a.id = ? AND a.seat_layout IS NOT NULL
                """, (rs, row) -> seatLayout(rs), clazzId, id);
        var rooms = jdbc.query("""
                SELECT fields.* FROM clazz_attendance_room_layout l CROSS JOIN LATERAL jsonb_to_record(l.layout)
                  AS fields(room text, rows integer, columns integer, axis text, serpentine boolean, corner text)
                WHERE l.clazz_id = ? ORDER BY l.room
                """, (rs, row) -> seatLayout(rs), clazzId);
        return new SeatLayouts(saved.stream().findFirst().orElse(null), rooms);
    }

    @Transactional
    public SeatLayout saveSeatLayout(long clazzId, long id, SeatLayout layout, boolean rememberRoom) {
        requireManager(clazzId);
        findSession(clazzId, id, true, true);
        if (layout == null || layout.rows() < 1 || layout.rows() > 30 || layout.columns() < 1
                || layout.columns() > 24 || layout.rows() * layout.columns() > 300) {
            throw new IllegalArgumentException("座次表最多 30 排、24 列，且总座位数不超过 300");
        }
        if (!"ROW".equals(layout.axis()) && !"COLUMN".equals(layout.axis())) {
            throw new IllegalArgumentException("座位编号方向无效");
        }
        if (layout.corner() == null || !List.of("FRONT_LEFT", "FRONT_RIGHT", "BACK_LEFT", "BACK_RIGHT").contains(layout.corner())) {
            throw new IllegalArgumentException("1 号座位起始角无效");
        }
        String room = required(layout.room(), 64, "机房名称");
        if (room.codePoints().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("机房名称含无效字符");
        jdbc.update("""
                UPDATE clazz_attendance SET seat_layout = jsonb_build_object(
                    'room', CAST(? AS text), 'rows', CAST(? AS integer), 'columns', CAST(? AS integer),
                    'axis', CAST(? AS text), 'serpentine', CAST(? AS boolean), 'corner', CAST(? AS text))
                WHERE clazz_id = ? AND id = ?
                """, room, layout.rows(), layout.columns(), layout.axis(), layout.serpentine(), layout.corner(), clazzId, id);
        if (rememberRoom) {
            jdbc.update("""
                    INSERT INTO clazz_attendance_room_layout (clazz_id, room, layout)
                    SELECT clazz_id, ?, seat_layout FROM clazz_attendance WHERE clazz_id = ? AND id = ?
                    ON CONFLICT (clazz_id, room) DO UPDATE SET layout = EXCLUDED.layout
                    """, room, clazzId, id);
        }
        return new SeatLayout(room, layout.rows(), layout.columns(), layout.axis(), layout.serpentine(), layout.corner());
    }

    private static SeatLayout seatLayout(ResultSet rs) throws SQLException {
        return new SeatLayout(rs.getString("room"), rs.getInt("rows"), rs.getInt("columns"), rs.getString("axis"),
                rs.getBoolean("serpentine"), rs.getString("corner"));
    }

    @Transactional
    public void correct(long clazzId, long id, long studentId, String status, String rawReason, String rawSeat) {
        Access access = requireManager(clazzId);
        findSession(clazzId, id, true, true);
        String reason = required(rawReason, 500, "更正原因");
        boolean seatOnly = "SEAT".equals(status);
        if (!seatOnly && !"PRESENT".equals(status) && !"LEAVE".equals(status) && !"ABSENT".equals(status) && !"AUTO".equals(status)) {
            throw new IllegalArgumentException("考勤结果无效");
        }
        String seat = null;
        if (seatOnly) {
            seat = Normalizer.normalize(required(rawSeat, 32, "座位号"), Normalizer.Form.NFKC).strip();
            if (!seat.matches("[0-9]{1,9}") || Integer.parseInt(seat) < 1) {
                throw new IllegalArgumentException("座位号须为正整数");
            }
            seat = Integer.toString(Integer.parseInt(seat));
        }
        var previous = jdbc.query("""
                SELECT correction, seat, signed_at IS NOT NULL AS signed FROM clazz_attendance_student WHERE session_id = ? AND user_id = ?
                """, (rs, row) -> new CorrectionValues(rs.getString("correction"), rs.getString("seat"), rs.getBoolean("signed")), id, studentId)
                .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("本次签到无该学生"));
        if (seatOnly) {
            if (!previous.signed() && !"PRESENT".equals(previous.status())) {
                throw new IllegalArgumentException("请先完成签到或确认出勤，再更正座位号");
            }
            if (seat.equals(previous.seat())) return;
            jdbc.update("UPDATE clazz_attendance_student SET seat = ? WHERE session_id = ? AND user_id = ?",
                    seat, id, studentId);
            change(id, studentId, access.userId(), "SEAT", previous.seat(), seat, reason);
        } else {
            String value = "AUTO".equals(status) ? null : status;
            jdbc.update("UPDATE clazz_attendance_student SET correction = ? WHERE session_id = ? AND user_id = ?",
                    value, id, studentId);
            change(id, studentId, access.userId(), "CORRECTION", previous.status(), value, reason);
        }
        live.changed(LiveUpdates.ATTENDANCE, List.of(studentId));
    }

    public List<Change> changes(long clazzId, long id, long studentId) {
        requireManager(clazzId);
        findSession(clazzId, id, false, true);
        return jdbc.query("""
                SELECT * FROM clazz_attendance_change WHERE session_id = ? AND user_id = ? ORDER BY id DESC
                """, (rs, row) -> new Change(rs.getLong("actor_id"), rs.getString("action"),
                rs.getString("previous_value"), rs.getString("new_value"), rs.getString("reason"),
                time(rs, "created_at")), id, studentId);
    }

    private void change(long id, long studentId, long actorId, String action, String previous, String value, String reason) {
        jdbc.update("""
                INSERT INTO clazz_attendance_change (session_id, user_id, actor_id, action, previous_value, new_value, reason)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, studentId, actorId, action, previous, value, reason);
    }

    private Access access(long clazzId) {
        CurrentUser user = AuthUtils.requireUser();
        return jdbc.query("""
                SELECT c.owner_id, c.campus_id,
                       EXISTS (SELECT 1 FROM clazz_member m WHERE m.clazz_id = c.id AND m.user_id = ?) AS member
                FROM clazz c WHERE c.id = ? AND NOT c.deleted
                """, (rs, row) -> {
            boolean member = rs.getBoolean("member");
            boolean owner = rs.getLong("owner_id") == user.id();
            long rowCampus = rs.getLong("campus_id");
            Long targetCampus = rs.wasNull() ? null : rowCampus;
            // 多校区改造 R6c：clazz.edit.any 只有「本校区或校级」才生效
            boolean anyInScope = PermissionService.has(user, PermKeys.CLAZZ_EDIT_ANY)
                    && campusScope.withinCampus(user, targetCampus, PermKeys.CLAZZ_EDIT_SCHOOL);
            boolean manager = PermissionService.has(user, PermKeys.CLAZZ_MEMBER)
                    && (anyInScope
                    || (owner && PermissionService.has(user, PermKeys.CLAZZ_EDIT_OWN))
                    || (member && user.hasPermission(PermKeys.IDENTITY_TEACHER)));
            return new Access(user.id(), manager, member);
        }, user.id(), clazzId).stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("班级不存在"));
    }

    private Access requireManager(long clazzId) {
        Access access = access(clazzId);
        if (!access.manager()) throw denied();
        return access;
    }

    private Session findSession(long clazzId, long id, boolean lock, boolean manager) {
        String sql = "SELECT * FROM clazz_attendance WHERE clazz_id = ? AND id = ?";
        if (lock) sql += " FOR UPDATE";
        return jdbc.query(sql, (rs, row) -> session(rs, manager), clazzId, id).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("签到场次不存在"));
    }

    private String clientIp(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        if (peer.equals(trustedProxy)) {
            String address = request.getHeader("X-Real-IP");
            if (address != null && address.length() <= 45 && address.matches("[0-9.]+|[0-9a-fA-F:.]*:[0-9a-fA-F:.]*")) {
                return address;
            }
        }
        return peer;
    }

    private OffsetDateTime now() {
        return jdbc.queryForObject("SELECT clock_timestamp()", (rs, row) -> rs.getObject(1, OffsetDateTime.class));
    }

    private static Session session(ResultSet rs, boolean manager) throws SQLException {
        return new Session(rs.getLong("id"), time(rs, "started_at"), time(rs, "deadline"),
                manager ? rs.getString("network") : null);
    }

    private static Student student(ResultSet rs, boolean open, boolean manager) throws SQLException {
        OffsetDateTime signed = time(rs, "signed_at");
        boolean conflict = rs.getBoolean("seat_conflict");
        boolean mismatch = rs.getBoolean("network_mismatch");
        String status = rs.getString("correction");
        if (status == null) {
            if (rs.getBoolean("approved")) status = "LEAVE";
            else if (signed != null) status = conflict || mismatch || rs.getString("reported_name") != null ? "VERIFY" : "PRESENT";
            else if (rs.getBoolean("pending")) status = "PENDING";
            else status = open ? "WAITING" : "ABSENT";
        }
        String reportedName = rs.getString("reported_name");
        return new Student(rs.getLong("user_id"), rs.getString("username"),
                reportedName == null ? rs.getString("realname") : reportedName,
                rs.getString("culture_class"),
                rs.getString("seat"), signed, manager ? time(rs, "effective_login_at") : null,
                manager && rs.getBoolean("login_after_start"), manager ? rs.getString("address") : null, status,
                reportedName != null, conflict, mismatch, manager && rs.getBoolean("shared_ip"),
                manager && rs.getBoolean("device_shared"));
    }

    private static OffsetDateTime time(ResultSet rs, String key) throws SQLException {
        return rs.getObject(key, OffsetDateTime.class);
    }

    private static String device(String value) {
        if (value == null) return null;
        String trimmed = value.strip();
        return trimmed.length() >= 8 && trimmed.length() <= 64 && trimmed.matches("[A-Za-z0-9_-]+") ? trimmed : null;
    }

    private static int duration(int minutes) {
        if (minutes < 1 || minutes > 60) throw new IllegalArgumentException("签到时长须为 1–60 分钟");
        return minutes;
    }

    private static String required(String value, int max, String label) {
        String trimmed = value == null ? "" : value.strip();
        if (trimmed.isEmpty() || trimmed.length() > max || trimmed.indexOf(0) >= 0) {
            throw new IllegalArgumentException(label + "须为 1–" + max + " 个字符");
        }
        return trimmed;
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("无权操作本班考勤");
    }
}
