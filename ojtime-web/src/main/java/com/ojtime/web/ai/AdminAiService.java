package com.ojtime.web.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.ai.dto.AdminAiConversationPageVO;
import com.ojtime.web.ai.dto.AdminAiSummaryVO;
import com.ojtime.web.ai.dto.AdminAiUserPageVO;
import com.ojtime.web.ai.dto.AiConversationDetailVO;
import com.ojtime.web.ai.dto.AiMessageVO;
import com.ojtime.web.ai.entity.AiConversation;
import com.ojtime.web.ai.entity.AiMessage;
import com.ojtime.web.ai.mapper.AdminAiMapper;
import com.ojtime.web.ai.mapper.AiConversationMapper;
import com.ojtime.web.ai.mapper.AiMessageMapper;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 管理端 · AI 对话管理服务（阶段163）。
 *
 * <p>权限：全部方法要求 {@code ai.manage}（管理员专属）。管理员可查看任意用户的
 * 会话与消息，并可软删任意会话。</p>
 */
@Service
public class AdminAiService {

    private static final String NO_PERMISSION = "无权限管理 AI 对话";

    private final AdminAiMapper adminAiMapper;
    private final AiConversationMapper aiConversationMapper;
    private final AiMessageMapper aiMessageMapper;

    public AdminAiService(AdminAiMapper adminAiMapper,
                          AiConversationMapper aiConversationMapper,
                          AiMessageMapper aiMessageMapper) {
        this.adminAiMapper = adminAiMapper;
        this.aiConversationMapper = aiConversationMapper;
        this.aiMessageMapper = aiMessageMapper;
    }

    /** 用过 AI 的用户分页（用户名/实名关键词）。 */
    public AdminAiUserPageVO users(String keyword, long page, long size) {
        PermissionService.require(PermKeys.AI_MANAGE, NO_PERMISSION);
        String kw = keyword == null ? null : keyword.trim();
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        AdminAiUserPageVO vo = new AdminAiUserPageVO();
        vo.setTotal(adminAiMapper.countUsers(kw));
        vo.setPage(p);
        vo.setSize(s);
        vo.setItems(adminAiMapper.pageUsers(kw, s, (p - 1) * s));
        return vo;
    }

    /** 某用户的会话分页（未删，倒序）。 */
    public AdminAiConversationPageVO userConversations(long userId, long page, long size) {
        PermissionService.require(PermKeys.AI_MANAGE, NO_PERMISSION);
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        AdminAiConversationPageVO vo = new AdminAiConversationPageVO();
        vo.setTotal(adminAiMapper.countUserConversations(userId));
        vo.setPage(p);
        vo.setSize(s);
        vo.setItems(adminAiMapper.pageUserConversations(userId, s, (p - 1) * s));
        return vo;
    }

    /** 某会话全部消息（任意用户的会话均可查看）。 */
    public AiConversationDetailVO conversation(long id) {
        PermissionService.require(PermKeys.AI_MANAGE, NO_PERMISSION);
        AiConversation c = id <= 0L ? null : aiConversationMapper.selectById(id);
        if (c == null) {
            throw new ResourceNotFoundException("会话不存在");
        }

        AiConversationDetailVO vo = new AiConversationDetailVO();
        vo.setId(c.getId());
        vo.setTitle(c.getTitle());
        vo.setProblemId(c.getProblemId());
        vo.setCreatedAt(c.getCreatedAt());
        vo.setUpdatedAt(c.getUpdatedAt());

        LambdaQueryWrapper<AiMessage> qw = new LambdaQueryWrapper<>();
        qw.eq(AiMessage::getConversationId, c.getId());
        qw.orderByAsc(AiMessage::getId);
        List<AiMessage> messages = aiMessageMapper.selectList(qw);
        for (AiMessage m : messages) {
            AiMessageVO item = new AiMessageVO();
            item.setId(m.getId());
            item.setRole(m.getRole());
            item.setContent(m.getContent());
            item.setProblemId(m.getProblemId());
            item.setConversationId(m.getConversationId());
            item.setCreatedAt(m.getCreatedAt());
            vo.getMessages().add(item);
        }
        return vo;
    }

    /** 软删任意会话。 */
    public void deleteConversation(long id) {
        PermissionService.require(PermKeys.AI_MANAGE, NO_PERMISSION);
        AiConversation c = id <= 0L ? null : aiConversationMapper.selectById(id);
        if (c == null) {
            throw new ResourceNotFoundException("会话不存在");
        }
        c.setDeleted(true);
        c.setUpdatedAt(OffsetDateTime.now());
        aiConversationMapper.updateById(c);
    }

    /** 顶部汇总：总用户数 / 总会话数 / 今日提问数。 */
    public AdminAiSummaryVO summary() {
        PermissionService.require(PermKeys.AI_MANAGE, NO_PERMISSION);
        AdminAiSummaryVO vo = new AdminAiSummaryVO();
        vo.setTotalUsers(adminAiMapper.countTotalUsers());
        vo.setTotalConversations(adminAiMapper.countTotalConversations());
        vo.setTodayCount(adminAiMapper.countTodayUserMessages());
        return vo;
    }
}
