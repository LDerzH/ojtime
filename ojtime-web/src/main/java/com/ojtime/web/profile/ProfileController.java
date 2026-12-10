package com.ojtime.web.profile;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.profile.dto.UserProfileVO;
import com.ojtime.web.record.dto.RecordPageVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 个人主页接口。
 *
 * <ul>
 *   <li>{@code GET /api/users/{id}/profile} 公开资料 + 统计 + 徽章（需登录）</li>
 *   <li>{@code GET /api/users/{id}/records?page&size} 该用户提交记录（需登录，字段精简）</li>
 * </ul>
 *
 * <p>均不在 SecurityConfig 白名单内，落入 {@code anyRequest().authenticated()}，
 * 未登录返回 401。任意登录用户可查看他人主页。</p>
 */
@RestController
@RequestMapping("/api/users")
public class ProfileController {

    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    /** GET /api/users/{id}/profile */
    @GetMapping("/{id}/profile")
    public ApiResult<UserProfileVO> profile(@PathVariable Long id) {
        return ApiResult.ok(profileService.profile(id));
    }

    /** GET /api/users/{id}/records?page=1&size=20 */
    @GetMapping("/{id}/records")
    public ApiResult<RecordPageVO> records(@PathVariable Long id,
                                           @RequestParam(defaultValue = "1") long page,
                                           @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(profileService.records(id, page, size));
    }
}
