package com.ojtime.web.contest;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.contest.dto.ContestAnnouncementVO;
import com.ojtime.web.contest.dto.ContestFileVO;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.entity.ContestAnnouncement;
import com.ojtime.web.contest.entity.ContestFile;
import com.ojtime.web.contest.mapper.ContestAnnouncementMapper;
import com.ojtime.web.contest.mapper.ContestFileMapper;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.forcenotice.ForceNoticeService;
import com.ojtime.web.forcenotice.dto.ForceNoticeCreateRequest;
import com.ojtime.web.role.RolePermissionResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 比赛公告 + 比赛文件服务。
 *
 * <p>公告：管理员/比赛负责人可发布；{@code urgent=true} 时<b>同时向所有参赛者下发强制弹窗</b>，
 * 用于赛中规则修正等必须让选手立刻看到的场景。</p>
 *
 * <p>文件：比赛页可上传资料（说明、数据包等），参赛者可下载。</p>
 */
@Service
public class ContestAnnouncementService {

    private static final int MAX_TITLE = 200;
    private static final int MAX_CONTENT = 20000;
    private static final long MAX_FILE_BYTES = 50L * 1024 * 1024;
    private static final String BASE_DIR = "contest-files";

    private final ContestAnnouncementMapper annMapper;
    private final ContestFileMapper fileMapper;
    private final ContestMapper contestMapper;
    private final ForceNoticeService forceNoticeService;
    private final StorageProperties storage;
    private final JdbcTemplate jdbcTemplate;
    private final RolePermissionResolver roleService;
    /** 比赛可见性/参赛资格判定（公告与文件权限复用） */
    private final ContestValidator contestValidator;

    public ContestAnnouncementService(ContestAnnouncementMapper annMapper,
                                      ContestFileMapper fileMapper,
                                      ContestMapper contestMapper,
                                      ForceNoticeService forceNoticeService,
                                      StorageProperties storage,
                                      JdbcTemplate jdbcTemplate,
                                      RolePermissionResolver roleService,
                                      ContestValidator contestValidator) {
        this.annMapper = annMapper;
        this.fileMapper = fileMapper;
        this.contestMapper = contestMapper;
        this.forceNoticeService = forceNoticeService;
        this.storage = storage;
        this.jdbcTemplate = jdbcTemplate;
        this.roleService = roleService;
        this.contestValidator = contestValidator;
    }

    // ------------------------------------------------------------------
    // 公告
    // ------------------------------------------------------------------

    /** 某场比赛的公告列表（参赛者/公开可见），按时间倒序。 */
    public List<ContestAnnouncementVO> listAnnouncements(Long contestId) {
        Contest c = requireVisibleContest(contestId);
        LambdaQueryWrapper<ContestAnnouncement> qw = new LambdaQueryWrapper<>();
        qw.eq(ContestAnnouncement::getContestId, c.getId());
        qw.orderByDesc(ContestAnnouncement::getCreatedAt);
        List<ContestAnnouncement> rows = annMapper.selectList(qw);
        if (rows.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, String> names = userNames(rows.stream().map(ContestAnnouncement::getSenderId).toList());
        return rows.stream().map(r -> toVO(r, names)).toList();
    }

    /**
     * 发布比赛公告。
     *
     * <p>{@code urgent=true} 时，额外向该比赛所有参赛者下发强制弹窗（不可关闭）。</p>
     */
    @Transactional
    public ContestAnnouncementVO createAnnouncement(Long contestId, String title, String content, boolean urgent) {
        Contest c = requireContest(contestId);
        requireManager(c);

        String t = title == null ? "" : title.trim();
        String body = content == null ? "" : content.trim();
        if (t.isEmpty()) {
            throw new IllegalArgumentException("标题不能为空");
        }
        if (body.isEmpty()) {
            throw new IllegalArgumentException("内容不能为空");
        }
        if (t.length() > MAX_TITLE) {
            throw new IllegalArgumentException("标题过长（最多 " + MAX_TITLE + " 字）");
        }
        if (body.length() > MAX_CONTENT) {
            throw new IllegalArgumentException("内容过长");
        }

        CurrentUser me = AuthUtils.requireUser();
        ContestAnnouncement a = new ContestAnnouncement();
        a.setContestId(c.getId());
        a.setTitle(t);
        a.setContent(body);
        a.setIsUrgent(urgent);
        a.setSenderId(me.id());
        a.setCreatedAt(OffsetDateTime.now());
        annMapper.insert(a);

        // 重要公告 → 向所有参赛者下发强制弹窗
        if (urgent) {
            List<Long> participants = c.isClassHomework() ? contestValidator.homeworkClassStudents(c) : jdbcTemplate.queryForList(
                    "SELECT user_id FROM contest_participant WHERE contest_id = ?",
                    Long.class, c.getId());
            if (!participants.isEmpty()) {
                ForceNoticeCreateRequest req = new ForceNoticeCreateRequest();
                req.setTitle("【赛时公告】" + t);
                req.setContent(body);
                req.setTargetType("user");
                req.setTargetIds(participants);
                req.setLevel("urgent");
                req.setContestId(c.getId());
                try {
                    forceNoticeService.createAsSystem(req, me.id());
                } catch (Exception ignore) {
                    // 强制弹窗下发失败不应影响公告本身入库
                }
            }
        }

        return toVO(a, userNames(List.of(me.id())));
    }

    /** 删除比赛公告。 */
    @Transactional
    public void deleteAnnouncement(Long contestId, Long annId) {
        Contest c = requireContest(contestId);
        requireManager(c);
        ContestAnnouncement a = annMapper.selectById(annId);
        if (a == null || !Objects.equals(a.getContestId(), c.getId())) {
            throw new ResourceNotFoundException("公告不存在");
        }
        annMapper.deleteById(annId);
    }

    // ------------------------------------------------------------------
    // 文件
    // ------------------------------------------------------------------

    /** 某场比赛的文件列表。 */
    public List<ContestFileVO> listFiles(Long contestId) {
        Contest c = requireVisibleContest(contestId);
        LambdaQueryWrapper<ContestFile> qw = new LambdaQueryWrapper<>();
        qw.eq(ContestFile::getContestId, c.getId());
        qw.orderByDesc(ContestFile::getCreatedAt);
        List<ContestFile> rows = fileMapper.selectList(qw);
        if (rows.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, String> names = userNames(rows.stream().map(ContestFile::getUploadedBy).toList());
        return rows.stream().map(r -> toFileVO(r, names)).toList();
    }

    /** 上传比赛文件。 */
    @Transactional
    public ContestFileVO uploadFile(Long contestId, MultipartFile file) throws IOException {
        Contest c = requireContest(contestId);
        requireManager(c);
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择文件");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("文件过大（最多 50MB）");
        }

        CurrentUser me = AuthUtils.requireUser();
        Path dir = storage.rootPath().toAbsolutePath().normalize()
                .resolve(BASE_DIR).resolve(String.valueOf(c.getId())).normalize();
        // 安全：必须落在 BASE_DIR 内
        Path base = storage.rootPath().toAbsolutePath().normalize().resolve(BASE_DIR).normalize();
        if (!dir.startsWith(base)) {
            throw new IllegalArgumentException("非法路径");
        }
        Files.createDirectories(dir);

        String original = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename();
        String safeName = original.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_");
        String stored = System.currentTimeMillis() + "_" + safeName;
        Path target = dir.resolve(stored).normalize();
        if (!target.startsWith(dir)) {
            throw new IllegalArgumentException("非法文件名");
        }
        file.transferTo(target);

        String rel = BASE_DIR + "/" + c.getId() + "/" + stored;
        ContestFile cf = new ContestFile();
        cf.setContestId(c.getId());
        cf.setFilename(original);
        cf.setStoragePath(rel);
        cf.setSizeBytes(file.getSize());
        cf.setContentType(file.getContentType());
        cf.setUploadedBy(me.id());
        cf.setCreatedAt(OffsetDateTime.now());
        fileMapper.insert(cf);

        return toFileVO(cf, userNames(List.of(me.id())));
    }

    /** 读取文件（供下载接口流式返回）。 */
    public ContestFile loadFileForDownload(Long contestId, Long fileId) {
        Contest c = requireContest(contestId);
        ContestFile cf = fileMapper.selectById(fileId);
        if (cf == null || !Objects.equals(cf.getContestId(), c.getId())) {
            throw new ResourceNotFoundException("文件不存在");
        }
        return cf;
    }

    /** 文件的绝对路径（已校验在存储根内）。 */
    public Path resolveFile(ContestFile cf) {
        Path base = storage.rootPath().toAbsolutePath().normalize();
        Path p = base.resolve(cf.getStoragePath()).normalize();
        if (!p.startsWith(base)) {
            throw new IllegalArgumentException("非法路径");
        }
        return p;
    }

    /** 删除比赛文件。 */
    @Transactional
    public void deleteFile(Long contestId, Long fileId) {
        Contest c = requireContest(contestId);
        requireManager(c);
        ContestFile cf = fileMapper.selectById(fileId);
        if (cf == null || !Objects.equals(cf.getContestId(), c.getId())) {
            throw new ResourceNotFoundException("文件不存在");
        }
        try {
            Files.deleteIfExists(resolveFile(cf));
        } catch (IOException ignore) {
            // 删除磁盘文件失败不阻断记录删除
        }
        fileMapper.deleteById(fileId);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private Contest requireContest(Long id) {
        Contest c = contestMapper.selectById(id);
        if (c == null || Boolean.TRUE.equals(c.getDeleted())) {
            throw new ResourceNotFoundException("比赛不存在");
        }
        return c;
    }

    /**
     * 读取比赛并校验可见性：公告/文件仅 staff 与参赛者可读。
     *
     * <p><b>2026-10-22 站长要求</b>：即使是公开比赛，<b>比赛未结束期间</b>公告与文件
     * 也只对参赛者与 staff 开放——赛时公告含题目修正、数据范围调整等敏感信息，
     * 不应让游客和非参赛学生看到。比赛结束后恢复按比赛可见性控制。</p>
     */
    private Contest requireVisibleContest(Long id) {
        Contest c = requireContest(id);
        CurrentUser cu = AuthUtils.currentUser();
        boolean staff = com.ojtime.web.auth.perm.PermissionService.viewStaff(
                cu, com.ojtime.web.auth.perm.PermKeys.CONTEST_VIEW_STAFF);
        boolean eligible = contestValidator.isEligible(c, cu == null ? null : cu.id());
        boolean running = c.getEndAt() == null
                || java.time.OffsetDateTime.now().isBefore(c.getEndAt());
        if (staff) {
            return c;
        }
        if (running) {
            // 比赛未结束：仅参赛者
            if (eligible) {
                return c;
            }
            throw new ResourceNotFoundException("比赛不存在");
        }
        // 已结束：按比赛可见性（公开比赛所有人可看）
        if (contestValidator.isVisibleTo(c, cu)) {
            return c;
        }
        throw new ResourceNotFoundException("比赛不存在");
    }

    /** 管理权限：站点管理员，或该比赛的负责人。 */
    private void requireManager(Contest c) {
        CurrentUser me = AuthUtils.requireUser();
        boolean admin = roleService.isOwner(me.id()) || RolePermissions.isAdmin(me.permissions());
        boolean isOwner = c.getOwnerId() != null && Objects.equals(c.getOwnerId(), me.id());
        if (!admin && !isOwner) {
            throw new AccessDeniedException("只有管理员或该比赛负责人可以操作");
        }
    }

    private Map<Long, String> userNames(List<Long> ids) {
        List<Long> list = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (list.isEmpty()) {
            return Collections.emptyMap();
        }
        String in = list.stream().map(String::valueOf).collect(Collectors.joining(","));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, COALESCE(NULLIF(realname, ''), username) AS name FROM users WHERE id IN (" + in + ")");
        return rows.stream().collect(Collectors.toMap(
                r -> ((Number) r.get("id")).longValue(),
                r -> String.valueOf(r.get("name")),
                (a, b) -> a));
    }

    private ContestAnnouncementVO toVO(ContestAnnouncement a, Map<Long, String> names) {
        ContestAnnouncementVO vo = new ContestAnnouncementVO();
        vo.setId(a.getId());
        vo.setContestId(a.getContestId());
        vo.setTitle(a.getTitle());
        vo.setContent(a.getContent());
        vo.setUrgent(Boolean.TRUE.equals(a.getIsUrgent()));
        vo.setSenderId(a.getSenderId() != null && names.containsKey(a.getSenderId()) ? a.getSenderId() : null);
        vo.setSenderName(names.getOrDefault(a.getSenderId(), "系统"));
        vo.setCreatedAt(a.getCreatedAt());
        return vo;
    }

    private ContestFileVO toFileVO(ContestFile f, Map<Long, String> names) {
        ContestFileVO vo = new ContestFileVO();
        vo.setId(f.getId());
        vo.setContestId(f.getContestId());
        vo.setFilename(f.getFilename());
        vo.setSizeBytes(f.getSizeBytes());
        vo.setContentType(f.getContentType());
        vo.setUploaderName(names.getOrDefault(f.getUploadedBy(), "系统"));
        vo.setCreatedAt(f.getCreatedAt());
        return vo;
    }
}
