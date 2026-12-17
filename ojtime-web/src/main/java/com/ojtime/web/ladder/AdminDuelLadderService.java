package com.ojtime.web.ladder;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.duel.DuelRules;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class AdminDuelLadderService {
    private static final int PAGE_SIZE = 30;

    private final JdbcTemplate jdbc;

    public AdminDuelLadderService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Page<T>(List<T> items, long total, int size) {}
    public record PlayerPage(Page<Player> page, int placementMatches, int initialRating) {}
    public record Player(long id, String username, Integer rating, int matches, OffsetDateTime updatedAt) {}
    public record Participant(long id, String username, Integer oldRating, Integer newRating, Integer delta) {}
    public record Battle(long id, long problemId, String pid, String title, OffsetDateTime startedAt,
                         OffsetDateTime settledAt, String winner, String reason, Participant a, Participant b) {}

    public PlayerPage players(String search, String placement, int page) {
        requireAccess();
        String filter = switch (placement) {
            case "all" -> "";
            case "ranked" -> " AND r.contests_count >= ?";
            case "placement" -> " AND r.contests_count BETWEEN 1 AND ? - 1";
            case "unplayed" -> " AND coalesce(r.contests_count, 0) = 0";
            default -> throw new IllegalArgumentException("无效的定级筛选");
        };
        var args = new ArrayList<Object>();
        String keyword = search.strip();
        args.add(keyword);
        args.add(keyword);
        if (placement.equals("ranked") || placement.equals("placement")) {
            args.add(DuelRules.PLACEMENT_MATCHES);
        }
        String from = """
                FROM users u LEFT JOIN duel_user_rating r ON r.user_id = u.id
                WHERE (strpos(lower(u.username), lower(?)) > 0 OR u.id::text = ?)
                """ + filter + "\n";
        long total = count(from, args);
        args.add(PAGE_SIZE);
        args.add(offset(page));
        List<Player> rows = jdbc.query("""
                SELECT u.id, u.username, r.rating, coalesce(r.contests_count, 0), r.updated_at
                """ + from + """
                ORDER BY r.rating DESC NULLS LAST, r.contests_count DESC NULLS LAST, u.id
                LIMIT ? OFFSET ?
                """, (rs, n) -> new Player(rs.getLong(1), rs.getString(2), rs.getObject(3, Integer.class),
                rs.getInt(4), rs.getObject(5, OffsetDateTime.class)), args.toArray());
        return new PlayerPage(new Page<>(rows, total, PAGE_SIZE),
                DuelRules.PLACEMENT_MATCHES, DuelRules.INITIAL_RATING);
    }

    public Page<Battle> matches(Long userId, int page) {
        requireAccess();
        var args = new ArrayList<Object>();
        String filter = "";
        if (userId != null) {
            filter = " WHERE (m.player_a = ? OR m.player_b = ?) ";
            args.add(userId);
            args.add(userId);
        }
        long total = count("FROM duel_match m" + filter, args);
        args.add(PAGE_SIZE);
        args.add(offset(page));
        List<Battle> rows = jdbc.query("""
                SELECT m.id, p.id problem_id, p.pid, p.title, m.started_at, m.settled_at,
                       m.result #>> '{rating,winner}' winner, m.result #>> '{rating,reason}' reason,
                       a.id a_id, a.username a_username, ra.old_rating a_old, ra.new_rating a_new,
                       coalesce(ra.delta, (m.result #>> '{rating,deltaA}')::int) a_delta,
                       b.id b_id, b.username b_username, rb.old_rating b_old, rb.new_rating b_new,
                       coalesce(rb.delta, (m.result #>> '{rating,deltaB}')::int) b_delta
                FROM duel_match m
                JOIN problem p ON p.id = m.problem_id
                JOIN users a ON a.id = m.player_a
                JOIN users b ON b.id = m.player_b
                LEFT JOIN duel_rating_change ra ON ra.contest_id = m.id AND ra.user_id = m.player_a
                LEFT JOIN duel_rating_change rb ON rb.contest_id = m.id AND rb.user_id = m.player_b
                """ + filter + "ORDER BY m.id DESC LIMIT ? OFFSET ?", (rs, n) -> new Battle(rs.getLong("id"),
                rs.getLong("problem_id"), rs.getString("pid"), rs.getString("title"),
                rs.getObject("started_at", OffsetDateTime.class), rs.getObject("settled_at", OffsetDateTime.class),
                rs.getString("winner"), rs.getString("reason"), participant(rs, "a"), participant(rs, "b")),
                args.toArray());
        return new Page<>(rows, total, PAGE_SIZE);
    }

    private static Participant participant(ResultSet rs, String side) throws SQLException {
        return new Participant(rs.getLong(side + "_id"), rs.getString(side + "_username"),
                rs.getObject(side + "_old", Integer.class), rs.getObject(side + "_new", Integer.class),
                rs.getObject(side + "_delta", Integer.class));
    }

    private long count(String from, List<Object> args) {
        return jdbc.queryForObject("SELECT count(*) " + from, Long.class, args.toArray());
    }

    private static long offset(int page) {
        return (Math.max(1L, page) - 1L) * PAGE_SIZE;
    }

    private static void requireAccess() {
        PermissionService.require(PermKeys.LADDER_MANAGE, "无权查看全站对战及天梯积分");
    }
}
