package com.ojtime.web.reaction;

import com.ojtime.web.reaction.mapper.ReactionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 通用点赞服务（题解 / 讨论）。
 *
 * <p>所有登录用户可点赞 / 取消；一个用户对一个对象至多一赞。</p>
 */
@Service
public class ReactionService {

    public static final String TYPE_SOLUTION = "solution";
    public static final String TYPE_DISCUSSION = "discussion";

    private final ReactionMapper mapper;

    public ReactionService(ReactionMapper mapper) {
        this.mapper = mapper;
    }

    private static void checkType(String type) {
        if (!TYPE_SOLUTION.equals(type) && !TYPE_DISCUSSION.equals(type)) {
            throw new IllegalArgumentException("不支持的点赞类型: " + type);
        }
    }

    /** 点赞 / 取消（切换）。返回 {liked, count}。 */
    @Transactional
    public Map<String, Object> toggle(String type, Long targetId, Long userId) {
        checkType(type);
        if (targetId == null) {
            throw new IllegalArgumentException("目标不能为空");
        }
        boolean liked;
        if (mapper.existsByUser(type, targetId, userId) > 0) {
            mapper.remove(type, targetId, userId);
            liked = false;
        } else {
            mapper.insertIgnore(type, targetId, userId);
            liked = true;
        }
        Map<String, Object> r = new HashMap<>();
        r.put("liked", liked);
        r.put("count", mapper.countByTarget(type, targetId));
        return r;
    }

    /** 单对象赞数。 */
    public long count(String type, Long targetId) {
        return targetId == null ? 0 : mapper.countByTarget(type, targetId);
    }

    /** 当前用户是否赞过。 */
    public boolean likedBy(String type, Long targetId, Long userId) {
        if (targetId == null || userId == null) return false;
        return mapper.existsByUser(type, targetId, userId) > 0;
    }

    /** 批量赞数：targetId -> count。 */
    public Map<Long, Long> counts(String type, List<Long> ids) {
        if (ids == null || ids.isEmpty()) return Collections.emptyMap();
        Map<Long, Long> out = new HashMap<>();
        for (Map<String, Object> row : mapper.countByTargets(type, ids)) {
            Long tid = ((Number) row.get("tid")).longValue();
            Long c = ((Number) row.get("c")).longValue();
            out.put(tid, c);
        }
        return out;
    }

    /** 批量：当前用户赞过的 target_id 集合。 */
    public java.util.Set<Long> likedIds(String type, Long userId, List<Long> ids) {
        if (userId == null || ids == null || ids.isEmpty()) return Collections.emptySet();
        return new java.util.HashSet<>(mapper.likedIds(type, userId, ids));
    }
}
