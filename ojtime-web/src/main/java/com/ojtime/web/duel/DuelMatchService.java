package com.ojtime.web.duel;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.record.dto.RecordDetailVO;
import com.ojtime.web.record.dto.SubmitRequest;
import com.ojtime.web.record.service.RecordService;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

@Service
public class DuelMatchService {
    private final JdbcTemplate jdbc;
    private final RecordService records;
    private final ObjectMapper json;
    private final SystemSettingService settings;

    public DuelMatchService(JdbcTemplate jdbc, RecordService records, ObjectMapper json, SystemSettingService settings) {
        this.jdbc = jdbc;
        this.records = records;
        this.json = json;
        this.settings = settings;
    }

    public record Match(long id, long a, long b, int difficulty, long problemId,
                        OffsetDateTime start, OffsetDateTime end, String result) {}
    public record Problem(String pid, String title, String content) {}
    public record Attempt(long userId, String status, int passed, int cases, OffsetDateTime submittedAt) {
        boolean pending() {
            return List.of("WAITING", "COMPILING", "JUDGING").contains(status);
        }
    }
    public record Performance(boolean accepted, int passed, int cases, double seconds) {}
    public record Outcome(DuelRules.Result rating, Performance a, Performance b) {}
    public record State(boolean enabled, Integer queuedDifficulty, MatchView match) {}
    public record MatchView(long id, int difficulty, String side, long opponentId, String opponent,
                            OffsetDateTime endsAt, OffsetDateTime serverTime, Problem problem,
                            List<Attempt> attempts, Outcome outcome) {}

    @Transactional
    public State join(long user, int difficulty) {
        if (difficulty < 1 || difficulty > 10) throw new IllegalArgumentException("请选择 1 至 10 级难度");
        jdbc.execute(SystemSettingService.DUEL_MATCHMAKING_LOCK);
        if (!settings.isDuelEnabled()) throw new AccessDeniedException("双人对战暂未开放");
        Match current = latest(user);
        if (current != null && current.result() == null) return view(user, current, true);
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT contest_mode FROM users WHERE id = ?", Boolean.class, user))) {
            throw new IllegalArgumentException("备赛模式暂不可参加排位对战");
        }

        List<Long> candidates = jdbc.queryForList("""
                SELECT id FROM problem p
                WHERE p.is_public AND NOT p.deleted AND p.type = 'normal' AND p.difficulty = ?
                  AND (SELECT pd.case_count FROM problem_data pd WHERE pd.problem_id = p.id
                       ORDER BY pd.version DESC LIMIT 1) > 0
                  AND NOT EXISTS (
                      SELECT 1 FROM contest_problem cp JOIN contest c ON c.id = cp.contest_id
                      WHERE cp.problem_id = p.id AND NOT c.deleted
                        AND (c.end_at IS NULL OR c.end_at > now())
                  )
                """, Long.class, difficulty);
        if (candidates.isEmpty()) throw new IllegalArgumentException("这个难度暂无可用题目");

        List<Long> peers = jdbc.queryForList("""
                SELECT q.user_id FROM duel_queue q JOIN users u ON u.id = q.user_id
                WHERE q.difficulty = ? AND q.user_id <> ? AND NOT coalesce(u.contest_mode, false)
                  AND q.heartbeat_at > now() - interval '25 seconds'
                ORDER BY q.queued_at, q.user_id LIMIT 1 FOR UPDATE OF q
                """, Long.class, difficulty, user);
        if (peers.isEmpty()) {
            jdbc.update("""
                    INSERT INTO duel_queue (user_id, difficulty) VALUES (?, ?)
                    ON CONFLICT (user_id) DO UPDATE SET difficulty = excluded.difficulty,
                      queued_at = CASE WHEN duel_queue.difficulty = excluded.difficulty
                                       AND duel_queue.heartbeat_at > now() - interval '25 seconds'
                                  THEN duel_queue.queued_at ELSE now() END,
                      heartbeat_at = now()
                    """, user, difficulty);
            return new State(true, difficulty, null);
        }
        long peer = peers.getFirst();
        long problemId = candidates.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(candidates.size()));
        jdbc.update("""
                INSERT INTO duel_match (player_a, player_b, difficulty, problem_id, started_at, ends_at)
                VALUES (?, ?, ?, ?, clock_timestamp(), clock_timestamp() + make_interval(secs => ?))
                """, peer, user, difficulty, problemId, DuelRules.ROUND_SECONDS);
        jdbc.update("DELETE FROM duel_queue WHERE user_id IN (?, ?)", user, peer);
        return view(user, latest(user), true);
    }

    @Transactional
    public State state(long user, Long matchId) {
        if (!settings.isDuelEnabled()) {
            Match match = latest(user);
            if (match != null && (match.result() == null || Objects.equals(match.id(), matchId))) {
                return view(user, match, false);
            }
            return new State(false, null, null);
        }
        var queued = jdbc.queryForList("""
                UPDATE duel_queue SET heartbeat_at = now()
                WHERE user_id = ? AND heartbeat_at > now() - interval '25 seconds' RETURNING difficulty
                """, Integer.class, user);
        return queued.isEmpty() ? view(user, latest(user), true) : new State(true, queued.getFirst(), null);
    }

    public void leave(long user) {
        jdbc.update("DELETE FROM duel_queue WHERE user_id = ?", user);
    }

    @Transactional
    public RecordDetailVO submit(long user, long matchId, Code code) {
        Match match = lock(matchId);
        if (match.a() != user && match.b() != user) throw new ResourceNotFoundException("对战不存在");
        OffsetDateTime now = databaseTime();
        if (match.result() != null || !now.isBefore(match.end())) {
            throw new IllegalArgumentException("本场对战已停止提交");
        }
        List<Attempt> attempts = attempts(match.id());
        if (attempts.stream().anyMatch(a -> "AC".equals(a.status()))) {
            throw new IllegalArgumentException("已有选手通过，正在结算");
        }
        if (attempts.stream().anyMatch(a -> a.userId() == user && a.pending())) {
            throw new IllegalArgumentException("上一份代码正在评测");
        }
        SubmitRequest request = new SubmitRequest();
        request.setProblemId(match.problemId());
        request.setCode(code.code());
        request.setLanguage(code.language());
        RecordDetailVO record = records.submit(request);
        jdbc.update("INSERT INTO duel_submission (match_id, record_id, submitted_at) VALUES (?, ?, ?)",
                match.id(), record.getId(), now);
        return record;
    }

    public record Code(String language, String code) {}

    @Transactional
    public void settle(long id) {
        Match match = lock(id);
        if (match.result() != null) return;
        OffsetDateTime now = databaseTime();
        List<Attempt> attempts = attempts(id);
        var firstAc = attempts.stream().filter(a -> "AC".equals(a.status())).findFirst();
        if (firstAc.isEmpty() && now.isBefore(match.end())) return;
        boolean waiting = attempts.stream().anyMatch(a -> a.pending() && firstAc
                .map(ac -> !a.submittedAt().isAfter(ac.submittedAt())).orElse(true));
        if (waiting && now.isBefore(match.end().plusMinutes(2))) return;

        Performance a = performance(match, attempts, match.a());
        Performance b = performance(match, attempts, match.b());
        if (waiting) {
            complete(id, now, new Outcome(new DuelRules.Result("void", "评测超时，本场取消", 0, 0), a, b));
            return;
        }
        int ratingA = rating(match.a());
        int ratingB = rating(match.b());
        var result = DuelRules.settle(player(a, ratingA), player(b, ratingB));
        writeRating(id, match.a(), ratingA, result.deltaA(), "B".equals(result.winner()) ? 2 : 1);
        writeRating(id, match.b(), ratingB, result.deltaB(), "A".equals(result.winner()) ? 2 : 1);
        complete(id, now, new Outcome(result, a, b));
    }

    private void complete(long id, OffsetDateTime now, Outcome outcome) {
        try {
            jdbc.update("UPDATE duel_match SET settled_at = ?, result = CAST(? AS jsonb) WHERE id = ?",
                    now, json.writeValueAsString(outcome), id);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private DuelRules.Player player(Performance performance, int rating) {
        return new DuelRules.Player(performance.accepted(), performance.passed(), performance.seconds(), rating);
    }

    private Performance performance(Match match, List<Attempt> attempts, long user) {
        Attempt best = null;
        for (Attempt attempt : attempts) {
            if (attempt.userId() != user || attempt.pending()) continue;
            if ("AC".equals(attempt.status())) {
                best = attempt;
                break;
            }
            if (best == null || attempt.passed() > best.passed()) best = attempt;
        }
        if (best == null) return new Performance(false, 0, 0, DuelRules.ROUND_SECONDS);
        return new Performance("AC".equals(best.status()), best.passed(), best.cases(),
                Duration.between(match.start(), best.submittedAt()).toNanos() / 1_000_000_000.0);
    }

    private int rating(long user) {
        return jdbc.queryForObject("""
                SELECT coalesce((SELECT rating FROM duel_user_rating WHERE user_id = ?), ?)
                """, Integer.class, user, DuelRules.INITIAL_RATING);
    }

    private void writeRating(long matchId, long user, int old, int delta, int rank) {
        jdbc.update("""
                INSERT INTO duel_rating_change
                    (user_id, contest_id, old_rating, new_rating, delta, rank, participants)
                VALUES (?, ?, ?, ?, ?, ?, 2)
                """, user, matchId, old, old + delta, delta, rank);
        jdbc.update("""
                INSERT INTO duel_user_rating (user_id, rating, contests_count, last_contest_id)
                VALUES (?, ?, 1, ?)
                ON CONFLICT (user_id) DO UPDATE SET rating = excluded.rating,
                    contests_count = duel_user_rating.contests_count + 1,
                    last_contest_id = excluded.last_contest_id, updated_at = now()
                """, user, old + delta, matchId);
    }

    private List<Attempt> attempts(long id) {
        return jdbc.query("""
                SELECT r.user_id, r.status, d.submitted_at, stats.passed, stats.cases
                FROM duel_submission d JOIN record r ON r.id = d.record_id
                CROSS JOIN LATERAL (
                    SELECT count(*) FILTER (WHERE c.status = 'AC') AS passed, count(*) AS cases
                    FROM record_case c WHERE c.record_id = r.id
                ) stats
                WHERE d.match_id = ? AND NOT coalesce(r.canceled, false)
                ORDER BY d.submitted_at, d.record_id
                """, (rs, n) -> new Attempt(rs.getLong(1), rs.getString(2), rs.getInt(4),
                rs.getInt(5), rs.getObject(3, OffsetDateTime.class)), id);
    }

    private Match latest(long user) {
        return jdbc.query("""
                SELECT * FROM duel_match WHERE player_a = ? OR player_b = ? ORDER BY id DESC LIMIT 1
                """, this::mapMatch, user, user).stream().findFirst().orElse(null);
    }

    private Match lock(long id) {
        return jdbc.query("SELECT * FROM duel_match WHERE id = ? FOR UPDATE", this::mapMatch, id)
                .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("对战不存在"));
    }

    private Match mapMatch(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Match(rs.getLong("id"), rs.getLong("player_a"), rs.getLong("player_b"),
                rs.getInt("difficulty"), rs.getLong("problem_id"), rs.getObject("started_at", OffsetDateTime.class),
                rs.getObject("ends_at", OffsetDateTime.class), rs.getString("result"));
    }

    private OffsetDateTime databaseTime() {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT clock_timestamp()",
                (rs, n) -> rs.getObject(1, OffsetDateTime.class)));
    }

    private State view(long user, Match match, boolean enabled) {
        if (match == null) return new State(enabled, null, null);
        boolean sideA = match.a() == user;
        long opponentId = sideA ? match.b() : match.a();
        var opponent = jdbc.queryForObject("SELECT username FROM users WHERE id = ?", String.class, opponentId);
        var problem = jdbc.queryForObject("SELECT pid, title, content FROM problem WHERE id = ?",
                (rs, n) -> new Problem(rs.getString(1), rs.getString(2), rs.getString(3)), match.problemId());
        var attempts = attempts(match.id()).stream().filter(a -> a.userId() == user).toList().reversed();
        Outcome outcome = null;
        if (match.result() != null) {
            try {
                outcome = json.readValue(match.result(), Outcome.class);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
        }
        return new State(enabled, null, new MatchView(match.id(), match.difficulty(), sideA ? "A" : "B",
                opponentId, opponent, match.end(), databaseTime(), problem, attempts, outcome));
    }
}
