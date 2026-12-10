package com.ojtime.web.audit;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 审计条目「目标引用」批量解析（阶段91）。
 *
 * <p>审计行只存目标 id，展示时需要真实用户名 / 实名、题目 pid 等；本类把一页审计行的目标
 * 一次性批量查出来，<b>避免 N+1</b>（每页最多 2 次额外查询：一次用户、一次题目）。</p>
 *
 * <p>容错：查不到的引用直接缺席，调用方按 {@code null} 回退。</p>
 */
@Component
public class AuditRefResolver {

    private final UserMapper userMapper;
    private final ProblemMapper problemMapper;

    public AuditRefResolver(UserMapper userMapper, ProblemMapper problemMapper) {
        this.userMapper = userMapper;
        this.problemMapper = problemMapper;
    }

    /** 用户引用（登录名 + 实名）。 */
    public record UserRef(Long id, String username, String realname) {
    }

    /** 题目引用（内部 id + pid + 标题）。 */
    public record ProblemRef(Long id, String pid, String title) {
    }

    /**
     * 批量解析用户：{@code keys} 为审计条目里 {@code targetType=user} 的 {@code targetId}，
     * 既可能是用户 id（数字），也可能是用户名。
     *
     * @return key（原始 targetId 字符串）→ 用户引用；查不到的 key 不在 map 里。
     */
    public Map<String, UserRef> resolveUsers(Collection<String> keys) {
        Map<String, UserRef> out = new HashMap<>();
        if (keys == null || keys.isEmpty()) {
            return out;
        }
        Set<Long> ids = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (String k : keys) {
            if (k == null || k.isBlank()) {
                continue;
            }
            Long id = parseLong(k);
            if (id != null) {
                ids.add(id);
            } else {
                names.add(k.trim());
            }
        }

        List<User> users = new ArrayList<>();
        if (!ids.isEmpty()) {
            users.addAll(userMapper.selectList(new QueryWrapper<User>()
                    .select("id", "username", "realname")
                    .in("id", ids)));
        }
        if (!names.isEmpty()) {
            users.addAll(userMapper.selectList(new QueryWrapper<User>()
                    .select("id", "username", "realname")
                    .in("username", names)));
        }

        for (User u : users) {
            if (u == null) {
                continue;
            }
            UserRef ref = new UserRef(u.getId(), u.getUsername(), u.getRealname());
            if (u.getId() != null) {
                out.put(String.valueOf(u.getId()), ref);
            }
            if (u.getUsername() != null) {
                out.put(u.getUsername(), ref);
            }
        }
        return out;
    }

    /**
     * 批量解析题目：{@code ids} 为审计条目里 {@code targetType=problem} 的 {@code targetId}（内部 id）。
     *
     * @return 题目内部 id → 题目引用；查不到的 id 不在 map 里。
     */
    public Map<Long, ProblemRef> resolveProblems(Collection<Long> ids) {
        Map<Long, ProblemRef> out = new HashMap<>();
        if (ids == null || ids.isEmpty()) {
            return out;
        }
        List<Problem> problems = problemMapper.selectList(new QueryWrapper<Problem>()
                .select("id", "pid", "title")
                .in("id", ids));
        if (problems == null) {
            return out;
        }
        for (Problem p : problems) {
            if (p == null || p.getId() == null) {
                continue;
            }
            out.put(p.getId(), new ProblemRef(p.getId(), p.getPid(), p.getTitle()));
        }
        return out;
    }

    private static Long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
