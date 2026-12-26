package com.ojtime.web.banner;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.banner.dto.BannerUpsertRequest;
import com.ojtime.web.banner.dto.BannerVO;
import com.ojtime.web.banner.entity.Banner;
import com.ojtime.web.banner.mapper.BannerMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 横幅服务：公开列表（仅启用，按 sort asc、id asc）+ 后台增删改（{@code banner.manage}，teacher 起）。
 */
@Service
public class BannerService {

    private static final int MAX_TITLE_LENGTH = 128;
    private static final int MAX_URL_LENGTH = 512;

    private final BannerMapper bannerMapper;
    private final com.ojtime.web.clazz.CampusScope campusScope;

    public BannerService(BannerMapper bannerMapper,
                        com.ojtime.web.clazz.CampusScope campusScope) {
        this.campusScope = campusScope;
        this.bannerMapper = bannerMapper;
    }

    // ------------------------------------------------------------------
    // 公开读
    // ------------------------------------------------------------------

    /** 公开列表：仅 enabled=true 且当前时间处于 [startAt, endAt] 内，按 sort asc、id asc。 */
    public List<BannerVO> listEnabled() {
        LambdaQueryWrapper<Banner> qw = new LambdaQueryWrapper<>();
        qw.eq(Banner::getEnabled, true);
        qw.orderByAsc(Banner::getSort).orderByAsc(Banner::getId);
        // 时间窗可见性：仅返回「当前时刻处于 [startAt, endAt] 闭区间内」的横幅
        // （startAt/endAt 为空表示该侧不限；enabled 已由 SQL 过滤）。
        java.time.OffsetDateTime now = java.time.OffsetDateTime.now();
        Long myCampus = campusScope.campusIdOf(com.ojtime.web.auth.AuthUtils.currentUser());
        List<Banner> visible = new ArrayList<>();
        for (Banner b : bannerMapper.selectList(qw)) {
            if (!Banner.visibleAt(b, now)) {
                continue;
            }
            // 校区（P3b）：全校横幅（campus_id IS NULL）+ 本人校区横幅
            if (b.getCampusId() != null && !b.getCampusId().equals(myCampus)) {
                continue;
            }
            visible.add(b);
        }
        return toVOList(visible);
    }

    // ------------------------------------------------------------------
    // 管理读 / 写
    // ------------------------------------------------------------------

    /** 后台列表：全部（含未启用），sort asc、id asc。 */
    public List<BannerVO> adminList() {
        var actor = requireManage();
        LambdaQueryWrapper<Banner> qw = new LambdaQueryWrapper<>();
        if (!campusScope.canCross(actor, PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL)) {
            qw.eq(Banner::getCampusId, campusScope.requireOwnCampusId(actor));
        }
        qw.orderByAsc(Banner::getSort).orderByAsc(Banner::getId);
        return toVOList(bannerMapper.selectList(qw));
    }

    /** 创建横幅（banner.manage）。 */
    @Audit(action = "banner.create", targetType = "banner")
    @Transactional
    public BannerVO create(BannerUpsertRequest req) {
        var actor = requireManage();

        String title = requireTitle(req == null ? null : req.getTitle());
        String imageUrl = requireImageUrl(req == null ? null : req.getImageUrl());
        String linkUrl = normalizeUrl(req.getLinkUrl(), "跳转地址");

        Banner b = new Banner();
        b.setTitle(title);
        b.setImageUrl(imageUrl);
        b.setLinkUrl(linkUrl);
        b.setSort(normalizeSort(req.getSort()));
        b.setEnabled(req.getEnabled() == null || req.getEnabled());
        b.setStartAt(req.getStartAt());
        b.setEndAt(req.getEndAt());
        b.setCampusId(campusScope.resolve(actor, req.getCampusId(), PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL));
        requireValidWindow(b.getStartAt(), b.getEndAt());
        bannerMapper.insert(b);
        return toVO(bannerMapper.selectById(b.getId()));
    }

    /** 更新横幅（banner.manage）；字段全可选。 */
    @Audit(action = "banner.update", targetType = "banner", idArg = 0)
    @Transactional
    public BannerVO update(Long id, BannerUpsertRequest req) {
        var actor = requireManage();
        Banner b = bannerMapper.selectById(id);
        if (b == null) {
            throw new ResourceNotFoundException("横幅不存在: id=" + id);
        }
        if (!campusScope.withinCampus(actor, b.getCampusId(), PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL)) {
            throw new org.springframework.security.access.AccessDeniedException("无权管理该横幅");
        }
        AuditContext.before(b);
        if (req.getTitle() != null) {
            b.setTitle(requireTitle(req.getTitle()));
        }
        if (req.getImageUrl() != null) {
            b.setImageUrl(requireImageUrl(req.getImageUrl()));
        }
        if (req.getLinkUrl() != null) {
            b.setLinkUrl(normalizeUrl(req.getLinkUrl(), "跳转地址"));
        }
        if (req.getSort() != null) {
            b.setSort(normalizeSort(req.getSort()));
        }
        if (req.getEnabled() != null) {
            b.setEnabled(req.getEnabled());
        }
        // 上线/下线时间：始终以请求为准（可显式置空以取消定时）。
        // 后台编辑弹窗始终提交完整字段，因此不会误清其它字段的时间窗。
        b.setStartAt(req.getStartAt());
        b.setEndAt(req.getEndAt());
        if (req.getCampusId() != null || Boolean.TRUE.equals(req.getSchoolWide())) {
            if (Boolean.TRUE.equals(req.getSchoolWide())
                    && !campusScope.canCross(actor, PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL)) {
                throw new org.springframework.security.access.AccessDeniedException("无权发布全校横幅");
            }
            Long campusId = Boolean.TRUE.equals(req.getSchoolWide()) ? null : req.getCampusId();
            b.setCampusId(campusScope.resolve(actor, campusId, PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL));
        }
        requireValidWindow(b.getStartAt(), b.getEndAt());
        bannerMapper.updateById(b);
        return toVO(bannerMapper.selectById(id));
    }

    /** 删除横幅（banner.manage，物理删除）。 */
    @Audit(action = "banner.delete", targetType = "banner", idArg = 0)
    @Transactional
    public void delete(Long id) {
        var actor = requireManage();
        Banner b = bannerMapper.selectById(id);
        if (b == null) {
            throw new ResourceNotFoundException("横幅不存在: id=" + id);
        }
        if (!campusScope.withinCampus(actor, b.getCampusId(), PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL)) {
            throw new org.springframework.security.access.AccessDeniedException("无权管理该横幅");
        }
        AuditContext.before(b);
        bannerMapper.deleteById(id);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private com.ojtime.web.auth.CurrentUser requireManage() {
        return PermissionService.require(PermKeys.BANNER_MANAGE, "仅教师或管理员可管理横幅");
    }

    private static String requireTitle(String raw) {
        String title = trim(raw);
        if (title.isEmpty()) {
            throw new IllegalArgumentException("标题不能为空");
        }
        ContentLimitService.check(LimitSettings.BANNER_TITLE, title);
        if (title.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("标题不能超过 " + MAX_TITLE_LENGTH + " 字符");
        }
        return title;
    }

    private static String requireImageUrl(String raw) {
        String url = trim(raw);
        if (url.isEmpty()) {
            throw new IllegalArgumentException("图片地址不能为空");
        }
        if (url.length() > MAX_URL_LENGTH) {
            throw new IllegalArgumentException("图片地址不能超过 " + MAX_URL_LENGTH + " 字符");
        }
        return url;
    }

    /** 可空 URL：空串归一为 null，非空则校验长度。 */
    private static String normalizeUrl(String raw, String label) {
        String url = trim(raw);
        if (url.isEmpty()) {
            return null;
        }
        if (url.length() > MAX_URL_LENGTH) {
            throw new IllegalArgumentException(label + "不能超过 " + MAX_URL_LENGTH + " 字符");
        }
        return url;
    }

    private static Integer normalizeSort(Integer sort) {
        if (sort == null) {
            return 0;
        }
        if (sort < 0) {
            throw new IllegalArgumentException("排序权重不能为负数");
        }
        return sort;
    }

    /** 校验时间窗：两者均非空时要求 startAt <= endAt，否则 400。 */
    private static void requireValidWindow(java.time.OffsetDateTime startAt, java.time.OffsetDateTime endAt) {
        if (startAt != null && endAt != null && endAt.isBefore(startAt)) {
            throw new IllegalArgumentException("下线时间不能早于上线时间");
        }
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static List<BannerVO> toVOList(List<Banner> list) {
        List<BannerVO> items = new ArrayList<>(list.size());
        for (Banner b : list) {
            items.add(toVO(b));
        }
        return items;
    }

    private static BannerVO toVO(Banner b) {
        BannerVO vo = new BannerVO();
        vo.setId(b.getId());
        vo.setCampusId(b.getCampusId());
        vo.setTitle(b.getTitle());
        vo.setImageUrl(b.getImageUrl());
        vo.setLinkUrl(b.getLinkUrl());
        vo.setSort(b.getSort());
        vo.setEnabled(b.getEnabled());
        vo.setStartAt(b.getStartAt());
        vo.setEndAt(b.getEndAt());
        vo.setCreatedAt(b.getCreatedAt());
        return vo;
    }
}
