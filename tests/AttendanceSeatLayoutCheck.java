import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.ClazzAttendanceService;
import com.ojtime.web.clazz.ClazzAttendanceService.SeatLayout;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.live.LiveUpdates;
import com.ojtime.web.role.UserRoleService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Set;

import static org.mockito.Mockito.mock;

class AttendanceSeatLayoutCheck {
    static void user(long id, Set<String> permissions) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new CurrentUser(id, "fixture", 0, 0, permissions), null, List.of()));
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void rejects(Class<? extends RuntimeException> type, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            if (type.isInstance(failure)) return;
            throw failure;
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    public static void main(String[] args) {
        var source = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:" + System.getenv("PGPORT") + "/oj_empty",
                System.getProperty("user.name"), "");
        var db = new JdbcTemplate(source);
        var service = new ClazzAttendanceService(db, mock(UserRoleService.class), mock(LiveUpdates.class), "", mock(com.ojtime.web.clazz.CampusScope.class));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        long teacher = db.queryForObject("INSERT INTO users (username,password_hash) VALUES ('seat_teacher','fixture') RETURNING id", Long.class);
        long student = db.queryForObject("INSERT INTO users (username,password_hash) VALUES ('seat_student','fixture') RETURNING id", Long.class);
        Long campus = db.queryForObject("SELECT min(id) FROM campus", Long.class);
        long clazz = db.queryForObject("INSERT INTO clazz (name,owner_id,campus_id) VALUES ('Seat class', ?,?) RETURNING id", Long.class, teacher, campus);
        long other = db.queryForObject("INSERT INTO clazz (name,owner_id,campus_id) VALUES ('Other class', ?,?) RETURNING id", Long.class, teacher, campus);
        db.update("INSERT INTO clazz_member (clazz_id,user_id) VALUES (?,?)", clazz, student);
        long a = session(db, clazz);
        long b = session(db, clazz);
        long c = session(db, other);
        db.update("""
                INSERT INTO clazz_attendance_student(session_id,user_id,username,seat,signed_at)
                VALUES (?,?,'seat_student','8',now())
                """, a, student);
        var snake = new SeatLayout("机房一", 4, 3, "COLUMN", true, "FRONT_LEFT");
        var changed = new SeatLayout("机房一", 5, 4, "ROW", false, "BACK_RIGHT");
        user(teacher, Set.of(PermKeys.CLAZZ_MEMBER, PermKeys.CLAZZ_EDIT_OWN));
        check(service.seatLayouts(clazz, a).session() == null, "existing session starts without layout");
        tx.executeWithoutResult(status -> service.saveSeatLayout(clazz, a, snake, true));
        check(service.seatLayouts(clazz, a).session().equals(snake), "session stores snake layout");
        check(service.seatLayouts(clazz, b).rooms().equals(List.of(snake)), "layout can be reused for the next session");
        tx.executeWithoutResult(status -> service.saveSeatLayout(clazz, b, changed, true));
        check(service.seatLayouts(clazz, b).rooms().equals(List.of(changed)), "room template updated");
        check(service.seatLayouts(clazz, a).session().equals(snake), "template update preserved historical snapshot");
        var sessionOnly = new SeatLayout("临时机房", 2, 2, "ROW", true, "FRONT_RIGHT");
        tx.executeWithoutResult(status -> service.saveSeatLayout(clazz, b, sessionOnly, false));
        check(service.seatLayouts(clazz, b).session().equals(sessionOnly) && service.seatLayouts(clazz, b).rooms().equals(List.of(changed)),
                "session-only save does not create a room template");
        check(service.seatLayouts(other, c).rooms().isEmpty(), "rooms stay with the class");
        rejects(ResourceNotFoundException.class, () -> service.seatLayouts(clazz, c));
        rejects(IllegalArgumentException.class, () -> tx.executeWithoutResult(status ->
                service.saveSeatLayout(clazz, a, new SeatLayout("机器过多", 30, 24, "ROW", false, "FRONT_LEFT"), true)));
        rejects(IllegalArgumentException.class, () -> tx.executeWithoutResult(status ->
                service.saveSeatLayout(clazz, a, new SeatLayout("机房一", 4, 3, "COLUMN", true, "MIDDLE"), true)));
        tx.executeWithoutResult(status -> service.correct(clazz, a, student, "SEAT", "核实座位", "０９"));
        check(service.detail(clazz, a).students().getFirst().seat().equals("9"), "seat correction normalizes numbers");
        check(service.changes(clazz, a, student).stream().anyMatch(row ->
                row.action().equals("SEAT") && row.previousValue().equals("8") && row.newValue().equals("9")
                && row.reason().equals("核实座位")), "seat correction recorded with reason");
        check(db.queryForObject("SELECT correction IS NULL AND signed_at IS NOT NULL FROM clazz_attendance_student WHERE session_id=?", Boolean.class, a),
                "seat correction preserved attendance and timestamp");
        user(student, Set.of(PermKeys.CLAZZ_MEMBER));
        rejects(AccessDeniedException.class, () -> service.seatLayouts(clazz, a));
        rejects(AccessDeniedException.class, () -> tx.executeWithoutResult(status -> service.saveSeatLayout(clazz, a, snake, true)));
        rejects(AccessDeniedException.class, () -> tx.executeWithoutResult(status -> service.correct(clazz, a, student, "SEAT", "无权限", "5")));
        System.out.println("Verified attendance layout scope, snapshots, room templates, validation and seat correction");
    }

    static long session(JdbcTemplate db, long clazz) {
        return db.queryForObject("""
                INSERT INTO clazz_attendance (clazz_id,started_at,deadline)
                VALUES (?,now()-interval '2 hours',now()-interval '1 hour') RETURNING id
                """, Long.class, clazz);
    }
}
