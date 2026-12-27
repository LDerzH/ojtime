package com.ojtime.web.contest;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.contest.entity.Contest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 比赛防切屏全屏监控服务：学生上报离屏/退出全屏与返回时长，教师/管理员查询汇总与时间线。
 */
@Service
public class ContestScreenSwitchService {
    private static final Set<String> VALID_EVENTS = Set.of("hidden", "blur", "exit_fullscreen", "paste");
    private static final int MAX_INSERTS_PER_MIN = 60;
    private static final int MAX_DURATION_MS = 86_400_000;

    private final JdbcTemplate jdbc;
    private final ContestValidator contestValidator;
    private final Map<Long, Integer> insertCounts = new HashMap<>();
    private long countMinute;
    private final ConcurrentHashMap<String, HeartbeatEntry> heartbeats = new ConcurrentHashMap<>();
    private static final long ONLINE_WINDOW_SECONDS = 65;

    public ContestScreenSwitchService(JdbcTemplate jdbc, ContestValidator contestValidator) {
        this.jdbc = jdbc;
        this.contestValidator = contestValidator;
    }

    public ReportResult report(Long contestId, ReportRequest req) {
        CurrentUser user = AuthUtils.requireUser();
        Contest contest = contestValidator.requireContest(contestId);
        if (!contestValidator.isVisibleTo(contest, user)) {
            throw new ResourceNotFoundException("比赛不存在: id=" + contestId);
        }
        boolean staff = PermissionService.viewStaff(user, PermKeys.CONTEST_VIEW_STAFF);
        if (!staff && !contestValidator.isEligible(contest, user.id())) {
            throw new AccessDeniedException("非本场比赛参赛选手，无法上报监控事件");
        }
        String eventType = req == null || req.eventType() == null ? "hidden" : req.eventType().trim();
        if (!VALID_EVENTS.contains(eventType)) {
            eventType = "hidden";
        }
        boolean allowPasteReport = "paste".equals(eventType) && Boolean.FALSE.equals(contest.getAllowCopyPaste());
        if (!Boolean.TRUE.equals(contest.getScreenSwitchMonitor()) && !allowPasteReport) {
            throw new IllegalArgumentException("本场比赛未开启防切屏监控");
        }
        String status = ContestSupport.computeStatus(contest);
        if (!"running".equals(status)) {
            throw new IllegalArgumentException("当前比赛不在进行中");
        }
        int limit = contest.getScreenSwitchLimit() == null ? 3 : contest.getScreenSwitchLimit();

        Long logId = req == null ? null : req.logId();
        if (logId != null && logId > 0) {
            // 仅允许闭合一次，且离屏时长由服务端按 now() - left_at 计算，防止客户端篡改
            jdbc.update("""
                    UPDATE contest_screen_switch_log
                    SET returned_at = now(),
                        duration_ms = LEAST(?, GREATEST(0, (EXTRACT(EPOCH FROM (now() - left_at)) * 1000)::int))
                    WHERE id = ? AND contest_id = ? AND user_id = ? AND returned_at IS NULL
                    """, MAX_DURATION_MS, logId, contestId, user.id());
            int total = countUser(contestId, user.id());
            return new ReportResult(logId, total, limit);
        }

        reserveInsert(user.id());
        String pid = req == null || req.problemPid() == null ? null : req.problemPid().trim();
        if (pid != null && (pid.isEmpty() || pid.length() > 16)) {
            pid = pid.isEmpty() ? null : pid.substring(0, 16);
        }

        Long insertedId;
        if ("paste".equals(eventType)) {
            insertedId = jdbc.queryForObject("""
                    INSERT INTO contest_screen_switch_log (contest_id, user_id, problem_pid, event_type, left_at, returned_at, duration_ms)
                    VALUES (?, ?, ?, ?, now(), now(), 0)
                    RETURNING id
                    """, Long.class, contestId, user.id(), pid, eventType);
        } else {
            insertedId = jdbc.queryForObject("""
                    INSERT INTO contest_screen_switch_log (contest_id, user_id, problem_pid, event_type, left_at)
                    VALUES (?, ?, ?, ?, now())
                    RETURNING id
                    """, Long.class, contestId, user.id(), pid, eventType);
        }

        int total = countUser(contestId, user.id());
        return new ReportResult(insertedId, total, limit);
    }

    public void recordHeartbeat(Long contestId, String problemPid) {
        CurrentUser user = AuthUtils.requireUser();
        Contest contest = contestValidator.requireContest(contestId);
        if (!contestValidator.isVisibleTo(contest, user)) {
            throw new ResourceNotFoundException("比赛不存在: id=" + contestId);
        }
        boolean staff = PermissionService.viewStaff(user, PermKeys.CONTEST_VIEW_STAFF);
        if (!staff && !contestValidator.isEligible(contest, user.id())) {
            throw new AccessDeniedException("非本场比赛参赛选手，无法上报心跳");
        }
        String pid = problemPid == null ? null : problemPid.trim();
        if (pid != null && (pid.isEmpty() || pid.length() > 16)) {
            pid = pid.isEmpty() ? null : pid.substring(0, 16);
        }
        Instant now = Instant.now();
        heartbeats.put(contestId + ":" + user.id(), new HeartbeatEntry(contestId, user.id(), pid, now));
        if (heartbeats.size() > 2000) {
            Instant cutoff = now.minus(Duration.ofHours(6));
            heartbeats.entrySet().removeIf(e -> e.getValue().lastSeenAt().isBefore(cutoff));
        }
    }

    public MyStatus myStatus(Long contestId) {
        CurrentUser user = AuthUtils.requireUser();
        Contest contest = contestValidator.requireContest(contestId);
        if (!contestValidator.isVisibleTo(contest, user)) {
            throw new ResourceNotFoundException("比赛不存在: id=" + contestId);
        }
        int limit = contest.getScreenSwitchLimit() == null ? 3 : contest.getScreenSwitchLimit();
        return new MyStatus(countUser(contestId, user.id()), limit);
    }

    public Overview reportOverview(Long contestId, Long filterUserId) {
        CurrentUser cu = AuthUtils.requireUser();
        Contest contest = contestValidator.requireContest(contestId);
        contestValidator.assertCanWrite(contest, cu);
        int limit = contest.getScreenSwitchLimit() == null ? 3 : contest.getScreenSwitchLimit();

        List<UserSummary> summaries = jdbc.query("""
                SELECT l.user_id,
                       u.username,
                       COALESCE(u.realname, '') AS realname,
                       COUNT(*)::int AS switch_count,
                       COUNT(*) FILTER (WHERE l.event_type <> 'paste')::int AS switch_only_count,
                       COUNT(*) FILTER (WHERE l.event_type = 'paste')::int AS paste_count,
                       COALESCE(SUM(COALESCE(l.duration_ms, 0)), 0)::bigint AS total_duration_ms,
                       MAX(l.created_at) AS last_at
                FROM contest_screen_switch_log l
                JOIN users u ON u.id = l.user_id
                WHERE l.contest_id = ?
                GROUP BY l.user_id, u.username, u.realname
                ORDER BY switch_count DESC, last_at DESC
                """, (rs, rowNum) -> {
            int count = rs.getInt("switch_count");
            boolean flagged = limit > 0 && count >= limit;
            return new UserSummary(
                    rs.getLong("user_id"),
                    rs.getString("username"),
                    rs.getString("realname"),
                    count,
                    rs.getInt("switch_only_count"),
                    rs.getInt("paste_count"),
                    rs.getLong("total_duration_ms"),
                    rs.getObject("last_at", OffsetDateTime.class),
                    flagged
            );
        }, contestId);

        int totalEvents = summaries.stream().mapToInt(UserSummary::count).sum();
        int flaggedUsers = (int) summaries.stream().filter(UserSummary::flagged).count();

        List<LogItem> logs;
        if (filterUserId != null) {
            logs = jdbc.query("""
                    SELECT l.id, l.user_id, u.username, COALESCE(u.realname, '') AS realname,
                           l.problem_pid, l.event_type, l.left_at, l.returned_at, l.duration_ms
                    FROM contest_screen_switch_log l
                    JOIN users u ON u.id = l.user_id
                    WHERE l.contest_id = ? AND l.user_id = ?
                    ORDER BY l.created_at DESC
                    LIMIT 500
                    """, (rs, rowNum) -> new LogItem(
                    rs.getLong("id"),
                    rs.getLong("user_id"),
                    rs.getString("username"),
                    rs.getString("realname"),
                    rs.getString("problem_pid"),
                    rs.getString("event_type"),
                    rs.getObject("left_at", OffsetDateTime.class),
                    rs.getObject("returned_at", OffsetDateTime.class),
                    rs.getObject("duration_ms") == null ? null : rs.getInt("duration_ms")
            ), contestId, filterUserId);
        } else {
            logs = jdbc.query("""
                    SELECT l.id, l.user_id, u.username, COALESCE(u.realname, '') AS realname,
                           l.problem_pid, l.event_type, l.left_at, l.returned_at, l.duration_ms
                    FROM contest_screen_switch_log l
                    JOIN users u ON u.id = l.user_id
                    WHERE l.contest_id = ?
                    ORDER BY l.created_at DESC
                    LIMIT 500
                    """, (rs, rowNum) -> new LogItem(
                    rs.getLong("id"),
                    rs.getLong("user_id"),
                    rs.getString("username"),
                    rs.getString("realname"),
                    rs.getString("problem_pid"),
                    rs.getString("event_type"),
                    rs.getObject("left_at", OffsetDateTime.class),
                    rs.getObject("returned_at", OffsetDateTime.class),
                    rs.getObject("duration_ms") == null ? null : rs.getInt("duration_ms")
            ), contestId);
        }

        Instant now = Instant.now();
        List<HeartbeatStatus> hbList = new ArrayList<>();
        for (HeartbeatEntry e : heartbeats.values()) {
            if (e.contestId() != contestId) continue;
            boolean online = Duration.between(e.lastSeenAt(), now).getSeconds() <= ONLINE_WINDOW_SECONDS;
            hbList.add(new HeartbeatStatus(
                    e.userId(),
                    e.activePid(),
                    e.lastSeenAt().atOffset(ZoneOffset.UTC),
                    online
            ));
        }
        return new Overview(limit, totalEvents, flaggedUsers, summaries, logs, hbList);
    }

    private int countUser(Long contestId, Long userId) {
        Integer n = jdbc.queryForObject("""
                SELECT COUNT(*)::int FROM contest_screen_switch_log
                WHERE contest_id = ? AND user_id = ?
                """, Integer.class, contestId, userId);
        return n == null ? 0 : n;
    }

    private synchronized void reserveInsert(long userId) {
        long minute = Instant.now().getEpochSecond() / 60;
        if (minute != countMinute) {
            insertCounts.clear();
            countMinute = minute;
        }
        int cur = insertCounts.getOrDefault(userId, 0);
        if (cur >= MAX_INSERTS_PER_MIN) {
            throw new IllegalArgumentException("切屏上报过于频繁");
        }
        insertCounts.put(userId, cur + 1);
    }

    public record ReportRequest(Long logId, String eventType, String problemPid, Integer durationMs) {}
    public record ReportResult(Long logId, int totalCount, int limit) {}
    public record MyStatus(int totalCount, int limit) {}
    public record UserSummary(long userId, String username, String realname, int count,
                              int switchCount, int pasteCount,
                              long totalDurationMs, OffsetDateTime lastAt, boolean flagged) {}
    public record LogItem(long id, long userId, String username, String realname,
                          String problemPid, String eventType, OffsetDateTime leftAt,
                          OffsetDateTime returnedAt, Integer durationMs) {}
    private record HeartbeatEntry(long contestId, long userId, String activePid, Instant lastSeenAt) {}
    public record HeartbeatStatus(long userId, String activePid, OffsetDateTime lastSeenAt, boolean online) {}
    public record Overview(int limit, int totalEvents, int flaggedUsers,
                           List<UserSummary> summaries, List<LogItem> logs,
                           List<HeartbeatStatus> heartbeats) {}
}
