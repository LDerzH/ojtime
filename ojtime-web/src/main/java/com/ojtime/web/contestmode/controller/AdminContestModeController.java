package com.ojtime.web.contestmode.controller;

import com.ojtime.web.contestmode.dto.ContestModeUserVO;
import com.ojtime.web.contestmode.service.ContestModeService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 比赛模式（备赛名单）管理接口（管理员/教师）。
 */
@RestController
@RequestMapping("/api/admin/contest-mode")
public class AdminContestModeController {

    private final ContestModeService contestModeService;

    public AdminContestModeController(ContestModeService contestModeService) {
        this.contestModeService = contestModeService;
    }

    /** 查询备赛名单（分页） */
    @GetMapping("/users")
    public Map<String, Object> list(@RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "50") int size,
                                    @RequestParam(required = false) String keyword) {
        List<ContestModeUserVO> items = contestModeService.list(page, size, keyword);
        return Map.of("items", items, "total", items.size());
    }

    /** 加入备赛名单（按用户 id） */
    @PostMapping("/users/{userId}")
    public ContestModeUserVO add(@PathVariable Long userId) {
        return contestModeService.add(userId);
    }

    /** 移出备赛名单 */
    @DeleteMapping("/users/{userId}")
    public Map<String, Object> remove(@PathVariable Long userId) {
        contestModeService.remove(userId);
        return Map.of("ok", true);
    }

    /** 批量加入备赛名单（按用户名 / 用户 id / 实名列表） */
    @PostMapping("/users/batch-add")
    public Map<String, Object> batchAdd(@RequestBody Map<String, List<String>> body) {
        List<String> usernames = body.get("usernames");
        ContestModeService.BatchAddResult result = contestModeService.addByUsernames(usernames);
        return Map.of("added", result.added(), "duplicates", result.duplicates());
    }
}
