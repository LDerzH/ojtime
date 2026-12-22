package com.ojtime.web.moderation;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.message.mute.MuteService;
import com.ojtime.web.message.mute.dto.MuteRowVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class ModerationHistoryController {
    private final AccountReviewHistory history;
    private final MuteService muteService;

    public ModerationHistoryController(AccountReviewHistory history, MuteService muteService) {
        this.history = history;
        this.muteService = muteService;
    }

    @GetMapping("/api/auth/moderation/mutes")
    public ApiResult<List<MuteRowVO>> myMutes() {
        return ApiResult.ok(muteService.myHistory());
    }

    @GetMapping("/api/auth/moderation/reviews/{kind}")
    public ApiResult<List<AccountReviewHistory.Entry>> myReviews(@PathVariable String kind,
            @RequestParam(defaultValue = "0") long before) {
        return ApiResult.ok(history.list(requireKind(kind), AuthUtils.requireUser().id(), 0, before));
    }

    @GetMapping("/api/admin/moderation/reviews/{kind}")
    public ApiResult<List<AccountReviewHistory.Entry>> reviews(@PathVariable String kind,
            @RequestParam(defaultValue = "0") long userId, @RequestParam(defaultValue = "0") long subjectId,
            @RequestParam(defaultValue = "0") long before) {
        switch (requireKind(kind)) {
            case "realname" -> PermissionService.require(PermKeys.REALNAME_REVIEW, "无权限查看实名审核记录");
            case "reply", "pm" -> PermissionService.require(PermKeys.DISCUSS_MODERATE, "无权限查看内容复审记录");
            case "avatar" -> PermissionService.require(PermKeys.USER_VIEW, "无权限查看头像审核记录");
        }
        return ApiResult.ok(history.list(kind, userId, subjectId, before));
    }

    private String requireKind(String kind) {
        if (!List.of("realname", "avatar", "reply", "pm").contains(kind)) {
            throw new IllegalArgumentException("未知审核类型");
        }
        return kind;
    }
}
