package com.ojtime.web.badge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.badge.dto.BadgeGrantItemVO;
import com.ojtime.web.badge.dto.BadgeGrantResultVO;
import com.ojtime.web.badge.entity.UserBadge;
import com.ojtime.web.badge.mapper.BadgeMapper;
import com.ojtime.web.badge.mapper.UserBadgeMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 徽章「授予 / 发放 / 自动授予」（自 {@link BadgeService} 抽出）：管理员按用户名手动授予 /
 * 收回，以及事件驱动的自动授予（AC / 签到 / 首次参赛）。
 *
 * <p><b>授予口径</b>：</p>
 * <ul>
 *   <li>{@code first_ac/ac_10/ac_50/ac_100}：判题 AC 后统计「去重已 AC 且未软删题目数」，达阈值即授予。</li>
 *   <li>{@code checkin_7/checkin_30}：签到成功后按「连续签到天数」达 7 / 30 授予。</li>
 *   <li>{@code first_contest}：用户成为某比赛参与者时授予。</li>
 * </ul>
 *
 * <p><b>安全约定</b>：所有自动授予方法均「静默失败、绝不抛出」，且用
 * {@code INSERT ... ON CONFLICT DO NOTHING} 幂等写入，因此可安全地在判题线程、
 * 签到事务内调用，不影响主流程也不污染外层事务。</p>
 *
 * <p>定义 CRUD 见 {@link BadgeDefinitionService}；查询与佩戴仍在门面
 * {@link BadgeService}。对外行为与抽出前一致。</p>
 */
@Service
public class BadgeGrantService {

    private static final Logger log = LoggerFactory.getLogger(BadgeGrantService.class);

    private final BadgeMapper badgeMapper;
    private final UserBadgeMapper userBadgeMapper;
    private final RecordMapper recordMapper;
    private final UserMapper userMapper;

    public BadgeGrantService(BadgeMapper badgeMapper,
                             UserBadgeMapper userBadgeMapper,
                             RecordMapper recordMapper,
                             UserMapper userMapper) {
        this.badgeMapper = badgeMapper;
        this.userBadgeMapper = userBadgeMapper;
        this.recordMapper = recordMapper;
        this.userMapper = userMapper;
    }

    // ------------------------------------------------------------------
    // 管理：手动授予 / 收回
    // ------------------------------------------------------------------

    /** 按用户名批量授予徽章（幂等：已拥有不重复写入）。 */
    @Audit(action = "badge.grant", targetType = "badge", idArg = 0)
    @Transactional
    public BadgeGrantResultVO grant(String key, List<String> usernames) {
        if (badgeMapper.selectById(key) == null) {
            throw new ResourceNotFoundException("徽章不存在: " + key);
        }
        List<String> names = normalizeUsernames(usernames);
        Map<String, Long> idByName = lookupUserIds(names);

        BadgeGrantResultVO result = new BadgeGrantResultVO();
        result.setTotal(names.size());
        int ok = 0;
        for (String name : names) {
            BadgeGrantItemVO item = new BadgeGrantItemVO();
            item.setUsername(name);
            Long uid = idByName.get(name);
            if (uid == null) {
                item.setOk(false);
                item.setMessage("用户不存在");
            } else {
                int rows = userBadgeMapper.insertIgnore(uid, key);
                item.setOk(true);
                item.setMessage(rows > 0 ? "已授予" : "已拥有");
                ok++;
            }
            result.getItems().add(item);
        }
        result.setOk(ok);
        result.setFailed(names.size() - ok);
        return result;
    }

    /** 按用户名批量收回徽章（幂等：未拥有不报错）。 */
    @Audit(action = "badge.revoke", targetType = "badge", idArg = 0)
    @Transactional
    public BadgeGrantResultVO revoke(String key, List<String> usernames) {
        if (badgeMapper.selectById(key) == null) {
            throw new ResourceNotFoundException("徽章不存在: " + key);
        }
        List<String> names = normalizeUsernames(usernames);
        Map<String, Long> idByName = lookupUserIds(names);

        BadgeGrantResultVO result = new BadgeGrantResultVO();
        result.setTotal(names.size());
        int ok = 0;
        for (String name : names) {
            BadgeGrantItemVO item = new BadgeGrantItemVO();
            item.setUsername(name);
            Long uid = idByName.get(name);
            if (uid == null) {
                item.setOk(false);
                item.setMessage("用户不存在");
            } else {
                int rows = userBadgeMapper.delete(new LambdaQueryWrapper<UserBadge>()
                        .eq(UserBadge::getUserId, uid)
                        .eq(UserBadge::getBadgeKey, key));
                item.setOk(true);
                item.setMessage(rows > 0 ? "已收回" : "未拥有");
                ok++;
            }
            result.getItems().add(item);
        }
        result.setOk(ok);
        result.setFailed(names.size() - ok);
        return result;
    }

    // ------------------------------------------------------------------
    // 商城（阶段60）：按 key 直接给某用户授予徽章（事务内，供兑换即发 / 定制审核通过）
    // ------------------------------------------------------------------

    /**
     * 按 key 直接给某用户授予徽章（幂等：已拥有不重复写入）。
     *
     * <p>供商城「兑换即发（badge_auto）」与「定制徽章审核通过」调用。与手动授予不同：
     * 这里按 userId 直给，不做权限校验（调用方已校验 coin.manage），且徽章 key 由业务逻辑给定。</p>
     *
     * @return true=本次新增授予；false=用户已拥有（幂等不重复）
     */
    @Transactional
    public boolean grantToUser(Long userId, String badgeKey) {
        if (userId == null) {
            throw new IllegalArgumentException("userId 不能为空");
        }
        if (badgeKey == null || badgeKey.isBlank()) {
            throw new IllegalArgumentException("徽章 key 不能为空");
        }
        if (badgeMapper.selectById(badgeKey) == null) {
            throw new ResourceNotFoundException("徽章不存在: " + badgeKey);
        }
        return userBadgeMapper.insertIgnore(userId, badgeKey) > 0;
    }

    // ------------------------------------------------------------------
    // 自动授予（全部静默失败）
    // ------------------------------------------------------------------

    /** AC 后：按累计 AC 题数授予 first_ac / ac_10 / ac_50 / ac_100。 */
    public void awardAfterAcQuietly(Long userId) {
        try {
            if (userId == null) {
                return;
            }
            long ac = recordMapper.countAcDistinctProblems(userId);
            if (ac >= 1) {
                awardQuietly(userId, BadgeService.FIRST_AC);
            }
            if (ac >= 10) {
                awardQuietly(userId, BadgeService.AC_10);
            }
            if (ac >= 50) {
                awardQuietly(userId, BadgeService.AC_50);
            }
            if (ac >= 100) {
                awardQuietly(userId, BadgeService.AC_100);
            }
        } catch (Exception e) {
            log.warn("AC 徽章授予失败（不影响判题） userId={} err={}", userId, e.getMessage());
        }
    }

    /** 签到后：按连续签到天数授予 checkin_7 / checkin_30。 */
    public void awardAfterCheckinQuietly(Long userId, int continuousDays) {
        try {
            if (userId == null) {
                return;
            }
            if (continuousDays >= 7) {
                awardQuietly(userId, BadgeService.CHECKIN_7);
            }
            if (continuousDays >= 30) {
                awardQuietly(userId, BadgeService.CHECKIN_30);
            }
        } catch (Exception e) {
            log.warn("签到徽章授予失败（不影响签到） userId={} err={}", userId, e.getMessage());
        }
    }

    /** 首次参加比赛：授予 first_contest。 */
    public void awardFirstContestQuietly(Long userId) {
        try {
            if (userId == null) {
                return;
            }
            awardQuietly(userId, BadgeService.FIRST_CONTEST);
        } catch (Exception e) {
            log.warn("参赛徽章授予失败 userId={} err={}", userId, e.getMessage());
        }
    }

    /** 幂等授予单枚徽章；任何异常都被吞掉，绝不抛出。 */
    private void awardQuietly(Long userId, String badgeKey) {
        try {
            userBadgeMapper.insertIgnore(userId, badgeKey);
        } catch (Exception e) {
            log.warn("徽章写入失败（静默跳过） userId={} badge={} err={}", userId, badgeKey, e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 去空白、去重（保序）。 */
    private List<String> normalizeUsernames(List<String> usernames) {
        List<String> out = new ArrayList<>();
        if (usernames == null) {
            return out;
        }
        for (String u : usernames) {
            if (u == null) {
                continue;
            }
            String name = u.trim();
            if (name.isEmpty() || out.contains(name)) {
                continue;
            }
            out.add(name);
            if (out.size() >= 500) {
                break;
            }
        }
        return out;
    }

    /** 用户名 → 用户 id（一次 SQL 解析，避免逐人查询）。 */
    private Map<String, Long> lookupUserIds(List<String> names) {
        Map<String, Long> map = new HashMap<>();
        if (names.isEmpty()) {
            return map;
        }
        List<User> users = userMapper.selectList(
                new LambdaQueryWrapper<User>().in(User::getUsername, names));
        for (User u : users) {
            map.put(u.getUsername(), u.getId());
        }
        return map;
    }
}
