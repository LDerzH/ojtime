package com.ojtime.web.contestmode.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.contestmode.dto.ContestModeUserVO;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 比赛模式（备赛状态）管理服务。
 *
 * <p>功能：加入/移出备赛名单、查询备赛学生列表。
 * 权限：需 {@code user.manage}（教师/管理员）。</p>
 */
@Service
public class ContestModeService {

    private final UserMapper userMapper;

    public ContestModeService(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    /**
     * 分页查询备赛名单。
     *
     * @param keyword 按用户名/真名模糊搜索；纯数字时额外按用户 id 精确匹配（可选）
     */
    public List<ContestModeUserVO> list(int page, int size, String keyword) {
        PermissionService.require(PermKeys.USER_MANAGE, "仅教师或管理员可管理比赛模式名单");

        LambdaQueryWrapper<User> qw = new LambdaQueryWrapper<>();
        qw.eq(User::getContestMode, true);
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            qw.and(w -> {
                w.apply("lower(username) LIKE lower({0})", "%" + kw + "%")
                        .or().apply("lower(realname) LIKE lower({0})", "%" + kw + "%");
                // keyword 为纯数字时，额外按用户 id 精确匹配
                if (kw.matches("\\d+")) {
                    w.or().eq(User::getId, Long.parseLong(kw));
                }
            });
        }
        qw.orderByDesc(User::getId);

        Page<User> result = userMapper.selectPage(new Page<>(Math.max(1, page), Math.min(Math.max(1, size), 200)), qw);
        List<ContestModeUserVO> vos = new ArrayList<>();
        for (User u : result.getRecords()) {
            vos.add(toVO(u));
        }
        return vos;
    }

    /**
     * 把指定用户加入备赛名单。
     *
     * @param userId 用户 id
     */
    @Transactional
    public ContestModeUserVO add(Long userId) {
        PermissionService.require(PermKeys.USER_MANAGE, "仅教师或管理员可管理比赛模式名单");
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new ResourceNotFoundException("用户不存在: id=" + userId);
        }
        if (Boolean.TRUE.equals(user.getContestMode())) {
            // 已在名单中，幂等
            return toVO(user);
        }
        user.setContestMode(true);
        userMapper.updateById(user);
        return toVO(user);
    }

    /**
     * 把指定用户移出备赛名单。
     *
     * @param userId 用户 id
     */
    @Transactional
    public void remove(Long userId) {
        PermissionService.require(PermKeys.USER_MANAGE, "仅教师或管理员可管理比赛模式名单");
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new ResourceNotFoundException("用户不存在: id=" + userId);
        }
        if (!Boolean.TRUE.equals(user.getContestMode())) {
            // 不在名单中，幂等
            return;
        }
        user.setContestMode(false);
        userMapper.updateById(user);
    }

    /**
     * 批量加入备赛名单结果。
     *
     * @param added      成功加入的数量
     * @param duplicates 重名（按实名查到多个）的原始输入列表，需单独导入
     */
    public record BatchAddResult(int added, List<String> duplicates) {}

    /**
     * 按用户名 / 用户 id / 实名 批量加入备赛名单。
     *
     * <p>匹配优先级：用户 id（纯数字）→ 用户名 → 实名。<br>
     * 按实名查到多个（重名）时跳过该条目，计入 duplicates，需单独导入。</p>
     *
     * @param usernames 用户名 / 用户 id / 实名列表
     * @return 成功数量 + 重名列表
     */
    @Transactional
    public BatchAddResult addByUsernames(List<String> usernames) {
        PermissionService.require(PermKeys.USER_MANAGE, "仅教师或管理员可管理比赛模式名单");
        if (usernames == null || usernames.isEmpty()) {
            return new BatchAddResult(0, List.of());
        }
        int added = 0;
        List<String> duplicates = new ArrayList<>();
        for (String name : usernames) {
            if (name == null || name.isBlank()) continue;
            String token = name.trim();
            User user = findUserByToken(token);
            if (user == null) {
                // 找不到：检查是不是重名导致的歧义
                List<User> realnameMatches = userMapper.selectList(
                        new LambdaQueryWrapper<User>().eq(User::getRealname, token));
                if (realnameMatches.size() > 1) {
                    duplicates.add(token);
                }
                continue;
            }
            if (Boolean.TRUE.equals(user.getContestMode())) continue;
            user.setContestMode(true);
            userMapper.updateById(user);
            added++;
        }
        return new BatchAddResult(added, duplicates);
    }

    /**
     * 按 token 查找用户：纯数字先按 id → 再按 username → 最后按 realname（仅当唯一匹配时返回）。
     * 重名返回 null，由调用方判断。
     */
    private User findUserByToken(String token) {
        // 1. 纯数字：先按用户 id 查找
        if (token.matches("\\d+")) {
            User user = userMapper.selectById(Long.parseLong(token));
            if (user != null) return user;
        }
        // 2. 按用户名查找
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getUsername, token));
        if (user != null) return user;
        // 3. 按实名查找（仅唯一匹配才返回）
        List<User> realnameMatches = userMapper.selectList(
                new LambdaQueryWrapper<User>().eq(User::getRealname, token));
        if (realnameMatches.size() == 1) {
            return realnameMatches.get(0);
        }
        return null;
    }

    private ContestModeUserVO toVO(User user) {
        ContestModeUserVO vo = new ContestModeUserVO();
        vo.setUserId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setRealname(user.getRealname());
        vo.setGrade(user.getGrade());
        vo.setSchool(user.getSchool());
        return vo;
    }
}
