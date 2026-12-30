package com.ojtime.web.studio;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.contest.ContestValidator;
import com.ojtime.web.setting.SystemSettingService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StudioServiceTest {

    private static final String TOKEN = "0123456789abcdef0123456789abcdef0123456789abcdef";
    private HttpServer server;
    private final ClazzFeatureService clazzFeatures = mock(ClazzFeatureService.class);

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private void login(long userId) {
        CurrentUser user = new CurrentUser(userId, "u" + userId, 0, 0, Set.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    private StudioService createService(boolean enabled, String origin, JdbcTemplate jdbc, SystemSettingService settings) {
        when(clazzFeatures.enabledFor(any(CurrentUser.class), eq(ClazzFeatureService.FEATURE_STUDIO_PRACTICE)))
                .thenReturn(true);
        return new StudioService(jdbc, new ObjectMapper(), settings, mock(ContestValidator.class), clazzFeatures,
                enabled, origin, TOKEN, "ojtime-test", "");
    }

    @Test
    void workerStatusChecksEnabledAnd2xxRange() throws IOException {
        SystemSettingService settings = mock(SystemSettingService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        StudioService disabled = createService(false, "", jdbc, settings);
        assertFalse(disabled.workerStatus().infraEnabled());
        assertFalse(disabled.workerStatus().workerReachable());

        AtomicInteger statusCode = new AtomicInteger(200);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/health", ex -> {
            String auth = ex.getRequestHeaders().getFirst("Authorization");
            int code = ("Bearer " + TOKEN).equals(auth) ? statusCode.get() : 401;
            ex.sendResponseHeaders(code, -1);
            ex.close();
        });
        server.start();
        String origin = "http://127.0.0.1:" + server.getAddress().getPort();

        StudioService svc = createService(true, origin, jdbc, settings);
        assertTrue(svc.workerStatus().workerReachable());
        statusCode.set(503);
        assertFalse(svc.workerStatus().workerReachable());
        assertTrue(svc.isValidAction("breakpoints"));
        assertTrue(svc.isValidAction("watches"));
        assertTrue(svc.isValidAction("assign"));
    }

    @Test
    void ticketAndSessionAuthAvoidsRepeatedDbQueriesAndEnforcesScopeAndRateLimit() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SystemSettingService settings = mock(SystemSettingService.class);
        when(settings.isStudioPracticeEnabled()).thenReturn(true);
        when(settings.getStudioRateLimitPerMin()).thenReturn(10);
        when(jdbc.queryForObject(any(String.class), eq(Boolean.class), eq("P1001"), eq(7L))).thenReturn(true);

        StudioService svc = createService(true, "http://127.0.0.1:18048", jdbc, settings);
        login(7L);
        var ticket = svc.issueTicket("P1001", null);
        verify(jdbc, times(1)).queryForObject(any(String.class), eq(Boolean.class), eq("P1001"), eq(7L));

        // authorizeForSessionOp succeeds without another DB query
        svc.authorizeForSessionOp("P1001", null, ticket.token());
        verify(jdbc, times(1)).queryForObject(any(String.class), eq(Boolean.class), eq("P1001"), eq(7L));

        // Wrong pid or contestId -> 403
        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class,
                        () -> svc.authorizeForSessionOp("P1002", null, ticket.token())).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class,
                        () -> svc.authorizeForSessionOp("P1001", 99L, ticket.token())).getStatusCode());

        // Wrong user -> 403
        login(8L);
        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class,
                        () -> svc.authorizeForSessionOp("P1001", null, ticket.token())).getStatusCode());

        // Rate limit -> 429
        login(7L);
        when(settings.getStudioRateLimitPerMin()).thenReturn(2);
        assertEquals(HttpStatus.TOO_MANY_REQUESTS,
                assertThrows(ResponseStatusException.class,
                        () -> svc.authorizeForSessionOp("P1001", null, ticket.token())).getStatusCode());
    }

    @Test
    void classClosureRevokesPracticeAvailabilityAndAnIssuedTicket() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SystemSettingService settings = mock(SystemSettingService.class);
        when(settings.isStudioPracticeEnabled()).thenReturn(true);
        when(settings.getStudioRateLimitPerMin()).thenReturn(10);
        when(jdbc.queryForObject(any(String.class), eq(Boolean.class), eq("P1001"), eq(7L))).thenReturn(true);
        StudioService svc = createService(true, "http://127.0.0.1:18048", jdbc, settings);
        login(7L);
        var ticket = svc.issueTicket("P1001", null);

        when(clazzFeatures.enabledFor(any(CurrentUser.class), eq(ClazzFeatureService.FEATURE_STUDIO_PRACTICE)))
                .thenReturn(false);
        assertFalse(svc.availability("P1001", null).enabled());
        assertThrows(ResponseStatusException.class, () -> svc.issueTicket("P1001", null));
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> svc.authorizeForSessionOp("P1001", null, ticket.token())).getStatusCode());
    }

    @Test
    void relayReSignsSessionIdAndMapsUpstreamErrorsTo503() throws IOException {
        ObjectMapper om = new ObjectMapper();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SystemSettingService settings = mock(SystemSettingService.class);
        when(settings.getStudioMaxRelayConcurrent()).thenReturn(4);

        String workerUuid = UUID.randomUUID().toString();
        AtomicInteger respStatus = new AtomicInteger(200);
        AtomicReference<String> lastOp = new AtomicReference<>();
        AtomicReference<String> lastId = new AtomicReference<>();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/dispatch", ex -> {
            var reqJson = om.readTree(ex.getRequestBody());
            lastOp.set(reqJson.path("operation").asText());
            lastId.set(reqJson.has("id") ? reqJson.get("id").asText() : null);
            byte[] body = om.writeValueAsBytes(om.createObjectNode()
                    .put("id", workerUuid).put("status", "starting").put("lastSequence", 1));
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(respStatus.get(), body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        String origin = "http://127.0.0.1:" + server.getAddress().getPort();

        StudioService svc = createService(true, origin, jdbc, settings);
        var created = svc.relay(7L, "P1001", 0L, "create", null, om.createObjectNode());
        assertEquals(202, created.getStatusCode().value());
        String grant = created.getBody().path("id").asText();
        assertNotEquals(workerUuid, grant);
        assertEquals("create", lastOp.get());

        var events = svc.relay(7L, "P1001", 0L, "events", grant, om.createObjectNode().put("after", 0));
        assertEquals(200, events.getStatusCode().value());
        assertEquals(grant, events.getBody().path("id").asText());
        assertEquals(workerUuid, lastId.get());

        respStatus.set(500);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
                assertThrows(ResponseStatusException.class,
                        () -> svc.relay(7L, "P1001", 0L, "events", grant, om.createObjectNode())).getStatusCode());
    }
}
