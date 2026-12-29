package com.ojtime.web.problem;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.common.ResourceNotFoundException;
import org.springframework.security.access.AccessDeniedException;
import com.ojtime.web.myfile.service.UserFileValidator;
import com.ojtime.web.problem.dto.ProblemAttachmentVO;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.entity.ProblemAttachment;
import com.ojtime.web.problem.mapper.ProblemAttachmentMapper;
import com.ojtime.web.sensitive.SensitiveGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 题目附件服务：上传 / 列表 / 删除 / 下载。
 *
 * <p>权限：</p>
 * <ul>
 *   <li><b>上传 / 删除</b>：需 {@code problem.edit.own}（教师仅自己出的题）/ {@code problem.edit.any}（管理员任意），
 *       复用 {@link ProblemService#requireWritable(Long, String)} 对齐现有出题/编辑权限。</li>
 *   <li><b>列表 / 下载</b>：与题面可见性一致（公开题人人可读，非公开题仅员工），
 *       复用 {@link ProblemService#requireViewable(Long)}。</li>
 * </ul>
 *
 * <p>大小上限：单文件 <b>50MB</b>（见 {@link #MAX_SIZE_BYTES}；与 spring multipart 上限一致）。
 * 类型白名单复用 {@link UserFileValidator#DEFAULT_ALLOWED_EXT}（zip/pdf/doc/图片/代码…），
 * 并做危险扩展名 / 双扩展名 / 魔数嗅探校验。</p>
 */
@Service
public class ProblemAttachmentService {

    private static final Logger log = LoggerFactory.getLogger(ProblemAttachmentService.class);

    /** 单附件大小上限（50MB，与 spring.servlet.multipart.max-file-size 对齐）。 */
    public static final long MAX_SIZE_BYTES = 50L * 1024L * 1024L;

    private final ProblemAttachmentMapper mapper;
    private final ProblemAttachmentStorageService storage;
    private final ProblemService problemService;
    private final CampusScope campusScope;

    public ProblemAttachmentService(ProblemAttachmentMapper mapper,
                                    ProblemAttachmentStorageService storage,
                                    ProblemService problemService,
                                    CampusScope campusScope) {
        this.mapper = mapper;
        this.storage = storage;
        this.problemService = problemService;
        this.campusScope = campusScope;
    }

    // ------------------------------------------------------------------
    // 上传
    // ------------------------------------------------------------------

    /** 上传附件到指定题目（需 problem.edit.own / problem.edit.any + owner 规则）。 */
    @Audit(action = "problem.attachment.upload", targetType = "problem")
    @Transactional
    public ProblemAttachmentVO upload(Long problemId, MultipartFile file) {
        // 权限 + 存在性 + owner 规则（与出题/编辑一致）
        problemService.requireWritable(problemId, PermKeys.PROBLEM_EDIT_OWN);

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择要上传的附件");
        }
        if (file.getSize() > MAX_SIZE_BYTES) {
            throw new IllegalArgumentException("附件超过大小上限（" + (MAX_SIZE_BYTES / 1024 / 1024) + "MB）");
        }
        long minFreeMb = 256L;
        if (storage.usableSpaceMb() < minFreeMb) {
            throw new IllegalArgumentException("服务器磁盘空间不足，暂时无法上传，请联系管理员");
        }

        byte[] raw;
        try {
            raw = file.getBytes();
        } catch (IOException e) {
            throw new IllegalStateException("读取上传附件失败: " + e.getMessage(), e);
        }
        if (raw.length == 0) {
            throw new IllegalArgumentException("请选择要上传的附件");
        }
        if (raw.length > MAX_SIZE_BYTES) {
            throw new IllegalArgumentException("附件超过大小上限（" + (MAX_SIZE_BYTES / 1024 / 1024) + "MB）");
        }

        CurrentUser cu = AuthUtils.requireUser();
        Long uploaderId = cu.id();

        // 文件名 / 扩展名 / 内容校验（复用「我的文件」同款白名单 + 黑名单 + 魔数嗅探）
        String name = UserFileValidator.sanitizeFileName(file.getOriginalFilename());
        String ext = UserFileValidator.extOf(name);
        UserFileValidator.requireNotDangerousExt(ext);
        UserFileValidator.requireNoDangerousSegment(name);
        UserFileValidator.requireAllowedExt(ext, allowedExt());
        name = SensitiveGuard.check(uploaderId, "file", name);
        UserFileValidator.sniffMagic(ext, raw);

        String hash = sha256Hex(raw);
        String rel = storage.store(raw, hash, ext);

        ProblemAttachment row = new ProblemAttachment();
        row.setProblemId(problemId);
        row.setFilename(name);
        row.setExt(ext);
        row.setMime(UserFileValidator.guessMime(ext));
        row.setSizeBytes((long) raw.length);
        row.setHash(hash);
        row.setStoragePath(rel);
        row.setSort(nextSort(problemId));
        row.setUploaderId(uploaderId);
        row.setCreatedAt(OffsetDateTime.now());
        mapper.insert(row);
        return toVO(row);
    }

    // ------------------------------------------------------------------
    // 列表
    // ------------------------------------------------------------------

    /** 题目附件列表（公开；非公开题仅员工可读）。 */
    public List<ProblemAttachmentVO> list(Long problemId) {
        Problem problem = problemService.requireViewable(problemId);
        if (!campusScope.withinCampus(AuthUtils.currentUser(), problem.getCampusId(), PermKeys.PROBLEM_VIEW_SCHOOL)) {
            return List.of();
        }
        // 非员工：只看「被题面引用」的附件；未被引用的（如自动挂的标程/题解）仅员工可见。
        boolean staff = PermissionService.viewStaff(AuthUtils.currentUser(), PermKeys.PROBLEM_VIEW_STAFF);
        List<ProblemAttachment> rows = mapper.selectList(new LambdaQueryWrapper<ProblemAttachment>()
                .eq(ProblemAttachment::getProblemId, problemId)
                .orderByAsc(ProblemAttachment::getSort)
                .orderByAsc(ProblemAttachment::getId));
        List<ProblemAttachmentVO> out = new ArrayList<>(rows.size());
        for (ProblemAttachment r : rows) {
            if (!staff && !isReferenced(problem, r)) {
                continue; // 未引用 + 非员工 → 隐藏
            }
            out.add(toVO(r));
        }
        return out;
    }

    /**
     * 附件是否「被题面引用」：题面正文包含该附件的下载链接，或包含其文件名。
     * 引用了 → 随题面对所有人可见；未引用 → 仅员工可见（见 {@link ProblemService#requireViewable}）。
     */
    private boolean isReferenced(Problem problem, ProblemAttachment r) {
        String content = problem == null ? null : problem.getContent();
        if (content == null || content.isEmpty()) {
            return false;
        }
        String downloadUrl = "/api/problems/" + r.getProblemId() + "/attachments/" + r.getId() + "/download";
        if (content.contains(downloadUrl)) {
            return true;
        }
        // 也允许引用相对/绝对形式的下载路径（宽容匹配 id 段）
        if (content.contains("/attachments/" + r.getId() + "/download")) {
            return true;
        }
        // 或直接写了文件名（如 `详见 附件.pdf`）
        String fn = r.getFilename();
        return fn != null && !fn.isBlank() && content.contains(fn);
    }

    // ------------------------------------------------------------------
    // 删除
    // ------------------------------------------------------------------

    /** 删除附件（需写权限）；物理文件在其他附件仍引用同内容时保留。 */
    @Audit(action = "problem.attachment.delete", targetType = "problem", idArg = 0)
    @Transactional
    public void delete(Long problemId, Long attachmentId) {
        problemService.requireWritable(problemId, PermKeys.PROBLEM_EDIT_OWN);
        ProblemAttachment row = requireAttachment(problemId, attachmentId);
        mapper.deleteById(row.getId());
        // 同内容（同 storage_path）可能被多题/多附件复用：仅当无其他记录引用时才物理删
        Long refs = mapper.selectCount(new LambdaQueryWrapper<ProblemAttachment>()
                .eq(ProblemAttachment::getStoragePath, row.getStoragePath()));
        if (refs == null || refs == 0) {
            storage.delete(row.getStoragePath());
        }
    }

    // ------------------------------------------------------------------
    // 下载
    // ------------------------------------------------------------------

    /** 下载结果（文件名 + 字节）。 */
    public record AttachmentDownload(String filename, byte[] bytes, String mime) {
    }

    /** 读取附件字节用于下载。被题面引用的随题面可见；未被引用的仅员工可下载。 */
    public AttachmentDownload download(Long problemId, Long attachmentId) {
        Problem problem = problemService.requireViewable(problemId);
        ProblemAttachment row = requireAttachment(problemId, attachmentId);
        // 未引用 + 非员工 → 与自己无关的附件，拒绝下载（与题面可见性隔离）。
        boolean staff = PermissionService.viewStaff(AuthUtils.currentUser(), PermKeys.PROBLEM_VIEW_STAFF);
        if (!staff && !isReferenced(problem, row)) {
            throw new ResourceNotFoundException("附件不存在");
        }
        if (!campusScope.withinCampus(AuthUtils.currentUser(), problem.getCampusId(), PermKeys.PROBLEM_VIEW_SCHOOL)) {
            throw new AccessDeniedException("无权下载其他校区的题目附件");
        }
        byte[] bytes = storage.load(row.getStoragePath());
        return new AttachmentDownload(row.getFilename(), bytes, row.getMime());
    }

    /** 文本附件在线预览结果（免下载，供考场 Arena 只读 down/ 目录使用）。 */
    public record AttachmentText(String filename, String content, boolean truncated) {
    }

    private static final int MAX_PREVIEW_TEXT_BYTES = 256 * 1024;
    private static final Set<String> PREVIEW_TEXT_EXTS = Set.of("in", "out", "ans", "txt", "md", "cpp", "cc", "cxx", "h", "hpp");

    /** 读取文本附件内容（上限 256 KiB UTF-8），复用 download 可见性规则。 */
    public AttachmentText readText(Long problemId, Long attachmentId) {
        AttachmentDownload d = download(problemId, attachmentId);
        String ext = UserFileValidator.extOf(d.filename()).toLowerCase(java.util.Locale.ROOT);
        if (!PREVIEW_TEXT_EXTS.contains(ext)) {
            throw new IllegalArgumentException("仅支持在线预览文本附件（.in/.out/.ans/.txt/.md/.cpp/.h）");
        }
        byte[] raw = d.bytes();
        boolean truncated = raw.length > MAX_PREVIEW_TEXT_BYTES;
        byte[] slice = truncated ? java.util.Arrays.copyOf(raw, MAX_PREVIEW_TEXT_BYTES) : raw;
        return new AttachmentText(d.filename(), new String(slice, java.nio.charset.StandardCharsets.UTF_8), truncated);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private ProblemAttachment requireAttachment(Long problemId, Long attachmentId) {
        if (attachmentId == null) {
            throw new IllegalArgumentException("附件 id 不能为空");
        }
        ProblemAttachment row = mapper.selectById(attachmentId);
        if (row == null || !problemId.equals(row.getProblemId())) {
            throw new ResourceNotFoundException("附件不存在");
        }
        return row;
    }

    private int nextSort(Long problemId) {
        Long n = mapper.selectCount(new LambdaQueryWrapper<ProblemAttachment>()
                .eq(ProblemAttachment::getProblemId, problemId));
        return n == null ? 0 : n.intValue();
    }

    private ProblemAttachmentVO toVO(ProblemAttachment r) {
        ProblemAttachmentVO vo = new ProblemAttachmentVO();
        vo.setId(r.getId());
        vo.setProblemId(r.getProblemId());
        vo.setFilename(r.getFilename());
        vo.setExt(r.getExt());
        vo.setMime(r.getMime());
        vo.setSizeBytes(r.getSizeBytes());
        vo.setSort(r.getSort());
        vo.setCreatedAt(r.getCreatedAt());
        vo.setDownloadUrl("/api/problems/" + r.getProblemId() + "/attachments/" + r.getId() + "/download");
        return vo;
    }

    /** 附件允许的扩展名集合（复用「我的文件」默认白名单，逗号分隔）。 */
    private static Set<String> allowedExt() {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (String s : UserFileValidator.DEFAULT_ALLOWED_EXT.split(",")) {
            String t = s.trim().toLowerCase(java.util.Locale.ROOT);
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out;
    }

    private static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
