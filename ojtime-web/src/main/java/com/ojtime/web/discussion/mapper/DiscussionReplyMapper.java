package com.ojtime.web.discussion.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.discussion.entity.DiscussionReply;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 讨论回复 Mapper。
 */
public interface DiscussionReplyMapper extends BaseMapper<DiscussionReply> {

    /**
     * 批量统计多个帖子的回复数（未软删），用于列表页避免 N+1 查询。
     *
     * @param ids 帖子 id 集合（非空）
     * @return 每项含 {@code discussion_id} 与 {@code cnt}
     */
    @Select("<script>" +
            "SELECT discussion_id, COUNT(*) AS cnt " +
            "FROM discussion_reply WHERE deleted = false " +
            "AND discussion_id IN " +
            "<foreach item='id' collection='ids' open='(' separator=',' close=')'>#{id}</foreach> " +
            "GROUP BY discussion_id" +
            "</script>")
    List<Map<String, Object>> countByDiscussionIds(@Param("ids") Collection<Long> ids);

    /**
     * 批量取多个帖子的最后回复时间（未软删），用于列表「最新回复」排序与展示。
     *
     * @param ids 帖子 id 集合（非空）
     * @return 每项含 {@code discussion_id} 与 {@code last_at}
     */
    @Select("<script>" +
            "SELECT discussion_id, MAX(created_at) AS last_at " +
            "FROM discussion_reply WHERE deleted = false " +
            "AND discussion_id IN " +
            "<foreach item='id' collection='ids' open='(' separator=',' close=')'>#{id}</foreach> " +
            "GROUP BY discussion_id" +
            "</script>")
    List<Map<String, Object>> lastReplyTimes(@Param("ids") Collection<Long> ids);
}
