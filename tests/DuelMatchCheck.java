import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.setting.AiProviderSettings;
import com.ojtime.web.setting.MailSettings;
import com.ojtime.web.setting.SystemSetting;
import com.ojtime.web.setting.SystemSettingService;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import com.ojtime.web.duel.DuelMatchService;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.mockito.ArgumentMatchers.any;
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
                CREATE TABLE record (id bigint PRIMARY KEY, user_id bigint, status text, canceled boolean);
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
            db.update("INSERT INTO record VALUES (?, ?, 'WAITING', false)", id, submittedBy.get());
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
                mock(MailSettings.class), db);
        var duel = new DuelMatchService(db, records, new ObjectMapper(), settings);
        var source = new DuelMatchService.Code("cpp", "example");
        check(tx.execute(status -> duel.join(1, 2)).queuedDifficulty() == 2, "first user waits");
        var match = tx.execute(status -> duel.join(2, 2)).match();
        long id = match.id();
        check(duel.state(1, null).match().id() == id, "both players see the same match");
        try {
            tx.execute(status -> duel.submit(3, id, source));
            throw new AssertionError("outsider accessed match");
        } catch (ResourceNotFoundException expected) {
            check(duel.state(3, null).match() == null, "outsider must not see the match");
        }
        long a = tx.execute(status -> duel.submit(1, id, source)).getId();
        submittedBy.set(2);
        long b = tx.execute(status -> duel.submit(2, id, source)).getId();
        db.update("UPDATE record SET status = 'AC' WHERE id = ?", b);
        tx.executeWithoutResult(status -> duel.settle(id));
        check(duel.state(2, null).match().outcome() == null, "settlement must wait for an earlier submission");
        db.update("UPDATE record SET status = 'AC' WHERE id = ?", a);
        tx.executeWithoutResult(status -> duel.settle(id));
        tx.executeWithoutResult(status -> duel.settle(id));
        var result = duel.state(1, null).match().outcome().rating();
        check(result.winner().equals("A") && result.deltaA() == 16, "first AC must win with Elo +16");
        check(db.queryForObject("SELECT count(*) FROM duel_rating_change", Integer.class) == 2, "settlement is idempotent");

        tx.execute(status -> duel.join(1, 2));
        long second = tx.execute(status -> duel.join(2, 2)).match().id();
        submittedBy.set(1);
        check(tx.execute(status -> duel.join(3, 2)).queuedDifficulty() == 2, "third user queues");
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
            tx.execute(status -> duel.join(3, 2));
            throw new AssertionError("new queue accepted while disabled");
        } catch (AccessDeniedException expected) {
            check(!settings.isDuelEnabled(), "new queue rejected");
        }
        a = tx.execute(status -> duel.submit(1, second, source)).getId();
        submittedBy.set(2);
        b = tx.execute(status -> duel.submit(2, second, source)).getId();
        db.update("UPDATE record SET status = 'WA'");
        db.update("INSERT INTO record_case VALUES (?, 'AC'), (?, 'AC'), (?, 'AC'), (?, 'WA')", a, b, b, a);
        db.update("UPDATE duel_match SET ends_at = now() - interval '1 second' WHERE id = ?", second);
        tx.executeWithoutResult(status -> duel.settle(second));
        check(duel.state(2, null).match() == null, "direct visits cannot open a closed lobby");
        var partial = duel.state(2, second).match().outcome();
        check(partial.rating().winner().equals("B") && partial.b().passed() == 2, "more passed tests must win");
        tx.execute(status -> settings.set(Map.of(SystemSettingService.DUEL_ENABLED, "true")));
        check(duel.state(3, null).enabled() && duel.state(3, null).queuedDifficulty() == null,
                "reenabling opens a fresh queue");
        SecurityContextHolder.clearContext();
        System.out.println("Duel matchmaking, settlement, admin-only switch, queue reset and active rounds verified");
    }
}
