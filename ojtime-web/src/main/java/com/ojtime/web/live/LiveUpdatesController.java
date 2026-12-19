package com.ojtime.web.live;

import com.ojtime.web.auth.AuthUtils;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class LiveUpdatesController {
    private final LiveUpdates live;

    public LiveUpdatesController(LiveUpdates live) {
        this.live = live;
    }

    @GetMapping(path = "/api/live/updates", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter updates(HttpServletResponse response) {
        long userId = AuthUtils.requireUser().id();
        response.setHeader("Cache-Control", "private, no-store, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        return live.open(userId);
    }
}
