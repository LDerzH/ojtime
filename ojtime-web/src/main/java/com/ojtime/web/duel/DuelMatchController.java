package com.ojtime.web.duel;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.record.dto.RecordDetailVO;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/duels")
public class DuelMatchController {
    private final DuelMatchService duels;

    public DuelMatchController(DuelMatchService duels) {
        this.duels = duels;
    }

    @GetMapping
    public ApiResult<DuelMatchService.State> state(@RequestParam(required = false) Long matchId,
                                                   @RequestParam(required = false) UUID ticket) {
        return ApiResult.ok(duels.state(AuthUtils.requireUser().id(), matchId, ticket));
    }

    @GetMapping("/history")
    public ApiResult<java.util.List<DuelMatchService.History>> history(@RequestParam(required = false) Long before) {
        return ApiResult.ok(duels.history(AuthUtils.requireUser().id(), before == null ? Long.MAX_VALUE : before));
    }

    @GetMapping("/history/{id}")
    public ApiResult<DuelMatchService.MatchView> review(@PathVariable long id) {
        return ApiResult.ok(duels.review(AuthUtils.requireUser().id(), id));
    }

    @GetMapping("/{id}/draft")
    public ApiResult<DuelMatchService.Draft> draft(@PathVariable long id) {
        return ApiResult.ok(duels.draft(AuthUtils.requireUser().id(), id));
    }

    @PutMapping("/{id}/draft")
    public ApiResult<Long> saveDraft(@PathVariable long id, @RequestBody DuelMatchService.Draft draft) {
        return ApiResult.ok(duels.saveDraft(AuthUtils.requireUser().id(), id, draft));
    }

    @PostMapping("/queue")
    public ApiResult<DuelMatchService.State> join(@RequestParam(required = false) UUID ticket) {
        return ApiResult.ok(duels.join(AuthUtils.requireUser().id(), ticket));
    }

    @DeleteMapping("/queue")
    public ApiResult<DuelMatchService.State> leave(@RequestParam(required = false) UUID ticket) {
        long user = AuthUtils.requireUser().id();
        duels.leave(user, ticket);
        return ApiResult.ok(duels.state(user, null, ticket));
    }

    @PostMapping("/queue/pause")
    public ApiResult<Boolean> pause(@RequestParam UUID ticket) {
        duels.pause(AuthUtils.requireUser().id(), ticket);
        return ApiResult.ok(true);
    }

    @PostMapping("/queue/resume")
    public ApiResult<DuelMatchService.State> resume(@RequestParam UUID previous, @RequestParam UUID ticket) {
        return ApiResult.ok(duels.resume(AuthUtils.requireUser().id(), previous, ticket));
    }

    @PostMapping("/{id}/submissions")
    public ApiResult<RecordDetailVO> submit(@PathVariable long id, @RequestBody DuelMatchService.Code code) {
        return ApiResult.ok(duels.submit(AuthUtils.requireUser().id(), id, code));
    }
}
