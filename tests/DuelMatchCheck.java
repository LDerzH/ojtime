import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.duel.DuelMatchService;
import com.ojtime.web.record.dto.RecordDetailVO;
import com.ojtime.web.record.dto.SubmitRequest;
import com.ojtime.web.record.service.RecordService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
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
        var duel = new DuelMatchService(db, records, new ObjectMapper());
        var source = new DuelMatchService.Code("cpp", "example");
        check(tx.execute(status -> duel.join(1, 2)).queuedDifficulty() == 2, "first user waits");
        var match = tx.execute(status -> duel.join(2, 2)).match();
        long id = match.id();
        check(duel.state(1).match().id() == id, "both players see the same match");
        try {
            tx.execute(status -> duel.submit(3, id, source));
            throw new AssertionError("outsider accessed match");
        } catch (ResourceNotFoundException expected) {
            check(duel.state(3).match() == null, "outsider must not see the match");
        }
        long a = tx.execute(status -> duel.submit(1, id, source)).getId();
        submittedBy.set(2);
        long b = tx.execute(status -> duel.submit(2, id, source)).getId();
        db.update("UPDATE record SET status = 'AC' WHERE id = ?", b);
        tx.executeWithoutResult(status -> duel.settle(id));
        check(duel.state(2).match().outcome() == null, "settlement must wait for an earlier submission");
        db.update("UPDATE record SET status = 'AC' WHERE id = ?", a);
        tx.executeWithoutResult(status -> duel.settle(id));
        tx.executeWithoutResult(status -> duel.settle(id));
        var result = duel.state(1).match().outcome().rating();
        check(result.winner().equals("A") && result.deltaA() == 16, "first AC must win with Elo +16");
        check(db.queryForObject("SELECT count(*) FROM duel_rating_change", Integer.class) == 2, "settlement is idempotent");

        tx.execute(status -> duel.join(1, 2));
        long second = tx.execute(status -> duel.join(2, 2)).match().id();
        submittedBy.set(1);
        a = tx.execute(status -> duel.submit(1, second, source)).getId();
        submittedBy.set(2);
        b = tx.execute(status -> duel.submit(2, second, source)).getId();
        db.update("UPDATE record SET status = 'WA'");
        db.update("INSERT INTO record_case VALUES (?, 'AC'), (?, 'AC'), (?, 'AC'), (?, 'WA')", a, b, b, a);
        db.update("UPDATE duel_match SET ends_at = now() - interval '1 second' WHERE id = ?", second);
        tx.executeWithoutResult(status -> duel.settle(second));
        var partial = duel.state(2).match().outcome();
        check(partial.rating().winner().equals("B") && partial.b().passed() == 2, "more passed tests must win");
        System.out.println("Duel matchmaking, participant access, early AC, partial passes and idempotent Elo verified");
    }
}
