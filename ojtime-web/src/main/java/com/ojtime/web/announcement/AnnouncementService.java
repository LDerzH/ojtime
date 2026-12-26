package com.ojtime.web.announcement;

import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.sensitive.SensitiveGuard;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.announcement.dto.AnnouncementCreateRequest;
import com.ojtime.web.announcement.dto.AnnouncementPageVO;
import com.ojtime.web.announcement.dto.AnnouncementUpdateRequest;
import com.ojtime.web.announcement.dto.AnnouncementVO;
import com.ojtime.web.announcement.entity.Announcement;
import com.ojtime.web.announcement.entity.AnnouncementPopupRead;
import com.ojtime.web.announcement.mapper.AnnouncementMapper;
import com.ojtime.web.announcement.mapper.AnnouncementPopupReadMapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.version.ContentActions;
import com.ojtime.web.version.ContentTypes;
import com.ojtime.web.version.ContentVersionService;
import com.ojtime.web.version.dto.ContentVersionVO;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 公告服务：公开列表/详情（浏览量 +1）、教师/管理员增删改、管理员全量列表。
 *
 * <p>权限规则（阶段12）：</p>
 * <ul>
 *   <li>公开读：列表只返回 published=true，按 pin DESC、created_at DESC 排序；详情仅已发布可见。</li>
 *   <li>写操作（create/update/delete）：教师及以上（permission &gt;= 10），
 *       由 SecurityConfig 的 {@code /api/admin/**} 网关 + 本服务 {@link #requireTeacherOrAbove()} 双层保证。</li>
 * </ul>
 */
@Service
public class AnnouncementService {

    private static final int MAX_TITLE_LENGTH = 200;

    private final AnnouncementMapper announcementMapper;
    private final com.ojtime.web.clazz.CampusScope campusScope;
    private final AnnouncementPopupReadMapper popupReadMapper;
    private final ContentVersionService versionService;

    public AnnouncementService(com.ojtime.web.clazz.CampusScope campusScope,
                               AnnouncementMapper announcementMapper,
                               AnnouncementPopupReadMapper popupReadMapper,
                               ContentVersionService versionService) {
        this.campusScope = campusScope;
        this.announcementMapper = announcementMapper;
        this.popupReadMapper = popupReadMapper;
        this.versionService = versionService;
    }

    // ------------------------------------------------------------------
    // 公开读
    // ------------------------------------------------------------------

    /**
     * 公告归属校区（多校区改造 P3b）：不传 = 校区级（本人校区）；传 null 需校级权限才允许全校。
     * 这里传了具体 campusId 时，校区级用户只能填自己校区。
     */
    private Long resolveAnnouncementCampus(CurrentUser cu, Long requested) {
        return campusScope.resolve(cu, requested, PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL);
    }

    /** 公开分页列表：仅已发布，pin DESC、created_at DESC。 */
    public AnnouncementPageVO list(long page, long size) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<Announcement> qw = new LambdaQueryWrapper<>();
        qw.eq(Announcement::getPublished, true);
        // 校区（P3b）：全校公告（campus_id IS NULL）+ 本人校区的公告
        Long myCampus = campusScope.campusIdOf(AuthUtils.currentUser());
        filterVisibleCampus(qw, myCampus);
        qw.orderByDesc(Announcement::getPin).orderByDesc(Announcement::getCreatedAt);
        Page<Announcement> result = announcementMapper.selectPage(new Page<>(p, s), qw);

        AnnouncementPageVO vo = new AnnouncementPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (Announcement a : result.getRecords()) {
            vo.getItems().add(toVO(a, false));
        }
        return vo;
    }

    /** 公开详情：仅已发布可见；浏览量原子 +1 后返回。 */
    @Transactional
    public AnnouncementVO get(Long id) {
        Announcement a = announcementMapper.selectById(id);
        if (a == null || !Boolean.TRUE.equals(a.getPublished()) || !visibleInCampus(a, AuthUtils.currentUser())) {
            throw new ResourceNotFoundException("公告不存在: id=" + id);
        }
        announcementMapper.update(null, new LambdaUpdateWrapper<Announcement>()
                .eq(Announcement::getId, id)
                .setSql("views = views + 1"));
        a = announcementMapper.selectById(id);
        return toVO(a, true);
    }

    // ------------------------------------------------------------------
    // 管理读
    // ------------------------------------------------------------------

    /** 管理员列表：含未发布（草稿/隐藏），pin DESC、created_at DESC，返回完整正文。 */
    public AnnouncementPageVO adminList(long page, long size) {
        CurrentUser cu = requireTeacherOrAbove();
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<Announcement> qw = new LambdaQueryWrapper<>();
        if (!campusScope.canCross(cu, PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL)) {
            qw.eq(Announcement::getCampusId, campusScope.requireOwnCampusId(cu));
        }
        qw.orderByDesc(Announcement::getPin).orderByDesc(Announcement::getCreatedAt);
        Page<Announcement> result = announcementMapper.selectPage(new Page<>(p, s), qw);

        AnnouncementPageVO vo = new AnnouncementPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (Announcement a : result.getRecords()) {
            vo.getItems().add(toVO(a, true));
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 写操作
    // ------------------------------------------------------------------

    /** 创建公告（教师/管理员）。 */
    @Audit(action = "announcement.create", targetType = "announcement")
    @Transactional
    public AnnouncementVO create(AnnouncementCreateRequest req) {
        CurrentUser cu = requireTeacherOrAbove();

        String title = trim(req == null ? null : req.getTitle());
        if (title.isEmpty()) {
            throw new IllegalArgumentException("标题不能为空");
        }
        if (title.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("标题不能超过 " + MAX_TITLE_LENGTH + " 字符");
        }

        ContentLimitService.check(LimitSettings.ANNOUNCEMENT_TITLE, title);
        ContentLimitService.check(LimitSettings.ANNOUNCEMENT_CONTENT, req.getContent());

        Announcement a = new Announcement();
        a.setTitle(SensitiveGuard.check(cu.id(), "announcement", title));
        a.setContent(SensitiveGuard.check(cu.id(), "announcement", req.getContent()));
        a.setHighlight(req.getHighlight() != null && req.getHighlight());
        a.setPin(normalizePin(req.getPin()));
        a.setPublished(req.getPublished() == null || req.getPublished());
        a.setViews(0L);
        a.setOwnerId(cu.id());
        a.setCampusId(resolveAnnouncementCampus(cu, req.getCampusId()));
        applyPopup(a, req.getPopup(), req.getPopupDeadline());
        announcementMapper.insert(a);
        return toVO(a, true);
    }

    /** 更新公告（教师/管理员）。 */
    @Audit(action = "announcement.update", targetType = "announcement", idArg = 0)
    @Transactional
    public AnnouncementVO update(Long id, AnnouncementUpdateRequest req) {
        CurrentUser cu = requireTeacherOrAbove();
        Announcement a = announcementMapper.selectById(id);
        if (a == null) {
            throw new ResourceNotFoundException("公告不存在: id=" + id);
        }
        requireCampusAccess(cu, a);
        AuditContext.before(a);
        // 版本留档：存「编辑前」的上一版
        versionService.record(ContentTypes.ANNOUNCEMENT, id, a.getTitle(), a.getContent(),
                ContentActions.EDIT, cu.id());
        if (req.getTitle() != null) {
            String title = trim(req.getTitle());
            if (title.isEmpty()) {
                throw new IllegalArgumentException("标题不能为空");
            }
            if (title.length() > MAX_TITLE_LENGTH) {
                throw new IllegalArgumentException("标题不能超过 " + MAX_TITLE_LENGTH + " 字符");
            }
            a.setTitle(title);
        }
        if (req.getContent() != null) {
            a.setContent(req.getContent());
        }
        if (req.getHighlight() != null) {
            a.setHighlight(req.getHighlight());
        }
        if (req.getPin() != null) {
            a.setPin(normalizePin(req.getPin()));
        }
        if (req.getPublished() != null) {
            a.setPublished(req.getPublished());
        }
        if (req.getCampusId() != null || Boolean.TRUE.equals(req.getSchoolWide())) {
            if (Boolean.TRUE.equals(req.getSchoolWide())
                    && !campusScope.canCross(cu, PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL)) {
                throw new AccessDeniedException("无权发布全校公告");
            }
            a.setCampusId(resolveAnnouncementCampus(cu, Boolean.TRUE.equals(req.getSchoolWide()) ? null : req.getCampusId()));
        }
        if (req.getPopup() != null || req.getPopupDeadline() != null) {
            Boolean targetPopup = req.getPopup() != null ? req.getPopup() : a.getPopup();
            java.time.OffsetDateTime targetDeadline = req.getPopupDeadline() != null
                    ? req.getPopupDeadline() : a.getPopupDeadline();
            applyPopup(a, targetPopup, targetDeadline);
        }
        ContentLimitService.check(LimitSettings.ANNOUNCEMENT_TITLE, a.getTitle());
        ContentLimitService.check(LimitSettings.ANNOUNCEMENT_CONTENT, a.getContent());
        a.setTitle(SensitiveGuard.check(cu.id(), "announcement", a.getTitle()));
        a.setContent(SensitiveGuard.check(cu.id(), "announcement", a.getContent()));
        a.setUpdatedAt(OffsetDateTime.now());
        announcementMapper.updateById(a);
        return toVO(a, true);
    }

    /** 删除公告（教师/管理员，物理删除）。 */
    @Audit(action = "announcement.delete", targetType = "announcement", idArg = 0)
    @Transactional
    public void delete(Long id) {
        CurrentUser cu = requireTeacherOrAbove();
        Announcement a = announcementMapper.selectById(id);
        if (a == null) {
            throw new ResourceNotFoundException("公告不存在: id=" + id);
        }
        requireCampusAccess(cu, a);
        AuditContext.before(a);
        // 版本留档：存「删除前」的内容
        versionService.record(ContentTypes.ANNOUNCEMENT, id, a.getTitle(), a.getContent(),
                ContentActions.DELETE, cu.id());
        announcementMapper.deleteById(id);
    }

    // ------------------------------------------------------------------
    // 版本历史
    // ------------------------------------------------------------------

    /** 历史版本列表（作者本人 或 公告管理员）。 */
    public List<ContentVersionVO> versions(Long id) {
        requireVersionView(id);
        return versionService.list(ContentTypes.ANNOUNCEMENT, id);
    }

    /** 查看某历史版本正文（作者本人 或 公告管理员）。 */
    public ContentVersionVO version(Long id, int versionNo) {
        requireVersionView(id);
        ContentVersionVO vo = versionService.get(ContentTypes.ANNOUNCEMENT, id, versionNo);
        if (vo == null) {
            throw new ResourceNotFoundException("历史版本不存在: v" + versionNo);
        }
        return vo;
    }

    /** 回滚到某历史版本（公告管理员）；回滚动作本身也留档，可再回滚。 */
    @Audit(action = "announcement.rollback", targetType = "announcement", idArg = 0)
    @Transactional
    public AnnouncementVO rollback(Long id, int versionNo) {
        CurrentUser cu = requireTeacherOrAbove();
        Announcement a = announcementMapper.selectById(id);
        if (a == null) {
            throw new ResourceNotFoundException("公告不存在: id=" + id);
        }
        ContentVersionVO target = versionService.get(ContentTypes.ANNOUNCEMENT, id, versionNo);
        if (target == null) {
            throw new ResourceNotFoundException("历史版本不存在: v" + versionNo);
        }
        requireCampusAccess(cu, a);
        AuditContext.before(a);
        // 留档「回滚前」的当前内容，保证可再回滚
        versionService.record(ContentTypes.ANNOUNCEMENT, id, a.getTitle(), a.getContent(),
                ContentActions.ROLLBACK, cu.id());
        a.setTitle(target.getTitle());
        a.setContent(target.getContent());
        a.setUpdatedAt(OffsetDateTime.now());
        announcementMapper.updateById(a);
        return toVO(a, true);
    }

    /** 版本查看权限：作者本人（owner_id）或公告管理员。 */
    private void requireVersionView(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        Announcement a = announcementMapper.selectById(id);
        if (a == null) {
            throw new ResourceNotFoundException("公告不存在: id=" + id);
        }
        if (a.getCampusId() != null || PermissionService.has(cu, PermKeys.ANNOUNCEMENT_MANAGE)) {
            requireCampusAccess(cu, a);
        }
        boolean owner = a.getOwnerId() != null && a.getOwnerId().equals(cu.id());
        boolean mod = PermissionService.has(cu, PermKeys.ANNOUNCEMENT_MANAGE);
        if (!owner && !mod) {
            throw new AccessDeniedException("无权查看该公告的历史版本");
        }
    }

    // ------------------------------------------------------------------
    // 进站弹窗（阶段176）
    // ------------------------------------------------------------------

    /**
     * 查询当前用户「待弹窗」的公告：popup=true 且已发布 且未过期 且我未读；
     * 只返回最新一条（按 created_at DESC，再按 id DESC）；无则返回 null。
     */
    public AnnouncementVO popupPending() {
        CurrentUser cu = AuthUtils.requireUser();
        LambdaQueryWrapper<Announcement> qw = new LambdaQueryWrapper<>();
        filterVisibleCampus(qw, campusScope.campusIdOf(cu));
        Announcement a = announcementMapper.selectOne(qw
                .eq(Announcement::getPublished, true)
                .eq(Announcement::getPopup, true)
                .isNotNull(Announcement::getPopupDeadline)
                .gt(Announcement::getPopupDeadline, OffsetDateTime.now())
                .notInSql(Announcement::getId,
                        "SELECT announcement_id FROM announcement_popup_read WHERE user_id = " + cu.id())
                .orderByDesc(Announcement::getCreatedAt)
                .orderByDesc(Announcement::getId)
                .last("LIMIT 1"));
        return a == null ? null : toVO(a, true);
    }

    /** 标记某公告弹窗已读（当前用户）；幂等。 */
    @Transactional
    public void markPopupRead(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        Announcement a = announcementMapper.selectById(id);
        if (a == null || !Boolean.TRUE.equals(a.getPublished()) || !visibleInCampus(a, cu)) {
            throw new ResourceNotFoundException("公告不存在: id=" + id);
        }
        Long exists = popupReadMapper.selectCount(new LambdaQueryWrapper<AnnouncementPopupRead>()
                .eq(AnnouncementPopupRead::getUserId, cu.id())
                .eq(AnnouncementPopupRead::getAnnouncementId, id));
        if (exists != null && exists > 0) {
            return;
        }
        AnnouncementPopupRead r = new AnnouncementPopupRead();
        r.setUserId(cu.id());
        r.setAnnouncementId(id);
        popupReadMapper.insert(r);
    }

    /** 应用 popup 字段并校验：popup=true 时 popupDeadline 必填。 */
    private static void applyPopup(Announcement a, Boolean popup, OffsetDateTime deadline) {
        boolean on = popup != null && popup;
        if (!on) {
            a.setPopup(false);
            a.setPopupDeadline(null);
            return;
        }
        if (deadline == null) {
            throw new IllegalArgumentException("开启进站弹窗提醒时，弹窗截止时间必填");
        }
        a.setPopup(true);
        a.setPopupDeadline(deadline);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private boolean visibleInCampus(Announcement announcement, CurrentUser viewer) {
        return announcement.getCampusId() == null
                || announcement.getCampusId().equals(campusScope.campusIdOf(viewer));
    }

    private static void filterVisibleCampus(LambdaQueryWrapper<Announcement> query, Long campusId) {
        query.and(scope -> {
            scope.isNull(Announcement::getCampusId);
            if (campusId != null) scope.or().eq(Announcement::getCampusId, campusId);
        });
    }

    private void requireCampusAccess(CurrentUser actor, Announcement announcement) {
        if (!campusScope.withinCampus(actor, announcement.getCampusId(), PermKeys.ANNOUNCEMENT_MANAGE_SCHOOL)) {
            throw new AccessDeniedException("无权管理该公告");
        }
    }

    private CurrentUser requireTeacherOrAbove() {
        return PermissionService.require(PermKeys.ANNOUNCEMENT_MANAGE, "仅教师或管理员可管理公告");
    }

    private AnnouncementVO toVO(Announcement a, boolean includeContent) {
        AnnouncementVO vo = new AnnouncementVO();
        vo.setId(a.getId());
        vo.setCampusId(a.getCampusId());
        vo.setTitle(a.getTitle());
        if (includeContent) {
            vo.setContent(a.getContent());
        }
        vo.setHighlight(a.getHighlight());
        vo.setPin(a.getPin());
        vo.setPublished(a.getPublished());
        vo.setViews(a.getViews());
        vo.setOwnerId(a.getOwnerId());
        vo.setPopup(a.getPopup());
        vo.setPopupDeadline(a.getPopupDeadline());
        vo.setCreatedAt(a.getCreatedAt());
        vo.setUpdatedAt(a.getUpdatedAt());
        return vo;
    }

    private static Integer normalizePin(Integer pin) {
        if (pin == null) {
            return 0;
        }
        if (pin < 0) {
            throw new IllegalArgumentException("置顶权重不能为负数");
        }
        return pin;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
