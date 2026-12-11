package com.ojtime.web.coin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.badge.BadgeService;
import com.ojtime.web.coin.dto.CheckinResultVO;
import com.ojtime.web.coin.dto.CheckinStatusVO;
import com.ojtime.web.coin.entity.CheckinRecord;
import com.ojtime.web.coin.mapper.CheckinRecordMapper;
import com.ojtime.web.role.RolePermissionResolver;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 每日签到服务：一天一次，只记录连续天数，不发哇点（对齐 HydroOJ checkin 真实规则）。
 *
 * <p>连续天数逻辑：昨天签过 → 昨天连续 + 1；否则重置为 1。
 * 运势：每次签到随机 0~6（7 档），存 checkin_record.luck。</p>
 */
@Service
public class CheckinService {

    private final CheckinRecordMapper checkinRecordMapper;
    private final BadgeService badgeService;
    private final RolePermissionResolver permissionResolver;
    private final CheckinLuckBindingService luckBindingService;

    public CheckinService(CheckinRecordMapper checkinRecordMapper, BadgeService badgeService,
                          RolePermissionResolver permissionResolver,
                          CheckinLuckBindingService luckBindingService) {
        this.checkinRecordMapper = checkinRecordMapper;
        this.badgeService = badgeService;
        this.permissionResolver = permissionResolver;
        this.luckBindingService = luckBindingService;
    }

    /** 当前用户是否为站点所有者（owner）。仅用于隐藏特权，不涉及权限点、不写权限表。 */
    public boolean isOwner(Long userId) {
        return permissionResolver.isOwner(userId);
    }

    /**
     * 签到：今日已签则报错；连续天数 = 昨天签过 ? 昨天连续 + 1 : 1。
     * 运势随机 0~6，累计天数 = 该用户签到记录总数。
     */
    @Transactional
    public CheckinResultVO checkin(Long userId) {
        LocalDate today = LocalDate.now();

        CheckinRecord todayRecord = findByDate(userId, today);
        if (todayRecord != null) {
            throw new IllegalArgumentException("今日已签到，请明天再来");
        }

        CheckinRecord yesterday = findByDate(userId, today.minusDays(1));
        int continuous = yesterday == null ? 1 : yesterday.getContinuousDays() + 1;
        com.ojtime.web.coin.entity.CheckinUserLuck bind = luckBindingService.resolve(userId, today);
        int luck = bind != null && bind.getTierValue() != null
                ? bind.getTierValue() : ThreadLocalRandom.current().nextInt(7);

        CheckinRecord r = new CheckinRecord();
        r.setUserId(userId);
        r.setCheckinDate(today);
        r.setContinuousDays(continuous);
        r.setLuck(luck);
        if (bind != null) {
            r.setLuckName(bind.getTierName());
            r.setLuckColor(bind.getTierColor());
            r.setLuckDesc(bind.getTierDesc());
        }
        r.setRewardAmount(0);
        try {
            checkinRecordMapper.insert(r);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("今日已签到，请明天再来");
        }

        // 按连续签到天数授予成就徽章（幂等、静默失败，不影响签到）
        badgeService.awardAfterCheckinQuietly(userId, continuous);

        CheckinResultVO vo = new CheckinResultVO();
        vo.setContinuous(continuous);
        vo.setCheckedIn(true);
        vo.setLuck(luck);
        vo.setTotalDays(countByUser(userId));
        applyLuckMeta(vo, bind);
        return vo;
    }

    /**
     * 站长特权：指定运势重签（覆盖该日期已有记录）。
     *
     * <p><b>仅供站点所有者（owner）使用</b>，权限判定由调用方（Controller）按 owner 身份完成，
     * 本方法不再校验权限。会删除该用户该日期的既有签到记录后重签，
     * 连续天数按「昨天」重算，其余与正常签到一致。</p>
     *
     * @param userId 目标用户 id（owner 自用，通常为本人）
     * @param luck   指定运势 0~6
     * @param date   指定日期，null 表示今天
     * @return 重签后的结果
     */
    @Transactional
    public CheckinResultVO checkinPrivilege(Long userId, int luck, LocalDate date) {
        if (luck < 0 || luck > 6) {
            throw new IllegalArgumentException("运势取值须在 0~6 之间");
        }
        LocalDate target = date == null ? LocalDate.now() : date;

        // 覆盖：先删该日期既有记录
        CheckinRecord existing = findByDate(userId, target);
        if (existing != null) {
            checkinRecordMapper.deleteById(existing.getId());
        }

        CheckinRecord yesterday = findByDate(userId, target.minusDays(1));
        int continuous = yesterday == null ? 1 : yesterday.getContinuousDays() + 1;

        CheckinRecord r = new CheckinRecord();
        r.setUserId(userId);
        r.setCheckinDate(target);
        r.setContinuousDays(continuous);
        r.setLuck(luck);
        r.setRewardAmount(0);
        checkinRecordMapper.insert(r);

        badgeService.awardAfterCheckinQuietly(userId, continuous);

        CheckinResultVO vo = new CheckinResultVO();
        vo.setContinuous(continuous);
        vo.setCheckedIn(true);
        vo.setLuck(luck);
        vo.setTotalDays(countByUser(userId));
        return vo;
    }

    /** 查询今日是否已签 + 连续天数 + 运势 + 累计天数。 */
    public CheckinStatusVO status(Long userId) {
        LocalDate today = LocalDate.now();
        CheckinRecord todayRecord = findByDate(userId, today);

        CheckinStatusVO vo = new CheckinStatusVO();
        vo.setTotalDays(countByUser(userId));
        if (todayRecord != null) {
            vo.setTodayCheckedIn(true);
            vo.setContinuous(todayRecord.getContinuousDays());
            int luck = todayRecord.getLuck() == null ? 0 : todayRecord.getLuck();
            vo.setLuck(luck);
            if (todayRecord.getLuckName() != null) {
                vo.setLuckName(todayRecord.getLuckName());
                vo.setLuckColor(todayRecord.getLuckColor());
                vo.setLuckDesc(todayRecord.getLuckDesc());
            } else if (luck >= 100) {
                applyLuckMeta(vo, luckBindingService.findRecordedLuck(userId, today, luck));
            }
        } else {
            vo.setTodayCheckedIn(false);
            CheckinRecord yesterday = findByDate(userId, today.minusDays(1));
            vo.setContinuous(yesterday == null ? 0 : yesterday.getContinuousDays());
            vo.setLuck(-1);
        }
        return vo;
    }

    /** 将自定义绑定的名称/颜色/文案回填到签到结果 VO（内置档位 bind==null 时不填）。 */
    private void applyLuckMeta(com.ojtime.web.coin.dto.CheckinResultVO vo,
                               com.ojtime.web.coin.entity.CheckinUserLuck bind) {
        if (bind != null) {
            vo.setLuckName(bind.getTierName());
            vo.setLuckColor(bind.getTierColor());
            vo.setLuckDesc(bind.getTierDesc());
        }
    }

    private void applyLuckMeta(com.ojtime.web.coin.dto.CheckinStatusVO vo,
                               com.ojtime.web.coin.entity.CheckinUserLuck bind) {
        if (bind != null) {
            vo.setLuckName(bind.getTierName());
            vo.setLuckColor(bind.getTierColor());
            vo.setLuckDesc(bind.getTierDesc());
        }
    }

    private CheckinRecord findByDate(Long userId, LocalDate date) {
        return checkinRecordMapper.selectOne(new LambdaQueryWrapper<CheckinRecord>()
                .eq(CheckinRecord::getUserId, userId)
                .eq(CheckinRecord::getCheckinDate, date));
    }

    private long countByUser(Long userId) {
        return checkinRecordMapper.selectCount(new LambdaQueryWrapper<CheckinRecord>()
                .eq(CheckinRecord::getUserId, userId));
    }
}
