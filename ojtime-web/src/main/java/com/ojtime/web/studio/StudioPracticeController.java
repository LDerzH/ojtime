package com.ojtime.web.studio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.contest.ContestValidator;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.setting.SystemSettingService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
@RequestMapping("/api/studio/{pid}")
public class StudioPracticeController {
    private static final int MAX_BODY = 500 * 1024;
    private static final Duration TICKET_TTL = Duration.ofMinutes(2);
    private static final Duration SESSION_TTL = Duration.ofMinutes(14);
    private static final Set<String> ACTIONS = Set.of("next", "step", "finish", "continue", "pause", "stop");
    private static final String ISSUER = "ojtime-studio";
    private final AtomicInteger activeRelays = new AtomicInteger(0);
    private final Map<Long, Integer> requests = new HashMap<>();
    private long requestMinute;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final SystemSettingService settingService;
    private final ContestValidator contestValidator;
    private final boolean enabled;
    private final URI workerOriginUri;
    private final URI worker;
    private final String workerToken;
    private final String workerNamespace;
    private final SecretKey ticketKey = Jwts.SIG.HS256.key().build();
    private final JwtParser tickets = Jwts.parser().verifyWith(ticketKey).requireIssuer(ISSUER).build();
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(1)).followRedirects(HttpClient.Redirect.NEVER).build();

    public StudioPracticeController(JdbcTemplate jdbc, ObjectMapper json,
            SystemSettingService settingService,
            ContestValidator contestValidator,
            @Value("${ojtime.studio.practice-enabled:false}") boolean enabled,
            @Value("${ojtime.studio.worker-origin:}") String workerOrigin,
            @Value("${ojtime.studio.worker-token:}") String workerToken,
            @Value("${ojtime.studio.worker-namespace:ojtime-practice}") String workerNamespace) {
        this.jdbc = jdbc;
        this.json = json;
        this.settingService = settingService;
        this.contestValidator = contestValidator;
        this.enabled = enabled;
        this.workerToken = workerToken;
        this.workerNamespace = workerNamespace;
        URI origin = enabled ? URI.create(workerOrigin) : null;
        if (enabled && (!validOrigin(origin) || !workerToken.matches("[A-Za-z0-9_-]{32,160}")
                || !workerNamespace.matches("[A-Za-z0-9_.-]{1,40}"))) {
            throw new IllegalArgumentException("Studio practice configuration is incomplete or invalid");
        }
        this.workerOriginUri = origin;
        this.worker = enabled ? origin.resolve("/internal/v1/dispatch") : null;
    }

    private static boolean validOrigin(URI uri) {
        return uri.getHost() != null && uri.getRawUserInfo() == null && uri.getRawQuery() == null
                && uri.getRawFragment() == null && Set.of("", "/").contains(uri.getRawPath())
                && ("https".equals(uri.getScheme())
                    || ("http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost())));
    }

    public Status workerStatus() {
        boolean reachable = false;
        if (enabled && workerOriginUri != null) {
            try {
                HttpRequest probe = HttpRequest.newBuilder(workerOriginUri.resolve("/health"))
                        .timeout(Duration.ofSeconds(1))
                        .GET()
                        .build();
                HttpResponse<Void> resp = http.send(probe, HttpResponse.BodyHandlers.discarding());
                reachable = resp.statusCode() > 0;
            } catch (IOException ignored) {
                reachable = false;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        return new Status(enabled, reachable, activeRelays.get());
    }

    @GetMapping("/availability")
    public ResponseEntity<Availability> availability(@PathVariable String pid,
            @RequestParam(required = false) Long contestId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Availability(allowed(AuthUtils.currentUser(), pid, contestId)));
    }

    @PostMapping("/ticket")
    public ResponseEntity<Ticket> issue(@PathVariable String pid,
            @RequestParam(required = false) Long contestId) {
        CurrentUser user = requireAccess(pid, contestId);
        reserveRequest(user.id());
        Instant expires = Instant.now().plus(TICKET_TTL);
        long cid = contextId(contestId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Ticket(sign(user.id(), pid, cid, "access", null, expires), expires));
    }

    @PostMapping(value = "/sessions", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JsonNode> create(@PathVariable String pid,
            @RequestParam(required = false) Long contestId, @RequestHeader("X-Studio-Ticket") String ticket,
            HttpServletRequest request) throws IOException {
        CurrentUser user = authorize(pid, contestId, ticket);
        JsonNode params = readBody(request);
        return relay(user.id(), pid, contextId(contestId), "create", null, params);
    }

    @GetMapping("/sessions/{id}")
    public ResponseEntity<JsonNode> session(@PathVariable String pid, @PathVariable String id,
            @RequestParam(required = false) Long contestId, @RequestHeader("X-Studio-Ticket") String ticket) {
        CurrentUser user = authorize(pid, contestId, ticket);
        return relay(user.id(), pid, contextId(contestId), "get", id, json.createObjectNode());
    }

    @GetMapping("/sessions/{id}/events")
    public ResponseEntity<JsonNode> events(@PathVariable String pid, @PathVariable String id,
            @RequestParam(required = false) Long contestId, @RequestParam(defaultValue = "0") int after,
            @RequestHeader("X-Studio-Ticket") String ticket) {
        CurrentUser user = authorize(pid, contestId, ticket);
        return relay(user.id(), pid, contextId(contestId), "events", id,
                json.createObjectNode().put("after", after));
    }

    @PostMapping(value = "/sessions/{id}/{action}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JsonNode> control(@PathVariable String pid, @PathVariable String id,
            @PathVariable String action, @RequestParam(required = false) Long contestId,
            @RequestHeader("X-Studio-Ticket") String ticket, HttpServletRequest request) throws IOException {
        CurrentUser user = authorize(pid, contestId, ticket);
        if (!ACTIONS.contains(action)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return relay(user.id(), pid, contextId(contestId), action, id, readBody(request));
    }

    private static long contextId(Long contestId) {
        return contestId == null ? 0L : contestId;
    }

    private boolean allowed(CurrentUser user, String pid, Long contestId) {
        if (!enabled || user == null || pid.length() > 16) return false;
        if (contestId != null) {
            if (contestId <= 0 || !settingService.isStudioContestEnabled()) return false;
            Contest contest;
            try {
                contest = contestValidator.requireContest(contestId);
            } catch (ResourceNotFoundException ex) {
                return false;
            }
            if (!contestValidator.isVisibleTo(contest, user)) return false;
            boolean allowContestMode = settingService.isStudioAllowContestMode();
            return Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM contest c
                        JOIN contest_problem cp ON cp.contest_id = c.id
                        JOIN problem p ON p.id = cp.problem_id
                        JOIN users u ON u.id = ?
                        WHERE c.id = ? AND NOT c.deleted AND c.studio_enabled
                          AND (c.begin_at IS NULL OR c.begin_at <= now())
                          AND p.pid = ? AND NOT p.deleted
                          AND p.type NOT IN ('objective', 'answer')
                          AND (NOT u.contest_mode OR ?)
                    )
                    """, Boolean.class, user.id(), contestId, pid, allowContestMode));
        }
        if (!settingService.isStudioPracticeEnabled()) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM problem p, users u
                    WHERE p.pid = ? AND NOT p.deleted AND p.is_public
                      AND p.type NOT IN ('objective', 'answer')
                      AND u.id = ? AND NOT u.contest_mode
                      AND NOT EXISTS (
                          SELECT 1 FROM contest_problem cp JOIN contest c ON c.id = cp.contest_id
                          WHERE cp.problem_id = p.id AND NOT c.deleted
                            AND (c.begin_at IS NULL OR c.begin_at <= now())
                            AND (c.end_at IS NULL OR c.end_at > now())
                            AND (
                                c.kind IS DISTINCT FROM 'homework' OR c.rule = 'OI'
                                OR c.journey_student_id = u.id
                                OR EXISTS (SELECT 1 FROM contest_participant part
                                           WHERE part.contest_id = c.id AND part.user_id = u.id)
                                OR EXISTS (
                                    SELECT 1 FROM clazz_member cm JOIN clazz cl ON cl.id = cm.clazz_id
                                    WHERE cm.user_id = u.id AND NOT cl.deleted
                                      AND (cm.clazz_id = c.clazz_id OR EXISTS (
                                          SELECT 1 FROM contest_clazz cc
                                          WHERE cc.contest_id = c.id AND cc.clazz_id = cm.clazz_id
                                      ))
                                )
                            )
                      )
                )
                """, Boolean.class, pid, user.id()));
    }

    private CurrentUser requireAccess(String pid, Long contestId) {
        CurrentUser user = AuthUtils.requireUser();
        if (!allowed(user, pid, contestId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return user;
    }

    private CurrentUser authorize(String pid, Long contestId, String ticket) {
        CurrentUser user = AuthUtils.requireUser();
        verify(ticket, user.id(), pid, contextId(contestId), "access", HttpStatus.FORBIDDEN);
        requireAccess(pid, contestId);
        reserveRequest(user.id());
        return user;
    }

    private String sign(long userId, String pid, long cid, String scope, String sessionId, Instant expires) {
        return Jwts.builder().issuer(ISSUER).subject(Long.toString(userId))
                .claim("pid", pid).claim("cid", cid)
                .claim("scope", scope).claim("sid", sessionId).expiration(Date.from(expires))
                .signWith(ticketKey).compact();
    }

    private Claims verify(String token, long userId, String pid, long cid, String scope, HttpStatus denied) {
        if (token.length() <= 1024) {
            try {
                Claims claims = tickets.parseSignedClaims(token).getPayload();
                Long tokenCid = claims.get("cid", Long.class);
                if (Long.toString(userId).equals(claims.getSubject())
                        && pid.equals(claims.get("pid", String.class))
                        && tokenCid != null && tokenCid == cid
                        && scope.equals(claims.get("scope", String.class))) {
                    return claims;
                }
            } catch (JwtException | IllegalArgumentException ignored) {
                // Expired and malformed credentials use the same response.
            }
        }
        throw new ResponseStatusException(denied);
    }

    private String sessionId(long userId, String pid, long cid, String grant) {
        return verify(grant, userId, pid, cid, "session", HttpStatus.NOT_FOUND).get("sid", String.class);
    }

    private synchronized void reserveRequest(long userId) {
        long minute = Instant.now().getEpochSecond() / 60;
        if (minute != requestMinute) {
            requests.clear();
            requestMinute = minute;
        }
        int limit = settingService.getStudioRateLimitPerMin();
        if (requests.getOrDefault(userId, 0) >= limit || (requests.size() >= 4096 && !requests.containsKey(userId))) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        requests.merge(userId, 1, Integer::sum);
    }

    private boolean tryAcquireRelay() {
        int max = settingService.getStudioMaxRelayConcurrent();
        while (true) {
            int cur = activeRelays.get();
            if (cur >= max) return false;
            if (activeRelays.compareAndSet(cur, cur + 1)) return true;
        }
    }

    private JsonNode readBody(HttpServletRequest request) throws IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY + 1);
        if (body.length > MAX_BODY) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        try {
            JsonNode params = json.readTree(body);
            if (params != null && params.isObject()) return params;
        } catch (IOException ignored) {
            // The worker only receives a parsed JSON object.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    private ResponseEntity<JsonNode> relay(long userId, String pid, long cid, String operation, String grant, JsonNode params) {
        String id = grant == null ? null : sessionId(userId, pid, cid, grant);
        if (!tryAcquireRelay()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        try {
            String owner = json.createArrayNode().add(workerNamespace).add(Long.toString(userId)).toString();
            ObjectNode payload = json.createObjectNode().put("owner", owner).put("operation", operation);
            if (id != null) payload.put("id", id);
            payload.set("params", params);
            HttpRequest request = HttpRequest.newBuilder(worker).timeout(Duration.ofSeconds(3))
                    .header("Authorization", "Bearer " + workerToken)
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(payload))).build();
            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            int status = response.statusCode();
            if (status >= 200 && status < 500 && status != 401 && status / 100 != 3
                    && response.headers().firstValue("Content-Type").orElse("").startsWith("application/json")) {
                JsonNode body = json.readTree(response.body());
                if (status / 100 == 2 && body instanceof ObjectNode session && session.hasNonNull("id")) {
                    if ("create".equals(operation)) {
                        String workerId = UUID.fromString(session.path("id").asText()).toString();
                        session.put("id", sign(userId, pid, cid, "session", workerId, Instant.now().plus(SESSION_TTL)));
                        status = 202;
                    } else {
                        session.put("id", grant);
                    }
                }
                return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
            }
        } catch (IOException | IllegalArgumentException ignored) {
            // Upstream topology and credentials stay on the backend.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            activeRelays.decrementAndGet();
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResult<Void>> handleStudioStatus(ResponseStatusException error) {
        int status = error.getStatusCode().value();
        String message = switch (status) {
            case 400 -> "Studio 调试请求格式有误";
            case 403 -> "Studio 凭据已过期或无效，请重试";
            case 404 -> "当前题目或会话不可用";
            case 413 -> "Studio 调试请求过大";
            case 429 -> "Studio 调试繁忙，请稍后再试";
            default -> "Studio 调试服务暂不可用";
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(ApiResult.error(status, message));
    }

    public record Availability(boolean enabled) {}
    public record Ticket(String token, Instant expiresAt) {}
    public record Status(boolean infraEnabled, boolean workerReachable, int activeRelays) {}
}
