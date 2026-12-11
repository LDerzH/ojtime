package com.ojtime.web.duel;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.record.dto.RecordDetailVO;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/duels")
public class DuelMatchController {
    private final DuelMatchService duels;

    public DuelMatchController(DuelMatchService duels) {
        this.duels = duels;
    }

    @GetMapping
    public ApiResult<DuelMatchService.State> state(@RequestParam(required = false) Long matchId) {
        return ApiResult.ok(duels.state(AuthUtils.requireUser().id(), matchId));
    }

    @PostMapping("/queue")
    public ApiResult<DuelMatchService.State> join(@RequestParam int difficulty) {
        return ApiResult.ok(duels.join(AuthUtils.requireUser().id(), difficulty));
    }

    @DeleteMapping("/queue")
    public ApiResult<DuelMatchService.State> leave() {
        long user = AuthUtils.requireUser().id();
        duels.leave(user);
        return ApiResult.ok(duels.state(user, null));
    }

    @PostMapping("/{id}/submissions")
    public ApiResult<RecordDetailVO> submit(@PathVariable long id, @RequestBody DuelMatchService.Code code) {
        return ApiResult.ok(duels.submit(AuthUtils.requireUser().id(), id, code));
    }
}
