package com.ojtime.web.badge;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.badge.dto.BadgeVO;
import com.ojtime.web.badge.dto.DisplayedRequest;
import com.ojtime.web.badge.dto.UserDisplayedBadgesVO;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 徽章接口（阶段20/21）。
 *
 * <ul>
 *   <li>{@code GET /api/badges} 全部定义 + 当前用户是否获得/佩戴（未登录均为 false）</li>
 *   <li>{@code GET /api/users/{id}/badges} 某用户已获徽章（含佩戴标记）</li>
 *   <li>{@code GET /api/badges/displayed?userIds=1,2} 批量取多个用户佩戴中的徽章（名字旁展示）</li>
 *   <li>{@code PUT /api/badges/displayed} 设置当前用户佩戴的徽章（登录，最多 3 枚）</li>
 * </ul>
 *
 * <p>GET 均公开只读（SecurityConfig permitAll）；PUT 需登录。</p>
 */
@RestController
@RequestMapping("/api")
public class BadgeController {

    private final BadgeService badgeService;

    public BadgeController(BadgeService badgeService) {
        this.badgeService = badgeService;
    }

    /** GET /api/badges 全部徽章定义 + 自己是否获得/佩戴（未登录全 false）。 */
    @GetMapping("/badges")
    public ApiResult<List<BadgeVO>> list() {
        CurrentUser cu = AuthUtils.currentUser();
        return ApiResult.ok(badgeService.listDefinitions(cu == null ? null : cu.id()));
    }

    /** GET /api/badges/displayed?userIds=1,2,3 批量取佩戴中的徽章（公开）。 */
    @GetMapping("/badges/displayed")
    public ApiResult<List<UserDisplayedBadgesVO>> displayed(@RequestParam(required = false) String userIds) {
        List<Long> ids = new ArrayList<>();
        if (userIds != null && !userIds.isBlank()) {
            for (String s : userIds.split(",")) {
                String t = s.trim();
                if (t.isEmpty()) {
                    continue;
                }
                try {
                    ids.add(Long.parseLong(t));
                } catch (NumberFormatException ignore) {
                    // 忽略非法 id
                }
            }
        }
        return ApiResult.ok(badgeService.displayedByUsers(ids));
    }

    /** PUT /api/badges/displayed 设置自己佩戴的徽章（登录，最多 3 枚）。 */
    @PutMapping("/badges/displayed")
    public ApiResult<List<BadgeVO>> setDisplayed(@RequestBody(required = false) DisplayedRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(badgeService.setDisplayed(cu.id(), req == null ? null : req.getKeys()));
    }

    /** GET /api/users/{id}/badges 该用户获得的徽章（公开，含佩戴标记）。 */
    @GetMapping("/users/{id}/badges")
    public ApiResult<List<BadgeVO>> userBadges(@PathVariable Long id) {
        return ApiResult.ok(badgeService.listUserBadges(id));
    }
}
