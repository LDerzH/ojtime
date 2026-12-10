package com.ojtime.web.ai;

import com.ojtime.web.ai.dto.AdminAiConversationPageVO;
import com.ojtime.web.ai.dto.AdminAiSummaryVO;
import com.ojtime.web.ai.dto.AdminAiUserPageVO;
import com.ojtime.web.ai.dto.AiConversationDetailVO;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端 · AI 对话管理接口（阶段163，挂载于 /api/admin/ai）。
 *
 * <p>位于 {@code /api/admin/**} URL 闸门内；具体权限由 service 层
 * {@code require(ai.manage)} 精确判定（管理员专属）。</p>
 */
@RestController
@RequestMapping("/api/admin/ai")
public class AdminAiController {

    private final AdminAiService adminAiService;

    public AdminAiController(AdminAiService adminAiService) {
        this.adminAiService = adminAiService;
    }

    /** GET /api/admin/ai/summary 顶部汇总（总用户/总会话/今日提问）。 */
    @GetMapping("/summary")
    public ApiResult<AdminAiSummaryVO> summary() {
        return ApiResult.ok(adminAiService.summary());
    }

    /** GET /api/admin/ai/users 用过 AI 的用户（关键词 + 分页）。 */
    @GetMapping("/users")
    public ApiResult<AdminAiUserPageVO> users(@RequestParam(required = false) String keyword,
                                              @RequestParam(defaultValue = "1") long page,
                                              @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(adminAiService.users(keyword, page, size));
    }

    /** GET /api/admin/ai/users/{userId}/conversations 某用户会话列表（分页）。 */
    @GetMapping("/users/{userId}/conversations")
    public ApiResult<AdminAiConversationPageVO> userConversations(@PathVariable long userId,
                                                                  @RequestParam(defaultValue = "1") long page,
                                                                  @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(adminAiService.userConversations(userId, page, size));
    }

    /** GET /api/admin/ai/conversations/{id} 某会话全部消息。 */
    @GetMapping("/conversations/{id}")
    public ApiResult<AiConversationDetailVO> conversation(@PathVariable long id) {
        return ApiResult.ok(adminAiService.conversation(id));
    }

    /** DELETE /api/admin/ai/conversations/{id} 软删会话。 */
    @DeleteMapping("/conversations/{id}")
    public ApiResult<Void> deleteConversation(@PathVariable long id) {
        adminAiService.deleteConversation(id);
        return ApiResult.ok(null);
    }
}
