package com.ojtime.web.badge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.badge.dto.AdminBadgeVO;
import com.ojtime.web.badge.dto.BadgeCountRow;
import com.ojtime.web.badge.dto.BadgeUpsertRequest;
import com.ojtime.web.badge.entity.Badge;
import com.ojtime.web.badge.entity.UserBadge;
import com.ojtime.web.badge.mapper.BadgeMapper;
import com.ojtime.web.badge.mapper.UserBadgeMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 徽章「定义 CRUD」（自 {@link BadgeService} 抽出）：自定义徽章的新建 / 编辑 / 删除
 * + 管理页列表（定义 + 是否内置 + 获得人数统计）。
 *
 * <p>授予 / 发放 / 自动授予见 {@link BadgeGrantService}；查询与佩戴仍在门面
 * {@link BadgeService}。对外行为与抽出前一致。</p>
 *
 * <p><b>阶段34</b>：内置徽章（{@link BadgeService#BUILTIN_KEYS}）不可删除，但可编辑
 * 名称 / 图标 / display / 排序。</p>
 */
@Service
public class BadgeDefinitionService {

    private static final Pattern KEY_PATTERN = Pattern.compile("^[a-z0-9_]+$");

    /** 颜色：#RGB / #RRGGBB（大小写不敏感） */
    private static final Pattern COLOR_PATTERN = Pattern.compile("^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$");

    private final BadgeMapper badgeMapper;
    private final UserBadgeMapper userBadgeMapper;

    public BadgeDefinitionService(BadgeMapper badgeMapper, UserBadgeMapper userBadgeMapper) {
        this.badgeMapper = badgeMapper;
        this.userBadgeMapper = userBadgeMapper;
    }

    /** 管理页：全部徽章定义 + 是否内置 + 获得人数（按 sort, key 排序）。 */
    public List<AdminBadgeVO> adminList() {
        List<Badge> badges = badgeMapper.selectList(
                new LambdaQueryWrapper<Badge>().orderByAsc(Badge::getSort).orderByAsc(Badge::getKey));
        Map<String, Long> counts = new HashMap<>();
        for (BadgeCountRow r : userBadgeMapper.countByBadge()) {
            counts.put(r.getBadgeKey(), r.getCnt() == null ? 0L : r.getCnt());
        }
        List<AdminBadgeVO> out = new ArrayList<>(badges.size());
        for (Badge b : badges) {
            out.add(toAdminVO(b, counts.getOrDefault(b.getKey(), 0L)));
        }
        return out;
    }

    /** 新建自定义徽章（key 唯一、不可与内置冲突）。 */
    @Audit(action = "badge.create", targetType = "badge")
    @Transactional
    public AdminBadgeVO create(BadgeUpsertRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String key = trim(req.getKey());
        if (key.isEmpty()) {
            throw new IllegalArgumentException("徽章 key 不能为空");
        }
        if (key.length() > 50) {
            throw new IllegalArgumentException("徽章 key 不能超过 50 字符");
        }
        if (!KEY_PATTERN.matcher(key).matches()) {
            throw new IllegalArgumentException("徽章 key 只能包含小写字母、数字和下划线");
        }
        if (badgeMapper.selectById(key) != null) {
            throw new IllegalArgumentException("徽章 key 已存在: " + key);
        }
        String name = trim(req.getName());
        validateName(name);

        Badge b = new Badge();
        b.setKey(key);
        b.setName(name);
        b.setDescription(trim(req.getDescription()));
        b.setIcon(trim(req.getIcon()));
        b.setDisplay(trimDisplay(req.getDisplay()));
        b.setSort(req.getSort() == null ? 0 : req.getSort());
        b.setBgColor(normalizeColor(req.getBgColor(), "背景色"));
        b.setTextColor(normalizeColor(req.getTextColor(), "文字颜色"));
        b.setFontSize(normalizeFontSize(req.getFontSize()));
        b.setBold(req.getBold());
        badgeMapper.insert(b);
        return toAdminVO(b, 0L);
    }

    /** 编辑徽章（key 不可改；内置徽章亦可改名称/图标/display/排序）。 */
    @Audit(action = "badge.update", targetType = "badge", idArg = 0)
    @Transactional
    public AdminBadgeVO update(String key, BadgeUpsertRequest req) {
        Badge b = badgeMapper.selectById(key);
        if (b == null) {
            throw new ResourceNotFoundException("徽章不存在: " + key);
        }
        AuditContext.before(b);
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        if (req.getName() != null) {
            String name = trim(req.getName());
            validateName(name);
            b.setName(name);
        }
        if (req.getDescription() != null) {
            b.setDescription(trim(req.getDescription()));
        }
        if (req.getIcon() != null) {
            b.setIcon(trim(req.getIcon()));
        }
        if (req.getDisplay() != null) {
            b.setDisplay(trimDisplay(req.getDisplay()));
        }
        if (req.getSort() != null) {
            b.setSort(req.getSort());
        }
        if (req.getBgColor() != null) {
            b.setBgColor(normalizeColor(req.getBgColor(), "背景色"));
        }
        if (req.getTextColor() != null) {
            b.setTextColor(normalizeColor(req.getTextColor(), "文字颜色"));
        }
        if (req.getFontSize() != null) {
            b.setFontSize(normalizeFontSize(req.getFontSize()));
        }
        if (req.getBold() != null) {
            b.setBold(req.getBold());
        }
        badgeMapper.updateById(b);
        return toAdminVO(b, countFor(key));
    }

    /** 删除自定义徽章（内置 7 枚禁止；同时清除 user_badge 关联）。 */
    @Audit(action = "badge.delete", targetType = "badge", idArg = 0)
    @Transactional
    public void delete(String key) {
        Badge b = badgeMapper.selectById(key);
        if (b == null) {
            throw new ResourceNotFoundException("徽章不存在: " + key);
        }
        AuditContext.before(b);
        if (BadgeService.BUILTIN_KEYS.contains(key)) {
            throw new IllegalArgumentException("内置徽章不可删除: " + key);
        }
        userBadgeMapper.delete(new LambdaQueryWrapper<UserBadge>().eq(UserBadge::getBadgeKey, key));
        badgeMapper.deleteById(key);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // 商城（阶段60）：生成「专属定制徽章」（甲方案：为每个定制徽章动态建一条 badge 记录）
    // ------------------------------------------------------------------

    /**
     * 创建定制徽章（仅供商城定制订单审核通过时调用）。
     *
     * <p>幂等：key 已存在则直接返回，不覆盖（避免重复审核时改题已达成的定义）。
     * key 由业务生成（{@code custom_<orderId>}），无需再做唯一性校验。</p>
     *
     * @return true=本次新建；false=已存在
     */
    @Transactional
    public boolean createCustomIfAbsent(String key, String name, String description, String icon,
                                        String bgColor, String textColor, Integer fontSize, Boolean bold,
                                        Integer sort) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("徽章 key 不能为空");
        }
        if (badgeMapper.selectById(key) != null) {
            return false;
        }
        Badge b = new Badge();
        b.setKey(key);
        b.setName(name);
        b.setDescription(description);
        b.setIcon(icon);
        b.setDisplay(null);
        b.setSort(sort == null ? 0 : sort);
        b.setBgColor(bgColor);
        b.setTextColor(textColor);
        b.setFontSize(fontSize);
        b.setBold(bold);
        badgeMapper.insert(b);
        return true;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 颜色归一化：空 → null（清除）；非空需为 #RGB / #RRGGBB。 */
    private static String normalizeColor(String raw, String label) {
        String v = raw == null ? "" : raw.trim();
        if (v.isEmpty()) {
            return null;
        }
        if (!COLOR_PATTERN.matcher(v).matches()) {
            throw new IllegalArgumentException(label + "格式非法（应为 #RGB 或 #RRGGBB）: " + raw);
        }
        return v;
    }

    /** 字号归一化：null → null；否则限定在 [8, 72]。 */
    private static Integer normalizeFontSize(Integer fontSize) {
        if (fontSize == null) {
            return null;
        }
        if (fontSize < 8 || fontSize > 72) {
            throw new IllegalArgumentException("字号需在 8~72 之间");
        }
        return fontSize;
    }

    private long countFor(String key) {
        Long c = userBadgeMapper.selectCount(
                new LambdaQueryWrapper<UserBadge>().eq(UserBadge::getBadgeKey, key));
        return c == null ? 0L : c;
    }

    private AdminBadgeVO toAdminVO(Badge b, long awardedCount) {
        AdminBadgeVO vo = new AdminBadgeVO();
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
        vo.setBuiltin(BadgeService.BUILTIN_KEYS.contains(b.getKey()));
        vo.setAwardedCount(awardedCount);
        return vo;
    }

    private void validateName(String name) {
        if (name.isEmpty()) {
            throw new IllegalArgumentException("徽章名称不能为空");
        }
        if (name.length() > 100) {
            throw new IllegalArgumentException("徽章名称不能超过 100 字符");
        }
    }

    /** display 长度上限 32（与列宽一致），超长截断。 */
    private String trimDisplay(String display) {
        String d = trim(display);
        if (d.length() > 32) {
            return d.substring(0, 32);
        }
        return d;
    }

    private String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
