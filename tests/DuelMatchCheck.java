import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.setting.AiProviderSettings;
import com.ojtime.web.setting.AlertSettings;
import com.ojtime.web.setting.MailSettings;
import com.ojtime.web.setting.SystemSetting;
import com.ojtime.web.role.RolePermissionResolver;
import com.ojtime.web.setting.SystemSettingService;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import com.ojtime.web.duel.DuelMatchService;
import com.ojtime.web.ladder.AdminDuelLadderService;
import com.ojtime.web.record.dto.RecordDetailVO;
import com.ojtime.web.record.dto.SubmitRequest;
import com.ojtime.web.record.service.RecordService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DuelMatchCheck {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        var ds = new DriverManagerDataSource(
                "jdbc:postgresql://127.0.0.1:" + System.getenv("PGPORT") + "/oj_duel_round",
                System.getProperty("user.name"), "");
        var db = new JdbcTemplate(ds);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        db.execute("""
                CREATE TABLE users (id bigint PRIMARY KEY, username text, contest_mode boolean DEFAULT false);
                CREATE TABLE problem (id bigint PRIMARY KEY, pid text, title text, content text,
                    difficulty int, is_public boolean, deleted boolean, type text);
                CREATE TABLE problem_data (problem_id bigint, version int, case_count int);
                CREATE TABLE contest (id bigint PRIMARY KEY, deleted boolean, end_at timestamptz);
                CREATE TABLE contest_problem (problem_id bigint, contest_id bigint);
                CREATE TABLE record (id bigint PRIMARY KEY, user_id bigint, status text, canceled boolean, problem_id bigint);
                CREATE TABLE record_case (record_id bigint, status text);
                INSERT INTO users (id, username) VALUES (1, 'Alpha'), (2, 'Beta'), (3, 'Gamma');
                INSERT INTO problem VALUES (8, 'P8', '公开题', '# 题面', 2, true, false, 'normal');
                INSERT INTO problem_data VALUES (8, 1, 4);
                """);
        for (String file : args) db.execute(Files.readString(Path.of(file)));
        var records = mock(RecordService.class);
        var submittedBy = new AtomicLong(1);
        var next = new AtomicLong(10);
        when(records.submit(any(SubmitRequest.class))).thenAnswer(call -> {
            SubmitRequest request = call.getArgument(0);
            check(request.getProblemId() == 8L, "server must set the matched problem");
            long id = next.getAndIncrement();
            db.update("INSERT INTO record (id,user_id,status,canceled) VALUES (?, ?, 'WAITING', false)", id, submittedBy.get());
            var record = new RecordDetailVO();
            record.setId(id);
            return record;
        });
        db.execute("CREATE TABLE system_setting (key text PRIMARY KEY, value text NOT NULL)");
        var settingMapper = mock(SystemSettingMapper.class);
        when(settingMapper.selectById(any())).thenAnswer(call -> db.query(
                "SELECT key, value FROM system_setting WHERE key = ?",
                (rs, n) -> {
                    var setting = new SystemSetting();
                    setting.setKey(rs.getString(1));
                    setting.setValue(rs.getString(2));
                    return setting;
                }, (String) call.getArgument(0)).stream().findFirst().orElse(null));
        when(settingMapper.insert(any(SystemSetting.class))).thenAnswer(call -> {
            SystemSetting setting = call.getArgument(0);
            return db.update("INSERT INTO system_setting VALUES (?, ?)", setting.getKey(), setting.getValue());
        });
        when(settingMapper.updateById(any(SystemSetting.class))).thenAnswer(call -> {
            SystemSetting setting = call.getArgument(0);
            return db.update("UPDATE system_setting SET value = ? WHERE key = ?", setting.getValue(), setting.getKey());
        });
        var settings = new SystemSettingService(settingMapper, mock(AiProviderSettings.class),
                mock(MailSettings.class), mock(AlertSettings.class), db, mock(RolePermissionResolver.class));
        var restricted = new HashSet<Long>();
        var classFeatures = mock(ClazzFeatureService.class);
        when(classFeatures.enabledFor(anyLong(), anyBoolean(), eq(ClazzFeatureService.FEATURE_DUEL)))
                .thenAnswer(call -> !restricted.contains(call.<Long>getArgument(0)));
        var roles = mock(RoleService.class);
        when(roles.staffUserIds()).thenReturn(Set.of());
        var duel = new DuelMatchService(db, records, new ObjectMapper(), settings, null, classFeatures, roles);
        var source = new DuelMatchService.Code("cpp", "example");
        var first = java.util.UUID.randomUUID();
        var refreshed = java.util.UUID.randomUUID();
        check(tx.execute(status -> duel.join(1, first)).queued(), "first user waits");
        db.update("UPDATE duel_queue SET queued_at = now() - interval '40 seconds'");
        duel.pause(1, first);
        check(!duel.state(1, null, first).queued(), "heartbeat cannot resume paused ticket");
        check(tx.execute(status -> duel.resume(1, first, refreshed)).waitSeconds() >= 40, "refresh retains priority");
        duel.pause(1, first);
        duel.leave(1, first);
        check(duel.state(1, null, refreshed).queued(), "late leave cannot cancel refreshed ticket");
        var anotherTab = java.util.UUID.randomUUID();
        check(duel.state(1, null, anotherTab).waitSeconds() >= 40, "second page shares queue time");
        duel.pause(1, refreshed);
        check(duel.state(1, null, anotherTab).queued(), "other tab remains active");
        duel.pause(1, anotherTab);
        check(tx.execute(status -> duel.join(2)).queued(), "closed page cannot be matched");
        duel.leave(2, null);
        duel.leave(1, refreshed);
        check(!duel.state(1, null, refreshed).queued(), "leaving removes ticket");
        check(tx.execute(status -> duel.join(1, first)).queued(), "new queue after leaving");
        db.update("UPDATE duel_queue_page SET heartbeat_at = now() - interval '13 seconds'");
        check(!duel.state(1, null, first).queued(), "expired tab cannot rejoin by polling");
        check(tx.execute(status -> duel.join(2)).queued(), "lost connection cannot match");
        duel.leave(2, null);
        check(tx.execute(status -> duel.join(1)).queued(), "first student enters the queue");
        restricted.add(1L);
        check(tx.execute(status -> duel.join(2)).queued(), "an already queued student cannot match after closure");
        var blocked = tx.execute(status -> duel.state(1, null));
        check(blocked.classRestricted() && !blocked.enabled() && !blocked.queued(), "closed class exits the queue");
        try {
            tx.execute(status -> duel.join(1));
            throw new AssertionError("class restriction did not block a new match");
        } catch (AccessDeniedException expected) {
            check(duel.history(1, Long.MAX_VALUE).isEmpty(), "history remains accessible");
        }
        duel.leave(2, null);
        restricted.clear();
        check(tx.execute(status -> duel.join(1)).queued(), "legacy queue");
        db.update("UPDATE duel_queue SET queued_at = now() - interval '40 seconds'");
        check(duel.state(1, null).waitSeconds() >= 40, "heartbeat retains queue age");
        var match = tx.execute(status -> duel.join(2)).match();
        long id = match.id();
        check(match.difficulty() == 2 && match.roundSeconds() == 900, "difficulty 2 uses 15 minutes");
        check(duel.state(1, null).match().id() == id, "both players see the same match");
        try {
            tx.execute(status -> duel.submit(3, id, source));
            throw new AssertionError("outsider accessed match");
        } catch (ResourceNotFoundException expected) {
            check(duel.state(3, null).match() == null, "outsider must not see the match");
        }
        restricted.add(1L);
        check(duel.state(1, id).classRestricted() && duel.state(1, id).match().id() == id,
                "closing the class preserves a live match");
        var unfinished = new DuelMatchService.Draft("python", "print(42)", 0);
        check(duel.saveDraft(1, id, unfinished) == 1, "save unfinished code");
        check(duel.saveDraft(1, id, unfinished) == 0, "reject stale tab");
        check(duel.draft(2, id).code().isEmpty(), "draft is private");
        check(duel.history(1, Long.MAX_VALUE).isEmpty(), "exclude live match");
        long a = tx.execute(status -> duel.submit(1, id, source)).getId();
        submittedBy.set(2);
        long b = tx.execute(status -> duel.submit(2, id, source)).getId();
        db.update("UPDATE record SET status = 'AC' WHERE id = ?", b);
        tx.executeWithoutResult(status -> duel.settle(id));
        check(duel.state(2, null).match().outcome() == null, "settlement must wait for an earlier submission");
        db.update("UPDATE record SET status = 'AC' WHERE id = ?", a);
        tx.executeWithoutResult(status -> duel.settle(id));
        tx.executeWithoutResult(status -> duel.settle(id));
        check(duel.history(1, Long.MAX_VALUE).getFirst().hasDraft(), "history has draft");
        check(duel.history(3, Long.MAX_VALUE).isEmpty(), "private history");
        check(duel.draft(1, id).code().equals("print(42)"), "settlement retains draft");
        check(duel.saveDraft(1, id, new DuelMatchService.Draft("python", "print(43)", 1)) == 2, "continue practice");
        try {
            duel.review(3, id);
            throw new AssertionError("nonparticipant viewed match");
        } catch (ResourceNotFoundException expected) {
            check(duel.review(1, id).outcome() != null, "participant can review");
        }
        check(duel.state(1, null).match() == null, "settled match does not reopen in the lobby");
        var result = duel.state(1, id).match().outcome().rating();
        check(result.winner().equals("A") && result.deltaA() == null && result.deltaB() == null,
                "placement result hides Elo changes");
        check(duel.history(1, Long.MAX_VALUE).getFirst().delta() == null, "placement history hides Elo");
        check(db.queryForObject("SELECT rating FROM duel_user_rating WHERE user_id = 1", Integer.class) == 1016,
                "first AC still earns Elo +16");
        check(db.queryForObject("SELECT count(*) FROM duel_rating_change", Integer.class) == 2, "settlement is idempotent");

        var adminLadder = new AdminDuelLadderService(db);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new CurrentUser(3L, "Gamma", 0, 0, Set.of()), null, List.of()));
        try {
            adminLadder.matches(null, 1);
            throw new AssertionError("student viewed global duel history");
        } catch (AccessDeniedException expected) {
            check(duel.history(3, Long.MAX_VALUE).isEmpty(), "student can only see own history");
        }
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new CurrentUser(3L, "Gamma", 0, 0, Set.of(PermKeys.LADDER_MANAGE)), null, List.of()));
        var placements = adminLadder.players("", "placement", 1).page();
        check(placements.total() == 2 && placements.items().getFirst().rating() == 1016, "admin sees unrated Elo");
        check(adminLadder.players("gamma", "unplayed", 1).page().items().getFirst().matches() == 0,
                "admin can find an unplayed user by username");
        check(adminLadder.players("", "ranked", 1).page().items().isEmpty(), "ranked filter excludes placements");
        var adminHistory = adminLadder.matches(null, 1);
        check(adminHistory.total() == 1 && adminHistory.items().getFirst().a().delta() == 16,
                "ladder admin can see Elo change in someone else's match");
        check(adminLadder.matches(2L, 1).total() == 1 && adminLadder.matches(3L, 1).total() == 0,
                "match filtering includes either side");
        SecurityContextHolder.clearContext();
        restricted.clear();

        tx.execute(status -> duel.join(1));
        long second = tx.execute(status -> duel.join(2)).match().id();
        submittedBy.set(1);
        check(tx.execute(status -> duel.join(3)).queued(), "third user queues");
        var disabled = Map.of(SystemSettingService.DUEL_ENABLED, "false");
        try {
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(new CurrentUser(3L, "student", 0, 0, Set.of()),
                            null, List.of()));
            tx.execute(status -> settings.set(disabled));
            throw new AssertionError("student changed duel switch");
        } catch (AccessDeniedException expected) {
            check(settings.isDuelEnabled(), "student could not disable the feature");
        }
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new CurrentUser(9L, "admin", 0, 0, Set.of(PermKeys.SYSTEM_SETTING)),
                        null, List.of()));
        tx.execute(status -> settings.set(disabled));
        check(db.queryForObject("SELECT count(*) FROM duel_queue", Integer.class) == 0, "disabling clears queued users");
        check(!duel.state(3, null).enabled() && duel.state(3, null).match() == null, "disabled lobby is hidden");
        check(duel.state(2, null).match().id() == second, "existing players can still resume");
        try {
            tx.execute(status -> duel.join(3));
            throw new AssertionError("new queue accepted while disabled");
        } catch (AccessDeniedException expected) {
            check(!settings.isDuelEnabled(), "new queue rejected");
        }
        a = tx.execute(status -> duel.submit(1, second, source)).getId();
        submittedBy.set(2);
        b = tx.execute(status -> duel.submit(2, second, source)).getId();
        db.update("UPDATE record SET status = 'WA'");
        db.update("INSERT INTO record_case VALUES (?, 'AC'), (?, 'AC'), (?, 'AC'), (?, 'WA')", a, b, b, a);
        db.update("""
                UPDATE duel_match SET started_at = started_at - interval '16 minutes',
                                      ends_at = ends_at - interval '16 minutes' WHERE id = ?
                """, second);
        db.update("UPDATE duel_submission SET submitted_at = submitted_at - interval '16 minutes' WHERE match_id = ?", second);
        tx.executeWithoutResult(status -> duel.settle(second));
        check(duel.state(2, null).match() == null, "direct visits cannot open a closed lobby");
        var partial = duel.state(2, second).match().outcome();
        check(partial.rating().winner().equals("B") && partial.b().passed() == 2, "more passed tests must win");
        tx.execute(status -> settings.set(Map.of(SystemSettingService.DUEL_ENABLED, "true")));
        check(duel.state(3, null).enabled() && !duel.state(3, null).queued(),
                "reenabling opens a fresh queue");
        db.update("UPDATE problem SET difficulty = 8 WHERE id = 8");
        check(tx.execute(status -> duel.join(1)).queued(), "fallback queues when preferred difficulty is empty");
        var hard = tx.execute(status -> duel.join(2)).match();
        check(hard.difficulty() == 8 && hard.roundSeconds() == 2700, "difficulty 8 uses 45 minutes");
        check(duel.state(1, null).match().endsAt().equals(hard.endsAt()), "both players share one deadline");
        db.update("""
                UPDATE duel_match SET started_at = started_at - interval '20 minutes',
                                      ends_at = ends_at - interval '20 minutes' WHERE id = ?
                """, hard.id());
        submittedBy.set(1);
        long late = tx.execute(status -> duel.submit(1, hard.id(), source)).getId();
        db.update("UPDATE record SET status = 'AC' WHERE id = ?", late);
        tx.executeWithoutResult(status -> duel.settle(hard.id()));
        var longOutcome = duel.state(1, hard.id()).match().outcome();
        check(longOutcome.rating().winner().equals("A") && longOutcome.a().seconds() > 900,
                "valid submission after 15 minutes must still settle");
        check(duel.state(1, hard.id()).match().attempts().getFirst().recordId() == late,
                "review links to the player's submission");
        db.update("UPDATE duel_user_rating SET contests_count = 5 WHERE user_id = 1");
        var historyRating = duel.history(1, Long.MAX_VALUE).getFirst();
        check(historyRating.oldRating() != null && historyRating.newRating() != null
                && historyRating.newRating() - historyRating.oldRating() == historyRating.delta(),
                "ranked history includes Elo before and after");
        db.update("UPDATE duel_user_rating SET rating = 1600 WHERE user_id = 2");
        check(tx.execute(status -> duel.join(1)).queued(), "first player queues");
        check(tx.execute(status -> duel.join(2)).queued(), "a large Elo gap initially keeps both waiting");
        db.update("UPDATE duel_queue SET queued_at = now() - interval '61 seconds' WHERE user_id = 1");
        check(tx.execute(status -> duel.state(1, null)).match() != null,
                "polling pairs existing players once the wait limit is reached");
        SecurityContextHolder.clearContext();
        System.out.println("Duel matchmaking, settlement, admin-only switch, queue reset and active rounds verified");
    }
}
