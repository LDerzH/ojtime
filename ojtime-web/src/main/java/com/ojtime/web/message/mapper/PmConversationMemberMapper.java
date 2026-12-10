package com.ojtime.web.message.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.message.dto.ConversationMemberVO;
import com.ojtime.web.message.entity.PmConversationMember;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 会话成员 Mapper。 */
@Mapper
public interface PmConversationMemberMapper extends BaseMapper<PmConversationMember> {

    /** 查某会话的成员明细（联 users 取用户名 / 真名），按入群时间升序。 */
    @Select("""
            SELECT m.user_id    AS user_id,
                   u.username   AS username,
                   u.realname   AS realname,
                   m.joined_at  AS joined_at,
                   m.last_read_at AS last_read_at,
                   m.muted      AS muted
            FROM pm_conversation_member m
            JOIN users u ON u.id = m.user_id
            WHERE m.conversation_id = #{conversationId}
            ORDER BY m.joined_at ASC, m.user_id ASC
            """)
    List<ConversationMemberVO> selectMembers(@Param("conversationId") Long conversationId);
}
