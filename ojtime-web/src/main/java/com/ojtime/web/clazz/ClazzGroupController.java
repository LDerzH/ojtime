package com.ojtime.web.clazz;

import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/clazz")
public class ClazzGroupController {

    public record LeaderRequest(Long userId) {}
    public record MemberRequest(boolean add) {}
    public record NameRequest(String name) {}
    public record AssignRequest(Long groupId, List<Long> userIds) {}

    private final ClazzGroupService groups;

    public ClazzGroupController(ClazzGroupService groups) {
        this.groups = groups;
    }

    @GetMapping("/{clazzId}/groups")
    public ApiResult<ClazzGroupService.Groups> list(@PathVariable Long clazzId) {
        return ApiResult.ok(groups.list(clazzId));
    }

    @PostMapping("/{clazzId}/groups")
    public ApiResult<ClazzGroupService.Groups> create(@PathVariable Long clazzId, @RequestBody NameRequest request) {
        return ApiResult.ok(groups.save(clazzId, null, request.name()));
    }

    @PutMapping("/{clazzId}/groups/{groupId}")
    public ApiResult<ClazzGroupService.Groups> rename(@PathVariable Long clazzId, @PathVariable Long groupId,
                                                      @RequestBody NameRequest request) {
        return ApiResult.ok(groups.save(clazzId, groupId, request.name()));
    }

    @DeleteMapping("/{clazzId}/groups/{groupId}")
    public ApiResult<ClazzGroupService.Groups> delete(@PathVariable Long clazzId, @PathVariable Long groupId) {
        return ApiResult.ok(groups.delete(clazzId, groupId));
    }

    @PutMapping("/{clazzId}/groups/members")
    public ApiResult<ClazzGroupService.Groups> assign(@PathVariable Long clazzId, @RequestBody AssignRequest request) {
        return ApiResult.ok(groups.assign(clazzId, request.groupId(), request.userIds()));
    }

    @PutMapping("/{clazzId}/groups/{groupId}/leader")
    public ApiResult<ClazzGroupService.Groups> leader(@PathVariable Long clazzId, @PathVariable Long groupId,
                                                      @RequestBody LeaderRequest request) {
        return ApiResult.ok(groups.setLeader(clazzId, groupId, request.userId()));
    }

    @GetMapping("/my-led-group-status")
    public ApiResult<Boolean> myLeaderStatus() {
        return ApiResult.ok(groups.leadsAnyGroup());
    }

    @GetMapping("/my-led-groups")
    public ApiResult<List<ClazzGroupService.LedGroup>> myGroups() {
        return ApiResult.ok(groups.myGroups());
    }

    @PutMapping("/{clazzId}/groups/{groupId}/led-members/{userId}")
    public ApiResult<ClazzGroupService.LedGroup> changeMember(@PathVariable Long clazzId, @PathVariable Long groupId,
                                                              @PathVariable Long userId, @RequestBody MemberRequest request) {
        return ApiResult.ok(groups.changeLedGroup(clazzId, groupId, userId, request.add()));
    }
}
