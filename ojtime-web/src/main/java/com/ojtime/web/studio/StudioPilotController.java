package com.ojtime.web.studio;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/studio/{pid}")
public class StudioPilotController {
    private static final int TICKET_SECONDS = 120;
    private static final int MAX_BODY = 512 * 1024;
    private static final Set<String> ACTIONS = Set.of("next", "step", "finish", "continue", "pause", "stop");
    private static final String SESSIONS = "/api/v1/debug/sessions";
    private final JdbcTemplate jdbc;
    private final boolean enabled;
    private final long userId;
    private final String problemPid;
    private final URI origin;
    private final String serviceToken;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
    private Ticket ticket;

    public StudioPilotController(JdbcTemplate jdbc,
                                 @Value("${ojtime.studio.pilot-enabled:false}") boolean enabled,
                                 @Value("${ojtime.studio.pilot-user-id:0}") long userId,
                                 @Value("${ojtime.studio.pilot-problem-pid:}") String problemPid,
                                 @Value("${ojtime.studio.api-origin:}") String endpoint,
                                 @Value("${ojtime.studio.service-token:}") String serviceToken) {
        this.jdbc = jdbc;
        this.enabled = enabled;
        this.userId = userId;
        this.problemPid = problemPid;
        this.serviceToken = serviceToken;
        this.origin = enabled ? URI.create(endpoint) : null;
        if (enabled && (userId <= 0 || !problemPid.matches("[A-Za-z0-9_-]{1,16}")
                || !serviceToken.matches("[A-Za-z0-9_-]{32,160}") || !validOrigin(origin))) {
            throw new IllegalArgumentException("Studio pilot configuration is incomplete or invalid");
        }
    }

    private static boolean validOrigin(URI uri) {
        return uri.getHost() != null && uri.getRawUserInfo() == null && uri.getRawQuery() == null
                && uri.getRawFragment() == null && Set.of("", "/").contains(uri.getRawPath())
                && ("https".equals(uri.getScheme())
                    || ("http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost())));
    }

    @GetMapping("/availability")
    public ResponseEntity<Availability> availability(@PathVariable String pid,
                                                      @RequestParam(required = false) Long contestId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Availability(allowed(pid, contestId)));
    }

    @PostMapping("/ticket")
    public ResponseEntity<Ticket> issue(@PathVariable String pid) {
        requireAccess(pid);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(issueTicket());
    }

    @PostMapping(value = "/sessions", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> create(@PathVariable String pid, @RequestHeader("X-Studio-Ticket") String token,
                                         HttpServletRequest request) throws IOException {
        authorize(pid, token);
        return relay(SESSIONS, readBody(request));
    }

    @GetMapping("/sessions/{id}")
    public ResponseEntity<byte[]> session(@PathVariable String pid, @PathVariable UUID id,
                                          @RequestHeader("X-Studio-Ticket") String token) {
        authorize(pid, token);
        return relay(SESSIONS + "/" + id, null);
    }

    @GetMapping("/sessions/{id}/events")
    public ResponseEntity<byte[]> events(@PathVariable String pid, @PathVariable UUID id,
                                         @RequestParam(defaultValue = "0") long after,
                                         @RequestHeader("X-Studio-Ticket") String token) {
        authorize(pid, token);
        return relay(SESSIONS + "/" + id + "/events?after=" + after, null);
    }

    @PostMapping(value = "/sessions/{id}/{action}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> control(@PathVariable String pid, @PathVariable UUID id,
                                          @PathVariable String action, @RequestHeader("X-Studio-Ticket") String token,
                                          HttpServletRequest request) throws IOException {
        authorize(pid, token);
        if (!ACTIONS.contains(action)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return relay(SESSIONS + "/" + id + "/" + action, readBody(request));
    }

    private boolean allowed(String pid, Long contestId) {
        CurrentUser user = AuthUtils.currentUser();
        if (!enabled || user == null || user.id() != userId || !problemPid.equals(pid) || contestId != null) {
            return false;
        }
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM problem p, users u
                    WHERE p.pid = ? AND NOT p.deleted AND p.is_public
                      AND p.type NOT IN ('objective', 'answer')
                      AND u.id = ? AND NOT u.contest_mode
                      AND NOT EXISTS (
                          SELECT 1 FROM contest_problem cp JOIN contest c ON c.id = cp.contest_id
                          WHERE cp.problem_id = p.id AND NOT c.deleted
                            AND (c.kind IS DISTINCT FROM 'homework' OR c.rule = 'OI')
                            AND (c.begin_at IS NULL OR c.begin_at <= now())
                            AND (c.end_at IS NULL OR c.end_at > now())
                      )
                )
                """, Boolean.class, pid, userId));
    }

    private void requireAccess(String pid) {
        AuthUtils.requireUser();
        if (!allowed(pid, null)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private synchronized Ticket issueTicket() {
        Instant now = Instant.now();
        if (ticket == null || !ticket.expiresAt().isAfter(now)) {
            ticket = new Ticket(UUID.randomUUID().toString(), now.plusSeconds(TICKET_SECONDS));
        }
        return ticket;
    }

    private synchronized boolean validTicket(String token) {
        return ticket != null && ticket.expiresAt().isAfter(Instant.now()) && token.length() == 36
                && MessageDigest.isEqual(ticket.token().getBytes(StandardCharsets.UTF_8),
                    token.getBytes(StandardCharsets.UTF_8));
    }

    private void authorize(String pid, String token) {
        requireAccess(pid);
        if (!validTicket(token)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }

    private static byte[] readBody(HttpServletRequest request) throws IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY + 1);
        if (body.length > MAX_BODY) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return body;
    }

    private ResponseEntity<byte[]> relay(String path, byte[] body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(origin.resolve(path))
                .timeout(Duration.ofSeconds(8)).header("Authorization", "Bearer " + serviceToken);
        if (body != null) {
            request.header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        }
        try {
            HttpResponse<byte[]> response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
            int status = response.statusCode();
            if (status >= 200 && status < 500 && status != 401 && status / 100 != 3
                    && response.headers().firstValue("Content-Type").orElse("").startsWith("application/json")) {
                return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                        .contentType(MediaType.APPLICATION_JSON).body(response.body());
            }
        } catch (IOException ignored) {
            // Keep upstream topology and credentials out of client-facing errors.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Studio 调试服务暂不可用");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResult<Void>> handleStudioStatus(ResponseStatusException error) {
        int status = error.getStatusCode().value();
        String message = switch (status) {
            case 403 -> "Studio 凭据已过期或无效，请重试";
            case 404 -> "当前题目或账号没有开通 Studio 调试";
            case 413 -> "Studio 调试请求过大";
            default -> "Studio 调试服务暂不可用";
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(ApiResult.error(status, message));
    }

    public record Availability(boolean enabled) {}
    public record Ticket(String token, Instant expiresAt) {}
}
