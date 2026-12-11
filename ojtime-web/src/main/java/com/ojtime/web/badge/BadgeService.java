package com.ojtime.web.badge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.badge.dto.AdminBadgeVO;
import com.ojtime.web.badge.dto.BadgeGrantResultVO;
import com.ojtime.web.badge.dto.BadgeLiteVO;
import com.ojtime.web.badge.dto.BadgeUpsertRequest;
import com.ojtime.web.badge.dto.BadgeVO;
import com.ojtime.web.badge.dto.UserBadgeLite;
import com.ojtime.web.badge.dto.UserDisplayedBadgesVO;
import com.ojtime.web.badge.entity.Badge;
import com.ojtime.web.badge.entity.UserBadge;
import com.ojtime.web.badge.mapper.BadgeMapper;
import com.ojtime.web.badge.mapper.UserBadgeMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 徽章服务：定义/已获/佩戴查询 + 事件驱动的自动授予 + 管理员自定义/手动授予。
 *
 * <p><b>授予口径</b>（详见执行报告）：</p>
 * <ul>
 *   <li>{@code first_ac/ac_10/ac_50/ac_100}：判题 AC 后统计「去重已 AC 且未软删题目数」，达阈值即授予。</li>
 *   <li>{@code checkin_7/checkin_30}：签到成功后按「连续签到天数」达 7 / 30 授予。</li>
 *   <li>{@code first_contest}：用户成为某比赛参与者时授予。</li>
 * </ul>
 *
 * <p><b>佩戴</b>：用户可从已获得徽章中挑最多 {@link #MAX_DISPLAYED} 枚佩戴（名字旁展示），
 * 通过 {@link #setDisplayed} 设置；{@link #displayedByUsers} 批量取用于列表避免 N+1。</p>
 *
 * <p><b>display</b>：每枚徽章有 {@code display} 文本（阶段22），挂在用户名后展示；
 * 为空则前端回退显示 {@code name}。</p>
 *
 * <p><b>安全约定</b>：所有授予方法均「静默失败、绝不抛出」，且用
 * {@code INSERT ... ON CONFLICT DO NOTHING} 幂等写入，因此可安全地在判题线程、
 * 签到事务内调用，不影响主流程也不污染外层事务。</p>
 *
 * <p><b>门面（facade）</b>：本类保留查询（定义 / 已获 / 佩戴）与佩戴设置；徽章定义 CRUD
 * （{@link #create} / {@link #update} / {@link #delete} / {@link #adminList}）已迁至
 * {@link BadgeDefinitionService}；授予 / 发放 / 自动授予已迁至 {@link BadgeGrantService}。
 * 本类公有方法与常量签名一字不变，供既有调用方零改动使用。</p>
 */
@Service
public class BadgeService {

    /** 名字旁最多展示的徽章数 */
    public static final int MAX_DISPLAYED = 3;

    /** 定制徽章 key 前缀（阶段60）：个人专属，徽章墙只向拥有者展示。 */
    public static final String CUSTOM_BADGE_PREFIX = "custom_";

    public static final String FIRST_AC = "first_ac";
    public static final String AC_10 = "ac_10";
    public static final String AC_50 = "ac_50";
    public static final String AC_100 = "ac_100";
    public static final String CHECKIN_7 = "checkin_7";
    public static final String CHECKIN_30 = "checkin_30";
    public static final String FIRST_CONTEST = "first_contest";

    /** 内置徽章 key 集合：由代码自动授予、禁止删除（可编辑 display 等） */
    public static final Set<String> BUILTIN_KEYS = Set.of(
            FIRST_AC, AC_10, AC_50, AC_100, CHECKIN_7, CHECKIN_30, FIRST_CONTEST);

    private final BadgeMapper badgeMapper;
    private final UserMapper userMapper;
    private final UserBadgeMapper userBadgeMapper;
    private final BadgeDefinitionService definitionService;
    private final BadgeGrantService grantService;

    public BadgeService(BadgeMapper badgeMapper,
                        UserBadgeMapper userBadgeMapper,
                        BadgeDefinitionService definitionService,
                        BadgeGrantService grantService, UserMapper userMapper) {
        this.badgeMapper = badgeMapper;
        this.userMapper = userMapper;
        this.userBadgeMapper = userBadgeMapper;
        this.definitionService = definitionService;
        this.grantService = grantService;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /**
     * 全部徽章定义 + 指定用户是否获得 / 是否佩戴。
     *
     * @param currentUserId 当前登录用户 id；未登录传 null（obtained/displayed 全 false）
     */
    public List<BadgeVO> listDefinitions(Long currentUserId) {
        List<Badge> badges = badgeMapper.selectList(
                new LambdaQueryWrapper<Badge>().orderByAsc(Badge::getSort).orderByAsc(Badge::getKey));

        Map<String, UserBadge> mine = new LinkedHashMap<>();
        if (currentUserId != null) {
            for (UserBadge ub : myBadges(currentUserId)) {
                mine.put(ub.getBadgeKey(), ub);
            }
        }

        List<BadgeVO> out = new ArrayList<>(badges.size());
        for (Badge b : badges) {
            BadgeVO vo = new BadgeVO();
            vo.setKey(b.getKey());
            vo.setName(b.getName());
            vo.setDescription(b.getDescription());
            vo.setIcon(b.getIcon());
            vo.setDisplay(b.getDisplay());
            vo.setSort(b.getSort());
            vo.setBgColor(b.getBgColor());
            vo.setTextColor(b.getTextColor());
            vo.setFontSize(b.getFontSize());
            vo.setBold(b.getBold());
            UserBadge ub = mine.get(b.getKey());
            // 阶段60：定制徽章（key 前缀 custom_）为个人专属，只展示「自己已获得」的那些，
            // 不把他人的定制徽章列到别人的徽章墙。
            if (b.getKey() != null && b.getKey().startsWith(CUSTOM_BADGE_PREFIX) && ub == null) {
                continue;
            }
            vo.setObtained(ub != null);
            vo.setDisplayed(ub != null && Boolean.TRUE.equals(ub.getDisplayed()));
            vo.setAwardedAt(ub == null ? null : ub.getAwardedAt());
            out.add(vo);
        }
        return out;
    }

    /** 某用户已获得的徽章（公开，佩戴的排前面）。 */
    public List<BadgeVO> listUserBadges(Long userId) {
        User user = userMapper.selectById(userId);
        if (user != null && user.getFlaggedCheater()) return List.of();
        List<BadgeVO> list = userBadgeMapper.selectUserBadges(userId);
        for (BadgeVO vo : list) {
            vo.setObtained(true);
            vo.setDisplayed(Boolean.TRUE.equals(vo.getDisplayed()));
        }
        return list;
    }

    /**
     * 批量取多个用户「佩戴中」的徽章（名字旁展示，避免 N+1）。
     * 传入的每个 userId 都会返回一项（无佩戴则 badges 为空列表）。
     */
    public List<UserDisplayedBadgesVO> displayedByUsers(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        Set<Long> idSet = new LinkedHashSet<>();
        for (Long id : userIds) {
            if (id != null) {
                idSet.add(id);
            }
            if (idSet.size() >= 200) {
                break;
            }
        }
        if (idSet.isEmpty()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>(idSet);

        Map<Long, UserDisplayedBadgesVO> map = new LinkedHashMap<>();
        for (Long id : ids) {
            UserDisplayedBadgesVO vo = new UserDisplayedBadgesVO();
            vo.setUserId(id);
            map.put(id, vo);
        }
        for (User user : userMapper.selectList(new LambdaQueryWrapper<User>()
                .select(User::getId, User::getFlaggedCheater, User::getCheaterUntil)
                .in(User::getId, ids))) {
            if (user.getFlaggedCheater()) map.get(user.getId()).setCheaterUntil(user.getCheaterUntil());
        }
        for (UserBadgeLite row : userBadgeMapper.selectDisplayedByUsers(ids)) {
            UserDisplayedBadgesVO vo = map.get(row.getUserId());
            if (vo == null || vo.getCheaterUntil() != null) {
                continue;
            }
            BadgeLiteVO b = new BadgeLiteVO();
            b.setKey(row.getKey());
            b.setName(row.getName());
            b.setDescription(row.getDescription());
            b.setIcon(row.getIcon());
            b.setDisplay(row.getDisplay());
            b.setBgColor(row.getBgColor());
            b.setTextColor(row.getTextColor());
            b.setFontSize(row.getFontSize());
            b.setBold(row.getBold());
            vo.getBadges().add(b);
        }
        return new ArrayList<>(map.values());
    }

    /** 管理页：全部徽章定义 + 是否内置 + 获得人数（按 sort, key 排序）。 */
    public List<AdminBadgeVO> adminList() {
        return definitionService.adminList();
    }

    // ------------------------------------------------------------------
    // 管理：自定义徽章 CRUD（委托 BadgeDefinitionService）
    // ------------------------------------------------------------------

    /** 新建自定义徽章（key 唯一、不可与内置冲突）。 */
    public AdminBadgeVO create(BadgeUpsertRequest req) {
        return definitionService.create(req);
    }

    /** 编辑徽章（key 不可改；内置徽章亦可改名称/图标/display/排序）。 */
    public AdminBadgeVO update(String key, BadgeUpsertRequest req) {
        return definitionService.update(key, req);
    }

    /** 删除自定义徽章（内置 7 枚禁止；同时清除 user_badge 关联）。 */
    public void delete(String key) {
        definitionService.delete(key);
    }

    // ------------------------------------------------------------------
    // 管理：手动授予 / 收回（委托 BadgeGrantService）
    // ------------------------------------------------------------------

    /** 按用户名批量授予徽章（幂等：已拥有不重复写入）。 */
    public BadgeGrantResultVO grant(String key, List<String> usernames) {
        return grantService.grant(key, usernames);
    }

    /** 按用户名批量收回徽章（幂等：未拥有不报错）。 */
    public BadgeGrantResultVO revoke(String key, List<String> usernames) {
        return grantService.revoke(key, usernames);
    }

    // ------------------------------------------------------------------
    // 商城（阶段60）：按 key 直接授予（供兑换即发 / 定制审核通过）
    // ------------------------------------------------------------------

    /**
     * 按 key 直接给某用户授予徽章（幂等）；徽章不存在抛 404。
     * 供商城「兑换即发」与「定制徽章审核通过」调用。
     *
     * @return true=本次新增授予；false=已拥有
     */
    public boolean grantToUser(Long userId, String badgeKey) {
        return grantService.grantToUser(userId, badgeKey);
    }

    /** 判断徽章定义是否存在（供商城配置校验 / 审核幂等）。 */
    public boolean badgeExists(String badgeKey) {
        if (badgeKey == null || badgeKey.isBlank()) {
            return false;
        }
        return badgeMapper.selectById(badgeKey) != null;
    }

    /**
     * 生成「专属定制徽章」（阶段60，甲方案）：幂等，key 已存在则不动作。
     * 供商城定制订单审核通过时调用。
     *
     * @return true=本次新建；false=已存在
     */
    public boolean createCustomBadgeIfAbsent(String key, String name, String description, String icon,
                                             String bgColor, String textColor, Integer fontSize, Boolean bold,
                                             Integer sort) {
        return definitionService.createCustomIfAbsent(key, name, description, icon,
                bgColor, textColor, fontSize, bold, sort);
    }

    // ------------------------------------------------------------------
    // 佩戴设置
    // ------------------------------------------------------------------

    /**
     * 设置当前用户佩戴的徽章（最多 {@link #MAX_DISPLAYED} 枚，只能选已获得的）。
     * 传入空列表 = 取消全部佩戴。返回该用户最新的全量定义视图。
     */
    @Transactional
    public List<BadgeVO> setDisplayed(Long userId, List<String> keys) {
        List<String> wanted = new ArrayList<>();
        if (keys != null) {
            for (String k : keys) {
                if (k == null || k.isBlank()) {
                    continue;
                }
                String key = k.trim();
                if (!wanted.contains(key)) {
                    wanted.add(key);
                }
            }
        }
        if (wanted.size() > MAX_DISPLAYED) {
            throw new IllegalArgumentException("最多佩戴 " + MAX_DISPLAYED + " 枚徽章");
        }

        Set<String> obtained = new LinkedHashSet<>();
        for (UserBadge ub : myBadges(userId)) {
            obtained.add(ub.getBadgeKey());
        }
        for (String key : wanted) {
            if (!obtained.contains(key)) {
                throw new IllegalArgumentException("未获得该徽章，无法佩戴: " + key);
            }
        }

        userBadgeMapper.clearDisplayed(userId);
        for (String key : wanted) {
            userBadgeMapper.markDisplayed(userId, key);
        }
        return listDefinitions(userId);
    }

    // ------------------------------------------------------------------
    // 自动授予（委托 BadgeGrantService；全部静默失败）
    // ------------------------------------------------------------------

    /** AC 后：按累计 AC 题数授予 first_ac / ac_10 / ac_50 / ac_100。 */
    public void awardAfterAcQuietly(Long userId) {
        grantService.awardAfterAcQuietly(userId);
    }

    /** 签到后：按连续签到天数授予 checkin_7 / checkin_30。 */
    public void awardAfterCheckinQuietly(Long userId, int continuousDays) {
        grantService.awardAfterCheckinQuietly(userId, continuousDays);
    }

    /** 首次参加比赛：授予 first_contest。 */
    public void awardFirstContestQuietly(Long userId) {
        grantService.awardFirstContestQuietly(userId);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private List<UserBadge> myBadges(Long userId) {
        return userBadgeMapper.selectList(
                new LambdaQueryWrapper<UserBadge>().eq(UserBadge::getUserId, userId));
    }
}
