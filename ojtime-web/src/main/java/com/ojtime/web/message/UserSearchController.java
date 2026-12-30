package com.ojtime.web.message;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.message.dto.UserSearchVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户搜索接口（阶段23，供私信选收件人 / 「向老师提问」选人）。
 *
 * <p>需登录（SecurityConfig 未放行 {@code /api/users/**}，落入 anyRequest().authenticated()）。</p>
 */
@RestController
@RequestMapping("/api/users")
public class UserSearchController {

    private final MessageService messageService;

    public UserSearchController(MessageService messageService) {
        this.messageService = messageService;
    }

    /** GET /api/users/search?keyword= 按用户名 / 真实姓名模糊搜索（空关键词返回空）。 */
    @GetMapping("/search")
    public ApiResult<List<UserSearchVO>> search(@RequestParam(required = false) String keyword) {
        return ApiResult.ok(messageService.searchUsers(keyword));
    }

    /** GET /api/users/staff 当前用户可提问的老师或校区负责人（「向老师提问」选人）。 */
    @GetMapping("/staff")
    public ApiResult<List<UserSearchVO>> staff() {
        return ApiResult.ok(messageService.listStaff());
    }
}
