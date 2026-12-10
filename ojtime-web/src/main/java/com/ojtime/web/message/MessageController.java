package com.ojtime.web.message;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.message.dto.ConversationDetailVO;
import com.ojtime.web.message.dto.ConversationMessagePageVO;
import com.ojtime.web.message.dto.ConversationVO;
import com.ojtime.web.message.dto.CreateGroupRequest;
import com.ojtime.web.message.dto.GroupMemberRequest;
import com.ojtime.web.message.dto.MessagePageVO;
import com.ojtime.web.message.dto.MessageVO;
import com.ojtime.web.message.dto.SendMessageRequest;
import com.ojtime.web.message.dto.ThreadVO;
import com.ojtime.web.message.dto.UnreadCountVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 私信 / 答疑接口（阶段23 + 群聊能力）。
 *
 * <p>全部需登录（不在 SecurityConfig 白名单内）。发送走权限点 {@code message.send}
 * （在 service 层校验）；读接口仅要求登录。会话成员校验在 service 层保证，
 * 非成员访问返回 404，不泄露会话存在性。建群 / 拉人 / 踢人为站长硬身份判定（id=2 + is_owner），
 * 不走角色权限点。</p>
 */
@RestController
@RequestMapping("/api/messages")
public class MessageController {

    private final MessageService messageService;
    private final PmConversationService conversationService;

    public MessageController(MessageService messageService,
                             PmConversationService conversationService) {
        this.messageService = messageService;
        this.conversationService = conversationService;
    }

    /** GET /api/messages/threads 我的旧版一对一会话列表（保留兼容）。 */
    @GetMapping("/threads")
    public ApiResult<List<ThreadVO>> threads() {
        return ApiResult.ok(messageService.listThreads());
    }

    /** GET /api/messages/with/{userId} 与某人的消息（旧版接口，内部映射到 direct 会话）。 */
    @GetMapping("/with/{userId}")
    public ApiResult<MessagePageVO> with(@PathVariable Long userId,
                                         @RequestParam(defaultValue = "1") long page,
                                         @RequestParam(defaultValue = "50") long size) {
        return ApiResult.ok(messageService.getWith(userId, page, size));
    }

    /** POST /api/messages 统一发信：toUserId=单聊；conversationId=会话（群/单聊），二选一。 */
    @PostMapping
    public ApiResult<MessageVO> send(@RequestBody SendMessageRequest req) {
        return ApiResult.ok(messageService.send(req));
    }

    /** GET /api/messages/unread-count 我的未读消息数（单聊 + 群聊，导航红点）。 */
    @GetMapping("/unread-count")
    public ApiResult<UnreadCountVO> unreadCount() {
        return ApiResult.ok(messageService.unreadCount());
    }

    // ------------------------------------------------------------------
    // 会话（单聊 + 群聊混排）
    // ------------------------------------------------------------------

    /** GET /api/messages/conversations 我的会话列表（混排，按最后消息时间倒序）。 */
    @GetMapping("/conversations")
    public ApiResult<List<ConversationVO>> conversations() {
        return ApiResult.ok(conversationService.listConversations());
    }

    /** GET /api/messages/conversations/{id} 会话详情（群名、成员、我的角色）。 */
    @GetMapping("/conversations/{id}")
    public ApiResult<ConversationDetailVO> conversationDetail(@PathVariable Long id) {
        return ApiResult.ok(conversationService.getDetail(id));
    }

    /** GET /api/messages/conversations/{id}/messages 历史消息（keyset 分页，beforeId 游标）。 */
    @GetMapping("/conversations/{id}/messages")
    public ApiResult<ConversationMessagePageVO> conversationMessages(
            @PathVariable Long id,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "50") long size) {
        return ApiResult.ok(conversationService.listMessages(id, beforeId, size));
    }

    /** POST /api/messages/conversations/{id}/messages 向会话发消息（统一审核链路）。 */
    @PostMapping("/conversations/{id}/messages")
    public ApiResult<MessageVO> sendToConversation(@PathVariable Long id,
                                                    @RequestBody SendMessageRequest req) {
        return ApiResult.ok(conversationService.sendToConversation(id, req));
    }

    // ------------------------------------------------------------------
    // 群管理（仅站长本人，硬身份判定）
    // ------------------------------------------------------------------

    /** POST /api/messages/groups 建群（body: title、memberIds）。 */
    @PostMapping("/groups")
    public ApiResult<ConversationDetailVO> createGroup(@RequestBody CreateGroupRequest req) {
        return ApiResult.ok(conversationService.createGroup(req));
    }

    /** POST /api/messages/groups/{id}/members 拉人进群（body: userIds）。 */
    @PostMapping("/groups/{id}/members")
    public ApiResult<ConversationDetailVO> addGroupMembers(@PathVariable Long id,
                                                            @RequestBody GroupMemberRequest req) {
        return ApiResult.ok(conversationService.addMembers(id, req));
    }

    /** DELETE /api/messages/groups/{id}/members/{userId} 移出成员。 */
    @DeleteMapping("/groups/{id}/members/{userId}")
    public ApiResult<Void> removeGroupMember(@PathVariable Long id, @PathVariable Long userId) {
        conversationService.removeMember(id, userId);
        return ApiResult.ok(null);
    }

    /** POST /api/messages/groups/{id}/leave 主动退群（站长除外）。 */
    @PostMapping("/groups/{id}/leave")
    public ApiResult<Void> leaveGroup(@PathVariable Long id) {
        conversationService.leaveGroup(id);
        return ApiResult.ok(null);
    }

    /** DELETE /api/messages/groups/{id} 解散群聊（软删除，仅站长；成员与历史消息留库可恢复）。 */
    @DeleteMapping("/groups/{id}")
    public ApiResult<Void> dissolveGroup(@PathVariable Long id) {
        conversationService.dissolveGroup(id);
        return ApiResult.ok(null);
    }
}
