package com.ojtime.web.duel;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.antiai.service.AntiAiService;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.record.dto.RecordDetailVO;
import com.ojtime.web.record.dto.SubmitRequest;
import com.ojtime.web.record.service.RecordService;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class DuelMatchService {
    private static final UUID LEGACY_PAGE = new UUID(0, 0);
    private static final String LIVE_PAGE = """
            EXISTS (SELECT FROM duel_queue_page p WHERE p.user_id = q.user_id
                    AND NOT p.paused AND p.heartbeat_at > now() - interval '12 seconds')
            """;
    private final JdbcTemplate jdbc;
    private final RecordService records;
    private final ObjectMapper json;
    private final SystemSettingService settings;
    private final AntiAiService antiAi;
    private final ClazzFeatureService clazzFeatures;
    private final RoleService roles;

    public DuelMatchService(JdbcTemplate jdbc, RecordService records, ObjectMapper json,
                            SystemSettingService settings, AntiAiService antiAi,
                            ClazzFeatureService clazzFeatures, RoleService roles) {
        this.jdbc = jdbc;
        this.records = records;
        this.json = json;
        this.settings = settings;
        this.antiAi = antiAi;
        this.clazzFeatures = clazzFeatures;
        this.roles = roles;
    }

    public record Match(long id, long a, long b, int difficulty, long problemId,
                        OffsetDateTime start, OffsetDateTime end, String result) {
        double roundSeconds() {
            return Duration.between(start, end).toNanos() / 1_000_000_000.0;
        }
    }
    public record Problem(long id, String pid, String title, String content, String antiAiHint) {}
    public record Attempt(long recordId, long userId, String status, int passed, int cases, OffsetDateTime submittedAt) {
        boolean pending() {
            return List.of("WAITING", "COMPILING", "JUDGING").contains(status);
        }
    }
    public record Performance(boolean accepted, int passed, int cases, double seconds) {}
    public record Outcome(DuelRules.Result rating, Performance a, Performance b) {}
    private record MatchProblem(long id, int difficulty) {}
    public record State(boolean enabled, boolean queued, MatchView match, List<Integer> roundMinutes,
                        long waitSeconds, boolean classRestricted) {
        State(boolean enabled, boolean queued, MatchView match) {
            this(enabled, queued, match, DuelRules.ROUND_MINUTES, 0, false);
        }
    }
    public record MatchView(long id, int difficulty, String side, long opponentId, String opponent,
                            int roundSeconds, OffsetDateTime endsAt, OffsetDateTime serverTime, Problem problem,
                            List<Attempt> attempts, Outcome outcome) {}

    @Transactional
    public State join(long user) {
        return join(user, null);
    }

    @Transactional
    public State join(long user, UUID ticket) {
        jdbc.execute(SystemSettingService.DUEL_MATCHMAKING_LOCK);
        if (!settings.isDuelEnabled()) throw new AccessDeniedException("双人对战暂未开放");
        Match current = latest(user);
        Set<Long> staffIds = roles.staffUserIds();
        boolean enabled = classAllowsDuel(user, staffIds);
        if (current != null && current.result() == null) {
            return enabled ? view(user, current, true) : unavailable(user, current, true);
        }
        if (!enabled) throw new AccessDeniedException("当前班级未开启双人对战");
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT contest_mode FROM users WHERE id = ?", Boolean.class, user))) {
            throw new IllegalArgumentException("备赛模式暂不可参加排位对战");
        }

        pickProblem(DuelRules.preferredDifficultyFloor(rating(user)), user, user);
        jdbc.update("DELETE FROM duel_queue q WHERE user_id = ? AND NOT " + LIVE_PAGE, user);
        jdbc.update("INSERT INTO duel_queue (user_id, difficulty) VALUES (?, 0) ON CONFLICT DO NOTHING", user);
        jdbc.update("""
                INSERT INTO duel_queue_page (user_id, ticket) VALUES (?, ?)
                ON CONFLICT (user_id, ticket) DO UPDATE SET paused = false, heartbeat_at = now()
                """, user, ticket == null ? LEGACY_PAGE : ticket);
        return matchmakingState(user, null, ticket, staffIds);
    }

    private boolean classAllowsDuel(long user, Set<Long> staffIds) {
        return clazzFeatures.enabledFor(user, staffIds.contains(user), ClazzFeatureService.FEATURE_DUEL);
    }

    private State tryMatch(long user, long waitingSeconds, Set<Long> staffIds) {
        int ownRating = rating(user);
        List<Long> peers = jdbc.queryForList("""
                SELECT q.user_id
                FROM duel_queue q JOIN users u ON u.id = q.user_id
                LEFT JOIN duel_user_rating r ON r.user_id = q.user_id
                WHERE q.user_id <> ? AND NOT coalesce(u.contest_mode, false) AND %s
                  AND (greatest(?, extract(epoch FROM now() - q.queued_at)) >= 60
                       OR abs(coalesce(r.rating, ?) - ?) <= 100
                          + 100 * floor(greatest(?, extract(epoch FROM now() - q.queued_at)) / 15))
                ORDER BY abs(coalesce(r.rating, ?) - ?), q.queued_at, q.user_id
                """.formatted(LIVE_PAGE), Long.class, user, waitingSeconds, DuelRules.INITIAL_RATING,
                ownRating, waitingSeconds, DuelRules.INITIAL_RATING, ownRating);
        Long peer = peers.stream().filter(id -> classAllowsDuel(id, staffIds)).findFirst().orElse(null);
        if (peer == null) return null;
        int floor = DuelRules.preferredDifficultyFloor(((long) ownRating + rating(peer)) / 2);
        MatchProblem problem = pickProblem(floor, user, peer);
        jdbc.update("""
                INSERT INTO duel_match (player_a, player_b, difficulty, problem_id, started_at, ends_at)
                SELECT ?, ?, ?, ?, started, started + make_interval(secs => ?)
                FROM (SELECT clock_timestamp() AS started) t
                """, peer, user, problem.difficulty(), problem.id(), DuelRules.roundSeconds(problem.difficulty()));
        jdbc.update("DELETE FROM duel_queue WHERE user_id IN (?, ?)", user, peer);
        return view(user, latest(user), true);
    }

    private MatchProblem pickProblem(int floor, long user, long peer) {
        return jdbc.query("""
                SELECT p.id, p.difficulty FROM problem p
                WHERE p.is_public AND NOT p.deleted AND p.type = 'normal' AND p.difficulty BETWEEN 1 AND 10
                  AND (SELECT pd.case_count FROM problem_data pd WHERE pd.problem_id = p.id
                       ORDER BY pd.version DESC LIMIT 1) > 0
                  AND NOT EXISTS (
                      SELECT 1 FROM contest_problem cp JOIN contest c ON c.id = cp.contest_id
                      WHERE cp.problem_id = p.id AND NOT c.deleted
                        AND (c.end_at IS NULL OR c.end_at > now())
                  )
                ORDER BY EXISTS (
                    SELECT 1 FROM record r WHERE r.problem_id = p.id AND r.user_id IN (?, ?)
                      AND r.status = 'AC' AND NOT coalesce(r.canceled, false)
                ), EXISTS (
                    SELECT 1 FROM duel_match m WHERE m.problem_id = p.id
                      AND m.started_at >= now() - interval '14 days'
                      AND (m.player_a IN (?, ?) OR m.player_b IN (?, ?))
                ), greatest(? - p.difficulty, p.difficulty - ?, 0), random()
                LIMIT 1
                """, (rs, n) -> new MatchProblem(rs.getLong(1), rs.getInt(2)), user, peer, user, peer, user, peer, floor, floor + 1)
                .stream().findFirst().orElseThrow(() -> new IllegalArgumentException("暂无可用对战题目"));
    }

    @Transactional
    public State state(long user, Long matchId) {
        return state(user, matchId, null);
    }

    @Transactional
    public State state(long user, Long matchId, UUID ticket) {
        jdbc.execute(SystemSettingService.DUEL_MATCHMAKING_LOCK);
        Set<Long> staffIds = roles.staffUserIds();
        boolean siteEnabled = settings.isDuelEnabled();
        if (!siteEnabled || !classAllowsDuel(user, staffIds)) {
            jdbc.update("DELETE FROM duel_queue WHERE user_id = ?", user);
            Match match = latest(user);
            if (match != null && match.result() != null && !Objects.equals(match.id(), matchId)) match = null;
            return unavailable(user, match, siteEnabled);
        }
        return matchmakingState(user, matchId, ticket, staffIds);
    }

    private State unavailable(long user, Match match, boolean classRestricted) {
        State state = view(user, match, false);
        return new State(false, false, state.match(), state.roundMinutes(), 0, classRestricted);
    }

    private State matchmakingState(long user, Long matchId, UUID ticket, Set<Long> staffIds) {
        UUID page = ticket == null ? LEGACY_PAGE : ticket;
        var queued = jdbc.queryForList("""
                SELECT floor(extract(epoch FROM now() - q.queued_at))::bigint
                FROM duel_queue q WHERE q.user_id = ? AND %s FOR UPDATE
                """.formatted(LIVE_PAGE), Long.class, user);
        if (!queued.isEmpty()) {
            int active = jdbc.update("""
                    INSERT INTO duel_queue_page (user_id, ticket) VALUES (?, ?)
                    ON CONFLICT (user_id, ticket) DO UPDATE SET heartbeat_at = now()
                    WHERE NOT duel_queue_page.paused
                    """, user, page);
            if (active == 1) {
                jdbc.update("UPDATE duel_queue SET heartbeat_at = now() WHERE user_id = ?", user);
                if (!Boolean.TRUE.equals(jdbc.queryForObject(
                        "SELECT contest_mode FROM users WHERE id = ?", Boolean.class, user))) {
                    State paired = tryMatch(user, queued.getFirst(), staffIds);
                    if (paired != null) return paired;
                }
                return new State(true, true, null, DuelRules.ROUND_MINUTES, queued.getFirst(), false);
            }
        }
        Match match = latest(user);
        if (match != null && (match.result() == null || Objects.equals(match.id(), matchId))) {
            return view(user, match, true);
        }
        return new State(true, false, null);
    }

    public record History(long id, String pid, String title, String opponent, OffsetDateTime settledAt,
                          String side, String winner, Integer delta, boolean hasDraft, Integer oldRating, Integer newRating) {}

    private boolean ranked(long user) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM duel_user_rating WHERE user_id = ? AND contests_count >= ?)",
                Boolean.class, user, DuelRules.PLACEMENT_MATCHES));
    }

    public List<History> history(long user, long before) {
        boolean showRating = ranked(user);
        return jdbc.query("""
                SELECT m.id, p.pid, p.title, u.username, m.settled_at,
                       CASE WHEN m.player_a = ? THEN 'A' ELSE 'B' END,
                       m.result #>> '{rating,winner}',
                       CASE WHEN m.player_a = ? THEN m.result #>> '{rating,deltaA}'
                            ELSE m.result #>> '{rating,deltaB}' END,
                       coalesce(d.code <> '', false), rc.old_rating, rc.new_rating
                FROM duel_match m JOIN problem p ON p.id = m.problem_id
                JOIN users u ON u.id = CASE WHEN m.player_a = ? THEN m.player_b ELSE m.player_a END
                LEFT JOIN duel_draft d ON d.match_id = m.id AND d.user_id = ?
                LEFT JOIN duel_rating_change rc ON rc.contest_id = m.id AND rc.user_id = ?
                WHERE (m.player_a = ? OR m.player_b = ?) AND m.result IS NOT NULL AND m.id < ?
                ORDER BY m.id DESC LIMIT 10
                """, (rs, n) -> new History(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getObject(5, OffsetDateTime.class), rs.getString(6),
                rs.getString(7), showRating ? rs.getInt(8) : null, rs.getBoolean(9),
                showRating ? rs.getObject(10, Integer.class) : null,
                showRating ? rs.getObject(11, Integer.class) : null),
                user, user, user, user, user, user, user, before);
    }

    private Match participant(long user, long id) {
        return jdbc.query("SELECT * FROM duel_match WHERE id = ? AND (player_a = ? OR player_b = ?)",
                this::mapMatch, id, user, user).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("对战不存在"));
    }

    public MatchView review(long user, long id) {
        Match match = participant(user, id);
        if (match.result() == null) throw new IllegalArgumentException("对战尚未结束");
        return view(user, match, settings.isDuelEnabled()).match();
    }

    public record Draft(String language, String code, long revision) {}

    public Draft draft(long user, long id) {
        participant(user, id);
        var saved = jdbc.query("SELECT language, code, revision FROM duel_draft WHERE match_id = ? AND user_id = ?",
                (rs, n) -> new Draft(rs.getString(1), rs.getString(2), rs.getLong(3)), id, user);
        if (!saved.isEmpty()) return saved.getFirst();
        var last = jdbc.queryForList("""
                SELECT r.id FROM duel_submission s JOIN record r ON r.id = s.record_id
                WHERE s.match_id = ? AND r.user_id = ? AND NOT coalesce(r.canceled, false)
                ORDER BY s.submitted_at DESC, r.id DESC LIMIT 1
                """, Long.class, id, user);
        if (!last.isEmpty()) {
            var record = records.getRecord(last.getFirst());
            if (record != null && record.getCode() != null) {
                return new Draft(record.getLanguage(), record.getCode(), 0);
            }
        }
        return new Draft("cpp", "", 0);
    }

    public long saveDraft(long user, long id, Draft draft) {
        participant(user, id);
        if (draft.language() == null || !List.of("cpp", "java", "python").contains(draft.language())
                || draft.code() == null || draft.code().length() > 200_000 || draft.revision() < 0) {
            throw new IllegalArgumentException("草稿语言或长度无效");
        }
        int changed = draft.revision() == 0
                ? jdbc.update("""
                    INSERT INTO duel_draft (match_id, user_id, language, code, revision)
                    VALUES (?, ?, ?, ?, 1) ON CONFLICT DO NOTHING
                    """, id, user, draft.language(), draft.code())
                : jdbc.update("""
                    UPDATE duel_draft SET language = ?, code = ?, revision = revision + 1
                    WHERE match_id = ? AND user_id = ? AND revision = ?
                    """, draft.language(), draft.code(), id, user, draft.revision());
        return changed == 1 ? draft.revision() + 1 : 0;
    }

    @Transactional
    public void leave(long user, UUID ticket) {
        jdbc.execute(SystemSettingService.DUEL_MATCHMAKING_LOCK);
        jdbc.update("""
                DELETE FROM duel_queue q WHERE user_id = ? AND EXISTS (
                    SELECT FROM duel_queue_page p WHERE p.user_id = q.user_id AND p.ticket = ? AND NOT p.paused
                )
                """, user, ticket == null ? LEGACY_PAGE : ticket);
    }

    @Transactional
    public void pause(long user, UUID ticket) {
        jdbc.execute(SystemSettingService.DUEL_MATCHMAKING_LOCK);
        jdbc.update("""
                INSERT INTO duel_queue_page (user_id, ticket, paused)
                SELECT user_id, ?, true FROM duel_queue WHERE user_id = ? FOR UPDATE
                ON CONFLICT (user_id, ticket) DO UPDATE SET paused = true
                """, ticket, user);
    }

    @Transactional
    public State resume(long user, UUID previous, UUID ticket) {
        jdbc.execute(SystemSettingService.DUEL_MATCHMAKING_LOCK);
        jdbc.update("""
                INSERT INTO duel_queue_page (user_id, ticket)
                SELECT user_id, ? FROM duel_queue_page
                WHERE user_id = ? AND ticket = ? AND heartbeat_at > now() - interval '25 seconds'
                ON CONFLICT DO NOTHING
                """, ticket, user, previous);
        jdbc.update("UPDATE duel_queue_page SET paused = true WHERE user_id = ? AND ticket = ?", user, previous);
        return state(user, null, ticket);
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
        var result = DuelRules.settle(player(a, ratingA), player(b, ratingB), match.roundSeconds());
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
        if (best == null) return new Performance(false, 0, 0, match.roundSeconds());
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
                SELECT r.user_id, r.status, d.submitted_at, stats.passed, stats.cases, d.record_id
                FROM duel_submission d JOIN record r ON r.id = d.record_id
                CROSS JOIN LATERAL (
                    SELECT count(*) FILTER (WHERE c.status = 'AC') AS passed, count(*) AS cases
                    FROM record_case c WHERE c.record_id = r.id
                ) stats
                WHERE d.match_id = ? AND NOT coalesce(r.canceled, false)
                ORDER BY d.submitted_at, d.record_id
                """, (rs, n) -> new Attempt(rs.getLong(6), rs.getLong(1), rs.getString(2), rs.getInt(4),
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
        if (match == null) return new State(enabled, false, null);
        boolean sideA = match.a() == user;
        long opponentId = sideA ? match.b() : match.a();
        var opponent = jdbc.queryForObject("SELECT username FROM users WHERE id = ?", String.class, opponentId);
        String antiAiHint = antiAi != null ? antiAi.getHintText(match.problemId()) : null;
        var problem = jdbc.queryForObject("SELECT pid, title, content FROM problem WHERE id = ?",
                (rs, n) -> new Problem(match.problemId(), rs.getString(1), rs.getString(2), rs.getString(3), antiAiHint),
                match.problemId());
        var attempts = attempts(match.id()).stream().filter(a -> a.userId() == user).toList().reversed();
        Outcome outcome = null;
        if (match.result() != null) {
            try {
                outcome = json.readValue(match.result(), Outcome.class);
                if (!ranked(user)) {
                    var result = outcome.rating();
                    outcome = new Outcome(new DuelRules.Result(result.winner(), result.reason(), null, null),
                            outcome.a(), outcome.b());
                }
            } catch (JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
        }
        return new State(enabled, false, new MatchView(match.id(), match.difficulty(), sideA ? "A" : "B",
                opponentId, opponent, (int) Math.round(match.roundSeconds()), match.end(), databaseTime(),
                problem, attempts, outcome));
    }
}
