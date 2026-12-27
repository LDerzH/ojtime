package com.ojtime.web.studio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

@RestController
@RequestMapping("/api/studio/{pid}")
public class StudioPracticeController {
    private static final int MAX_BODY = 500 * 1024;

    private final StudioService studioService;
    private final ObjectMapper json;

    public StudioPracticeController(StudioService studioService, ObjectMapper json) {
        this.studioService = studioService;
        this.json = json;
    }

    @GetMapping("/availability")
    public ResponseEntity<StudioService.Availability> availability(@PathVariable String pid,
            @RequestParam(required = false) Long contestId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(studioService.availability(pid, contestId));
    }

    @PostMapping("/ticket")
    public ResponseEntity<StudioService.Ticket> issue(@PathVariable String pid,
            @RequestParam(required = false) Long contestId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(studioService.issueTicket(pid, contestId));
    }

    @PostMapping(value = "/sessions", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JsonNode> create(@PathVariable String pid,
            @RequestParam(required = false) Long contestId, @RequestHeader("X-Studio-Ticket") String ticket,
            HttpServletRequest request) throws IOException {
        CurrentUser user = studioService.authorizeForCreate(pid, contestId, ticket);
        JsonNode params = readBody(request);
        return studioService.relay(user.id(), pid, StudioService.contextId(contestId), "create", null, params);
    }

    @GetMapping("/sessions/{id}")
    public ResponseEntity<JsonNode> session(@PathVariable String pid, @PathVariable String id,
            @RequestParam(required = false) Long contestId, @RequestHeader("X-Studio-Ticket") String ticket) {
        CurrentUser user = studioService.authorizeForSessionOp(pid, contestId, ticket);
        return studioService.relay(user.id(), pid, StudioService.contextId(contestId), "get", id, json.createObjectNode());
    }

    @GetMapping("/sessions/{id}/events")
    public ResponseEntity<JsonNode> events(@PathVariable String pid, @PathVariable String id,
            @RequestParam(required = false) Long contestId, @RequestParam(defaultValue = "0") int after,
            @RequestHeader("X-Studio-Ticket") String ticket) {
        CurrentUser user = studioService.authorizeForSessionOp(pid, contestId, ticket);
        return studioService.relay(user.id(), pid, StudioService.contextId(contestId), "events", id,
                json.createObjectNode().put("after", after));
    }

    @PostMapping(value = "/sessions/{id}/{action}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JsonNode> control(@PathVariable String pid, @PathVariable String id,
            @PathVariable String action, @RequestParam(required = false) Long contestId,
            @RequestHeader("X-Studio-Ticket") String ticket, HttpServletRequest request) throws IOException {
        CurrentUser user = studioService.authorizeForSessionOp(pid, contestId, ticket);
        if (!studioService.isValidAction(action)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return studioService.relay(user.id(), pid, StudioService.contextId(contestId), action, id, readBody(request));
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
}
